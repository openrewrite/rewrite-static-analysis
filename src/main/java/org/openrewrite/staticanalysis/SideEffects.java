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

import org.jspecify.annotations.Nullable;
import org.openrewrite.Tree;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * Whether evaluating an expression might do something observable beyond producing its value. Recipes that
 * delete an expression, or that stop evaluating one, are only correct when the answer is {@code false}.
 * <p>
 * Deliberately conservative: any method invocation, constructor call, assignment or increment counts, since
 * whether those are pure cannot be decided from the LST alone. {@link org.openrewrite.java.tree.Expression#getSideEffects()}
 * is not used here because it reports only the side effects of the expression's own node type, and so misses
 * those nested inside a ternary or a lambda.
 */
final class SideEffects {

    private SideEffects() {
    }

    static boolean mayHaveSideEffects(@Nullable J tree) {
        return mayHaveSideEffects(tree, method -> false);
    }

    /**
     * As {@link #mayHaveSideEffects(J)}, where a method invocation that {@code pure} accepts has no side effects itself.
     */
    static boolean mayHaveSideEffects(@Nullable J tree, Predicate<J.MethodInvocation> pure) {
        if (tree == null) {
            return false;
        }
        return new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean result) {
                if (pure.test(method)) {
                    return super.visitMethodInvocation(method, result);
                }
                result.set(true);
                return method;
            }

            @Override
            public J.Assignment visitAssignment(J.Assignment assignment, AtomicBoolean result) {
                result.set(true);
                return assignment;
            }

            @Override
            public J.AssignmentOperation visitAssignmentOperation(J.AssignmentOperation assignOp, AtomicBoolean result) {
                result.set(true);
                return assignOp;
            }

            @Override
            public J.Unary visitUnary(J.Unary unary, AtomicBoolean result) {
                switch (unary.getOperator()) {
                    case PreIncrement:
                    case PreDecrement:
                    case PostIncrement:
                    case PostDecrement:
                        result.set(true);
                        return unary;
                    default:
                        return super.visitUnary(unary, result);
                }
            }

            @Override
            public J.NewClass visitNewClass(J.NewClass newClass, AtomicBoolean result) {
                result.set(true);
                return newClass;
            }

            @Override
            public @Nullable J visit(@Nullable Tree t, AtomicBoolean result) {
                if (result.get()) {
                    return (J) t;
                }
                return super.visit(t, result);
            }
        }.reduce(tree, new AtomicBoolean(false)).get();
    }

    /**
     * Whether evaluating an expression can end in an exception that its operators throw themselves: an integer divided by
     * zero, an array index out of bounds, a failed cast, or a boxed {@code null} that is unboxed. An expression that no
     * longer runs no longer throws, and code that catches the exception sees the difference.
     * <p>
     * Calls, assignments and increments are not looked into, since they are side effects, which callers keep or refuse whole.
     * A field read through a {@code null} reference is not reported.
     */
    static boolean mayThrow(@Nullable Expression expression) {
        if (expression == null) {
            return false;
        }
        AtomicBoolean result = new AtomicBoolean(isBoxed(expression));
        new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public J.Binary visitBinary(J.Binary binary, AtomicBoolean found) {
                Expression left = binary.getLeft();
                Expression right = binary.getRight();
                switch (binary.getOperator()) {
                    case Division:
                    case Modulo:
                        if (!isFloatingPoint(binary.getType()) && !isNonZeroLiteral(right)) {
                            found.set(true);
                        }
                        break;
                    case Equal:
                    case NotEqual:
                        // Two references are compared as they are
                        if (isBoxed(left) != isBoxed(right) &&
                            left.getType() != JavaType.Primitive.Null && right.getType() != JavaType.Primitive.Null &&
                            (left.getType() instanceof JavaType.Primitive || right.getType() instanceof JavaType.Primitive)) {
                            found.set(true);
                        }
                        return super.visitBinary(binary, found);
                    default:
                        break;
                }
                if (isBoxed(left) || isBoxed(right)) {
                    found.set(true);
                }
                return super.visitBinary(binary, found);
            }

            @Override
            public J.Unary visitUnary(J.Unary unary, AtomicBoolean found) {
                if (unary.getOperator().isModifying()) {
                    return unary;
                }
                if (isBoxed(unary.getExpression())) {
                    found.set(true);
                }
                return super.visitUnary(unary, found);
            }

            @Override
            public J.ArrayAccess visitArrayAccess(J.ArrayAccess arrayAccess, AtomicBoolean found) {
                found.set(true);
                return arrayAccess;
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean found) {
                return method;
            }

            @Override
            public J.NewClass visitNewClass(J.NewClass newClass, AtomicBoolean found) {
                return newClass;
            }

            @Override
            public J.Assignment visitAssignment(J.Assignment assignment, AtomicBoolean found) {
                return assignment;
            }

            @Override
            public J.AssignmentOperation visitAssignmentOperation(J.AssignmentOperation assignOp, AtomicBoolean found) {
                return assignOp;
            }

            @Override
            public J.Lambda visitLambda(J.Lambda lambda, AtomicBoolean found) {
                return lambda;
            }

            @Override
            public J.TypeCast visitTypeCast(J.TypeCast typeCast, AtomicBoolean found) {
                if (!(typeCast.getExpression().getType() instanceof JavaType.Primitive)) {
                    found.set(true);
                }
                return super.visitTypeCast(typeCast, found);
            }
        }.visit(expression, result);
        return result.get();
    }

    private static boolean isBoxed(Expression expression) {
        JavaType.FullyQualified type = TypeUtils.asFullyQualified(expression.getType());
        return type != null && JavaType.Primitive.fromClassName(type.getFullyQualifiedName()) != null &&
               !TypeUtils.isString(type);
    }

    private static boolean isFloatingPoint(@Nullable JavaType type) {
        return type == JavaType.Primitive.Double || type == JavaType.Primitive.Float;
    }

    private static boolean isNonZeroLiteral(Expression expression) {
        Expression unwrapped = expression.unwrap();
        if (!(unwrapped instanceof J.Literal)) {
            return false;
        }
        Object value = ((J.Literal) unwrapped).getValue();
        return value instanceof Number ? ((Number) value).longValue() != 0 : value instanceof Character && (Character) value != 0;
    }
}
