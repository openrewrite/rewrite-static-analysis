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
                List<J.Annotation> sorted = sort(d.getLeadingAnnotations());
                if (needsSpaceAfter(sorted, d.getLeadingAnnotations())) {
                    if (d.getModifiers().isEmpty()) {
                        J.ClassDeclaration.Kind kind = d.getPadding().getKind();
                        d = d.getPadding().withKind(kind.withPrefix(spaceIfEmpty(kind.getPrefix())));
                    } else {
                        d = d.withModifiers(spaceBeforeFirst(d.getModifiers()));
                    }
                }
                return d.withLeadingAnnotations(sorted);
            }

            @Override
            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                J.VariableDeclarations d = super.visitVariableDeclarations(multiVariable, ctx);
                List<J.Annotation> sorted = sort(d.getLeadingAnnotations());
                if (needsSpaceAfter(sorted, d.getLeadingAnnotations())) {
                    if (!d.getModifiers().isEmpty()) {
                        d = d.withModifiers(spaceBeforeFirst(d.getModifiers()));
                    } else if (d.getTypeExpression() != null) {
                        d = d.withTypeExpression(d.getTypeExpression().withPrefix(spaceIfEmpty(d.getTypeExpression().getPrefix())));
                    }
                }
                return d.withLeadingAnnotations(sorted);
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                J.MethodDeclaration d = super.visitMethodDeclaration(method, ctx);
                List<J.Annotation> sorted = sort(d.getLeadingAnnotations());
                if (needsSpaceAfter(sorted, d.getLeadingAnnotations())) {
                    if (!d.getModifiers().isEmpty()) {
                        d = d.withModifiers(spaceBeforeFirst(d.getModifiers()));
                    } else if (d.getPadding().getTypeParameters() != null) {
                        J.TypeParameters typeParameters = d.getPadding().getTypeParameters();
                        d = d.getPadding().withTypeParameters(typeParameters.withPrefix(spaceIfEmpty(typeParameters.getPrefix())));
                    } else if (d.getReturnTypeExpression() != null) {
                        d = d.withReturnTypeExpression(d.getReturnTypeExpression().withPrefix(spaceIfEmpty(d.getReturnTypeExpression().getPrefix())));
                    } else {
                        d = d.withName(d.getName().withPrefix(spaceIfEmpty(d.getName().getPrefix())));
                    }
                }
                return d.withLeadingAnnotations(sorted);
            }

            /**
             * In {@code @A @B("b")final int i} nothing has to stand between the last annotation and the next word, but
             * an annotation without arguments would join that word.
             */
            private boolean needsSpaceAfter(List<J.Annotation> sorted, List<J.Annotation> original) {
                return sorted != original && sorted.get(sorted.size() - 1).getArguments() == null;
            }

            private List<J.Modifier> spaceBeforeFirst(List<J.Modifier> modifiers) {
                return ListUtils.mapFirst(modifiers, m -> m.withPrefix(spaceIfEmpty(m.getPrefix())));
            }

            private Space spaceIfEmpty(Space prefix) {
                return prefix.isEmpty() ? Space.SINGLE_SPACE : prefix;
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
