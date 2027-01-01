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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;

public class ChainStringBuilderAppendCalls extends Recipe {
    private static final MethodMatcher STRING_BUILDER_APPEND = new MethodMatcher("java.lang.StringBuilder append(String)");

    @Getter
    final String displayName = "Chain `StringBuilder.append()` calls";

    @Getter
    final String description = "String concatenation within calls to `StringBuilder.append()` " +
            "causes unnecessary memory allocation, except for concatenations of `String` " +
            "literals, which are joined together at compile time. Replaces inefficient " +
            "concatenations with chained calls to `StringBuilder.append()`. " +
            "Using `+` inside `append()` defeats the purpose of the `StringBuilder`, " +
            "since the concatenation creates a temporary `String` before appending.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S3024");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(STRING_BUILDER_APPEND), Repeat.repeatUntilStable(new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = super.visitMethodInvocation(method, ctx);

                if (STRING_BUILDER_APPEND.matches(m)) {
                    List<Expression> arguments = m.getArguments();
                    if (arguments.size() != 1) {
                        return m;
                    }

                    List<Expression> flattenExpressions = new ArrayList<>();
                    boolean flattenable = flatAdditiveExpressions(arguments.get(0).unwrap(), flattenExpressions);
                    if (!flattenable || flattenExpressions.size() <= 1) {
                        return m;
                    }

                    if (flattenExpressions.stream().allMatch(J.Literal.class::isInstance)) {
                        return m;
                    }

                    if (flattenExpressions.stream().anyMatch(ChainStringBuilderAppendCalls::appendsDifferently) ||
                        readsBuilder(m.getSelect(), flattenExpressions)) {
                        return m;
                    }

                    List<Expression> groups = new ArrayList<>();
                    List<Expression> group = new ArrayList<>();
                    boolean appendToString = false;
                    for (Expression exp : flattenExpressions) {
                        if (appendToString) {
                            if (exp instanceof J.Literal &&
                                (((J.Literal) exp).getType() == JavaType.Primitive.String)
                            ) {
                                group.add(exp);
                            } else {
                                addToGroups(group, groups);
                                groups.add(exp);
                            }
                        } else {
                            if (exp instanceof J.Literal &&
                                (((J.Literal) exp).getType() == JavaType.Primitive.String)) {
                                addToGroups(group, groups);
                                appendToString = true;
                            } else if ((exp instanceof J.Identifier || exp instanceof J.MethodInvocation) && exp.getType() != null) {
                                JavaType.FullyQualified fullyQualified = TypeUtils.asFullyQualified(exp.getType());
                                if (fullyQualified != null && "java.lang.String".equals(fullyQualified.getFullyQualifiedName())) {
                                    addToGroups(group, groups);
                                    appendToString = true;
                                }
                            }
                            group.add(exp);

                        }
                    }
                    addToGroups(group, groups);

                    J.MethodInvocation chainedMethods = m.withArguments(singletonList(groups.get(0)));
                    for (int i = 1; i < groups.size(); i++) {
                        chainedMethods = chainedMethods.withSelect(chainedMethods.withId(Tree.randomId()))
                                .withArguments(singletonList(groups.get(i).unwrap()))
                                .withPrefix(Space.EMPTY);
                    }

                    return chainedMethods;
                }

                return m;
            }
        }));
    }

    /**
     * Concatenation converts a {@code char[]} with {@code toString()}, but {@code append(char[])} adds its characters.
     * {@code append(null)} is ambiguous and does not compile.
     */
    private static boolean appendsDifferently(Expression operand) {
        return operand.getType() == JavaType.Primitive.Null ||
               TypeUtils.asArray(operand.getType()) != null &&
               TypeUtils.asArray(operand.getType()).getElemType() == JavaType.Primitive.Char;
    }

    /**
     * An operand that reads the builder would see the operands before it once they are appended on their own.
     */
    private static boolean readsBuilder(@Nullable Expression select, List<Expression> operands) {
        Expression builder = select == null ? null : select.unwrap();
        while (builder instanceof J.MethodInvocation && ((J.MethodInvocation) builder).getSelect() != null) {
            builder = ((J.MethodInvocation) builder).getSelect().unwrap();
        }
        if (builder == null || builder instanceof J.NewClass) {
            return false;
        }
        String name = builder instanceof J.Identifier ? ((J.Identifier) builder).getSimpleName() :
                builder instanceof J.FieldAccess ? ((J.FieldAccess) builder).getSimpleName() : null;
        Expression root = builder;
        AtomicBoolean reads = new AtomicBoolean();
        // The first operand is evaluated before anything is appended, in both forms
        for (Expression operand : operands.subList(1, operands.size())) {
            new JavaIsoVisitor<AtomicBoolean>() {
                @Override
                public Expression visitExpression(Expression expression, AtomicBoolean found) {
                    if (name == null && SemanticallyEqual.areEqual(root, expression)) {
                        found.set(true);
                    }
                    return super.visitExpression(expression, found);
                }

                @Override
                public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                    if (identifier.getSimpleName().equals(name) &&
                        TypeUtils.isOfClassType(identifier.getType(), "java.lang.StringBuilder")) {
                        found.set(true);
                    }
                    return identifier;
                }

                @Override
                public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean found) {
                    if (canReachMember(method, root)) {
                        found.set(true);
                    }
                    return super.visitMethodInvocation(method, found);
                }
            }.visit(operand, reads);
        }
        return reads.get();
    }

    /**
     * Whether a method belongs to the class that holds the builder. In {@code out.append("(" + child() + ")")},
     * {@code child()} can itself append to the field {@code out}.
     */
    private static boolean canReachMember(J.MethodInvocation method, Expression builder) {
        JavaType.FullyQualified owner = null;
        boolean isStatic = false;
        if (builder instanceof J.MethodInvocation) {
            JavaType.Method getter = ((J.MethodInvocation) builder).getMethodType();
            if (getter != null) {
                owner = getter.getDeclaringType();
                isStatic = getter.hasFlags(Flag.Static);
            }
        } else {
            JavaType.Variable field = builder instanceof J.Identifier ? ((J.Identifier) builder).getFieldType() :
                    builder instanceof J.FieldAccess ? ((J.FieldAccess) builder).getName().getFieldType() : null;
            if (field != null && field.getOwner() instanceof JavaType.FullyQualified) {
                owner = (JavaType.FullyQualified) field.getOwner();
                isStatic = field.hasFlags(Flag.Static);
            }
        }
        JavaType.Method called = method.getMethodType();
        if (owner == null || called == null || called.hasFlags(Flag.Static) && !isStatic) {
            return false;
        }
        JavaType.FullyQualified declaring = called.getDeclaringType();
        return !TypeUtils.isObject(declaring) &&
               (TypeUtils.isAssignableTo(owner.getFullyQualifiedName(), declaring) ||
                TypeUtils.isAssignableTo(declaring.getFullyQualifiedName(), owner));
    }

    public static J.Binary concatAdditionBinary(Expression left, Expression right) {
        Space rightPrefix = right.getPrefix().isEmpty() ? Space.SINGLE_SPACE : right.getPrefix();
        return new J.Binary(
                Tree.randomId(),
                Space.EMPTY,
                Markers.EMPTY,
                left,
                JLeftPadded.build(J.Binary.Type.Addition).withBefore(Space.SINGLE_SPACE),
                right.withPrefix(rightPrefix),
                JavaType.Primitive.String
        );
    }

    public static @Nullable Expression additiveExpression(Expression... expressions) {
        Expression expression = null;
        for (Expression element : expressions) {
            if (element != null) {
                expression = expression == null ? element : concatAdditionBinary(expression, element);
            }
        }
        return expression;
    }

    public static @Nullable Expression additiveExpression(List<Expression> expressions) {
        return additiveExpression(expressions.toArray(new Expression[0]));
    }

    private static void addToGroups(List<Expression> group, List<Expression> groups) {
        if (!group.isEmpty()) {
            groups.add(additiveExpression(group));
            group.clear();
        }
    }

    public static boolean flatAdditiveExpressions(Expression expression, List<Expression> expressionList) {
        if (expression instanceof J.Binary) {
            J.Binary b = (J.Binary) expression;
            if (b.getOperator() != J.Binary.Type.Addition) {
                return false;
            }

            return flatAdditiveExpressions(b.getLeft(), expressionList) &&
                    flatAdditiveExpressions(b.getRight(), expressionList);
        }
        if (expression instanceof J.Literal ||
                expression instanceof J.Identifier ||
                expression instanceof J.MethodInvocation ||
                expression instanceof J.Parentheses) {
            expressionList.add(expression.withPrefix(Space.EMPTY));
            return true;
        }

        return false;
    }
}
