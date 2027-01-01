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
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.util.HashSet;
import java.util.Set;

import static java.util.Collections.singleton;

public class UseListSort extends Recipe {

    @Getter
    final String displayName = "Replace invocations of `Collections#sort(List, Comparator)` with `List#sort(Comparator)`";

    @Getter
    final String description = "The `java.util.Collections#sort(..)` implementation defers to `java.util.List#sort(Comparator)`, so call `java.util.List#sort(Comparator)` directly for better readability.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S9412");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        final MethodMatcher collectionsSort = new MethodMatcher("java.util.Collections sort(..)");
        return Preconditions.check(new UsesMethod<>(collectionsSort), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                if (collectionsSort.matches(mi) && !hasOtherSort(mi.getArguments().get(0).getType(), new HashSet<>())) {
                    updateCursor(mi);
                    maybeRemoveImport("java.util.Collections");
                    if (mi.getArguments().size() == 1) {
                        return JavaTemplate.builder("#{any(java.util.List)}.sort(null)")
                                .imports("java.util.List")
                                .build()
                                .apply(getCursor(), mi.getCoordinates().replace(), mi.getArguments().get(0));
                    }
                    return JavaTemplate.builder("#{any(java.util.List)}.sort(#{any(java.util.Comparator)})")
                            .imports("java.util.List", "java.util.Comparator")
                            .build()
                            .apply(getCursor(), mi.getCoordinates().replace(), mi.getArguments().get(0), mi.getArguments().get(1));
                }
                return mi;
            }

            /**
             * Whether the type of the list has another `sort` with one parameter, which `list.sort(null)` could call.
             */
            private boolean hasOtherSort(@Nullable JavaType type, Set<String> seen) {
                if (type instanceof JavaType.GenericTypeVariable) {
                    return ((JavaType.GenericTypeVariable) type).getBounds().stream().anyMatch(b -> hasOtherSort(b, seen));
                }
                JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
                if (fq == null || !seen.add(fq.getFullyQualifiedName())) {
                    return false;
                }
                return fq.getMethods().stream().anyMatch(m -> "sort".equals(m.getName()) && m.getParameterTypes().size() == 1 &&
                        !TypeUtils.isOfClassType(m.getParameterTypes().get(0), "java.util.Comparator")) ||
                        hasOtherSort(fq.getSupertype(), seen) ||
                        fq.getInterfaces().stream().anyMatch(i -> hasOtherSort(i, seen));
            }
        });
    }
}
