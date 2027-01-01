/*
 * Copyright 2024 the original author or authors.
 * <p>
 * Licensed under the Moderne Source Available License (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * https://docs.moderne.io/licensing/moderne-source-available-license
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.openrewrite.staticanalysis;

import lombok.Getter;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.cleanup.UnnecessaryParenthesesVisitor;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.javascript.JavascriptFileChecker;
import org.openrewrite.staticanalysis.python.PythonFileChecker;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class SimplifyConsecutiveAssignments extends Recipe {
    @Getter
    final String displayName = "Simplify consecutive assignments";

    @Getter
    final String description = "Combine consecutive assignments into a single statement where possible.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = super.visitBlock(block, ctx);
                J.Block combined = b;
                do {
                    b = combined;
                    updateCursor(b);
                    J.Block b2 = b;
                    AtomicInteger skip = new AtomicInteger(-1);

                    combined = b.withStatements(ListUtils.map(b.getStatements(), (i, stat) -> {
                        if (skip.get() == i) {
                            // this is the subsequent assignment op or unary which has been folded into a
                            // previous statement, so drop it
                            return null;
                        }

                        // is this a numeric variable assignment?
                        String name = numericVariableName(stat);
                        if (name != null && i < b2.getStatements().size() - 1) {
                            Statement nextStatement = b2.getStatements().get(i + 1);
                            Expression acc = numericVariableAccumulation(nextStatement, name);
                            String op = numericVariableOperator(nextStatement, name);

                            if (acc != null && op != null && !referencesVariable(acc, name) &&
                                    keepsType(stat, op, acc) && !mayReadField(stat, acc) && !mayLoseValue(stat, op, acc)) {
                                skip.set(i + 1);
                                // combine this statement with the following statement into one binary expression
                                return combine(new Cursor(getCursor(), stat), op, acc);
                            }
                        }

                        return stat;
                    }));
                } while (combined != b);

                if (b != block) {
                    b = (J.Block) new UnnecessaryParenthesesVisitor<>()
                            .visitNonNull(b, ctx, getCursor().getParentOrThrow());
                }

                return b;
            }

            /**
             * @param s A statement
             * @return The name of a numeric variable being assigned or null if not a numeric
             * variable assignment.
             */
            private @Nullable String numericVariableName(Statement s) {
                if (s instanceof J.Assignment) {
                    return singleVariableName(((J.Assignment) s).getVariable());
                }
                if (s instanceof J.VariableDeclarations) {
                    if (((J.VariableDeclarations) s).getVariables().size() > 1) {
                        // A later variable may read the first one
                        return null;
                    }
                    J.VariableDeclarations.NamedVariable firstNamedVariable = ((J.VariableDeclarations) s).getVariables().get(0);
                    return firstNamedVariable.getInitializer() == null ?
                            null :
                            singleVariableName(firstNamedVariable.getName());
                }
                return null;
            }

            private @Nullable Expression numericVariableAccumulation(Statement s, String name) {
                if (!s.getPrefix().getComments().isEmpty()) {
                    return null;
                }
                if (s instanceof J.Unary) {
                    Expression operand = ((J.Unary) s).getExpression();
                    boolean javaScriptBigint = TypeUtils.asPrimitive(operand.getType()) == JavaType.Primitive.Long &&
                            JavascriptFileChecker.isJavaScript(getCursor().firstEnclosing(SourceFile.class));
                    if (name.equals(singleVariableName(operand)) && !javaScriptBigint) {
                        return new J.Literal(Tree.randomId(), Space.EMPTY, Markers.EMPTY, 1, "1", null,
                                JavaType.Primitive.Int);
                    }
                } else if (s instanceof J.AssignmentOperation) {
                    J.AssignmentOperation assignOp = (J.AssignmentOperation) s;
                    if (name.equals(singleVariableName(assignOp.getVariable()))) {
                        return assignOp.getAssignment();
                    }
                }
                return null;
            }

            private @Nullable String numericVariableOperator(Statement s, String name) {
                if (s instanceof J.Unary) {
                    if (name.equals(singleVariableName(((J.Unary) s).getExpression()))) {
                        switch (((J.Unary) s).getOperator()) {
                            case PreDecrement:
                            case PostDecrement:
                                return "-";
                            case PreIncrement:
                            case PostIncrement:
                                return "+";
                        }
                    }
                } else if (s instanceof J.AssignmentOperation) {
                    J.AssignmentOperation assignOp = (J.AssignmentOperation) s;
                    if (name.equals(singleVariableName(assignOp.getVariable()))) {
                        switch (assignOp.getOperator()) {
                            case Addition:
                                return "+";
                            case BitAnd:
                                return "&";
                            case BitOr:
                                return "|";
                            case BitXor:
                                return "^";
                            case Division:
                                return "/";
                            case LeftShift:
                                return "<<";
                            case Modulo:
                                return "%";
                            case Multiplication:
                                return "*";
                            case RightShift:
                                return ">>";
                            case Subtraction:
                                return "-";
                            case UnsignedRightShift:
                                return ">>>";
                        }
                    }
                }
                return null;
            }

            /**
             * `d /= 2` divides as a double, but `1 / 2` divides as an int. So the operation on the two expressions must
             * have the type of the variable.
             */
            private boolean keepsType(Statement s, String op, Expression accumulation) {
                SourceFile source = getCursor().firstEnclosing(SourceFile.class);
                if (JavascriptFileChecker.isJavaScript(source) || PythonFileChecker.isPython(source)) {
                    return true;
                }
                Expression assigned = s instanceof J.Assignment ? ((J.Assignment) s).getAssignment() :
                        ((J.VariableDeclarations) s).getVariables().get(0).getInitializer();
                Expression variable = s instanceof J.Assignment ? ((J.Assignment) s).getVariable() :
                        ((J.VariableDeclarations) s).getVariables().get(0).getName();
                JavaType.Primitive left = assigned == null ? null : TypeUtils.asPrimitive(assigned.getType());
                JavaType.Primitive right = TypeUtils.asPrimitive(accumulation.getType());
                if (left == null || right == null) {
                    return false;
                }
                boolean shift = "<<".equals(op) || ">>".equals(op) || ">>>".equals(op);
                return variable.getType() == (shift ? promote(left, left) : promote(left, right));
            }

            private JavaType.Primitive promote(JavaType.Primitive left, JavaType.Primitive right) {
                for (JavaType.Primitive type : new JavaType.Primitive[]{JavaType.Primitive.Double, JavaType.Primitive.Float, JavaType.Primitive.Long}) {
                    if (left == type || right == type) {
                        return type;
                    }
                }
                return JavaType.Primitive.Int;
            }

            // A call in the second statement can read the field that the first one assigns
            private boolean mayReadField(Statement s, Expression accumulation) {
                if (!(s instanceof J.Assignment)) {
                    return false;
                }
                JavaType.Variable variable = ((J.Identifier) ((J.Assignment) s).getVariable()).getFieldType();
                return variable != null && !(variable.getOwner() instanceof JavaType.Method) &&
                        SideEffects.mayHaveSideEffects(accumulation);
            }

            // `x = 5; x /= y;` leaves 5 in `x` when the division throws, and `x = 5 / y;` leaves the previous value
            private boolean mayLoseValue(Statement s, String op, Expression accumulation) {
                return s instanceof J.Assignment && outlivesException(((J.Assignment) s).getVariable()) &&
                        (dividesByZero(op, ((J.Assignment) s).getVariable(), accumulation) ||
                                SideEffects.mayHaveSideEffects(accumulation) || SideEffects.mayThrow(accumulation) ||
                                readsFieldOfOther(accumulation));
            }

            private boolean outlivesException(Expression variable) {
                JavaType.Variable type = ((J.Identifier) variable).getFieldType();
                if (type == null || !(type.getOwner() instanceof JavaType.Method)) {
                    return true;
                }
                return getCursor().dropParentUntil(p -> p instanceof J.Try || p instanceof J.MethodDeclaration ||
                        p instanceof J.Lambda || p instanceof J.ClassDeclaration || p instanceof SourceFile)
                        .getValue() instanceof J.Try;
            }

            private boolean dividesByZero(String op, Expression variable, Expression divisor) {
                if (!"/".equals(op) && !"%".equals(op)) {
                    return false;
                }
                boolean floatingPoint = SideEffects.isFloatingPoint(variable.getType()) &&
                        !PythonFileChecker.isPython(getCursor().firstEnclosing(SourceFile.class));
                return !floatingPoint && !SideEffects.isNonZeroLiteral(divisor);
            }

            // `o.y` throws where `o` is null
            private boolean readsFieldOfOther(Expression expression) {
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.FieldAccess visitFieldAccess(J.FieldAccess fieldAccess, AtomicBoolean found) {
                        Expression target = fieldAccess.getTarget();
                        if (!(target instanceof J.Identifier && "this".equals(((J.Identifier) target).getSimpleName()))) {
                            found.set(true);
                        }
                        return fieldAccess;
                    }
                }.reduce(expression, new AtomicBoolean()).get();
            }

            private boolean referencesVariable(Expression expression, String name) {
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                        if (name.equals(identifier.getSimpleName()) && identifier.getFieldType() != null) {
                            found.set(true);
                        }
                        return identifier;
                    }
                }.reduce(expression, new AtomicBoolean()).get();
            }

            private @Nullable String singleVariableName(Expression e) {
                JavaType.Primitive type = TypeUtils.asPrimitive(e.getType());
                return type != null && type.isNumeric() && e instanceof J.Identifier ?
                        ((J.Identifier) e).getSimpleName() :
                        null;
            }

            private Statement combine(Cursor cursor, String op, Expression right) {
                Statement s = cursor.getValue();
                if (s instanceof J.Assignment) {
                    J.Assignment assign = (J.Assignment) s;
                    // TODO if we had a `replace()` coordinate on every `Expression`, we wouldn't need the left side of this
                    J.Assignment after = JavaTemplate.apply("o = (#{any()} #{} #{any()});", cursor, s.getCoordinates().replace(), assign.getAssignment(), op, right);
                    return assign.withAssignment(after.getAssignment());
                }
                if (s instanceof J.VariableDeclarations) {
                    J.VariableDeclarations variables = (J.VariableDeclarations) s;
                    J.Assignment after = JavaTemplate.apply("o = (#{any()} #{} #{any()});", cursor, s.getCoordinates().replace(), variables.getVariables().get(0).getInitializer(), op, right);
                    return variables.withVariables(ListUtils.map(variables.getVariables(), (i, namedVar) -> i == 0 ?
                            namedVar.withInitializer(after.getAssignment()) : namedVar));
                }
                throw new UnsupportedOperationException("Attempted to combine assignments into a " +
                        "single statement with type " + s.getClass().getSimpleName());
            }
        };
    }
}
