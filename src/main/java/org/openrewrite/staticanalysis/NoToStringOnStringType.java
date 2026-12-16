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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.TypeUtils;

import java.time.Duration;
import java.util.Set;

import static java.util.Collections.singleton;

public class NoToStringOnStringType extends Recipe {
    private static final AnnotationMatcher BEFORE_TEMPLATE =
            new AnnotationMatcher("@com.google.errorprone.refaster.annotation.BeforeTemplate");
    private static final MethodMatcher TO_STRING = new MethodMatcher("java.lang.String toString()");
    private static final MethodMatcher TRIM = new MethodMatcher("java.lang.String trim()");
    private static final MethodMatcher VALUE_OF = new MethodMatcher("java.lang.String valueOf(..)");

    @Getter
    final String displayName = "Unnecessary `String#toString`";

    @Getter
    final String description = "Remove unnecessary `String#toString` invocations on objects which are already a string. " +
            "Calling `toString()` on something that is already a `String` is redundant and clutters the code.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1858");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(TO_STRING), new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                if (service(AnnotationService.class).getAllAnnotations(getCursor()).stream().anyMatch(BEFORE_TEMPLATE::matches)) {
                    return method;
                }
                return super.visitMethodDeclaration(method, ctx);
            }

            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);
                if (mi.getSelect() != null && TO_STRING.matches(mi) && isNeverNull(mi.getSelect()) &&
                        !StringConversion.createsConstantExpression(getCursor(), mi.getSelect()) &&
                        (!StatementRemoval.needsStatementExpression(getCursor()) ||
                        mi.getSelect() instanceof J.MethodInvocation || mi.getSelect() instanceof J.NewClass)) {
                    return mi.getSelect().withPrefix(mi.getPrefix());
                }
                return mi;
            }

            private boolean isNeverNull(Expression expression) {
                Expression e = expression.unwrap();
                if (e instanceof J.Literal) {
                    return ((J.Literal) e).getValue() instanceof String;
                }
                if (e instanceof J.NewClass) {
                    return TypeUtils.isString(e.getType());
                }
                if (e instanceof J.Binary) {
                    return ((J.Binary) e).getOperator() == J.Binary.Type.Addition && TypeUtils.isString(e.getType());
                }
                // These final String APIs return a nonnull String whenever they complete normally.
                return e instanceof J.MethodInvocation && (TO_STRING.matches(e) ||
                        TRIM.matches(e) ||
                        VALUE_OF.matches(e));
            }
        });
    }
}
