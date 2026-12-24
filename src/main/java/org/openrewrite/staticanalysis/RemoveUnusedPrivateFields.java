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
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.NoMissingTypes;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.tree.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.singleton;

@EqualsAndHashCode(callSuper = false)
@Value
public class RemoveUnusedPrivateFields extends Recipe {
    private static final AnnotationMatcher LOMBOK_ANNOTATION = new AnnotationMatcher("@lombok.*");
    private static final AnnotationMatcher SUPPRESS_WARNINGS = new AnnotationMatcher("@java.lang.SuppressWarnings");
    private static final AnnotationMatcher KOTLIN_SUPPRESS = new AnnotationMatcher("@kotlin.Suppress");

    String displayName = "Remove unused private fields";

    String description = "If a private field is declared but not used in the program, it can be considered " +
            "dead code and should therefore be removed. Dead fields clutter the class, increase its " +
            "memory footprint, and can mislead developers into thinking they are part of the class's behavior.";

    Set<String> tags = singleton("RSPEC-S1068");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        JavaIsoVisitor<ExecutionContext> visitor = new JavaIsoVisitor<ExecutionContext>() {
            @Value
            class CheckField {
                J.VariableDeclarations declarations;

                @Nullable
                Statement nextStatement;
            }

            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                if (unusedWarningsSuppressed()) {
                    return classDecl;
                }
                J.ClassDeclaration cd = super.visitClassDeclaration(classDecl, ctx);

                Iterator<Cursor> clz = getCursor().getPathAsCursors(c -> c.getValue() instanceof J.ClassDeclaration);
                if (clz.hasNext() && service(AnnotationService.class).matches(clz.next(), LOMBOK_ANNOTATION)) {
                    return cd;
                }

                List<CheckField> checkFields = new ArrayList<>();
                boolean skipSerialVersionUID = cd.getType() == null ||
                        cd.getType().isAssignableTo("java.io.Serializable");

                List<Statement> statements = cd.getBody().getStatements();
                for (int i = 0; i < statements.size(); i++) {
                    Statement statement = statements.get(i);
                    if (statement instanceof J.VariableDeclarations) {
                        J.VariableDeclarations vd = (J.VariableDeclarations) statement;
                        // RSPEC-S1068 does not apply serialVersionUID of Serializable classes, or fields with annotations.
                        if (!(skipSerialVersionUID && isSerialVersionUid(vd)) &&
                                vd.getLeadingAnnotations().isEmpty() &&
                                !(vd.getTypeExpression() instanceof J.AnnotatedType) &&
                                vd.hasModifier(J.Modifier.Type.Private)) {
                            Statement nextStatement = i < statements.size() - 1 ? statements.get(i + 1) : null;
                            checkFields.add(new CheckField(vd, nextStatement));
                        }
                    } else if (statement instanceof J.MethodDeclaration) {
                        // RSPEC-S1068 does not apply fields from classes with native methods.
                        J.MethodDeclaration md = (J.MethodDeclaration) statement;
                        if (md.hasModifier(J.Modifier.Type.Native)) {
                            return cd;
                        }
                    }
                }

                if (checkFields.isEmpty()) {
                    return cd;
                }

                J.ClassDeclaration outer = cd;
                for (Cursor parent = getCursor().getParent(); parent != null; parent = parent.getParent()) {
                    if (parent.getValue() instanceof J.ClassDeclaration) {
                        outer = parent.getValue();
                    }
                }
                for (CheckField checkField : checkFields) {
                    Map<J.VariableDeclarations.NamedVariable, List<J.Identifier>> inUse =
                            VariableUses.find(checkField.declarations, outer);
                    for (Map.Entry<J.VariableDeclarations.NamedVariable, List<J.Identifier>> entry : inUse.entrySet()) {
                        if (entry.getValue().isEmpty()) {
                            AtomicBoolean declarationDeleted = new AtomicBoolean();
                            J.VariableDeclarations.NamedVariable fieldToRemove = entry.getKey();
                            cd = (J.ClassDeclaration) new RemoveUnusedField(fieldToRemove).visitNonNull(cd, declarationDeleted);
                            if (fieldToRemove.getType() != null) {
                                maybeRemoveImport(fieldToRemove.getType().toString());
                            }
                            // a trailing comment on the removed field is in the next statement's prefix
                            if (declarationDeleted.get()) {
                                cd = (J.ClassDeclaration) new MaybeRemoveComment(checkField.nextStatement, cd).visitNonNull(cd, ctx);
                            }
                        }
                    }
                }

                return cd;
            }

            private boolean unusedWarningsSuppressed() {
                for (J.Annotation annotation : service(AnnotationService.class).getAllAnnotations(getCursor())) {
                    if ((SUPPRESS_WARNINGS.matches(annotation) || KOTLIN_SUPPRESS.matches(annotation)) &&
                            new JavaIsoVisitor<AtomicBoolean>() {
                                @Override
                                public J.Literal visitLiteral(J.Literal literal, AtomicBoolean found) {
                                    if (J.Literal.isLiteralValue(literal, "all") || J.Literal.isLiteralValue(literal, "unused")) {
                                        found.set(true);
                                    }
                                    return literal;
                                }
                            }.reduce(annotation, new AtomicBoolean(), getCursor()).get()) {
                        return true;
                    }
                }
                return false;
            }

            private boolean isSerialVersionUid(J.VariableDeclarations vd) {
                return vd.hasModifier(J.Modifier.Type.Private) &&
                        vd.hasModifier(J.Modifier.Type.Static) &&
                        vd.hasModifier(J.Modifier.Type.Final) &&
                        TypeUtils.isOfClassType(vd.getType(), "long") &&
                        vd.getVariables().stream().anyMatch(it -> "serialVersionUID".equals(it.getSimpleName()));
            }

        };
        return Preconditions.check(new NoMissingTypes(), Repeat.repeatUntilStable(visitor));
    }

    private static class VariableUses {
        public static Map<J.VariableDeclarations.NamedVariable, List<J.Identifier>> find(J.VariableDeclarations declarations, J.ClassDeclaration parent) {
            Map<J.VariableDeclarations.NamedVariable, List<J.Identifier>> found = new IdentityHashMap<>(declarations.getVariables().size());
            Map<String, J.VariableDeclarations.NamedVariable> signatureMap = new HashMap<>();
            Map<String, J.VariableDeclarations.NamedVariable> nameMap = new HashMap<>();

            for (J.VariableDeclarations.NamedVariable variable : declarations.getVariables()) {
                if (variable.getVariableType() != null) {
                    found.computeIfAbsent(variable, k -> new ArrayList<>());
                    // Note: Using a variable type signature is only safe to find uses of class fields.
                    signatureMap.put(variable.getVariableType().toString(), variable);
                    nameMap.put(variable.getSimpleName(), variable);
                }
            }

            JavaIsoVisitor<Map<J.VariableDeclarations.NamedVariable, List<J.Identifier>>> visitor =
                    new JavaIsoVisitor<Map<J.VariableDeclarations.NamedVariable, List<J.Identifier>>>() {

                        @Override
                        public J.Identifier visitIdentifier(J.Identifier identifier,
                                                            Map<J.VariableDeclarations.NamedVariable, List<J.Identifier>> identifiers) {
                            if (identifier.getFieldType() != null) {
                                J.VariableDeclarations.NamedVariable match = null;

                                String fieldTypeSignature = identifier.getFieldType().toString();
                                if (signatureMap.containsKey(fieldTypeSignature)) {
                                    match = signatureMap.get(fieldTypeSignature);
                                } else if (identifier.getFieldType().getOwner() != null) {
                                    // Fallback: match by name if it's a field reference from the same class
                                    J.VariableDeclarations.NamedVariable nameMatch = nameMap.get(identifier.getSimpleName());
                                    if (nameMatch != null && nameMatch.getVariableType() != null) {
                                        JavaType.FullyQualified ownerType = TypeUtils.asFullyQualified(identifier.getFieldType().getOwner());
                                        JavaType.FullyQualified parentType = parent.getType();
                                        if (ownerType != null && parentType != null &&
                                                TypeUtils.fullyQualifiedNamesAreEqual(ownerType.getFullyQualifiedName(), parentType.getFullyQualifiedName())) {
                                            match = nameMatch;
                                        }
                                    }
                                }

                                if (match != null) {
                                    Cursor parentCursor = getCursor().dropParentUntil(is ->
                                            is instanceof J.VariableDeclarations || is instanceof J.ClassDeclaration);

                                    if (!(parentCursor.getValue() instanceof J.VariableDeclarations && parentCursor.getValue() == declarations)) {
                                        if (declarations.getVariables().contains(match)) {
                                            identifiers.computeIfAbsent(match, k -> new ArrayList<>())
                                                    .add(identifier);
                                        }
                                    }
                                }
                            }
                            return super.visitIdentifier(identifier, identifiers);
                        }
                    };

            visitor.visit(parent, found);
            return found;
        }
    }

    @RequiredArgsConstructor
    private static class RemoveUnusedField extends JavaIsoVisitor<AtomicBoolean> {
        private final J.VariableDeclarations.NamedVariable namedVariable;

        @Override
        public J.@Nullable VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, AtomicBoolean declarationDeleted) {
            if (multiVariable.getVariables().size() == 1 && multiVariable.getVariables().contains(namedVariable)) {
                declarationDeleted.set(true);
                return null;
            }
            return super.visitVariableDeclarations(multiVariable, declarationDeleted);
        }

        @Override
        public J.VariableDeclarations.@Nullable NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, AtomicBoolean declarationDeleted) {
            if (variable == namedVariable) {
                return null;
            }
            return super.visitVariable(variable, declarationDeleted);
        }
    }

    @RequiredArgsConstructor
    private static class MaybeRemoveComment extends JavaIsoVisitor<ExecutionContext> {
        @Nullable
        private final Statement statement;

        private final J.ClassDeclaration classDeclaration;

        @Override
        public Statement visitStatement(Statement s, ExecutionContext ctx) {
            if (s == statement) {
                Space prefix = s.getPrefix();
                if (!prefix.getComments().isEmpty() && !prefix.getWhitespace().contains("\n")) {
                    return s.withPrefix(prefix
                            .withWhitespace(prefix.getComments().get(0).getSuffix())
                            .withComments(prefix.getComments().subList(1, prefix.getComments().size())
                            ));

                }
            }
            return super.visitStatement(s, ctx);
        }

        @Override
        public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration c, ExecutionContext ctx) {
            // a removed last field's trailing comment is in the end of the class body
            if (statement == null && c == classDeclaration) {
                Space end = c.getBody().getEnd();
                if (!end.getComments().isEmpty() && !end.getWhitespace().contains("\n")) {
                    return c.withBody(c.getBody().withEnd(end
                            .withWhitespace(end.getComments().get(0).getSuffix())
                            .withComments(end.getComments().subList(1, end.getComments().size()))
                    ));
                }
            }
            return super.visitClassDeclaration(c, ctx);
        }
    }

}
