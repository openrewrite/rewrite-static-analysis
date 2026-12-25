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
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.marker.Markers;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static java.util.Collections.emptyList;
import static java.util.Collections.singleton;
import static java.util.stream.Collectors.toList;

public class NoPrimitiveWrappersForToStringOrCompareTo extends Recipe {
    private static final List<String> WRAPPERS = Arrays.asList("java.lang.Boolean", "java.lang.Byte", "java.lang.Short",
            "java.lang.Integer", "java.lang.Long", "java.lang.Float", "java.lang.Double");
    private static final List<MethodMatcher> VALUE_OF_MATCHERS = WRAPPERS.stream()
            .map(w -> new MethodMatcher(w + " valueOf(*)")).collect(toList());
    private static final List<MethodMatcher> COMPARE_TO_MATCHERS = WRAPPERS.stream()
            .map(w -> new MethodMatcher(w + " compareTo(..)")).collect(toList());
    private static final MethodMatcher FLOAT_CONSTRUCTOR_MATCHER = new MethodMatcher("java.lang.Float <constructor>(float)");

    private static final MethodMatcher NUMBER_TO_STRING_MATCHER = new MethodMatcher("java.lang.Number toString()", true);
    private static final MethodMatcher BOOLEAN_TO_STRING_MATCHER = new MethodMatcher("java.lang.Boolean toString()", true);

    @Getter
    final String displayName = "No primitive wrappers for `#toString()` or `#compareTo(..)`";

    @Getter
    final String description = "Primitive wrappers should not be instantiated only for " +
            "`#toString()` or `#compareTo(..)` invocations. Allocating a wrapper " +
            "object just to call a method that has a static equivalent is " +
            "wasteful; the static versions avoid the unnecessary object creation.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1158");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(
                Preconditions.or(
                        new UsesMethod<>("java.lang.* compareTo(..)"),
                        new UsesMethod<>(NUMBER_TO_STRING_MATCHER),
                        new UsesMethod<>(BOOLEAN_TO_STRING_MATCHER)
                ),
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                        J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                        JavaType.Method methodType = mi.getMethodType();
                        JavaType.Class clazz = methodType != null ? TypeUtils.asClass(methodType.getDeclaringType()) : null;
                        if (clazz != null && "java.lang".equals(clazz.getPackageName())) {
                            if (NUMBER_TO_STRING_MATCHER.matches(mi) || BOOLEAN_TO_STRING_MATCHER.matches(mi)) {
                                Expression arg = null;
                                if (mi.getSelect() instanceof J.NewClass) {
                                    arg = getConstructorArg((J.NewClass) mi.getSelect(), clazz);
                                } else if (mi.getSelect() instanceof J.MethodInvocation) {
                                    J.MethodInvocation selectMethod = (J.MethodInvocation) mi.getSelect();
                                    if (VALUE_OF_MATCHERS.stream().anyMatch(m -> m.matches(selectMethod))) {
                                        arg = getSingleArg(selectMethod.getArguments());
                                    }
                                }
                                if (arg != null && !TypeUtils.isString(arg.getType()) && mi.getSelect() != null) {
                                    JavaType.FullyQualified fq = mi.getMethodType().getDeclaringType();
                                    mi = mi.withSelect(new J.Identifier(Tree.randomId(), mi.getSelect().getPrefix(), Markers.EMPTY, emptyList(), fq.getClassName(), fq, null));
                                    mi = mi.withArguments(Arrays.asList(arg));
                                }
                            } else if (COMPARE_TO_MATCHERS.stream().anyMatch(m -> m.matches(methodType))) {
                                Expression arg = null;
                                if (mi.getSelect() instanceof J.NewClass) {
                                    arg = getConstructorArg((J.NewClass) mi.getSelect(), clazz);
                                } else if (mi.getSelect() instanceof J.MethodInvocation) {
                                    J.MethodInvocation selectMethod = (J.MethodInvocation) mi.getSelect();
                                    if (VALUE_OF_MATCHERS.stream().anyMatch(m -> m.matches(selectMethod))) {
                                        arg = getSingleArg(selectMethod.getArguments());
                                    }
                                }

                                if (arg != null && !TypeUtils.isString(arg.getType()) && mi.getSelect() != null) {
                                    JavaType.FullyQualified fq = mi.getMethodType().getDeclaringType();
                                    mi = mi.withSelect(new J.Identifier(Tree.randomId(), mi.getSelect().getPrefix(), Markers.EMPTY, emptyList(), fq.getClassName(), fq, null));
                                    mi = mi.withArguments(ListUtils.concat(arg, mi.getArguments()));
                                    mi = maybeAutoFormat(mi, mi.withName(mi.getName().withSimpleName("compare")), ctx);
                                }
                            }
                        }
                        return mi;
                    }

                    private @Nullable Expression getConstructorArg(J.NewClass constructor, JavaType.FullyQualified wrapperType) {
                        // Float(double) narrows its argument before the instance method runs.
                        // Only the attributed float overload accepts the same input as the static methods.
                        if (constructor.getConstructorType() == null ||
                                TypeUtils.isOfClassType(wrapperType, "java.lang.Float") &&
                                        !FLOAT_CONSTRUCTOR_MATCHER.matches(constructor)) {
                            return null;
                        }
                        return getSingleArg(constructor.getArguments());
                    }

                    private @Nullable Expression getSingleArg(@Nullable List<Expression> args) {
                        if (args != null && args.size() == 1 && !(args.get(0) instanceof J.Empty)) {
                            return args.get(0);
                        }
                        return null;
                    }
                }
        );
    }
}
