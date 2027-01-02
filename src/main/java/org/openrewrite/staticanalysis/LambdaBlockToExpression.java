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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.tree.*;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.util.*;
import java.util.function.Predicate;

import static java.util.Collections.singleton;

public class LambdaBlockToExpression extends Recipe {
    @Getter
    final String displayName = "Simplify lambda blocks to expressions";

    @Getter
    final String description = "Single-line statement lambdas returning a value can be replaced with expression lambdas. " +
            "Expression-form lambdas are more concise and consistent with a functional programming style, making the code easier to scan.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1602");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new JavaFileChecker<>(),
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.Lambda visitLambda(J.Lambda lambda, ExecutionContext ctx) {
                        J.Lambda l = super.visitLambda(lambda, ctx);
                        if (!(l.getBody() instanceof J.Block) || ((J.Block) l.getBody()).getStatements().size() != 1) {
                            return l;
                        }
                        Statement statement = ((J.Block) l.getBody()).getStatements().get(0);
                        Space prefix = statement.getPrefix();
                        J body = null;
                        if (statement instanceof J.Return) {
                            Expression expression = ((J.Return) statement).getExpression();
                            if (expression != null) {
                                body = prefix.getComments().isEmpty() ? expression : expression.withPrefix(prefix);
                            }
                        } else if (statement instanceof J.MethodInvocation) {
                            body = statement;
                        }
                        return body == null || isArgumentOfAmbiguousOverload(getCursor(), body) ? l : l.withBody(body);
                    }
                }
        );
    }

    /// An expression lambda can be both void- and value-compatible where the block it replaces was only one of the two,
    /// so it may no longer pick a single overload among those whose functional interfaces take as many parameters as
    /// the lambda, but differ in whether they return `void`.
    private static boolean isArgumentOfAmbiguousOverload(Cursor cursor, J expression) {
        J.Lambda lambda = cursor.getValue();
        Object argument = lambda;
        Cursor parent = cursor.getParentTreeCursor();
        boolean direct = true;
        while (true) {
            if (parent.getValue() instanceof J.Ternary || parent.getValue() instanceof J.Case || parent.getValue() instanceof J.Yield) {
                direct = false;
            }
            if (parent.getValue() instanceof J.Case || parent.getValue() instanceof J.Yield) {
                while (!(parent.getValue() instanceof J.SwitchExpression)) {
                    if (parent.isRoot()) {
                        return false;
                    }
                    parent = parent.getParentTreeCursor();
                }
            } else if (!(parent.getValue() instanceof J.Parentheses || parent.getValue() instanceof J.Ternary)) {
                break;
            }
            argument = parent.getValue();
            parent = parent.getParentTreeCursor();
        }
        if (!(parent.getValue() instanceof MethodCall)) {
            return false;
        }
        MethodCall call = parent.getValue();
        JavaType.Method methodType = call.getMethodType();
        int index = call.getArguments().indexOf(argument);
        if (methodType == null || index < 0) {
            return false;
        }
        JavaType.FullyQualified searchFrom = null;
        if (call instanceof J.NewClass && ((J.NewClass) call).getClazz() != null) {
            searchFrom = TypeUtils.asFullyQualified(((J.NewClass) call).getClazz().getType());
        } else if (call instanceof J.MethodInvocation && ((J.MethodInvocation) call).getSelect() != null) {
            searchFrom = TypeUtils.asFullyQualified(((J.MethodInvocation) call).getSelect().getType());
        }
        long arity = lambda.getParameters().getParameters().stream().filter(p -> !(p instanceof J.Empty)).count();
        JavaType.FullyQualified target = interfaceAt(methodType, index);
        JavaType.Method targetFunction = target == null ? null : functionalMethod(target);
        Predicate<JavaType.FullyQualified> competes = other -> {
            if (target != null && target.getFullyQualifiedName().equals(other.getFullyQualifiedName())) {
                return false;
            }
            JavaType.Method function = functionalMethod(other);
            return function == null || function.getParameterTypes().size() == arity &&
                    (targetFunction == null || (function.getReturnType() == JavaType.Primitive.Void) != (targetFunction.getReturnType() == JavaType.Primitive.Void));
        };
        Set<String> seen = new HashSet<>();
        if (call instanceof J.MethodInvocation && ((J.MethodInvocation) call).getSelect() == null) {
            // The method can be inherited, and the class that inherits it can declare the other overload
            for (Cursor c = parent; c != null; c = c.getParent()) {
                if (declaresCompetingOverload(classType(c.getValue()), methodType, call.getArguments().size(), index,
                        competes, m -> true, seen)) {
                    return true;
                }
            }
        }
        if (call instanceof J.MethodInvocation && ((J.MethodInvocation) call).getSelect() != null) {
            // A receiver of type `A & B` has the methods of both
            for (JavaType bound : bounds(((J.MethodInvocation) call).getSelect().getType())) {
                if (declaresCompetingOverload(TypeUtils.asFullyQualified(bound), methodType, call.getArguments().size(), index,
                        competes, m -> true, seen)) {
                    return true;
                }
            }
        }
        if (declaresCompetingOverload(searchFrom == null ? methodType.getDeclaringType() : searchFrom,
                methodType, call.getArguments().size(), index, competes, m -> true, seen)) {
            return true;
        }
        return direct && call instanceof J.MethodInvocation && ((J.MethodInvocation) call).getSelect() == null &&
                target != null && targetFunction != null && valueStatement(expression) &&
                (targetFunction.getReturnType() == JavaType.Primitive.Void || !hasExplicitParameterTypes(lambda)) &&
                competingStaticImport(parent, lambda, methodType, index, target, competes, (TypedTree) expression);
    }

    private static List<JavaType> bounds(@Nullable JavaType type) {
        return type instanceof JavaType.GenericTypeVariable ? ((JavaType.GenericTypeVariable) type).getBounds() :
                type instanceof JavaType.Intersection ? ((JavaType.Intersection) type).getBounds() : Collections.emptyList();
    }

    private static boolean hasExplicitParameterTypes(J.Lambda lambda) {
        // A typed value lambda still selects the value overload after its block is removed.
        return lambda.getParameters().getParameters().stream().allMatch(parameter -> {
            if (parameter instanceof J.Empty) {
                return true;
            }
            if (!(parameter instanceof J.VariableDeclarations)) {
                return false;
            }
            TypeTree type = ((J.VariableDeclarations) parameter).getTypeExpression();
            return type != null && !(type instanceof J.Identifier && "var".equals(((J.Identifier) type).getSimpleName()));
        });
    }

    private static boolean valueStatement(J expression) {
        if (expression instanceof J.MethodInvocation) {
            JavaType.Method method = ((J.MethodInvocation) expression).getMethodType();
            return method != null && method.getReturnType() != JavaType.Primitive.Void;
        }
        if (expression instanceof J.Assignment || expression instanceof J.AssignmentOperation || expression instanceof J.NewClass) {
            return true;
        }
        if (expression instanceof J.Unary) {
            J.Unary.Type operator = ((J.Unary) expression).getOperator();
            return operator == J.Unary.Type.PreIncrement || operator == J.Unary.Type.PostIncrement ||
                    operator == J.Unary.Type.PreDecrement || operator == J.Unary.Type.PostDecrement;
        }
        return false;
    }

    private static boolean competingStaticImport(Cursor cursor, J.Lambda lambda, JavaType.Method method,
                                                  int index, JavaType.FullyQualified target,
                                                  Predicate<JavaType.FullyQualified> competes, TypedTree expression) {
        Scope.Binding binding = Scope.at(cursor).lookup(method.getName(), Scope.Namespace.METHOD).orElse(null);
        if (binding != null && binding.getKind() != Scope.Kind.IMPORTED) {
            return false;
        }
        JavaSourceFile source = cursor.firstEnclosing(JavaSourceFile.class);
        if (source == null) {
            return false;
        }
        boolean explicit = binding != null ? !"*".equals(((J.Import) binding.getTree()).getQualid().getSimpleName()) :
                source.getImports().stream().anyMatch(i -> i.isStatic() && i.getQualid().getSimpleName().equals(method.getName()));
        String fromPackage = source.getPackageDeclaration() == null ? "" : source.getPackageDeclaration().getPackageName();
        List<JavaType> parameters = new ArrayList<>();
        for (J parameter : lambda.getParameters().getParameters()) {
            if (parameter instanceof J.Empty) {
                continue;
            }
            JavaType type = parameter instanceof J.VariableDeclarations ?
                    ((J.VariableDeclarations) parameter).getVariables().get(0).getType() :
                    parameter instanceof TypedTree ? ((TypedTree) parameter).getType() : null;
            if (type == null) {
                return false;
            }
            parameters.add(type);
        }
        Predicate<JavaType.Method> eligible = other -> {
            if (!other.hasFlags(Flag.Static) || other.hasFlags(Flag.Private) ||
                !(other.hasFlags(Flag.Public) || other.getDeclaringType().getPackageName().equals(fromPackage)) ||
                other.hasFlags(Flag.Varargs) != method.hasFlags(Flag.Varargs) ||
                other.getParameterTypes().size() != method.getParameterTypes().size()) {
                return false;
            }
            int lambdaParameter = Math.min(index, method.getParameterTypes().size() - 1);
            for (int i = 0; i < method.getParameterTypes().size(); i++) {
                if (i != lambdaParameter && !TypeUtils.isOfType(method.getParameterTypes().get(i), other.getParameterTypes().get(i))) {
                    return false;
                }
            }
            JavaType.FullyQualified functional = interfaceAt(other, index);
            JavaType.Method function = functional == null ? null : functionalMethod(functional);
            if (function == null || TypeUtils.isAssignableTo(target, functional) ||
                TypeUtils.isAssignableTo(functional, target) ||
                !TypeUtils.findDeclaredMethod(functional, function.getName(), parameters).isPresent()) {
                return false;
            }
            JavaType result = functionalResult(functional, function, Collections.emptyMap(), new HashSet<>());
            return result == JavaType.Primitive.Void || result != null && TypeUtils.isAssignableTo(result, expression.getType());
        };
        for (J.Import anImport : source.getImports()) {
            String name = anImport.getQualid().getSimpleName();
            if (!anImport.isStatic() || !(explicit ? method.getName().equals(name) : "*".equals(name))) {
                continue;
            }
            JavaType.FullyQualified owner = TypeUtils.asFullyQualified(anImport.getQualid().getTarget().getType());
            Predicate<JavaType.Method> imported = other -> eligible.test(other) &&
                    (other.getDeclaringType().getKind() != JavaType.FullyQualified.Kind.Interface ||
                     owner != null && owner.getFullyQualifiedName().equals(other.getDeclaringType().getFullyQualifiedName()));
            if (declaresCompetingOverload(owner, method, method.getParameterTypes().size(), index, competes, imported, new HashSet<>())) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable JavaType functionalResult(JavaType.FullyQualified type, JavaType.Method function,
                                                       Map<String, JavaType> inherited, Set<String> seen) {
        if (!seen.add(type.getFullyQualifiedName())) {
            return null;
        }
        Map<String, JavaType> bindings = new HashMap<>(inherited);
        if (type instanceof JavaType.Parameterized) {
            JavaType.Parameterized parameterized = (JavaType.Parameterized) type;
            List<JavaType> declared = parameterized.getType().getTypeParameters();
            for (int i = 0; i < Math.min(declared.size(), parameterized.getTypeParameters().size()); i++) {
                if (declared.get(i) instanceof JavaType.GenericTypeVariable) {
                    JavaType actual = boundResult(parameterized.getTypeParameters().get(i), inherited);
                    String name = ((JavaType.GenericTypeVariable) declared.get(i)).getName();
                    if (actual == null) {
                        bindings.remove(name);
                    } else {
                        bindings.put(name, actual);
                    }
                }
            }
        }
        if (type.getFullyQualifiedName().equals(function.getDeclaringType().getFullyQualifiedName())) {
            return boundResult(function.getReturnType(), bindings);
        }
        for (JavaType.FullyQualified parent : type.getInterfaces()) {
            JavaType result = functionalResult(parent, function, bindings, seen);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    private static @Nullable JavaType boundResult(JavaType type, Map<String, JavaType> bindings) {
        if (type instanceof JavaType.GenericTypeVariable) {
            return bindings.get(((JavaType.GenericTypeVariable) type).getName());
        }
        if (type instanceof JavaType.Array) {
            JavaType element = boundResult(((JavaType.Array) type).getElemType(), bindings);
            return element == null ? null : ((JavaType.Array) type).withElemType(element);
        }
        if (type instanceof JavaType.Parameterized) {
            List<JavaType> arguments = new ArrayList<>();
            for (JavaType argument : ((JavaType.Parameterized) type).getTypeParameters()) {
                JavaType resolved = boundResult(argument, bindings);
                if (resolved == null) {
                    return null;
                }
                arguments.add(resolved);
            }
            return ((JavaType.Parameterized) type).withTypeParameters(arguments);
        }
        return type;
    }

    private static JavaType.@Nullable FullyQualified classType(Object tree) {
        if (tree instanceof J.ClassDeclaration) {
            return ((J.ClassDeclaration) tree).getType();
        }
        if (tree instanceof J.NewClass && ((J.NewClass) tree).getBody() != null) {
            // The type of the expression is the superclass, and only the members know the anonymous class
            for (Statement member : ((J.NewClass) tree).getBody().getStatements()) {
                if (member instanceof J.MethodDeclaration && ((J.MethodDeclaration) member).getMethodType() != null) {
                    return ((J.MethodDeclaration) member).getMethodType().getDeclaringType();
                }
            }
        }
        return null;
    }

    private static boolean declaresCompetingOverload(JavaType.@Nullable FullyQualified type, JavaType.Method methodType,
                                                     int argumentCount, int index, Predicate<JavaType.FullyQualified> competes,
                                                     Predicate<JavaType.Method> eligible, Set<String> seen) {
        if (type == null || !seen.add(type.getFullyQualifiedName())) {
            return false;
        }
        for (JavaType.Method overload : type.getMethods()) {
            int parameterCount = overload.getParameterTypes().size();
            if (eligible.test(overload) && overload.getName().equals(methodType.getName()) &&
                (parameterCount == argumentCount || overload.hasFlags(Flag.Varargs) && argumentCount >= parameterCount - 1)) {
                JavaType.FullyQualified other = interfaceAt(overload, index);
                if (other != null && competes.test(other)) {
                    return true;
                }
            }
        }
        if (methodType.isConstructor()) {
            return false;
        }
        if (declaresCompetingOverload(type.getSupertype(), methodType, argumentCount, index, competes, eligible, seen)) {
            return true;
        }
        for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
            if (declaresCompetingOverload(anInterface, methodType, argumentCount, index, competes, eligible, seen)) {
                return true;
            }
        }
        return false;
    }

    private static JavaType.@Nullable FullyQualified interfaceAt(JavaType.Method method, int index) {
        List<JavaType> parameterTypes = method.getParameterTypes();
        if (parameterTypes.isEmpty()) {
            return null;
        }
        JavaType parameterType = parameterTypes.get(Math.min(index, parameterTypes.size() - 1));
        JavaType.Array array = TypeUtils.asArray(parameterType);
        JavaType.FullyQualified fq = TypeUtils.asFullyQualified(array == null ? parameterType : array.getElemType());
        return fq != null && fq.getKind() == JavaType.FullyQualified.Kind.Interface ? fq : null;
    }

    /// The single abstract method of a functional interface, or `null` when there isn't exactly one.
    private static JavaType.@Nullable Method functionalMethod(JavaType.FullyQualified type) {
        Map<String, JavaType.Method> abstractMethods = new HashMap<>();
        Deque<JavaType.FullyQualified> types = new ArrayDeque<>(singleton(type));
        while (!types.isEmpty()) {
            JavaType.FullyQualified t = types.pop();
            for (JavaType.Method method : t.getMethods()) {
                int parameterCount = method.getParameterTypes().size();
                boolean objectMethod = "equals".equals(method.getName()) && parameterCount == 1 ||
                        ("hashCode".equals(method.getName()) || "toString".equals(method.getName())) && parameterCount == 0;
                if (method.hasFlags(Flag.Abstract) && !method.hasFlags(Flag.Default) && !objectMethod) {
                    abstractMethods.putIfAbsent(method.getName() + "/" + parameterCount, method);
                }
            }
            types.addAll(t.getInterfaces());
        }
        return abstractMethods.size() == 1 ? abstractMethods.values().iterator().next() : null;
    }
}
