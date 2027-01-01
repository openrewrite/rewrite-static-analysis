/*
 * Copyright 2025 the original author or authors.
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
import org.openrewrite.*;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.cleanup.SimplifyBooleanExpressionVisitor;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.python.tree.Py;
import org.openrewrite.staticanalysis.python.PythonFileChecker;

import java.util.List;

public class MoveConditionsToWhile extends Recipe {

    @Getter
    final String displayName = "Convert `while (true)` with initial `if` break to loop condition";

    @Getter
    final String description = "Simplifies `while (true)` loops where the first statement is an `if` statement that only contains a `break`. " +
            "The condition is inverted and moved to the loop condition for better readability.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.WhileLoop visitWhileLoop(J.WhileLoop whileLoop, ExecutionContext ctx) {
                J.WhileLoop wl = super.visitWhileLoop(whileLoop, ctx);

                if (!J.Literal.isLiteralValue(wl.getCondition().getTree(), true) ||
                        !(wl.getBody() instanceof J.Block) ||
                        PythonFileChecker.isPython(getCursor().firstEnclosing(SourceFile.class)) &&
                                getCursor().getParentTreeCursor().getValue() instanceof Py.TrailingElseWrapper) {
                    return wl;
                }

                List<Statement> statements = ((J.Block) wl.getBody()).getStatements();
                if (statements.isEmpty() || !(statements.get(0) instanceof J.If)) {
                    return wl;
                }

                J.If ifStatement = (J.If) statements.get(0);
                if (ifStatement.getElsePart() != null) {
                    // Actually in some cases it would be safe to proceed, but let's skip for now. Can be amended later.
                    return wl;
                }

                Statement thenBody = ifStatement.getThenPart();
                final J.Break breakStatement;
                if (thenBody instanceof J.Block) {
                    J.Block thenBlock = (J.Block) thenBody;
                    if (thenBlock.getStatements().size() != 1 || !(thenBlock.getStatements().get(0) instanceof J.Break)) {
                        return wl;
                    }
                    breakStatement = (J.Break) thenBlock.getStatements().get(0);
                } else if (thenBody instanceof J.Break) {
                    breakStatement = (J.Break) thenBody;
                } else {
                    return wl;
                }

                // Check that the break has no label
                if (breakStatement.getLabel() != null) {
                    return wl;
                }

                // After `while (!(o instanceof A a))` the variable `a` is in scope, and can hide a field
                if (bindsPattern(ifStatement.getIfCondition().getTree(), true)) {
                    return wl;
                }

                // `while (!DEBUG)` never ends where `DEBUG` is the constant false, so Java rejects the code after it
                if (mayBeConstant(ifStatement.getIfCondition().getTree())) {
                    return wl;
                }

                J.WhileLoop result = JavaTemplate.apply(
                        "while (!(#{any()})) #{}",
                        getCursor(),
                        wl.getCoordinates().replace(),
                        ifStatement.getIfCondition().getTree(),
                        ((J.Block) wl.getBody()).withStatements(statements.subList(1, statements.size())));
                //noinspection unchecked
                return result.withCondition((J.ControlParentheses<Expression>) new SimplifyBooleanExpressionVisitor()
                        .visitNonNull(result.getCondition(), ctx, new Cursor(getCursor().getParentOrThrow(), result)));
            }

            private boolean mayBeConstant(Expression expression) {
                Expression e = expression.unwrap();
                if (e instanceof J.Binary) {
                    return mayBeConstant(((J.Binary) e).getLeft()) && mayBeConstant(((J.Binary) e).getRight());
                }
                if (e instanceof J.Unary) {
                    return mayBeConstant(((J.Unary) e).getExpression());
                }
                JavaType.Variable variable = e instanceof J.Identifier ? ((J.Identifier) e).getFieldType() :
                        e instanceof J.FieldAccess ? ((J.FieldAccess) e).getName().getFieldType() : null;
                return e instanceof J.Literal || variable != null && variable.hasFlags(Flag.Final);
            }

            /**
             * Whether a pattern variable of the condition is in scope where the condition is `value` (JLS 6.3.1).
             */
            private boolean bindsPattern(Expression condition, boolean value) {
                Expression c = condition.unwrap();
                if (c instanceof J.InstanceOf) {
                    return value && ((J.InstanceOf) c).getPattern() != null;
                }
                if (c instanceof J.Unary) {
                    return ((J.Unary) c).getOperator() == J.Unary.Type.Not && bindsPattern(((J.Unary) c).getExpression(), !value);
                }
                if (c instanceof J.Binary) {
                    J.Binary b = (J.Binary) c;
                    return b.getOperator() == (value ? J.Binary.Type.And : J.Binary.Type.Or) &&
                            (bindsPattern(b.getLeft(), value) || bindsPattern(b.getRight(), value));
                }
                return false;
            }
        };
    }
}
