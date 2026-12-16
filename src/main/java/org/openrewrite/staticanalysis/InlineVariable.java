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
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.tree.*;
import org.openrewrite.staticanalysis.javascript.JavascriptFileChecker;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static java.util.Collections.singleton;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.toSet;

public class InlineVariable extends Recipe {

    @Getter
    final String displayName = "Inline variable";

    @Getter
    final String description = "Inline variables when they are immediately used to return or " +
            "throw. Supports both variable declarations and assignments to local " +
            "variables. A variable that is declared only to be returned or thrown " +
            "on the very next line adds an unnecessary level of indirection " +
            "without improving readability.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1488");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J preVisit(J tree, ExecutionContext ctx) {
                // JS initializer closures may capture the variable being inlined.
                if (JavascriptFileChecker.isJavaScript(tree)) {
                    stopAfterPreVisit();
                }
                return tree;
            }

            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block bl = super.visitBlock(block, ctx);
                List<Statement> statements = bl.getStatements();
                if (1 < statements.size()) {
                    J.Identifier identReturned = identReturnedOrThrown(statements);
                    if (identReturned != null) {
                        Statement secondLastStatement = statements.get(statements.size() - 2);
                        if (secondLastStatement instanceof J.VariableDeclarations) {
                            J.VariableDeclarations varDec = (J.VariableDeclarations) secondLastStatement;
                            // Only inline if there's exactly one variable declared
                            if (varDec.getVariables().size() == 1) {
                                J.VariableDeclarations.NamedVariable identDefinition = varDec.getVariables().get(0);
                                if (varDec.getLeadingAnnotations().isEmpty() &&
                                        SemanticallyEqual.areEqual(identDefinition.getName(), identReturned) &&
                                        canInline(identDefinition.getType(), identDefinition.getInitializer()) &&
                                        preservesDeclarationContext(identDefinition.getType(), identDefinition.getInitializer(),
                                                statements.get(statements.size() - 1))) {
                                    return inlineExpression(identDefinition.getInitializer(), bl, statements, varDec.getPrefix(), varDec.getComments());
                                }
                            }
                        } else if (secondLastStatement instanceof J.Assignment) {
                            J.Assignment assignment = (J.Assignment) secondLastStatement;
                            if (assignment.getVariable() instanceof J.Identifier) {
                                J.Identifier assignedVar = (J.Identifier) assignment.getVariable();
                                // Only inline local variable assignments, not fields
                                if (assignedVar.getFieldType() != null &&
                                        assignedVar.getFieldType().getOwner() instanceof JavaType.Method &&
                                        SemanticallyEqual.areEqual(assignedVar, identReturned) &&
                                        canInline(assignedVar.getType(), assignment.getAssignment()) &&
                                        preservesDeclarationContext(assignedVar.getType(), assignment.getAssignment(),
                                                statements.get(statements.size() - 1)) &&
                                        !isReadInEnclosingCatchOrFinally(assignedVar)) {
                                    return removeDeclarationLeftUnused(
                                            inlineExpression(assignment.getAssignment(), bl, statements, assignment.getPrefix(), assignment.getComments()),
                                            assignedVar);
                                }
                            }
                        }
                    }
                }
                return bl;
            }

            private boolean preservesDeclarationContext(@Nullable JavaType variableType, @Nullable Expression value,
                                                        Statement last) {
                if (value == null || variableType == null || !isReferenceType(variableType)) {
                    return true;
                }
                if (last instanceof J.Throw && !TypeUtils.isOfType(variableType, value.getType()) &&
                        !TypeUtils.isAssignableTo("java.lang.RuntimeException", variableType) &&
                        !TypeUtils.isAssignableTo("java.lang.Error", variableType)) {
                    // Narrowing a checked throw's static type can make a surrounding catch unreachable.
                    return false;
                }
                if (last instanceof J.Return && TypeUtils.isOfType(variableType, returnTargetType())) {
                    return true;
                }
                // A different target can change inference or remove an assignment's runtime checkcast.
                return !needsDeclarationContext(value);
            }

            private @Nullable JavaType returnTargetType() {
                Cursor cursor = getCursor();
                while (!cursor.isRoot()) {
                    Object tree = cursor.getValue();
                    if (tree instanceof J.Lambda) {
                        return null;
                    }
                    if (tree instanceof J.MethodDeclaration) {
                        JavaType.Method method = ((J.MethodDeclaration) tree).getMethodType();
                        return method == null ? null : method.getReturnType();
                    }
                    cursor = cursor.getParentOrThrow();
                }
                return null;
            }

            private boolean needsDeclarationContext(Expression value) {
                Expression unwrapped = value.unwrap();
                if (unwrapped instanceof J.NewClass) {
                    J.NewClass constructor = (J.NewClass) unwrapped;
                    if (constructor.getClazz() instanceof J.ParameterizedType) {
                        List<Expression> parameters = ((J.ParameterizedType) constructor.getClazz()).getTypeParameters();
                        return parameters != null && parameters.stream().anyMatch(J.Empty.class::isInstance);
                    }
                } else if (unwrapped instanceof J.MethodInvocation) {
                    J.MethodInvocation invocation = (J.MethodInvocation) unwrapped;
                    JavaType.Method method = invocation.getMethodType();
                    return method == null || genericSignature(method) ||
                            !method.getDeclaringType().getTypeParameters().isEmpty() ||
                            method.getDeclaringType().getMethods().stream().anyMatch(declared ->
                                    declared.getName().equals(method.getName()) &&
                                    declared.getParameterTypes().size() == method.getParameterTypes().size() &&
                                    genericSignature(declared));
                } else if (unwrapped instanceof J.Identifier || unwrapped instanceof J.FieldAccess) {
                    J.Identifier name = unwrapped instanceof J.Identifier ? (J.Identifier) unwrapped :
                            ((J.FieldAccess) unwrapped).getName();
                    JavaType.Variable field = name.getFieldType();
                    JavaType.FullyQualified owner = field == null ? null : TypeUtils.asFullyQualified(field.getOwner());
                    return owner != null && !owner.getTypeParameters().isEmpty();
                } else if (unwrapped instanceof J.Ternary) {
                    J.Ternary ternary = (J.Ternary) unwrapped;
                    return needsDeclarationContext(ternary.getTruePart()) || needsDeclarationContext(ternary.getFalsePart());
                } else if (unwrapped instanceof J.SwitchExpression) {
                    return true;
                }
                return false;
            }

            private boolean genericSignature(JavaType.Method method) {
                return !method.getDeclaredFormalTypeNames().isEmpty() || mentionsTypeVariable(method.getReturnType()) ||
                        method.getParameterTypes().stream().anyMatch(this::mentionsTypeVariable);
            }

            private boolean mentionsTypeVariable(JavaType type) {
                if (type instanceof JavaType.GenericTypeVariable) {
                    return true;
                }
                if (type instanceof JavaType.Array) {
                    return mentionsTypeVariable(((JavaType.Array) type).getElemType());
                }
                return type instanceof JavaType.Parameterized &&
                        ((JavaType.Parameterized) type).getTypeParameters().stream().anyMatch(this::mentionsTypeVariable);
            }

            private boolean canInline(@Nullable JavaType variableType, @Nullable Expression value) {
                if (value == null) {
                    return false;
                }
                Expression unwrapped = value.unwrap();
                if (unwrapped instanceof J.Lambda || unwrapped instanceof J.MemberReference) {
                    return false;
                }
                if (unwrapped instanceof J.Ternary) {
                    J.Ternary ternary = (J.Ternary) unwrapped;
                    return canInline(variableType, ternary.getTruePart()) &&
                            canInline(variableType, ternary.getFalsePart());
                }
                JavaType valueType = value.getType();
                return variableType == null || valueType == null ||
                        TypeUtils.isOfType(variableType, valueType) ||
                        isReferenceType(variableType) && isReferenceType(valueType) &&
                                TypeUtils.isAssignableTo(variableType, valueType);
            }

            private boolean isReferenceType(JavaType type) {
                return !(type instanceof JavaType.Primitive) ||
                        type == JavaType.Primitive.String || type == JavaType.Primitive.Null;
            }

            /**
             * The declaration the variable returned or thrown at the end of the visited block resolves to.
             */
            private Optional<Scope.Binding> bindingOf(J.Identifier variable) {
                List<Statement> statements = getCursor().<J.Block>getValue().getStatements();
                return Scope.at(new Cursor(getCursor(), statements.get(statements.size() - 1))).lookup(variable.getSimpleName());
            }

            private boolean isReadInEnclosingCatchOrFinally(J.Identifier variable) {
                Optional<Scope.Binding> binding = bindingOf(variable);
                Cursor cursor = getCursor();
                J child = cursor.getValue();
                while (!cursor.isRoot()) {
                    J value = cursor.getValue();
                    if (value instanceof J.MethodDeclaration || value instanceof J.Lambda || value instanceof J.ClassDeclaration) {
                        break;
                    }
                    // A variable declared inside the try is out of scope in its catch and finally blocks
                    if (value instanceof J.Try && !binding.filter(b -> b.getCursor().isScopeInPath((J.Try) value)).isPresent()) {
                        J.Try try_ = (J.Try) value;
                        if (try_.getFinally() != null && child != try_.getFinally() &&
                                !VariableReferences.findRhsReferences(try_.getFinally(), variable).isEmpty()) {
                            return true;
                        }
                        if (child == try_.getBody()) {
                            for (J.Try.Catch aCatch : try_.getCatches()) {
                                if (!VariableReferences.findRhsReferences(aCatch.getBody(), variable).isEmpty()) {
                                    return true;
                                }
                            }
                        }
                    }
                    child = value;
                    cursor = cursor.getParentTreeCursor();
                }
                return false;
            }

            private J.Block inlineExpression(@Nullable Expression expression, J.Block bl, List<Statement> statements,
                                             Space prefix, List<Comment> comments) {
                if (expression == null) {
                    return bl;
                }

                return bl.withStatements(ListUtils.map(statements, (i, statement) -> {
                    if (i == statements.size() - 2) {
                        return null;
                    }
                    if (i == statements.size() - 1) {
                        if (statement instanceof J.Return) {
                            J.Return return_ = (J.Return) statement;
                            return return_
                                    .withExpression(expression.withPrefix(requireNonNull(return_.getExpression()).getPrefix()))
                                    .withPrefix(prefix.withComments(ListUtils.concatAll(comments, return_.getComments())));
                        }
                        if (statement instanceof J.Throw) {
                            J.Throw thrown = (J.Throw) statement;
                            return thrown.
                                    withException(expression.withPrefix(requireNonNull(thrown.getException()).getPrefix()))
                                    .withPrefix(prefix.withComments(ListUtils.concatAll(comments, thrown.getComments())));
                        }
                    }
                    return statement;
                }));
            }

            private J.Block removeDeclarationLeftUnused(J.Block bl, J.Identifier variable) {
                // Another local of the variable's name and type in a nested block is not a use of it
                Set<UUID> own = bindingOf(variable)
                        .map(binding -> binding.references().map(reference -> reference.<J>getValue().getId()).collect(toSet()))
                        .orElse(null);
                if (VariableReferences.findRhsReferences(bl, variable).stream().anyMatch(read -> own == null || own.contains(read.getId())) ||
                        VariableReferences.findLhsReferences(bl, variable).stream().anyMatch(write -> own == null || own.contains(VariableReferences.assignedIdentifier(write).getId()))) {
                    return bl;
                }
                return bl.withStatements(ListUtils.map(bl.getStatements(), statement -> {
                    if (!(statement instanceof J.VariableDeclarations)) {
                        return statement;
                    }
                    J.VariableDeclarations varDec = (J.VariableDeclarations) statement;
                    if (!varDec.getLeadingAnnotations().isEmpty()) {
                        return statement;
                    }
                    J.VariableDeclarations remaining = varDec.withVariables(ListUtils.filter(varDec.getVariables(), v ->
                            !(TypeUtils.isOfType(requireNonNull(variable.getFieldType()), v.getVariableType()) &&
                                    !SideEffects.mayHaveSideEffects(v.getInitializer()))));
                    if (remaining.getVariables().isEmpty()) {
                        return varDec.getComments().isEmpty() ? null : statement;
                    }
                    return remaining;
                }));
            }

            private J.@Nullable Identifier identReturnedOrThrown(List<Statement> stats) {
                Statement lastStatement = stats.get(stats.size() - 1);
                if (lastStatement instanceof J.Return) {
                    J.Return return_ = (J.Return) lastStatement;
                    Expression expression = return_.getExpression();
                    if (expression instanceof J.Identifier &&
                            !(expression.getType() instanceof JavaType.Array)) {
                        return (J.Identifier) expression;
                    }
                } else if (lastStatement instanceof J.Throw) {
                    J.Throw thr = (J.Throw) lastStatement;
                    if (thr.getException() instanceof J.Identifier) {
                        return (J.Identifier) thr.getException();
                    }
                }
                return null;
            }
        };
    }
}
