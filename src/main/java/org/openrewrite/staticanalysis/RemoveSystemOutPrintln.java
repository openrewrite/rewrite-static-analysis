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
import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.kotlin.tree.K;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static java.util.Collections.singleton;

public class RemoveSystemOutPrintln extends Recipe {
    private static final MethodMatcher SYSTEM_OUT_PRINTLN = new MethodMatcher("java.io.PrintStream println(..)");
    private static final MethodMatcher MAIN = new MethodMatcher("*..* main()");
    private static final MethodMatcher MAIN_WITH_ARGS = new MethodMatcher("*..* main(String[])");
    private static final MethodMatcher KOTLIN_MAIN_WITH_ARGS = new MethodMatcher("*..* main(kotlin.Array)");

    @Getter
    final String displayName = "Remove `System.out#println` and `System.err#println` statements";

    @Getter
    final String description = "Print statements are often left accidentally after debugging an issue. " +
            "This recipe removes all `System.out#println` and `System.err#println` statements " +
            "from the code, except in classes and Kotlin files with a `main` method, where they are the output of the program. " +
            "Production code should use a proper logging framework which provides " +
            "consistent formatting, configurable log levels, and centralized output control.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S106");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(10);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(SYSTEM_OUT_PRINTLN), new JavaVisitor<ExecutionContext>() {

            @Override
            public J visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                return hasMainMethod(classDecl.getBody().getStatements()) ? classDecl : super.visitClassDeclaration(classDecl, ctx);
            }

            @Override
            public J visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                Object parent = getCursor().getParentTreeCursor().getValue();
                return parent instanceof K.CompilationUnit && hasMainMethod(((K.CompilationUnit) parent).getStatements()) ?
                        method : super.visitMethodDeclaration(method, ctx);
            }

            @Override
            public @Nullable J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                if (SYSTEM_OUT_PRINTLN.matches(method) &&
                        method.getSelect() instanceof J.FieldAccess &&
                        TypeUtils.isAssignableTo("java.lang.System", ((J.FieldAccess) method.getSelect()).getTarget().getType())) {
                    return StatementRemoval.remove(getCursor(), method);
                }
                return super.visitMethodInvocation(method, ctx);
            }
        });
    }

    private static boolean hasMainMethod(List<Statement> statements) {
        for (Statement statement : statements) {
            if (statement instanceof J.MethodDeclaration) {
                JavaType.Method method = ((J.MethodDeclaration) statement).getMethodType();
                if (method != null && method.getReturnType() == JavaType.Primitive.Void &&
                        (MAIN.matches(method) || MAIN_WITH_ARGS.matches(method) || KOTLIN_MAIN_WITH_ARGS.matches(method))) {
                    return true;
                }
            } else if (statement instanceof J.ClassDeclaration) {
                J.ClassDeclaration nested = (J.ClassDeclaration) statement;
                if (nested.getModifiers().stream().anyMatch(m -> "companion".equals(m.getKeyword())) &&
                        hasMainMethod(nested.getBody().getStatements())) {
                    return true;
                }
            }
        }
        return false;
    }
}
