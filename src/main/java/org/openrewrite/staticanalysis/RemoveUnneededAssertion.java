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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.RemoveMethodInvocationsVisitor;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.marker.SearchResult;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.openrewrite.staticanalysis.SideEffects.mayHaveSideEffects;

public class RemoveUnneededAssertion extends Recipe {
    // Junit Jupiter
    private static final MethodMatcher JUNIT_JUPITER_ASSERT_TRUE_MATCHER = new MethodMatcher("org.junit.jupiter.api.Assertions assertTrue(..)");
    private static final MethodMatcher JUNIT_JUPITER_ASSERT_FALSE_MATCHER = new MethodMatcher("org.junit.jupiter.api.Assertions assertFalse(..)");

    // Junit 4
    private static final MethodMatcher JUNIT_ASSERT_TRUE_MATCHER = new MethodMatcher("org.junit.Assert assertTrue(boolean)");
    private static final MethodMatcher JUNIT_ASSERT_FALSE_MATCHER = new MethodMatcher("org.junit.Assert assertFalse(boolean)");
    private static final MethodMatcher JUNIT_ASSERT_MESSAGE_TRUE_MATCHER = new MethodMatcher("org.junit.Assert assertTrue(String, boolean)");
    private static final MethodMatcher JUNIT_ASSERT_MESSAGE_FALSE_MATCHER = new MethodMatcher("org.junit.Assert assertFalse(String, boolean)");

    // TestNG
    private static final MethodMatcher TEST_NG_ASSERT_TRUE_MATCHER = new MethodMatcher("org.testng.Assert assertTrue(..)");
    private static final MethodMatcher TEST_NG_ASSERT_FALSE_MATCHER = new MethodMatcher("org.testng.Assert assertFalse(..)");

    @Getter
    final String displayName = "Remove unneeded assertions";

    @Getter
    final String description = "Remove unneeded assertions like `assert true`, `assertTrue(true)`, or `assertFalse(false)`.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        TreeVisitor<?, ExecutionContext> constraints = Preconditions.or(
                new UsesMethod<>(JUNIT_JUPITER_ASSERT_TRUE_MATCHER),
                new UsesMethod<>(JUNIT_JUPITER_ASSERT_FALSE_MATCHER),
                new UsesMethod<>(JUNIT_ASSERT_TRUE_MATCHER),
                new UsesMethod<>(JUNIT_ASSERT_FALSE_MATCHER),
                new UsesMethod<>(JUNIT_ASSERT_MESSAGE_TRUE_MATCHER),
                new UsesMethod<>(JUNIT_ASSERT_MESSAGE_FALSE_MATCHER),
                new UsesMethod<>(TEST_NG_ASSERT_TRUE_MATCHER),
                new UsesMethod<>(TEST_NG_ASSERT_FALSE_MATCHER),
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.Assert visitAssert(J.Assert _assert, ExecutionContext ctx) {
                        if (J.Literal.isLiteralValue(_assert.getCondition(), true)) {
                            return SearchResult.found(_assert);
                        }
                        return _assert;
                    }
                }
        );

        Predicate<List<Expression>> isTrue = args -> J.Literal.isLiteralValue(args.get(0), true) && isSafeToDrop(args);
        Predicate<List<Expression>> isFalse = args -> J.Literal.isLiteralValue(args.get(0), false) && isSafeToDrop(args);

        Map<MethodMatcher, Predicate<List<Expression>>> matchers = new HashMap<>();
        matchers.put(JUNIT_JUPITER_ASSERT_TRUE_MATCHER, isTrue);
        matchers.put(JUNIT_JUPITER_ASSERT_FALSE_MATCHER, isFalse);
        matchers.put(JUNIT_ASSERT_TRUE_MATCHER, isTrue);
        matchers.put(JUNIT_ASSERT_FALSE_MATCHER, isFalse);
        matchers.put(JUNIT_ASSERT_MESSAGE_TRUE_MATCHER, args -> J.Literal.isLiteralValue(args.get(1), true) && isSafeToDrop(args));
        matchers.put(JUNIT_ASSERT_MESSAGE_FALSE_MATCHER, args -> J.Literal.isLiteralValue(args.get(1), false) && isSafeToDrop(args));
        matchers.put(TEST_NG_ASSERT_TRUE_MATCHER, isTrue);
        matchers.put(TEST_NG_ASSERT_FALSE_MATCHER, isFalse);

        return Preconditions.check(constraints, new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitCompilationUnit(J.CompilationUnit compilationUnit, ExecutionContext ctx) {
                J.CompilationUnit cu = (J.CompilationUnit) super.visitCompilationUnit(compilationUnit, ctx);
                return new RemoveMethodInvocationsVisitor(matchers)
                        .visitNonNull(cu, ctx, getCursor().getParentOrThrow());
            }

            @Override
            public @Nullable J visitAssert(J.Assert _assert, ExecutionContext ctx) {
                if (J.Literal.isLiteralValue(_assert.getCondition(), true)) {
                    return StatementRemoval.remove(getCursor(), _assert);
                }
                return super.visitAssert(_assert, ctx);
            }
        });
    }

    /**
     * Java computes the message also when the assertion passes, so what that does must not get lost. The body of a
     * lambda does not run then.
     */
    private static boolean isSafeToDrop(List<Expression> arguments) {
        return arguments.stream().allMatch(argument -> argument instanceof J.Lambda || !mayHaveSideEffects(argument));
    }
}
