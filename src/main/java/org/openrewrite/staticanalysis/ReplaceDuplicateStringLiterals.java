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
import lombok.experimental.NonFinal;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.internal.StringUtils;
import org.openrewrite.java.*;
import org.openrewrite.java.marker.JavaSourceSet;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.SearchResult;

import java.time.Duration;
import java.util.*;

import static java.util.Collections.emptyList;
import static java.util.Collections.singleton;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.toSet;

import static org.openrewrite.Tree.randomId;

@EqualsAndHashCode(callSuper = false)
@Value
public class ReplaceDuplicateStringLiterals extends Recipe {

    @Option(displayName = "Apply recipe to test source set",
            description = "Changes only apply to main by default. `includeTestSources` will apply the recipe to `test` source files.",
            required = false)
    @Nullable
    Boolean includeTestSources;

    String displayName = "Replace duplicate `String` literals";

    String description = "Replaces `String` literals with a length of 5 or greater repeated a minimum of 3 times. " +
               "Qualified `String` literals include final Strings, method invocations, and new class invocations. " +
               "Adds a new `private static final String` or uses an existing equivalent class field. " +
               "A new variable name will be generated based on the literal value if an existing field does not exist. " +
               "The generated name will append a numeric value to the variable name if a name already exists in the compilation unit. " +
               "Centralizing repeated string values into constants makes refactoring safer and reduces the risk of inconsistent updates.";

    Set<String> tags = singleton("RSPEC-S1192");

    Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    int maxVariableLength = 40;

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        TreeVisitor<?, ExecutionContext> inIncludedSourceSet = new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof JavaSourceFile && (Boolean.TRUE.equals(includeTestSources) ||
                        tree.getMarkers().findFirst(JavaSourceSet.class).filter(s -> "main".equals(s.getName())).isPresent())) {
                    return SearchResult.found(tree);
                }
                return tree;
            }
        };
        return Preconditions.check(inIncludedSourceSet, new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                if (classDecl.getType() == null) {
                    return classDecl;
                }

                DuplicateLiteralInfo duplicateLiteralInfo = DuplicateLiteralInfo.find(classDecl);
                Map<String, List<J.Literal>> duplicateLiteralsMap = duplicateLiteralInfo.getDuplicateLiterals();
                if (duplicateLiteralsMap.isEmpty()) {
                    return classDecl;
                }
                Map<String, String> fieldValueToFieldName = duplicateLiteralInfo.getFieldValueToFieldName();
                Set<String> variableNames = VariableNameUtils.findNamesInScope(getCursor()).stream()
                        .filter(i -> !fieldValueToFieldName.containsValue(i)).collect(toSet());
                String classFqn = classDecl.getType().getFullyQualifiedName();
                Map<J.Literal, String> replacements = new HashMap<>();
                for (Map.Entry<String, List<J.Literal>> entry : duplicateLiteralsMap.entrySet()) {
                    String valueOfLiteral = entry.getKey();
                    List<J.Literal> duplicateLiterals = duplicateLiteralsMap.get(valueOfLiteral);
                    String classFieldName = fieldValueToFieldName.get(valueOfLiteral);
                    String variableName;
                    if (classFieldName != null) {
                        String maybeVariableName = getNameWithoutShadow(classFieldName, variableNames);
                        if (duplicateLiteralInfo.otherVariableNames.contains(maybeVariableName)) {
                            variableNames.add(maybeVariableName);
                            maybeVariableName = getNameWithoutShadow(classFieldName, variableNames);
                        }

                        variableName = maybeVariableName;
                        if (StringUtils.isBlank(variableName)) {
                            continue;
                        }
                        if (!classFieldName.equals(variableName)) {
                            doAfterVisit(new ChangeFieldName<>(classFqn, classFieldName, variableName));
                        }
                    } else {
                        variableName = getNameWithoutShadow(transformToVariableName(valueOfLiteral), variableNames);
                        if (StringUtils.isBlank(variableName)) {
                            continue;
                        }
                        J.Literal replaceLiteral = duplicateLiterals.get(0).withId(randomId());
                        String modifiers = classDecl.getKind() == J.ClassDeclaration.Kind.Type.Interface ? "" : "private static final ";
                        JavaTemplate template = JavaTemplate.builder(modifiers + "String " + variableName + " = #{any(String)};").build();
                        if (classDecl.getKind() == J.ClassDeclaration.Kind.Type.Enum) {
                            J.Block applied = template
                                    .apply(new Cursor(getCursor(), classDecl.getBody()), classDecl.getBody().getCoordinates().lastStatement(), replaceLiteral);
                            List<Statement> statements = applied.getStatements();
                            int last = statements.size() - 1;
                            classDecl = classDecl.withBody(applied.withStatements(
                                    ListUtils.insert(statements.subList(0, last), statements.get(last), 1)));
                        } else {
                            classDecl = classDecl.withBody(
                                    template
                                            .apply(new Cursor(getCursor(), classDecl.getBody()), classDecl.getBody().getCoordinates().firstStatement(), replaceLiteral));
                        }
                    }
                    variableNames.add(variableName);
                    entry.getValue().forEach(v -> replacements.put(v, variableName));
                }
                return replacements.isEmpty() ? classDecl :
                        (J.ClassDeclaration) new ReplaceStringLiterals(classDecl, replacements).visitNonNull(classDecl, ctx, getCursor().getParentOrThrow());
            }

            private String getNameWithoutShadow(String name, Set<String> variableNames) {
                String transformedName = transformToVariableName(name);
                String newName = transformedName;
                int append = 0;
                while (variableNames.contains(newName)) {
                    append++;
                    newName = transformedName + "_" + append;
                }
                return newName;
            }

            /**
             * Convert a `String` value to a variable name with naming convention of all caps delimited by `_`.
             * Special characters are filtered out to meet regex convention: ^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$
             */
            private String transformToVariableName(String valueOfLiteral) {
                boolean prevIsLower = false;
                boolean prevIsCharacter = false;
                StringBuilder newName = new StringBuilder();
                for (int i = 0; i < valueOfLiteral.length(); i++) {
                    char c = valueOfLiteral.charAt(i);
                    if (i > 0 && (Character.isUpperCase(c) && prevIsLower || !prevIsCharacter) &&
                        newName.length() > 0 && newName.charAt(newName.length() - 1) != '_') {
                        newName.append('_');
                    }
                    prevIsCharacter = Character.isLetterOrDigit(c);
                    if (prevIsCharacter) {
                        if (newName.length() == 0 && Character.isDigit(c)) {
                            newName.append("A_");
                        }
                        newName.append(Character.toUpperCase(c));
                        prevIsLower = Character.isLowerCase(c);
                    }
                }
                String newNameString = newName.toString();
                while (newNameString.length() > maxVariableLength){
                    int indexOf = newNameString.lastIndexOf("_");
                    newNameString = newNameString.substring(0, indexOf > -1 ? indexOf : maxVariableLength);
                }
                return VariableNameUtils.normalizeName(newNameString);
            }
        });
    }

    private static boolean isPrivateStaticFinalVariable(J.VariableDeclarations.NamedVariable variable) {
        return variable.getVariableType() != null && variable.getVariableType().hasFlags(Flag.Private, Flag.Static, Flag.Final);
    }

    @Value
    private static class DuplicateLiteralInfo {
        Map<String, String> fieldValueToFieldName;
        Set<String> otherVariableNames;

        @NonFinal
        Map<String, List<J.Literal>> duplicateLiterals;

        public static DuplicateLiteralInfo find(J.ClassDeclaration inClass) {
            DuplicateLiteralInfo result = new DuplicateLiteralInfo(new LinkedHashMap<>(), new HashSet<>(), new HashMap<>());
            List<J.VariableDeclarations.NamedVariable> nestedConstants = new ArrayList<>();
            new JavaIsoVisitor<Integer>() {

                @Override
                public J.Annotation visitAnnotation(J.Annotation annotation, Integer integer) {
                    // Literals in annotations cannot be replaced with variables and should be ignored
                    return annotation;
                }

                @Override
                public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, Integer integer) {
                    J.VariableDeclarations.NamedVariable v = super.visitVariable(variable, integer);
                    Cursor parentScope = getCursor().dropParentUntil(is -> is instanceof J.ClassDeclaration || is instanceof J.MethodDeclaration);
                    Object value = v.getInitializer() instanceof J.Literal ? ((J.Literal) v.getInitializer()).getValue() : null;
                    boolean constant = parentScope.getValue() instanceof J.ClassDeclaration &&
                                       isPrivateStaticFinalVariable(variable) && value instanceof String;
                    // A constant of a nested class is not in scope in this class.
                    if (constant && parentScope.<J.ClassDeclaration>getValue().isScope(inClass)) {
                        result.fieldValueToFieldName.putIfAbsent((String) value, v.getSimpleName());
                    } else if (constant) {
                        nestedConstants.add(v);
                    } else {
                        // Any other variable of this name may hide the constant where a literal is replaced.
                        result.otherVariableNames.add(v.getSimpleName());
                    }
                    return v;
                }

                @Override
                public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, Integer integer) {
                    if (!classDecl.isScope(inClass)) {
                        addInheritedNames(classDecl.getType());
                    }
                    return super.visitClassDeclaration(classDecl, integer);
                }

                @Override
                public J.NewClass visitNewClass(J.NewClass newClass, Integer integer) {
                    if (newClass.getBody() != null) {
                        addInheritedNames(TypeUtils.asFullyQualified(newClass.getType()));
                    }
                    return super.visitNewClass(newClass, integer);
                }

                private void addInheritedNames(JavaType.@Nullable FullyQualified type) {
                    if (type == null) {
                        return;
                    }
                    addMemberNames(type.getSupertype());
                    type.getInterfaces().forEach(this::addMemberNames);
                }

                private void addMemberNames(JavaType.@Nullable FullyQualified type) {
                    if (type != null) {
                        for (JavaType.Variable member : type.getMembers()) {
                            if (!member.hasFlags(Flag.Private)) {
                                result.otherVariableNames.add(member.getName());
                            }
                        }
                        addInheritedNames(type);
                    }
                }

                @Override
                public J.Literal visitLiteral(J.Literal literal, Integer integer) {
                    if (JavaType.Primitive.String == literal.getType() &&
                        literal.getValue() instanceof String &&
                        ((String) literal.getValue()).length() >= 5) {

                        Cursor parent = getCursor().dropParentUntil(is -> is instanceof J.ClassDeclaration ||
                                                                          is instanceof J.Annotation ||
                                                                          is instanceof J.VariableDeclarations.NamedVariable ||
                                                                          is instanceof J.NewClass ||
                                                                          is instanceof J.MethodInvocation);
                        // EnumValue can accept constructor arguments, including string literals
                        // But the static field can't be placed before them, so these literals are ineligible for replacement
                        if (parent.getValue() instanceof J.NewClass && parent.firstEnclosing(J.EnumValueSet.class) != null) {
                            return literal;
                        }

                        if ((parent.getValue() instanceof J.VariableDeclarations.NamedVariable && !isPrivateStaticFinalVariable(parent.getValue())) ||
                             parent.getValue() instanceof J.NewClass ||
                             parent.getValue() instanceof J.MethodInvocation) {

                            result.duplicateLiterals.computeIfAbsent((String) literal.getValue(), k -> new ArrayList<>(1)).add(literal);
                        }
                    }
                    return literal;
                }

            }.visit(inClass, 0);
            for (J.VariableDeclarations.NamedVariable nested : nestedConstants) {
                // A nested constant with the same name and the same value may hide this class's constant.
                Object value = ((J.Literal) requireNonNull(nested.getInitializer())).getValue();
                if (!nested.getSimpleName().equals(result.fieldValueToFieldName.get(value))) {
                    result.otherVariableNames.add(nested.getSimpleName());
                }
            }
            Map<String, List<J.Literal>> filteredMap = new TreeMap<>(Comparator.reverseOrder());
            for (Map.Entry<String, List<J.Literal>> entry : result.duplicateLiterals.entrySet()) {
                if (entry.getValue().size() >= 3) {
                    filteredMap.put(entry.getKey(), entry.getValue());
                }
            }
            result.duplicateLiterals = filteredMap;

            return result;
        }
    }

    @EqualsAndHashCode(callSuper = false)
    @Value
    private static class ReplaceStringLiterals extends JavaVisitor<ExecutionContext> {
        J.ClassDeclaration isClass;
        Map<J.Literal, String> replacements;

        @Override
        public J visitLiteral(J.Literal literal, ExecutionContext ctx) {
            String variableName = replacements.get(literal);
            if (variableName != null) {
                return new J.Identifier(
                        randomId(),
                        literal.getPrefix(),
                        literal.getMarkers(),
                        emptyList(),
                        variableName,
                        JavaType.Primitive.String,
                        new JavaType.Variable(
                                null,
                                Flag.flagsToBitMap(EnumSet.of(Flag.Private, Flag.Static, Flag.Final)),
                                variableName,
                                isClass.getType(),
                                JavaType.Primitive.String,
                                emptyList()
                        )
                );
            }
            return literal;
        }
    }
}
