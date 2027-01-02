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
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.cleanup.UnnecessaryParenthesesVisitor;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.java.JavaFileChecker;
import org.openrewrite.staticanalysis.table.AnonymousFunctionalInterfaceImplementations;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static java.util.Objects.requireNonNull;

public class UseLambdaForFunctionalInterface extends Recipe {
    @Getter
    final String displayName = "Use lambda expressions instead of anonymous classes";

    @Getter
    final String description = "Instead of anonymous class declarations, use a lambda where possible. Using lambdas to replace " +
            "anonymous classes can lead to more expressive and maintainable code, improve code readability, reduce " +
            "code duplication, and achieve better performance in some cases.";

    @Getter
    final Set<String> tags = new LinkedHashSet<>(asList("RSPEC-S1604", "RSPEC-S9357"));

    transient AnonymousFunctionalInterfaceImplementations report = new AnonymousFunctionalInterfaceImplementations(this);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        TreeVisitor<?, ExecutionContext> convert = Repeat.repeatUntilStable(new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                // Don't convert anonymous classes to lambdas when located in an enum class, to avoid `Accessing static field from enum constructor is not allowed` errors.
                if (classDecl.getKind() == J.ClassDeclaration.Kind.Type.Enum) {
                    return classDecl;
                }
                return super.visitClassDeclaration(classDecl, ctx);
            }

            @Override
            public J visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                // `var` borrows its type from the right-hand side, but a lambda is a poly expression that
                // needs an explicit target type (JLS 14.4.1, 15.27.1). If we are about to convert the
                // initializer to a lambda, replace `var` with the anonymous class's interface type.
                TypeTree replacementType = null;
                TypeTree typeExpression = multiVariable.getTypeExpression();
                if (typeExpression != null && typeExpression.getMarkers().findFirst(JavaVarKeyword.class).isPresent() &&
                    multiVariable.getVariables().size() == 1 &&
                    multiVariable.getVariables().get(0).getInitializer() instanceof J.NewClass) {
                    J.NewClass nc = (J.NewClass) multiVariable.getVariables().get(0).getInitializer();
                    if (nc.getClazz() != null) {
                        replacementType = nc.getClazz();
                    }
                }
                J.VariableDeclarations result = (J.VariableDeclarations) super.visitVariableDeclarations(multiVariable, ctx);
                if (result.getVariables().isEmpty()) {
                    return result;
                }
                Expression newInitializer = result.getVariables().get(0).getInitializer();
                if (replacementType != null && newInitializer instanceof J.Lambda) {
                    TypeTree resolved = resolveDiamond(replacementType, (J.Lambda) newInitializer);
                    return result.withTypeExpression(resolved.withPrefix(typeExpression.getPrefix()));
                }
                return result;
            }

            @Override
            public J visitNewClass(J.NewClass newClass, ExecutionContext ctx) {
                // Check if this anonymous class should be converted to a lambda.
                // We must determine this BEFORE calling super.visitNewClass() to avoid
                // cursor invalidation issues when nested anonymous classes are transformed.
                // See https://github.com/openrewrite/rewrite/issues/1828
                if (shouldConvertToLambda(newClass)) {
                    return convertToLambda(newClass, ctx);
                }
                return super.visitNewClass(newClass, ctx);
            }

            private boolean shouldConvertToLambda(J.NewClass n) {
                return samMethod(n) != null && conversionBlocker(n, getCursor()) == null;
            }

            private J convertToLambda(J.NewClass n, ExecutionContext ctx) {
                JavaType.FullyQualified type = TypeUtils.asFullyQualified(n.getClazz().getType());
                JavaType.FullyQualified anonymousClass = TypeUtils.asFullyQualified(n.getType());
                JavaType.FullyQualified typedInterface = anonymousClass.getInterfaces().stream()
                        .filter(i -> i.getFullyQualifiedName().equals(type.getFullyQualifiedName()))
                        .findFirst()
                        .orElse(null);
                J.MethodDeclaration methodDeclaration = (J.MethodDeclaration) n.getBody().getStatements().get(0);

                // The variables the anonymous class's method owned belong to the lambda's owner instead.
                JavaType.Method anonymousMethod = requireNonNull(methodDeclaration.getMethodType());
                JavaType.Method owner = lambdaOwner(getCursor());
                Map<JavaType.Variable, JavaType.Variable> reowned = new IdentityHashMap<>();
                JavaIsoVisitor<Integer> reown = new JavaIsoVisitor<Integer>() {
                    @Override
                    public J.Identifier visitIdentifier(J.Identifier identifier, Integer p) {
                        return identifier.withFieldType(reown(identifier.getFieldType()));
                    }

                    @Override
                    public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, Integer p) {
                        J.VariableDeclarations.NamedVariable v = super.visitVariable(variable, p);
                        return v.withVariableType(reown(v.getVariableType()));
                    }

                    private JavaType.@Nullable Variable reown(JavaType.@Nullable Variable variable) {
                        return owner == null || variable == null || !anonymousMethod.equals(variable.getOwner()) ?
                                variable : reowned.computeIfAbsent(variable, v -> v.withOwner(owner));
                    }
                };

                List<JRightPadded<J>> parameters = new ArrayList<>();
                for (Statement parameter : methodDeclaration.getParameters()) {
                    if (parameter instanceof J.VariableDeclarations) {
                        J.VariableDeclarations declaration = (J.VariableDeclarations) parameter;
                        J.VariableDeclarations.NamedVariable variable = declaration.getVariables().get(0);
                        parameter = declaration.withPrefix(Space.EMPTY)
                                .withLeadingAnnotations(emptyList())
                                .withModifiers(emptyList())
                                .withTypeExpression(null)
                                .withVarargs(null)
                                .withVariables(singletonList(variable.withPrefix(Space.EMPTY)
                                        .withName(variable.getName().withPrefix(Space.EMPTY))
                                        .withDimensionsAfterName(emptyList())));
                    }
                    parameters.add(JRightPadded.build(reown.visitNonNull(parameter.withPrefix(Space.EMPTY), 0)));
                }

                // The body goes in only after the parentheses visitor has run, so that it drops the parentheses
                // around a single parameter without touching any in the body.
                J.Lambda lambda = new J.Lambda(Tree.randomId(), n.getPrefix(), Markers.EMPTY,
                        new J.Lambda.Parameters(Tree.randomId(), Space.EMPTY, Markers.EMPTY, true, parameters),
                        Space.format(" "), new J.Empty(Tree.randomId(), Space.EMPTY, Markers.EMPTY), typedInterface);
                lambda = (J.Lambda) new UnnecessaryParenthesesVisitor<>()
                        .visitNonNull(lambda, ctx, getCursor().getParentOrThrow());

                lambda = lambda.withBody(reown.visitNonNull(requireNonNull(methodDeclaration.getBody()), 0)
                        .withPrefix(Space.format(" ")));

                lambda = (J.Lambda) new LambdaBlockToExpression().getVisitor().visitNonNull(lambda, ctx, getCursor().getParentOrThrow());
                ReferencedImports.namesReferencedBy(n).forEach(this::maybeRemoveImport);

                return autoFormat(maybeAddCast(lambda, n), ctx);
            }

            private J maybeAddCast(J.Lambda lambda, J.NewClass original) {
                J parent = getCursor().getParentTreeCursor().getValue();

                if (parent instanceof MethodCall) {
                    MethodCall method = (MethodCall) parent;
                    List<Expression> arguments = method.getArguments();
                    for (int i = 0; i < arguments.size(); i++) {
                        Expression argument = arguments.get(i);
                        if (argument == original && methodArgumentRequiresCast(lambda, method, i) &&
                            original.getClazz() != null) {
                            // The diamond operator is valid after `new` (JLS 15.9) but not in a cast (JLS 15.16),
                            // so rebuild the type with the resolved interface's type arguments.
                            TypeTree castType = resolveDiamond(original.getClazz(), lambda);
                            return new J.TypeCast(
                                    Tree.randomId(),
                                    lambda.getPrefix(),
                                    Markers.EMPTY,
                                    new J.ControlParentheses<>(
                                            Tree.randomId(),
                                            Space.EMPTY,
                                            Markers.EMPTY,
                                            JRightPadded.build(castType)
                                    ),
                                    lambda.withPrefix(Space.format(" "))
                            );
                        }
                    }
                }

                return lambda;
            }

            private TypeTree resolveDiamond(TypeTree type, J.Lambda lambda) {
                if (!(type instanceof J.ParameterizedType) || !hasDiamond((J.ParameterizedType) type)) {
                    return type;
                }
                J.ParameterizedType pt = (J.ParameterizedType) type;
                JavaType lambdaType = lambda.getType();
                JContainer<Expression> resolved = lambdaType instanceof JavaType.Parameterized ?
                        buildTypeParameters(((JavaType.Parameterized) lambdaType).getTypeParameters()) :
                        null;
                return resolved != null ? pt.withTypeParameters(resolved.getElements()) : (TypeTree) pt.getClazz();
            }

            private boolean hasDiamond(J.ParameterizedType pt) {
                List<Expression> typeParams = pt.getTypeParameters();
                return typeParams != null && typeParams.size() == 1 && typeParams.get(0) instanceof J.Empty;
            }

            private @Nullable JContainer<Expression> buildTypeParameters(@Nullable List<JavaType> typeParameters) {
                if (typeParameters == null || typeParameters.isEmpty()) {
                    return null;
                }
                List<JRightPadded<Expression>> expressions = new ArrayList<>(typeParameters.size());
                for (JavaType t : typeParameters) {
                    TypeTree tree = buildTypeTree(t);
                    if (tree == null) {
                        return null;
                    }
                    expressions.add(JRightPadded.build((Expression) tree));
                }
                return JContainer.build(Space.EMPTY, expressions, Markers.EMPTY);
            }

            private @Nullable TypeTree buildTypeTree(@Nullable JavaType type) {
                JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
                if (fq == null) {
                    return null;
                }
                List<JavaType> fqTypeParameters = fq.getTypeParameters();
                J.Identifier identifier = new J.Identifier(Tree.randomId(), Space.EMPTY, Markers.EMPTY,
                        emptyList(), fq.getClassName(),
                        type instanceof JavaType.Parameterized ? ((JavaType.Parameterized) type).getType() : type, null);
                if (fqTypeParameters.isEmpty()) {
                    maybeAddImport(fq);
                    return identifier;
                }
                JContainer<Expression> typeParameters = buildTypeParameters(fqTypeParameters);
                if (typeParameters == null) {
                    return null;
                }
                maybeAddImport(fq);
                return new J.ParameterizedType(Tree.randomId(), Space.EMPTY, Markers.EMPTY, identifier, typeParameters,
                        new JavaType.Parameterized(null, fq, fqTypeParameters));
            }

            private boolean methodArgumentRequiresCast(J.Lambda lambda, MethodCall method, int argumentIndex) {
                JavaType.FullyQualified lambdaType = TypeUtils.asFullyQualified(lambda.getType());
                if (lambdaType == null) {
                    return false;
                }
                String lambdaFqn = lambdaType.getFullyQualifiedName();

                JavaType.Method methodType = method.getMethodType();
                if (methodType == null) {
                    return false;
                }
                JavaType parameterType = parameterTypeAt(methodType, argumentIndex);
                if (parameterType == null) {
                    return false;
                }
                if (!TypeUtils.isOfClassType(parameterType, lambdaFqn)) {
                    return true;
                }

                // look for ambiguous methods
                int count = 0;
                for (JavaType.Method maybeAmbiguous : methodType.getDeclaringType().getMethods()) {
                    if (methodType.getName().equals(maybeAmbiguous.getName()) &&
                        methodType.getParameterTypes().size() == maybeAmbiguous.getParameterTypes().size()) {
                        if (areMethodsAmbiguous(
                                functionalMethodOf(parameterType),
                                functionalMethodOf(parameterTypeAt(maybeAmbiguous, argumentIndex)))) {
                            count++;
                        }
                    }
                }
                if (count >= 2) {
                    return true;
                }

                return hasGenerics(lambda);
            }

            // An overload may take an interface that inherits its abstract method, as `UnaryOperator` does
            private JavaType.@Nullable Method functionalMethodOf(@Nullable JavaType type) {
                JavaType.FullyQualified fullyQualified = TypeUtils.asFullyQualified(type);
                return fullyQualified == null ? null : functionalInterfaceMethod(fullyQualified);
            }

            private @Nullable JavaType parameterTypeAt(JavaType.Method methodType, int argumentIndex) {
                List<JavaType> parameterTypes = methodType.getParameterTypes();
                if (parameterTypes.isEmpty()) {
                    return null;
                }
                int index = Math.min(argumentIndex, parameterTypes.size() - 1);
                JavaType parameterType = parameterTypes.get(index);
                if (index == parameterTypes.size() - 1) {
                    JavaType.Array array = TypeUtils.asArray(parameterType);
                    if (array != null) {
                        return array.getElemType();
                    }
                }
                return parameterType;
            }

            private boolean areMethodsAmbiguous(JavaType.@Nullable Method m1, JavaType.@Nullable Method m2) {
                if (m1 == null || m2 == null || m1.getParameterTypes().size() != m2.getParameterTypes().size()) {
                    return false;
                }
                if (m1 == m2) {
                    return true;
                }
                for (int i = 0; i < m1.getParameterTypes().size(); i++) {
                    JavaType m1i = m1.getParameterTypes().get(i);
                    JavaType m2i = m2.getParameterTypes().get(i);
                    if (!TypeUtils.isAssignableTo(m1i, m2i) &&
                        !TypeUtils.isAssignableTo(m2i, m1i)) {
                        return false;
                    }
                }
                return true;
            }
        });

        return Preconditions.check(new JavaFileChecker<>(), new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                new ReportVisitor().visit(tree, ctx);
                return convert.visit(tree, ctx);
            }
        });
    }

    /**
     * Records every anonymous functional interface implementation, including the ones the recipe cannot
     * rewrite — those are the sites a reader has to convert by hand, so they belong in the inventory.
     */
    private class ReportVisitor extends JavaIsoVisitor<ExecutionContext> {
        @Override
        public J.NewClass visitNewClass(J.NewClass newClass, ExecutionContext ctx) {
            if (newClass.getBody() != null && newClass.getClazz() != null) {
                JavaType.FullyQualified type = TypeUtils.asFullyQualified(newClass.getClazz().getType());
                JavaType.Method sam = samMethod(newClass);
                if (sam != null) {
                    String blocker = conversionBlocker(newClass, getCursor());
                    insertRow(ctx, type.getFullyQualifiedName(), sam.getName(),
                            blocker == null, blocker == null ? "" : blocker);
                } else {
                    String undecidable = undecidableReason(type);
                    if (undecidable != null) {
                        insertRow(ctx,
                                type == null ? newClass.getClazz().printTrimmed(getCursor()) : type.getFullyQualifiedName(),
                                "", false, undecidable);
                    }
                }
            }
            return super.visitNewClass(newClass, ctx);
        }

        private void insertRow(ExecutionContext ctx, String functionalInterface, String method,
                               boolean convertible, String reason) {
            JavaSourceFile sourceFile = getCursor().firstEnclosing(JavaSourceFile.class);
            J.ClassDeclaration enclosing = getCursor().firstEnclosing(J.ClassDeclaration.class);
            report.insertRow(ctx, new AnonymousFunctionalInterfaceImplementations.Row(
                    sourceFile == null ? "" : sourceFile.getSourcePath().toString(),
                    enclosing == null || enclosing.getType() == null ? "" :
                            enclosing.getType().getFullyQualifiedName(),
                    functionalInterface,
                    method,
                    convertible,
                    reason));
        }
    }

    /**
     * The single abstract method of the interface this anonymous class implements, or {@code null} when the
     * class is not an anonymous implementation of a functional interface at all.
     */
    private static JavaType.@Nullable Method samMethod(J.NewClass n) {
        if (n.getBody() == null || n.getClazz() == null) {
            return null;
        }
        JavaType.FullyQualified type = TypeUtils.asFullyQualified(n.getClazz().getType());
        if (type == null || type.getKind() != JavaType.Class.Kind.Interface) {
            return null;
        }
        return functionalInterfaceMethod(type);
    }

    /**
     * Why an anonymous class could neither be confirmed nor ruled out as a functional interface
     * implementation, or {@code null} when it is genuinely out of scope — extending a class, or
     * implementing an interface with several abstract methods. Sites that are merely undecidable are
     * recorded as unconvertible carrying this reason, so that a reader can tell "the recipe is blind
     * here" apart from "there was nothing to convert".
     */
    private static @Nullable String undecidableReason(JavaType.@Nullable FullyQualified type) {
        if (type == null) {
            return "the supertype has no type attribution";
        }
        if (type.getKind() != JavaType.Class.Kind.Interface) {
            return null;
        }
        Map<String, JavaType.Method> abstractMethods = new LinkedHashMap<>();
        collectAbstractMethods(type, abstractMethods, new HashSet<>());
        // Either a genuine marker interface or, far more often, an interface whose methods were not
        // carried into the LST — indistinguishable from here, so say what was actually observed.
        return abstractMethods.isEmpty() ?
                "the interface has no abstract methods recorded in its type attribution" : null;
    }

    /**
     * The abstract method that makes this interface functional, or {@code null} when it is not one.
     * <p>
     * Unlike {@link #getSamCompatible}, which only looks at methods the interface declares itself, this
     * follows JLS 9.8: abstract methods inherited from superinterfaces count, and ones that redeclare a
     * public {@code Object} method do not. That difference is what makes {@code Comparator} — which
     * declares both {@code compare} and {@code equals} — recognisable as a functional interface.
     */
    static JavaType.@Nullable Method functionalInterfaceMethod(JavaType.FullyQualified type) {
        Map<String, JavaType.Method> abstractMethods = new LinkedHashMap<>();
        collectAbstractMethods(type, abstractMethods, new HashSet<>());
        return abstractMethods.size() == 1 ? abstractMethods.values().iterator().next() : null;
    }

    /**
     * Sources of type information disagree about how they flag a default method: parsed sources mark it
     * both {@link Flag#Abstract} and {@link Flag#Default}, while sources derived from bytecode — where
     * {@code default} is not an access flag — mark it with neither. Both conventions do mark genuinely abstract
     * methods {@link Flag#Abstract}, so require that positive signal rather than inferring abstractness
     * from the absence of {@link Flag#Default}: an interface whose methods are all {@code default} is not
     * functional, and a lambda in its place does not compile.
     */
    private static boolean isConcrete(JavaType.Method method) {
        return !method.hasFlags(Flag.Abstract) || method.hasFlags(Flag.Default) ||
                method.hasFlags(Flag.Static) || method.hasFlags(Flag.Private);
    }

    private static void collectAbstractMethods(JavaType.FullyQualified type,
                                               Map<String, JavaType.Method> abstractMethods,
                                               Set<String> visited) {
        if (!visited.add(type.getFullyQualifiedName())) {
            return;
        }
        for (JavaType.Method method : type.getMethods()) {
            if (isConcrete(method) || overridesObjectMethod(method)) {
                continue;
            }
            // Keyed by name and arity so a subinterface redeclaring an inherited method counts once.
            abstractMethods.putIfAbsent(method.getName() + '/' + method.getParameterTypes().size(), method);
        }
        for (JavaType.FullyQualified superInterface : type.getInterfaces()) {
            collectAbstractMethods(superInterface, abstractMethods, visited);
        }
    }

    // JLS 9.8: an abstract method matching a public method of Object does not count toward SAM-ness.
    private static boolean overridesObjectMethod(JavaType.Method method) {
        int arity = method.getParameterTypes().size();
        return arity == 0 && ("hashCode".equals(method.getName()) || "toString".equals(method.getName())) ||
               arity == 1 && "equals".equals(method.getName());
    }

    /**
     * Why this anonymous class cannot be rewritten to a lambda, or {@code null} when it can. Only call this
     * for a site {@link #samMethod} has already accepted. Checks run in the order the conversion would hit
     * them, so the reason reported is the one that actually stopped it.
     */
    private static @Nullable String conversionBlocker(J.NewClass n, Cursor cursor) {
        J.Block body = requireNonNull(n.getBody());
        TypeTree clazz = requireNonNull(n.getClazz());

        if (enclosedByEnum(cursor)) {
            return "declared inside an enum";
        }
        if (body.getStatements().size() != 1 || !(body.getStatements().get(0) instanceof J.MethodDeclaration)) {
            return "declares more than the interface method";
        }
        JavaType.Method sam = getSamCompatible(TypeUtils.asFullyQualified(clazz.getType()));
        if (sam == null) {
            // Reporting recognises inherited SAMs and interfaces that also redeclare an `Object` method,
            // but the rewrite only handles a single abstract method declared on the interface itself.
            return "the abstract method is inherited or declared alongside an `Object` method";
        }
        if (usesKeyword(cursor, "this")) {
            return "references `this`";
        }
        if (usesKeyword(cursor, "super")) {
            return "references `super`";
        }
        if (usesOwnMember(cursor)) {
            return "uses a member of the anonymous class";
        }
        if (initializesFieldFromItself(cursor)) {
            return "initializes a field from itself";
        }
        if (readsFieldDeclaredLater(cursor)) {
            return "reads a field declared further down";
        }
        if (shadowsLocalVariable(cursor)) {
            return "shadows a local variable";
        }
        if (usedAsStatement(cursor)) {
            return "used as a statement";
        }
        if (usedAsObject(cursor)) {
            return "used as an `Object`";
        }
        if (fieldInitializerReferencingUninitializedField(cursor)) {
            return "initializes a field from an uninitialized field";
        }

        JavaType.FullyQualified type = TypeUtils.asFullyQualified(clazz.getType());
        JavaType.FullyQualified anonymousClass = TypeUtils.asFullyQualified(n.getType());
        if (anonymousClass == null || type == null ||
            anonymousClass.getInterfaces().stream()
                    .noneMatch(i -> i.getFullyQualifiedName().equals(type.getFullyQualifiedName()))) {
            return "missing type information";
        }

        J.MethodDeclaration methodDeclaration = (J.MethodDeclaration) body.getStatements().get(0);
        JavaType.Method declaredMethod = methodDeclaration.getMethodType();
        if (declaredMethod == null) {
            return "missing type information";
        }
        // A lambda can only implement the single abstract method; overriding a `default` method is not equivalent.
        if (!sam.getName().equals(declaredMethod.getName()) ||
            sam.getParameterTypes().size() != declaredMethod.getParameterTypes().size()) {
            return "overrides a `default` method rather than the abstract method";
        }
        if (methodDeclaration.getTypeParameters() != null && !methodDeclaration.getTypeParameters().isEmpty()) {
            return "the interface method declares type parameters";
        }
        return null;
    }

    /**
     * Conversion skips enum bodies entirely to avoid `Accessing static field from enum constructor is not
     * allowed`, so anything nested under an enum declaration is reported but never rewritten.
     */
    private static boolean enclosedByEnum(Cursor cursor) {
        for (Cursor c = cursor.getParent(); c != null; c = c.getParent()) {
            Object v = c.getValue();
            if (v instanceof J.ClassDeclaration &&
                ((J.ClassDeclaration) v).getKind() == J.ClassDeclaration.Kind.Type.Enum) {
                return true;
            }
        }
        return false;
    }

    private static boolean usesKeyword(Cursor cursor, String keyword) {
        J.NewClass n = cursor.getValue();
        AtomicBoolean hasThis = new AtomicBoolean(false);
        new JavaVisitor<Integer>() {
            @Override
            public J visitIdentifier(J.Identifier ident, Integer integer) {
                if (keyword.equals(ident.getSimpleName())) {
                    hasThis.set(true);
                }
                return super.visitIdentifier(ident, integer);
            }
        }.visit(n.getBody(), 0, cursor);
        return hasThis.get();
    }

    /**
     * Whether the method's body uses a name by itself that the anonymous class provides, declared or inherited.
     * In a lambda that name is not in scope, or reads something of the enclosing class.
     */
    private static boolean usesOwnMember(Cursor cursor) {
        J.NewClass n = cursor.getValue();
        return Scope.referencedWithin(methodBody(cursor))
                .anyMatch(binding -> binding.getScope().getTree().isScope(n));
    }

    /**
     * Whether the anonymous class sits in the initializer of a field that its method reads. A lambda anywhere in a
     * field's initializer may not name that field, unless another class body lies between them.
     */
    private static boolean initializesFieldFromItself(Cursor cursor) {
        Cursor initialized = cursor.getParentTreeCursor();
        while (initialized.getValue() instanceof Expression &&
               !(initialized.getValue() instanceof J.NewClass && initialized.<J.NewClass>getValue().getBody() != null)) {
            initialized = initialized.getParentTreeCursor();
        }
        if (!(initialized.getValue() instanceof J.VariableDeclarations.NamedVariable)) {
            return false;
        }
        Scope.Binding field = Scope.bindingOf(initialized, initialized.getValue())
                .filter(binding -> binding.getKind() == Scope.Kind.MEMBER)
                .orElse(null);
        return field != null && Scope.referencedWithin(methodBody(cursor)).anyMatch(field::equals);
    }

    /**
     * Whether the anonymous class sits in a field's initializer or an initializer block, and its method reads a field
     * by its simple name that the enclosing class declares further down. A lambda may not do that (JLS 8.3.3), unless
     * only one of the two is static.
     */
    private static boolean readsFieldDeclaredLater(Cursor cursor) {
        Cursor member = cursor;
        Cursor body = cursor.getParentTreeCursor();
        while (!(body.getValue() instanceof J.Block && (body.getParentTreeCursor().getValue() instanceof J.ClassDeclaration ||
                                                        body.getParentTreeCursor().getValue() instanceof J.NewClass))) {
            if (body.isRoot() || body.getValue() instanceof J.MethodDeclaration) {
                return false;
            }
            member = body;
            body = body.getParentTreeCursor();
        }
        J initializer = member.getValue();
        boolean fromStatic = initializer instanceof J.Block ? ((J.Block) initializer).isStatic() :
                initializer instanceof J.VariableDeclarations &&
                ((J.VariableDeclarations) initializer).hasModifier(J.Modifier.Type.Static);
        Set<Scope.Binding> later = new HashSet<>();
        boolean passed = false;
        for (Statement statement : body.<J.Block>getValue().getStatements()) {
            if (passed && statement instanceof J.VariableDeclarations &&
                ((J.VariableDeclarations) statement).hasModifier(J.Modifier.Type.Static) == fromStatic) {
                for (J.VariableDeclarations.NamedVariable field : ((J.VariableDeclarations) statement).getVariables()) {
                    Scope.bindingOf(new Cursor(new Cursor(body, statement), field), field).ifPresent(later::add);
                }
            }
            passed |= statement.isScope(initializer);
        }
        return !later.isEmpty() && Scope.referencedWithin(methodBody(cursor)).anyMatch(later::contains);
    }

    private static Cursor methodBody(Cursor anonymousClass) {
        J.NewClass n = anonymousClass.getValue();
        Cursor classBody = new Cursor(anonymousClass, requireNonNull(n.getBody()));
        J.MethodDeclaration method = (J.MethodDeclaration) n.getBody().getStatements().get(0);
        return new Cursor(new Cursor(classBody, method), requireNonNull(method.getBody()));
    }

    /**
     * The method javac attributes the variables of a lambda at this cursor to. A field initializer or an initializer
     * block runs in no declared method, so for those this builds the synthetic one the Java 25 parser records.
     */
    private static JavaType.@Nullable Method lambdaOwner(Cursor cursor) {
        Object child = cursor.getValue();
        for (Cursor c = cursor.getParentTreeCursor(); !c.isRoot(); child = c.getValue(), c = c.getParentTreeCursor()) {
            Object value = c.getValue();
            if (value instanceof J.MethodDeclaration) {
                return ((J.MethodDeclaration) value).getMethodType();
            }
            Object parent = c.getParentTreeCursor().getValue();
            if (value instanceof J.Block && (parent instanceof J.ClassDeclaration || parent instanceof J.NewClass)) {
                JavaType.FullyQualified declaringType = TypeUtils.asFullyQualified(parent instanceof J.ClassDeclaration ?
                        ((J.ClassDeclaration) parent).getType() : ((J.NewClass) parent).getType());
                if (child instanceof J.Block) {
                    return new JavaType.Method(null, 0, declaringType, "", JavaType.Primitive.Void,
                            emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList());
                }
                if (!(child instanceof J.VariableDeclarations)) {
                    return null;
                }
                return ((J.VariableDeclarations) child).hasModifier(J.Modifier.Type.Static) ||
                       parent instanceof J.ClassDeclaration && ((J.ClassDeclaration) parent).getKind() == J.ClassDeclaration.Kind.Type.Interface ?
                        new JavaType.Method(null, Flag.Private.getBitMask() | Flag.Static.getBitMask(), declaringType, "<clinit>",
                                JavaType.Primitive.Void, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()) :
                        new JavaType.Method(null, Flag.Private.getBitMask(), declaringType, "<constructor>",
                                declaringType, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList());
            }
        }
        return null;
    }

    /**
     * Whether the anonymous class is stored in or returned as an {@code Object}, which is no target type for a lambda.
     * An argument is not reported, since the conversion adds a cast to it.
     */
    private static boolean usedAsObject(Cursor cursor) {
        Cursor parent = cursor.getParentTreeCursor();
        while (parent.getValue() instanceof J.Parentheses || parent.getValue() instanceof J.Ternary) {
            parent = parent.getParentTreeCursor();
        }
        Object value = parent.getValue();
        JavaType target = null;
        if (value instanceof J.VariableDeclarations.NamedVariable) {
            target = ((J.VariableDeclarations.NamedVariable) value).getType();
        } else if (value instanceof J.Assignment) {
            target = ((J.Assignment) value).getVariable().getType();
        } else if (value instanceof J.NewArray) {
            JavaType.Array array = TypeUtils.asArray(((J.NewArray) value).getType());
            target = array == null ? null : array.getElemType();
        } else if (value instanceof J.Return) {
            Object method = parent.dropParentUntil(is -> is instanceof J.MethodDeclaration || is instanceof J.Lambda ||
                                                         is == Cursor.ROOT_VALUE).getValue();
            if (method instanceof J.MethodDeclaration && ((J.MethodDeclaration) method).getMethodType() != null) {
                target = ((J.MethodDeclaration) method).getMethodType().getReturnType();
            }
        }
        return TypeUtils.isObject(target);
    }

    private static boolean usedAsStatement(Cursor cursor) {
        Iterator<Object> path = cursor.getParentOrThrow().getPath();
        for (Object last = cursor.getValue(); path.hasNext(); ) {
            Object next = path.next();
            if (next instanceof J.Block) {
                return true;
            }
            if (next instanceof J && !(next instanceof J.MethodInvocation)) {
                return false;
            }
            if (next instanceof J.MethodInvocation) {
                for (Expression argument : ((J.MethodInvocation) next).getArguments()) {
                    if (argument == last) {
                        return false;
                    }
                }
            }

            if (next instanceof J) {
                last = next;
            }
        }
        return false;
    }

    private static boolean fieldInitializerReferencingUninitializedField(Cursor cursor) {
        J.NewClass n = cursor.getValue();
        Cursor parent = cursor.dropParentUntil(is -> is instanceof J.VariableDeclarations.NamedVariable || is instanceof SourceFile);
        Object parentValue = parent.getValue();
        if (!(parentValue instanceof J.VariableDeclarations.NamedVariable)) {
            return false;
        }

        J.VariableDeclarations.NamedVariable variable = cursor.firstEnclosing(J.VariableDeclarations.NamedVariable.class);
        if (variable == null || variable.getInitializer() == null) {
            return false;
        }

        parent = cursor.dropParentUntil(is -> is instanceof J.MethodDeclaration || is instanceof J.ClassDeclaration || is instanceof SourceFile);
        parentValue = parent.getValue();
        if (!(parentValue instanceof J.ClassDeclaration) || ((J.ClassDeclaration) parentValue).getType() == null) {
            return false;
        }

        JavaType.FullyQualified owner = ((J.ClassDeclaration) parentValue).getType();
        AtomicBoolean referencesUninitializedFinalField = new AtomicBoolean(false);
        new JavaIsoVisitor<Integer>() {
            @Override
            public J.Identifier visitIdentifier(J.Identifier ident, Integer integer) {
                if (referencesUninitializedFinalField.get()) {
                    return ident;
                }
                if (ident.getFieldType() != null && ident.getFieldType().hasFlags(Flag.Final) &&
                    !ident.getFieldType().hasFlags(Flag.HasInit) &&
                    TypeUtils.isOfType(owner, ident.getFieldType().getOwner())) {
                    referencesUninitializedFinalField.set(true);
                }
                return super.visitIdentifier(ident, integer);
            }
        }.visit(n.getBody(), 0, cursor);
        return referencesUninitializedFinalField.get();
    }

    /**
     * Whether a variable the anonymous class body declares has the name of a local in scope at the class, which a
     * lambda may not redeclare.
     */
    private static boolean shadowsLocalVariable(Cursor cursor) {
        J.NewClass n = cursor.getValue();
        Scope scope = Scope.at(cursor);
        return Scope.declaredWithin(new Cursor(cursor, n.getBody()))
                .filter(declared -> declared.getNamespace() == Scope.Namespace.VARIABLE)
                .anyMatch(declared -> scope.lookup(declared.getName()).filter(Scope.Binding::isLocal).isPresent());
    }

    private static boolean hasGenerics(J.Lambda lambda) {
        return new JavaVisitor<AtomicBoolean>() {
            @Override
            public J visitMethodInvocation(J.MethodInvocation method, AtomicBoolean atomicBoolean) {
                if (method.getMethodType() != null &&
                    method.getMethodType().getParameterTypes().stream()
                            .anyMatch(p -> p instanceof JavaType.Parameterized &&
                                           ((JavaType.Parameterized) p).getTypeParameters().stream().anyMatch(t -> t instanceof JavaType.GenericTypeVariable))
                ) {
                    atomicBoolean.set(true);
                }
                return super.visitMethodInvocation(method, atomicBoolean);
            }
        }.reduce(lambda.getBody(), new AtomicBoolean()).get();
    }

    private static JavaType.@Nullable Method getSamCompatible(@Nullable JavaType type) {
        JavaType.Method sam = null;
        JavaType.FullyQualified fullyQualified = TypeUtils.asFullyQualified(type);
        if (fullyQualified == null) {
            return null;
        }
        for (JavaType.Method method : fullyQualified.getMethods()) {
            if (isConcrete(method)) {
                continue;
            }
            if (sam != null) {
                return null;
            }
            sam = method;
        }
        return sam;
    }
}
