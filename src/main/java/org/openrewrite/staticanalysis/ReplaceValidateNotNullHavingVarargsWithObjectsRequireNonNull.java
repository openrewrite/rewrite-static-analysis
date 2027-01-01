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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;

import java.util.List;

import static java.util.Arrays.asList;
import static java.util.Collections.nCopies;
import static java.util.stream.Collectors.toList;

@EqualsAndHashCode(callSuper = false)
@Value
public class ReplaceValidateNotNullHavingVarargsWithObjectsRequireNonNull extends Recipe {
    private static final MethodMatcher VALIDATE_NOTNULL = new MethodMatcher("org.apache.commons.lang3.Validate notNull(Object, String, Object[])");

    String displayName = "Replace varargs `org.apache.commons.lang3.Validate#notNull` with `Objects#requireNonNull`";

    String description = "Replace `org.apache.commons.lang3.Validate.notNull(Object, String, Object[])` with `Objects.requireNonNull(Object, String)`, " +
            "or with `Objects.requireNonNull(Object, Supplier<String>)` to format the message lazily when format arguments are passed.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(VALIDATE_NOTNULL), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                if (!VALIDATE_NOTNULL.matches(mi)) {
                    return mi;
                }

                List<Expression> arguments = mi.getArguments();
                if (arguments.size() > 2 && !canMoveIntoLambda(method.getArguments().subList(1, arguments.size()))) {
                    return mi;
                }
                String template = arguments.size() == 2 ?
                        "Objects.requireNonNull(#{any()}, #{any(java.lang.String)})" :
                        String.format("Objects.requireNonNull(#{any()}, () -> String.format(#{any(java.lang.String)}, %s))",
                        String.join(", ", nCopies(arguments.size() - 2, "#{any()}")));


                maybeRemoveImport("org.apache.commons.lang3.Validate");
                maybeAddImport("java.util.Objects");

                mi = JavaTemplate.builder(template)
                        .contextSensitive()
                        .imports("java.util.Objects")
                        .build().apply(updateCursor(mi), mi.getCoordinates().replace(), arguments.toArray());

                if (arguments.size() == 2) {
                    return maybeAutoFormat(mi, mi.withArguments(
                            ListUtils.map(mi.getArguments(), (a, b) -> b.withPrefix(arguments.get(a).getPrefix()))), ctx);
                }

                // Retain comments and whitespace around lambda arguments
                J.Lambda lambda = (J.Lambda) mi.getArguments().get(1);
                J.MethodInvocation stringFormatMi = (J.MethodInvocation) lambda.getBody();

                stringFormatMi = stringFormatMi.withArguments(
                        ListUtils.map(stringFormatMi.getArguments(), (a, b) -> b.withPrefix(arguments.get(a + 1).getPrefix())));

                lambda = maybeAutoFormat(lambda, lambda.withBody(stringFormatMi), ctx, getCursor());
                return maybeAutoFormat(mi, mi.withArguments(asList(arguments.get(0), lambda)), ctx);
            }

            /**
             * Java computes the arguments of the message on every call, and the lambda only when the object is null.
             */
            private boolean canMoveIntoLambda(List<Expression> messageArguments) {
                return messageArguments.stream().noneMatch(SideEffects::mayHaveSideEffects) &&
                       Scope.lambdaCanCapture(messageArguments.stream()
                               .map(argument -> Scope.cursorTo(getCursor(), argument))
                               .collect(toList()));
            }
        });
    }
}
