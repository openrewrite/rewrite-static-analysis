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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.staticanalysis.groovy.GroovyFileChecker;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static java.util.Collections.singleton;

public class ExternalizableHasNoArgsConstructor extends Recipe {

    private static final JavaType EXTERNALIZABLE_TYPE = JavaType.buildType("java.io.Externalizable");

    @Getter
    final String displayName = "`Externalizable` classes have no-arguments constructor";

    @Getter
    final String description = "`Externalizable` classes handle both serialization and " +
            "deserialization and must have a no-args constructor for the deserialization " +
            "process. Without a public no-argument constructor, the JVM cannot instantiate " +
            "the object during deserialization and will throw an " +
            "`InvalidClassException` at runtime.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(20);

    @Getter
    final Set<String> tags = singleton("RSPEC-S2060");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        // Constructor detection and generation below require Java-style declarations. Kotlin
        // constructors may delegate to a primary constructor or use default arguments, which
        // cannot be safely remediated by inserting an empty Java constructor.
        return Preconditions.check(Preconditions.and(
                        Preconditions.or(new JavaFileChecker<>(), new GroovyFileChecker<>()),
                        new UsesType<>("java.io.Externalizable", false)),
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                        J.ClassDeclaration cd = super.visitClassDeclaration(classDecl, ctx);
                        if (TypeUtils.isAssignableTo(EXTERNALIZABLE_TYPE, cd.getType())) {
                            boolean hasFinalUninitializedFieldVar = false;
                            Integer firstMethodDeclarationIndex = null;
                            List<Statement> statements = cd.getBody().getStatements();

                            for (int i = 0; i < statements.size(); i++) {
                                Statement statement = statements.get(i);
                                if (statement instanceof J.VariableDeclarations) {
                                    J.VariableDeclarations varDecls = (J.VariableDeclarations) statement;
                                    if (J.Modifier.hasModifier(varDecls.getModifiers(), J.Modifier.Type.Final) &&
                                            varDecls.getVariables().stream().anyMatch(v -> v.getInitializer() == null)) {
                                        hasFinalUninitializedFieldVar = true;
                                        break;
                                    }
                                }
                                // The new no-args constructor should be the first methodDeclaration
                                if (statement instanceof J.MethodDeclaration && firstMethodDeclarationIndex == null) {
                                    firstMethodDeclarationIndex = i;
                                }
                            }
                            if (!hasFinalUninitializedFieldVar && !hasNoArgsConstructor(cd) && parentClassHasNoArgsConstructor(cd)) {
                                cd = JavaTemplate.builder("public " + cd.getSimpleName() + "() {}")
                                        .contextSensitive()
                                        .build()
                                        .apply(updateCursor(cd), cd.getBody().getCoordinates().lastStatement());
                                if (firstMethodDeclarationIndex != null) {
                                    List<Statement> withConstructor = cd.getBody().getStatements();
                                    cd = cd.withBody(cd.getBody().withStatements(ListUtils.insert(
                                            statements, withConstructor.get(withConstructor.size() - 1), firstMethodDeclarationIndex)));
                                }
                            }
                        }
                        return cd;
                    }

                    private boolean hasNoArgsConstructor(J.ClassDeclaration cd) {
                        boolean hasNoArgsConstructor = false;
                        boolean hasDefaultConstructor = true;
                        for (Statement statement : cd.getBody().getStatements()) {
                            if (statement instanceof J.MethodDeclaration) {
                                J.MethodDeclaration md = (J.MethodDeclaration) statement;
                                if (md.isConstructor()) {
                                    if (md.getParameters().isEmpty() || md.getParameters().get(0) instanceof J.Empty) {
                                        hasNoArgsConstructor = true;
                                    } else {
                                        hasDefaultConstructor = false;
                                    }
                                }
                            }
                        }
                        return hasDefaultConstructor || hasNoArgsConstructor;
                    }

                    private boolean parentClassHasNoArgsConstructor(J.ClassDeclaration cd) {
                        if (cd.getExtends() == null) {
                            return true;
                        }

                        JavaType.FullyQualified parentFq = TypeUtils.asFullyQualified(cd.getExtends().getType());
                        if (parentFq == null) {
                            return false;
                        }

                        boolean hasNoArgsConstructor = false;
                        boolean hasDefaultConstructor = true;

                        for (JavaType.Method method : parentFq.getMethods()) {
                            if ("<constructor>".equals(method.getName())) {
                                if (method.getParameterTypes().isEmpty()) {
                                    hasNoArgsConstructor = true;
                                } else {
                                    hasDefaultConstructor = false;
                                }
                            }
                        }
                        return hasDefaultConstructor || hasNoArgsConstructor;
                    }
                });
    }
}
