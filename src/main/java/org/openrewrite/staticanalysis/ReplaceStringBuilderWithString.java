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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.kotlin.KotlinFileChecker;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static java.util.Collections.*;

import static org.openrewrite.Tree.randomId;

@EqualsAndHashCode(callSuper = false)
@Value
public class ReplaceStringBuilderWithString extends Recipe {
    private static final MethodMatcher STRING_LENGTH = new MethodMatcher("java.lang.String length()");
    private static final MethodMatcher STRING_BUILDER_APPEND = new MethodMatcher("java.lang.StringBuilder append(..)");
    private static final MethodMatcher STRING_BUILDER_APPEND_CHAR_ARRAY = new MethodMatcher("java.lang.StringBuilder append(char[])");
    private static final MethodMatcher STRING_BUILDER_APPEND_KOTLIN_CHAR_ARRAY = new MethodMatcher("java.lang.StringBuilder append(kotlin.CharArray)");
    private static final MethodMatcher STRING_BUILDER_APPEND_CHAR_SEQUENCE = new MethodMatcher("java.lang.StringBuilder append(java.lang.CharSequence)");
    private static final MethodMatcher STRING_BUILDER_CAPACITY = new MethodMatcher("java.lang.StringBuilder <constructor>(int)");
    private static final MethodMatcher STRING_BUILDER_TO_STRING = new MethodMatcher("java.lang.StringBuilder toString()");

    String displayName = "Replace `StringBuilder#append` with `String`";

    String description = "Replace `StringBuilder.append()` with `String` concatenation if you are only concatenating a small number of strings " +
            "and the code is simple and easy to read, as the compiler can optimize simple string concatenation " +
            "expressions into a single `String` object, which can be more efficient than using `StringBuilder`. " +
            "Preserves constructor exceptions and overload behavior, and retains chains when String identity cannot be preserved.";

    Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(Preconditions.and(new UsesMethod<>(STRING_BUILDER_APPEND), new UsesMethod<>(STRING_BUILDER_TO_STRING)), new JavaVisitor<ExecutionContext>() {
            @Override
            public J preVisit(J tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile && !(tree instanceof J.CompilationUnit) &&
                    !tree.getClass().getName().startsWith("org.openrewrite.kotlin.")) {
                    stopAfterPreVisit();
                }
                return tree;
            }

            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);

                if (STRING_BUILDER_TO_STRING.matches(method) && !StatementRemoval.needsStatementExpression(getCursor())) {
                    List<Expression> arguments = new ArrayList<>();
                    boolean isFlattenable = flatMethodInvocationChain(method, arguments);
                    if (!isFlattenable || arguments.isEmpty()) {
                        return m;
                    }
                    SourceFile sourceFile = getCursor().firstEnclosingOrThrow(SourceFile.class);
                    boolean kotlin = new KotlinFileChecker<ExecutionContext>().visit(sourceFile, ctx) != sourceFile;

                    reverse(arguments);
                    arguments = adjustExpressions(method, arguments, kotlin);

                    Expression additive = ChainStringBuilderAppendCalls.additiveExpression(arguments);
                    if (additive == null) {
                        return m;
                    }

                    boolean valueOnly = isLengthSelect(method);
                    boolean nonEmpty = arguments.stream().anyMatch(this::knownNonEmpty);
                    if ((!valueOnly && !nonEmpty) || (arguments.size() == 1 &&
                            !(arguments.get(0).unwrap() instanceof J.Literal))) {
                        return m;
                    }
                    if (!valueOnly && (arguments.size() == 1 || arguments.stream().allMatch(this::potentiallyConstant))) {
                        if (kotlin) {
                            return m;
                        }
                        // Non-empty builder results are fresh Strings, unlike a constant concatenation.
                        additive = JavaTemplate.apply("new String(#{any(java.lang.String)})", getCursor(),
                                method.getCoordinates().replace(), additive);
                    }

                    if (arguments.get(0).getComments().isEmpty() || !arguments.get(0).getPrefix().getWhitespace().startsWith("\n")) {
                        additive = additive.withPrefix(method.getPrefix());
                    }

                    if (bindsTighterThanAddition(method) && !(additive instanceof J.NewClass)) {
                        additive = new J.Parentheses<>(randomId(), additive.getPrefix(), Markers.EMPTY, JRightPadded.build(additive.withPrefix(Space.EMPTY)));
                    }

                    return additive;
                }
                return m;
            }

            private boolean isLengthSelect(J.MethodInvocation method) {
                Cursor parent = getCursor().getParent(2);
                return parent != null && parent.getValue() instanceof J.MethodInvocation &&
                       ((J.MethodInvocation) parent.getValue()).getSelect() == method &&
                       STRING_LENGTH.matches((J.MethodInvocation) parent.getValue());
            }

            private boolean knownNonEmpty(Expression expression) {
                expression = expression.unwrap();
                if (expression instanceof J.Literal) {
                    Object value = ((J.Literal) expression).getValue();
                    return value != null && (!(value instanceof String) || !((String) value).isEmpty());
                }
                if (expression instanceof J.Binary && ((J.Binary) expression).getOperator() == J.Binary.Type.Addition &&
                    TypeUtils.isString(expression.getType())) {
                    return knownNonEmpty(((J.Binary) expression).getLeft()) || knownNonEmpty(((J.Binary) expression).getRight());
                }
                return false;
            }

            private boolean nonNullString(Expression expression) {
                expression = expression.unwrap();
                return expression instanceof J.Literal && ((J.Literal) expression).getValue() instanceof String ||
                       expression instanceof J.NewClass || expression instanceof J.Binary &&
                       ((J.Binary) expression).getOperator() == J.Binary.Type.Addition && TypeUtils.isString(expression.getType());
            }

            private boolean potentiallyConstant(Expression expression) {
                expression = expression.unwrap();
                if (expression instanceof J.Literal) {
                    return true;
                }
                if (expression instanceof J.Identifier) {
                    JavaType.Variable variable = ((J.Identifier) expression).getFieldType();
                    return variable == null || variable.hasFlags(Flag.Final);
                }
                if (expression instanceof J.FieldAccess) {
                    JavaType.Variable variable = ((J.FieldAccess) expression).getName().getFieldType();
                    return variable == null || variable.hasFlags(Flag.Final);
                }
                if (expression instanceof J.Binary) {
                    return potentiallyConstant(((J.Binary) expression).getLeft()) &&
                           potentiallyConstant(((J.Binary) expression).getRight());
                }
                if (expression instanceof J.Unary) {
                    return potentiallyConstant(((J.Unary) expression).getExpression());
                }
                if (expression instanceof J.TypeCast) {
                    return potentiallyConstant(((J.TypeCast) expression).getExpression());
                }
                if (expression instanceof J.Ternary) {
                    J.Ternary ternary = (J.Ternary) expression;
                    return potentiallyConstant(ternary.getCondition()) && potentiallyConstant(ternary.getTruePart()) &&
                           potentiallyConstant(ternary.getFalsePart());
                }
                return false;
            }

            // `"a" + b` needs parentheses in `("a" + b).trim()`, `(Object) ("a" + b)` and `("a" + b)::length`
            private boolean bindsTighterThanAddition(J.MethodInvocation method) {
                Object parent = getCursor().getParentTreeCursor().getValue();
                return parent instanceof J.MethodInvocation && ((J.MethodInvocation) parent).getSelect() == method ||
                       parent instanceof J.FieldAccess && ((J.FieldAccess) parent).getTarget() == method ||
                       parent instanceof J.ArrayAccess && ((J.ArrayAccess) parent).getIndexed() == method ||
                       parent instanceof J.MemberReference ||
                       parent instanceof J.TypeCast;
            }

            // `c ? "a" : "b" + "x"` adds "x" to "b" alone
            private boolean bindsLooserThanAddition(Expression expression) {
                return expression instanceof J.Ternary ||
                       expression instanceof J.Assignment ||
                       expression instanceof J.AssignmentOperation;
            }

            private J.@Nullable Literal toStringLiteral(J.Literal input) {
                if (input.getValue() == null) {
                    return null;
                }
                String value = String.valueOf(input.getValue());
                String valueSource;
                if (input.getType() == JavaType.Primitive.Char) {
                    String charSource = input.getValueSource();
                    if (charSource == null || charSource.length() < 3) {
                        return null;
                    }
                    valueSource = "\"".equals(value) ? "\\\"" : "'".equals(value) ? "'" : charSource.substring(1, charSource.length() - 1);
                } else {
                    valueSource = value;
                }
                return new J.Literal(randomId(), input.getPrefix(), input.getMarkers(), value,
                        "\"" + valueSource + "\"", null, JavaType.Primitive.String);
            }

            private List<Expression> adjustExpressions(J.MethodInvocation method, List<Expression> arguments, boolean kotlin) {
                return ListUtils.map(arguments, (i, arg) -> {
                    if (i == 0) {
                        if (!TypeUtils.isString(arg.getType())) {
                            J.Literal literal = arg instanceof J.Literal ? toStringLiteral((J.Literal) arg) : null;
                            if (literal != null) {
                                return literal;
                            }
                            if (kotlin) {
                                Expression select = arg instanceof J.Identifier || arg instanceof J.FieldAccess || arg instanceof J.MethodInvocation || arg instanceof J.Literal || arg instanceof J.Parentheses ?
                                        arg.withPrefix(Space.EMPTY) :
                                        new J.Parentheses<>(randomId(), Space.EMPTY, Markers.EMPTY, JRightPadded.build(arg.withPrefix(Space.EMPTY)));
                                JavaType.FullyQualified declaringType = TypeUtils.asFullyQualified(arg.getType());
                                JavaType.Method toString = method.getMethodType() == null ? null : method.getMethodType()
                                        .withDeclaringType(declaringType == null ? JavaType.ShallowClass.build("java.lang.Object") : declaringType);
                                return new J.MethodInvocation(randomId(), arg.getPrefix(), Markers.EMPTY, JRightPadded.build(select), null,
                                        new J.Identifier(randomId(), Space.EMPTY, Markers.EMPTY, emptyList(), "toString", toString, null),
                                        JContainer.build(Space.EMPTY, singletonList(JRightPadded.build(new J.Empty(randomId(), Space.EMPTY, Markers.EMPTY))), Markers.EMPTY),
                                        toString);
                            }
                            return JavaTemplate.apply("String.valueOf(#{any()})", getCursor(), method.getCoordinates().replace(), arg.withPrefix(Space.EMPTY))
                                    .withPrefix(arg.getPrefix());
                        }
                        if (bindsLooserThanAddition(arg)) {
                            return new J.Parentheses<>(randomId(), arg.getPrefix(), Markers.EMPTY, JRightPadded.build(arg.withPrefix(Space.EMPTY)));
                        }
                    } else if (!(arg instanceof J.Identifier || arg instanceof J.Literal || arg instanceof J.MethodInvocation)) {
                        return new J.Parentheses<>(randomId(), arg.getPrefix(), Markers.EMPTY, JRightPadded.build(arg.withPrefix(Space.EMPTY)));
                    }
                    return arg;
                });
            }

            /**
             * Return true if the method calls chain is like "new StringBuilder().append("A")....append("B");"
             *
             * @param method    a StringBuilder.toString() method call
             * @param arguments output expression list to be chained by '+'.
             */
            private boolean flatMethodInvocationChain(J.MethodInvocation method, List<Expression> arguments) {
                Expression select = method.getSelect();
                while (select != null) {
                    if (!(select instanceof J.MethodInvocation)) {
                        break;
                    }

                    J.MethodInvocation selectMethod = (J.MethodInvocation) select;
                    select = selectMethod.getSelect();

                    if (!STRING_BUILDER_APPEND.matches(selectMethod)) {
                        return false;
                    }

                    List<Expression> args = selectMethod.getArguments();
                    if (args.size() != 1) {
                        return false;
                    }
                    Expression arg = args.get(0);
                    JRightPadded<Expression> jrp = selectMethod.getPadding().getSelect();
                    Space prefix = jrp == null ? arg.getPrefix() : jrp.getAfter();
                    if (STRING_BUILDER_APPEND_KOTLIN_CHAR_ARRAY.matches(selectMethod) ||
                        STRING_BUILDER_APPEND_CHAR_SEQUENCE.matches(selectMethod)) {
                        return false;
                    }
                    if (STRING_BUILDER_APPEND_CHAR_ARRAY.matches(selectMethod)) {
                        // `append(char[])` appends the characters of the array, whereas string concatenation would
                        // render the array's identity instead. `String.valueOf(char[])` is selected here, which keeps
                        // the rendered text and the `NullPointerException` thrown for a null array.
                        arg = JavaTemplate.apply("String.valueOf(#{any()})", getCursor(), method.getCoordinates().replace(), arg.withPrefix(Space.EMPTY));
                    }
                    arguments.add(arg.withPrefix(prefix));
                }

                if (select instanceof J.NewClass &&
                        ((J.NewClass) select).getClazz() != null &&
                        TypeUtils.isOfClassType(((J.NewClass) select).getClazz().getType(), "java.lang.StringBuilder")) {
                    J.NewClass nc = (J.NewClass) select;
                    if (nc.getArguments().size() == 1 && TypeUtils.isString(nc.getArguments().get(0).getType())) {
                        Expression initial = nc.getArguments().get(0).unwrap();
                        if (!nonNullString(initial)) {
                            return false;
                        }
                        arguments.add(nc.getArguments().get(0));
                    } else if (!(nc.getArguments().get(0) instanceof J.Empty) && !STRING_BUILDER_CAPACITY.matches(nc)) {
                        return false;
                    } else if (!arguments.isEmpty()) {
                        Expression capacity = nc.getArguments().get(0).unwrap();
                        if (STRING_BUILDER_CAPACITY.matches(nc) &&
                            (!(capacity instanceof J.Literal) || !(((J.Literal) capacity).getValue() instanceof Number) ||
                             ((Number) ((J.Literal) capacity).getValue()).longValue() < 0)) {
                            return false;
                        }
                        Expression lastArgument = arguments.get(arguments.size() - 1);
                        Space formattedPrefix = lastArgument.getComments().isEmpty() ? Space.EMPTY : lastArgument.getPrefix();
                        arguments.set(arguments.size() - 1, lastArgument.withPrefix(formattedPrefix));
                    }
                    return true;
                }
                return false;
            }
        });
    }
}
