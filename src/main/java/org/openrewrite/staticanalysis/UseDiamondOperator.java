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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.marker.JavaVersion;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.time.Duration;
import java.util.*;

import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;

import static org.openrewrite.Tree.randomId;
import static org.openrewrite.java.tree.TypeUtils.findDeclaredMethod;

public class UseDiamondOperator extends Recipe {

    @Getter
    final String displayName = "Use the diamond operator";

    @Getter
    final String description = "The diamond operator (`<>`) should be used. Java 7 introduced the diamond operator to " +
            "reduce the verbosity of generics code. For instance, instead of having to declare a `List`'s " +
            "type in both its declaration and its constructor, you can now simplify the constructor declaration " +
            "with `<>`, and the compiler will infer the type. " +
            "Repeating type arguments that the compiler can already deduce is unnecessary boilerplate that clutters the code.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S2293");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new JavaFileChecker<>(), new UseDiamondOperatorVisitor());
    }

    private static class UseDiamondOperatorVisitor extends JavaIsoVisitor<ExecutionContext> {
        private static final Set<String> STRING_TYPES = new HashSet<>(Arrays.asList(
                "java.lang.String", "java.lang.CharSequence", "java.lang.Comparable", "java.lang.Object",
                "java.io.Serializable", "java.lang.constant.Constable", "java.lang.constant.ConstantDesc"));

        @Override
        public J.CompilationUnit visitCompilationUnit(J.CompilationUnit cu, ExecutionContext ctx) {
            JavaVersion version = cu.getMarkers().findFirst(JavaVersion.class).orElse(null);
            int sourceVersion = version == null ? -1 : version.getMajorVersion();
            int releaseVersion = version == null ? -1 : version.getMajorReleaseVersion();
            if ((sourceVersion > 0 && sourceVersion < 7) || (releaseVersion > 0 && releaseVersion < 7)) {
                return cu;
            }
            return super.visitCompilationUnit(cu, ctx);
        }

        @Override
        public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
            J.VariableDeclarations varDecls = super.visitVariableDeclarations(multiVariable, ctx);
            final TypedTree varDeclsTypeExpression = varDecls.getTypeExpression();
            if (varDeclsTypeExpression != null &&
                varDecls.getVariables().size() == 1 &&
                varDecls.getVariables().get(0).getInitializer() != null &&
                varDecls.getTypeExpression() instanceof J.ParameterizedType) {
                varDecls = varDecls.withVariables(ListUtils.map(varDecls.getVariables(), nv -> {
                    if (nv.getInitializer() instanceof J.NewClass) {
                        J.NewClass nc = (J.NewClass) nv.getInitializer();
                        if (!hasAmbiguousConstructors(nc)) {
                            nv = nv.withInitializer(maybeRemoveParams(parameterizedTypes((J.ParameterizedType) varDeclsTypeExpression), nc));
                        }
                    }
                    return nv;
                }));
            }
            return varDecls;
        }

        @Override
        public J.Assignment visitAssignment(J.Assignment assignment, ExecutionContext ctx) {
            J.Assignment asgn = super.visitAssignment(assignment, ctx);
            if (asgn.getAssignment() instanceof J.NewClass) {
                JavaType.Parameterized assignmentType = TypeUtils.asParameterized(asgn.getType());
                J.NewClass nc = (J.NewClass) asgn.getAssignment();
                if (assignmentType != null && nc.getClazz() instanceof J.ParameterizedType && !hasAmbiguousConstructors(nc)) {
                    asgn = asgn.withAssignment(maybeRemoveParams(assignmentType.getTypeParameters(), nc));
                }
            }
            return asgn;
        }

        @Override
        public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
            if (isAParameter()) {
                return method;
            }

            J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
            JavaType.Method methodType = mi.getMethodType();

            if (methodType != null &&
                    !mi.getArguments().isEmpty() &&
                    methodType.getParameterTypes().size() <= mi.getArguments().size()) {


                Optional<JavaType.Method> declaredMethodType = findDeclaredMethod(methodType.getDeclaringType(), methodType.getName(), methodType.getParameterTypes());
                if (!declaredMethodType.isPresent()) {
                    // If we cannot find the method in the declaringType is because its parameter types doesn't match
                    // due to generic type parameters being inferred on the invocation. We cannot safely apply the
                    // diamond operator on an argument of this method, because we cannot guarantee type inference.
                    return method;
                }

                mi = mi.withArguments(ListUtils.map(mi.getArguments(), (i, arg) -> {
                    if (arg instanceof J.NewClass) {
                        boolean isGenericType = false;
                        boolean isVarArg = methodType.getParameterTypes().size() == 1 &&
                                methodType.getParameterTypes().get(0) instanceof JavaType.Array;

                        if (isVarArg) {
                            isGenericType = isGenericType(((JavaType.Array) methodType.getParameterTypes().get(0)).getElemType());
                        } else if (i < methodType.getParameterTypes().size()) {
                            JavaType parameterType = methodType.getParameterTypes().get(i);
                            isGenericType = isGenericType(parameterType);
                        }

                        if (isGenericType) {
                            return arg;
                        }

                        J.NewClass nc = (J.NewClass) arg;
                        if (nc.getBody() == null && !methodType.getParameterTypes().isEmpty()) {
                            JavaType.Parameterized paramType = TypeUtils.asParameterized(getMethodParamType(methodType, i));
                            if (paramType != null && nc.getClazz() instanceof J.ParameterizedType && !hasAmbiguousConstructors(nc)) {
                                return maybeRemoveParams(paramType.getTypeParameters(), nc);
                            }
                        }
                    }
                    return arg;
                }));
            }
            return mi;
        }

        private boolean isGenericType(@Nullable JavaType type) {
            if (type == null) {
                return false;
            }

            boolean isGeneric = false;
            JavaType.Parameterized parameterized = TypeUtils.asParameterized(type);
            if (parameterized != null) {
                List<JavaType> types = parameterized.getTypeParameters();

                for (JavaType tp : types) {
                    if (tp instanceof JavaType.GenericTypeVariable) {
                        isGeneric = true;
                        break;
                    }
                }
            }

            return isGeneric;
        }

        private JavaType getMethodParamType(JavaType.Method methodType, int paramIndex) {
            List<JavaType> parameterTypes = methodType.getParameterTypes();
            int lastIndex = parameterTypes.size() - 1;
            JavaType lastParamType = parameterTypes.get(lastIndex);
            // When there are more arguments than declared parameters, the trailing parameter must be varargs
            boolean varargs = methodType.hasFlags(Flag.Varargs) || paramIndex > lastIndex;
            if (varargs && paramIndex >= lastIndex) {
                return lastParamType instanceof JavaType.Array ? ((JavaType.Array) lastParamType).getElemType() : lastParamType;
            }
            return parameterTypes.get(paramIndex);
        }

        @Override
        public J.Return visitReturn(J.Return _return, ExecutionContext ctx) {
            J.Return return_ = super.visitReturn(_return, ctx);
            J.NewClass nc = return_.getExpression() instanceof J.NewClass ? (J.NewClass) return_.getExpression() : null;
            if (nc != null && nc.getBody() == null && nc.getClazz() instanceof J.ParameterizedType) {
                if (hasAmbiguousConstructors(nc)) {
                    return return_;
                }
                J parentBlock = getCursor().dropParentUntil(v -> v instanceof J.MethodDeclaration || v instanceof J.Lambda).getValue();
                if (parentBlock instanceof J.MethodDeclaration) {
                    J.MethodDeclaration md = (J.MethodDeclaration) parentBlock;
                    if (md.getReturnTypeExpression() instanceof J.ParameterizedType) {
                        return_ = return_.withExpression(
                                maybeRemoveParams(parameterizedTypes((J.ParameterizedType) md.getReturnTypeExpression()), nc));
                    }
                }
            }
            return return_;
        }

        private @Nullable List<JavaType> parameterizedTypes(J.ParameterizedType parameterizedType) {
            if (parameterizedType.getTypeParameters() == null) {
                return null;
            }
            List<JavaType> types = new ArrayList<>(parameterizedType.getTypeParameters().size());
            for (Expression typeParameter : parameterizedType.getTypeParameters()) {
                if (typeParameter.getType() != null) {
                    types.add(typeParameter.getType());
                }
            }
            return types;
        }


        private J.NewClass maybeRemoveParams(@Nullable List<JavaType> paramTypes, J.NewClass newClass) {
            // Anonymous diamond requires Java 9. Models can report the build JDK as both source and target
            // even when the compiler uses --release 8, so those markers cannot establish that it is safe.
            // Retain explicit arguments for anonymous classes on every conversion path.
            if (paramTypes != null && newClass.getBody() == null && newClass.getClazz() instanceof J.ParameterizedType) {
                J.ParameterizedType newClassType = (J.ParameterizedType) newClass.getClazz();
                if (newClassType.getTypeParameters() != null) {
                    if (paramTypes.size() != newClassType.getTypeParameters().size() ||
                            hasAnnotations(newClassType) ||
                            breaksNestedTypeInference(newClass) ||
                            hasGenericArrayVarargsArgument(newClass) ||
                            infersFromLowerBoundedWildcard(newClass) ||
                            isAnonymousClassWithWildcardTarget(paramTypes, newClass)) {
                        return newClass;
                    }
                    for (int i = 0; i < paramTypes.size(); i++) {
                        if (!TypeUtils.isAssignableTo(paramTypes.get(i), newClassType.getTypeParameters().get(i).getType())) {
                            return newClass;
                        }
                    }
                    newClassType.getTypeParameters().stream()
                            .map(e -> TypeUtils.asFullyQualified(e.getType()))
                            .forEach(this::maybeRemoveImport);
                    newClass = newClass.withClazz(newClassType.withTypeParameters(singletonList(new J.Empty(randomId(), Space.EMPTY, Markers.EMPTY))));
                }
            }
            return newClass;
        }

        private static boolean hasGenericArrayVarargsArgument(J.NewClass newClass) {
            JavaType.Method constructor = newClass.getConstructorType();
            if (constructor == null || !constructor.hasFlags(Flag.Varargs) ||
                    newClass.getArguments().size() != constructor.getParameterTypes().size()) {
                return false;
            }
            Expression last = newClass.getArguments().get(newClass.getArguments().size() - 1);
            if (!(last instanceof J.MethodInvocation)) {
                return false;
            }
            JavaType.Method factory = ((J.MethodInvocation) last).getMethodType();
            if (factory == null || !(factory.getReturnType() instanceof JavaType.Array)) {
                return false;
            }
            // Diamond and a generic array factory can infer the varargs component jointly,
            // rather than passing the array as the single fixed-arity constructor argument.
            Optional<JavaType.Method> declared = findDeclaredMethod(
                    factory.getDeclaringType(), factory.getName(), factory.getParameterTypes());
            return !declared.isPresent() || mentionsTypeVariable(declared.get().getReturnType(), null, 0);
        }

        /**
         * In {@code new AllOf<T>(copy(predicates))}, where {@code predicates} is a {@code Predicate<? super T>[]} or a
         * {@code List<Predicate<? super T>>}, a generic {@code copy} fixes its type variable to {@code Predicate<? super T>}.
         * javac then cannot infer the type argument of a diamond from that wildcard.
         */
        private static boolean infersFromLowerBoundedWildcard(J.NewClass newClass) {
            for (Expression argument : newClass.getArguments()) {
                Expression unwrapped = argument.unwrap();
                if (unwrapped instanceof J.MethodInvocation) {
                    J.MethodInvocation call = (J.MethodInvocation) unwrapped;
                    JavaType.Method methodType = call.getMethodType();
                    if (methodType == null) {
                        continue;
                    }
                    Optional<JavaType.Method> declared = findDeclaredMethod(
                            methodType.getDeclaringType(), methodType.getName(), methodType.getParameterTypes());
                    if (declared.isPresent() && !mentionsTypeVariable(declared.get().getReturnType(), null, 0)) {
                        continue;
                    }
                    for (Expression callArgument : call.getArguments()) {
                        if (holdsLowerBoundedWildcard(callArgument.getType())) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        private static boolean holdsLowerBoundedWildcard(@Nullable JavaType type) {
            if (type instanceof JavaType.Array) {
                return hasLowerBoundedWildcard(((JavaType.Array) type).getElemType());
            }
            if (type instanceof JavaType.Parameterized) {
                for (JavaType typeParameter : ((JavaType.Parameterized) type).getTypeParameters()) {
                    if (hasLowerBoundedWildcard(typeParameter)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean hasLowerBoundedWildcard(JavaType type) {
            if (type instanceof JavaType.Parameterized) {
                for (JavaType typeParameter : ((JavaType.Parameterized) type).getTypeParameters()) {
                    if (typeParameter instanceof JavaType.GenericTypeVariable &&
                            ((JavaType.GenericTypeVariable) typeParameter).getVariance() == JavaType.GenericTypeVariable.Variance.CONTRAVARIANT) {
                        return true;
                    }
                }
            }
            return false;
        }

        /**
         * With a wildcard target such as {@code Consumer<?>}, an anonymous {@code new Consumer<>() {...}} has its
         * type argument inferred from the wildcard's bound ({@code Object} here), so the methods it declares for the
         * explicit type argument no longer override anything and the class stops compiling.
         *
         * @see <a href="https://github.com/openrewrite/rewrite-static-analysis/issues/1116">C10 of #1116</a>
         */
        private static boolean isAnonymousClassWithWildcardTarget(List<JavaType> targetTypes, J.NewClass newClass) {
            if (newClass.getBody() == null) {
                return false;
            }
            for (JavaType targetType : targetTypes) {
                if (targetType instanceof JavaType.GenericTypeVariable &&
                        "?".equals(((JavaType.GenericTypeVariable) targetType).getName())) {
                    return true;
                }
            }
            return false;
        }

        /**
         * A recursively bounded type parameter (such as {@code T extends Comparable<T>}) imposes an equality
         * constraint that javac cannot solve when a constructor argument is itself an expression awaiting
         * inference, as both would have to be inferred in the same round.
         */
        private static boolean breaksNestedTypeInference(J.NewClass newClass) {
            JavaType.Parameterized type = TypeUtils.asParameterized(newClass.getType());
            if (type == null) {
                return false;
            }
            boolean recursivelyBounded = false;
            for (JavaType declared : type.getType().getTypeParameters()) {
                if (declared instanceof JavaType.GenericTypeVariable) {
                    JavaType.GenericTypeVariable generic = (JavaType.GenericTypeVariable) declared;
                    for (JavaType bound : generic.getBounds()) {
                        if (mentionsTypeVariable(bound, generic.getName(), 0)) {
                            recursivelyBounded = true;
                            break;
                        }
                    }
                }
            }
            if (!recursivelyBounded) {
                return false;
            }
            for (Expression argument : newClass.getArguments()) {
                if (argument instanceof J.MethodInvocation) {
                    JavaType.Method methodType = ((J.MethodInvocation) argument).getMethodType();
                    if (methodType != null) {
                        Optional<JavaType.Method> declared = findDeclaredMethod(
                                methodType.getDeclaringType(), methodType.getName(), methodType.getParameterTypes());
                        // An absent declaration means the parameter types were themselves inferred
                        if (!declared.isPresent() || mentionsTypeVariable(declared.get().getReturnType(), null, 0)) {
                            return true;
                        }
                    }
                }
                if (argument instanceof J.NewClass && ((J.NewClass) argument).getClazz() instanceof J.ParameterizedType) {
                    List<Expression> typeParameters = ((J.ParameterizedType) ((J.NewClass) argument).getClazz()).getTypeParameters();
                    if (typeParameters != null && typeParameters.size() == 1 && typeParameters.get(0) instanceof J.Empty) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean mentionsTypeVariable(JavaType type, @Nullable String name, int depth) {
            if (depth > 4) {
                return false;
            }
            if (type instanceof JavaType.Array) {
                return mentionsTypeVariable(((JavaType.Array) type).getElemType(), name, depth + 1);
            }
            if (type instanceof JavaType.GenericTypeVariable) {
                return name == null || name.equals(((JavaType.GenericTypeVariable) type).getName());
            }
            JavaType.Parameterized parameterized = TypeUtils.asParameterized(type);
            if (parameterized != null) {
                for (JavaType typeParameter : parameterized.getTypeParameters()) {
                    if (mentionsTypeVariable(typeParameter, name, depth + 1)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean hasAnnotations(J type) {
            if (type instanceof J.AnnotatedType) {
                return true;
            }
            if (type instanceof J.ParameterizedType) {
                J.ParameterizedType parameterizedType = (J.ParameterizedType) type;
                if (hasAnnotations(parameterizedType.getClazz())) {
                    return true;
                }
                if (parameterizedType.getTypeParameters() != null) {
                    for (Expression typeParameter : parameterizedType.getTypeParameters()) {
                        if (hasAnnotations(typeParameter)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        private boolean isAParameter() {
            return getCursor().dropParentUntil(p -> p instanceof J.MethodInvocation ||
                                                    p instanceof J.ClassDeclaration ||
                                                    p instanceof J.CompilationUnit ||
                                                    p instanceof J.Block ||
                                                    p == Cursor.ROOT_VALUE).getValue() instanceof J.MethodInvocation;
        }

        private boolean hasAmbiguousConstructors(J.NewClass newClass) {
            if (newClass.getArguments().isEmpty() || newClass.getConstructorType() == null) {
                return false;
            }

            JavaType.FullyQualified type = TypeUtils.asFullyQualified(newClass.getType());
            if (type == null) {
                return false;
            }

            boolean hasLambdaOrMethodRef = false;
            for (Expression arg : newClass.getArguments()) {
                if (arg instanceof J.Lambda || arg instanceof J.MemberReference) {
                    hasLambdaOrMethodRef = true;
                    break;
                }
            }

            if (!hasLambdaOrMethodRef) {
                return selectsOtherConstructorWithDiamond(type, newClass.getArguments());
            }

            int argCount = newClass.getArguments().size();
            int constructorsWithSameArgCount = 0;

            for (JavaType.Method method : type.getMethods()) {
                if (method.isConstructor() && method.getParameterTypes().size() == argCount) {
                    constructorsWithSameArgCount++;
                    if (constructorsWithSameArgCount > 1) {
                        return true;
                    }
                }
            }

            return false;
        }

        /**
         * With {@code Box(T)} and {@code Box(CharSequence)}, {@code new Box<String>("a")} calls the first, as {@code String}
         * is more specific than {@code CharSequence}. {@code new Box<>("a")} calls the second, as {@code T} is less specific.
         */
        private static boolean selectsOtherConstructorWithDiamond(JavaType.FullyQualified type, List<Expression> arguments) {
            int applicable = 0;
            boolean takesTypeVariable = false;
            for (JavaType.Method method : type.getMethods()) {
                if (method.isConstructor() && accepts(method.getParameterTypes(), arguments)) {
                    applicable++;
                    for (JavaType parameterType : method.getParameterTypes()) {
                        takesTypeVariable |= parameterType instanceof JavaType.GenericTypeVariable;
                    }
                }
            }
            return applicable > 1 && takesTypeVariable;
        }

        private static boolean accepts(List<JavaType> parameterTypes, List<Expression> arguments) {
            if (parameterTypes.size() != arguments.size()) {
                return false;
            }
            for (int i = 0; i < arguments.size(); i++) {
                JavaType parameterType = parameterTypes.get(i);
                JavaType argumentType = arguments.get(i).getType();
                if (parameterType instanceof JavaType.GenericTypeVariable || argumentType == null) {
                    continue;
                }
                JavaType.FullyQualified parameterClass = TypeUtils.asFullyQualified(parameterType);
                if (parameterClass == null) {
                    if (!TypeUtils.isAssignableTo(parameterType, argumentType)) {
                        return false;
                    }
                } else if (argumentType == JavaType.Primitive.String) {
                    if (!STRING_TYPES.contains(parameterClass.getFullyQualifiedName())) {
                        return false;
                    }
                } else if (argumentType instanceof JavaType.Primitive) {
                    // null fits every class, and a boxed primitive fits `Object`, `Number` or `Comparable`
                    continue;
                } else if (!TypeUtils.isAssignableTo(parameterClass.getFullyQualifiedName(), argumentType)) {
                    return false;
                }
            }
            return true;
        }
    }
}
