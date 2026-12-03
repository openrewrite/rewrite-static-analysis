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
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.search.UsesJavaVersion;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static java.util.Collections.singleton;
import static org.openrewrite.Tree.randomId;

public class UseSequencedCollectionMethods extends Recipe {

    private static final MethodMatcher LIST_GET = new MethodMatcher("java.util.List get(int)", true);
    private static final MethodMatcher LIST_REMOVE = new MethodMatcher("java.util.List remove(int)", true);
    private static final MethodMatcher LIST_ADD_AT = new MethodMatcher("java.util.List add(int, ..)", true);
    private static final MethodMatcher MOCKITO_VERIFY = new MethodMatcher("org.mockito.Mockito verify(..)");
    private static final MethodMatcher MOCKITO_STUBBER_WHEN = new MethodMatcher("org.mockito.stubbing.Stubber when(..)");
    private static final MethodMatcher BDD_STUBBER_GIVEN = new MethodMatcher("org.mockito.BDDMockito$BDDStubber given(..)");
    private static final MethodMatcher BDD_THEN = new MethodMatcher("org.mockito.BDDMockito then(..)");
    private static final MethodMatcher BDD_THEN_SHOULD = new MethodMatcher("org.mockito.BDDMockito$Then should(..)");
    private static final MethodMatcher LIST_SIZE = new MethodMatcher("java.util.Collection size()", true);

    @Getter
    final String displayName = "Use `SequencedCollection` methods";

    @Getter
    final String description = "Replace index-based access to the first and last elements of a `List` " +
            "(`list.get(0)`, `list.get(list.size() - 1)`, `list.remove(0)`, `list.remove(list.size() - 1)`, `list.add(0, e)`) " +
            "with the `SequencedCollection` methods introduced in Java 21 (`getFirst()`, `getLast()`, " +
            "`removeFirst()`, `removeLast()`, `addFirst(e)`). Note that on an empty list these methods throw " +
            "`NoSuchElementException` rather than `IndexOutOfBoundsException`.";

    @Getter
    final Set<String> tags = singleton("java21");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(
                Preconditions.and(
                        new UsesJavaVersion<>(21),
                        Preconditions.or(new UsesMethod<>(LIST_GET), new UsesMethod<>(LIST_REMOVE), new UsesMethod<>(LIST_ADD_AT))
                ),
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                        J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                        // Look through Mockito's `verify(list)` and `doReturn(x).when(list)` so that verifications and
                        // stubbings stay aligned with production code that is rewritten to the same new method.
                        Expression select = mockedTarget(mi.getSelect());
                        if (mi.getMethodType() == null || !isSideEffectFree(select)) {
                            return mi;
                        }
                        if (LIST_ADD_AT.matches(mi)) {
                            if (mi.getArguments().size() != 2 || !J.Literal.isLiteralValue(mi.getArguments().get(0), 0)) {
                                return mi;
                            }
                            JavaType.Method type = mi.getMethodType();
                            JavaType.Method newType = type.withName("addFirst")
                                    .withParameterTypes(type.getParameterTypes().subList(1, 2))
                                    .withParameterNames(type.getParameterNames().subList(1, 2));
                            return mi.withName(mi.getName().withSimpleName("addFirst").withType(newType))
                                    .withArguments(singletonList(mi.getArguments().get(1).withPrefix(Space.EMPTY)))
                                    .withMethodType(newType);
                        }
                        boolean get = LIST_GET.matches(mi);
                        if (!get && !LIST_REMOVE.matches(mi)) {
                            return mi;
                        }
                        Expression index = mi.getArguments().get(0);
                        String newName;
                        if (J.Literal.isLiteralValue(index, 0)) {
                            newName = get ? "getFirst" : "removeFirst";
                        } else if (isSizeMinusOne(index, select)) {
                            newName = get ? "getLast" : "removeLast";
                        } else {
                            return mi;
                        }
                        JavaType.Method newType = mi.getMethodType().withName(newName)
                                .withParameterTypes(emptyList())
                                .withParameterNames(emptyList());
                        return mi.withName(mi.getName().withSimpleName(newName).withType(newType))
                                .withArguments(singletonList(new J.Empty(randomId(), Space.EMPTY, Markers.EMPTY)))
                                .withMethodType(newType);
                    }

                    private @Nullable Expression mockedTarget(@Nullable Expression select) {
                        if (select instanceof J.MethodInvocation) {
                            J.MethodInvocation sm = (J.MethodInvocation) select;
                            if ((MOCKITO_VERIFY.matches(sm) || MOCKITO_STUBBER_WHEN.matches(sm) || BDD_STUBBER_GIVEN.matches(sm)) &&
                                !sm.getArguments().isEmpty()) {
                                return sm.getArguments().get(0);
                            }
                            if (BDD_THEN_SHOULD.matches(sm) && sm.getSelect() instanceof J.MethodInvocation) {
                                J.MethodInvocation then = (J.MethodInvocation) sm.getSelect();
                                if (BDD_THEN.matches(then) && !then.getArguments().isEmpty()) {
                                    return then.getArguments().get(0);
                                }
                            }
                        }
                        return select;
                    }

                    private boolean isSideEffectFree(@Nullable Expression select) {
                        if (select instanceof J.Identifier) {
                            return true;
                        }
                        if (select instanceof J.FieldAccess) {
                            return isSideEffectFree(((J.FieldAccess) select).getTarget());
                        }
                        return false;
                    }

                    private boolean isSizeMinusOne(Expression index, Expression select) {
                        if (!(index.unwrap() instanceof J.Binary)) {
                            return false;
                        }
                        J.Binary binary = (J.Binary) index.unwrap();
                        return binary.getOperator() == J.Binary.Type.Subtraction &&
                               J.Literal.isLiteralValue(binary.getRight(), 1) &&
                               binary.getLeft() instanceof J.MethodInvocation &&
                               LIST_SIZE.matches((J.MethodInvocation) binary.getLeft()) &&
                               ((J.MethodInvocation) binary.getLeft()).getSelect() != null &&
                               SemanticallyEqual.areEqual(((J.MethodInvocation) binary.getLeft()).getSelect(), select);
                    }
                });
    }
}
