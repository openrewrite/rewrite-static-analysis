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
import org.openrewrite.Cursor;
import org.openrewrite.Tree;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Repeated reads and conventional getters, with visible effectful getter bodies excluded. */
final class RepeatableNullCheck {
    private RepeatableNullCheck() {
    }

    static boolean isRepeatable(Expression expression, Cursor cursor) {
        return isRepeatable(expression, cursor, new HashSet<>());
    }

    private static boolean isRepeatable(Expression expression, Cursor cursor, Set<String> inspecting) {
        Expression e = expression.unwrap();
        if (e instanceof J.Literal || e instanceof J.Identifier) {
            return true;
        }
        if (e instanceof J.FieldAccess) {
            J.FieldAccess field = (J.FieldAccess) e;
            return isRepeatable(field.getTarget(), cursor, inspecting);
        }
        if (e instanceof J.TypeCast) {
            return isRepeatable(((J.TypeCast) e).getExpression(), cursor, inspecting);
        }
        if (e instanceof J.ArrayAccess) {
            J.ArrayAccess access = (J.ArrayAccess) e;
            return isRepeatable(access.getIndexed(), cursor, inspecting) &&
                    isRepeatable(access.getDimension().getIndex(), cursor, inspecting);
        }
        if (e instanceof J.Unary) {
            J.Unary unary = (J.Unary) e;
            return !unary.getOperator().isModifying() &&
                    isRepeatable(unary.getExpression(), cursor, inspecting);
        }
        if (e instanceof J.Binary) {
            J.Binary binary = (J.Binary) e;
            // String concatenation can invoke user-defined toString methods.
            return !(binary.getOperator() == J.Binary.Type.Addition && TypeUtils.isString(binary.getType())) &&
                    isRepeatable(binary.getLeft(), cursor, inspecting) &&
                    isRepeatable(binary.getRight(), cursor, inspecting);
        }
        if (e instanceof J.Ternary) {
            J.Ternary ternary = (J.Ternary) e;
            return isRepeatable(ternary.getCondition(), cursor, inspecting) &&
                    isRepeatable(ternary.getTruePart(), cursor, inspecting) &&
                    isRepeatable(ternary.getFalsePart(), cursor, inspecting);
        }
        if (!(e instanceof J.MethodInvocation)) {
            return false;
        }
        J.MethodInvocation call = (J.MethodInvocation) e;
        String name = call.getSimpleName();
        boolean getterName = name.length() > 3 && name.startsWith("get") && Character.isUpperCase(name.charAt(3)) ||
                name.length() > 2 && name.startsWith("is") && Character.isUpperCase(name.charAt(2));
        if (!getterName || call.getArguments().stream().anyMatch(argument -> !(argument instanceof J.Empty)) ||
                call.getSelect() != null && !isRepeatable(call.getSelect(), cursor, inspecting)) {
            return false;
        }
        JavaType.Method called = call.getMethodType();
        J.CompilationUnit cu = cursor.firstEnclosing(J.CompilationUnit.class);
        if (called == null || cu == null) {
            return true;
        }
        AtomicReference<J.MethodDeclaration> visible = new AtomicReference<>();
        new JavaIsoVisitor<AtomicReference<J.MethodDeclaration>>() {
            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method,
                                                              AtomicReference<J.MethodDeclaration> found) {
                JavaType.Method declared = method.getMethodType();
                if (declared != null && declared.getName().equals(called.getName()) &&
                        declared.getParameterTypes().isEmpty() &&
                        declared.getDeclaringType().getFullyQualifiedName().equals(
                                called.getDeclaringType().getFullyQualifiedName())) {
                    found.set(method);
                    return method;
                }
                return super.visitMethodDeclaration(method, found);
            }
        }.visit(cu, visible);
        J.MethodDeclaration method = visible.get();
        if (method == null || method.getBody() == null) {
            // Getter names retain their established convention when no implementation is visible.
            return true;
        }
        String key = called.getDeclaringType().getFullyQualifiedName() + "." + name;
        if (!inspecting.add(key)) {
            return false;
        }
        try {
            AtomicBoolean effects = new AtomicBoolean();
            new JavaIsoVisitor<AtomicBoolean>() {
                @Override
                public J.MethodInvocation visitMethodInvocation(J.MethodInvocation invocation, AtomicBoolean found) {
                    if (!isRepeatable(invocation, cursor, inspecting)) {
                        found.set(true);
                    }
                    return invocation;
                }

                @Override
                public J.Assignment visitAssignment(J.Assignment assignment, AtomicBoolean found) {
                    found.set(true);
                    return assignment;
                }

                @Override
                public J.AssignmentOperation visitAssignmentOperation(J.AssignmentOperation assignment, AtomicBoolean found) {
                    found.set(true);
                    return assignment;
                }

                @Override
                public J.NewClass visitNewClass(J.NewClass newClass, AtomicBoolean found) {
                    found.set(true);
                    return newClass;
                }

                @Override
                public J.NewArray visitNewArray(J.NewArray newArray, AtomicBoolean found) {
                    found.set(true);
                    return newArray;
                }

                @Override
                public J.Unary visitUnary(J.Unary unary, AtomicBoolean found) {
                    if (unary.getOperator().isModifying()) {
                        found.set(true);
                        return unary;
                    }
                    return super.visitUnary(unary, found);
                }

                @Override
                public J.Binary visitBinary(J.Binary binary, AtomicBoolean found) {
                    if (binary.getOperator() == J.Binary.Type.Addition && TypeUtils.isString(binary.getType())) {
                        found.set(true);
                        return binary;
                    }
                    return super.visitBinary(binary, found);
                }

                @Override
                public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration declaration, AtomicBoolean found) {
                    return declaration;
                }

                @Override
                public @Nullable J visit(@Nullable Tree tree, AtomicBoolean found) {
                    return found.get() ? (J) tree : super.visit(tree, found);
                }
            }.visit(method.getBody(), effects);
            return !effects.get();
        } finally {
            inspecting.remove(key);
        }
    }
}
