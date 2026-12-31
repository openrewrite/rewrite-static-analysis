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
import org.openrewrite.Recipe;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.tree.*;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.singleton;

public class ForLoopIncrementInUpdate extends Recipe {

    @Getter
    final String displayName = "`for` loop counters incremented in update";

    @Getter
    final String description = "The increment should be moved to the loop's increment clause " +
            "if possible. Placing the counter update in the loop body rather than " +
            "the update clause obscures the loop's control flow and makes it " +
            "harder to reason about termination.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1994");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(20);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.ForLoop visitForLoop(J.ForLoop forLoop, ExecutionContext ctx) {
                Statement init = forLoop.getControl().getInit().get(0);
                if (init instanceof J.VariableDeclarations) {
                    J.VariableDeclarations initVars = (J.VariableDeclarations) init;

                    Statement body = forLoop.getBody();
                    Statement lastStatement;
                    if (body instanceof J.Block) {
                        List<Statement> statements = ((J.Block) body).getStatements();
                        if (statements.isEmpty()) {
                            return super.visitForLoop(forLoop, ctx);
                        }
                        lastStatement = statements.get(statements.size() - 1);
                    } else {
                        return super.visitForLoop(forLoop, ctx);
                    }

                    if (lastStatement instanceof J.Unary && !hasContinueTargeting(body)) {
                        J.Unary unary = (J.Unary) lastStatement;
                        if (unary.getExpression() instanceof J.Identifier &&
                            !isModifiedElsewhere(body, unary, ((J.Identifier) unary.getExpression()).getSimpleName())) {
                            String unaryTarget = ((J.Identifier) unary.getExpression()).getSimpleName();
                            for (J.VariableDeclarations.NamedVariable initVar : initVars.getVariables()) {
                                if (initVar.getSimpleName().equals(unaryTarget)) {
                                    List<Statement> update = ListUtils.filter(forLoop.getControl().getUpdate(), u -> !(u instanceof J.Empty));
                                    // The body's last statement runs before the update clause, so an update that uses the variable stays after it
                                    J.ForLoop f = forLoop.withControl(forLoop.getControl().withUpdate(
                                            update.stream().anyMatch(u -> uses(u, unaryTarget)) ?
                                                    ListUtils.concat(unary.withPrefix(update.get(0).getPrefix()),
                                                            ListUtils.mapFirst(update, u -> u.withPrefix(Space.format(" ")))) :
                                                    ListUtils.insertInOrder(
                                                            update,
                                                            unary.withPrefix(Space.format(" ")),
                                                            Comparator.comparing(s -> s.printTrimmed(getCursor()), Comparator.naturalOrder())
                                                    )));

                                    return f.withBody((Statement) new JavaVisitor<ExecutionContext>() {

                                        @Override
                                        public @Nullable J visit(@Nullable Tree tree, ExecutionContext ctx) {
                                            return tree == unary ? null : super.visit(tree, ctx);
                                        }
                                    }.visit(f.getBody(), ctx));
                                }
                            }
                        }
                    }
                }

                return super.visitForLoop(forLoop, ctx);
            }

            private boolean uses(Statement update, String variable) {
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                        if (identifier.getSimpleName().equals(variable)) {
                            found.set(true);
                        }
                        return identifier;
                    }
                }.reduce(update, new AtomicBoolean()).get();
            }

            /**
             * A {@code continue} targeting this loop skips the trailing increment, so moving it to the update would change behavior.
             */
            private boolean hasContinueTargeting(Statement body) {
                Object parent = getCursor().getParentTreeCursor().getValue();
                String label = parent instanceof J.Label ? ((J.Label) parent).getLabel().getSimpleName() : null;
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Continue visitContinue(J.Continue continueStatement, AtomicBoolean found) {
                        if (continueStatement.getLabel() == null ?
                                getCursor().firstEnclosing(Loop.class) == null :
                                continueStatement.getLabel().getSimpleName().equals(label)) {
                            found.set(true);
                        }
                        return continueStatement;
                    }
                }.reduce(body, new AtomicBoolean()).get();
            }

            /// Moving one of several updates of the same variable to the loop's update clause splits them up,
            /// leaving the loop harder to read than before.
            private boolean isModifiedElsewhere(Statement body, J.Unary trailingIncrement, String variable) {
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Unary visitUnary(J.Unary unary, AtomicBoolean found) {
                        if (unary != trailingIncrement && unary.getOperator().isModifying() && isVariable(unary.getExpression())) {
                            found.set(true);
                        }
                        return super.visitUnary(unary, found);
                    }

                    @Override
                    public J.Assignment visitAssignment(J.Assignment assignment, AtomicBoolean found) {
                        if (isVariable(assignment.getVariable())) {
                            found.set(true);
                        }
                        return super.visitAssignment(assignment, found);
                    }

                    @Override
                    public J.AssignmentOperation visitAssignmentOperation(J.AssignmentOperation assignOp, AtomicBoolean found) {
                        if (isVariable(assignOp.getVariable())) {
                            found.set(true);
                        }
                        return super.visitAssignmentOperation(assignOp, found);
                    }

                    private boolean isVariable(Expression expression) {
                        return expression instanceof J.Identifier && ((J.Identifier) expression).getSimpleName().equals(variable);
                    }
                }.reduce(body, new AtomicBoolean()).get();
            }
        };
    }
}
