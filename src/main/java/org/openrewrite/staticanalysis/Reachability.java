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

import org.jspecify.annotations.Nullable;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

final class Reachability {

    private Reachability() {
    }

    /**
     * Whether a statement can complete normally (JLS 14.22), read from its shape alone. Only a literal {@code true}
     * counts as a constant loop condition, so a loop on any other constant is taken to complete.
     */
    static boolean completesNormally(@Nullable Statement statement) {
        return completesNormally(statement, null);
    }

    private static boolean completesNormally(@Nullable Statement statement, @Nullable String label) {
        if (statement instanceof J.Return || statement instanceof J.Throw || statement instanceof J.Break ||
                statement instanceof J.Continue || statement instanceof J.Yield) {
            return false;
        } else if (statement instanceof J.Block) {
            for (Statement s : ((J.Block) statement).getStatements()) {
                if (!completesNormally(s)) {
                    return false;
                }
            }
            return true;
        } else if (statement instanceof J.Label) {
            J.Label labeled = (J.Label) statement;
            String name = labeled.getLabel().getSimpleName();
            return completesNormally(labeled.getStatement(), name) || exits(labeled.getStatement(), name, J.Break.class, false);
        } else if (statement instanceof J.If) {
            J.If.Else else_ = ((J.If) statement).getElsePart();
            return else_ == null || completesNormally(((J.If) statement).getThenPart()) || completesNormally(else_.getBody());
        } else if (statement instanceof J.WhileLoop) {
            J.WhileLoop loop = (J.WhileLoop) statement;
            return !isTrue(loop.getCondition().getTree()) || exits(loop.getBody(), null, J.Break.class, false);
        } else if (statement instanceof J.DoWhileLoop) {
            J.DoWhileLoop loop = (J.DoWhileLoop) statement;
            Statement body = loop.getBody();
            return exits(body, null, J.Break.class, false) ||
                    !isTrue(loop.getWhileCondition().getTree()) &&
                            (completesNormally(body) || exits(body, null, J.Continue.class, false) ||
                                    label != null && exits(body, label, J.Continue.class, false));
        } else if (statement instanceof J.ForLoop) {
            J.ForLoop loop = (J.ForLoop) statement;
            Expression condition = loop.getControl().getCondition();
            return !(condition instanceof J.Empty || isTrue(condition)) || exits(loop.getBody(), null, J.Break.class, false);
        } else if (statement instanceof J.Try) {
            J.Try try_ = (J.Try) statement;
            return (completesNormally(try_.getBody()) ||
                    try_.getCatches().stream().anyMatch(c -> completesNormally(c.getBody()))) &&
                    (try_.getFinally() == null || completesNormally(try_.getFinally()));
        } else if (statement instanceof J.Synchronized) {
            return completesNormally(((J.Synchronized) statement).getBody());
        } else if (statement instanceof J.Switch) {
            return switchCompletesNormally(((J.Switch) statement).getCases().getStatements());
        }
        return true;
    }

    private static boolean switchCompletesNormally(List<Statement> cases) {
        boolean hasDefault = false;
        for (Statement statement : cases) {
            if (!(statement instanceof J.Case)) {
                return true;
            }
            J.Case case_ = (J.Case) statement;
            hasDefault |= case_.getCaseLabels().stream()
                    .anyMatch(l -> l instanceof J.Identifier && "default".equals(((J.Identifier) l).getSimpleName()));
            if (case_.getType() == J.Case.Type.Rule) {
                J body = case_.getBody();
                if (!(body instanceof Statement) || completesNormally((Statement) body) ||
                        exits((Statement) body, null, J.Break.class, false)) {
                    return true;
                }
            } else if (case_.getStatements().stream().anyMatch(s -> exits(s, null, J.Break.class, false))) {
                return true;
            }
        }
        if (!hasDefault) {
            return true;
        }
        J.Case last = (J.Case) cases.get(cases.size() - 1);
        List<Statement> statements = last.getStatements();
        return last.getType() == J.Case.Type.Statement &&
                (statements.isEmpty() || completesNormally(statements.get(statements.size() - 1)));
    }

    /**
     * Whether a {@code break} or {@code continue} in the statement leaves the statement holding it (JLS 14.15 and
     * 14.16): an unlabeled one that no loop nested in it, nor any nested switch for a {@code break}, takes first, or
     * one naming the label given. A {@code finally} that cannot complete normally discards a jump out of its
     * {@code try}, and such a jump counts only with {@code countDiscarded}, as pattern variable scope (JLS 6.3.2)
     * requires.
     */
    static boolean exits(Statement statement, @Nullable String label, Class<? extends Statement> jump,
            boolean countDiscarded) {
        return new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public @Nullable J preVisit(J tree, AtomicBoolean found) {
                if (found.get() || label == null && (tree instanceof Loop ||
                        jump == J.Break.class && (tree instanceof J.Switch || tree instanceof J.SwitchExpression)) ||
                        tree instanceof J.Lambda || tree instanceof J.ClassDeclaration || tree instanceof J.NewClass) {
                    stopAfterPreVisit();
                }
                return tree;
            }

            @Override
            public J.Try visitTry(J.Try try_, AtomicBoolean found) {
                if (!countDiscarded && try_.getFinally() != null && !completesNormally(try_.getFinally())) {
                    visit(try_.getFinally(), found);
                    return try_;
                }
                return super.visitTry(try_, found);
            }

            @Override
            public J.Break visitBreak(J.Break breakStatement, AtomicBoolean found) {
                found.compareAndSet(false, jump == J.Break.class && targets(breakStatement.getLabel()));
                return breakStatement;
            }

            @Override
            public J.Continue visitContinue(J.Continue continueStatement, AtomicBoolean found) {
                found.compareAndSet(false, jump == J.Continue.class && targets(continueStatement.getLabel()));
                return continueStatement;
            }

            private boolean targets(J.@Nullable Identifier target) {
                return target == null ? label == null : target.getSimpleName().equals(label);
            }
        }.reduce(statement, new AtomicBoolean()).get();
    }

    private static boolean isTrue(Expression condition) {
        return J.Literal.isLiteralValue(Expression.unwrap(condition), true);
    }
}
