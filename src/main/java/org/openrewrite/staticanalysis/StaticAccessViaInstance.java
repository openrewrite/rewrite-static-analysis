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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.*;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.util.Set;

import static java.util.Collections.singleton;

@Value
@EqualsAndHashCode(callSuper = false)
public class StaticAccessViaInstance extends Recipe {

    String displayName = "Static members should be accessed via the class name";
    String description = "Accessing static fields or calling static methods on an instance reference is misleading. " +
            "Static members should be accessed using the declaring class name instead.";
    Set<String> tags = singleton("RSPEC-S2209");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new JavaFileChecker<>(), new JavaIsoVisitor<ExecutionContext>() {

            @Override
            public J.FieldAccess visitFieldAccess(J.FieldAccess fieldAccess, ExecutionContext ctx) {
                J.FieldAccess fa = super.visitFieldAccess(fieldAccess, ctx);
                JavaType.Variable fieldType = fa.getName().getFieldType();
                if (fieldType == null || !fieldType.hasFlags(Flag.Static)) {
                    return fa;
                }
                Expression select = fa.getTarget();
                if (!isInstanceAccess(select)) {
                    return fa;
                }
                JavaType.FullyQualified declaringType = TypeUtils.asFullyQualified(fieldType.getOwner());
                if (declaringType == null || !isVisible(declaringType)) {
                    return fa;
                }
                maybeAddImport(declaringType.getFullyQualifiedName());
                return fa.withTarget(buildClassReference(select, declaringType));
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                JavaType.Method methodType = mi.getMethodType();
                if (methodType == null || !methodType.hasFlags(Flag.Static)) {
                    return mi;
                }
                Expression select = mi.getSelect();
                if (select == null || !isInstanceAccess(select)) {
                    return mi;
                }
                JavaType.FullyQualified declaringType = TypeUtils.asFullyQualified(methodType.getDeclaringType());
                if (declaringType == null || !isVisible(declaringType)) {
                    return mi;
                }
                maybeAddImport(declaringType.getFullyQualifiedName());
                return mi.withSelect(buildClassReference(select, declaringType));
            }

            /**
             * A public class can inherit a static member from a class that only its own package can name.
             */
            private boolean isVisible(JavaType.FullyQualified type) {
                JavaSourceFile sourceFile = getCursor().firstEnclosingOrThrow(JavaSourceFile.class);
                String packageName = sourceFile.getPackageDeclaration() == null ? "" : sourceFile.getPackageDeclaration().getPackageName();
                if (packageName.equals(type.getPackageName())) {
                    return true;
                }
                for (JavaType.FullyQualified t = type; t != null; t = t.getOwningClass()) {
                    if (!t.hasFlags(Flag.Public)) {
                        return false;
                    }
                }
                return true;
            }

            private boolean isInstanceAccess(Expression select) {
                if (select instanceof J.Identifier) {
                    J.Identifier ident = (J.Identifier) select;
                    if ("this".equals(ident.getSimpleName()) || "super".equals(ident.getSimpleName())) {
                        return true;
                    }
                    return ident.getFieldType() != null;
                }
                if (select instanceof J.FieldAccess) {
                    J.FieldAccess fa = (J.FieldAccess) select;
                    // `a.b` throws where `a` is null, so `a` has to be `this` or the name of a type
                    return fa.getName().getFieldType() != null && isNeverNull(fa.getTarget());
                }
                // Skip method invocations, new expressions, etc. to preserve side effects
                return false;
            }

            private boolean isNeverNull(Expression expr) {
                if (expr instanceof J.Identifier) {
                    J.Identifier ident = (J.Identifier) expr;
                    return "this".equals(ident.getSimpleName()) || "super".equals(ident.getSimpleName()) ||
                           ident.getFieldType() == null;
                }
                if (expr instanceof J.FieldAccess) {
                    J.FieldAccess fa = (J.FieldAccess) expr;
                    return ("this".equals(fa.getSimpleName()) || fa.getName().getFieldType() == null) &&
                           isNeverNull(fa.getTarget());
                }
                return false;
            }

            private Expression buildClassReference(Expression select, JavaType.FullyQualified declaringType) {
                return JavaElementFactory.className(declaringType, false)
                        .withPrefix(select.getPrefix());
            }
        });
    }
}
