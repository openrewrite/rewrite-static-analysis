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

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.style.Checkstyle;
import org.openrewrite.java.style.DefaultComesLastStyle;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.marker.Markers;
import org.openrewrite.style.Style;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.emptyList;
import static java.util.stream.Collectors.toList;

@AllArgsConstructor
@NoArgsConstructor
public class DefaultComesLastVisitor<P> extends JavaIsoVisitor<P> {
    DefaultComesLastStyle style;

    @Override
    public @Nullable J visit(@Nullable Tree tree, P p) {
        if (style == null) {
            SourceFile s;
            if (tree instanceof SourceFile) {
                s = (SourceFile) tree;
            } else {
                s = getCursor().firstEnclosing(SourceFile.class);
            }
            style = Style.from(DefaultComesLastStyle.class, s, Checkstyle::defaultComesLast);
        }
        return super.visit(tree, p);
    }

    @Override
    public J.Switch visitSwitch(J.Switch switch_, P p) {
        J.Switch s = visitAndCast(switch_, p, super::visitSwitch);

        if (!isDefaultCaseLastOrNotPresent(switch_)) {
            List<J.Case> cases = s.getCases().getStatements().stream().map(J.Case.class::cast).collect(toList());
            List<J.Case> casesWithDefaultLast = maybeReorderCases(cases, p);
            if (casesWithDefaultLast != null) {
                boolean changed = true;
                if (cases.size() == casesWithDefaultLast.size()) {
                    changed = false;
                    for (int i = 0; i < cases.size(); i++) {
                        if (cases.get(i) != casesWithDefaultLast.get(i)) {
                            changed = true;
                            break;
                        }
                    }
                }

                if (changed) {
                    s = s.withCases(s.getCases().withStatements(casesWithDefaultLast.stream().map(Statement.class::cast).collect(toList())));
                }
            }
        }
        return s;
    }

    private @Nullable List<J.Case> maybeReorderCases(List<J.Case> cases, P p) {
        List<J.Case> fallThroughCases = new ArrayList<>();
        List<J.Case> defaultCases = new ArrayList<>();
        List<J.Case> casesWithDefaultLast = new ArrayList<>();

        boolean defaultCaseFound = false;
        for (int i = 0; i < cases.size(); i++) {
            J.Case aCase = cases.get(i);
            if (aCase.getBody() != null) {
                return null;
            }
            fallThroughCases.add(aCase);
            if (isDefaultCase(aCase)) {
                defaultCaseFound = true;
            }
            if (i == cases.size() - 1 || !isFallthroughCase(aCase.getStatements())) {
                if (defaultCaseFound) {
                    defaultCases.addAll(fallThroughCases);
                    fallThroughCases.clear();
                    defaultCaseFound = false;
                } else {
                    casesWithDefaultLast.addAll(fallThroughCases);
                    fallThroughCases.clear();
                }
            }
        }

        List<J.Case> following = cases.subList(cases.lastIndexOf(defaultCases.get(defaultCases.size() - 1)) + 1, cases.size());
        if (declaresNameUsedIn(defaultCases, following) || declaresNameUsedIn(following, defaultCases)) {
            return null;
        }

        if (!casesWithDefaultLast.isEmpty() && endsInLoopOnConstant(casesWithDefaultLast.get(casesWithDefaultLast.size() - 1))) {
            return null;
        }

        casesWithDefaultLast = addBreakToLastCase(casesWithDefaultLast, p);
        casesWithDefaultLast.addAll(maybeReorderFallthroughCases(defaultCases, p));
        return ListUtils.mapLast(casesWithDefaultLast, this::removeBreak);
    }

    /**
     * The cases of a switch share one scope, which starts at the declaration of a name. So two cases have to keep their order
     * if one of them uses a name that the other declares.
     */
    private static boolean declaresNameUsedIn(List<J.Case> declaring, List<J.Case> using) {
        Set<String> names = new HashSet<>();
        for (J.Case aCase : declaring) {
            for (Statement statement : aCase.getStatements()) {
                if (statement instanceof J.VariableDeclarations) {
                    for (J.VariableDeclarations.NamedVariable variable : ((J.VariableDeclarations) statement).getVariables()) {
                        names.add(variable.getSimpleName());
                    }
                } else if (statement instanceof J.ClassDeclaration) {
                    names.add(((J.ClassDeclaration) statement).getSimpleName());
                }
            }
        }
        AtomicBoolean used = new AtomicBoolean();
        for (J.Case aCase : using) {
            new JavaIsoVisitor<AtomicBoolean>() {
                @Override
                public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                    if (names.contains(identifier.getSimpleName()) && !isMember(identifier)) {
                        found.set(true);
                    }
                    return identifier;
                }

                // The name in `this.x` or `x()` is never one of a local variable or class
                private boolean isMember(J.Identifier identifier) {
                    Object parent = getCursor().getParentTreeCursor().getValue();
                    return parent instanceof J.FieldAccess && ((J.FieldAccess) parent).getName() == identifier ||
                           parent instanceof J.MethodInvocation && ((J.MethodInvocation) parent).getName() == identifier;
                }
            }.visit(aCase, used);
        }
        return used.get();
    }

    private List<J.Case> maybeReorderFallthroughCases(List<J.Case> cases, @SuppressWarnings("unused") P p) {
        List<J.Case> preDefaultCases = new ArrayList<>();
        List<J.Case> postDefaultCases = new ArrayList<>();
        J.Case defaultCase = null;
        for (int i = 0; i < cases.size(); i++) {
            J.Case aCase = cases.get(i);
            if (isDefaultCase(aCase)) {
                if (!aCase.getStatements().isEmpty()) {
                    return cases;
                }
                defaultCase = aCase;
            } else if (defaultCase != null) {
                if (!aCase.getStatements().isEmpty() && i != cases.size() - 1) {
                    return cases;
                }
                postDefaultCases.add(aCase);
            } else {
                preDefaultCases.add(aCase);
            }
        }

        List<J.Case> fixedCases = new ArrayList<>(preDefaultCases);
        if (!postDefaultCases.isEmpty()) {
            List<Statement> statements = postDefaultCases.get(postDefaultCases.size() - 1).getStatements();
            defaultCase = defaultCase.withStatements(statements);
            fixedCases.addAll(ListUtils.mapLast(postDefaultCases, e -> e.withStatements(emptyList())));
        }
        if (defaultCase == null) {
            return cases;
        }
        fixedCases.add(defaultCase);
        return fixedCases;
    }

    private List<J.Case> addBreakToLastCase(List<J.Case> cases, P p) {
        return ListUtils.mapLast(cases, e -> {
            List<Statement> statements = e.getStatements();
            // A `break` that can't be reached does not compile
            if (isFallthroughCase(statements) &&
                (statements.isEmpty() || Reachability.completesNormally(statements.get(statements.size() - 1)))) {
                return addBreak(e, p);
            }
            return e;
        });
    }

    /**
     * A loop on a constant other than the literal `true`, as in `while (RUNNING)`, may never end. A `break` after it then
     * doesn't compile, and whether the constant is true isn't known here.
     */
    private static boolean endsInLoopOnConstant(J.Case aCase) {
        List<Statement> statements = aCase.getStatements();
        if (statements.isEmpty() || !Reachability.completesNormally(statements.get(statements.size() - 1))) {
            return false;
        }
        return new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public J.WhileLoop visitWhileLoop(J.WhileLoop loop, AtomicBoolean found) {
                check(loop.getCondition().getTree(), found);
                return super.visitWhileLoop(loop, found);
            }

            @Override
            public J.DoWhileLoop visitDoWhileLoop(J.DoWhileLoop loop, AtomicBoolean found) {
                check(loop.getWhileCondition().getTree(), found);
                return super.visitDoWhileLoop(loop, found);
            }

            @Override
            public J.ForLoop visitForLoop(J.ForLoop loop, AtomicBoolean found) {
                check(loop.getControl().getCondition(), found);
                return super.visitForLoop(loop, found);
            }

            private void check(Expression condition, AtomicBoolean found) {
                if (mayBeConstant(condition)) {
                    found.set(true);
                }
            }
        }.reduce(statements.get(statements.size() - 1), new AtomicBoolean()).get();
    }

    private static boolean mayBeConstant(Expression expression) {
        Expression e = expression.unwrap();
        if (e instanceof J.Binary) {
            return mayBeConstant(((J.Binary) e).getLeft()) && mayBeConstant(((J.Binary) e).getRight());
        } else if (e instanceof J.Unary) {
            return !((J.Unary) e).getOperator().isModifying() && mayBeConstant(((J.Unary) e).getExpression());
        } else if (e instanceof J.TypeCast) {
            return mayBeConstant(((J.TypeCast) e).getExpression());
        } else if (e instanceof J.Ternary) {
            return mayBeConstant(((J.Ternary) e).getCondition()) && mayBeConstant(((J.Ternary) e).getTruePart()) &&
                   mayBeConstant(((J.Ternary) e).getFalsePart());
        } else if (e instanceof J.Identifier || e instanceof J.FieldAccess) {
            JavaType.Variable variable = e instanceof J.Identifier ? ((J.Identifier) e).getFieldType() :
                    ((J.FieldAccess) e).getName().getFieldType();
            return variable == null || variable.hasFlags(Flag.Final);
        }
        return e instanceof J.Literal;
    }

    private boolean isFallthroughCase(List<Statement> statements) {
        if (statements.isEmpty()) {
            return true;
        }
        Statement lastStatement = statements.get(statements.size() - 1);
        if (lastStatement instanceof J.Block) {
            return isFallthroughCase(((J.Block) lastStatement).getStatements());
        }
        return !(lastStatement instanceof J.Break ||
                lastStatement instanceof J.Continue ||
                lastStatement instanceof J.Return ||
                lastStatement instanceof J.Throw ||
                lastStatement instanceof J.Yield);
    }

    private J.Case addBreak(J.Case e, @SuppressWarnings("unused") P p) {
        List<Statement> statements = e.getStatements();
        J.Switch switchStatement = getCursor().getValue();
        int switchIndent = switchStatement.getPrefix().getIndent().length();
        int caseIndent = switchStatement.getCases().getStatements().get(0).getPrefix().getIndent().length();
        int breakIndent = caseIndent + (caseIndent - switchIndent);
        Space prefix = breakIndent > 0 ? Space.build(String.format("\n%" + breakIndent + "s", ""), emptyList()) : Space.EMPTY;
        J.Break breakStatement = new J.Break(Tree.randomId(), prefix, Markers.EMPTY, null);
        if (!statements.isEmpty() && statements.get(statements.size() - 1) instanceof J.Block) {
            statements = ListUtils.mapLast(statements, s -> {
                J.Block block = (J.Block) s;
                return block.withStatements(ListUtils.concat(block.getStatements(), breakStatement));
            });
        } else {
            statements = ListUtils.concat(statements, breakStatement);
        }
        return e.withStatements(statements);
    }

    private J.Case removeBreak(J.Case aCase) {
        if (!aCase.getStatements().isEmpty() && aCase.getStatements().get(aCase.getStatements().size() - 1) instanceof J.Break &&
                ((J.Break) aCase.getStatements().get(aCase.getStatements().size() - 1)).getLabel() == null) {
            aCase = aCase.withStatements(aCase.getStatements().subList(0, aCase.getStatements().size() - 1));
        }
        return aCase;
    }

    private boolean isDefaultCaseLastOrNotPresent(J.Switch switch_) {
        J.Case defaultCase = null;
        J.Case prior = null;
        for (Statement aCaseStmt : switch_.getCases().getStatements()) {
            if (!(aCaseStmt instanceof J.Case)) {
                continue;
            }

            J.Case aCase = (J.Case) aCaseStmt;

            if (defaultCase != null) {
                // default case was not last
                return false;
            }

            if (isDefaultCase(aCase)) {
                defaultCase = aCase;
            }

            if (defaultCase != null && prior != null && Boolean.TRUE.equals(style.getSkipIfLastAndSharedWithCase()) && prior.getStatements().isEmpty()) {
                return true;
            }

            prior = aCase;
        }

        // either default was not present or it was last
        return true;
    }

    private boolean isDefaultCase(J.Case case_) {
        J elem = case_.getCaseLabels().get(0);
        return elem instanceof J.Identifier && "default".equals(((J.Identifier) elem).getSimpleName());
    }

}
