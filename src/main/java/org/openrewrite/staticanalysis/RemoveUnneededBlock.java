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
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JRightPadded;
import org.openrewrite.java.tree.Statement;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static java.util.Collections.singleton;

public class RemoveUnneededBlock extends Recipe {
    @Getter
    final String displayName = "Remove unneeded block";

    @Getter
    final String description = "Flatten blocks into inline statements when possible. " +
            "Unnecessary nested blocks add indentation and scope boundaries that obscure " +
            "the control flow, often indicating code that should be extracted into its own method.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1199");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(10);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new RemoveUnneededBlockStatementVisitor();
    }

    static class RemoveUnneededBlockStatementVisitor extends JavaIsoVisitor<ExecutionContext> {
        /**
         * When set, only this block is inlined, so that recipes which leave one block behind
         * do not flatten every other block in the file.
         */
        private final @Nullable UUID onlyBlockId;

        RemoveUnneededBlockStatementVisitor() {
            this.onlyBlockId = null;
        }

        RemoveUnneededBlockStatementVisitor(J.Block onlyBlock) {
            this.onlyBlockId = onlyBlock.getId();
        }

        @Override
        public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
            J.Block bl = super.visitBlock(block, ctx);
            J directParent = getCursor().getParentTreeCursor().getValue();
            if (directParent instanceof J.NewClass || directParent instanceof J.ClassDeclaration) {
                // If the direct parent is an initializer block or a static block, skip it
                return bl;
            }

            return maybeInlineBlock(bl, ctx);
        }

        private J.Block maybeInlineBlock(J.Block block, ExecutionContext ctx) {
            List<Statement> statements = block.getStatements();
            if (statements.isEmpty()) {
                // Removal handled by `EmptyBlock`
                return block;
            }

            // Inline at the padding level so each statement keeps its `JRightPadded`: the JS/TS
            // `Semicolon` marker lives on the padding, not the statement, and is otherwise dropped.
            Statement lastStatement = statements.get(statements.size() - 1);
            List<JRightPadded<Statement>> padded = block.getPadding().getStatements();
            J.Block flattened = block.getPadding().withStatements(ListUtils.flatMap(padded, (i, rp) -> {
                Statement stmt = rp.getElement();
                if (onlyBlockId != null && !onlyBlockId.equals(stmt.getId())) {
                    return rp;
                }
                J.Block nested;
                if (stmt instanceof J.Try) {
                    J.Try _try = (J.Try) stmt;
                    if (_try.getResources() != null || !_try.getCatches().isEmpty() || _try.getFinally() == null || !_try.getFinally().getStatements().isEmpty()) {
                        return rp;
                    }
                    nested = _try.getBody();
                } else if (stmt instanceof J.Block) {
                    nested = (J.Block) stmt;
                } else {
                    return rp;
                }

                // blocks are relevant for scoping, so don't flatten them if they contain variable declarations unless they also have returns
                if (i < padded.size() - 1 &&
                        nested.getStatements().stream().anyMatch(J.VariableDeclarations.class::isInstance) &&
                        nested.getStatements().stream().noneMatch(J.Return.class::isInstance)) {
                    return rp;
                }
                // A pattern variable or local class the block declares would clash with a later one of its name.
                // After a block that returns, what follows is unreachable and is removed along with its declarations.
                if (i < padded.size() - 1 && nested.getStatements().stream().noneMatch(J.Return.class::isInstance)) {
                    Cursor stmtCursor = new Cursor(getCursor(), stmt);
                    if (!Scope.at(Scope.cursorTo(stmtCursor, nested)).canMoveBefore(stmtCursor)) {
                        return rp;
                    }
                }

                return ListUtils.map(nested.getPadding().getStatements(), (j, innerRp) -> {
                    Statement inlinedStmt = innerRp.getElement();
                    if (j == 0) {
                        inlinedStmt = inlinedStmt.withPrefix(inlinedStmt.getPrefix()
                                .withComments(ListUtils.concatAll(nested.getComments(), inlinedStmt.getComments())));
                    }
                    Statement formatted = autoFormat(inlinedStmt, ctx, getCursor());
                    if (j == 0 && sharesLine(stmt, nested, innerRp.getElement())) {
                        // The statement takes the place of what opened on its line, so the line keeps its indentation
                        formatted = formatted.withPrefix(stmt.getPrefix());
                    }
                    return innerRp.withElement(formatted);
                });
            }));

            if (flattened == block) {
                return block;
            }
            if (lastStatement instanceof J.Block) {
                flattened = flattened.withEnd(flattened.getEnd()
                        .withComments(ListUtils.concatAll(((J.Block) lastStatement).getEnd().getComments(), flattened.getEnd().getComments())));
            }
            return flattened;
        }

        /**
         * Whether the first statement of a block follows the opening brace on the line where the removed block,
         * or the {@code try} whose body it is, starts.
         */
        private static boolean sharesLine(Statement removed, J.Block nested, Statement first) {
            return removed.getComments().isEmpty() && nested.getComments().isEmpty() &&
                    first.getComments().isEmpty() &&
                    removed.getPrefix().getWhitespace().contains("\n") &&
                    (removed == nested || !nested.getPrefix().getWhitespace().contains("\n")) &&
                    !first.getPrefix().getWhitespace().contains("\n");
        }
    }
}
