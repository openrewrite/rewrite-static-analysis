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
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalUnit;

public class SimplifyDurationCreationUnits extends Recipe {

    private enum DurationUnits {
        // order is important; factors are tried in this order (largest-to-smallest)
        // (the Java spec states that `.values()` uses declaration order)
        DAYS("ofDays", ChronoUnit.DAYS),
        HOURS("ofHours", ChronoUnit.HOURS),
        MINUTES("ofMinutes", ChronoUnit.MINUTES),
        SECONDS("ofSeconds", ChronoUnit.SECONDS),
        MILLIS("ofMillis", ChronoUnit.MILLIS);

        final String methodName;
        final long millisFactor;
        final MethodMatcher methodMatcher;

        DurationUnits(String methodName, TemporalUnit unit) {
            this.methodName = methodName;
            this.millisFactor = Duration.of(1, unit).toMillis();
            this.methodMatcher = new MethodMatcher("java.time.Duration " + methodName + "(long)");
        }
    }

    @Getter
    final String displayName = "Simplify `java.time.Duration` units";

    @Getter
    final String description = "Simplifies `java.time.Duration` units to be more human-readable, " +
            "such as `Duration.ofMillis(5000)` to `Duration.ofSeconds(5)`, and `Duration.ofMillis(seconds * 1000)` to `Duration.ofSeconds(seconds)`.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>("java.time.Duration of*(long)"), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                method = super.visitMethodInvocation(method, ctx);

                DurationUnits invocationUnits = null;
                for (DurationUnits maybeUnit : DurationUnits.values()) {
                    if (maybeUnit.methodMatcher.matches(method)) {
                        invocationUnits = maybeUnit;
                        break;
                    }
                }

                if (invocationUnits == null) {
                    return method;
                }

                Long invocationUnitCount = getConstantIntegralValue(method.getArguments().get(0));
                if (invocationUnitCount == null) {
                    return dropUnitConversionFactor(method, invocationUnits, ctx);
                }
                if (invocationUnitCount == 0L) {
                    return method;
                }

                long millis = invocationUnitCount * invocationUnits.millisFactor;
                DurationUnits simplifiedUnits = null;
                for (DurationUnits maybeUnit : DurationUnits.values()) {
                    if (millis % maybeUnit.millisFactor == 0) {
                        simplifiedUnits = maybeUnit;
                        break;
                    }
                }

                if (simplifiedUnits == null || simplifiedUnits == invocationUnits) {
                    return method;
                }

                return changeUnits(method, simplifiedUnits, "#{}(#{})", millis / simplifiedUnits.millisFactor, ctx);
            }

            private J.MethodInvocation dropUnitConversionFactor(J.MethodInvocation method, DurationUnits invocationUnits, ExecutionContext ctx) {
                // Kotlin does not widen the remaining `Int` to the `Long` parameter
                if (getCursor().firstEnclosing(J.CompilationUnit.class) == null) {
                    return method;
                }

                // Only peel constants off the outside: `1000L * a * b` as `a * b` could overflow an `int`
                Expression amount = method.getArguments().get(0);
                long millis = invocationUnits.millisFactor;
                while (amount instanceof J.Binary && ((J.Binary) amount).getOperator() == J.Binary.Type.Multiplication) {
                    J.Binary product = (J.Binary) amount;
                    Long left = getConstantIntegralValue(product.getLeft());
                    Long right = getConstantIntegralValue(product.getRight());
                    if (left == null && right == null) {
                        break;
                    }
                    millis *= right == null ? left : right;
                    amount = right == null ? product.getRight() : product.getLeft();
                }

                for (DurationUnits unit : DurationUnits.values()) {
                    if (unit != invocationUnits && unit.millisFactor == millis) {
                        return changeUnits(method, unit, "#{}(#{any(long)})", amount.unwrap(), ctx);
                    }
                }
                return method;
            }

            private J.MethodInvocation changeUnits(J.MethodInvocation method, DurationUnits units, String template, Object amount, ExecutionContext ctx) {
                if (method.getSelect() == null) {
                    maybeAddImport("java.time.Duration", units.methodName);
                    maybeRemoveImport("java.time.Duration." + method.getSimpleName());
                }
                return maybeAutoFormat(
                        method,
                        JavaTemplate.builder(template).contextSensitive().build()
                                .apply(updateCursor(method), method.getCoordinates().replaceMethod(), units.methodName, amount),
                        ctx
                );
            }
        });
    }

    public static @Nullable Long getConstantIntegralValue(Expression expression) {
        expression = expression.unwrap();
        if (expression instanceof J.Literal) {
            J.Literal literal = (J.Literal) expression;
            if (literal.getType() != JavaType.Primitive.Int && literal.getType() != JavaType.Primitive.Long) {
                return null;
            }
            Object value = literal.getValue();
            if (value instanceof Number) {
                return ((Number) value).longValue();
            }
        } else if (expression instanceof J.Binary) {
            J.Binary binary = (J.Binary) expression;
            if (binary.getOperator() != J.Binary.Type.Multiplication) {
                return null;
            }

            Long left = getConstantIntegralValue(binary.getLeft());
            if (left == null) {
                return null;
            }

            Long right = getConstantIntegralValue(binary.getRight());
            if (right == null) {
                return null;
            }

            return left * right;
        }
        return null;
    }
}
