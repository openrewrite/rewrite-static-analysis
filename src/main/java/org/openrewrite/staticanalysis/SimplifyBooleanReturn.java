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
import org.openrewrite.java.DeleteStatement;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.staticanalysis.javascript.JavascriptFileChecker;
import org.openrewrite.staticanalysis.python.PythonFileChecker;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.singleton;
import static java.util.stream.Collectors.toList;

public class SimplifyBooleanReturn extends Recipe {

    @Getter
    final String displayName = "Simplify boolean return";

    @Getter
    final String description = "Simplifies `if` statements that only return `true` or `false` to a single `return`. " +
            "For example, `if (a) { return true; } return false;` simplifies to `return a;`. Wrapping a boolean expression " +
            "in an if-then-else just to return `true` or `false` adds unnecessary " +
            "control flow that obscures the straightforward intent of the expression.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1126");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaVisitor<ExecutionContext>() {
            @Override
            public J preVisit(J tree, ExecutionContext ctx) {
                // Python and JavaScript truthiness and switch semantics differ from Java.
                if (PythonFileChecker.isPython(tree) || JavascriptFileChecker.isJavaScript(tree)) {
                    stopAfterPreVisit();
                }
                return tree;
            }

            @Override
            public J visitIf(J.If iff, ExecutionContext ctx) {
                J.If i = visitAndCast(iff, ctx, super::visitIf);

                Cursor parent = getCursor().getParentTreeCursor();

                if (parent.getValue() instanceof J.Block &&
                        parent.getParentOrThrow().getValue() instanceof J.MethodDeclaration &&
                        thenHasOnlyReturnStatement(iff) &&
                        elseWithOnlyReturn(i)) {
                    List<Statement> followingStatements = followingStatements();
                    Optional<Expression> singleFollowingStatement = Optional.ofNullable(followingStatements.isEmpty() ? null : followingStatements.get(0))
                            .flatMap(stat -> Optional.ofNullable(stat instanceof J.Return ? (J.Return) stat : null))
                            .filter(r -> r.getComments().isEmpty())
                            .map(J.Return::getExpression);

                    if (followingStatements.isEmpty() || singleFollowingStatement.map(r -> J.Literal.isLiteralValue(r, false) || J.Literal.isLiteralValue(r, true)).orElse(false)) {
                        J.Return return_ = getReturnIfOnlyStatementInThen(iff).orElse(null);

                        // Do not remove comments that are attached to the return statement
                        if (return_ == null || !return_.getComments().isEmpty() || hasElseWithComment(i.getElsePart())) {
                            return i;
                        }

                        Expression ifCondition = i.getIfCondition().getTree().withPrefix(return_.getExpression().getPrefix());
                        // The if condition unboxes Boolean, but a return to Boolean/Object need not.
                        if (ifCondition.getType() != JavaType.Primitive.Boolean) {
                            return i;
                        }

                        if (J.Literal.isLiteralValue(return_.getExpression(), true)) {
                            if (singleFollowingStatement.map(e -> J.Literal.isLiteralValue(e, false)).orElse(false) && i.getElsePart() == null) {
                                doAfterVisit(new DeleteStatement<>(followingStatements().get(0)));
                                return maybeAutoFormat(return_, return_.withPrefix(i.getPrefix()).withExpression(ifCondition), ctx, parent);
                            }
                            if (!singleFollowingStatement.isPresent() &&
                                    getReturnExprIfOnlyStatementInElseThen(i).map(e -> J.Literal.isLiteralValue(e, false)).orElse(false)) {
                                if (i.getElsePart() != null) {
                                    doAfterVisit(new DeleteStatement<>(i.getElsePart().getBody()));
                                }
                                return maybeAutoFormat(return_, return_.withPrefix(i.getPrefix()).withExpression(ifCondition), ctx, parent);
                            }
                        } else if (J.Literal.isLiteralValue(return_.getExpression(), false)) {
                            // Removing a negation of Boolean would also remove its unboxing.
                            if (ifCondition instanceof J.Unary &&
                                    ((J.Unary) ifCondition).getOperator() == J.Unary.Type.Not &&
                                    ((J.Unary) ifCondition).getExpression().getType() != JavaType.Primitive.Boolean) {
                                return i;
                            }
                            boolean returnThenPart = false;

                            if (singleFollowingStatement.map(e -> J.Literal.isLiteralValue(e, true)).orElse(false) && i.getElsePart() == null) {
                                doAfterVisit(new DeleteStatement<>(followingStatements().get(0)));
                                returnThenPart = true;
                            } else if (!singleFollowingStatement.isPresent() && getReturnExprIfOnlyStatementInElseThen(i)
                                    .map(e -> J.Literal.isLiteralValue(e, true)).orElse(false)) {
                                if (i.getElsePart() != null) {
                                    doAfterVisit(new DeleteStatement<>(i.getElsePart().getBody()));
                                }
                                returnThenPart = true;
                            }

                            if (returnThenPart) {
                                // we need to either
                                //  - NOT the expression inside the if condition
                                //  - unNOT the if condition
                                if (ifCondition instanceof J.Unary) {
                                    J.Unary u = (J.Unary) ifCondition;
                                    if (u.getOperator() == J.Unary.Type.Not) {
                                        return JavaTemplate.apply("return #{any(boolean)};", updateCursor(i), i.getCoordinates().replace(), u.getExpression());
                                    }
                                }
                                return JavaTemplate.apply("return !(#{any(boolean)});", updateCursor(i), i.getCoordinates().replace(), ifCondition);
                            }
                        }
                    }
                }

                return i;
            }

            private boolean elseWithOnlyReturn(J.If i) {
                return i.getElsePart() == null || !(i.getElsePart().getBody() instanceof J.If);
            }

            private boolean thenHasOnlyReturnStatement(J.If iff) {
                return getReturnIfOnlyStatementInThen(iff)
                        .map(return_ -> J.Literal.isLiteralValue(return_.getExpression(), false) || J.Literal.isLiteralValue(return_.getExpression(), true))
                        .orElse(false);
            }

            private List<Statement> followingStatements() {
                J.Block block = getCursor().getParentTreeCursor().getValue();
                AtomicBoolean dropWhile = new AtomicBoolean(false);
                return block.getStatements().stream()
                        .filter(s -> {
                            dropWhile.set(dropWhile.get() || s == getCursor().getValue());
                            return dropWhile.get();
                        })
                        .skip(1)
                        .collect(toList());
            }

            private Optional<J.Return> getReturnIfOnlyStatementInThen(J.If iff) {
                if (iff.getThenPart() instanceof J.Return) {
                    return Optional.of((J.Return) iff.getThenPart());
                }
                if (iff.getThenPart() instanceof J.Block) {
                    J.Block then = (J.Block) iff.getThenPart();
                    if (then.getStatements().size() == 1 && then.getStatements().get(0) instanceof J.Return) {
                        return Optional.of((J.Return) then.getStatements().get(0));
                    }
                }
                return Optional.empty();
            }

            private Optional<Expression> getReturnExprIfOnlyStatementInElseThen(J.If iff2) {
                if (iff2.getElsePart() == null) {
                    return Optional.empty();
                }

                Statement else_ = iff2.getElsePart().getBody();
                if (else_ instanceof J.Return) {
                    return Optional.ofNullable(((J.Return) else_).getExpression());
                }

                if (else_ instanceof J.Block) {
                    List<Statement> statements = ((J.Block) else_).getStatements();
                    if (statements.size() == 1) {
                        J statement = statements.get(0);
                        if (statement instanceof J.Return) {
                            return Optional.ofNullable(((J.Return) statement).getExpression());
                        }
                    }
                }

                return Optional.empty();
            }

            private boolean hasElseWithComment(J.If.@Nullable Else else_) {
                if (else_ == null || else_.getBody() == null) {
                    return false;
                }
                if (!else_.getComments().isEmpty()) {
                    return true;
                }
                if (!else_.getBody().getComments().isEmpty()) {
                    return true;
                }
                return else_.getBody() instanceof J.Block &&
                        !((J.Block) else_.getBody()).getStatements().get(0).getComments().isEmpty();
            }
        };
    }
}
