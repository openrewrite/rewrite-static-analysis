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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static java.util.Collections.singleton;

public class UnnecessaryPrimitiveAnnotations extends Recipe {
    private static final AnnotationMatcher CHECK_FOR_NULL_ANNOTATION_MATCHER = new AnnotationMatcher("@javax.annotation.CheckForNull");
    private static final AnnotationMatcher NULLABLE_ANNOTATION_MATCHER = new AnnotationMatcher("@javax.annotation.Nullable");

    @Getter
    final String displayName = "Remove `@Nullable` and `@CheckForNull` annotations from primitives";

    @Getter
    final String description = "Primitives can't be null anyway, so the `javax.annotation.Nullable` and " +
            "`javax.annotation.CheckForNull` annotations are " +
            "not useful in this context. Leaving them in place gives the false " +
            "impression that a null value is possible, which can confuse readers " +
            "and static analysis tools alike.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S4682");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(
                Preconditions.or(new UsesType<>("javax.annotation.CheckForNull", false), new UsesType<>("javax.annotation.Nullable", false)),
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                        J.MethodDeclaration md = super.visitMethodDeclaration(method, ctx);
                        if (md.getReturnTypeExpression() != null &&
                                !(md.getReturnTypeExpression() instanceof J.ArrayType) &&
                                md.getReturnTypeExpression().getType() instanceof JavaType.Primitive) {
                            List<J.Annotation> kept = filterAnnotations(md.getLeadingAnnotations());
                            if (kept != md.getLeadingAnnotations()) {
                                String whitespace = md.getLeadingAnnotations().get(0).getPrefix().getWhitespace();
                                md = md.withLeadingAnnotations(withFirstWhitespace(kept, whitespace));
                                if (kept.isEmpty()) {
                                    J.TypeParameters typeParameters = md.getPadding().getTypeParameters();
                                    if (!md.getModifiers().isEmpty()) {
                                        md = md.withModifiers(Space.formatFirstPrefix(md.getModifiers(), Space.firstPrefix(md.getModifiers()).withWhitespace(whitespace)));
                                    } else if (typeParameters != null) {
                                        md = md.getPadding().withTypeParameters(typeParameters.withPrefix(typeParameters.getPrefix().withWhitespace(whitespace)));
                                    } else {
                                        md = md.withReturnTypeExpression(md.getReturnTypeExpression().withPrefix(md.getReturnTypeExpression().getPrefix().withWhitespace(whitespace)));
                                    }
                                }
                            }
                        }
                        return md;
                    }

                    @Override
                    public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                        J.VariableDeclarations varDecls = super.visitVariableDeclarations(multiVariable, ctx);
                        if (varDecls.getType() instanceof JavaType.Primitive && varDecls.getVariables().stream().noneMatch(nv -> nv.getType() instanceof JavaType.Array)) {
                            List<J.Annotation> kept = filterAnnotations(varDecls.getLeadingAnnotations());
                            if (kept != varDecls.getLeadingAnnotations()) {
                                String whitespace = varDecls.getLeadingAnnotations().get(0).getPrefix().getWhitespace();
                                varDecls = varDecls.withLeadingAnnotations(withFirstWhitespace(kept, whitespace));
                                if (kept.isEmpty()) {
                                    if (!varDecls.getModifiers().isEmpty()) {
                                        varDecls = varDecls.withModifiers(Space.formatFirstPrefix(varDecls.getModifiers(), Space.firstPrefix(varDecls.getModifiers()).withWhitespace(whitespace)));
                                    } else if (varDecls.getTypeExpression() != null) {
                                        varDecls = varDecls.withTypeExpression(varDecls.getTypeExpression().withPrefix(varDecls.getTypeExpression().getPrefix().withWhitespace(whitespace)));
                                    }
                                }
                            }
                        }
                        return varDecls;
                    }

                    private List<J.Annotation> withFirstWhitespace(List<J.Annotation> annotations, String whitespace) {
                        return ListUtils.mapFirst(annotations, a -> a.withPrefix(a.getPrefix().withWhitespace(whitespace)));
                    }

                    private List<J.Annotation> filterAnnotations(List<J.Annotation> annotations) {
                        return ListUtils.filter(annotations, anno -> {
                            if (NULLABLE_ANNOTATION_MATCHER.matches(anno) || CHECK_FOR_NULL_ANNOTATION_MATCHER.matches(anno)) {
                                maybeRemoveImport("javax.annotation.CheckForNull");
                                maybeRemoveImport("javax.annotation.Nullable");
                                return false;
                            }
                            return true;
                        });
                    }
                }
        );
    }
}
