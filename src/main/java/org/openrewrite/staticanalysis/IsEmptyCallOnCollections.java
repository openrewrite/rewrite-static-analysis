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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaCoordinates;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

import static java.util.Collections.singleton;
import static java.util.Objects.requireNonNull;

public class IsEmptyCallOnCollections extends Recipe {
    private static final MethodMatcher COLLECTION_SIZE = new MethodMatcher("java.util.Collection size()", true);
    private static final MethodMatcher COLLECTION_IS_EMPTY = new MethodMatcher("java.util.Collection isEmpty()", true);

    @Getter
    final String displayName = "Use `Collection#isEmpty()` instead of comparing `size()`";

    @Getter
    final String description = "Replaces comparisons of `size()` to zero with `isEmpty()`, or with `!isEmpty()` " +
            "when testing for a non-zero size. Using `isEmpty()` communicates intent more clearly " +
            "than comparing `size()` to zero, and for some collection " +
            "implementations `isEmpty()` can be more efficient since `size()` " +
            "may require traversal.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1155");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(COLLECTION_SIZE), new JavaVisitor<ExecutionContext>() {
            private final KnownMockReceiver mocks = new KnownMockReceiver();

            @Override
            public J visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                // The implementation can use size() as its base case. Replacing that call
                // with isEmpty() would make the implementation call itself indefinitely.
                if (COLLECTION_IS_EMPTY.matches(method.getMethodType())) {
                    return method;
                }
                return super.visitMethodDeclaration(method, ctx);
            }

            @Override
            public J visitBinary(J.Binary binary, ExecutionContext ctx) {
                if (isZero(binary.getLeft()) || isZero(binary.getRight())) {
                    boolean zeroRight = isZero(binary.getRight());
                    if (binary.getOperator() == J.Binary.Type.Equal || binary.getOperator() == J.Binary.Type.NotEqual ||
                        zeroRight && binary.getOperator() == J.Binary.Type.GreaterThan ||
                        !zeroRight && binary.getOperator() == J.Binary.Type.LessThan) {
                        J maybeSizeCall = zeroRight ? binary.getLeft() : binary.getRight();
                        if (maybeSizeCall instanceof J.MethodInvocation) {
                            J.MethodInvocation maybeSizeCallMethod = (J.MethodInvocation) maybeSizeCall;
                            if (COLLECTION_SIZE.matches(maybeSizeCallMethod) && maybeSizeCallMethod.getMethodType() != null &&
                                !isSuper(maybeSizeCallMethod.getSelect()) &&
                                !mocks.isMock(maybeSizeCallMethod.getSelect(), getCursor())) {
                                return newIsEmptyCall(maybeSizeCallMethod, binary.getCoordinates().replace(), binary.getOperator() != J.Binary.Type.Equal)
                                        .withPrefix(binary.getPrefix());
                            }
                        }
                    }
                } else if (isOne(binary.getLeft()) || isOne(binary.getRight())) {
                    boolean oneRight = isOne(binary.getRight());
                    if ((oneRight && binary.getOperator() == J.Binary.Type.LessThan) ||
                        (!oneRight && binary.getOperator() == J.Binary.Type.GreaterThan) ||
                        (oneRight && binary.getOperator() == J.Binary.Type.GreaterThanOrEqual) ||
                        (!oneRight && binary.getOperator() == J.Binary.Type.LessThanOrEqual)) {
                        J maybeSizeCall = oneRight ? binary.getLeft() : binary.getRight();
                        if (maybeSizeCall instanceof J.MethodInvocation) {
                            J.MethodInvocation maybeSizeCallMethod = (J.MethodInvocation) maybeSizeCall;
                            if (COLLECTION_SIZE.matches(maybeSizeCallMethod) && maybeSizeCallMethod.getMethodType() != null &&
                                !isSuper(maybeSizeCallMethod.getSelect()) &&
                                !mocks.isMock(maybeSizeCallMethod.getSelect(), getCursor())) {
                                return newIsEmptyCall(maybeSizeCallMethod, binary.getCoordinates().replace(),
                                        binary.getOperator() == J.Binary.Type.GreaterThanOrEqual || binary.getOperator() == J.Binary.Type.LessThanOrEqual)
                                        .withPrefix(binary.getPrefix());
                            }
                        }
                    }
                }
                return super.visitBinary(binary, ctx);
            }

            private J newIsEmptyCall(J.MethodInvocation method, JavaCoordinates coordinates, boolean negate) {
                JavaTemplate isEmpty = JavaTemplate.builder("#{}#{any(java.util.Collection)}.isEmpty()").build();
                if (method.getSelect() == null) {
                    J.Identifier this_ = JavaElementFactory.newThis(requireNonNull(method.getMethodType()).getDeclaringType());
                    J isEmptyCall = isEmpty.apply(getCursor(), coordinates, negate ? "!" : "", this_);
                    if (negate) {
                        return ((J.Unary) isEmptyCall).withExpression(((J.MethodInvocation) ((J.Unary) isEmptyCall).getExpression()).withSelect(null));
                    }
                    return ((J.MethodInvocation) isEmptyCall).withSelect(null);
                }
                return isEmpty.apply(getCursor(), coordinates, negate ? "!" : "", method.getSelect());
            }
        });
    }

    // `isEmpty()` of the superclass can call the `size()` that this class overrides, unlike `super.size()`
    private static boolean isSuper(@Nullable Expression select) {
        return select instanceof J.Identifier && "super".equals(((J.Identifier) select).getSimpleName()) ||
               select instanceof J.FieldAccess && "super".equals(((J.FieldAccess) select).getSimpleName());
    }

    private static boolean isZero(Expression expression) {
        return expression instanceof J.Literal && Objects.equals(0, ((J.Literal) expression).getValue());
    }

    private static boolean isOne(Expression expression) {
        return expression instanceof J.Literal && Objects.equals(1, ((J.Literal) expression).getValue());
    }

}
