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

import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.tree.*;
import org.openrewrite.java.tree.J.FieldAccess;
import org.openrewrite.java.tree.J.Identifier;
import org.openrewrite.java.tree.JavaType.Method;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.kotlin.KotlinFileChecker;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static java.util.Collections.emptyList;
import static java.util.Objects.requireNonNull;

@Value
@EqualsAndHashCode(callSuper = false)
public class ExplicitThis extends Recipe {

    String displayName = "Use explicit `this.field` and `this.method()`";

    String description = "Add explicit `this.` prefix to field and method access.";

    Duration estimatedEffortPerOccurrence = Duration.ofSeconds(5);

    @RequiredArgsConstructor
    private static class ClassContext {
        final JavaType.FullyQualified type;
        final boolean isAnonymous;
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(Preconditions.not(new KotlinFileChecker<>()), new JavaVisitor<ExecutionContext>() {
            private boolean isStatic;
            private boolean isInsideFieldAccess;

            @Override
            public J visitFieldAccess(FieldAccess fieldAccess, ExecutionContext ctx) {
                boolean previousIsInsideFieldAccess = this.isInsideFieldAccess;
                this.isInsideFieldAccess = true;

                J result = super.visitFieldAccess(fieldAccess, ctx);

                this.isInsideFieldAccess = previousIsInsideFieldAccess;
                return result;
            }

            @Override
            public J visitIdentifier(Identifier identifier, ExecutionContext ctx) {
                Identifier id = (Identifier) super.visitIdentifier(identifier, ctx);

                if (this.isStatic) {
                    return id;
                }

                if (this.isInsideFieldAccess) {
                    return id;
                }

                JavaType.Variable fieldType = id.getFieldType();
                if (fieldType == null) {
                    return id;
                }

                if (!(fieldType.getOwner() instanceof JavaType.FullyQualified)) {
                    return id;
                }

                if (fieldType.hasFlags(Flag.Static)) {
                    return id;
                }

                String name = id.getSimpleName();
                if ("this".equals(name) || "super".equals(name)) {
                    return id;
                }

                if (mayBeConstant(fieldType)) {
                    return id;
                }

                if (isPartOfDeclaration() || isMethodInvocationName()) {
                    return id;
                }

                FieldAccess fieldAccess = createFieldAccess(id, (JavaType.FullyQualified) fieldType.getOwner());
                return fieldAccess != null ? fieldAccess : id;
            }

            @Override
            public J visitBlock(J.Block block, ExecutionContext ctx) {
                if (!block.isStatic()) {
                    return super.visitBlock(block, ctx);
                }

                boolean previousStatic = this.isStatic;
                this.isStatic = true;

                J.Block result = (J.Block) super.visitBlock(block, ctx);

                this.isStatic = previousStatic;
                return result;
            }

            @Override
            public J visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                boolean previousStatic = this.isStatic;

                if (method.hasModifier(J.Modifier.Type.Static)) {
                    this.isStatic = true;
                }

                J.MethodDeclaration result = (J.MethodDeclaration) super.visitMethodDeclaration(method, ctx);

                this.isStatic = previousStatic;

                return result;
            }

            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);

                if (this.isStatic) {
                    return m;
                }

                String simpleName = m.getName().getSimpleName();
                if ("super".equals(simpleName) || "this".equals(simpleName)) {
                    return m;
                }

                Method methodType = m.getMethodType();
                if (m.getSelect() != null || methodType == null || methodType.hasFlags(Flag.Static)) {
                    return m;
                }

                ClassContext currentContext = getCurrentClassContext();
                if (currentContext == null) {
                    return m;
                }

                JavaType.FullyQualified methodOwnerType = methodType.getDeclaringType();
                Expression thisExpression = createQualifiedThisExpression(currentContext.type, currentContext.isAnonymous, methodOwnerType, methodType.hasFlags(Flag.Private));
                if (thisExpression == null) {
                    return m;
                }

                return m.withSelect(thisExpression);
            }

            /**
             * {@code SIZE} can be a constant expression, as a {@code case} label needs, and {@code this.SIZE} never is one.
             */
            private boolean mayBeConstant(JavaType.Variable field) {
                if (!field.hasFlags(Flag.Final) ||
                    !(field.getType() instanceof JavaType.Primitive || TypeUtils.isString(field.getType()))) {
                    return false;
                }
                Map<String, Boolean> declared = getCursor().dropParentUntil(p -> p instanceof JavaSourceFile || p == Cursor.ROOT_VALUE)
                        .computeMessageIfAbsent("constantFields", k -> new HashMap<>());
                if (declared.isEmpty()) {
                    JavaSourceFile source = getCursor().firstEnclosing(JavaSourceFile.class);
                    if (source != null) {
                        new JavaIsoVisitor<Map<String, Boolean>>() {
                            @Override
                            public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, Map<String, Boolean> fields) {
                                if (variable.getVariableType() != null && variable.getVariableType().getOwner() instanceof JavaType.FullyQualified) {
                                    fields.put(key(variable.getVariableType()), isConstantExpression(variable.getInitializer()));
                                }
                                return super.visitVariable(variable, fields);
                            }
                        }.visit(source, declared);
                    }
                }
                // The initializer of a field from another source file is not known
                return declared.getOrDefault(key(field), true);
            }

            private String key(JavaType.Variable field) {
                return field.getOwner() + "#" + field.getName();
            }

            private boolean isConstantExpression(@Nullable Expression expression) {
                if (expression == null) {
                    return false;
                }
                Expression e = expression.unwrap();
                if (e instanceof J.Binary) {
                    return isConstantExpression(((J.Binary) e).getLeft()) && isConstantExpression(((J.Binary) e).getRight());
                }
                if (e instanceof J.Unary) {
                    return isConstantExpression(((J.Unary) e).getExpression());
                }
                if (e instanceof J.TypeCast) {
                    return isConstantExpression(((J.TypeCast) e).getExpression());
                }
                if (e instanceof J.Ternary) {
                    return isConstantExpression(((J.Ternary) e).getCondition()) &&
                           isConstantExpression(((J.Ternary) e).getTruePart()) &&
                           isConstantExpression(((J.Ternary) e).getFalsePart());
                }
                return e instanceof J.Literal && e.getType() != JavaType.Primitive.Null ||
                       e instanceof Identifier || e instanceof FieldAccess;
            }

            private boolean isPartOfDeclaration() {
                Cursor parent = getCursor().getParent();
                if (parent == null || !(parent.getValue() instanceof J.VariableDeclarations.NamedVariable)) {
                    return false;
                }
                J.VariableDeclarations.NamedVariable namedVar = parent.getValue();
                return namedVar.getName() == getCursor().getValue();
            }

            private boolean isMethodInvocationName() {
                Cursor parent = getCursor().getParent();
                if (parent == null || !(parent.getValue() instanceof J.MethodInvocation)) {
                    return false;
                }
                J.MethodInvocation methodInvocation = parent.getValue();
                return methodInvocation.getName() == getCursor().getValue();
            }

            private ExplicitThis.@Nullable ClassContext getCurrentClassContext() {
                Cursor currentCursor = getCursor();
                Object child;
                do {
                    child = currentCursor.getValue();
                    currentCursor = currentCursor.getParentOrThrow();
                } while (!(currentCursor.getValue() instanceof J.ClassDeclaration ||
                           isBodyOfAnonymousClass(child, currentCursor.getValue()) ||
                           currentCursor.isRoot()));

                if (currentCursor.getValue() instanceof J.ClassDeclaration) {
                    J.ClassDeclaration currentClass = currentCursor.getValue();
                    JavaType.FullyQualified currentClassType = currentClass.getType();
                    if (currentClassType == null) {
                        return null;
                    }
                    String currentClassName = getSimpleClassName(currentClassType.getFullyQualifiedName());
                    boolean currentIsAnonymous = isAnonymousClassName(currentClassName);
                    return new ClassContext(currentClassType, currentIsAnonymous);
                } else if (currentCursor.getValue() instanceof J.NewClass) {
                    J.NewClass newClass = currentCursor.getValue();
                    JavaType type = newClass.getType();
                    if (!(type instanceof JavaType.FullyQualified)) {
                        return null;
                    }
                    return new ClassContext((JavaType.FullyQualified) type, true);
                }
                return null;
            }

            /**
             * The arguments of {@code new A(x) { }} belong to the enclosing class, and only the body to the anonymous one.
             */
            private boolean isBodyOfAnonymousClass(@Nullable Object child, Object parent) {
                return parent instanceof J.NewClass && child instanceof J.Block && ((J.NewClass) parent).getBody() == child;
            }

            private @Nullable Expression createQualifiedThisExpression(
                    JavaType.FullyQualified classType, boolean isAnonymous, JavaType.FullyQualified targetType, boolean isPrivate) {
                if (isPrivate) {
                    // A subclass does not inherit a private member, so `this` must be the declaring class itself
                    String owner = targetType.getFullyQualifiedName();
                    String ownerName = getSimpleClassName(owner);
                    if (owner.equals(classType.getFullyQualifiedName()) && (!isAnonymous || isAnonymousClassName(ownerName))) {
                        return JavaElementFactory.newThis(classType);
                    }
                    return isAnonymousClassName(ownerName) ? null : createOuterThisReference(targetType, ownerName);
                }

                if (TypeUtils.isOfType(classType, targetType) ||
                        TypeUtils.isAssignableTo(targetType.getFullyQualifiedName(), classType)) {
                    return JavaElementFactory.newThis(classType);
                }

                // An intermediate enclosing class may inherit from the target type,
                // e.g. inner class B extends outer class A — use B.this, not A.this
                JavaType.FullyQualified nearestAssignable = findNearestEnclosingTypeAssignableTo(targetType);
                if (nearestAssignable != null) {
                    targetType = nearestAssignable;
                }

                if (isAnonymous) {
                    String ownerClassName = getSimpleClassName(targetType.getFullyQualifiedName());
                    if (isAnonymousClassName(ownerClassName)) {
                        return null;
                    }
                    return createOuterThisReference(targetType, ownerClassName);
                }

                String simpleClassName = getSimpleClassName(targetType.getFullyQualifiedName());
                return isAnonymousClassName(simpleClassName) ? null : createOuterThisReference(targetType, simpleClassName);
            }

            private JavaType.@Nullable FullyQualified findNearestEnclosingTypeAssignableTo(JavaType.FullyQualified targetType) {
                boolean skippedCurrent = false;
                Object child = null;
                Cursor c = getCursor();
                while (c != null) {
                    Object value = c.getValue();
                    JavaType.FullyQualified type = null;
                    if (value instanceof J.ClassDeclaration) {
                        type = ((J.ClassDeclaration) value).getType();
                    } else if (isBodyOfAnonymousClass(child, value)) {
                        JavaType t = ((J.NewClass) value).getType();
                        if (t instanceof JavaType.FullyQualified) {
                            type = (JavaType.FullyQualified) t;
                        }
                    }
                    if (type != null) {
                        if (!skippedCurrent) {
                            skippedCurrent = true;
                        } else if (TypeUtils.isAssignableTo(targetType.getFullyQualifiedName(), type)) {
                            return type;
                        }
                    }
                    child = value;
                    c = c.getParent();
                }
                return null;
            }

            private FieldAccess createOuterThisReference(JavaType.FullyQualified ownerType, String simpleClassName) {
                Identifier outerClassIdentifier = new Identifier(
                        Tree.randomId(), Space.EMPTY, Markers.EMPTY,
                        emptyList(), simpleClassName, ownerType, null);
                Identifier thisIdentifier = JavaElementFactory.newThis(ownerType);

                return new FieldAccess(
                        Tree.randomId(),
                        Space.EMPTY,
                        Markers.EMPTY,
                        outerClassIdentifier,
                        JLeftPadded.build(thisIdentifier),
                        ownerType
                );
            }

            private @Nullable FieldAccess createFieldAccess(Identifier identifier, JavaType.FullyQualified fieldOwnerType) {
                ClassContext currentContext = getCurrentClassContext();
                if (currentContext == null) {
                    return null;
                }

                Expression thisExpression = createQualifiedThisExpression(currentContext.type, currentContext.isAnonymous, fieldOwnerType,
                        requireNonNull(identifier.getFieldType()).hasFlags(Flag.Private));
                if (thisExpression == null) {
                    return null;
                }

                return new FieldAccess(
                        Tree.randomId(),
                        identifier.getPrefix(),
                        Markers.EMPTY,
                        thisExpression,
                        JLeftPadded.build(identifier.withPrefix(Space.EMPTY)),
                        identifier.getFieldType()
                );
            }

            private String getSimpleClassName(String fullyQualifiedName) {
                int lastDot = fullyQualifiedName.lastIndexOf('.');
                int lastDollar = fullyQualifiedName.lastIndexOf('$');
                int lastSeparator = Math.max(lastDot, lastDollar);
                String name = lastSeparator >= 0 ? fullyQualifiedName.substring(lastSeparator + 1) : fullyQualifiedName;
                // the compiler names local classes 1Local, 2Local, ...
                String localName = name.replaceFirst("^\\d+", "");
                return localName.isEmpty() ? name : localName;
            }

            private boolean isAnonymousClassName(String simpleName) {
                if (simpleName.isEmpty()) {
                    return false;
                }
                // the compiler names anonymous classes 1, 2, 3, ...
                return Character.isDigit(simpleName.charAt(0));
            }
        });
    }
}
