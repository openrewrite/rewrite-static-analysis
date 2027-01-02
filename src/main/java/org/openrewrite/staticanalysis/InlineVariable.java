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
                                        // `int x = (x = 1) + x` needs the declaration
                                        VariableReferences.findLhsReferences(identDefinition.getInitializer(), identReturned).isEmpty() &&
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
                                        !isReadInEnclosingCatchOrFinally(assignedVar) &&
                                        !isReadAfterEnclosingTry(assignedVar, statements.get(statements.size() - 1))) {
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
                if (last instanceof J.Return && value != null && value.unwrap() instanceof J.SwitchExpression &&
                        (!TypeUtils.isOfType(variableType, returnTargetType()) || isInLambdaArgument())) {
                    // A switch expression gives each of its results the type it is assigned to
                    return false;
                }
                if (value == null || variableType == null || !isReferenceType(variableType)) {
                    return true;
                }
                if (last instanceof J.Throw && !TypeUtils.isOfType(variableType, value.getType()) &&
                        !TypeUtils.isAssignableTo("java.lang.RuntimeException", variableType) &&
                        !TypeUtils.isAssignableTo("java.lang.Error", variableType) &&
                        hasNarrowedCheckedCatch(variableType, value.getType())) {
                    // Narrowing a checked throw's static type can make a surrounding catch unreachable.
                    return false;
                }
                if (last instanceof J.Return) {
                    if ((!TypeUtils.isOfType(variableType, value.getType()) || infersType(value)) && isInLambdaArgument()) {
                        // The type a lambda returns can pick another overload, or infer another type argument
                        return false;
                    }
                    // A chained call infers its result from the lambda. Its attributed return type
                    // already incorporates the local's target and cannot pin a fresh wildcard capture.
                    if (capturesWildcard(value.unwrap()) && inferredLambdaResult()) {
                        return false;
                    }
                    JavaType targetType = returnTargetType();
                    if (TypeUtils.isOfType(variableType, targetType) ||
                            targetType instanceof JavaType.Primitive &&
                                    TypeUtils.isOfClassType(variableType, ((JavaType.Primitive) targetType).getClassName())) {
                        return true;
                    }
                }
                // A different target can change inference or remove an assignment's runtime checkcast.
                return !needsDeclarationContext(value, variableType);
            }

            private @Nullable JavaType returnTargetType() {
                Cursor cursor = getCursor();
                while (!cursor.isRoot()) {
                    Object tree = cursor.getValue();
                    if (tree instanceof J.Lambda) {
                        JavaType.FullyQualified type = TypeUtils.asFullyQualified(((J.Lambda) tree).getType());
                        JavaType.Method method = type == null ? null : UseLambdaForFunctionalInterface.functionalInterfaceMethod(type);
                        return method == null ? null : lambdaReturnType(type, method);
                    }
                    if (tree instanceof J.MethodDeclaration) {
                        JavaType.Method method = ((J.MethodDeclaration) tree).getMethodType();
                        return method == null ? null : method.getReturnType();
                    }
                    cursor = cursor.getParentOrThrow();
                }
                return null;
            }

            private JavaType lambdaReturnType(JavaType.FullyQualified type, JavaType.Method method) {
                JavaType result = method.getReturnType();
                if (!type.getFullyQualifiedName().equals(method.getDeclaringType().getFullyQualifiedName())) {
                    for (JavaType.FullyQualified parent : type.getInterfaces()) {
                        if (TypeUtils.isAssignableTo(method.getDeclaringType(), parent)) {
                            result = lambdaReturnType(parent, method);
                            break;
                        }
                    }
                }
                return substituteTypeArguments(result, type);
            }

            private JavaType substituteTypeArguments(JavaType type, JavaType.FullyQualified owner) {
                if (owner instanceof JavaType.Parameterized) {
                    JavaType.Parameterized parameterized = (JavaType.Parameterized) owner;
                    List<JavaType> declared = parameterized.getType().getTypeParameters();
                    for (int i = 0; i < declared.size() && i < parameterized.getTypeParameters().size(); i++) {
                        if (TypeUtils.isOfType(type, declared.get(i))) {
                            return parameterized.getTypeParameters().get(i);
                        }
                    }
                }
                if (type instanceof JavaType.Parameterized) {
                    return ((JavaType.Parameterized) type).withTypeParameters(ListUtils.map(
                            ((JavaType.Parameterized) type).getTypeParameters(), t -> substituteTypeArguments(t, owner)));
                }
                if (type instanceof JavaType.Array) {
                    return ((JavaType.Array) type).withElemType(substituteTypeArguments(((JavaType.Array) type).getElemType(), owner));
                }
                return type;
            }

            private boolean isDiamond(J.NewClass constructor) {
                if (!(constructor.getClazz() instanceof J.ParameterizedType)) {
                    return false;
                }
                List<Expression> parameters = ((J.ParameterizedType) constructor.getClazz()).getTypeParameters();
                return parameters != null && parameters.stream().anyMatch(J.Empty.class::isInstance);
            }

            private boolean capturesWildcard(Expression value) {
                if (!(value instanceof J.NewClass) || !isDiamond((J.NewClass) value) ||
                        !(value.getType() instanceof JavaType.Parameterized)) {
                    return false;
                }
                J.NewClass constructor = (J.NewClass) value;
                JavaType.Method method = constructor.getConstructorType();
                if (method == null) {
                    return false;
                }
                List<JavaType> parameters = declaredMethod(method).getParameterTypes();
                List<JavaType> declared = method.getDeclaringType().getTypeParameters();
                List<JavaType> inferred = ((JavaType.Parameterized) value.getType()).getTypeParameters();
                for (int i = 0; i < parameters.size() && i < constructor.getArguments().size(); i++) {
                    // Only a direct T parameter can infer T as Constructor<CAP> from Constructor<?>.
                    int index = declared.indexOf(parameters.get(i));
                    JavaType argument = constructor.getArguments().get(i).getType();
                    if (index >= 0 && index < inferred.size() && argument instanceof JavaType.Parameterized &&
                            TypeUtils.isOfType(inferred.get(index), argument) &&
                            ((JavaType.Parameterized) argument).getTypeParameters().stream().anyMatch(t ->
                                    t instanceof JavaType.GenericTypeVariable && "?".equals(((JavaType.GenericTypeVariable) t).getName()))) {
                        return true;
                    }
                }
                return false;
            }

            /**
             * Whether the value is a call of a generic method, whose type arguments can come from the variable it is assigned to.
             */
            private boolean infersType(Expression value) {
                Expression unwrapped = value.unwrap();
                if (unwrapped instanceof J.Ternary) {
                    return infersType(((J.Ternary) unwrapped).getTruePart()) || infersType(((J.Ternary) unwrapped).getFalsePart());
                }
                return unwrapped instanceof J.MethodInvocation && ((J.MethodInvocation) unwrapped).getTypeParameters() == null &&
                        ((J.MethodInvocation) unwrapped).getMethodType() != null &&
                        !declaredMethod(((J.MethodInvocation) unwrapped).getMethodType()).getDeclaredFormalTypeNames().isEmpty();
            }

            private boolean isInLambdaArgument() {
                Cursor cursor = getCursor().dropParentUntil(t -> t instanceof J.Lambda || t instanceof J.MethodDeclaration ||
                        t instanceof J.ClassDeclaration || t == Cursor.ROOT_VALUE);
                if (!(cursor.getValue() instanceof J.Lambda)) {
                    return false;
                }
                Cursor parent = cursor.getParentTreeCursor();
                while (parent.getValue() instanceof J.Parentheses || parent.getValue() instanceof J.Ternary) {
                    parent = parent.getParentTreeCursor();
                }
                return parent.getValue() instanceof MethodCall;
            }

            private boolean inferredLambdaResult() {
                Cursor cursor = getCursor().dropParentUntil(t -> t instanceof J.Lambda || t instanceof J.MethodDeclaration ||
                        t instanceof J.ClassDeclaration || t == Cursor.ROOT_VALUE);
                if (!(cursor.getValue() instanceof J.Lambda)) {
                    return false;
                }
                Cursor parent = cursor.getParentTreeCursor();
                if (!(parent.getValue() instanceof J.MethodInvocation)) {
                    return false;
                }
                J.MethodInvocation call = parent.getValue();
                JavaType.Method method = call.getMethodType();
                Object next = parent.getParentTreeCursor().getValue();
                if (!(next instanceof J.MethodInvocation) || ((J.MethodInvocation) next).getSelect() != call ||
                        call.getTypeParameters() != null || method == null) {
                    return false;
                }
                JavaType.Method declared = declaredMethod(method);
                int index = call.getArguments().indexOf(cursor.<J.Lambda>getValue());
                if (index < 0 || index >= declared.getParameterTypes().size() || declared.getDeclaredFormalTypeNames().isEmpty()) {
                    return false;
                }
                JavaType.FullyQualified type = TypeUtils.asFullyQualified(declared.getParameterTypes().get(index));
                JavaType.Method sam = type == null ? null : UseLambdaForFunctionalInterface.functionalInterfaceMethod(type);
                if (sam == null) {
                    return false;
                }
                JavaType result = lambdaReturnType(type, sam);
                if (result instanceof JavaType.GenericTypeVariable && "?".equals(((JavaType.GenericTypeVariable) result).getName())) {
                    List<JavaType> bounds = ((JavaType.GenericTypeVariable) result).getBounds();
                    result = bounds.isEmpty() ? result : bounds.get(0);
                }
                return result instanceof JavaType.GenericTypeVariable &&
                        declared.getDeclaredFormalTypeNames().contains(((JavaType.GenericTypeVariable) result).getName());
            }

            private boolean needsDeclarationContext(Expression value, JavaType variableType) {
                Expression unwrapped = value.unwrap();
                if (unwrapped instanceof J.NewClass) {
                    J.NewClass constructor = (J.NewClass) unwrapped;
                    return isDiamond(constructor) &&
                            contextSensitiveArguments(constructor.getConstructorType(), constructor.getArguments());
                } else if (unwrapped instanceof J.MethodInvocation) {
                    J.MethodInvocation invocation = (J.MethodInvocation) unwrapped;
                    JavaType.Method method = invocation.getMethodType();
                    if (method == null) {
                        return false;
                    }
                    JavaType.Method declared = declaredMethod(method);
                    return needsReadCast(variableType, declared.getReturnType()) ||
                            (invocation.getTypeParameters() == null &&
                                    contextSensitiveArguments(method, invocation.getArguments()));
                } else if (unwrapped instanceof J.Identifier || unwrapped instanceof J.FieldAccess) {
                    J.Identifier name = unwrapped instanceof J.Identifier ? (J.Identifier) unwrapped :
                            ((J.FieldAccess) unwrapped).getName();
                    JavaType.Variable field = name.getFieldType();
                    JavaType.FullyQualified owner = field == null ? null : TypeUtils.asFullyQualified(field.getOwner());
                    if (owner != null) {
                        for (JavaType.Variable declared : owner.getMembers()) {
                            if (declared.getName().equals(name.getSimpleName())) {
                                return needsReadCast(variableType, declared.getType());
                            }
                        }
                    }
                } else if (unwrapped instanceof J.Ternary) {
                    J.Ternary ternary = (J.Ternary) unwrapped;
                    return needsDeclarationContext(ternary.getTruePart(), variableType) ||
                            needsDeclarationContext(ternary.getFalsePart(), variableType);
                }
                return false;
            }

            private JavaType.Method declaredMethod(JavaType.Method method) {
                return TypeUtils.findDeclaredMethod(method.getDeclaringType(), method.getName(), method.getParameterTypes())
                        .orElseGet(() -> method.getDeclaringType().getMethods().stream()
                                .filter(declared -> declared.getName().equals(method.getName()) &&
                                        declared.getParameterTypes().size() == method.getParameterTypes().size())
                                .findFirst().orElse(method));
            }

            private boolean needsReadCast(JavaType variableType, JavaType readType) {
                return !TypeUtils.isAssignableTo(erasure(variableType), erasure(readType));
            }

            private JavaType erasure(JavaType type) {
                if (type instanceof JavaType.Parameterized) {
                    return ((JavaType.Parameterized) type).getType();
                }
                if (type instanceof JavaType.GenericTypeVariable) {
                    List<JavaType> bounds = ((JavaType.GenericTypeVariable) type).getBounds();
                    return bounds.isEmpty() ? JavaType.ShallowClass.build("java.lang.Object") : erasure(bounds.get(0));
                }
                if (type instanceof JavaType.Array) {
                    return ((JavaType.Array) type).withElemType(erasure(((JavaType.Array) type).getElemType()));
                }
                return type;
            }

            private boolean contextSensitiveArguments(JavaType.@Nullable Method method, List<Expression> arguments) {
                if (method == null) {
                    return false;
                }
                JavaType.Method declared = declaredMethod(method);
                List<JavaType> parameters = declared.getParameterTypes();
                if (declared.hasFlags(Flag.Varargs) && !parameters.isEmpty()) {
                    JavaType tail = parameters.get(parameters.size() - 1);
                    if (tail instanceof JavaType.Array && genericArrayComponent(((JavaType.Array) tail).getElemType())) {
                        JavaType resolvedTail = method.getParameterTypes().get(parameters.size() - 1);
                        JavaType argument = arguments.isEmpty() ? null : arguments.get(arguments.size() - 1).getType();
                        boolean fixedArity = arguments.size() == parameters.size() &&
                                (argument == JavaType.Primitive.Null || argument instanceof JavaType.Array &&
                                        TypeUtils.isAssignableTo(resolvedTail, argument));
                        if (!fixedArity) {
                            return true;
                        }
                    }
                }
                return false;
            }

            private boolean genericArrayComponent(JavaType type) {
                return type instanceof JavaType.GenericTypeVariable || type instanceof JavaType.Array &&
                        genericArrayComponent(((JavaType.Array) type).getElemType());
            }

            private boolean hasNarrowedCheckedCatch(JavaType variableType, @Nullable JavaType valueType) {
                Cursor cursor = getCursor();
                J child = cursor.getValue();
                while (!cursor.isRoot()) {
                    J tree = cursor.getValue();
                    if (tree instanceof J.MethodDeclaration || tree instanceof J.Lambda || tree instanceof J.ClassDeclaration) {
                        break;
                    }
                    if (tree instanceof J.Try && child == ((J.Try) tree).getBody()) {
                        for (J.Try.Catch aCatch : ((J.Try) tree).getCatches()) {
                            JavaType caught = aCatch.getParameter().getType();
                            List<JavaType> alternatives = caught instanceof JavaType.MultiCatch ?
                                    ((JavaType.MultiCatch) caught).getThrowableTypes() :
                                    caught == null ? java.util.Collections.emptyList() : java.util.Collections.singletonList(caught);
                            for (JavaType alternative : alternatives) {
                                if (checkedCatchNeedsOriginalType(alternative, variableType, valueType) &&
                                        !hasOtherCheckedSource((J.Try) tree, alternative)) {
                                    return true;
                                }
                            }
                        }
                    }
                    child = tree;
                    cursor = cursor.getParentTreeCursor();
                }
                return false;
            }

            private boolean checkedCatchNeedsOriginalType(JavaType caught, JavaType variableType,
                                                         @Nullable JavaType valueType) {
                return !TypeUtils.isAssignableTo("java.lang.RuntimeException", caught) &&
                        !TypeUtils.isAssignableTo("java.lang.Error", caught) &&
                        !TypeUtils.isAssignableTo(caught, valueType) &&
                        (TypeUtils.isAssignableTo(variableType, caught) || TypeUtils.isAssignableTo(caught, variableType));
            }

            private boolean hasOtherCheckedSource(J.Try try_, JavaType caught) {
                List<JavaType> thrown = new OnlyCatchDeclaredExceptions.ThrownExceptions() {
                    @Override
                    public J.Throw visitThrow(J.Throw statement, List<JavaType> exceptions) {
                        // A narrower throw still reaches this catch. A wider local might itself be inlined.
                        if (TypeUtils.isAssignableTo(caught, statement.getException().getType())) {
                            return super.visitThrow(statement, exceptions);
                        }
                        visit(statement.getException(), exceptions);
                        return statement;
                    }
                }.ofTryBlock(try_);
                return thrown != null && thrown.stream().anyMatch(type ->
                        TypeUtils.isAssignableTo(caught, type) || TypeUtils.isAssignableTo(type, caught));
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

            /**
             * A `catch` can end the exception thrown, and a `finally` that can't complete normally ends any exit from its `try`.
             * The code after such a `try` still runs, and can read the variable.
             */
            private boolean isReadAfterEnclosingTry(J.Identifier variable, Statement exit) {
                Cursor cursor = getCursor();
                J child = cursor.getValue();
                J.Try ending = null;
                while (!cursor.isRoot()) {
                    J value = cursor.getValue();
                    if (value instanceof J.Try) {
                        J.Try try_ = (J.Try) value;
                        if (exit instanceof J.Throw && child == try_.getBody() && !try_.getCatches().isEmpty() ||
                                try_.getFinally() != null && child != try_.getFinally() &&
                                        !Reachability.completesNormally(try_.getFinally())) {
                            ending = try_;
                        }
                    }
                    if (value instanceof J.MethodDeclaration || value instanceof J.Lambda || value instanceof J.ClassDeclaration) {
                        return ending != null && VariableReferences.findRhsReferences(value, variable).size() >
                                VariableReferences.findRhsReferences(ending, variable).size();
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
                                    !SideEffects.mayHaveSideEffects(v.getInitializer()) &&
                                    !SideEffects.mayThrow(v.getInitializer(), v.getType() instanceof JavaType.Primitive))));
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
