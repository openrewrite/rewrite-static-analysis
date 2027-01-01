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
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;

import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import static java.util.Collections.*;
import static java.util.Objects.requireNonNull;

import static org.openrewrite.Tree.randomId;

public class UseCollectionInterfaces extends ScanningRecipe<UseCollectionInterfaces.Accumulator> {

    @Getter
    final String displayName = "Use `Collection` interfaces";

    @Getter
    final String description = "Use `Deque`, `List`, `Map`, `ConcurrentMap`, `Queue`, " +
            "and `Set` instead of implemented collections. Replaces the return type " +
            "of public method declarations and the variable type public variable " +
            "declarations. Programming to an interface rather than a concrete " +
            "collection type decouples callers from a specific implementation, " +
            "making it easier to swap data structures later without breaking " +
            "dependent code. A declaration keeps its type when any of its uses, in any source file, " +
            "requires the implementation type.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1319");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(10);

    static final Map<String, String> rspecRulesReplaceTypeMap = new HashMap<>();

    static {
        rspecRulesReplaceTypeMap.put("java.util.ArrayDeque", "java.util.Deque");
        rspecRulesReplaceTypeMap.put("java.util.concurrent.ConcurrentLinkedDeque", "java.util.Deque");
        // List
        rspecRulesReplaceTypeMap.put("java.util.AbstractList", "java.util.List");
        rspecRulesReplaceTypeMap.put("java.util.AbstractSequentialList", "java.util.List");
        rspecRulesReplaceTypeMap.put("java.util.ArrayList", "java.util.List");
        rspecRulesReplaceTypeMap.put("java.util.concurrent.CopyOnWriteArrayList", "java.util.List");
        rspecRulesReplaceTypeMap.put("java.util.LinkedList", "java.util.List");
        rspecRulesReplaceTypeMap.put("java.util.Stack", "java.util.List");
        rspecRulesReplaceTypeMap.put("java.util.Vector", "java.util.List");
        // Map
        rspecRulesReplaceTypeMap.put("java.util.AbstractMap", "java.util.Map");
        rspecRulesReplaceTypeMap.put("java.util.EnumMap", "java.util.Map");
        rspecRulesReplaceTypeMap.put("java.util.HashMap", "java.util.Map");
        rspecRulesReplaceTypeMap.put("java.util.Hashtable", "java.util.Map");
        rspecRulesReplaceTypeMap.put("java.util.IdentityHashMap", "java.util.Map");
        rspecRulesReplaceTypeMap.put("java.util.LinkedHashMap", "java.util.Map");
        rspecRulesReplaceTypeMap.put("java.util.TreeMap", "java.util.Map");
        rspecRulesReplaceTypeMap.put("java.util.WeakHashMap", "java.util.Map");
        // ConcurrentMap
        rspecRulesReplaceTypeMap.put("java.util.concurrent.ConcurrentHashMap", "java.util.concurrent.ConcurrentMap");
        rspecRulesReplaceTypeMap.put("java.util.concurrent.ConcurrentSkipListMap", "java.util.concurrent.ConcurrentMap");
        // Queue
        rspecRulesReplaceTypeMap.put("java.util.AbstractQueue", "java.util.Queue");
        rspecRulesReplaceTypeMap.put("java.util.concurrent.ConcurrentLinkedQueue", "java.util.Queue");
        rspecRulesReplaceTypeMap.put("java.util.PriorityQueue", "java.util.Queue");
        // Set
        rspecRulesReplaceTypeMap.put("java.util.AbstractSet", "java.util.Set");
        rspecRulesReplaceTypeMap.put("java.util.HashSet", "java.util.Set");
        rspecRulesReplaceTypeMap.put("java.util.LinkedHashSet", "java.util.Set");
        rspecRulesReplaceTypeMap.put("java.util.TreeSet", "java.util.Set");
        rspecRulesReplaceTypeMap.put("java.util.concurrent.CopyOnWriteArraySet", "java.util.Set");
    }

    public static class Accumulator {
        final Set<Path> widenableFiles = new HashSet<>();
        final Set<String> candidates = new HashSet<>();
        final Set<String> unsafe = new HashSet<>(singleton(UNKNOWN_DECLARATION));
        // A declaration is only widened when each of its dependencies is widened too
        final Map<String, Set<String>> dependencies = new HashMap<>();

        // Fields (`#name`) and methods (`.name`) used where type information is missing, declared by any class
        final Set<String> unresolvedMembers = new HashSet<>();

        private @Nullable Set<String> widened;

        Set<String> widened() {
            if (widened == null) {
                widened = computeWidened();
            }
            return widened;
        }

        private Set<String> computeWidened() {
            Set<String> excluded = new HashSet<>(unsafe);
            for (String candidate : candidates) {
                // Methods are keyed `type.method/arity` and their variables `type.method/arity#variable`
                int arity = candidate.indexOf('/');
                int variable = candidate.lastIndexOf('#');
                String member = arity < 0 ? candidate.substring(Math.max(variable, 0)) :
                        variable < 0 ? candidate.substring(candidate.lastIndexOf('.', arity), arity) : null;
                if (unresolvedMembers.contains(member)) {
                    excluded.add(candidate);
                }
            }
            boolean changed = true;
            while (changed) {
                changed = false;
                for (Map.Entry<String, Set<String>> dependency : dependencies.entrySet()) {
                    if (!excluded.contains(dependency.getKey()) &&
                        dependency.getValue().stream().anyMatch(target -> excluded.contains(target) || !candidates.contains(target))) {
                        excluded.add(dependency.getKey());
                        changed = true;
                    }
                }
            }
            Set<String> widened = new HashSet<>(candidates);
            widened.removeAll(excluded);
            return widened;
        }
    }

    @Override
    public Accumulator getInitialValue(ExecutionContext ctx) {
        return new Accumulator();
    }

    private static boolean isWidenable(Tree tree) {
        // The analysis follows Java's typing rules, so other languages only contribute uses
        return tree instanceof J.CompilationUnit &&
               !new InterfaceIncompatibleMethodDetector().reduce(tree, new AtomicBoolean(false)).get();
    }

    // `List` is ambiguous when `java.util.*` and another package that may declare one are both imported on demand
    private static boolean hasAmbiguousStarImports(J.CompilationUnit cu) {
        boolean javaUtil = false;
        boolean other = false;
        for (J.Import anImport : cu.getImports()) {
            if (!anImport.isStatic() && "*".equals(anImport.getQualid().getSimpleName())) {
                String packageName = anImport.getPackageName();
                if ("java.util".equals(packageName) || "java.util.concurrent".equals(packageName)) {
                    javaUtil = true;
                } else if ("java.awt".equals(packageName) || !(packageName.startsWith("java.") || packageName.startsWith("javax."))) {
                    other = true;
                }
            }
        }
        return javaUtil && other;
    }

    // Lombok generates code from fields that the analysis does not see
    private static boolean usesLombok(JavaSourceFile sourceFile) {
        for (J.Import anImport : sourceFile.getImports()) {
            String packageName = anImport.getPackageName();
            if ("lombok".equals(packageName) || "lombok.experimental".equals(packageName)) {
                return true;
            }
        }
        for (JavaType type : sourceFile.getTypesInUse().getTypesInUse()) {
            JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
            if (fq != null && ("lombok".equals(fq.getPackageName()) || "lombok.experimental".equals(fq.getPackageName()))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Accumulator acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof JavaSourceFile) {
                    boolean widenable = isWidenable(tree);
                    DeclarationUsageAnalyzer analyzer = new DeclarationUsageAnalyzer(acc, widenable, usesLombok((JavaSourceFile) tree));
                    analyzer.visit(tree, ctx);
                    if (widenable) {
                        acc.widenableFiles.add(((JavaSourceFile) tree).getSourcePath());
                        if (hasAmbiguousStarImports((J.CompilationUnit) tree)) {
                            analyzer.keepUnlessInterfaceIsNamed();
                        }
                    }
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Accumulator acc) {
        Set<String> widenedDeclarations = acc.widened();
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof JavaSourceFile &&
                    (widenedDeclarations.isEmpty() || !acc.widenableFiles.contains(((JavaSourceFile) tree).getSourcePath()))) {
                    return (J) tree;
                }
                return super.visit(tree, ctx);
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                if ((mi.getSelect() instanceof J.Identifier || mi.getSelect() instanceof J.FieldAccess) && mi.getSelect().getType() != null &&
                        isWidened(mi.getSelect())) {
                    JavaType originalType = mi.getSelect().getType();
                    JavaType.FullyQualified fullyQualified = TypeUtils.asFullyQualified(originalType);
                    if (fullyQualified != null) {
                        String fullyQualifiedName = fullyQualified.getFullyQualifiedName();
                        if (rspecRulesReplaceTypeMap.containsKey(fullyQualifiedName)) {
                            JavaType.FullyQualified newType = TypeUtils.asFullyQualified(JavaType.buildType(rspecRulesReplaceTypeMap.get(fullyQualifiedName)));
                            if (newType != null) {
                                if (originalType instanceof JavaType.Parameterized) {
                                    newType = new JavaType.Parameterized(null, newType, ((JavaType.Parameterized) originalType).getTypeParameters());
                                }
                                return updateMethodInvocation(mi, newType);
                            }
                        }
                    }
                }
                return mi;
            }

            private boolean isWidened(Expression select) {
                JavaType.Variable variable = referencedVariable(select);
                return variable != null && widenedDeclarations.contains(variableKey(variable));
            }

            private J.MethodInvocation updateMethodInvocation(J.MethodInvocation mi, JavaType.FullyQualified newType) {
                if (mi.getSelect() != null) {
                    mi = mi.withSelect(mi.getSelect().withType(newType));
                    if (mi.getSelect() instanceof J.FieldAccess) {
                        J.FieldAccess fieldAccess = (J.FieldAccess) mi.getSelect();
                        mi = mi.withSelect(fieldAccess.withName(fieldAccess.getName().withType(newType)));
                    }
                }
                if (mi.getMethodType() != null) {
                    mi = mi.withMethodType(mi.getMethodType().withDeclaringType(newType));
                }
                return mi;
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                J.MethodDeclaration m = super.visitMethodDeclaration(method, ctx);
                if (isEligible(m) && m.getReturnTypeExpression() != null &&
                        widenedDeclarations.contains(methodKey(method.getMethodType()))) {
                    JavaType.FullyQualified originalType = TypeUtils.asFullyQualified(m.getReturnTypeExpression().getType());
                    if (originalType != null) {

                        JavaType.FullyQualified newType = TypeUtils.asFullyQualified(
                                JavaType.buildType(rspecRulesReplaceTypeMap.get(originalType.getFullyQualifiedName())));
                        if (newType != null) {
                            maybeRemoveImport(originalType);
                            maybeAddImport(newType);

                            TypeTree returnTypeExpression = getTypeTree(m.getReturnTypeExpression(), newType);
                            m = m.withReturnTypeExpression(returnTypeExpression);
                            JavaType.Method methodType = m.getMethodType();
                            if (methodType != null) {
                                methodType = methodType.withReturnType(returnTypeExpression.getType());
                                m = m.withMethodType(methodType).withName(m.getName().withType(methodType));
                            }
                        }
                    }
                }
                return m;
            }

            @Override
            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                J.VariableDeclarations mv = super.visitVariableDeclarations(multiVariable, ctx);
                JavaType.FullyQualified originalType = TypeUtils.asFullyQualified(mv.getType());
                if (originalType != null && isEligible(multiVariable) &&
                        widenedDeclarations.contains(variableKey(multiVariable.getVariables().get(0).getVariableType()))) {
                    JavaType.FullyQualified newType = TypeUtils.asFullyQualified(
                            JavaType.buildType(rspecRulesReplaceTypeMap.get(originalType.getFullyQualifiedName())));
                    if (newType != null) {
                        maybeRemoveImport(originalType);
                        maybeAddImport(newType);

                        mv = mv.withTypeExpression(getTypeTree(mv.getTypeExpression(), newType));
                        mv = mv.withVariables(ListUtils.map(mv.getVariables(), var -> {
                            JavaType.FullyQualified varType = TypeUtils.asFullyQualified(var.getType());
                            if (varType != null && !TypeUtils.isOfType(varType, newType)) {
                                return var.withType(newType).withName(var.getName().withType(newType));
                            }
                            return var;
                        }));
                    }
                }
                return mv;
            }

            @Contract("null, _ -> null")
            private @Nullable TypeTree getTypeTree(@Nullable TypeTree inputTypeExpression, JavaType.FullyQualified newType) {
                if (inputTypeExpression == null) {
                    return null;
                }
                if (inputTypeExpression instanceof J.Identifier) {
                    return new J.Identifier(
                            randomId(),
                            inputTypeExpression.getPrefix(),
                            Markers.EMPTY,
                            emptyList(),
                            newType.getClassName(),
                            newType,
                            null
                    );
                }
                if (inputTypeExpression instanceof J.FieldAccess) {
                    // Fully-qualified type name like java.util.HashSet
                    return new J.Identifier(
                            randomId(),
                            inputTypeExpression.getPrefix(),
                            Markers.EMPTY,
                            emptyList(),
                            newType.getClassName(),
                            newType,
                            null
                    );
                }
                if (inputTypeExpression instanceof J.AnnotatedType) {
                    J.AnnotatedType annotatedType = (J.AnnotatedType) inputTypeExpression;
                    TypeTree annotatedTypeExpression = annotatedType.getTypeExpression();
                    if (annotatedTypeExpression instanceof J.Identifier || annotatedTypeExpression instanceof J.FieldAccess) {
                        return annotatedType.withTypeExpression(new J.Identifier(
                                randomId(),
                                annotatedTypeExpression.getPrefix(),
                                Markers.EMPTY,
                                emptyList(),
                                newType.getClassName(),
                                newType,
                                null
                        ));
                    }
                    J.ParameterizedType parameterizedType = (J.ParameterizedType) annotatedTypeExpression;
                    return annotatedType.withTypeExpression(removeFromParameterizedType(newType, parameterizedType));
                }
                J.ParameterizedType parameterizedType = (J.ParameterizedType) inputTypeExpression;
                return removeFromParameterizedType(newType, parameterizedType);
            }

            private TypeTree removeFromParameterizedType(JavaType.FullyQualified newType,
                                                         J.ParameterizedType parameterizedType) {
                J.Identifier returnType = new J.Identifier(
                        randomId(),
                        Space.EMPTY,
                        Markers.EMPTY,
                        emptyList(),
                        newType.getClassName(),
                        newType,
                        null
                );
                JavaType.Parameterized javaType = (JavaType.Parameterized) parameterizedType.getType();
                return parameterizedType.withClazz(returnType)
                        .withType(javaType != null ? javaType.withType(newType) :
                                new JavaType.Parameterized(null, newType, null));
            }
        };
    }

    private static boolean isReplaceable(@Nullable JavaType type) {
        JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
        return fq != null && rspecRulesReplaceTypeMap.containsKey(fq.getFullyQualifiedName());
    }

    private static boolean hasEligibleModifiers(List<J.Modifier> modifiers) {
        return modifiers.isEmpty() || J.Modifier.hasModifier(modifiers, J.Modifier.Type.Public) ||
               J.Modifier.hasModifier(modifiers, J.Modifier.Type.Private);
    }

    private static boolean isEligible(J.MethodDeclaration method) {
        return hasEligibleModifiers(method.getModifiers()) && method.getReturnTypeExpression() != null &&
               isReplaceable(method.getReturnTypeExpression().getType());
    }

    private static boolean isEligible(J.VariableDeclarations variables) {
        TypeTree typeExpression = variables.getTypeExpression();
        return hasEligibleModifiers(variables.getModifiers()) && typeExpression != null &&
               !isInferredType(typeExpression) && isReplaceable(variables.getType());
    }

    private static boolean isInferredType(TypeTree typeExpression) {
        if (!(typeExpression instanceof J.Identifier)) {
            return false;
        }
        String name = ((J.Identifier) typeExpression).getSimpleName();
        return "var".equals(name) || "val".equals(name);
    }

    private static final String UNKNOWN_DECLARATION = "<unknown>";

    // Not keyed by parameter types, which an invocation may see substituted; same-arity overloads share a key
    private static String methodKey(JavaType.@Nullable Method method) {
        if (method == null) {
            return UNKNOWN_DECLARATION;
        }
        JavaType.FullyQualified declaringType = declaringType(method.getDeclaringType(), type -> {
            for (JavaType.Method declared : type.getMethods()) {
                if (declared.getName().equals(method.getName()) && mayHaveSameErasure(declared, method)) {
                    return true;
                }
            }
            return false;
        });
        return declaringType.getFullyQualifiedName() + "." + method.getName() + "/" + method.getParameterTypes().size();
    }

    private static boolean mayHaveSameErasure(JavaType.Method method, JavaType.Method other) {
        if (method.getParameterTypes().size() != other.getParameterTypes().size()) {
            return false;
        }
        for (int i = 0; i < method.getParameterTypes().size(); i++) {
            if (!mayHaveSameErasure(method.getParameterTypes().get(i), other.getParameterTypes().get(i))) {
                return false;
            }
        }
        return true;
    }

    // Type variables and unknown types are assumed to possibly match any type
    private static boolean mayHaveSameErasure(JavaType type, JavaType other) {
        if (type instanceof JavaType.Array && other instanceof JavaType.Array) {
            return mayHaveSameErasure(((JavaType.Array) type).getElemType(), ((JavaType.Array) other).getElemType());
        }
        JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
        JavaType.FullyQualified otherFq = TypeUtils.asFullyQualified(other);
        if (fq != null && otherFq != null) {
            return fq.getFullyQualifiedName().equals(otherFq.getFullyQualifiedName());
        }
        return !hasKnownErasure(type) || !hasKnownErasure(other) || type == other;
    }

    private static boolean hasKnownErasure(JavaType type) {
        return TypeUtils.asFullyQualified(type) != null || type instanceof JavaType.Primitive || type instanceof JavaType.Array;
    }

    // A member used through a static import of a subtype is attributed to that subtype
    private static JavaType.FullyQualified declaringType(JavaType.FullyQualified type, Predicate<JavaType.FullyQualified> declares) {
        JavaType.FullyQualified declaring = findDeclaringType(type, declares, new HashSet<>());
        return declaring == null ? type : declaring;
    }

    private static JavaType.@Nullable FullyQualified findDeclaringType(JavaType.@Nullable FullyQualified type, Predicate<JavaType.FullyQualified> declares, Set<String> seen) {
        if (type == null || !seen.add(type.getFullyQualifiedName())) {
            return null;
        }
        if (declares.test(type)) {
            return type;
        }
        JavaType.FullyQualified declaring = findDeclaringType(type.getSupertype(), declares, seen);
        for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
            if (declaring != null) {
                break;
            }
            declaring = findDeclaringType(anInterface, declares, seen);
        }
        return declaring;
    }

    private static String variableKey(JavaType.@Nullable Variable variable) {
        if (variable == null) {
            return UNKNOWN_DECLARATION;
        }
        JavaType owner = variable.getOwner();
        if (owner instanceof JavaType.Method) {
            JavaType.Method method = (JavaType.Method) owner;
            int index = method.getParameterNames().indexOf(variable.getName());
            return index < 0 ? methodKey(method) + "#" + variable.getName() : parameterKey(method, index);
        }
        JavaType.FullyQualified ownerType = TypeUtils.asFullyQualified(owner);
        if (ownerType == null) {
            return "?#" + variable.getName();
        }
        JavaType.FullyQualified declaringType = declaringType(ownerType, type -> {
            for (JavaType.Variable member : type.getMembers()) {
                // A private field of a supertype is not inherited
                if (member.getName().equals(variable.getName()) && (type == ownerType || !member.hasFlags(Flag.Private))) {
                    return true;
                }
            }
            return false;
        });
        return declaringType.getFullyQualifiedName() + "#" + variable.getName();
    }

    // By position, as a method seen from a class file may lack its parameter names
    private static String parameterKey(JavaType.Method method, int index) {
        return methodKey(method) + "#" + index;
    }

    // The variable in a simple (`list`) or qualified (`this.list`) reference
    private static JavaType.@Nullable Variable referencedVariable(Expression expression) {
        if (expression instanceof J.FieldAccess) {
            return ((J.FieldAccess) expression).getName().getFieldType();
        }
        return expression instanceof J.Identifier ? ((J.Identifier) expression).getFieldType() : null;
    }

    private static class DeclarationUsageAnalyzer extends JavaIsoVisitor<ExecutionContext> {
        private static final AnnotationMatcher OVERRIDE = new AnnotationMatcher("@java.lang.Override");
        private static final Set<String> OBJECT_METHODS = new HashSet<>(Arrays.asList(
                "equals", "getClass", "hashCode", "notify", "notifyAll", "toString", "wait"));

        private final Accumulator acc;
        private final boolean mayWiden;
        private final boolean lombok;
        private final Map<String, Set<String>> candidatesByInterface = new HashMap<>();
        private final Set<String> namedTypes = new HashSet<>();
        private final Set<String> linkedTypes = new HashSet<>();
        private final Set<String> overriding = new HashSet<>();
        private final Map<String, List<JavaType.Method>> staticImports = new HashMap<>();

        DeclarationUsageAnalyzer(Accumulator acc, boolean mayWiden, boolean lombok) {
            this.acc = acc;
            this.mayWiden = mayWiden;
            this.lombok = lombok;
        }

        private void addCandidates(Collection<String> keys, @Nullable JavaType concrete) {
            acc.candidates.addAll(keys);
            JavaType.FullyQualified fq = TypeUtils.asFullyQualified(concrete);
            if (fq != null) {
                candidatesByInterface.computeIfAbsent(rspecRulesReplaceTypeMap.get(fq.getFullyQualifiedName()), k -> new HashSet<>()).addAll(keys);
            }
        }

        // An interface the file already writes by its simple name is known not to be ambiguous
        void keepUnlessInterfaceIsNamed() {
            for (Map.Entry<String, Set<String>> candidates : candidatesByInterface.entrySet()) {
                if (!namedTypes.contains(candidates.getKey())) {
                    acc.unsafe.addAll(candidates.getValue());
                }
            }
        }

        @Override
        public J.Import visitImport(J.Import anImport, ExecutionContext ctx) {
            JavaType.FullyQualified type = TypeUtils.asFullyQualified(anImport.getQualid().getTarget().getType());
            if (anImport.isStatic() && type != null) {
                String name = anImport.getQualid().getSimpleName();
                Map<String, List<JavaType.Method>> byName = new HashMap<>();
                collectMethods(type, byName, new HashSet<>());
                for (Map.Entry<String, List<JavaType.Method>> methods : byName.entrySet()) {
                    if ("*".equals(name) || name.equals(methods.getKey())) {
                        // Static imports of one name from several classes overload each other
                        List<JavaType.Method> overloads = staticImports.computeIfAbsent(methods.getKey(), k -> new ArrayList<>());
                        overloads.addAll(methods.getValue());
                        if (overloads.size() > 1) {
                            overloads.forEach(this::markParametersUnsafe);
                        }
                    }
                }
            }
            return super.visitImport(anImport, ctx);
        }

        @Override
        public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
            JavaType.Method methodType = method.getMethodType();
            // Without type information, the method's keys are UNKNOWN_DECLARATION, which is always unsafe
            if (methodType != null) {
                // Anonymous classes have no class declaration
                linkRelatedMethods(methodType.getDeclaringType());
                checkReturnType(method, methodKey(methodType));
                checkSignature(method, methodType);
            }
            return super.visitMethodDeclaration(method, ctx);
        }

        private void checkReturnType(J.MethodDeclaration method, String key) {
            TypeTree returnType = method.getReturnTypeExpression();
            if (returnType != null && isReplaceable(returnType.getType())) {
                if (mayWiden && isEligible(method)) {
                    addCandidates(singleton(key), returnType.getType());
                } else {
                    acc.unsafe.add(key);
                }
            }
        }

        private void checkSignature(J.MethodDeclaration method, JavaType.Method methodType) {
            String key = methodKey(methodType);
            if (method.getBody() == null) {
                // Implementations, lambdas and method references must keep an abstract method's parameter types
                markParametersUnsafe(methodType);
            }
            if (!overriding.contains(key) && method.getLeadingAnnotations().stream().anyMatch(OVERRIDE::matches)) {
                // The overridden method is in a supertype without type information
                markParametersUnsafe(methodType);
                acc.unsafe.add(key);
            }
            J.ClassDeclaration enclosing = getCursor().firstEnclosing(J.ClassDeclaration.class);
            if (enclosing != null && hasUnknownSupertype(enclosing)) {
                // Any method may override one of a supertype without type information
                markParametersUnsafe(methodType);
                acc.unsafe.add(key);
            }
            if (enclosing != null && enclosing.getKind() == J.ClassDeclaration.Kind.Type.Record) {
                // Accessors and the canonical constructor must match the record components
                if (methodType.isConstructor()) {
                    markParametersUnsafe(methodType);
                } else if (methodType.getParameterTypes().isEmpty()) {
                    acc.unsafe.add(key);
                }
            }
        }

        private static boolean hasUnknownSupertype(J.ClassDeclaration classDecl) {
            List<TypeTree> supertypes = new ArrayList<>();
            if (classDecl.getExtends() != null) {
                supertypes.add(classDecl.getExtends());
            }
            if (classDecl.getImplements() != null) {
                supertypes.addAll(classDecl.getImplements());
            }
            for (TypeTree supertype : supertypes) {
                JavaType.FullyQualified type = TypeUtils.asFullyQualified(supertype.getType());
                if (type == null || type instanceof JavaType.Unknown) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
            linkRelatedMethods(classDecl.getType());
            return super.visitClassDeclaration(classDecl, ctx);
        }

        /**
         * Methods of one type hierarchy that share a name keep their parameter types, as widening one could make a
         * call to an overload ambiguous. Those of the same arity may also override each other, including through
         * generic signatures and through a subclass that inherits one and implements the other, so their return
         * types are widened together.
         */
        private void linkRelatedMethods(JavaType.@Nullable FullyQualified type) {
            if (type == null || !linkedTypes.add(type.getFullyQualifiedName())) {
                return;
            }
            Map<String, List<JavaType.Method>> byName = new HashMap<>();
            collectMethods(type, byName, new HashSet<>());
            for (List<JavaType.Method> sameName : byName.values()) {
                if (sameName.size() == 1) {
                    continue;
                }
                for (JavaType.Method method : sameName) {
                    markParametersUnsafe(method);
                    String key = methodKey(method);
                    JavaType.FullyQualified returnType = TypeUtils.asFullyQualified(method.getReturnType());
                    for (JavaType.Method other : sameName) {
                        if (!mayOverride(method, other)) {
                            continue;
                        }
                        overriding.add(key);
                        boolean inSubtype = TypeUtils.isAssignableTo(method.getDeclaringType().getFullyQualifiedName(), other.getDeclaringType());
                        if (inSubtype && isReplaceable(returnType) && method.hasFlags(Flag.Static)) {
                            // A use through a static import of the subtype may be attributed to the method hiding this one
                            acc.dependencies.computeIfAbsent(key, k -> new HashSet<>()).add(methodKey(other));
                        }
                        // A method declared in a subtype does not constrain this one
                        if (isReplaceable(returnType) && !inSubtype &&
                            !targetAccepts(key, other.getReturnType(), methodKey(other), interfaceOf(requireNonNull(returnType)))) {
                            acc.unsafe.add(key);
                        }
                    }
                }
            }
        }

        // Whether two methods of the same name, declared in different types, could have the same erasure
        private static boolean mayOverride(JavaType.Method method, JavaType.Method other) {
            return !method.getDeclaringType().getFullyQualifiedName().equals(other.getDeclaringType().getFullyQualifiedName()) &&
                   mayHaveSameErasure(method, other);
        }

        private static void collectMethods(JavaType.@Nullable FullyQualified type, Map<String, List<JavaType.Method>> byName, Set<String> seen) {
            if (type == null || !seen.add(type.getFullyQualifiedName())) {
                return;
            }
            for (JavaType.Method method : type.getMethods()) {
                // Constructors are not inherited, so they only overload those of their own class
                String name = method.isConstructor() ? method.getDeclaringType().getFullyQualifiedName() : method.getName();
                byName.computeIfAbsent(name, k -> new ArrayList<>()).add(method);
            }
            collectMethods(type.getSupertype(), byName, seen);
            for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
                collectMethods(anInterface, byName, seen);
            }
        }

        // A framework picks the implementation it injects from the declared type, such as a `HashSet` for a `Set`
        private boolean mayBeInjected(J.VariableDeclarations multiVariable) {
            return getCursor().getParentTreeCursor().getParentTreeCursor().getValue() instanceof J.ClassDeclaration &&
                   multiVariable.getVariables().stream().allMatch(variable -> variable.getInitializer() == null) &&
                   multiVariable.getLeadingAnnotations().stream()
                           .anyMatch(annotation -> !annotation.getSimpleName().toLowerCase(Locale.ROOT).contains("null"));
        }

        @Override
        public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
            if (isReplaceable(multiVariable.getType())) {
                Set<String> keys = new HashSet<>();
                for (J.VariableDeclarations.NamedVariable variable : multiVariable.getVariables()) {
                    keys.add(variableKey(variable.getVariableType()));
                }
                if (mayWiden && isEligible(multiVariable) && !hasGeneratedAccessor() &&
                    !declaresArray(multiVariable) && !mustMatchContext() && !mayBeInjected(multiVariable)) {
                    addCandidates(keys, multiVariable.getType());
                    // Variables that share a type expression are widened together or not at all
                    for (String key : keys) {
                        acc.dependencies.computeIfAbsent(key, k -> new HashSet<>()).addAll(keys);
                    }
                } else {
                    acc.unsafe.addAll(keys);
                }
            }
            return super.visitVariableDeclarations(multiVariable, ctx);
        }

        @Override
        public J.Identifier visitIdentifier(J.Identifier identifier, ExecutionContext ctx) {
            JavaType.Variable variable = identifier.getFieldType();
            Cursor parentCursor = getCursor().getParentTreeCursor();
            Object parent = parentCursor.getValue();
            if (variable == null) {
                JavaType.FullyQualified type = TypeUtils.asFullyQualified(identifier.getType());
                if (type != null && identifier.getSimpleName().equals(type.getClassName()) &&
                    !(parent instanceof J.FieldAccess || parent instanceof Javadoc)) {
                    namedTypes.add(type.getFullyQualifiedName());
                }
            } else if (isReplaceable(variable.getType())) {
                boolean isDeclaredName = parent instanceof J.VariableDeclarations.NamedVariable &&
                                         ((J.VariableDeclarations.NamedVariable) parent).getName() == identifier;
                if (!isDeclaredName) {
                    // In `this.list`, the use is the whole field access
                    boolean isQualifiedName = parent instanceof J.FieldAccess && ((J.FieldAccess) parent).getName() == identifier;
                    checkUse(variableKey(variable), variable.getType(), isQualifiedName ? parentCursor : getCursor());
                }
            }
            return super.visitIdentifier(identifier, ctx);
        }

        @Override
        public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
            JavaType.Method methodType = method.getMethodType();
            if (methodType == null) {
                if (!isInJavadoc()) {
                    acc.unresolvedMembers.add("." + method.getSimpleName());
                }
            } else if (isReplaceable(methodType.getReturnType())) {
                checkUse(methodKey(methodType), methodType.getReturnType(), getCursor());
            }
            return super.visitMethodInvocation(method, ctx);
        }

        @Override
        public J.FieldAccess visitFieldAccess(J.FieldAccess fieldAccess, ExecutionContext ctx) {
            if (fieldAccess.getName().getFieldType() == null && !isTypeName(fieldAccess) && !isPackageName(getCursor()) && !isInJavadoc()) {
                acc.unresolvedMembers.add("#" + fieldAccess.getSimpleName());
            }
            return super.visitFieldAccess(fieldAccess, ctx);
        }

        private static boolean isTypeName(J.FieldAccess fieldAccess) {
            JavaType.FullyQualified type = TypeUtils.asFullyQualified(fieldAccess.getType());
            return fieldAccess.getName().getFieldType() == null && type != null && !(type instanceof JavaType.Unknown);
        }

        // Such as `java.util` in `java.util.List`, or any qualifier of a package or import statement
        private static boolean isPackageName(Cursor cursor) {
            Cursor parentCursor = cursor.getParentTreeCursor();
            Object parent = parentCursor.getValue();
            return parent instanceof J.Package || parent instanceof J.Import ||
                   parent instanceof J.FieldAccess && ((J.FieldAccess) parent).getTarget() == cursor.getValue() &&
                   (isTypeName((J.FieldAccess) parent) || isPackageName(parentCursor));
        }

        @Override
        public J.MemberReference visitMemberReference(J.MemberReference memberRef, ExecutionContext ctx) {
            JavaType.Method methodType = memberRef.getMethodType();
            if (isInJavadoc()) {
                return super.visitMemberReference(memberRef, ctx);
            }
            if (methodType == null) {
                acc.unresolvedMembers.add("." + memberRef.getReference().getSimpleName());
            } else if (isReplaceable(methodType.getReturnType())) {
                // The functional interface may require the concrete return type
                acc.unsafe.add(methodKey(methodType));
            }
            return super.visitMemberReference(memberRef, ctx);
        }

        private boolean isInJavadoc() {
            return getCursor().firstEnclosing(Javadoc.class) != null;
        }

        // An explicitly typed lambda parameter must match the functional interface, and a type pattern says what to match
        private boolean mustMatchContext() {
            Object parent = getCursor().getParentTreeCursor().getValue();
            return parent instanceof J.Lambda.Parameters || parent instanceof J.Case || parent instanceof J.DeconstructionPattern;
        }

        // Uses of varargs (`ArrayList<String>... lists`) and of `ArrayList<String> lists[]` have an array type
        private static boolean declaresArray(J.VariableDeclarations multiVariable) {
            for (J.VariableDeclarations.NamedVariable variable : multiVariable.getVariables()) {
                if (!isReplaceable(variable.getType())) {
                    return true;
                }
            }
            return false;
        }

        // Record components, and fields in a file that uses Lombok, are used by generated code
        private boolean hasGeneratedAccessor() {
            Cursor parent = getCursor().getParentTreeCursor();
            return parent.getValue() instanceof J.ClassDeclaration ||
                   lombok && parent.getValue() instanceof J.Block && parent.getParentTreeCursor().getValue() instanceof J.ClassDeclaration;
        }

        private void markParametersUnsafe(JavaType.Method method) {
            for (int i = 0; i < method.getParameterTypes().size(); i++) {
                if (isReplaceable(method.getParameterTypes().get(i))) {
                    acc.unsafe.add(parameterKey(method, i));
                }
            }
        }

        private void checkUse(String key, @Nullable JavaType type, Cursor use) {
            JavaType.FullyQualified concrete = TypeUtils.asFullyQualified(type);
            if (concrete == null || !isSafeUse(key, use, interfaceOf(concrete))) {
                acc.unsafe.add(key);
            }
        }

        private boolean isSafeUse(String key, Cursor useCursor, JavaType.FullyQualified iface) {
            Object use = useCursor.getValue();
            Cursor parentCursor = useCursor.getParentTreeCursor();
            Object parent = parentCursor.getValue();
            if (parent instanceof Javadoc) {
                return true;
            }
            if (parent instanceof J.Parentheses || parent instanceof J.Ternary) {
                return isSafeUse(key, parentCursor, iface);
            }
            if (parent instanceof J.MethodInvocation) {
                J.MethodInvocation mi = (J.MethodInvocation) parent;
                if (mi.getSelect() == use) {
                    return mi.getMethodType() != null && isSafeInvocation(key, parentCursor, iface, mi.getMethodType());
                }
                return argumentAccepted(key, mi.getMethodType(), mi.getArguments().indexOf(use), iface);
            }
            if (parent instanceof J.NewClass) {
                J.NewClass nc = (J.NewClass) parent;
                return argumentAccepted(key, nc.getConstructorType(), nc.getArguments().indexOf(use), iface);
            }
            if (parent instanceof J.MemberReference) {
                J.MemberReference mr = (J.MemberReference) parent;
                return mr.getContaining() == use && mr.getMethodType() != null &&
                       isSafeInvocation(key, parentCursor, iface, mr.getMethodType());
            }
            if (parent instanceof J.Assignment) {
                J.Assignment assignment = (J.Assignment) parent;
                if (assignment.getVariable() == use) {
                    // Anything assignable to the concrete type is assignable to the interface, which the assignment's value then has
                    return isStatement(parentCursor) || isSafeUse(key, parentCursor, iface);
                }
                JavaType.Variable target = referencedVariable(assignment.getVariable());
                return targetAccepts(key, assignment.getVariable().getType(), target == null ? null : variableKey(target), iface);
            }
            if (parent instanceof J.VariableDeclarations.NamedVariable) {
                J.VariableDeclarations.NamedVariable variable = (J.VariableDeclarations.NamedVariable) parent;
                return targetAccepts(key, variable.getType(), variableKey(variable.getVariableType()), iface);
            }
            if (parent instanceof J.Return) {
                Object enclosing = parentCursor.dropParentUntil(t -> t instanceof J.MethodDeclaration ||
                        t instanceof J.Lambda || t instanceof J.ClassDeclaration || t == Cursor.ROOT_VALUE).getValue();
                if (enclosing instanceof J.MethodDeclaration) {
                    J.MethodDeclaration method = (J.MethodDeclaration) enclosing;
                    return method.getReturnTypeExpression() != null &&
                           targetAccepts(key, method.getReturnTypeExpression().getType(), methodKey(method.getMethodType()), iface);
                }
                return false;
            }
            if (parent instanceof J.NewArray) {
                JavaType.Array arrayType = TypeUtils.asArray(((J.NewArray) parent).getType());
                return arrayType != null && accepts(arrayType.getElemType(), iface);
            }
            if (parent instanceof J.ForEachLoop.Control) {
                return ((J.ForEachLoop.Control) parent).getIterable() == use;
            }
            if (parent instanceof J.ControlParentheses) {
                return parentCursor.getParentTreeCursor().getValue() instanceof J.Synchronized;
            }
            // String concatenation and comparisons, instanceof, casts, and invocations whose result is discarded
            return parent instanceof J.Binary || parent instanceof J.InstanceOf || parent instanceof J.TypeCast ||
                   isStatement(useCursor);
        }

        private static boolean isStatement(Cursor cursor) {
            Object parent = cursor.getParentTreeCursor().getValue();
            return parent instanceof J.Block || parent instanceof J.If || parent instanceof J.If.Else ||
                   parent instanceof Loop || parent instanceof J.ForLoop.Control || parent instanceof J.Label ||
                   parent instanceof J.Case && ((J.Case) parent).getBody() != cursor.getValue();
        }

        private boolean argumentAccepted(String key, JavaType.@Nullable Method method, int index, JavaType.FullyQualified iface) {
            if (method == null || index < 0 || method.getParameterTypes().isEmpty()) {
                return false;
            }
            List<JavaType> parameterTypes = method.getParameterTypes();
            int last = parameterTypes.size() - 1;
            if (method.hasFlags(Flag.Varargs) && index >= last && parameterTypes.get(last) instanceof JavaType.Array &&
                accepts(((JavaType.Array) parameterTypes.get(last)).getElemType(), iface)) {
                return true;
            }
            if (index > last) {
                return false;
            }
            return targetAccepts(key, parameterTypes.get(index), parameterKey(method, index), iface);
        }

        /**
         * Whether a value of the interface type fits a target of the given type. When it does not, but the target
         * is itself a declaration this recipe widens to a type that fits, the use is fine on the condition that the
         * target is widened too.
         */
        private boolean targetAccepts(String key, @Nullable JavaType target, @Nullable String targetKey, JavaType.FullyQualified iface) {
            if (accepts(target, iface)) {
                return true;
            }
            JavaType.FullyQualified targetType = TypeUtils.asFullyQualified(target);
            if (targetKey != null && targetType != null && isReplaceable(targetType) &&
                accepts(interfaceOf(targetType), iface)) {
                acc.dependencies.computeIfAbsent(key, k -> new HashSet<>()).add(targetKey);
                return true;
            }
            return false;
        }

        private static boolean accepts(@Nullable JavaType target, JavaType.FullyQualified iface) {
            JavaType.FullyQualified targetType = TypeUtils.asFullyQualified(target);
            return targetType != null && !(targetType instanceof JavaType.Unknown) &&
                   TypeUtils.isAssignableTo(targetType.getFullyQualifiedName(), iface);
        }

        private boolean isSafeInvocation(String key, Cursor invocation, JavaType.FullyQualified iface, JavaType.Method invoked) {
            if (OBJECT_METHODS.contains(invoked.getName())) {
                return true;
            }
            JavaType.Method declared = findMethod(iface, invoked.getName(), invoked.getParameterTypes().size(), new HashSet<>());
            if (declared == null) {
                return false;
            }
            JavaType.FullyQualified declaredReturn = TypeUtils.asFullyQualified(declared.getReturnType());
            JavaType.FullyQualified invokedReturn = TypeUtils.asFullyQualified(invoked.getReturnType());
            // When the interface returns a wider type, such as `Set` for `ConcurrentHashMap.keySet()`, the use of the result must accept it
            return declaredReturn == null || invokedReturn == null ||
                   declaredReturn.getFullyQualifiedName().equals(invokedReturn.getFullyQualifiedName()) ||
                   isSafeUse(key, invocation, declaredReturn);
        }

        private static JavaType.@Nullable Method findMethod(JavaType.@Nullable FullyQualified type, String name, int arity, Set<String> seen) {
            if (type == null || !seen.add(type.getFullyQualifiedName())) {
                return null;
            }
            for (JavaType.Method method : type.getMethods()) {
                if (name.equals(method.getName()) && method.getParameterTypes().size() == arity) {
                    return method;
                }
            }
            for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
                JavaType.Method found = findMethod(anInterface, name, arity, seen);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }

        private static JavaType.FullyQualified interfaceOf(JavaType.FullyQualified concrete) {
            String iface = requireNonNull(rspecRulesReplaceTypeMap.get(concrete.getFullyQualifiedName()));
            JavaType.FullyQualified found = findSupertype(concrete, iface, new HashSet<>());
            return found != null ? found : JavaType.ShallowClass.build(iface);
        }

        private static JavaType.@Nullable FullyQualified findSupertype(JavaType.@Nullable FullyQualified type, String fqn, Set<String> seen) {
            if (type == null || !seen.add(type.getFullyQualifiedName())) {
                return null;
            }
            if (fqn.equals(type.getFullyQualifiedName())) {
                return type;
            }
            JavaType.FullyQualified found = findSupertype(type.getSupertype(), fqn, seen);
            for (int i = 0; found == null && i < type.getInterfaces().size(); i++) {
                found = findSupertype(type.getInterfaces().get(i), fqn, seen);
            }
            return found;
        }
    }

    private static class InterfaceIncompatibleMethodDetector extends JavaIsoVisitor<AtomicBoolean> {
        private static final Map<String, Set<String>> nonInterfaceMethods = new HashMap<>();

        static {
            nonInterfaceMethods.put("java.util.Hashtable", unmodifiableSet(new HashSet<>(Arrays.asList(
                    "contains", "elements", "keys"))));
            nonInterfaceMethods.put("java.util.Vector", unmodifiableSet(new HashSet<>(Arrays.asList(
                    "addElement", "capacity", "copyInto", "elementAt", "elements", "ensureCapacity", "insertElementAt", "removeAllElements", "removeElement", "removeElementAt", "setElementAt", "setSize", "trimToSize"))));
            nonInterfaceMethods.put("java.util.ArrayList", unmodifiableSet(new HashSet<>(Arrays.asList(
                    "ensureCapacity", "trimToSize"))));
            nonInterfaceMethods.put("java.util.LinkedList", unmodifiableSet(new HashSet<>(Arrays.asList(
                    // These have been promoted to Java 21 SequencedCollection interface, but we don't check that here
                    "addFirst", "addLast",  "getFirst", "getLast", "removeFirst", "removeLast",
                    "descendingIterator", "offerFirst", "offerLast", "peekFirst", "peekLast", "pollFirst", "pollLast", "pop", "push", "removeFirstOccurrence", "removeLastOccurrence"))));
            nonInterfaceMethods.put("java.util.Stack", unmodifiableSet(new HashSet<>(Arrays.asList(
                    "empty", "peek", "pop", "push", "search"))));
            nonInterfaceMethods.put("java.util.TreeMap", unmodifiableSet(new HashSet<>(Arrays.asList(
                    "ceilingEntry", "ceilingKey", "descendingKeySet", "descendingMap", "firstEntry", "firstKey", "floorEntry", "floorKey", "headMap", "higherEntry", "higherKey", "lastEntry", "lastKey", "lowerEntry", "lowerKey", "navigableKeySet", "pollFirstEntry", "pollLastEntry", "subMap", "tailMap"))));
            nonInterfaceMethods.put("java.util.TreeSet", unmodifiableSet(new HashSet<>(Arrays.asList(
                    "ceiling", "descendingIterator", "descendingSet", "first", "floor", "headSet", "higher", "last", "lower", "pollFirst", "pollLast", "subSet", "tailSet"))));
        }

        @Override
        public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean foundNonInterfaceMethod) {
            if (foundNonInterfaceMethod.get()) {
                return method;
            }
            if (method.getSelect() != null) {
                JavaType.FullyQualified fqType = TypeUtils.asFullyQualified(method.getSelect().getType());
                if (fqType != null && nonInterfaceMethods.getOrDefault(fqType.getFullyQualifiedName(), emptySet())
                        .contains(method.getSimpleName())) {
                    foundNonInterfaceMethod.set(true);
                    return method;
                }
            }
            return super.visitMethodInvocation(method, foundNonInterfaceMethod);
        }
    }
}
