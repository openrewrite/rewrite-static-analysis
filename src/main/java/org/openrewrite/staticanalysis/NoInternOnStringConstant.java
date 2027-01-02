/*
 * Copyright 2026 the original author or authors.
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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;

import java.time.Duration;

public class NoInternOnStringConstant extends Recipe {
    private static final MethodMatcher INTERN = new MethodMatcher("java.lang.String intern()");

    @Getter
    final String displayName = "Unnecessary `String#intern()` on a compile-time constant";

    @Getter
    final String description = "Remove `String#intern()` calls on string literals, text blocks and concatenations of literals. " +
            "The JVM already interns every compile-time constant string, so the call returns the same instance and only adds noise.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(INTERN), new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);
                // A bare `"a".intern();` statement cannot become `"a";`, which would not compile
                if (INTERN.matches(mi) && isCompileTimeConstant(mi.getSelect()) &&
                        !StatementRemoval.needsStatementExpression(getCursor())) {
                    return mi.getSelect().withPrefix(mi.getPrefix());
                }
                return mi;
            }
        });
    }

    private static boolean isCompileTimeConstant(Expression expression) {
        if (expression instanceof J.Literal) {
            return ((J.Literal) expression).getValue() != null;
        }
        if (expression instanceof J.Parentheses) {
            J inner = ((J.Parentheses<?>) expression).getTree();
            return inner instanceof Expression && isCompileTimeConstant((Expression) inner);
        }
        if (expression instanceof J.Binary) {
            J.Binary binary = (J.Binary) expression;
            return binary.getOperator() == J.Binary.Type.Addition &&
                    isCompileTimeConstant(binary.getLeft()) &&
                    isCompileTimeConstant(binary.getRight());
        }
        return false;
    }
}
