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
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JLeftPadded;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.ruby.RubyFileChecker;

import java.time.Duration;

public class PreferIncrementOperator extends Recipe {

    @Getter
    final String displayName = "Prefer increment/decrement and compound assignment operators";

    @Getter
    final String description = "Prefer the use of increment and decrement operators (`++`, `--`, `+=`, `-=`) over their more verbose equivalents.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(Preconditions.not(new RubyFileChecker<>()), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = super.visitBlock(block, ctx);

                return b.withStatements(ListUtils.map(b.getStatements(), statement -> {
                    if (statement instanceof J.Assignment) {
                        J.Assignment assignment = (J.Assignment) statement;

                        if (assignment.getAssignment() instanceof J.Binary) {
                            Expression variable = assignment.getVariable();
                            J.Binary binary = (J.Binary) assignment.getAssignment();

                            // `a[i++] = a[i++] + 1` evaluates the target twice, and `a[i++]++` once
                            if ((binary.getOperator() == J.Binary.Type.Addition || binary.getOperator() == J.Binary.Type.Subtraction) &&
                                    !SideEffects.mayHaveSideEffects(variable)) {
                                Expression binaryLeft = binary.getLeft();

                                if (SemanticallyEqual.areEqual(variable, binaryLeft)) {
                                    Expression right = binary.getRight();

                                    if (right instanceof J.Literal) {
                                        J.Literal literal = (J.Literal) right;
                                        if (literal.getValue() instanceof Integer && (Integer) literal.getValue() == 1 &&
                                        !TypeUtils.isString(variable.getType())) {
                                            J.Unary.Type unaryType = binary.getOperator() == J.Binary.Type.Addition ?
                                                    J.Unary.Type.PostIncrement : J.Unary.Type.PostDecrement;

                                            return new J.Unary(
                                                    Tree.randomId(),
                                                    assignment.getPrefix(),
                                                    assignment.getMarkers(),
                                                    new JLeftPadded<>(Space.EMPTY, unaryType, Markers.EMPTY),
                                                    variable.withPrefix(Space.EMPTY),
                                                    assignment.getType()
                                            );
                                        }
                                    }

                                    J.AssignmentOperation.Type opType = binary.getOperator() == J.Binary.Type.Addition ?
                                            J.AssignmentOperation.Type.Addition : J.AssignmentOperation.Type.Subtraction;

                                    return new J.AssignmentOperation(
                                            Tree.randomId(),
                                            assignment.getPrefix(),
                                            assignment.getMarkers(),
                                            variable.withPrefix(Space.EMPTY),
                                            new JLeftPadded<>(Space.SINGLE_SPACE, opType, Markers.EMPTY),
                                            right.withPrefix(Space.SINGLE_SPACE),
                                            assignment.getType()
                                    );
                                }

                                Expression remainder = extractRemainderFromLeftSpine(binary, variable);
                                if (remainder != null) {
                                    return new J.AssignmentOperation(
                                            Tree.randomId(),
                                            assignment.getPrefix(),
                                            assignment.getMarkers(),
                                            variable.withPrefix(Space.EMPTY),
                                            new JLeftPadded<>(Space.SINGLE_SPACE, J.AssignmentOperation.Type.Addition, Markers.EMPTY),
                                            remainder.withPrefix(Space.SINGLE_SPACE),
                                            assignment.getType()
                                    );
                                }
                            }
                        }
                    }

                    return statement;
                }));
            }
        });
    }

    private static Expression extractRemainderFromLeftSpine(J.Binary binary, Expression variable) {
        Expression left = binary.getLeft();
        if (left instanceof J.Binary) {
            J.Binary leftBinary = (J.Binary) left;
            if (leftBinary.getOperator() == J.Binary.Type.Addition || leftBinary.getOperator() == J.Binary.Type.Subtraction) {
                Expression remainder = extractRemainderFromLeftSpine(leftBinary, variable);
                if (remainder != null) {
                    return binary.withLeft(remainder);
                }
            }
        } else if (SemanticallyEqual.areEqual(variable, left) && binary.getOperator() == J.Binary.Type.Addition &&
                   canAddFirst(variable.getType(), binary.getRight().getType())) {
            return binary.getRight().withPrefix(Space.EMPTY);
        }
        return null;
    }

    /**
     * `x = x + a + b` adds `a` to `x` first, and `x += a + b` adds `a` to `b` first. The two agree only where `a + b` is
     * computed in the type of `x`: `s + 1 + 2` appends "12" to a String and not "3", an `int` sum can overflow before it
     * is widened to a `long`, and floating point sums round differently.
     */
    private static boolean canAddFirst(@Nullable JavaType variable, @Nullable JavaType firstOperand) {
        if (TypeUtils.isString(variable)) {
            return TypeUtils.isString(firstOperand);
        }
        if (variable == JavaType.Primitive.Long) {
            return firstOperand == JavaType.Primitive.Long;
        }
        return variable == JavaType.Primitive.Int &&
               (firstOperand == JavaType.Primitive.Int || firstOperand == JavaType.Primitive.Short ||
                firstOperand == JavaType.Primitive.Byte || firstOperand == JavaType.Primitive.Char);
    }
}
