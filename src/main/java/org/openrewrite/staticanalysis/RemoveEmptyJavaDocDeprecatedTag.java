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
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.internal.StringUtils;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavadocVisitor;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.Javadoc;

import java.time.Duration;
import java.util.List;

public class RemoveEmptyJavaDocDeprecatedTag extends Recipe {

    private static final AnnotationMatcher DEPRECATED = new AnnotationMatcher("@java.lang.Deprecated");

    @Getter
    final String displayName = "Remove empty `@deprecated` Javadoc tags from `@Deprecated` elements";

    @Getter
    final String description = "Removes `@deprecated` Javadoc tags that have no description from classes, methods, fields " +
                               "and enum constants that are already annotated with `@Deprecated`. The annotation marks the " +
                               "element as deprecated, so an empty tag adds no information.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesType<>("java.lang.Deprecated", false), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            protected JavadocVisitor<ExecutionContext> getJavadocVisitor() {
                return new JavadocVisitor<ExecutionContext>(this) {
                    @Override
                    public @Nullable Javadoc visitDocComment(Javadoc.DocComment javadoc, ExecutionContext ctx) {
                        List<Javadoc> body = javadoc.getBody();
                        if (body.stream().noneMatch(RemoveEmptyJavaDocDeprecatedTag::isEmptyDeprecatedTag)) {
                            return javadoc;
                        }
                        Cursor owner = getCursor().getParentTreeCursor();
                        // The first enum constant's Javadoc sits in the prefix of the enclosing `J.EnumValueSet`
                        J element = owner.getValue() instanceof J.EnumValueSet ?
                                ((J.EnumValueSet) owner.getValue()).getEnums().get(0) :
                                owner.getValue();
                        // `AnnotationService` does not return the annotations of enum constants
                        boolean deprecated = element instanceof J.EnumValue ?
                                ((J.EnumValue) element).getAnnotations().stream().anyMatch(DEPRECATED::matches) :
                                service(AnnotationService.class).matches(owner, DEPRECATED);
                        if (!deprecated) {
                            return javadoc;
                        }
                        List<Javadoc> newBody = ListUtils.flatMap(body, (i, doc) -> {
                            if (isEmptyDeprecatedTag(doc)) {
                                // The tag's description holds the line break that ends its line, and those of blank lines after it
                                List<Javadoc> description = ((Javadoc.Deprecated) doc).getDescription();
                                int lineBreaksBefore = 0;
                                for (int j = i - 1; j >= 0 && isBlank(body.get(j)); j--) {
                                    if (body.get(j) instanceof Javadoc.LineBreak) {
                                        lineBreaksBefore++;
                                    }
                                }
                                // Keep a single blank line when there are blank lines on both sides of the tag
                                return lineBreaksBefore > 1 && !description.isEmpty() ?
                                        description.subList(description.size() - 1, description.size()) :
                                        description;
                            }
                            // Drop the margin in front of the tag on its line
                            int next = i + 1;
                            while (next < body.size() && body.get(next) instanceof Javadoc.Text && isBlank(body.get(next))) {
                                next++;
                            }
                            return isBlank(doc) && next < body.size() && isEmptyDeprecatedTag(body.get(next)) ? null : doc;
                        });
                        // Drop blank lines left in front of the closing `*/`, but keep its line break
                        int contentEnd = newBody.size();
                        while (contentEnd > 0 && isBlank(newBody.get(contentEnd - 1))) {
                            contentEnd--;
                        }
                        if (contentEnd == 0) {
                            return null;
                        }
                        int end = contentEnd;
                        return javadoc.withBody(ListUtils.map(newBody, (i, doc) -> i < end ||
                                newBody.subList(i + 1, newBody.size()).stream().noneMatch(Javadoc.LineBreak.class::isInstance) ? doc : null));
                    }
                };
            }
        });
    }

    private static boolean isEmptyDeprecatedTag(Javadoc doc) {
        return doc instanceof Javadoc.Deprecated &&
               ((Javadoc.Deprecated) doc).getDescription().stream().allMatch(RemoveEmptyJavaDocDeprecatedTag::isBlank);
    }

    private static boolean isBlank(Javadoc doc) {
        return doc instanceof Javadoc.LineBreak || doc instanceof Javadoc.Text && StringUtils.isBlank(((Javadoc.Text) doc).getText());
    }
}
