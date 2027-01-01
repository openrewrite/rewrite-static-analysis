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

import org.openrewrite.Cursor;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaSourceFile;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

/**
 * Whether a type can be named at a place. A public class can inherit members from a class that only its own package can
 * name, and a method can return such a class.
 */
final class TypeAccess {
    private TypeAccess() {
    }

    static boolean isAccessible(JavaType.FullyQualified type, Cursor cursor) {
        // A private type is visible in the whole top-level class it is declared in
        J.ClassDeclaration enclosingTopLevel = null;
        for (Cursor c = cursor; c != null; c = c.getParent()) {
            if (c.getValue() instanceof J.ClassDeclaration) {
                enclosingTopLevel = c.getValue();
            }
        }
        if (enclosingTopLevel != null && enclosingTopLevel.getType() != null &&
            TypeUtils.isOfClassType(topLevel(type), enclosingTopLevel.getType().getFullyQualifiedName())) {
            return true;
        }
        J.Package packageDeclaration = cursor.firstEnclosingOrThrow(JavaSourceFile.class).getPackageDeclaration();
        boolean samePackage = type.getPackageName().equals(packageDeclaration == null ? "" : packageDeclaration.getPackageName());
        for (JavaType.FullyQualified t = type; t != null; t = t.getOwningClass()) {
            if (!t.hasFlags(Flag.Public) && (!samePackage || t.hasFlags(Flag.Private))) {
                return false;
            }
        }
        return true;
    }

    static JavaType.FullyQualified topLevel(JavaType.FullyQualified type) {
        JavaType.FullyQualified topLevel = type;
        while (topLevel.getOwningClass() != null) {
            topLevel = topLevel.getOwningClass();
        }
        return topLevel;
    }
}
