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
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;

import java.util.*;

import static org.openrewrite.Validated.notBlank;
import static org.openrewrite.java.format.TabsAndIndents.formatTabsAndIndents;
import static org.openrewrite.staticanalysis.SideEffects.mayHaveSideEffects;

@EqualsAndHashCode(callSuper = false)
@Value
public class UseAsBuilder extends Recipe {
    @Option(
            displayName = "Builder type",
            description = "Fully qualified name of the builder.",
            example = "org.example.Buildable.Builder")
    String builderType;

    @Option(
            displayName = "Immutable state",
            description = "The builder is immutable if you must assign the result of calls to intermediate variables " +
                          "or use directly. Defaults to true as many purpose-built builders will be immutable.",
            required = false)
    @Nullable
    Boolean immutable;

    @Option(
            displayName = "Builder creator method",
            description = "The method that creates the builder instance, which may not be a method of the builder itself.",
            required = false,
            example = "org.example.Buildable builder()")
    @Nullable
    String builderCreator;

    String displayName = "Chain calls to builder methods";

    String description = "Chain calls to builder methods that are on separate lines into one chain of builder calls.";

    @Override
    public Validated<Object> validate() {
        return super.validate().and(notBlank("builderType", builderType));
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        JavaIsoVisitor<ExecutionContext> v = new JavaIsoVisitor<ExecutionContext>() {
            final MethodMatcher builderCall = new MethodMatcher(builderType + " *(..)");

            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = super.visitBlock(block, ctx);

                Map<String, List<Statement>> builderCalls = collectBuilderMethodsByVariable(b);

                builderCalls.entrySet().removeIf(calls -> !canBeChained(calls.getKey(), calls.getValue(), block.getStatements()));

                if (!builderCalls.isEmpty()) {
                    List<Statement> statements = consolidateAllBuilderCalls(block, builderCalls);
                    return b.withStatements(statements);
                }

                return b;
            }

            /**
             * Chaining moves the declaration of the builder, and every call but the last, below the statements between
             * them. That is safe only for calls on the builder itself, and past statements that neither use the builder
             * nor change what the calls read.
             */
            private boolean canBeChained(String builder, List<Statement> calls, List<Statement> statements) {
                if (calls.size() < 2 || !(calls.get(0) instanceof J.VariableDeclarations) ||
                    ((J.VariableDeclarations) calls.get(0)).getVariables().size() != 1) {
                    return false;
                }
                List<Expression> moved = argumentsOf(((J.VariableDeclarations) calls.get(0)).getVariables().get(0).getInitializer());
                int next = 1;
                for (Statement statement : statements.subList(statements.indexOf(calls.get(0)) + 1, statements.size())) {
                    if (statement == calls.get(next)) {
                        List<Expression> arguments = argumentsOfCallOn(builder, statement);
                        if (arguments == null) {
                            return false;
                        }
                        moved.addAll(arguments);
                        if (++next == calls.size()) {
                            return true;
                        }
                    } else if (names(statement, false).contains(builder) ||
                               mayHaveSideEffects(statement) && !moved.stream().allMatch(m -> isUnaffectedBy(statement, m))) {
                        return false;
                    }
                }
                return false;
            }

            /**
             * The arguments of a call on the builder, or {@code null} if the statement calls a method of something else,
             * or if its arguments use the builder.
             */
            private @Nullable List<Expression> argumentsOfCallOn(String builder, Statement statement) {
                J call = statement instanceof J.Assignment ? ((J.Assignment) statement).getAssignment() : statement;
                if (!(call instanceof J.MethodInvocation)) {
                    return null;
                }
                Expression select = ((J.MethodInvocation) call).getSelect();
                List<Expression> arguments = ((J.MethodInvocation) call).getArguments();
                return select instanceof J.Identifier && builder.equals(((J.Identifier) select).getSimpleName()) &&
                       arguments.stream().noneMatch(a -> names(a, false).contains(builder)) ? arguments : null;
            }

            /**
             * The arguments of the calls that create the builder.
             */
            private List<Expression> argumentsOf(@Nullable Expression creation) {
                List<Expression> arguments = new ArrayList<>();
                Expression e = creation;
                while (e instanceof J.MethodInvocation) {
                    arguments.addAll(((J.MethodInvocation) e).getArguments());
                    e = ((J.MethodInvocation) e).getSelect();
                }
                if (e instanceof J.NewClass) {
                    arguments.addAll(((J.NewClass) e).getArguments());
                }
                return arguments;
            }

            /**
             * Whether an argument has the same value after a statement that does something: it is a literal, or a local
             * variable that holds a primitive or a String and that the statement does not assign.
             */
            private boolean isUnaffectedBy(Statement statement, Expression argument) {
                if (argument instanceof J.Literal || argument instanceof J.Empty) {
                    return true;
                }
                if (!(argument instanceof J.Identifier)) {
                    return false;
                }
                JavaType.Variable variable = ((J.Identifier) argument).getFieldType();
                return variable != null && variable.getOwner() instanceof JavaType.Method &&
                       (variable.getType() instanceof JavaType.Primitive || TypeUtils.isString(variable.getType())) &&
                       !names(statement, true).contains(((J.Identifier) argument).getSimpleName());
            }

            /**
             * The simple names that a tree uses, or only those that it assigns.
             */
            private Set<String> names(J tree, boolean onlyAssigned) {
                return new JavaIsoVisitor<Set<String>>() {
                    @Override
                    public J.Identifier visitIdentifier(J.Identifier identifier, Set<String> names) {
                        if (!onlyAssigned) {
                            names.add(identifier.getSimpleName());
                        }
                        return identifier;
                    }

                    @Override
                    public J.Assignment visitAssignment(J.Assignment assignment, Set<String> names) {
                        names.addAll(names(assignment.getVariable(), false));
                        return super.visitAssignment(assignment, names);
                    }

                    @Override
                    public J.AssignmentOperation visitAssignmentOperation(J.AssignmentOperation assignOp, Set<String> names) {
                        names.addAll(names(assignOp.getVariable(), false));
                        return super.visitAssignmentOperation(assignOp, names);
                    }

                    @Override
                    public J.Unary visitUnary(J.Unary unary, Set<String> names) {
                        if (unary.getOperator().isModifying()) {
                            names.addAll(names(unary.getExpression(), false));
                        }
                        return super.visitUnary(unary, names);
                    }
                }.reduce(tree, new HashSet<>());
            }

            private List<Statement> consolidateAllBuilderCalls(J.Block block, Map<String, List<Statement>> builderCalls) {
                List<Statement> statements = new ArrayList<>();

                // intermediate statements between builder methods that should move ahead of the builder
                List<Statement> beforeBuilder = new ArrayList<>();
                List<Statement> afterBuilder = new ArrayList<>();

                J.VariableDeclarations consolidatedBuilder = null;

                Iterator<Statement> builderCallIter = builderCalls.values()
                        .stream().flatMap(List::stream).iterator();
                Statement currentBuilderCall = builderCallIter.next();

                for (Statement statement : block.getStatements()) {
                    if (currentBuilderCall != null) {
                        if (statement == currentBuilderCall) {
                            if (statement instanceof J.VariableDeclarations) {
                                if (consolidatedBuilder != null) {
                                    statements.addAll(beforeBuilder);
                                    statements.add(consolidatedBuilder);
                                    statements.addAll(afterBuilder);

                                    beforeBuilder.clear();
                                    afterBuilder.clear();
                                }
                                consolidatedBuilder = (J.VariableDeclarations) statement;
                            } else if (consolidatedBuilder == null) {
                                return block.getStatements();
                            } else {
                                if (statement instanceof J.Assignment) {
                                    J.Assignment assign = (J.Assignment) statement;
                                    consolidatedBuilder = consolidateBuilder(consolidatedBuilder,
                                            (J.MethodInvocation) assign.getAssignment());
                                } else if (statement instanceof J.MethodInvocation) {
                                    consolidatedBuilder = consolidateBuilder(consolidatedBuilder,
                                            (J.MethodInvocation) statement);
                                }

                                beforeBuilder.addAll(afterBuilder);
                                afterBuilder.clear();
                            }
                            currentBuilderCall = builderCallIter.hasNext() ?
                                    builderCallIter.next() : null;
                        } else {
                            // we consider it to be "after" the builder until we can prove
                            // that there is a subsequent builder call, at which point it shifts
                            // to the "before" builder list.
                            afterBuilder.add(statement);
                        }
                    } else {
                        afterBuilder.add(statement);
                    }
                }

                statements.addAll(beforeBuilder);
                if (consolidatedBuilder != null) {
                    statements.add(consolidatedBuilder);
                }
                statements.addAll(afterBuilder);
                return statements;
            }

            private Map<String, List<Statement>> collectBuilderMethodsByVariable(J.Block b) {
                Map<String, List<Statement>> builderCalls = new LinkedHashMap<>();
                for (Statement stat : b.getStatements()) {
                    if (stat instanceof J.VariableDeclarations) {
                        J.VariableDeclarations varDecs = (J.VariableDeclarations) stat;
                        for (J.VariableDeclarations.NamedVariable namedVar : varDecs.getVariables()) {
                            if (matchesBuilder(namedVar.getInitializer())) {
                                builderCalls.computeIfAbsent(namedVar.getSimpleName(), n -> new ArrayList<>())
                                        .add(stat);
                            }
                        }
                    } else if (stat instanceof J.Assignment) {
                        J.Assignment assign = (J.Assignment) stat;
                        if (matchesBuilder(assign.getAssignment())) {
                            builderCalls.computeIfAbsent(assign.getVariable().printTrimmed(getCursor()),
                                    n -> new ArrayList<>()).add(stat);
                        }
                    } else if (Boolean.FALSE.equals(immutable)) {
                        if (stat instanceof J.MethodInvocation) {
                            J.MethodInvocation method = (J.MethodInvocation) stat;
                            if (matchesBuilder(method) && method.getSelect() != null) {
                                builderCalls.computeIfAbsent(method.getSelect().printTrimmed(getCursor()),
                                        n -> new ArrayList<>()).add(stat);
                            }
                        }
                    }
                }
                return builderCalls;
            }

            private boolean matchesBuilder(@Nullable Expression j) {
                return builderCall.matches(j) || (builderCreator != null &&
                                                  new MethodMatcher(builderCreator).matches(j));
            }

            private J.VariableDeclarations consolidateBuilder(J.VariableDeclarations consolidatedBuilder,
                                                              J.MethodInvocation builderCall) {
                J.VariableDeclarations cb = consolidatedBuilder.withVariables(
                        ListUtils.map(consolidatedBuilder.getVariables(), nv -> {
                            Expression init = nv.getInitializer();
                            if (init == null) {
                                return nv;
                            }
                            return nv
                                    .withInitializer(builderCall
                                            .getPadding()
                                            .withSelect(JRightPadded
                                                    .build((Expression) init.withPrefix(Space.EMPTY))
                                                    .withAfter(Space.format("\n")))
                                            .withPrefix(init.getPrefix())
                                    );
                        })
                );
                return formatTabsAndIndents(cb, getCursor());
            }
        };

        return Preconditions.check(new UsesMethod<>(builderCreator == null ? builderType + " *(..)" : builderCreator), v);
    }
}
