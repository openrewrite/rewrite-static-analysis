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
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavadocVisitor;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.tree.Javadoc;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public class RemoveEmptyJavaDocDeprecatedTag extends Recipe {

    private static final AnnotationMatcher DEPRECATED = new AnnotationMatcher("@java.lang.Deprecated");

    @Getter
    final String displayName = "Remove empty `@deprecated` Javadoc tags from `@Deprecated` elements";

    @Getter
    final String description = "Removes `@deprecated` Javadoc tags that have no description from classes, methods and fields " +
                               "that are already annotated with `@Deprecated`. The annotation marks the element as deprecated, " +
                               "so an empty tag adds no information.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            protected JavadocVisitor<ExecutionContext> getJavadocVisitor() {
                return new JavadocVisitor<ExecutionContext>(this) {
                    @Override
                    public @Nullable Javadoc visitDocComment(Javadoc.DocComment javadoc, ExecutionContext ctx) {
                        Javadoc.DocComment dc = (Javadoc.DocComment) super.visitDocComment(javadoc, ctx);
                        if (!service(AnnotationService.class).matches(getCursor().getParentTreeCursor(), DEPRECATED)) {
                            return dc;
                        }
                        List<Javadoc> body = new ArrayList<>(dc.getBody());
                        for (int i = body.size() - 1; i >= 0; i--) {
                            if (!(body.get(i) instanceof Javadoc.Deprecated)) {
                                continue;
                            }
                            // The tag's description includes the line break that ends its line
                            List<Javadoc> tagDescription = ((Javadoc.Deprecated) body.get(i)).getDescription();
                            if (!isBlank(tagDescription)) {
                                continue;
                            }
                            int from = i;
                            if (isBlank(body.subList(i + 1, body.size()))) {
                                // Last tag: also drop blank lines before the closing `*/`, but keep its line break
                                Javadoc closingLineBreak = body.get(body.size() - 1) instanceof Javadoc.LineBreak ?
                                        body.get(body.size() - 1) :
                                        tagDescription.stream().filter(Javadoc.LineBreak.class::isInstance).findFirst().orElse(null);
                                while (from > 0 && isBlank(body.get(from - 1))) {
                                    from--;
                                }
                                body.subList(from, body.size()).clear();
                                if (closingLineBreak != null) {
                                    body.add(closingLineBreak);
                                }
                            } else {
                                while (from > 0 && !(body.get(from) instanceof Javadoc.LineBreak)) {
                                    from--;
                                }
                                body.subList(from, i + 1).clear();
                                body.addAll(from, tagDescription);
                            }
                            i = from;
                        }
                        if (body.equals(dc.getBody())) {
                            return dc;
                        }
                        return isBlank(body) ? null : dc.withBody(body);
                    }
                };
            }
        };
    }

    private static boolean isBlank(List<Javadoc> docs) {
        return docs.stream().allMatch(RemoveEmptyJavaDocDeprecatedTag::isBlank);
    }

    private static boolean isBlank(Javadoc doc) {
        return doc instanceof Javadoc.LineBreak || doc instanceof Javadoc.Text && ((Javadoc.Text) doc).getText().trim().isEmpty();
    }
}
