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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static java.util.Collections.singleton;

@EqualsAndHashCode(callSuper = false)
@Value
public class SimplifyArraysAsList extends Recipe {
    private static final MethodMatcher ARRAYS_AS_LIST = new MethodMatcher("java.util.Arrays asList(..)");

    String displayName = "Simplify `Arrays.asList(..)` with varargs";

    String description = "Simplifies `Arrays.asList()` method calls that use explicit array creation " +
            "to use varargs instead. For example, " +
            "`Arrays.asList(new String[]{\"a\", \"b\", \"c\"})` becomes `Arrays.asList(\"a\", \"b\", \"c\")`. " +
            "Explicitly constructing an array to pass to a varargs parameter adds visual clutter " +
            "without changing behavior, since the compiler generates the array automatically.";

    Set<String> tags = singleton("RSPEC-S3878");

    Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(ARRAYS_AS_LIST), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                if (ARRAYS_AS_LIST.matches(mi) && mi.getArguments().size() == 1 &&
                        mi.getArguments().get(0) instanceof J.NewArray) {
                    J.NewArray newArray = (J.NewArray) mi.getArguments().get(0);
                    List<Expression> elements = newArray.getInitializer();
                    JavaType.Array arrayType = TypeUtils.asArray(newArray.getType());
                    if (newArray.getDimensions().size() == 1 && elements != null &&
                            // A primitive array is a single element of a `List<int[]>`, not varargs
                            arrayType != null && !(arrayType.getElemType() instanceof JavaType.Primitive) &&
                            // Skip transformation if there's exactly one null element to avoid ambiguity
                            (elements.size() != 1 || !J.Literal.isLiteralValue(elements.get(0), null)) &&
                            !isSpreadAsVarargs(elements) &&
                            !isNarrowedByArray(elements, arrayType.getElemType()) &&
                            keepsElementType(mi, elements, arrayType.getElemType())) {
                        return mi.withArguments(newArray.getInitializer());
                    }
                }
                return mi;
            }

            // A lone `String[]` in `new Object[]{strings}` would become the varargs array itself
            private boolean isSpreadAsVarargs(List<Expression> elements) {
                JavaType.Array only = elements.size() == 1 ? TypeUtils.asArray(elements.get(0).getType()) : null;
                return only != null && !(only.getElemType() instanceof JavaType.Primitive);
            }

            // `new Byte[]{(byte) 1, 2}` narrows the `2`, which a varargs call boxes to an `Integer`
            private boolean isNarrowedByArray(List<Expression> elements, JavaType elementType) {
                JavaType.FullyQualified fq = TypeUtils.asFullyQualified(elementType);
                JavaType.Primitive unboxed = fq == null ? null : JavaType.Primitive.fromClassName(fq.getFullyQualifiedName());
                return unboxed != null && elements.stream().map(Expression::getType).anyMatch(type ->
                        type instanceof JavaType.Primitive && type != unboxed && type != JavaType.Primitive.Null);
            }

            // Without the array, the element type is inferred from the elements unless an assignment fixes it.
            // A list backed by a `String[]` rejects what one backed by an `Object[]` accepts.
            private boolean keepsElementType(J.MethodInvocation asList, List<Expression> elements, JavaType elementType) {
                if (asList.getTypeParameters() != null && !asList.getTypeParameters().isEmpty()) {
                    return TypeUtils.isOfType(asList.getTypeParameters().get(0).getType(), elementType);
                }
                for (Expression element : elements) {
                    JavaType type = element.getType();
                    if (type instanceof JavaType.Primitive ?
                            TypeUtils.isOfClassType(elementType, ((JavaType.Primitive) type).getClassName()) :
                            TypeUtils.isOfType(elementType, type)) {
                        return true;
                    }
                }
                Object parent = getCursor().getParentTreeCursor().getValue();
                JavaType target = null;
                if (parent instanceof J.VariableDeclarations.NamedVariable) {
                    J.VariableDeclarations declarations = getCursor().firstEnclosing(J.VariableDeclarations.class);
                    if (declarations != null && declarations.getTypeExpression() instanceof J.ParameterizedType) {
                        target = ((J.VariableDeclarations.NamedVariable) parent).getType();
                    }
                } else if (parent instanceof J.Assignment) {
                    target = ((J.Assignment) parent).getVariable().getType();
                }
                return target instanceof JavaType.Parameterized &&
                        ((JavaType.Parameterized) target).getTypeParameters().size() == 1 &&
                        TypeUtils.isOfType(((JavaType.Parameterized) target).getTypeParameters().get(0), elementType);
            }
        });
    }
}
