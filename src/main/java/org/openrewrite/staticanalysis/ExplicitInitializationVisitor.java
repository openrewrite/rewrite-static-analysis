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

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.openrewrite.Cursor;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.style.Checkstyle;
import org.openrewrite.java.style.ExplicitInitializationStyle;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.style.Style;

@NoArgsConstructor
@AllArgsConstructor
public class ExplicitInitializationVisitor<P> extends JavaIsoVisitor<P> {
    private static final AnnotationMatcher LOMBOK_VALUE = new AnnotationMatcher("@lombok.Value");
    private static final AnnotationMatcher LOMBOK_FIELD_DEFAULTS_MAKE_FINAL =
            new AnnotationMatcher("@lombok.experimental.FieldDefaults(makeFinal = true)");
    private static final AnnotationMatcher LOMBOK_NON_FINAL = new AnnotationMatcher("@lombok.experimental.NonFinal");
    private static final AnnotationMatcher LOMBOK_BUILDER_DEFAULT = new AnnotationMatcher("@lombok.Builder.Default");

    private ExplicitInitializationStyle style;

    @Override
    public @Nullable J visit(@Nullable Tree tree, P p) {
        if (style == null && tree instanceof SourceFile) {
            style = Style.from(ExplicitInitializationStyle.class, (SourceFile)tree, Checkstyle::explicitInitialization);
        }
        return super.visit(tree, p);
    }

    @Override
    public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, P p) {
        J.VariableDeclarations.NamedVariable v = super.visitVariable(variable, p);
        Cursor variableDeclsCursor = getCursor().getParentTreeCursor();
        Cursor maybeBlockOrGType = variableDeclsCursor.getParentTreeCursor();
        if (maybeBlockOrGType.getParent() == null || maybeBlockOrGType.getParent().getParent() == null) {
            // Groovy type.
            return v;
        }
        Cursor maybeClassDeclCursor = maybeBlockOrGType.getParentTreeCursor(); // maybe J.ClassDecl or J.NewClass
        J maybeClassDecl = maybeClassDeclCursor.getValue();
        if (!(maybeClassDecl instanceof J.ClassDeclaration || maybeClassDecl instanceof J.NewClass)) {
            return v;
        }

        if (!(maybeClassDecl instanceof J.NewClass) &&
                J.ClassDeclaration.Kind.Type.Class != ((J.ClassDeclaration) maybeClassDecl).getKind()) {
            return v;
        }

        if (!(variableDeclsCursor.getValue() instanceof J.VariableDeclarations)) {
            return v;
        }
        J.VariableDeclarations variableDecls = variableDeclsCursor.getValue();
        AnnotationService annotationService = service(AnnotationService.class);
        // Lombok `@Value` and `@FieldDefaults(makeFinal = true)` make non-static fields `final`
        // unless opted out with `@NonFinal` (see issue #1116).
        if (maybeClassDecl instanceof J.ClassDeclaration &&
                !variableDecls.hasModifier(J.Modifier.Type.Static) &&
                !annotationService.matches(variableDeclsCursor, LOMBOK_NON_FINAL) &&
                (annotationService.matches(maybeClassDeclCursor, LOMBOK_VALUE) ||
                 annotationService.matches(maybeClassDeclCursor, LOMBOK_FIELD_DEFAULTS_MAKE_FINAL))) {
            return v;
        }
        JavaType.Primitive primitive = TypeUtils.asPrimitive(variable.getType());
        JavaType.Array array = TypeUtils.asArray(variable.getType());

        if (annotationService.matches(variableDeclsCursor, LOMBOK_BUILDER_DEFAULT)) {
            return v;
        }
        // C# const fields require an initializer even when it is the type's default value.
        if (variable.getInitializer() instanceof J.Literal && !variableDecls.hasModifier(J.Modifier.Type.Final) &&
                variableDecls.getModifiers().stream().noneMatch(modifier -> "const".equals(modifier.getKeyword()))) {
            J.Literal literalInit = (J.Literal) variable.getInitializer();
            if (TypeUtils.asFullyQualified(variable.getType()) != null && JavaType.Primitive.Null == literalInit.getType()) {
                v = v.withInitializer(null);
            } else if (primitive != null && !Boolean.TRUE.equals(style.getOnlyObjectReferences())) {
                switch (primitive) {
                    case Boolean:
                        if (J.Literal.isLiteralValue(literalInit, false)) {
                            v = v.withInitializer(null);
                        }
                        break;
                    case Char:
                        if (literalInit.getValue() instanceof Character && (Character) literalInit.getValue() == 0) {
                            v = v.withInitializer(null);
                        }
                        break;
                    case Int:
                    case Long:
                    case Short:
                        if (literalInit.getValue() instanceof Number && ((Number) literalInit.getValue()).longValue() == 0) {
                            v = v.withInitializer(null);
                        }
                        break;
                }
            } else if (array != null && JavaType.Primitive.Null == literalInit.getType()) {
                v = v.withInitializer(null)
                        .withDimensionsAfterName(ListUtils.map(v.getDimensionsAfterName(), (i, dim) ->
                                i == 0 ? dim.withBefore(Space.EMPTY) : dim));
            }
        }
        return v.getInitializer() == null && variable.getInitializer() != null &&
               WrittenBeforeInitializer.test(variable, maybeBlockOrGType) ? variable : v;
    }
}
