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
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.tree.*;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static java.util.Collections.singleton;

public class RemoveRedundantTypeCast extends Recipe {
    private static final String REMOVE_UNNECESSARY_PARENTHESES = "removeUnnecessaryParentheses";
    private static final Set<String> BOXED_TYPES = new HashSet<>(Arrays.asList(
            "java.lang.Boolean", "java.lang.Byte", "java.lang.Character", "java.lang.Short",
            "java.lang.Integer", "java.lang.Long", "java.lang.Float", "java.lang.Double"));

    @Getter
    final String displayName = "Remove redundant casts";

    @Getter
    final String description = "Removes unnecessary type casts. Does not currently check casts in lambdas " +
            "and class constructors. Redundant casts add visual noise and can obscure the actual type " +
            "relationships in the code, making it harder to follow the data flow.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Getter
    final Set<String> tags = singleton("RSPEC-S1905");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new JavaFileChecker<>(), new JavaVisitor<ExecutionContext>() {
            /**
             * {@code Object o = (String) value} throws when {@code value} is no {@code String}. Type arguments are
             * not checked at run time, so they are left out.
             */
            private boolean mayFail(@Nullable JavaType castType, @Nullable JavaType expressionType) {
                JavaType to = castType;
                JavaType from = expressionType;
                while (to instanceof JavaType.Array && from instanceof JavaType.Array) {
                    to = ((JavaType.Array) to).getElemType();
                    from = ((JavaType.Array) from).getElemType();
                }
                if (from instanceof JavaType.Primitive) {
                    return false;
                }
                JavaType.FullyQualified toClass = TypeUtils.asFullyQualified(to);
                return to instanceof JavaType.Array ||
                        toClass != null && !TypeUtils.isAssignableTo(toClass.getFullyQualifiedName(), from);
            }

            @Override
            public J visitTypeCast(J.TypeCast typeCast, ExecutionContext ctx) {
                J visited = super.visitTypeCast(typeCast, ctx);
                if (!(visited instanceof J.TypeCast)) {
                    return visited;
                }

                // A cast nested inside another cast typically bridges an unchecked generic
                // conversion (e.g. `(List<String>) (Object) values`); preserve it.
                Cursor parentTreeCursor = getCursor().getParentTreeCursor();
                while (parentTreeCursor.getValue() instanceof J.Parentheses ||
                        parentTreeCursor.getValue() instanceof J.ControlParentheses) {
                    parentTreeCursor = parentTreeCursor.getParentTreeCursor();
                }
                if (parentTreeCursor.getValue() instanceof J.TypeCast) {
                    return visited;
                }

                // A cast on a primitive or boxed operand of a conditional decides whether the conditional is
                // numeric or a reference (JLS 15.25): without `(Object)` in `b ? (Object) 0.0f : (Object) 0.0d`
                // the float widens to a double.
                JavaType castTo = typeCast.getType();
                JavaType castFrom = typeCast.getExpression().getType();
                if (parentTreeCursor.getValue() instanceof J.Ternary &&
                        isConditionalOperand((J.Ternary) parentTreeCursor.getValue(), typeCast) &&
                        !TypeUtils.isOfType(castTo, castFrom) &&
                        (isPrimitiveOrBoxed(castTo) || isPrimitiveOrBoxed(castFrom))) {
                    return visited;
                }

                if (isSignaturePolymorphic(typeCast.getExpression())) {
                    return visited;
                }

                // `null` and a primitive have no members, so `((String) null).length()` and `((Integer) 3).toString()`
                // need the cast.
                if (castFrom instanceof JavaType.Primitive && castFrom != JavaType.Primitive.String &&
                        isReceiver(parentTreeCursor.getValue(), typeCast)) {
                    return visited;
                }

                Cursor parent = getCursor().dropParentUntil(is -> is instanceof J.VariableDeclarations ||
                                                                  is instanceof J.Lambda ||
                                                                  is instanceof J.Return ||
                                                                  is instanceof MethodCall ||
                                                                  is instanceof J.MethodDeclaration ||
                                                                  is instanceof J.ClassDeclaration ||
                                                                  is instanceof JavaSourceFile);

                J parentValue = parent.getValue();

                J.TypeCast visitedTypeCast = (J.TypeCast) visited;
                JavaType expressionType = visitedTypeCast.getExpression().getType();
                JavaType castType = visitedTypeCast.getType();

                // When the cast is an argument to an overloaded method, removing it can
                // make resolution ambiguous (e.g. `log(String, Object...)` vs
                // `log(String, Throwable)` selected by `(Object) value`). Bail out before
                // any other branch decides the cast is redundant.
                if (parentValue instanceof MethodCall) {
                    MethodCall methodCall = (MethodCall) parentValue;
                    JavaType.Method methodType = methodCall.getMethodType();
                    if (hasMethodOverloading(methodCall)) {
                        return visited;
                    }
                    // `null` is applicable to every reference parameter, so a cast on `null` is what picks
                    // the overload. `hasMethodOverloading` only sees the declaring type, which misses
                    // overloads inherited from a supertype or declared on the receiver's own type.
                    if (J.Literal.isLiteralValue(typeCast.getExpression().unwrap(), null) &&
                            selectsOverload(methodCall, methodType, typeCast)) {
                        return visited;
                    }
                }

                // A raw cast on a parameterized expression (e.g. `(B) b` where `b` is `B<T>`,
                // or `(Collection) set` where `set` is `Set<? extends G>`) is an intentional
                // unchecked conversion; removing it changes overload and type-inference behavior
                // on parameterized arguments, which can break compilation.
                JavaType.Parameterized exprParameterized = TypeUtils.asParameterized(expressionType);
                if (parentValue instanceof MethodCall && exprParameterized != null &&
                        TypeUtils.asFullyQualified(castType) != null &&
                        TypeUtils.asParameterized(castType) == null &&
                        TypeUtils.isAssignableTo(castType, expressionType)) {
                    return visited;
                }

                // A cast from a raw type to its parameterized form (e.g. `(Box<?>) raw`) re-enters the
                // generic type system; without it every member accessed on the expression is erased.
                JavaType.FullyQualified exprFullyQualified = TypeUtils.asFullyQualified(expressionType);
                if (TypeUtils.asParameterized(castType) != null && exprParameterized == null &&
                        exprFullyQualified != null && !exprFullyQualified.getTypeParameters().isEmpty()) {
                    return visited;
                }

                JavaType targetType = null;
                if (TypeUtils.isOfType(castType, expressionType)) {
                    targetType = castType;
                } else if (parentValue instanceof J.VariableDeclarations &&
                        parentTreeCursor.getValue() instanceof J.VariableDeclarations.NamedVariable &&
                        ((J.VariableDeclarations) parentValue).getTypeExpression() != null &&
                        // a `var` local gets its type from the cast
                        !((J.VariableDeclarations) parentValue).getTypeExpression().getMarkers().findFirst(JavaVarKeyword.class).isPresent()) {
                    targetType = ((J.VariableDeclarations.NamedVariable) parentTreeCursor.getValue()).getType();
                } else if (parentValue instanceof MethodCall) {
                    MethodCall methodCall = (MethodCall) parentValue;
                    JavaType.Method methodType = methodCall.getMethodType();
                    if (!methodType.getParameterTypes().isEmpty()) {
                        List<Expression> arguments = methodCall.getArguments();
                        for (int i = 0; i < arguments.size(); i++) {
                            Expression arg = arguments.get(i);
                            if (arg.unwrap() == typeCast) {
                                // Preserve a semantically significant cast at the varargs position: a `null`
                                // literal (array vs. single null element) or an array cast to a non-array type
                                // (e.g. `(Object)`, marking the array as a single element rather than spread).
                                if (i == methodType.getParameterTypes().size() - 1 &&
                                        i == arguments.size() - 1 &&
                                        methodType.getParameterTypes().get(i) instanceof JavaType.Array &&
                                        (J.Literal.isLiteralValue(typeCast.getExpression().unwrap(), null) ||
                                                typeCast.getExpression().getType() instanceof JavaType.Array &&
                                                        !(castType instanceof JavaType.Array))) {
                                    return visited;
                                }
                                targetType = getParameterType(methodType, i, castType);
                                break;
                            }
                        }
                    }
                    // Not an argument, so the cast selects the receiver type (e.g. `((Bar) getChildBar()).getName()`).
                    // An argument keeps the declared parameter type, against which a raw cast can be load-bearing.
                    if (targetType == null && TypeUtils.isAssignableTo(castType, expressionType)) {
                        if (selectsMember(parentTreeCursor.getValue(), typeCast, castType, expressionType)) {
                            return visitedTypeCast;
                        }
                        targetType = castType;
                    }
                } else if (parentValue instanceof J.Return && Expression.unwrap(((J.Return) parentValue).getExpression()) == typeCast) {
                    parent = parent.dropParentUntil(is -> is instanceof J.Lambda ||
                                                          is instanceof J.MethodDeclaration ||
                                                          is instanceof J.ClassDeclaration ||
                                                          is instanceof JavaSourceFile);
                    if (parent.getValue() instanceof J.MethodDeclaration && ((J.MethodDeclaration) parent.getValue()).getMethodType() != null) {
                        JavaType.Method methodType = ((J.MethodDeclaration) parent.getValue()).getMethodType();
                        targetType = methodType.getReturnType();
                    }
                }

                if (targetType == null) {
                    return visitedTypeCast;
                }
                if ((targetType instanceof JavaType.Primitive || castType instanceof JavaType.Primitive) && castType != expressionType) {
                    return visitedTypeCast;
                }
                J castExpression = typeCast.getExpression();
                while (castExpression instanceof J.Parentheses || castExpression instanceof J.ControlParentheses) {
                    castExpression = castExpression instanceof J.Parentheses ?
                            ((J.Parentheses<?>) castExpression).getTree() :
                            ((J.ControlParentheses<?>) castExpression).getTree();
                }
                if (castExpression instanceof J.Lambda || castExpression instanceof J.MemberReference) {
                    // Not currently supported, this will be more accurate with dataflow analysis.
                    // The cast supplies the target type for the lambda or method reference; removing it
                    // can break compilation, e.g. when assigned to a `var` local.
                    return visitedTypeCast;
                }

                if (mayFail(castType, expressionType)) {
                    return visitedTypeCast;
                }

                // Special case: if this cast is in a generic method call that's part of a method chain,
                // the cast might be necessary to control generic type inference
                if (parentValue instanceof J.MethodInvocation &&
                        TypeUtils.isAssignableTo(castType, expressionType) &&
                        !TypeUtils.isOfType(castType, expressionType)) {
                    // Check if the method returns a generic type
                    JavaType.Method methodType = ((J.MethodInvocation) parentValue).getMethodType();
                    if (methodType != null && methodType.getReturnType() instanceof JavaType.Parameterized) {
                        // This cast is widening the type (e.g., BarImpl to Bar) in a generic context
                        // which might affect how the generic type is inferred in method chains
                        // Keep the cast to be safe
                        return visitedTypeCast;
                    }
                }

                // A cast inside a lambda body may pin the inferred return type of a generic method call
                // so outer inference (e.g. Optional.map -> ifPresent) doesn't lose it to the type bound.
                if (parentValue instanceof J.Lambda && returnsDeclaredTypeParameter(typeCast.getExpression())) {
                    return visitedTypeCast;
                }

                if (!(targetType instanceof JavaType.Array) && TypeUtils.isOfClassType(targetType, "java.lang.Object") ||
                    TypeUtils.isOfType(targetType, expressionType) ||
                    TypeUtils.isAssignableTo(targetType, expressionType)) {
                    JavaType.FullyQualified fullyQualified = TypeUtils.asFullyQualified(castType);
                    if (fullyQualified != null) {
                        maybeRemoveImport(fullyQualified.getFullyQualifiedName());
                    }
                    Cursor directParent = getCursor().getParent();
                    if (directParent != null && directParent.getParent() != null && directParent.getParent().getValue() instanceof J.Parentheses) {
                        directParent.getParent().putMessage(REMOVE_UNNECESSARY_PARENTHESES, true);
                    }
                    return visitedTypeCast.getExpression().withPrefix(visitedTypeCast.getPrefix());
                }
                return visitedTypeCast;
            }

            @Override
            public <T extends J> J visitParentheses(J.Parentheses<T> parens, ExecutionContext ctx) {
                J.Parentheses<T> parentheses = (J.Parentheses<T>) super.visitParentheses(parens, ctx);
                if (getCursor().getMessage(REMOVE_UNNECESSARY_PARENTHESES, false)) {
                    return parentheses.getTree().withPrefix(parentheses.getPrefix());
                }
                return parentheses;
            }

            private boolean isReceiver(J parent, J.TypeCast typeCast) {
                Expression receiver = parent instanceof J.MethodInvocation ? ((J.MethodInvocation) parent).getSelect() :
                        parent instanceof J.FieldAccess ? ((J.FieldAccess) parent).getTarget() :
                                parent instanceof J.MemberReference ? ((J.MemberReference) parent).getContaining() : null;
                return receiver != null && receiver.unwrap() == typeCast;
            }

            /// Signature-polymorphic methods (JLS 15.12.3) take their return type from the enclosing cast, so removing it breaks compilation.
            private boolean isSignaturePolymorphic(Expression expression) {
                Expression expr = expression.unwrap();
                if (!(expr instanceof J.MethodInvocation)) {
                    return false;
                }
                JavaType.Method methodType = ((J.MethodInvocation) expr).getMethodType();
                return methodType != null &&
                        (TypeUtils.isOfClassType(methodType.getDeclaringType(), "java.lang.invoke.MethodHandle") ||
                                TypeUtils.isOfClassType(methodType.getDeclaringType(), "java.lang.invoke.VarHandle"));
            }

            /// Whether some other method visible at the call site accepts `null` at the same argument
            /// position with a different type, which is what the cast is there to disambiguate.
            private boolean selectsOverload(MethodCall call, JavaType.Method methodType, J.TypeCast typeCast) {
                int index = -1;
                List<Expression> arguments = call.getArguments();
                for (int i = 0; i < arguments.size(); i++) {
                    if (arguments.get(i) == typeCast) {
                        index = i;
                        break;
                    }
                }
                if (index < 0 || index >= methodType.getParameterTypes().size()) {
                    return false;
                }
                // Resolution starts at the type named at the call site, not at the declaring type: an
                // anonymous class delegates to its supertype's constructors, and a subtype can declare
                // overloads of a method it inherits.
                JavaType.FullyQualified searchFrom = null;
                if (call instanceof J.MethodInvocation && ((J.MethodInvocation) call).getSelect() != null) {
                    searchFrom = TypeUtils.asFullyQualified(((J.MethodInvocation) call).getSelect().getType());
                }
                return declaresCompetingOverload(searchFrom == null ? declaringType(call, methodType) : searchFrom,
                        methodType, index, new HashSet<>());
            }

            private boolean declaresCompetingOverload(JavaType.@Nullable FullyQualified type, JavaType.Method methodType,
                                                      int index, Set<String> seen) {
                if (type == null || !seen.add(type.getFullyQualifiedName())) {
                    return false;
                }
                JavaType parameterType = methodType.getParameterTypes().get(index);
                for (JavaType.Method candidate : type.getMethods()) {
                    if (candidate.getName().equals(methodType.getName()) &&
                            candidate.getParameterTypes().size() == methodType.getParameterTypes().size()) {
                        JavaType candidateType = candidate.getParameterTypes().get(index);
                        // A primitive parameter is not a candidate for `null`; an identical one is an override.
                        if (!(candidateType instanceof JavaType.Primitive) && !TypeUtils.isOfType(candidateType, parameterType)) {
                            return true;
                        }
                    }
                }
                if (methodType.isConstructor()) {
                    return false;
                }
                if (declaresCompetingOverload(type.getSupertype(), methodType, index, seen)) {
                    return true;
                }
                for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
                    if (declaresCompetingOverload(anInterface, methodType, index, seen)) {
                        return true;
                    }
                }
                return false;
            }

            /// Whether the cast picks the field or method: a type below the cast type declares one with the same name
            /// that `((A) b).f` skips and `b.f` finds. A plain override is the same method either way.
            private boolean selectsMember(Object parent, J.TypeCast typeCast, JavaType castType, @Nullable JavaType type) {
                JavaType.FullyQualified castClass = TypeUtils.asFullyQualified(castType);
                if (castClass == null) {
                    return false;
                }
                if (parent instanceof J.FieldAccess) {
                    String name = ((J.FieldAccess) parent).getSimpleName();
                    return anyBelow(type, castClass, t -> t.getMembers().stream().anyMatch(v -> v.getName().equals(name)));
                }
                if (parent instanceof J.MethodInvocation && ((J.MethodInvocation) parent).getSelect() != null &&
                        ((J.MethodInvocation) parent).getSelect().unwrap() == typeCast) {
                    JavaType.Method called = ((J.MethodInvocation) parent).getMethodType();
                    return called == null || anyBelow(type, castClass, t -> t.getMethods().stream()
                            .anyMatch(m -> m.getName().equals(called.getName()) && !isPlainOverride(m, called)));
                }
                return false;
            }

            private boolean isPlainOverride(JavaType.Method method, JavaType.Method overridden) {
                if (method.hasFlags(Flag.Static) || method.hasFlags(Flag.Private) || overridden.hasFlags(Flag.Private) ||
                        method.getParameterTypes().size() != overridden.getParameterTypes().size() ||
                        !TypeUtils.isOfType(method.getReturnType(), overridden.getReturnType())) {
                    return false;
                }
                for (int i = 0; i < method.getParameterTypes().size(); i++) {
                    if (!TypeUtils.isOfType(method.getParameterTypes().get(i), overridden.getParameterTypes().get(i))) {
                        return false;
                    }
                }
                return true;
            }

            private boolean anyBelow(@Nullable JavaType type, JavaType.FullyQualified top, Predicate<JavaType.FullyQualified> test) {
                if (type instanceof JavaType.GenericTypeVariable) {
                    return ((JavaType.GenericTypeVariable) type).getBounds().stream().anyMatch(b -> anyBelow(b, top, test));
                }
                JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
                if (fq == null || fq.getFullyQualifiedName().equals(top.getFullyQualifiedName())) {
                    return false;
                }
                return test.test(fq) || anyBelow(fq.getSupertype(), top, test) ||
                       fq.getInterfaces().stream().anyMatch(i -> anyBelow(i, top, test));
            }

            private boolean returnsDeclaredTypeParameter(Expression expression) {
                if (!(expression instanceof J.MethodInvocation)) {
                    return false;
                }
                JavaType.Method invokedMethod = ((J.MethodInvocation) expression).getMethodType();
                if (invokedMethod == null || invokedMethod.getDeclaringType() == null) {
                    return false;
                }
                boolean found = false;
                for (JavaType.Method declared : invokedMethod.getDeclaringType().getMethods()) {
                    if (declared.getName().equals(invokedMethod.getName()) &&
                            declared.getParameterTypes().size() == invokedMethod.getParameterTypes().size()) {
                        found = true;
                        if (declared.getReturnType() instanceof JavaType.GenericTypeVariable &&
                                declared.getDeclaredFormalTypeNames().contains(
                                        ((JavaType.GenericTypeVariable) declared.getReturnType()).getName())) {
                            return true;
                        }
                    }
                }
                // Without its declaration, the method may well be generic
                return !found;
            }

            private JavaType getParameterType(JavaType.Method method, int arg, JavaType argType) {
                List<JavaType> parameterTypes = method.getParameterTypes();
                int last = parameterTypes.size() - 1;
                JavaType type = parameterTypes.get(Math.min(arg, last));
                boolean varargsElement = arg > last || arg == last && !(argType instanceof JavaType.Array);
                return varargsElement && type instanceof JavaType.Array ? ((JavaType.Array) type).getElemType() : type;
            }
        });
    }

    private static boolean isConditionalOperand(J.Ternary ternary, J.TypeCast typeCast) {
        return ternary.getTruePart().unwrap() == typeCast || ternary.getFalsePart().unwrap() == typeCast;
    }

    private static boolean isPrimitiveOrBoxed(@Nullable JavaType type) {
        if (type instanceof JavaType.Primitive) {
            return type != JavaType.Primitive.String && type != JavaType.Primitive.Null;
        }
        JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
        return fq != null && BOXED_TYPES.contains(fq.getFullyQualifiedName());
    }

    /// A dependency's types can lack their methods in a serialized LST. A method that isn't listed may have overloads.
    private static boolean hasMethodOverloading(MethodCall call) {
        JavaType.Method methodType = call.getMethodType();
        if (methodType == null) {
            return true;
        }
        int overloads = 0;
        for (JavaType.Method method : declaringType(call, methodType).getMethods()) {
            if (method.getName().equals(methodType.getName()) &&
                method.getParameterTypes().size() == methodType.getParameterTypes().size()) {
                overloads++;
            }
        }
        return overloads != 1;
    }

    /// An anonymous class doesn't list its constructor, which delegates to one of the type it extends.
    private static JavaType.FullyQualified declaringType(MethodCall call, JavaType.Method methodType) {
        if (call instanceof J.NewClass && ((J.NewClass) call).getClazz() != null) {
            JavaType.FullyQualified type = TypeUtils.asFullyQualified(((J.NewClass) call).getClazz().getType());
            if (type != null) {
                return type;
            }
        }
        return methodType.getDeclaringType();
    }
}
