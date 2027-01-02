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
import org.openrewrite.java.DeleteStatement;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.tree.*;
import org.openrewrite.staticanalysis.csharp.CSharpFileChecker;
import org.openrewrite.staticanalysis.go.GoFileChecker;
import org.openrewrite.staticanalysis.javascript.JavascriptFileChecker;
import org.openrewrite.staticanalysis.kotlin.KotlinFileChecker;
import org.openrewrite.staticanalysis.ruby.RubyFileChecker;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Arrays.asList;
import static java.util.stream.Collectors.toSet;

import static org.openrewrite.Preconditions.not;
import static org.openrewrite.Preconditions.or;

@EqualsAndHashCode(callSuper = false)
@Value
public class RemoveUnusedLocalVariables extends Recipe {
    @Option(displayName = "Ignore matching variable names",
            description = "An array of variable identifier names for local variables to ignore, even if the local variable is unused.",
            required = false,
            example = "[unused, notUsed, IGNORE_ME]")
    String @Nullable [] ignoreVariablesNamed;

    @Option(displayName = "Only remove variables of a given type",
            description = "A fully qualified class name. Only unused local variables whose type matches this will be removed. " +
                    "If empty or not set, all unused local variables are considered for removal.",
            required = false,
            example = "java.lang.String")
    @Nullable
    String withType;

    @Option(displayName = "Remove unused local variables with side effects in initializer",
            description = "Whether to remove unused local variables despite side effects in the initializer. Default false.",
            required = false)
    @Nullable
    Boolean withSideEffects;

    String displayName = "Remove unused local variables";

    String description = "If a local variable is declared but not used, it is dead code and should be removed. " +
            "Unused variables increase cognitive load for readers who must determine whether the variable matters, " +
            "and they may signal incomplete implementations or missed refactoring.";

    Set<String> tags = new LinkedHashSet<>(asList("RSPEC-S1481", "RSPEC-S1854"));

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        // All methods that start with 'get' matching this InvocationMatcher will be considered non-side effecting.
        MethodMatcher SAFE_GETTER_METHODS = new MethodMatcher("java.io.File get*(..)");

        Set<String> ignoreVariableNames = ignoreVariablesNamed == null ? null : new HashSet<>(asList(ignoreVariablesNamed));

        TreeVisitor<?, ExecutionContext> unsupportedLanguage = or(new JavascriptFileChecker<>(), new KotlinFileChecker<>(), new GoFileChecker<>(), new RubyFileChecker<>(), new CSharpFileChecker<>());
        return Preconditions.check(not(unsupportedLanguage), new JavaIsoVisitor<ExecutionContext>() {
            private Cursor getCursorToParentScope(Cursor cursor) {
                return cursor.dropParentUntil(is ->
                        is instanceof J.ClassDeclaration ||
                        is instanceof J.Block ||
                        is instanceof J.MethodDeclaration ||
                        is instanceof J.ForLoop ||
                        is instanceof J.ForEachLoop ||
                        is instanceof J.ForLoop.Control ||
                        is instanceof J.ForEachLoop.Control ||
                        is instanceof J.Case ||
                        is instanceof J.Try ||
                        is instanceof J.Try.Resource ||
                        is instanceof J.Try.Catch ||
                        is instanceof J.MultiCatch ||
                        is instanceof J.Lambda ||
                        is instanceof JavaSourceFile
                );
            }

            @Override
            public J.InstanceOf visitInstanceOf(J.InstanceOf instanceOf, ExecutionContext ctx) {
                return instanceOf;
            }

            @Override
            public J.DeconstructionPattern visitDeconstructionPattern(J.DeconstructionPattern deconstructionPattern, ExecutionContext ctx) {
                return deconstructionPattern;
            }

            @Override
            public J.VariableDeclarations.@Nullable NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, ExecutionContext ctx) {
                // skip matching ignored variable names right away
                if (ignoreVariableNames != null && ignoreVariableNames.contains(variable.getSimpleName())) {
                    return variable;
                }

                // skip matching ignored variable types right away
                if (withType != null && !TypeUtils.isOfClassType(variable.getType(), withType)) {
                    return variable;
                }

                Cursor parentScope = getCursorToParentScope(getCursor());
                J parent = parentScope.getValue();
                if (parentScope.getParent() == null ||
                    // skip class instance variables. parentScope.getValue() covers java records.
                    parentScope.getParent().getValue() instanceof J.ClassDeclaration || parentScope.getValue() instanceof J.ClassDeclaration ||
                    // skip anonymous class instance variables
                    parentScope.getParent().getValue() instanceof J.NewClass ||
                    // skip if method declaration parameter
                    parent instanceof J.MethodDeclaration ||
                    // skip if defined in an enhanced or standard for loop, since there isn't much we can do about the semantics at that point
                    parent instanceof J.ForLoop.Control || parent instanceof J.ForEachLoop.Control ||
                    // skip if defined in a switch case
                    parent instanceof J.Case ||
                    // skip if defined in a try's catch clause as an Exception variable declaration
                    parent instanceof J.Try.Resource || parent instanceof J.Try.Catch || parent instanceof J.MultiCatch ||
                    // skip if defined as a parameter to a lambda expression
                    parent instanceof J.Lambda ||
                    // skip if the initializer may have a side effect
                    mightSideEffect(variable.getInitializer())
                ) {
                    return variable;
                }

                // SemanticallyEqual matches an attributed variable's references by owner, name and type, which only another
                // variable of this name declared in the region can share. Scope tells those apart. It resolves every name
                // in the scope, so it is asked only then.
                Set<UUID> own = declaresNameAgain(parentScope.getValue(), variable) ?
                        Scope.bindingOf(getCursor(), variable)
                                .map(binding -> binding.references().map(reference -> reference.<J>getValue().getId()).collect(toSet()))
                                .orElse(null) :
                        null;
                List<J> readReferences = ListUtils.filter(VariableReferences.findRhsReferences(parentScope.getValue(), variable.getName()),
                        reference -> own == null || own.contains(reference.getId()));
                if (readReferences.isEmpty()) {
                    List<Statement> assignmentReferences = ListUtils.filter(VariableReferences.findLhsReferences(parentScope.getValue(), variable.getName()),
                            reference -> own == null || own.contains(VariableReferences.assignedIdentifier(reference).getId()));
                    for (Statement ref : assignmentReferences) {
                        if (ref instanceof J.Assignment && mightSideEffect(((J.Assignment) ref).getAssignment()) ||
                            ref instanceof J.AssignmentOperation && mightSideEffect(((J.AssignmentOperation) ref).getAssignment())) {
                            return variable;
                        }
                    }
                    Map<Statement, Cursor> usedAsValue = writesUsedAsValue(parentScope, assignmentReferences);
                    if (!usedAsValue.values().stream().allMatch(this::canBePruned)) {
                        return variable;
                    }
                    for (Statement ref : assignmentReferences) {
                        doAfterVisit(usedAsValue.containsKey(ref) ?
                                new PruneAssignmentExpression((J.Assignment) ref) :
                                new DeleteStatement<>(ref));
                    }
                    return null;
                }

                return super.visitVariable(variable, ctx);
            }

            /**
             * The writes that are not statements of their own, as in {@code b = a = 1}.
             */
            private Map<Statement, Cursor> writesUsedAsValue(Cursor region, List<Statement> writes) {
                return new JavaIsoVisitor<Map<Statement, Cursor>>() {
                    @Override
                    public Statement visitStatement(Statement statement, Map<Statement, Cursor> used) {
                        if (writes.contains(statement)) {
                            Object parent = getCursor().getParentTreeCursor().getValue();
                            if (!(parent instanceof J.Block || parent instanceof J.If || parent instanceof J.If.Else ||
                                  parent instanceof Loop ||
                                  parent instanceof J.Case && ((J.Case) parent).getBody() != statement)) {
                                used.put(statement, getCursor());
                            }
                        }
                        return super.visitStatement(statement, used);
                    }
                }.reduce(region.getValue(), new HashMap<>(), region.getParentOrThrow());
            }

            /**
             * Whether {@link PruneAssignmentExpression} reaches the write, and what it leaves behind has the type of the
             * variable. Otherwise a {@code long} could become an {@code int}, and select another overload.
             */
            private boolean canBePruned(Cursor write) {
                if (!(write.getValue() instanceof J.Assignment)) {
                    return false;
                }
                J.Assignment assignment = write.getValue();
                if (!TypeUtils.isOfType(assignment.getVariable().getType(), assignment.getAssignment().getType())) {
                    return false;
                }
                return write.getParentTreeCursor().getValue() instanceof J.MethodInvocation ||
                       write.dropParentUntil(p -> p instanceof J.ControlParentheses || p instanceof J.Block ||
                                                  p instanceof JavaSourceFile).getValue() instanceof J.ControlParentheses;
            }

            private boolean declaresNameAgain(J region, J.VariableDeclarations.NamedVariable variable) {
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable v, AtomicBoolean found) {
                        if (!v.isScope(variable) && v.getSimpleName().equals(variable.getSimpleName())) {
                            found.set(true);
                        }
                        return super.visitVariable(v, found);
                    }

                    @Override
                    public J.InstanceOf visitInstanceOf(J.InstanceOf instanceOf, AtomicBoolean found) {
                        if (instanceOf.getPattern() instanceof J.Identifier &&
                            ((J.Identifier) instanceOf.getPattern()).getSimpleName().equals(variable.getSimpleName())) {
                            found.set(true);
                        }
                        return super.visitInstanceOf(instanceOf, found);
                    }
                }.reduce(region, new AtomicBoolean()).get();
            }

            @Override
            public Statement visitStatement(Statement statement, ExecutionContext ctx) {
                Space removedPrefix = getCursor().pollNearestMessage("COMMENTS_KEY");
                if (removedPrefix != null) {
                    statement = statement.withPrefix(withCommentsOf(removedPrefix, statement.getPrefix()));
                }
                return super.visitStatement(statement, ctx);
            }

            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = super.visitBlock(block, ctx);
                Space removedPrefix = getCursor().pollMessage("COMMENTS_KEY");
                if (removedPrefix != null) {
                    b = b.withEnd(withCommentsOf(removedPrefix, b.getEnd()));
                }
                return b;
            }

            @Override
            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                if (!service(AnnotationService.class).getAllAnnotations(getCursor()).isEmpty()) {
                    return multiVariable;
                }

                J.VariableDeclarations mv = super.visitVariableDeclarations(multiVariable, ctx);
                if (mv.getVariables().isEmpty()) {
                    if (!mv.getPrefix().getComments().isEmpty()) {
                        getCursor().dropParentUntil(p -> p instanceof J.Block || p instanceof JavaSourceFile)
                                .putMessage("COMMENTS_KEY", mv.getPrefix());
                    }
                    doAfterVisit(new DeleteStatement<>(mv));
                }
                return mv;
            }

            private Space withCommentsOf(Space removedPrefix, Space space) {
                List<Comment> removedComments = ListUtils.mapLast(removedPrefix.getComments(), c -> c.withSuffix(space.getWhitespace()));
                return Space.build(removedPrefix.getWhitespace(), ListUtils.concatAll(removedComments, space.getComments()));
            }

            private boolean mightSideEffect(Expression initializer) {
                return initializer != null && new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation methodInvocation, AtomicBoolean result) {
                        if (SAFE_GETTER_METHODS.matches(methodInvocation)) {
                            return methodInvocation;
                        }
                        if (withSideEffects == null || !withSideEffects) {
                            result.set(true);
                        }
                        return methodInvocation;
                    }

                    @Override
                    public J.NewClass visitNewClass(J.NewClass newClass, AtomicBoolean result) {
                        result.set(true);
                        return newClass;
                    }

                    @Override
                    public J.Assignment visitAssignment(J.Assignment assignment, AtomicBoolean result) {
                        result.set(true);
                        return assignment;
                    }

                    @Override
                    public J.AssignmentOperation visitAssignmentOperation(J.AssignmentOperation assignOp, AtomicBoolean result) {
                        result.set(true);
                        return assignOp;
                    }

                    @Override
                    public J.Unary visitUnary(J.Unary unary, AtomicBoolean result) {
                        if (unary.getOperator().isModifying()) {
                            result.set(true);
                            return unary;
                        }
                        return super.visitUnary(unary, result);
                    }
                }.reduce(initializer, new AtomicBoolean(false)).get();
            }
        });
    }

    /**
     * Take an assignment in a context other than a variable declaration, such as the arguments of a function invocation or if condition,
     * and remove the assignment, leaving behind the value being assigned.
     */
    @EqualsAndHashCode(callSuper = false)
    @Value
    private static class PruneAssignmentExpression extends JavaIsoVisitor<ExecutionContext> {
        J.Assignment assignment;

        @Override
        public <T extends J> J.ControlParentheses<T> visitControlParentheses(J.ControlParentheses<T> c, ExecutionContext ctx) {
            return (J.ControlParentheses<T>) new AssignmentToLiteral(assignment)
                    .visitNonNull(c, ctx, getCursor().getParentOrThrow());
        }

        @Override
        public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
            J.MethodInvocation m = super.visitMethodInvocation(method, ctx);
            AssignmentToLiteral atl = new AssignmentToLiteral(assignment);
            return m.withArguments(ListUtils.map(m.getArguments(), it -> {
                if (it instanceof J.Assignment) {
                    return (Expression) atl.visitNonNull(it, ctx, getCursor().getParentOrThrow());
                }
                return it;
            }));
        }
    }

    @EqualsAndHashCode(callSuper = false)
    @Value
    private static class AssignmentToLiteral extends JavaVisitor<ExecutionContext> {
        J.Assignment assignment;

        @Override
        public J visitAssignment(J.Assignment a, ExecutionContext ctx) {
            if (assignment.isScope(a)) {
                return a.getAssignment().withPrefix(a.getPrefix());
            }
            return super.visitAssignment(a, ctx);
        }
    }

}
