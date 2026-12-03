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
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.internal.RecipeRunException;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.service.ImportService;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.javascript.JavascriptFileChecker;
import org.openrewrite.staticanalysis.python.PythonFileChecker;

import java.util.*;

import static java.util.Collections.*;
import static java.util.Objects.requireNonNull;

import static org.openrewrite.Tree.randomId;

public class MinimumSwitchCases extends Recipe {
    /**
     * The ids of switches with only a default case, kept on the enclosing block's cursor for its visit to unwrap.
     */
    private static final String DEFAULT_ONLY = MinimumSwitchCases.class.getName() + ".DEFAULT_ONLY";

    @Getter
    final String displayName = "`switch` statements should have at least 3 `case` clauses";

    @Getter
    final String description = "`switch` statements are useful when many code paths branch depending on the value of a single expression. " +
            "For just one or two code paths, the code will be more readable with `if` statements. " +
            "Using `switch` for trivial branching adds unnecessary syntactic overhead and obscures the simplicity of the logic.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1301");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaVisitor<ExecutionContext>() {
            @Override
            public J preVisit(J tree, ExecutionContext ctx) {
                // Only Java/Groovy switch syntax and labels are supported by this lowering.
                // Inspect the source root without optional language class linkage or marker dependence.
                if (tree instanceof SourceFile && !(tree instanceof J.CompilationUnit) &&
                    !tree.getClass().getName().startsWith("org.openrewrite.groovy.")) {
                    stopAfterPreVisit();
                }
                if (PythonFileChecker.isPython(tree) || JavascriptFileChecker.isJavaScript(tree)) {
                    stopAfterPreVisit();
                }
                return tree;
            }

            @Override
            public J visitBlock(J.Block block, ExecutionContext ctx) {
                return block.withStatements(ListUtils.flatMap(block.getStatements(), statement -> {
                    Statement visited = (Statement) visit(statement, ctx, getCursor());
                    Set<UUID> defaultOnly = getCursor().getMessage(DEFAULT_ONLY, emptySet());
                    if (!(visited instanceof J.Switch) || !defaultOnly.contains(visited.getId())) {
                        return visited;
                    }
                    J.Case defaultCase = (J.Case) ((J.Switch) visited).getCases().getStatements().get(0);

                    return ListUtils.map(defaultCase.getStatements(), caseStatement -> {
                        if (caseStatement instanceof J.Break) {
                            return null;
                        }
                        return autoFormat(caseStatement, ctx, getCursor());
                    });
                }));
            }

            @Override
            public J visitSwitch(J.Switch switch_, ExecutionContext ctx) {
                if (doRewrite(switch_)) {
                    J.Switch sortedSwitch = (J.Switch) new DefaultComesLast().getVisitor().visitNonNull(switch_, ctx, getCursor().getParentTreeCursor());

                    J.Case[] cases = new J.Case[2];
                    int i = 0;
                    List<Statement> statements = sortedSwitch.getCases().getStatements();
                    for (int j = 0; j < statements.size(); j++) {
                        Statement statement = statements.get(j);
                        if (statement instanceof J.Case) {
                            J.Case aCase = (J.Case) statement;
                            if (aCase.getType() == J.Case.Type.Rule) {
                                if (aCase.getCaseLabels().size() > 1 || !(aCase.getBody() instanceof Statement)) {
                                    return super.visitSwitch(switch_, ctx);
                                }
                            } else {
                                List<Statement> breaks = new BreakFinderVisitor().reduce(aCase, new ArrayList<>());
                                Statement lastStatement = aCase.getStatements().isEmpty() ? null : aCase.getStatements().get(aCase.getStatements().size() - 1);
                                if (breaks.size() > 1) {
                                    return super.visitSwitch(switch_, ctx);
                                }
                                if (j != statements.size() - 1 && !(lastStatement instanceof J.Break || lastStatement instanceof J.Return)) {
                                    return super.visitSwitch(switch_, ctx);
                                }
                            }
                            cases[i++] = aCase;
                        }
                    }

                    if (i == 0) {
                        return super.visitSwitch(switch_, ctx);
                    }

                    try {
                        Expression tree = sortedSwitch.getSelector().getTree();
                        J.If generatedIf;
                        if (TypeUtils.isString(tree.getType())) {
                            if (cases[1] == null) {
                                if (isDefault(cases[0])) {
                                    return defaultOnly(switch_);
                                }
                                generatedIf = JavaTemplate.apply("if(#{any(java.lang.String)}.equals(#{any(java.lang.String)})) {\n}", getCursor(), switch_.getCoordinates().replace(), cases[0].getCaseLabels().get(0), tree);
                            } else if (isDefault(cases[1])) {
                                generatedIf = JavaTemplate.apply("if(#{any(java.lang.String)}.equals(#{any(java.lang.String)})) {\n} else {\n}", getCursor(), switch_.getCoordinates().replace(), cases[0].getCaseLabels().get(0), tree);
                            } else {
                                generatedIf = JavaTemplate.apply("if(#{any(java.lang.String)}.equals(#{any(java.lang.String)})) {\n} else if(#{any(java.lang.String)}.equals(#{any(java.lang.String)})) {\n}", getCursor(), switch_.getCoordinates().replace(), cases[0].getCaseLabels().get(0), tree, cases[1].getCaseLabels().get(0), tree);
                            }
                        } else if (switchesOnEnum(switch_)) {
                            if (cases[1] == null && isDefault(cases[0])) {
                                return defaultOnly(switch_);
                            }

                            generatedIf = createIfForEnum(tree, cases[0].getPattern()).withPrefix(switch_.getPrefix());
                            if (cases[1] != null) {
                                Statement elseBody = J.Block.createEmptyBlock();
                                if (!isDefault(cases[1])) {
                                    elseBody = createIfForEnum(tree, cases[1].getPattern());
                                }
                                generatedIf = generatedIf
                                        .withElsePart(new J.If.Else(
                                                        randomId(),
                                                        Space.EMPTY,
                                                        Markers.EMPTY,
                                                        JRightPadded.build(elseBody)
                                                )
                                        );
                            }
                            doAfterVisit(service(ImportService.class).shortenFullyQualifiedTypeReferencesIn(generatedIf));
                        } else {
                            if (cases[1] == null) {
                                if (isDefault(cases[0])) {
                                    return defaultOnly(switch_);
                                }
                                generatedIf = JavaTemplate.apply("if(#{any()} == #{any()}) {\n}", getCursor(), switch_.getCoordinates().replace(), tree, cases[0].getCaseLabels().get(0));
                            } else if (isDefault(cases[1])) {
                                generatedIf = JavaTemplate.apply("if(#{any()} == #{any()}) {\n} else {\n}", getCursor(), switch_.getCoordinates().replace(), tree, cases[0].getCaseLabels().get(0));
                            } else {
                                generatedIf = JavaTemplate.apply("if(#{any()} == #{any()}) {\n} else if(#{any()} == #{any()}) {\n}", getCursor(), switch_.getCoordinates().replace(), tree, cases[0].getCaseLabels().get(0), tree, cases[1].getCaseLabels().get(0));
                            }
                        }

                        List<Statement> thenStatements = getStatements(cases[0]);
                        List<Statement> filteredThen = removeBreaksPreservingComments(thenStatements);

                        generatedIf = generatedIf.withThenPart(((J.Block) generatedIf.getThenPart()).withStatements(filteredThen));

                        Map<String, J.VariableDeclarations> declaredVars = collectDeclaredVariables(filteredThen);

                        if (cases[1] != null) {
                            J.If.Else elsePart = requireNonNull(generatedIf.getElsePart());
                            List<Statement> elseStatements = removeBreaksPreservingComments(getStatements(cases[1]));
                            Space switchEnd = sortedSwitch.getCases().getEnd();
                            if (!switchEnd.getComments().isEmpty()) {
                                if (elseStatements.isEmpty()) {
                                    J.Block elseBlock = (J.Block) (isDefault(cases[1]) ?
                                            elsePart.getBody() :
                                            ((J.If) elsePart.getBody()).getThenPart());
                                    elseBlock = elseBlock.withEnd(elseBlock.getEnd().withComments(
                                            ListUtils.concatAll(switchEnd.getComments(), elseBlock.getEnd().getComments())));
                                    elsePart = isDefault(cases[1]) ?
                                            elsePart.withBody(elseBlock) :
                                            elsePart.withBody(((J.If) elsePart.getBody()).withThenPart(elseBlock));
                                } else {
                                    Statement first = elseStatements.get(0);
                                    elseStatements.set(0, first.withPrefix(first.getPrefix().withComments(
                                            ListUtils.concatAll(switchEnd.getComments(), first.getPrefix().getComments()))));
                                }
                            }
                            elseStatements = redeclareAssignments(elseStatements, declaredVars);
                            if (isDefault(cases[1])) {
                                elsePart = elsePart.withBody(((J.Block) elsePart.getBody()).withStatements(elseStatements));
                            } else {
                                J.If elseIf = (J.If) elsePart.getBody();
                                elsePart = elsePart.withBody(elseIf.withThenPart(((J.Block) elseIf.getThenPart()).withStatements(elseStatements)));
                            }
                            generatedIf = generatedIf.withElsePart(elsePart);
                        }

                        return autoFormat(super.visit(generatedIf, ctx), ctx);
                    } catch (RecipeRunException e) {
                        // JavaTemplate has problems on some Groovy files, don't currently have a way to adapt it appropriately
                        return switch_;
                    }
                }

                return super.visitSwitch(switch_, ctx);
            }

            /**
             * Asks the visit of the block around {@code switch_} to put its default case's statements in its place.
             */
            private J.Switch defaultOnly(J.Switch switch_) {
                getCursor().getParentTreeCursor()
                        .<Set<UUID>>computeMessageIfAbsent(DEFAULT_ONLY, k -> new HashSet<>()).add(switch_.getId());
                return switch_;
            }

            private boolean doRewrite(J.Switch switch_) {
                if (switch_.getCases().getStatements().size() > 2) {
                    return false;
                }
                // Don't transform switches that use Java 21 pattern matching (e.g. `case Foo.Bar b ->`),
                // as those case labels are not simple expressions and cannot be converted to `==`/`equals` checks
                for (Statement statement : switch_.getCases().getStatements()) {
                    if (statement instanceof J.Case) {
                        // getPattern() represents only the first label; retain multi-label colon cases too.
                        if (((J.Case) statement).getCaseLabels().size() > 1) {
                            return false;
                        }
                        for (J label : ((J.Case) statement).getCaseLabels()) {
                            // Null dispatch cannot use the String equals template.
                            if (!(label instanceof Expression) ||
                                label instanceof J.Literal && ((J.Literal) label).getValue() == null) {
                                return false;
                            }
                        }
                    }
                }
                if (hasUnresolvableCasePattern(switch_)) {
                    return false;
                }
                List<Statement> cases = switch_.getCases().getStatements();
                boolean defaultOnly = cases.size() == 1 && isDefault((J.Case) cases.get(0));
                if (defaultOnly) {
                    J.Case defaultCase = (J.Case) cases.get(0);
                    Expression selector = switch_.getSelector().getTree();
                    // Removing a selector must preserve null checks and other possible exceptions.
                    if (getCursor().firstEnclosing(SourceFile.class) instanceof J.CompilationUnit &&
                        !canDropDefaultSelector(selector)) {
                        return false;
                    }
                    // Default-only lowering lifts colon-case statements into the enclosing block.
                    // Rule bodies live in getBody(), and local declarations need the switch's scope.
                    if (defaultCase.getType() == J.Case.Type.Rule ||
                        defaultCase.getStatements().stream().anyMatch(s ->
                                s instanceof J.VariableDeclarations || s instanceof J.ClassDeclaration)) {
                        return false;
                    }
                }
                boolean repeatedSelector = cases.size() == 2 && cases.stream()
                        .noneMatch(c -> isDefault((J.Case) c));
                if ((defaultOnly || repeatedSelector) &&
                    !switch_.getSelector().getTree().getSideEffects().isEmpty()) {
                    return false;
                }
                return switch_.getCases().getStatements().stream()
                               .reduce(0, (a, b) -> a + ((J.Case) b).getCaseLabels().size(), Integer::sum) < 3;
            }

            private boolean canDropDefaultSelector(Expression selector) {
                selector = selector.unwrap();
                if (selector instanceof J.Identifier) {
                    J.Identifier identifier = (J.Identifier) selector;
                    if ("this".equals(identifier.getSimpleName())) {
                        return true;
                    }
                    JavaType.Variable variable = identifier.getFieldType();
                    if (variable == null || !(variable.getOwner() instanceof JavaType.Method)) {
                        return false;
                    }
                } else if (!(selector instanceof J.Literal)) {
                    return false;
                }
                JavaType type = selector.getType();
                return type == JavaType.Primitive.Byte || type == JavaType.Primitive.Short ||
                       type == JavaType.Primitive.Int || type == JavaType.Primitive.Char;
            }

            private boolean hasUnresolvableCasePattern(J.Switch switch_) {
                // Enum case labels resolve specially (JLS 14.11.1); that lookup doesn't apply once spliced outside the switch, so an unresolved selector type makes any label untrustworthy.
                boolean selectorTypeUnresolved = isUnresolved(switch_.getSelector().getTree().getType());
                for (Statement statement : switch_.getCases().getStatements()) {
                    if (statement instanceof J.Case) {
                        J.Case aCase = (J.Case) statement;
                        if (!isDefault(aCase)) {
                            Expression pattern = aCase.getPattern();
                            // Identifiers (like enum constants or static fields) need type info
                            // to be properly qualified in an if statement
                            if (pattern instanceof J.Identifier) {
                                if (selectorTypeUnresolved || isUnresolved(pattern.getType())) {
                                    return true;
                                }
                            } else if (selectorTypeUnresolved && pattern instanceof J.Literal &&
                                    ((J.Literal) pattern).getValue() instanceof String) {
                                // Without a resolved selector type we would emit `==` rather than `equals()`
                                return true;
                            }
                        }
                    }
                }
                return false;
            }

            private boolean isUnresolved(@Nullable JavaType type) {
                return type == null || type instanceof JavaType.Unknown;
            }

            private List<Statement> getStatements(J.Case aCase) {
                List<Statement> statements = new ArrayList<>();
                for (Statement statement : aCase.getType() == J.Case.Type.Rule ? singletonList((Statement) aCase.getBody()) : aCase.getStatements()) {
                    if (statement instanceof J.Block) {
                        statements.addAll(((J.Block) statement).getStatements());
                    } else {
                        statements.add(statement);
                    }
                }
                return statements;
            }

            private List<Statement> removeBreaksPreservingComments(List<Statement> statements) {
                return ListUtils.map(statements, (i, s) -> {
                    if (s instanceof J.Break) {
                        return null;
                    }
                    if (i + 1 < statements.size() && statements.get(i + 1) instanceof J.Break) {
                        List<Comment> breakComments = statements.get(i + 1).getComments();
                        if (!breakComments.isEmpty()) {
                            return s.withPrefix(s.getPrefix().withComments(
                                    ListUtils.concatAll(s.getPrefix().getComments(), breakComments)));
                        }
                    }
                    return s;
                });
            }

            private Map<String, J.VariableDeclarations> collectDeclaredVariables(List<Statement> statements) {
                Map<String, J.VariableDeclarations> vars = new LinkedHashMap<>();
                for (Statement s : statements) {
                    if (s instanceof J.VariableDeclarations) {
                        J.VariableDeclarations vd = (J.VariableDeclarations) s;
                        for (J.VariableDeclarations.NamedVariable v : vd.getVariables()) {
                            vars.put(v.getSimpleName(), vd);
                        }
                    }
                }
                return vars;
            }

            private List<Statement> redeclareAssignments(List<Statement> statements, Map<String, J.VariableDeclarations> declaredVars) {
                if (declaredVars.isEmpty()) {
                    return statements;
                }
                List<Statement> result = new ArrayList<>();
                // Only a variable's first assignment declares it; the ones after assign to that declaration
                Set<String> redeclared = new HashSet<>();
                for (Statement s : statements) {
                    if (s instanceof J.Assignment) {
                        J.Assignment assignment = (J.Assignment) s;
                        if (assignment.getVariable() instanceof J.Identifier) {
                            String name = ((J.Identifier) assignment.getVariable()).getSimpleName();
                            J.VariableDeclarations originalDecl = declaredVars.get(name);
                            if (originalDecl != null && redeclared.add(name)) {
                                J.VariableDeclarations.NamedVariable newVar = originalDecl.getVariables().get(0)
                                        .withName(((J.Identifier) assignment.getVariable()).withPrefix(Space.EMPTY))
                                        .withInitializer(assignment.getAssignment())
                                        .withId(randomId());
                                J.VariableDeclarations newDecl = originalDecl
                                        .withVariables(singletonList(newVar))
                                        .withPrefix(s.getPrefix())
                                        .withId(randomId());
                                result.add(newDecl);
                                continue;
                            }
                        }
                    }
                    result.add(s);
                }
                return result;
            }

            private boolean isDefault(J.Case case_) {
                return case_.getCaseLabels().get(0) instanceof J.Identifier && "default".equals(((J.Identifier) case_.getCaseLabels().get(0)).getSimpleName());
            }

            private boolean switchesOnEnum(J.Switch switch_) {
                JavaType selectorType = switch_.getSelector().getTree().getType();
                if (selectorType instanceof JavaType.Class &&
                       ((JavaType.Class) selectorType).getKind() == JavaType.Class.Kind.Enum) {
                    return true;
                }

                // Also check case pattern types - handles cases where selector type is unknown
                // but the case patterns have type information
                for (Statement statement : switch_.getCases().getStatements()) {
                    if (statement instanceof J.Case) {
                        J.Case aCase = (J.Case) statement;
                        Expression pattern = aCase.getPattern();
                        if (pattern instanceof J.Identifier && !isDefault(aCase)) {
                            JavaType patternType = pattern.getType();
                            if (patternType instanceof JavaType.Class &&
                                ((JavaType.Class) patternType).getKind() == JavaType.Class.Kind.Enum) {
                                return true;
                            }
                        }
                    }
                }
                return false;
            }

        };
    }

    private static J.If createIfForEnum(Expression expression, Expression enumTree) {
        if (enumTree instanceof J.Identifier) {
            enumTree = new J.FieldAccess(
                    randomId(),
                    enumTree.getPrefix(),
                    Markers.EMPTY,
                    JavaElementFactory.className(enumTree.getType(), true),
                    JLeftPadded.build(enumTree.withPrefix(Space.EMPTY)),
                    enumTree.getType()
            );
        }
        J.Binary ifCond = JavaElementFactory.newLogicalExpression(J.Binary.Type.Equal, expression, enumTree);
        return new J.If(
                randomId(),
                Space.EMPTY,
                Markers.EMPTY,
                new J.ControlParentheses<>(randomId(), Space.EMPTY, Markers.EMPTY, JRightPadded.build(ifCond)),
                JRightPadded.build(J.Block.createEmptyBlock()),
                null
        );
    }

    private static class BreakFinderVisitor extends JavaIsoVisitor<List<Statement>> {

        @Override
        public @Nullable J visit(@Nullable Tree tree, List<Statement> statements) {
            if (tree instanceof J.Break) {
                statements.add((J.Break) tree);
            } else if (tree instanceof J.Switch) {
                return (J) tree;
            }
            return super.visit(tree, statements);
        }
    }
}
