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
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.service.ImportService;
import org.openrewrite.java.tree.*;
import org.openrewrite.kotlin.KotlinVisitor;
import org.openrewrite.kotlin.tree.K;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static java.util.Collections.singleton;
import static java.util.Objects.requireNonNull;

import static org.openrewrite.staticanalysis.JavaElementFactory.*;

@EqualsAndHashCode(callSuper = false)
@Value
public class ReplaceLambdaWithMethodReference extends Recipe {

    String displayName = "Use method references in lambda";

    String description = "Replaces the single statement lambdas `o -> o instanceof X`, " +
            "`o -> (A) o`, `o -> o != null`, " +
            "`o -> o == null` with the equivalent method reference. Method references are often " +
            "more concise and readable than their lambda equivalents, making the code's intent " +
            "clearer at a glance. Captured receivers are retained unless they are known to be stable and non-null.";

    Set<String> tags = singleton("RSPEC-S1612");

    Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx, Cursor parent) {
                if (tree instanceof J.CompilationUnit) {
                    return new ReplaceLambdaWithMethodReferenceJavaVisitor().visit(tree, ctx);
                }
                if (tree instanceof K.CompilationUnit) {
                    return new ReplaceLambdaWithMethodReferenceKotlinVisitor().visit(tree, ctx);
                }
                return tree;
            }
        };
    }

    private static class ReplaceLambdaWithMethodReferenceKotlinVisitor extends KotlinVisitor<ExecutionContext> {
        // XXX Implement Me
    }

    private static class ReplaceLambdaWithMethodReferenceJavaVisitor extends JavaVisitor<ExecutionContext> {
        private static final AnnotationMatcher BEFORE_TEMPLATE =
                new AnnotationMatcher("@com.google.errorprone.refaster.annotation.BeforeTemplate");

        @Override
        public J visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
            // A Refaster before-template describes the syntax to match, rather than code to modernize.
            if (service(AnnotationService.class).getAllAnnotations(getCursor()).stream().anyMatch(BEFORE_TEMPLATE::matches)) {
                return method;
            }
            return super.visitMethodDeclaration(method, ctx);
        }

        @Override
        public J visitLambda(J.Lambda lambda, ExecutionContext ctx) {
            J.Lambda l = (J.Lambda) super.visitLambda(lambda, ctx);
            updateCursor(l);


            if (insideAnonymousInnerClass() || hasExplicitParametersAndWildcardTarget(l)) {
                return l;
            }

            J body = l.getBody();
            if (body instanceof J.Block && ((J.Block) body).getStatements().size() == 1) {
                Statement statement = ((J.Block) body).getStatements().get(0);
                if (statement instanceof J.Return) {
                    body = ((J.Return) statement).getExpression();
                } else if (statement instanceof MethodCall && selectsOtherOverload((MethodCall) statement)) {
                    return l;
                } else {
                    body = statement;
                }
            }

            if (body instanceof J.InstanceOf) {
                J.InstanceOf instanceOf = (J.InstanceOf) body;
                List<J.VariableDeclarations.NamedVariable> lambdaParameters = getLambdaParameters(lambda);
                if (lambdaParameters.size() != 1) {
                    return l;
                }
                J j = instanceOf.getClazz();
                if ((j instanceof J.Identifier || j instanceof J.FieldAccess) &&
                        SemanticallyEqual.areEqual(instanceOf.getExpression(), lambdaParameters.get(0).getName())) {
                    // Create the class literal directly from the original expression
                    JavaType originalType = ((TypeTree) j).getType();
                    JavaType.Class classType = getClassType(originalType);
                    if (classType != null) {
                        J.FieldAccess classLiteral = newClassLiteral(classType, originalType, j);
                        JavaType.FullyQualified rawClassType = ((JavaType.Parameterized) classLiteral.getType()).getType();
                        Optional<JavaType.Method> isInstanceMethod = rawClassType.getMethods().stream().filter(m -> "isInstance".equals(m.getName())).findFirst();
                        if (isInstanceMethod.isPresent()) {
                            J.MemberReference updated = newInstanceMethodReference(classLiteral, isInstanceMethod.get(), lambda.getType()).withPrefix(lambda.getPrefix());
                            doAfterVisit(service(ImportService.class).shortenFullyQualifiedTypeReferencesIn(updated));
                            return updated;
                        }
                    }
                }
                return l;
            }
            if (body instanceof J.TypeCast && l.getParameters().getParameters().size() == 1) {
                J.TypeCast cast = (J.TypeCast) body;
                J param = l.getParameters().getParameters().get(0);
                if (param instanceof J.VariableDeclarations &&
                        SemanticallyEqual.areEqual(cast.getExpression(), ((J.VariableDeclarations) param).getVariables().get(0).getName())) {
                    J.ControlParentheses<TypeTree> j = cast.getClazz();
                    J tree = j.getTree();
                    if ((tree instanceof J.Identifier || tree instanceof J.FieldAccess) &&
                            !(j.getType() instanceof JavaType.GenericTypeVariable)) {
                        // Create the class literal directly from the original expression
                        JavaType.Class classType = getClassType(((Expression) tree).getType());
                        if (classType != null) {
                            J.FieldAccess classLiteral = newClassLiteral(classType, ((Expression) tree).getType(), tree);
                            JavaType.FullyQualified fullClassType = ((JavaType.Parameterized) classLiteral.getType()).getType();
                            Optional<JavaType.Method> castMethod = fullClassType.getMethods().stream().filter(m -> "cast".equals(m.getName())).findFirst();
                            if (castMethod.isPresent()) {
                                J.MemberReference updated = newInstanceMethodReference(classLiteral, castMethod.get(), lambda.getType()).withPrefix(lambda.getPrefix());
                                doAfterVisit(service(ImportService.class).shortenFullyQualifiedTypeReferencesIn(updated));
                                return updated;
                            }
                        }
                    }
                }
                return l;
            }

            String code = "";
            if (body instanceof J.Binary) {
                J.Binary binary = (J.Binary) body;
                if ((binary.getOperator() == J.Binary.Type.Equal || binary.getOperator() == J.Binary.Type.NotEqual) &&
                        (isNullCheck(binary.getLeft(), binary.getRight()) ||
                                isNullCheck(binary.getRight(), binary.getLeft()))) {
                    List<J.VariableDeclarations.NamedVariable> lambdaParameters = getLambdaParameters(lambda);
                    if (lambdaParameters.size() != 1) {
                        return l;
                    }
                    Expression nonNullSide = isNullCheck(binary.getLeft(), binary.getRight()) ? binary.getLeft() : binary.getRight();
                    if (!SemanticallyEqual.areEqual(nonNullSide, lambdaParameters.get(0).getName())) {
                        return l;
                    }
                    code = J.Binary.Type.Equal == binary.getOperator() ? "java.util.Objects::isNull" :
                            "java.util.Objects::nonNull";
                    J updated = JavaTemplate.builder(code)
                            .contextSensitive()
                            .build()
                            .apply(getCursor(), l.getCoordinates().replace());
                    doAfterVisit(service(ImportService.class).shortenFullyQualifiedTypeReferencesIn(updated));
                    return updated;
                }
            } else if (body instanceof MethodCall) {
                MethodCall method = (MethodCall) body;
                if (method instanceof J.NewClass) {
                    J.NewClass nc = (J.NewClass) method;
                    if (nc.getBody() != null) {
                        return l;
                    }
                    if (isAMethodInvocationArgument(l, getCursor())) {
                        JavaType.FullyQualified clazz = TypeUtils.asFullyQualified(nc.getType());
                        if (clazz != null) {
                            boolean hasMultipleConstructors = clazz.getMethods().stream().filter(JavaType.Method::isConstructor).count() > 1;
                            if (hasMultipleConstructors) {
                                return l;
                            }
                        }
                    }
                } else if (method instanceof J.MemberReference) {
                    return l;
                }

                if (method.getMethodType() == null ||
                        hasSelectWithPotentialSideEffects(method) ||
                        hasSelectWhoseReferenceMightChange(method) ||
                        !methodArgumentsMatchLambdaParameters(method, lambda)) {
                    return l;
                }

                JavaType.Method methodType = method.getMethodType();
                if (methodType != null && !isMethodReferenceAmbiguous(methodType)) {
                    Expression select =
                            method instanceof J.MethodInvocation ? ((J.MethodInvocation) method).getSelect() : null;
                    if (methodType.hasFlags(Flag.Static) && select != null && !canDiscardStaticQualifier(select)) {
                        // A value-qualified static call still evaluates its qualifier inside the lambda.
                        return l;
                    }
                    if (!methodType.hasFlags(Flag.Static) && select != null &&
                        !methodSelectMatchesFirstLambdaParameter(method, lambda) && !isStableNonNullReceiver(select)) {
                        // A bound reference evaluates and null-checks its receiver when it is created.
                        return l;
                    }
                    if (methodType.hasFlags(Flag.Static) ||
                            methodSelectMatchesFirstLambdaParameter(method, lambda)) {
                        if (method.getType() instanceof JavaType.Parameterized &&
                                ((JavaType.Parameterized) method.getType()).getTypeParameters().stream()
                                        .anyMatch(JavaType.GenericTypeVariable.class::isInstance)) {
                            return l;
                        }
                        // Check if transforming would break type inference in nested generic/overloaded context
                        if (isLambdaInGenericAndOverloadedContext()) {
                            return l;
                        }
                        JavaType.FullyQualified containingType = methodType.getDeclaringType();
                        if (select != null && select.getType() instanceof JavaType.Array && !TypeUtils.isObject(containingType)) {
                            // An array declares its own `clone()`, and no class has a name that stands for the array
                            return l;
                        }
                        if (!methodType.hasFlags(Flag.Static) && select != null) {
                            JavaType.FullyQualified selectType = TypeUtils.asFullyQualified(select.getType());
                            if (selectType != null) {
                                containingType = selectType;
                            }
                        }
                        if (!TypeAccess.isAccessible(containingType, getCursor())) {
                            return l;
                        }
                        J.MemberReference updated = newInstanceMethodReference(className(containingType, true), methodType, lambda.getType()).withPrefix(lambda.getPrefix());
                        doAfterVisit(service(ImportService.class).shortenFullyQualifiedTypeReferencesIn(updated));
                        return updated;
                    }
                    if (method instanceof J.NewClass) {
                        NameTree clazz = ((J.NewClass) method).getClazz();
                        clazz = clazz instanceof J.ParameterizedType ? ((J.ParameterizedType) clazz).getClazz() : clazz;
                        return newInstanceMethodReference(clazz.withPrefix(Space.EMPTY), "new", methodType, lambda.getType()).withPrefix(lambda.getPrefix());
                    }
                    if (select != null) {
                        return newInstanceMethodReference(select, methodType, lambda.getType()).withPrefix(lambda.getPrefix());
                    }

                    // Anonymous classes were excluded above, so the innermost class declaration owns `this`
                    J.ClassDeclaration owner = getCursor().firstEnclosing(J.ClassDeclaration.class);
                    if (owner == null) {
                        return l;
                    }
                    String declaringType = methodType.getDeclaringType().getFullyQualifiedName();
                    Expression thisExpression;
                    if (owner.getType() == null || TypeUtils.isAssignableTo(declaringType, owner.getType())) {
                        thisExpression = JavaElementFactory.newThis(owner.getType());
                    } else {
                        // Qualify `this` with the enclosing class that inherits the method, which may not be its declaring
                        // type; an anonymous class in between cannot be named, so leave the lambda as it is
                        Cursor enclosing = getCursor().dropParentUntil(is -> is == Cursor.ROOT_VALUE ||
                                (is instanceof J.ClassDeclaration || is instanceof J.NewClass && ((J.NewClass) is).getBody() != null) &&
                                TypeUtils.isAssignableTo(declaringType, ((TypedTree) is).getType()));
                        if (!(enclosing.getValue() instanceof J.ClassDeclaration)) {
                            return l;
                        }
                        thisExpression = JavaElementFactory.newQualifiedThis(requireNonNull(enclosing.<J.ClassDeclaration>getValue().getType()));
                    }
                    return JavaElementFactory.newInstanceMethodReference(
                            thisExpression,
                            methodType,
                            lambda.getType()
                    ).withPrefix(lambda.getPrefix());
                }
            }

            return l;
        }

        /**
         * {@code submit(() -> { next(); })} can only call {@code submit(Runnable)}, as the lambda returns no value.
         * If {@code next} returns one, {@code submit(this::next)} calls {@code submit(Callable)}.
         */
        private boolean selectsOtherOverload(MethodCall discarded) {
            if (discarded.getType() == null || discarded.getType() == JavaType.Primitive.Void) {
                return false;
            }
            Cursor argument = getCursor();
            Cursor parent = argument.getParentTreeCursor();
            while (parent.getValue() instanceof J.Parentheses) {
                argument = parent;
                parent = parent.getParentTreeCursor();
            }
            if (!(parent.getValue() instanceof MethodCall)) {
                return false;
            }
            MethodCall call = parent.getValue();
            JavaType.Method called = call.getMethodType();
            Tree argumentTree = argument.getValue();
            int index = 0;
            while (index < call.getArguments().size() && !call.getArguments().get(index).isScope(argumentTree)) {
                index++;
            }
            return called != null && index < called.getParameterTypes().size() &&
                    hasOverloadWithOtherParameter(called.getDeclaringType(), called, index);
        }

        private boolean hasOverloadWithOtherParameter(JavaType.@Nullable FullyQualified type, JavaType.Method called, int index) {
            if (type == null) {
                return false;
            }
            JavaType.FullyQualified parameterType = TypeUtils.asFullyQualified(called.getParameterTypes().get(index));
            for (JavaType.Method method : type.getMethods()) {
                if (method.getName().equals(called.getName()) &&
                        method.getParameterTypes().size() == called.getParameterTypes().size()) {
                    JavaType.FullyQualified other = TypeUtils.asFullyQualified(method.getParameterTypes().get(index));
                    if (parameterType != null && other != null &&
                            !other.getFullyQualifiedName().equals(parameterType.getFullyQualifiedName())) {
                        return true;
                    }
                }
            }
            if (called.isConstructor()) {
                return false;
            }
            return hasOverloadWithOtherParameter(type.getSupertype(), called, index) ||
                    type.getInterfaces().stream().anyMatch(i -> hasOverloadWithOtherParameter(i, called, index));
        }

        private boolean hasExplicitParametersAndWildcardTarget(J.Lambda lambda) {
            boolean explicit = lambda.getParameters().getParameters().stream().anyMatch(parameter ->
                    parameter instanceof J.VariableDeclarations &&
                            ((J.VariableDeclarations) parameter).getTypeExpression() != null);
            if (!explicit) {
                return false;
            }
            Cursor expression = getCursor();
            Cursor parent = expression.getParentTreeCursor();
            while (parent.getValue() instanceof J.Parentheses) {
                expression = parent;
                parent = parent.getParentTreeCursor();
            }
            Object target = parent.getValue();
            JavaType targetType = null;
            if (target instanceof MethodCall) {
                MethodCall call = (MethodCall) target;
                JavaType.Method method = call.getMethodType();
                int index = call.getArguments().indexOf(expression.getValue());
                if (method != null && index >= 0 && !method.getParameterTypes().isEmpty()) {
                    int last = method.getParameterTypes().size() - 1;
                    targetType = method.getParameterTypes().get(Math.min(index, last));
                    if (method.hasFlags(Flag.Varargs) && index >= last && targetType instanceof JavaType.Array) {
                        targetType = ((JavaType.Array) targetType).getElemType();
                    }
                }
            } else if (target instanceof J.VariableDeclarations.NamedVariable) {
                targetType = ((J.VariableDeclarations.NamedVariable) target).getType();
            } else if (target instanceof J.Assignment) {
                targetType = ((J.Assignment) target).getVariable().getType();
            } else if (target instanceof J.TypeCast) {
                targetType = ((J.TypeCast) target).getType();
            } else if (target instanceof J.Return) {
                Cursor function = parent.dropParentUntil(value -> value instanceof J.MethodDeclaration ||
                        value instanceof J.Lambda || value == Cursor.ROOT_VALUE);
                if (function.getValue() instanceof J.MethodDeclaration) {
                    TypeTree returnType = function.<J.MethodDeclaration>getValue().getReturnTypeExpression();
                    targetType = returnType == null ? null : returnType.getType();
                }
            }
            // An explicit lambda parameter can narrow the ground target of Consumer<?> to
            // Consumer<String>. A method reference instead uses the wildcard's bound (Object).
            return containsWildcard(targetType, 0);
        }

        private boolean containsWildcard(@Nullable JavaType type, int depth) {
            if (depth > 8) {
                return false;
            }
            if (type instanceof JavaType.GenericTypeVariable) {
                return "?".equals(((JavaType.GenericTypeVariable) type).getName());
            }
            JavaType.Parameterized parameterized = TypeUtils.asParameterized(type);
            return parameterized != null && parameterized.getTypeParameters().stream()
                    .anyMatch(parameter -> containsWildcard(parameter, depth + 1));
        }

        private boolean insideAnonymousInnerClass() {
            Cursor current = getCursor();
            while (current != null) {
                if (current.getValue() instanceof J.ClassDeclaration) {
                    return false;
                }
                if (current.getValue() instanceof J.NewClass &&
                        current.<J.NewClass>getValue().getBody() != null) {
                    // Don't replace lambdas inside anonymous inner classes that call unqualified methods
                    // as the "this" reference semantics might change
                    return true;
                }
                current = current.getParent();
            }
            return false;
        }

        private boolean canDiscardStaticQualifier(Expression qualifier) {
            if (qualifier instanceof J.Identifier) {
                JavaType.Variable variable = ((J.Identifier) qualifier).getFieldType();
                return variable == null || variable.getOwner() instanceof JavaType.Method;
            }
            if (qualifier instanceof J.FieldAccess) {
                J.FieldAccess field = (J.FieldAccess) qualifier;
                return field.getName().getFieldType() == null && !"class".equals(field.getSimpleName());
            }
            return qualifier instanceof J.Literal;
        }

        private boolean isStableNonNullReceiver(Expression receiver) {
            if (receiver instanceof J.Identifier) {
                String name = ((J.Identifier) receiver).getSimpleName();
                return "this".equals(name) || "super".equals(name);
            }
            if (receiver instanceof J.FieldAccess) {
                String name = ((J.FieldAccess) receiver).getSimpleName();
                return "this".equals(name) || "super".equals(name) || "class".equals(name);
            }
            return receiver instanceof J.Literal && ((J.Literal) receiver).getValue() != null;
        }

        private boolean hasSelectWithPotentialSideEffects(MethodCall method) {
            return method instanceof J.MethodInvocation &&
                   ((J.MethodInvocation) method).getSelect() instanceof MethodCall;
        }

        private boolean hasSelectWhoseReferenceMightChange(MethodCall method) {
            if (method instanceof J.MethodInvocation) {
                Expression select = ((J.MethodInvocation) method).getSelect();
                if (select instanceof J.Identifier) {
                    JavaType.Variable fieldType = ((J.Identifier) select).getFieldType();
                    return fieldType != null && fieldType.getOwner() instanceof JavaType.Class && !fieldType.hasFlags(Flag.Final);
                }
                if (select instanceof J.FieldAccess) {
                    JavaType.Variable fieldType = ((J.FieldAccess) select).getName().getFieldType();
                    return fieldType != null && fieldType.getOwner() instanceof JavaType.Class && !fieldType.hasFlags(Flag.Final);
                }
                return select instanceof J.NewClass || select instanceof J.Parentheses;
            }
            return false;
        }

        private boolean methodArgumentsMatchLambdaParameters(MethodCall method, J.Lambda lambda) {
            JavaType.Method methodType = method.getMethodType();
            if (methodType == null) {
                return false;
            }
            boolean static_ = methodType.hasFlags(Flag.Static);
            List<Expression> methodArgs = ListUtils.filter(method.getArguments(), a -> !(a instanceof J.Empty));
            List<J.VariableDeclarations.NamedVariable> lambdaParameters = getLambdaParameters(lambda);
            if (methodArgs.isEmpty() && lambdaParameters.isEmpty()) {
                return true;
            }
            if (!static_ && methodSelectMatchesFirstLambdaParameter(method, lambda)) {
                methodArgs = ListUtils.concat(((J.MethodInvocation) method).getSelect(), methodArgs);
            }
            if (methodArgs.size() != lambdaParameters.size()) {
                return false;
            }
            for (int i = 0; i < lambdaParameters.size(); i++) {
                JavaType lambdaParam = lambdaParameters.get(i).getVariableType();
                if (!(methodArgs.get(i) instanceof J.Identifier)) {
                    return false;
                }
                JavaType methodArgument = ((J.Identifier) methodArgs.get(i)).getFieldType();
                if (lambdaParam != methodArgument) {
                    return false;
                }
            }
            return true;
        }

        private static List<J.VariableDeclarations.NamedVariable> getLambdaParameters(J.Lambda lambda) {
            List<J.VariableDeclarations.NamedVariable> list = new ArrayList<>();
            for (J j : lambda.getParameters().getParameters()) {
                if (j instanceof J.VariableDeclarations) {
                    J.VariableDeclarations.NamedVariable namedVariable = ((J.VariableDeclarations) j).getVariables().get(0);
                    list.add(namedVariable);
                }
            }
            return list;
        }

        private boolean methodSelectMatchesFirstLambdaParameter(MethodCall method, J.Lambda lambda) {
            if (!(method instanceof J.MethodInvocation) ||
                !(((J.MethodInvocation) method).getSelect() instanceof J.Identifier) ||
                lambda.getParameters().getParameters().isEmpty() ||
                !(lambda.getParameters().getParameters().get(0) instanceof J.VariableDeclarations)) {
                return false;
            }
            J.VariableDeclarations firstLambdaParameter = (J.VariableDeclarations) lambda.getParameters()
                    .getParameters().get(0);
            return ((J.Identifier) ((J.MethodInvocation) method).getSelect()).getFieldType() ==
                   firstLambdaParameter.getVariables().get(0).getVariableType();
        }

        private boolean isNullCheck(J j1, J j2) {
            return j1 instanceof J.Identifier && j2 instanceof J.Literal &&
                   "null".equals(((J.Literal) j2).getValueSource());
        }

        private boolean isMethodReferenceAmbiguous(JavaType.Method method) {
            int count = 0;
            for (JavaType.Method meth : method.getDeclaringType().getMethods()) {
                if (meth.getName().equals(method.getName()) && !"println".equals(meth.getName()) && !meth.isConstructor()) {
                    if (++count > 1) {
                        return true;
                    }
                }
            }
            return false;
        }

        /**
         * Check if the lambda is in a context where converting it to a method reference
         * would break type inference. This occurs when a lambda's return type depends on
         * generic type inference, and the lambda is passed through method calls where
         * one of the enclosing methods is overloaded.
         * <p>
         * Example: foo(fold(() -> Optional.empty()))
         * where fold is generic and foo is overloaded.
         */
        private boolean isLambdaInGenericAndOverloadedContext() {
            Cursor cursor = getCursor();

            Cursor parent = cursor.dropParentUntil(p -> p instanceof J.MethodInvocation || p instanceof SourceFile);
            if (!(parent.getValue() instanceof J.MethodInvocation)) {
                return false;
            }

            J.MethodInvocation innerMethod = parent.getValue();

            Cursor grandparent = parent.getParent();
            if (grandparent == null) {
                return false;
            }

            grandparent = grandparent.dropParentUntil(p -> p instanceof J.MethodInvocation || p instanceof SourceFile);
            if (!(grandparent.getValue() instanceof J.MethodInvocation)) {
                return false;
            }

            J.MethodInvocation outerMethod = grandparent.getValue();

            // an argument to outerMethod, not just chained onto it
            boolean isInnerMethodAnArgument = outerMethod.getArguments().stream()
                    .anyMatch(arg -> arg == innerMethod);

            if (!isInnerMethodAnArgument) {
                return false;
            }

            JavaType.Method outerType = outerMethod.getMethodType();
            if (outerType == null) {
                return false;
            }

            long overloadCount = outerType.getDeclaringType().getMethods().stream()
                    .filter(m -> m.getName().equals(outerType.getName()) && !m.isConstructor())
                    .count();

            return overloadCount > 1;
        }
    }

    private static boolean isAMethodInvocationArgument(J.Lambda lambda, Cursor cursor) {
        Cursor parent = cursor.dropParentUntil(p -> p instanceof J.MethodInvocation || p instanceof SourceFile);
        if (parent.getValue() instanceof J.MethodInvocation) {
            J.MethodInvocation m = parent.getValue();
            return m.getArguments().stream().anyMatch(arg -> arg == lambda);
        }
        return false;
    }
}
