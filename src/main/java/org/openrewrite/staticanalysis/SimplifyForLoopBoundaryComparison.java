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
import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.staticanalysis.javascript.JavascriptFileChecker;

public class SimplifyForLoopBoundaryComparison extends Recipe {

    @Getter
    final String displayName = "Simplify `for` loop boundary comparisons";

    @Getter
    final String description = "Replace `<=` with `<` in for loop conditions by adjusting the comparison operands. " +
            "For example, `i <= n - 1` simplifies to `i < n`, and `i <= n` becomes `i < n + 1`.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(Preconditions.not(new JavascriptFileChecker<>()), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.Binary visitBinary(J.Binary binary, ExecutionContext ctx) {
                binary = super.visitBinary(binary, ctx);

                if (binary.getOperator() != J.Binary.Type.LessThanOrEqual ||
                    !isIntegralType(binary.getLeft().getType()) ||
                    !isIntegralType(binary.getRight().getType()) ||
                    getCursor().firstEnclosing(J.ForLoop.Control.class) == null) {
                    return binary;
                }

                // Try adjusting right-side arithmetic directly (no parentheses)
                if (binary.getRight() instanceof J.Binary) {
                    J.Binary result = tryAdjustRight(binary, (J.Binary) binary.getRight());
                    if (result != null) {
                        return result;
                    }
                }

                // Try adjusting left-side addition directly (no parentheses)
                if (binary.getLeft() instanceof J.Binary) {
                    J.Binary result = tryAdjustLeft(binary, (J.Binary) binary.getLeft());
                    if (result != null) {
                        return result;
                    }
                }

                // Handle parenthesized subtraction on right: i <= (n - 1) → i < n
                Expression unwrappedRight = binary.getRight().unwrap();
                if (unwrappedRight != binary.getRight() && unwrappedRight instanceof J.Binary) {
                    J.Binary rightArith = (J.Binary) unwrappedRight;
                    if (rightArith.getOperator() == J.Binary.Type.Subtraction && isIntLiteral(rightArith.getRight(), 1)) {
                        return binary.withOperator(J.Binary.Type.LessThan)
                                .withRight(rightArith.getLeft().withPrefix(binary.getRight().getPrefix()));
                    }
                }

                // Handle parenthesized addition on left: (i + 1) <= n → i < n
                Expression unwrappedLeft = binary.getLeft().unwrap();
                if (unwrappedLeft != binary.getLeft() && unwrappedLeft instanceof J.Binary) {
                    J.Binary leftArith = (J.Binary) unwrappedLeft;
                    if (leftArith.getOperator() == J.Binary.Type.Addition) {
                        if (isIntLiteral(leftArith.getRight(), 1)) {
                            return binary.withOperator(J.Binary.Type.LessThan)
                                    .withLeft(leftArith.getLeft().withPrefix(binary.getLeft().getPrefix()));
                        }
                        if (isIntLiteral(leftArith.getLeft(), 1)) {
                            return binary.withOperator(J.Binary.Type.LessThan)
                                    .withLeft(leftArith.getRight().withPrefix(binary.getLeft().getPrefix()));
                        }
                    }
                }

                // `i < Integer.MAX_VALUE + 1` would overflow and never hold
                if (isMaxValue(unwrappedRight)) {
                    return binary;
                }

                // General fallback: A <= B → A < B + 1
                return JavaTemplate.apply("#{any()} < #{any()} + 1", getCursor(), binary.getCoordinates().replace(), binary.getLeft(), binary.getRight());
            }

            private J.@Nullable Binary tryAdjustRight(J.Binary binary, J.Binary rightArith) {
                if (rightArith.getOperator() == J.Binary.Type.Subtraction) {
                    Long val = getLiteralValue(rightArith.getRight());
                    if (val != null && val >= 1) {
                        if (val == 1) {
                            return binary.withOperator(J.Binary.Type.LessThan)
                                    .withRight(rightArith.getLeft().withPrefix(binary.getRight().getPrefix()));
                        }
                        return binary.withOperator(J.Binary.Type.LessThan)
                                .withRight(rightArith.withRight(
                                        withNewValue((J.Literal) rightArith.getRight(), val - 1)));
                    }
                }
                if (rightArith.getOperator() == J.Binary.Type.Addition) {
                    Long val = getLiteralValue(rightArith.getRight());
                    if (val != null && !isMaxValue(rightArith.getRight())) {
                        return binary.withOperator(J.Binary.Type.LessThan)
                                .withRight(rightArith.withRight(
                                        withNewValue((J.Literal) rightArith.getRight(), val + 1)));
                    }
                    val = getLiteralValue(rightArith.getLeft());
                    if (val != null && !isMaxValue(rightArith.getLeft())) {
                        return binary.withOperator(J.Binary.Type.LessThan)
                                .withRight(rightArith.withLeft(
                                        withNewValue((J.Literal) rightArith.getLeft(), val + 1)));
                    }
                }
                return null;
            }

            private J.@Nullable Binary tryAdjustLeft(J.Binary binary, J.Binary leftArith) {
                if (leftArith.getOperator() != J.Binary.Type.Addition) {
                    return null;
                }
                Long val = getLiteralValue(leftArith.getRight());
                if (val != null && val >= 1) {
                    if (val == 1) {
                        return binary.withOperator(J.Binary.Type.LessThan)
                                .withLeft(leftArith.getLeft().withPrefix(binary.getLeft().getPrefix()));
                    }
                    return binary.withOperator(J.Binary.Type.LessThan)
                            .withLeft(leftArith.withRight(
                                    withNewValue((J.Literal) leftArith.getRight(), val - 1)));
                }
                val = getLiteralValue(leftArith.getLeft());
                if (val != null && val >= 1) {
                    if (val == 1) {
                        return binary.withOperator(J.Binary.Type.LessThan)
                                .withLeft(leftArith.getRight().withPrefix(binary.getLeft().getPrefix()));
                    }
                    return binary.withOperator(J.Binary.Type.LessThan)
                            .withLeft(leftArith.withLeft(
                                    withNewValue((J.Literal) leftArith.getLeft(), val - 1)));
                }
                return null;
            }

            private @Nullable Long getLiteralValue(Expression expr) {
                if (expr instanceof J.Literal) {
                    Object value = ((J.Literal) expr).getValue();
                    if (value instanceof Integer || value instanceof Long) {
                        return ((Number) value).longValue();
                    }
                }
                return null;
            }

            private boolean isIntLiteral(Expression expr, int expected) {
                Long val = getLiteralValue(expr);
                return val != null && val == expected;
            }

            private boolean isMaxValue(Expression expr) {
                if (expr instanceof J.Literal) {
                    Object value = ((J.Literal) expr).getValue();
                    return value instanceof Integer && (Integer) value == Integer.MAX_VALUE ||
                           value instanceof Long && (Long) value == Long.MAX_VALUE;
                }
                JavaType.Variable field = expr instanceof J.FieldAccess ? ((J.FieldAccess) expr).getName().getFieldType() :
                        expr instanceof J.Identifier ? ((J.Identifier) expr).getFieldType() : null;
                return field != null && "MAX_VALUE".equals(field.getName()) &&
                       (TypeUtils.isOfClassType(field.getOwner(), "java.lang.Integer") ||
                        TypeUtils.isOfClassType(field.getOwner(), "java.lang.Long"));
            }

            private J.Literal withNewValue(J.Literal literal, long newValue) {
                if (literal.getValue() instanceof Long) {
                    return literal.withValue(newValue).withValueSource(newValue + "L");
                }
                return literal.withValue((int) newValue).withValueSource(String.valueOf(newValue));
            }

            private boolean isIntegralType(@Nullable JavaType type) {
                JavaType.Primitive p = TypeUtils.asPrimitive(type);
                return p == JavaType.Primitive.Int || p == JavaType.Primitive.Long ||
                       p == JavaType.Primitive.Short || p == JavaType.Primitive.Byte ||
                       p == JavaType.Primitive.Char;
            }
        });
    }
}
