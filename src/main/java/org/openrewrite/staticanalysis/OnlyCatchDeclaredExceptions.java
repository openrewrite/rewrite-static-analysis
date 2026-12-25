/*
 * Copyright 2025 the original author or authors.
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
import org.openrewrite.Preconditions;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.marker.JavaSourceSet;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JRightPadded;
import org.openrewrite.java.tree.JavaSourceFile;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.NameTree;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.TypeTree;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.java.tree.TypedTree;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import static java.util.Collections.emptyList;
import static java.util.Collections.emptySet;
import static java.util.Collections.singleton;
import static org.openrewrite.java.tree.TypeUtils.toFullyQualifiedName;

public class OnlyCatchDeclaredExceptions extends ScanningRecipe<OnlyCatchDeclaredExceptions.DeclaredTypes> {

    private static final String JAVA_LANG_EXCEPTION = "java.lang.Exception";
    private static final String JAVA_LANG_RUNTIME_EXCEPTION = "java.lang.RuntimeException";
    private static final String JAVA_LANG_ERROR = "java.lang.Error";
    private static final String JAVA_LANG_THROWABLE = "java.lang.Throwable";
    private static final Pattern LOCAL_CLASS_NAME = Pattern.compile("\\$\\d");

    @Getter
    final String displayName = "Replace `catch(Exception)` with specific declared exceptions thrown in the try block";

    @Getter
    final String description = "Replaces `catch(Exception e)` blocks with a multi-catch block " +
            "(`catch (SpecificException1 | SpecificException2 | RuntimeException e)`) containing the checked exceptions " +
            "declared thrown by method or constructor invocations within the `try` block that are not already caught " +
            "by more specific `catch` clauses. " +
            "Catching a broad `Exception` type can unintentionally swallow runtime exceptions that indicate programming errors, " +
            "making bugs harder to detect and diagnose. As the recipe cannot know whether those runtime exceptions are meant " +
            "to be caught, it lists `RuntimeException` explicitly so that the catch keeps handling them. " +
            "The catch is left alone when the `try` block can throw `Exception` itself or what it throws cannot be determined. " +
            "Calls into Kotlin, Scala or Groovy classes and to Lombok `@SneakyThrows` methods in the same sources are left alone, " +
            "but a checked exception that a called Java method throws without declaring it, as a compiled `@SneakyThrows` " +
            "method can, is no longer caught.";

    @Getter
    final Set<String> tags = new HashSet<>(Arrays.asList("CWE-396", "RSPEC-S2221"));

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(15);

    /**
     * The types which may hide a type the recipe writes by its simple name: the top-level types each package declares
     * in the sources, and the member types each class in the sources or on the classpath passes on to its subclasses.
     */
    public static class DeclaredTypes {
        final Map<String, Set<String>> typesByPackage = new HashMap<>();
        final Map<String, Set<String>> memberTypes = new HashMap<>();
        final Set<UUID> sourceSets = new HashSet<>();

        void addClasspath(JavaSourceSet sourceSet) {
            if (sourceSets.add(sourceSet.getId())) {
                for (JavaType.FullyQualified type : sourceSet.getClasspath()) {
                    if (type.getOwningClass() != null) {
                        memberTypes.computeIfAbsent(type.getOwningClass().getFullyQualifiedName(), k -> new HashSet<>())
                                .add(simpleName(type.getFullyQualifiedName()));
                    }
                }
            }
        }

        void add(J.ClassDeclaration classDecl, boolean topLevel) {
            JavaType.FullyQualified type = classDecl.getType();
            if (type == null) {
                return;
            }
            if (topLevel) {
                typesByPackage.computeIfAbsent(type.getPackageName(), k -> new HashSet<>()).add(type.getFullyQualifiedName());
            }
            for (Statement statement : classDecl.getBody().getStatements()) {
                if (statement instanceof J.ClassDeclaration) {
                    memberTypes.computeIfAbsent(type.getFullyQualifiedName(), k -> new HashSet<>())
                            .add(((J.ClassDeclaration) statement).getSimpleName());
                    add((J.ClassDeclaration) statement, false);
                }
            }
        }
    }

    @Override
    public DeclaredTypes getInitialValue(ExecutionContext ctx) {
        return new DeclaredTypes();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(DeclaredTypes declaredTypes) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof JavaSourceFile) {
                    tree.getMarkers().findFirst(JavaSourceSet.class).ifPresent(declaredTypes::addClasspath);
                    for (J.ClassDeclaration classDecl : ((JavaSourceFile) tree).getClasses()) {
                        declaredTypes.add(classDecl, true);
                    }
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(DeclaredTypes declaredTypes) {
        JavaIsoVisitor<ExecutionContext> visitor = new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.Try visitTry(J.Try aTry, ExecutionContext ctx) {
                J.Try t = super.visitTry(aTry, ctx);
                List<J.Try.Catch> catches = t.getCatches();
                for (int i = 0; i < catches.size(); i++) {
                    if (TypeUtils.isOfClassType(catches.get(i).getParameter().getType(), JAVA_LANG_EXCEPTION)) {
                        // A catch after `catch (Exception e)` can't catch any other exception, so there is at most one
                        int generic = i;
                        return t.withCatches(ListUtils.map(catches, (j, c) -> j == generic ? narrow(t, c, catches.subList(0, j)) : c));
                    }
                }
                return t;
            }

            private J.Try.Catch narrow(J.Try aTry, J.Try.Catch aCatch, List<J.Try.Catch> earlierCatches) {
                List<JavaType> thrown = new ThrownExceptions().ofTryBlock(aTry);
                if (thrown == null) {
                    return aCatch;
                }
                List<JavaType> earlierCaught = caughtTypes(earlierCatches);
                if (earlierCaught == null) {
                    return aCatch;
                }

                boolean throwsUnchecked = false;
                List<JavaType.FullyQualified> checked = new ArrayList<>();
                for (JavaType type : thrown) {
                    if (!(type instanceof JavaType.FullyQualified) || type instanceof JavaType.Unknown ||
                            !TypeUtils.isAssignableTo(JAVA_LANG_THROWABLE, type)) {
                        // Type variables, missing types or an incomplete type hierarchy
                        return aCatch;
                    }
                    if (TypeUtils.isOfClassType(type, JAVA_LANG_EXCEPTION) || TypeUtils.isOfClassType(type, JAVA_LANG_THROWABLE)) {
                        // `Exception` is really thrown, so it has to be caught
                        return aCatch;
                    }
                    if (TypeUtils.isAssignableTo(JAVA_LANG_RUNTIME_EXCEPTION, type) || TypeUtils.isAssignableTo(JAVA_LANG_ERROR, type)) {
                        throwsUnchecked = true;
                    } else if (TypeUtils.isAssignableTo(JAVA_LANG_EXCEPTION, type) && !isAssignableToAny(type, earlierCaught)) {
                        checked.add((JavaType.FullyQualified) type);
                    }
                }
                if (checked.isEmpty() && !throwsUnchecked) {
                    return aCatch;
                }

                List<JavaType.FullyQualified> alternatives = mostGeneral(checked);
                alternatives.sort(Comparator.comparing((JavaType.FullyQualified type) -> simpleName(type.getFullyQualifiedName()))
                        .thenComparing(JavaType.FullyQualified::getFullyQualifiedName));
                JavaType.FullyQualified runtimeException = runtimeExceptionType(thrown, aCatch.getParameter().getType());
                boolean catchesRuntimeExceptions = !isAssignableToAny(runtimeException, earlierCaught);
                if (catchesRuntimeExceptions) {
                    alternatives.add(runtimeException);
                }
                if (alternatives.isEmpty()) {
                    return aCatch;
                }
                for (JavaType.FullyQualified alternative : alternatives) {
                    if (LOCAL_CLASS_NAME.matcher(alternative.getFullyQualifiedName()).find() || !isAccessible(alternative)) {
                        // A local or anonymous class has no name to write, and a type of another package may not be visible
                        return aCatch;
                    }
                }
                // Unless it is `X | RuntimeException`, the parameter's type is no longer `Exception`,
                // which can make a cast, an `instanceof` or a `var` invalid or select another overload
                if (!usesStaySafe(aCatch, alternatives, alternatives.size() == 1 || !catchesRuntimeExceptions)) {
                    return aCatch;
                }
                return withAlternatives(aCatch, alternatives);
            }

            private boolean usesStaySafe(J.Try.Catch aCatch, List<JavaType.FullyQualified> alternatives, boolean typeChanges) {
                JavaType exception = aCatch.getParameter().getType();
                String name = parameterName(aCatch);
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Assignment visitAssignment(J.Assignment assignment, AtomicBoolean ok) {
                        // A multi-catch parameter is final
                        Expression variable = assignment.getVariable().unwrap();
                        if (variable instanceof J.Identifier && ((J.Identifier) variable).getSimpleName().equals(name)) {
                            ok.set(false);
                        }
                        return super.visitAssignment(assignment, ok);
                    }

                    @Override
                    public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean ok) {
                        if (typeChanges && identifier.getSimpleName().equals(name) &&
                                !isSafeUse(identifier, getCursor().getParentTreeCursor().getValue())) {
                            ok.set(false);
                        }
                        return identifier;
                    }

                    private boolean isSafeUse(J.Identifier identifier, Object parent) {
                        if (parent instanceof J.MethodInvocation) {
                            J.MethodInvocation mi = (J.MethodInvocation) parent;
                            if (mi.getSelect() == identifier) {
                                // `getClass()` returns a `Class` of the parameter's static type
                                return !"getClass".equals(mi.getSimpleName());
                            }
                            int index = mi.getArguments().indexOf(identifier);
                            JavaType.Method method = mi.getMethodType();
                            if (index < 0 || method == null) {
                                return false;
                            }
                            List<JavaType.@Nullable FullyQualified> owners = new ArrayList<>();
                            if (mi.getSelect() != null) {
                                owners.add(TypeUtils.asFullyQualified(mi.getSelect().getType()));
                            } else {
                                // An unqualified call may resolve to a method of any enclosing class
                                for (Cursor c = getCursor(); c != null; c = c.getParent()) {
                                    if (c.getValue() instanceof J.ClassDeclaration) {
                                        owners.add(((J.ClassDeclaration) c.getValue()).getType());
                                    } else if (c.getValue() instanceof J.NewClass) {
                                        owners.add(TypeUtils.asFullyQualified(((J.NewClass) c.getValue()).getType()));
                                    }
                                }
                            }
                            List<JavaType.Method> candidates = methodsIn(owners, method.getName());
                            if (candidates != null && candidates.isEmpty() && mi.getSelect() == null) {
                                // Only then can the call resolve to a statically imported method
                                candidates = methodsIn(staticImports(method.getName()), method.getName());
                            }
                            return sameOverload(method, candidates, index);
                        }
                        if (parent instanceof J.NewClass) {
                            J.NewClass nc = (J.NewClass) parent;
                            int index = nc.getArguments().indexOf(identifier);
                            if (index < 0 || nc.getConstructorType() == null) {
                                return false;
                            }
                            // The constructor of an anonymous class passes its arguments on to one of its supertype's
                            List<JavaType.@Nullable FullyQualified> supertypes = new ArrayList<>();
                            if (nc.getBody() != null) {
                                supertypes.add(nc.getConstructorType().getDeclaringType().getSupertype());
                                supertypes.add(TypeUtils.asFullyQualified(nc.getClazz() == null ? null : nc.getClazz().getType()));
                            }
                            return sameOverload(nc.getConstructorType(), methodsIn(supertypes, "<constructor>"), index);
                        }
                        if (parent instanceof J.InstanceOf && ((J.InstanceOf) parent).getExpression() == identifier) {
                            J.InstanceOf instanceOf = (J.InstanceOf) parent;
                            JavaType target = instanceOf.getClazz() instanceof TypedTree ? ((TypedTree) instanceOf.getClazz()).getType() : null;
                            // Before Java 21 a pattern may not match every value of the expression's type
                            return isRelated(target) &&
                                    (instanceOf.getPattern() == null || !TypeUtils.isAssignableTo(target, alternatives.get(0)));
                        }
                        if (parent instanceof J.TypeCast && ((J.TypeCast) parent).getExpression() == identifier) {
                            return isRelated(((J.TypeCast) parent).getClazz().getTree().getType());
                        }
                        if (parent instanceof J.Throw) {
                            return true;
                        }
                        if (parent instanceof J.Return) {
                            // In a lambda the returned type is inferred
                            return getCursor().dropParentUntil(t -> t instanceof J.Lambda || t instanceof J.MethodDeclaration)
                                    .getValue() instanceof J.MethodDeclaration;
                        }
                        if (parent instanceof J.Binary) {
                            return TypeUtils.isString(((J.Binary) parent).getType());
                        }
                        if (parent instanceof J.VariableDeclarations.NamedVariable) {
                            J.VariableDeclarations.NamedVariable variable = (J.VariableDeclarations.NamedVariable) parent;
                            J.VariableDeclarations declarations = getCursor().firstEnclosing(J.VariableDeclarations.class);
                            return variable.getInitializer() == identifier && declarations != null &&
                                    declarations.getTypeExpression() != null &&
                                    !(declarations.getTypeExpression() instanceof J.Identifier &&
                                            "var".equals(((J.Identifier) declarations.getTypeExpression()).getSimpleName())) &&
                                    TypeUtils.isAssignableTo(declarations.getType(), exception);
                        }
                        if (parent instanceof J.Assignment) {
                            J.Assignment assignment = (J.Assignment) parent;
                            return assignment.getAssignment() == identifier &&
                                    TypeUtils.isAssignableTo(assignment.getVariable().getType(), exception);
                        }
                        return false;
                    }

                    // Whether a cast or `instanceof` to this type still compiles on a parameter of the single class type
                    private boolean isRelated(@Nullable JavaType target) {
                        if (alternatives.size() != 1 || !(target instanceof JavaType.Class)) {
                            return false;
                        }
                        JavaType.FullyQualified narrowed = alternatives.get(0);
                        if (((JavaType.Class) target).getKind() == JavaType.FullyQualified.Kind.Interface) {
                            return !narrowed.hasFlags(Flag.Final) || TypeUtils.isAssignableTo(target, narrowed);
                        }
                        return TypeUtils.isAssignableTo(narrowed, target) || TypeUtils.isAssignableTo(target, narrowed);
                    }

                    private List<JavaType.@Nullable FullyQualified> staticImports(String methodName) {
                        List<JavaType.@Nullable FullyQualified> types = new ArrayList<>();
                        for (J.Import anImport : getCursor().firstEnclosingOrThrow(J.CompilationUnit.class).getImports()) {
                            String name = anImport.getQualid().getSimpleName();
                            if (anImport.isStatic() && (name.equals(methodName) || "*".equals(name))) {
                                types.add(TypeUtils.asFullyQualified(anImport.getQualid().getTarget().getType()));
                            }
                        }
                        return types;
                    }

                    private boolean acceptsTheSame(JavaType parameter) {
                        return TypeUtils.isAssignableTo(parameter, exception) ||
                                alternatives.stream().noneMatch(alternative -> TypeUtils.isAssignableTo(parameter, alternative));
                    }

                    /**
                     * Whether no overload among the candidates or in the declaring type takes the narrowed type at this
                     * position (or as a varargs element) but not `Exception`, and no type is inferred from it.
                     */
                    private boolean sameOverload(JavaType.Method method, @Nullable List<JavaType.Method> candidates, int index) {
                        if (candidates == null) {
                            return false;
                        }
                        candidates.addAll(methodsNamed(method.getDeclaringType(), method.getName(), new HashSet<>()));
                        for (JavaType.Method candidate : candidates) {
                            List<JavaType> parameters = candidate.getParameterTypes();
                            if (index >= parameters.size() && !(candidate.hasFlags(Flag.Varargs) && !parameters.isEmpty())) {
                                continue;
                            }
                            JavaType parameter = parameters.get(Math.min(index, parameters.size() - 1));
                            JavaType.Array array = TypeUtils.asArray(parameter);
                            // A type inferred from the parameter changes with it, also for overload resolution
                            if (containsTypeVariable(parameter, new HashSet<>()) || !acceptsTheSame(parameter) ||
                                    array != null && !acceptsTheSame(array.getElemType())) {
                                return false;
                            }
                        }
                        return true;
                    }
                }.reduce(aCatch.getBody(), new AtomicBoolean(true), new Cursor(getCursor(), aCatch)).get();
            }

            private boolean isAccessible(JavaType.FullyQualified type) {
                // A private type is visible in the whole top-level class it is declared in
                J.ClassDeclaration enclosingTopLevel = null;
                for (Cursor c = getCursor(); c != null; c = c.getParent()) {
                    if (c.getValue() instanceof J.ClassDeclaration) {
                        enclosingTopLevel = c.getValue();
                    }
                }
                if (enclosingTopLevel != null && enclosingTopLevel.getType() != null &&
                        TypeUtils.isOfClassType(topLevel(type), enclosingTopLevel.getType().getFullyQualifiedName())) {
                    return true;
                }
                J.CompilationUnit cu = getCursor().firstEnclosingOrThrow(J.CompilationUnit.class);
                boolean samePackage = type.getPackageName().equals(packageName(cu));
                for (JavaType.FullyQualified t = type; t != null; t = t.getOwningClass()) {
                    if (!t.hasFlags(Flag.Public) && (!samePackage || t.hasFlags(Flag.Private))) {
                        return false;
                    }
                }
                return true;
            }

            private J.Try.Catch withAlternatives(J.Try.Catch aCatch, List<JavaType.FullyQualified> alternatives) {
                J.CompilationUnit cu = getCursor().firstEnclosingOrThrow(J.CompilationUnit.class);
                Map<String, Set<String>> namesInUse = typeNamesInUse(cu, declaredTypes);
                // Member types are in scope in subclasses too
                Set<String> visited = new HashSet<>();
                for (Cursor c = getCursor(); c != null; c = c.getParent()) {
                    if (c.getValue() instanceof J.ClassDeclaration) {
                        addMemberTypes(((J.ClassDeclaration) c.getValue()).getType(), declaredTypes, namesInUse, visited);
                    } else if (c.getValue() instanceof J.NewClass && ((J.NewClass) c.getValue()).getBody() != null) {
                        TypeTree clazz = ((J.NewClass) c.getValue()).getClazz();
                        addMemberTypes(TypeUtils.asFullyQualified(clazz == null ? null : clazz.getType()), declaredTypes, namesInUse, visited);
                    }
                }
                Map<JavaType.FullyQualified, String> names = new HashMap<>();
                Set<String> claimed = new HashSet<>();
                // A nested type is written as `Outer.Inner`, importing `Outer`, so that is the type whose name must be free.
                // First the types that need no import, so that one of them keeps its simple name in a clash.
                List<JavaType.FullyQualified> importsLast = new ArrayList<>(alternatives);
                importsLast.sort(Comparator.comparing(type -> !needsNoImport(cu, topLevel(type))));
                for (JavaType.FullyQualified type : importsLast) {
                    JavaType.FullyQualified topLevel = topLevel(type);
                    if (isSimpleNameFree(topLevel, namesInUse, claimed)) {
                        maybeAddImport(topLevel.getFullyQualifiedName());
                        names.put(type, type.getClassName());
                        claimed.add(simpleName(topLevel.getFullyQualifiedName()));
                    } else {
                        names.put(type, toFullyQualifiedName(type.getFullyQualifiedName()));
                    }
                }

                J.VariableDeclarations parameter = aCatch.getParameter().getTree();
                TypeTree original = parameter.getTypeExpression();
                Space prefix = original == null ? Space.EMPTY : original.getPrefix();
                TypeTree typeExpression;
                if (alternatives.size() == 1) {
                    typeExpression = typeTree(names.get(alternatives.get(0)), alternatives.get(0));
                } else {
                    List<JRightPadded<NameTree>> padded = new ArrayList<>();
                    for (int i = 0; i < alternatives.size(); i++) {
                        JavaType.FullyQualified type = alternatives.get(i);
                        NameTree name = typeTree(names.get(type), type).withPrefix(i == 0 ? Space.EMPTY : Space.SINGLE_SPACE);
                        padded.add(JRightPadded.build(name).withAfter(i == alternatives.size() - 1 ? Space.EMPTY : Space.SINGLE_SPACE));
                    }
                    typeExpression = new J.MultiCatch(Tree.randomId(), Space.EMPTY, Markers.EMPTY, padded);
                }
                JavaType.FullyQualified parameterType = upperBound(alternatives);
                J.VariableDeclarations newParameter = parameter
                        .withTypeExpression(typeExpression.withPrefix(prefix))
                        .withVariables(ListUtils.map(parameter.getVariables(), v -> {
                            J.VariableDeclarations.NamedVariable typed = v.withType(parameterType);
                            return typed.withName(typed.getName().withType(parameterType).withFieldType(typed.getVariableType()));
                        }));
                String name = parameterName(aCatch);
                J.VariableDeclarations.NamedVariable newVariable = newParameter.getVariables().get(0);
                J.Block body = (J.Block) new JavaIsoVisitor<Integer>() {
                    @Override
                    public J.Identifier visitIdentifier(J.Identifier identifier, Integer p) {
                        if (identifier.getSimpleName().equals(name) && TypeUtils.isOfClassType(identifier.getType(), JAVA_LANG_EXCEPTION)) {
                            return identifier.withType(parameterType).withFieldType(newVariable.getVariableType());
                        }
                        return identifier;
                    }
                }.visitNonNull(aCatch.getBody(), 0);
                return aCatch.withParameter(aCatch.getParameter().withTree(newParameter)).withBody(body);
            }

            private <T extends TypeTree & Expression> TypeTree typeTree(String name, JavaType.FullyQualified type) {
                T tree = TypeTree.build(name);
                return (TypeTree) withOwnerTypes(tree, type);
            }

            // Types `Outer` in `Outer.Inner`, so that adding the import of `Outer` sees it used
            private Expression withOwnerTypes(Expression tree, JavaType.@Nullable FullyQualified type) {
                if (type == null) {
                    return tree;
                }
                if (tree instanceof J.FieldAccess) {
                    J.FieldAccess fieldAccess = (J.FieldAccess) tree;
                    return fieldAccess
                            .withTarget(withOwnerTypes(fieldAccess.getTarget(), type.getOwningClass()))
                            .withName(fieldAccess.getName().withType(type))
                            .withType(type);
                }
                return tree.withType(type);
            }
        };
        // Only Java has checked exceptions
        return Preconditions.check(Preconditions.and(new JavaFileChecker<>(), new UsesType<>(JAVA_LANG_EXCEPTION, false)), visitor);
    }

    private static String parameterName(J.Try.Catch aCatch) {
        return aCatch.getParameter().getTree().getVariables().get(0).getSimpleName();
    }

    /**
     * @return the types the catches catch, or null when one of them is unknown.
     */
    private static @Nullable List<JavaType> caughtTypes(List<J.Try.Catch> catches) {
        List<JavaType> caught = new ArrayList<>();
        for (J.Try.Catch c : catches) {
            JavaType type = c.getParameter().getType();
            if (type instanceof JavaType.MultiCatch) {
                caught.addAll(((JavaType.MultiCatch) type).getThrowableTypes());
            } else if (type instanceof JavaType.FullyQualified && !(type instanceof JavaType.Unknown)) {
                caught.add(type);
            } else {
                return null;
            }
        }
        return caught;
    }

    private static JavaType.FullyQualified runtimeExceptionType(List<JavaType> thrown, @Nullable JavaType exception) {
        for (JavaType type : thrown) {
            for (JavaType.FullyQualified t = TypeUtils.asFullyQualified(type); t != null; t = t.getSupertype()) {
                if (JAVA_LANG_RUNTIME_EXCEPTION.equals(t.getFullyQualifiedName())) {
                    return t;
                }
            }
        }
        // Not in the type hierarchy of what is thrown, so built on the caught `Exception`
        return new JavaType.Class(null, Flag.Public.getBitMask(), JAVA_LANG_RUNTIME_EXCEPTION, JavaType.FullyQualified.Kind.Class,
                null, TypeUtils.asFullyQualified(exception), null, null, null, null, null);
    }

    /**
     * @return the methods of this name in the types and their supertypes, or null when a type is unknown.
     */
    private static @Nullable List<JavaType.Method> methodsIn(List<JavaType.@Nullable FullyQualified> types, String name) {
        Set<String> visited = new HashSet<>();
        List<JavaType.Method> methods = new ArrayList<>();
        for (JavaType.FullyQualified type : types) {
            if (type == null) {
                return null;
            }
            methods.addAll(methodsNamed(type, name, visited));
        }
        return methods;
    }

    private static List<JavaType.Method> methodsNamed(JavaType.@Nullable FullyQualified type, String name, Set<String> visited) {
        List<JavaType.Method> methods = new ArrayList<>();
        if (type == null || !visited.add(type.getFullyQualifiedName())) {
            return methods;
        }
        for (JavaType.Method method : type.getMethods()) {
            if (name.equals(method.getName())) {
                methods.add(method);
            }
        }
        if (!"<constructor>".equals(name)) {
            methods.addAll(methodsNamed(type.getSupertype(), name, visited));
            for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
                methods.addAll(methodsNamed(anInterface, name, visited));
            }
        }
        return methods;
    }

    private static boolean containsTypeVariable(@Nullable JavaType type, Set<JavaType> visited) {
        if (type == null || !visited.add(type)) {
            return false;
        }
        if (type instanceof JavaType.GenericTypeVariable) {
            return true;
        }
        if (type instanceof JavaType.Array) {
            return containsTypeVariable(((JavaType.Array) type).getElemType(), visited);
        }
        if (type instanceof JavaType.Parameterized) {
            for (JavaType parameter : ((JavaType.Parameterized) type).getTypeParameters()) {
                if (containsTypeVariable(parameter, visited)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The superclass javac types a multi-catch parameter as.
     */
    private static JavaType.FullyQualified upperBound(List<JavaType.FullyQualified> alternatives) {
        for (JavaType.FullyQualified bound = alternatives.get(0); bound != null; bound = bound.getSupertype()) {
            JavaType.FullyQualified candidate = bound;
            if (alternatives.stream().allMatch(type -> TypeUtils.isAssignableTo(candidate, type))) {
                return bound;
            }
        }
        return alternatives.get(0);
    }

    private static boolean isAssignableToAny(JavaType type, List<JavaType> targets) {
        return targets.stream().anyMatch(target -> TypeUtils.isAssignableTo(target, type));
    }

    /**
     * Drops duplicates and the types that are subtypes of another one, as a multi-catch can't hold related types.
     */
    private static List<JavaType.FullyQualified> mostGeneral(List<JavaType.FullyQualified> types) {
        Map<String, JavaType.FullyQualified> byName = new LinkedHashMap<>();
        for (JavaType.FullyQualified type : types) {
            byName.putIfAbsent(type.getFullyQualifiedName(), type);
        }
        List<JavaType.FullyQualified> result = new ArrayList<>();
        for (JavaType.FullyQualified type : byName.values()) {
            if (byName.values().stream().noneMatch(other -> other != type && TypeUtils.isAssignableTo(other, type))) {
                result.add(type);
            }
        }
        return result;
    }

    private static String simpleName(String fqn) {
        return fqn.substring(Math.max(fqn.lastIndexOf('.'), fqn.lastIndexOf('$')) + 1);
    }

    private static JavaType.FullyQualified topLevel(JavaType.FullyQualified type) {
        JavaType.FullyQualified topLevel = type;
        while (topLevel.getOwningClass() != null) {
            topLevel = topLevel.getOwningClass();
        }
        return topLevel;
    }

    private static boolean needsNoImport(J.CompilationUnit cu, JavaType.FullyQualified type) {
        String packageName = type.getPackageName();
        return "java.lang".equals(packageName) || packageName.equals(packageName(cu));
    }

    private static String packageName(J.CompilationUnit cu) {
        return cu.getPackageDeclaration() == null ? "" : cu.getPackageDeclaration().getPackageName();
    }

    /**
     * Adds the member types that the type and its supertypes declare.
     */
    private static void addMemberTypes(JavaType.@Nullable FullyQualified type, DeclaredTypes declaredTypes,
            Map<String, Set<String>> names, Set<String> visited) {
        if (type == null || !visited.add(type.getFullyQualifiedName())) {
            return;
        }
        for (String member : declaredTypes.memberTypes.getOrDefault(type.getFullyQualifiedName(), emptySet())) {
            names.computeIfAbsent(member, k -> new HashSet<>()).add(toFullyQualifiedName(type.getFullyQualifiedName() + "." + member));
        }
        addMemberTypes(type.getSupertype(), declaredTypes, names, visited);
        for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
            addMemberTypes(anInterface, declaredTypes, names, visited);
        }
    }

    private static boolean isSimpleNameFree(JavaType.FullyQualified type, Map<String, Set<String>> namesInUse, Set<String> claimed) {
        String simpleName = simpleName(type.getFullyQualifiedName());
        Set<String> fqns = namesInUse.get(simpleName);
        return !claimed.contains(simpleName) &&
                (fqns == null || fqns.equals(singleton(toFullyQualifiedName(type.getFullyQualifiedName()))));
    }

    /**
     * The fully qualified names of the types a simple name may already stand for in this compilation unit:
     * its imports, the types of its package, the types it declares and the types it uses.
     */
    private static Map<String, Set<String>> typeNamesInUse(J.CompilationUnit cu, DeclaredTypes declaredTypes) {
        Map<String, Set<String>> names = new HashMap<>();
        Set<String> packages = new HashSet<>();
        packages.add(packageName(cu));
        for (J.Import anImport : cu.getImports()) {
            if (anImport.isStatic()) {
                continue;
            }
            if ("*".equals(anImport.getQualid().getSimpleName())) {
                packages.add(anImport.getPackageName());
            } else {
                names.computeIfAbsent(anImport.getQualid().getSimpleName(), k -> new HashSet<>())
                        .add(toFullyQualifiedName(anImport.getTypeName()));
            }
        }
        List<String> packageTypes = new ArrayList<>();
        for (String pkg : packages) {
            packageTypes.addAll(declaredTypes.typesByPackage.getOrDefault(pkg, emptySet()));
        }
        if (packages.size() > 1) {
            // Types imported on demand from the classpath
            for (JavaType.FullyQualified type : cu.getMarkers().findFirst(JavaSourceSet.class)
                    .map(JavaSourceSet::getClasspath).orElse(emptyList())) {
                if (type.getOwningClass() == null && packages.contains(type.getPackageName())) {
                    packageTypes.add(type.getFullyQualifiedName());
                }
            }
        }
        for (String fqn : packageTypes) {
            names.computeIfAbsent(simpleName(fqn), k -> new HashSet<>()).add(toFullyQualifiedName(fqn));
        }
        new JavaIsoVisitor<Map<String, Set<String>>>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, Map<String, Set<String>> n) {
                if (classDecl.getType() != null) {
                    n.computeIfAbsent(classDecl.getSimpleName(), k -> new HashSet<>())
                            .add(toFullyQualifiedName(classDecl.getType().getFullyQualifiedName()));
                }
                return super.visitClassDeclaration(classDecl, n);
            }
        }.visit(cu, names);
        for (JavaType type : cu.getTypesInUse().getTypesInUse()) {
            if (type instanceof JavaType.GenericTypeVariable) {
                names.computeIfAbsent(((JavaType.GenericTypeVariable) type).getName(), k -> new HashSet<>()).add("<type variable>");
                continue;
            }
            JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
            if (fq != null && !(fq instanceof JavaType.Unknown)) {
                names.computeIfAbsent(simpleName(fq.getFullyQualifiedName()), k -> new HashSet<>())
                        .add(toFullyQualifiedName(fq.getFullyQualifiedName()));
            }
        }
        return names;
    }

    /**
     * Computes the exceptions that statements can throw to an enclosing `try`, from the exceptions that the methods
     * and constructors they call declare, the `throw` statements and the resources they close. Code in lambdas and
     * local or anonymous classes is not run there, and what a nested `try` catches doesn't reach the enclosing one.
     */
    static class ThrownExceptions extends JavaIsoVisitor<List<JavaType>> {
        private static final MethodMatcher CLASS_NEW_INSTANCE = new MethodMatcher("java.lang.Class newInstance()");

        private boolean indeterminate;

        /**
         * Whether the method may throw checked exceptions it doesn't declare: a Lombok `@SneakyThrows` method
         * compiled from source, or a method of a Kotlin, Scala or Groovy class, which have no checked exceptions.
         */
        private static boolean isSneaky(JavaType.Method method) {
            if (method.getAnnotations().stream().anyMatch(annotation -> TypeUtils.isOfClassType(annotation, "lombok.SneakyThrows"))) {
                return true;
            }
            for (JavaType.FullyQualified annotation : method.getDeclaringType().getAnnotations()) {
                String name = annotation.getFullyQualifiedName();
                if ("kotlin.Metadata".equals(name) || name.startsWith("scala.reflect.Scala")) {
                    return true;
                }
            }
            return TypeUtils.isAssignableTo("groovy.lang.GroovyObject", method.getDeclaringType());
        }

        private static boolean completesAbruptly(J.Block block) {
            return new JavaIsoVisitor<AtomicBoolean>() {
                @Override
                public J preVisit(J tree, AtomicBoolean found) {
                    if (tree instanceof J.Return || tree instanceof J.Throw || tree instanceof J.Break || tree instanceof J.Continue) {
                        found.set(true);
                    }
                    if (tree instanceof J.Lambda || tree instanceof J.ClassDeclaration || tree instanceof J.NewClass && ((J.NewClass) tree).getBody() != null) {
                        stopAfterPreVisit();
                    }
                    return tree;
                }
            }.reduce(block, new AtomicBoolean()).get();
        }

        /**
         * @return the exceptions the block and the resources of the `try` can throw, or null when they can't be determined.
         */
        @Nullable
        List<JavaType> ofTryBlock(J.Try aTry) {
            List<JavaType> thrown = new ArrayList<>();
            addTryBlock(aTry, thrown);
            return indeterminate ? null : thrown;
        }

        private void addTryBlock(J.Try aTry, List<JavaType> thrown) {
            if (aTry.getResources() != null) {
                for (J.Try.Resource resource : aTry.getResources()) {
                    visit(resource, thrown);
                    addClosedBy(TypeUtils.asFullyQualified(resource.getVariableDeclarations().getType()), thrown);
                }
            }
            visit(aTry.getBody(), thrown);
        }

        private void addClosedBy(JavaType.@Nullable FullyQualified type, List<JavaType> thrown) {
            JavaType.Method close = TypeUtils.findDeclaredMethod(type, "close", emptyList()).orElse(null);
            if (close == null || close.getDeclaringType().getKind() != JavaType.FullyQualified.Kind.Interface) {
                addCalled(close, thrown);
                return;
            }
            // An interface inheriting several `close()` methods throws only what all of them declare
            List<JavaType.Method> closes = new ArrayList<>();
            for (JavaType.Method method : methodsNamed(type, "close", new HashSet<>())) {
                if (method.getParameterTypes().isEmpty()) {
                    if (isSneaky(method)) {
                        indeterminate = true;
                    }
                    closes.add(method);
                }
            }
            for (JavaType.Method method : closes) {
                for (JavaType exception : method.getThrownExceptions()) {
                    if (closes.stream().allMatch(other -> isAssignableToAny(exception, other.getThrownExceptions()))) {
                        thrown.add(exception);
                    }
                }
            }
        }

        private void addCalled(JavaType.@Nullable Method method, List<JavaType> thrown) {
            if (method == null || isSneaky(method)) {
                indeterminate = true;
            } else {
                thrown.addAll(method.getThrownExceptions());
            }
        }

        @Override
        public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, List<JavaType> thrown) {
            if (CLASS_NEW_INSTANCE.matches(method.getMethodType())) {
                // Throws the checked exceptions of the constructor it calls without declaring them
                indeterminate = true;
            }
            addCalled(method.getMethodType(), thrown);
            return super.visitMethodInvocation(method, thrown);
        }

        @Override
        public J.NewClass visitNewClass(J.NewClass newClass, List<JavaType> thrown) {
            addCalled(newClass.getConstructorType(), thrown);
            // The constructor of an anonymous class calls one of its supertype's
            if (newClass.getBody() != null && newClass.getConstructorType() != null &&
                    methodsNamed(newClass.getConstructorType().getDeclaringType().getSupertype(), "<constructor>", new HashSet<>())
                            .stream().anyMatch(ThrownExceptions::isSneaky)) {
                indeterminate = true;
            }
            visit(newClass.getEnclosing(), thrown);
            for (Expression argument : newClass.getArguments()) {
                visit(argument, thrown);
            }
            if (newClass.getBody() != null) {
                // An anonymous class's methods run when they are called, but its initializers run here
                for (Statement statement : newClass.getBody().getStatements()) {
                    if (statement instanceof J.Block && !((J.Block) statement).isStatic() ||
                            statement instanceof J.VariableDeclarations && !((J.VariableDeclarations) statement).hasModifier(J.Modifier.Type.Static)) {
                        visit(statement, thrown);
                    }
                }
            }
            return newClass;
        }

        @Override
        public J.Throw visitThrow(J.Throw thrown, List<JavaType> exceptions) {
            JavaType type = thrown.getException().getType();
            if (thrown.getException() instanceof J.Identifier) {
                // Rethrowing a multi-catch parameter throws its alternatives, though it is typed as their upper bound
                String name = ((J.Identifier) thrown.getException()).getSimpleName();
                for (Cursor c = getCursor(); c != null; c = c.getParent()) {
                    if (c.getValue() instanceof J.Try.Catch) {
                        J.VariableDeclarations parameter = ((J.Try.Catch) c.getValue()).getParameter().getTree();
                        if (parameter.getVariables().get(0).getSimpleName().equals(name)) {
                            if (parameter.getTypeExpression() instanceof J.MultiCatch) {
                                type = parameter.getTypeExpression().getType();
                            }
                            break;
                        }
                    }
                }
            }
            if (type instanceof JavaType.MultiCatch) {
                exceptions.addAll(((JavaType.MultiCatch) type).getThrowableTypes());
            } else if (type == null) {
                indeterminate = true;
            } else {
                exceptions.add(type);
            }
            return super.visitThrow(thrown, exceptions);
        }

        @Override
        public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, List<JavaType> thrown) {
            if (multiVariable.getLeadingAnnotations().stream().anyMatch(annotation -> TypeUtils.isOfClassType(annotation.getType(), "lombok.Cleanup"))) {
                // Lombok closes the variable in code that isn't in the tree
                indeterminate = true;
            }
            return super.visitVariableDeclarations(multiVariable, thrown);
        }

        @Override
        public J.Lambda visitLambda(J.Lambda lambda, List<JavaType> thrown) {
            return lambda;
        }

        @Override
        public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, List<JavaType> thrown) {
            return classDecl;
        }

        @Override
        public J.Try visitTry(J.Try tryable, List<JavaType> thrown) {
            List<JavaType> fromBlock = new ArrayList<>();
            addTryBlock(tryable, fromBlock);
            List<JavaType> caught = caughtTypes(tryable.getCatches());
            if (caught == null) {
                indeterminate = true;
                return tryable;
            }
            for (JavaType exception : fromBlock) {
                if (!isAssignableToAny(exception, caught)) {
                    thrown.add(exception);
                }
            }
            for (J.Try.Catch c : tryable.getCatches()) {
                visit(c, thrown);
            }
            if (tryable.getFinally() != null && completesAbruptly(tryable.getFinally())) {
                // A `finally` that returns or jumps discards the exceptions of the block and the catches
                indeterminate = true;
            }
            visit(tryable.getFinally(), thrown);
            return tryable;
        }
    }
}
