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
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavadocVisitor;
import org.openrewrite.java.tree.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public class RemoveEmptyJavaDocDeprecatedTag extends Recipe {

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
            final RemoveEmptyDeprecatedTagVisitor tagVisitor = new RemoveEmptyDeprecatedTagVisitor();

            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                J.ClassDeclaration cd = super.visitClassDeclaration(classDecl, ctx);
                return isDeprecated(cd.getLeadingAnnotations()) ? cd.withComments(removeEmptyTags(cd.getComments(), ctx)) : cd;
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                J.MethodDeclaration md = super.visitMethodDeclaration(method, ctx);
                return isDeprecated(md.getLeadingAnnotations()) ? md.withComments(removeEmptyTags(md.getComments(), ctx)) : md;
            }

            @Override
            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                J.VariableDeclarations vd = super.visitVariableDeclarations(multiVariable, ctx);
                return isDeprecated(vd.getLeadingAnnotations()) ? vd.withComments(removeEmptyTags(vd.getComments(), ctx)) : vd;
            }

            private boolean isDeprecated(List<J.Annotation> annotations) {
                return annotations.stream().anyMatch(a -> TypeUtils.isOfClassType(a.getType(), "java.lang.Deprecated"));
            }

            private List<Comment> removeEmptyTags(List<Comment> comments, ExecutionContext ctx) {
                return ListUtils.map(comments, it -> it instanceof Javadoc.DocComment ?
                        (Comment) tagVisitor.visit((Javadoc.DocComment) it, ctx, getCursor().getParentTreeCursor()) :
                        it);
            }
        };
    }

    private static class RemoveEmptyDeprecatedTagVisitor extends JavadocVisitor<ExecutionContext> {
        RemoveEmptyDeprecatedTagVisitor() {
            super(new JavaIsoVisitor<>());
        }

        @Override
        public @Nullable Javadoc visitDocComment(Javadoc.DocComment javadoc, ExecutionContext ctx) {
            // A leading null lets a tag on the first line be handled like any other; nulls are never added to the new body.
            List<Javadoc> body = new ArrayList<>(javadoc.getBody());
            body.add(0, null);
            List<Javadoc> newBody = new ArrayList<>(body.size());
            boolean changed = false;

            for (int i = 0; i < body.size(); i++) {
                Javadoc currentDoc = body.get(i);
                Javadoc nextDoc = i + 1 < body.size() ? body.get(i + 1) : null;
                if (nextDoc instanceof Javadoc.Deprecated &&
                    ((Javadoc.Deprecated) nextDoc).getDescription().stream().allMatch(d -> d instanceof Javadoc.LineBreak ||
                            d instanceof Javadoc.Text && ((Javadoc.Text) d).getText().trim().isEmpty())) {
                    List<Javadoc> tagDescription = ((Javadoc.Deprecated) nextDoc).getDescription();
                    // The last tag in the comment carries the line break that precedes the closing `*/`.
                    if (i + 1 == body.size() - 1) {
                        if (!newBody.isEmpty() && newBody.get(newBody.size() - 1) instanceof Javadoc.LineBreak) {
                            newBody.remove(newBody.size() - 1);
                        }
                        if (!tagDescription.isEmpty() && tagDescription.get(0) instanceof Javadoc.LineBreak) {
                            newBody.add(tagDescription.get(0));
                        }
                    }
                    // Skip the tag together with the margin text that precedes it on its line.
                    i++;
                    changed = true;
                    continue;
                }
                if (currentDoc != null) {
                    newBody.add(currentDoc);
                }
            }

            if (!changed) {
                return javadoc;
            }

            // Drop blank lines left at the end, then restore a single closing line break.
            Javadoc.LineBreak closingLineBreak = null;
            while (!newBody.isEmpty()) {
                Javadoc last = newBody.get(newBody.size() - 1);
                if (last instanceof Javadoc.LineBreak) {
                    if (closingLineBreak == null) {
                        closingLineBreak = (Javadoc.LineBreak) last;
                    }
                } else if (!(last instanceof Javadoc.Text && ((Javadoc.Text) last).getText().trim().isEmpty())) {
                    break;
                }
                newBody.remove(newBody.size() - 1);
            }
            if (newBody.isEmpty()) {
                return null;
            }
            if (closingLineBreak != null) {
                String margin = closingLineBreak.getMargin();
                newBody.add(margin.endsWith("*") ? closingLineBreak.withMargin(margin.substring(0, margin.length() - 1)) : closingLineBreak);
            }
            return javadoc.withBody(newBody);
        }
    }
}
