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
import lombok.Value;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.TypeUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@EqualsAndHashCode(callSuper = false)
@Value
public class ReorderAnnotations extends Recipe {

    String displayName = "Reorder annotations alphabetically";

    String description = "Consistently order annotations by comparing their simple name.";

    private static final Comparator<J.Annotation> comparator = Comparator
            .comparing((J.Annotation a) -> {
                // If the annotation is a type use annotation, it should be ordered last
                if (a.getType() instanceof JavaType.Class) {
                    for (JavaType.FullyQualified fq : ((JavaType.Class) a.getType()).getAnnotations()) {
                        if (fq instanceof JavaType.Annotation && TypeUtils.isOfClassType(fq, "java.lang.annotation.Target")) {
                            for (JavaType.Annotation.ElementValue elementValue : ((JavaType.Annotation) fq).getValues()) {
                                Object value = elementValue.getValue();
                                if (value instanceof List) {
                                    for (Object item : (List<?>) value) {
                                        if (item instanceof JavaType.Variable &&
                                                "TYPE_USE".equals(((JavaType.Variable) item).getName())) {
                                            return 1;
                                        }
                                    }
                                } else if (value instanceof JavaType.Variable &&
                                        "TYPE_USE".equals(((JavaType.Variable) value).getName())) {
                                    return 1;
                                }
                            }
                        }
                    }
                }
                return 0;
            })
            .thenComparing(J.Annotation::getSimpleName);

    @Override
    public JavaIsoVisitor<ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                J.ClassDeclaration d = super.visitClassDeclaration(classDecl, ctx);
                List<J.Annotation> annotations = sort(d.getLeadingAnnotations());
                boolean markerLast = markerMovedLast(d.getLeadingAnnotations(), annotations);
                d = d.withLeadingAnnotations(annotations);
                if (markerLast) {
                    if (!d.getModifiers().isEmpty()) {
                        if (wordFollows(d.getModifiers().get(0))) {
                            d = d.withModifiers(ListUtils.mapFirst(d.getModifiers(), m -> m.withPrefix(Space.SINGLE_SPACE)));
                        }
                    } else if (d.getKind() != J.ClassDeclaration.Kind.Type.Annotation &&
                               d.getPadding().getKind().getPrefix().isEmpty()) {
                        d = d.getPadding().withKind(d.getPadding().getKind().withPrefix(Space.SINGLE_SPACE));
                    }
                }
                return d;
            }

            @Override
            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                J.VariableDeclarations d = super.visitVariableDeclarations(multiVariable, ctx);
                List<J.Annotation> annotations = sort(d.getLeadingAnnotations());
                boolean markerLast = markerMovedLast(d.getLeadingAnnotations(), annotations);
                d = d.withLeadingAnnotations(annotations);
                if (markerLast) {
                    if (!d.getModifiers().isEmpty()) {
                        if (wordFollows(d.getModifiers().get(0))) {
                            d = d.withModifiers(ListUtils.mapFirst(d.getModifiers(), m -> m.withPrefix(Space.SINGLE_SPACE)));
                        }
                    } else if (d.getTypeExpression() != null && wordFollows(d.getTypeExpression())) {
                        d = d.withTypeExpression(d.getTypeExpression().withPrefix(Space.SINGLE_SPACE));
                    }
                }
                return d;
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                J.MethodDeclaration d = super.visitMethodDeclaration(method, ctx);
                List<J.Annotation> annotations = sort(d.getLeadingAnnotations());
                boolean markerLast = markerMovedLast(d.getLeadingAnnotations(), annotations);
                d = d.withLeadingAnnotations(annotations);
                if (markerLast) {
                    if (!d.getModifiers().isEmpty()) {
                        if (wordFollows(d.getModifiers().get(0))) {
                            d = d.withModifiers(ListUtils.mapFirst(d.getModifiers(), m -> m.withPrefix(Space.SINGLE_SPACE)));
                        }
                    } else if (d.getTypeParameters() == null || d.getTypeParameters().isEmpty()) {
                        if (d.getReturnTypeExpression() != null && wordFollows(d.getReturnTypeExpression())) {
                            d = d.withReturnTypeExpression(d.getReturnTypeExpression().withPrefix(Space.SINGLE_SPACE));
                        } else if (d.getReturnTypeExpression() == null && wordFollows(d.getName())) {
                            d = d.withName(d.getName().withPrefix(Space.SINGLE_SPACE));
                        }
                    }
                }
                return d;
            }

            private boolean markerMovedLast(List<J.Annotation> before, List<J.Annotation> after) {
                return before != after && after.get(after.size() - 1).getArguments() == null;
            }

            private boolean wordFollows(J tree) {
                if (!tree.getPrefix().isEmpty()) {
                    return false;
                }
                String printed = tree.printTrimmed(getCursor());
                return !printed.isEmpty() && Character.isJavaIdentifierStart(printed.codePointAt(0));
            }

            private List<J.Annotation> sort(List<J.Annotation> annotations) {
                if (annotations.size() < 2) {
                    return annotations;
                }
                List<J.Annotation> sortedAnnotations = new ArrayList<>(annotations);
                sortedAnnotations.sort(comparator);
                if (sortedAnnotations.equals(annotations)) {
                    return annotations;
                }
                return ListUtils.map(sortedAnnotations, (i, a) -> a.withPrefix(annotations.get(i).getPrefix()));
            }
        };
    }
}
