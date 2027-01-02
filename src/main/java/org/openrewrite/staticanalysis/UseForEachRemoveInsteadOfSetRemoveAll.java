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
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;

import java.util.List;

public class UseForEachRemoveInsteadOfSetRemoveAll extends Recipe {
    @Getter
    final String displayName = "Replace `java.util.Set#removeAll(java.util.Collection)` with `java.util.Collection#forEach(Set::remove)`";

    @Getter
    final String description = "Using `java.util.Collection#forEach(Set::remove)` rather than `java.util.Set#removeAll(java.util.Collection)` may improve performance due to a possible O(n^2) complexity.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        MethodMatcher removeAll = new MethodMatcher("java.util.Set removeAll(java.util.Collection)");
        return Preconditions.check(new UsesMethod<>(removeAll), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                if (removeAll.matches(mi) && !returnValueIsUsed()) {
                    mi = JavaTemplate.apply("#{any(java.util.Collection)}.forEach(#{any(java.util.Set)}::remove)", updateCursor(mi), mi.getCoordinates().replace(), mi.getArguments().get(0), mi.getSelect());
                }
                return mi;
            }

            private boolean returnValueIsUsed() {
                Object parent = getCursor().getParentTreeCursor().getValue();
                if (parent instanceof J.Lambda) {
                    return !returnsVoid(((J.Lambda) parent).getType());
                }
                // Other than that, only a call that is a statement of its own drops its result
                return !(parent instanceof J.Block || parent instanceof J.Case || parent instanceof J.Label ||
                        parent instanceof J.If || parent instanceof J.If.Else || parent instanceof Loop);
            }

            private boolean returnsVoid(@Nullable JavaType functionalInterface) {
                JavaType.FullyQualified type = TypeUtils.asFullyQualified(functionalInterface);
                if (type == null) {
                    return false;
                }
                List<JavaType.Method> methods = ListUtils.filter(type.getMethods(), method -> method.hasFlags(Flag.Abstract));
                return methods.size() == 1 && methods.get(0).getReturnType() == JavaType.Primitive.Void;
            }
        });
    }
}
