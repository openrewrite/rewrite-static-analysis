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
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.*;
import org.openrewrite.kotlin.tree.KotlinTypeUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.*;

import static org.openrewrite.staticanalysis.csharp.CSharpFileChecker.isCSharpTree;

public class CatchClauseOnlyRethrows extends Recipe {

    @Getter
    final String displayName = "Catch clause should do more than just rethrow";

    @Getter
    final String description = "A `catch` clause that only rethrows the caught exception is unnecessary. " +
            "Letting the exception bubble up as normal achieves the same result with less code. " +
            "Such catch blocks add visual noise and indentation without changing program behavior.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S2737");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = super.visitBlock(block, ctx);
                return b.withStatements(ListUtils.flatMap(b.getStatements(), (i, statement) -> {
                    if (statement instanceof J.Try) {
                        // if a try has no catches, no finally, and no resources get rid of it and merge its statements into the current block
                        J.Try aTry = (J.Try) statement;
                        if (aTry.getCatches().isEmpty() && aTry.getResources() == null && aTry.getFinally() == null) {
                            if (declaresNameUsedIn(aTry.getBody(), b.getStatements().subList(i + 1, b.getStatements().size()))) {
                                return autoFormat(aTry.getBody().withPrefix(aTry.getPrefix()), ctx, getCursor());
                            }
                            return ListUtils.map(aTry.getBody().getStatements(), tryStat -> autoFormat(tryStat, ctx, getCursor()));
                        }
                    }
                    return statement;
                }));
            }

            @Override
            public J.Try visitTry(J.Try tryable, ExecutionContext ctx) {
                J.Try t = super.visitTry(tryable, ctx);
                if (t.getResources() == null && t.getFinally() == null &&
                    !(getCursor().getParentTreeCursor().getValue() instanceof J.Block) &&
                    t.getCatches().stream().allMatch(this::onlyRethrows)) {
                    // Only `visitBlock` can take the `try` away, and a `try` with nothing after its block does not compile
                    return t;
                }
                return t.withCatches(ListUtils.map(t.getCatches(), (i, aCatch) -> {
                    if (onlyRethrows(aCatch)) {
                        // if a subsequent catch is a wider exception type and doesn't rethrow, we should keep this one
                        for (int j = i + 1; j < tryable.getCatches().size(); j++) {
                            J.Try.Catch next = tryable.getCatches().get(j);
                            if ((isAnyAssignableTo(getJavaTypes(next), getJavaTypes(aCatch)) || isAnySupertypeUnknown(getJavaTypes(aCatch))) &&
                                !onlyRethrows(next)) {
                                return aCatch;
                            }
                        }
                        for (JavaType caught : getJavaTypes(aCatch)) {
                            maybeRemoveImport(TypeUtils.asFullyQualified(caught));
                        }
                        return null;
                    }
                    return aCatch;
                }));
            }

            /**
             * Without the block of the {@code try}, a name it declares would clash with the same name in the statements that
             * follow, or take the place of a field.
             */
            private boolean declaresNameUsedIn(J.Block body, List<Statement> following) {
                Set<String> names = new HashSet<>();
                for (Statement statement : body.getStatements()) {
                    if (statement instanceof J.VariableDeclarations) {
                        for (J.VariableDeclarations.NamedVariable variable : ((J.VariableDeclarations) statement).getVariables()) {
                            names.add(variable.getSimpleName());
                        }
                    } else if (statement instanceof J.ClassDeclaration) {
                        names.add(((J.ClassDeclaration) statement).getSimpleName());
                    }
                    addPatternVariables(statement, names);
                }
                AtomicBoolean used = new AtomicBoolean();
                for (Statement statement : following) {
                    new JavaIsoVisitor<AtomicBoolean>() {
                        @Override
                        public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                            if (names.contains(identifier.getSimpleName())) {
                                found.set(true);
                            }
                            return identifier;
                        }
                    }.visit(statement, used);
                }
                return used.get();
            }

            // The variable of `if (!(o instanceof String s)) return;` is in scope in the statements that follow
            private void addPatternVariables(Statement statement, Set<String> names) {
                new JavaIsoVisitor<Set<String>>() {
                    @Override
                    public J.InstanceOf visitInstanceOf(J.InstanceOf instanceOf, Set<String> found) {
                        if (instanceOf.getPattern() instanceof J.Identifier) {
                            found.add(((J.Identifier) instanceOf.getPattern()).getSimpleName());
                        }
                        return super.visitInstanceOf(instanceOf, found);
                    }

                    @Override
                    public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, Set<String> found) {
                        if (getCursor().firstEnclosing(J.InstanceOf.class) != null) {
                            found.add(variable.getSimpleName());
                        }
                        return super.visitVariable(variable, found);
                    }
                }.visit(statement, names);
            }

            private List<JavaType> getJavaTypes(J.Try.Catch next) {
                if (next.getParameter().getType() instanceof JavaType.MultiCatch) {
                    JavaType.MultiCatch multiCatch = (JavaType.MultiCatch) next.getParameter().getType();
                    return multiCatch.getThrowableTypes();
                }
                return next.getParameter().getType() == null ? emptyList() : singletonList(next.getParameter().getType());
            }

            /**
             * With a superclass missing from the type attribution, a later catch may be wider without it showing.
             */
            private boolean isAnySupertypeUnknown(List<JavaType> types) {
                if (isCSharpTree(getCursor())) {
                    return false;
                }
                for (JavaType type : types) {
                    JavaType.FullyQualified superclass = TypeUtils.asFullyQualified(type);
                    while (superclass != null && !TypeUtils.isOfClassType(superclass, "java.lang.Throwable")) {
                        superclass = superclass.getSupertype();
                    }
                    if (superclass == null) {
                        return true;
                    }
                }
                return false;
            }

            private boolean isAnyAssignableTo(List<JavaType> nextTypes, List<JavaType> aCatchTypes) {
                for (JavaType aCatchType : aCatchTypes) {
                    for (JavaType nextType : nextTypes) {
                        if (TypeUtils.isAssignableTo(nextType, aCatchType) ||
                            nextType instanceof JavaType.FullyQualified &&
                            KotlinTypeUtils.isAssignableTo(((JavaType.FullyQualified) nextType).getFullyQualifiedName(), aCatchType)) {
                            return true;
                        }
                    }
                }
                return false;
            }

            private boolean onlyRethrows(J.Try.Catch aCatch) {
                if (aCatch.getBody().getStatements().size() != 1 ||
                    !(aCatch.getBody().getStatements().get(0) instanceof J.Throw)) {
                    return false;
                }

                Expression exception = ((J.Throw) aCatch.getBody().getStatements().get(0)).getException();

                // In C# an implicit rethrow is possible, which means a `throw` statement without a variable
                if (isCSharpTree(getCursor()) && exception instanceof J.Empty) {
                    return true;
                }

                JavaType catchParameterType = aCatch.getParameter().getType();
                if (!(catchParameterType instanceof JavaType.MultiCatch)) {
                    JavaType.FullyQualified catchType = TypeUtils.asFullyQualified(catchParameterType);
                    if (catchType == null || !TypeUtils.isOfType(catchType, exception.getType())) {
                        return false;
                    }
                }
                if (exception instanceof J.Identifier && aCatch.getParameter().getTree().getVariables().size() == 1) {
                    return ((J.Identifier) exception).getSimpleName().equals(aCatch.getParameter().getTree().getVariables().get(0).getSimpleName());
                }

                return false;
            }
        };
    }
}
