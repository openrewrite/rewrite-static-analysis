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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.MethodCall;
import org.openrewrite.java.tree.Space;
import org.openrewrite.marker.Markers;

import static java.util.Collections.emptyList;
import static java.util.Objects.requireNonNull;

@EqualsAndHashCode(callSuper = false)
@Value
public class ReplaceCollectionToArrayArgWithEmptyArray extends Recipe {

    String displayName = "Use empty array for `Collection.toArray()`";

    String description = "Changes new array creation with `Collection#toArray(T[])` to use an empty array argument, which is better for performance.\n" +
            "\n" +
            "According to the `Collection#toArray(T[])` documentation:\n" +
            "\n" +
            "> If the collection fits in the specified array, it is returned therein.\n" +
            "\n" +
            "However, although it's not intuitive, " +
            "allocating a right-sized array ahead of time to pass to the API appears to be [generally worse for performance](https://shipilev.net/blog/2016/arrays-wisdom-ancients/#_conclusion) " +
            "according to benchmarking and JVM developers due to a number of implementation details in both Java and the virtual machine.\n" +
            "\n" +
            "H2 achieved significant performance gains by [switching to empty arrays instead pre-sized ones](https://github.com/h2database/h2database/issues/311).";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(
                new UsesMethod<>(ReplaceCollectionToArrayArgWithEmptyArrayVisitor.COLLECTION_TO_ARRAY),
                new ReplaceCollectionToArrayArgWithEmptyArrayVisitor<>()
        );
    }

    private static class ReplaceCollectionToArrayArgWithEmptyArrayVisitor<P> extends JavaIsoVisitor<P> {
        private static final MethodMatcher COLLECTION_TO_ARRAY =
                new MethodMatcher("java.util.Collection toArray(..)");
        private static final MethodMatcher SIZE = new MethodMatcher("java.util.Collection size()", true);

        @Override
        public J.NewArray visitNewArray(J.NewArray newArray, P p) {
            boolean isInitializerEmpty = newArray.getInitializer() == null ||
                    (newArray.getInitializer().size() == 1 && newArray.getInitializer().get(0) instanceof J.Empty);
            Tree parent = getCursor().getParentTreeCursor().getValue();
            MethodCall call = parent instanceof MethodCall ? (MethodCall) parent : null;
            if (isInitializerEmpty && call != null && !call.getArguments().isEmpty() &&
                    call.getArguments().get(0) == newArray && COLLECTION_TO_ARRAY.matches(call) &&
                    isSizedByCollection(newArray, call)) {
                J.NewArray newArrayZero = newArray.withDimensions(ListUtils.mapFirst(newArray.getDimensions(), d -> {
                    if (d.getIndex() instanceof J.Literal && Integer.valueOf(0).equals(((J.Literal) d.getIndex()).getValue())) {
                        return d;
                    }
                    JavaType.Primitive type;
                    if (d.getIndex() instanceof J.Empty) {
                        type = JavaType.Primitive.Int;
                    } else {
                        type = (JavaType.Primitive) requireNonNull(d.getIndex().getType());
                    }

                    return d.withIndex(new J.Literal(
                            Tree.randomId(),
                            Space.EMPTY,
                            Markers.EMPTY,
                            0,
                            "0",
                            emptyList(),
                            type
                    ));
                }));
                newArrayZero = newArrayZero.withInitializer(null);
                return maybeAutoFormat(newArray, newArrayZero, p);
            }
            return super.visitNewArray(newArray, p);
        }

        /**
         * Whether the array has the size of the collection, or is empty. An array that is larger than the collection
         * is returned itself, with its own length, so replacing it would change the result.
         */
        private boolean isSizedByCollection(J.NewArray newArray, MethodCall toArray) {
            if (newArray.getInitializer() != null) {
                return true;
            }
            Expression index = newArray.getDimensions().get(0).getIndex();
            if (!SIZE.matches(index) || !(toArray instanceof J.MethodInvocation)) {
                return false;
            }
            Expression sized = ((J.MethodInvocation) index).getSelect();
            Expression converted = ((J.MethodInvocation) toArray).getSelect();
            if (sized == null || converted == null) {
                return sized == converted;
            }
            return SemanticallyEqual.areEqual(sized, converted) && RepeatableNullCheck.isRepeatable(sized, getCursor());
        }
    }
}
