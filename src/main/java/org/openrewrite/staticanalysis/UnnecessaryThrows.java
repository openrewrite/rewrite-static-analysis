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
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.ScanningRecipe;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.internal.StringUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.JavadocVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Generated;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.*;

import static org.openrewrite.java.tree.J.Modifier.Type.*;

public class UnnecessaryThrows extends ScanningRecipe<UnnecessaryThrows.Accumulator> {

    @Getter
    final String displayName = "Unnecessary throws";

    @Getter
    final String description = "Remove unnecessary `throws` declarations. This recipe " +
            "will only remove unused, checked exceptions from a method when nothing else in the repository " +
            "depends on them: no call in another source file inside a `try` that catches a related checked " +
            "exception, no `close()` of a try-with-resources that catches one, no lambda or method reference whose " +
            "functional interface infers the exception through a generic `throws E`, no Mockito or EasyMock stubbing " +
            "that throws from it, and no method that overrides or hides it while still declaring a checked exception, " +
            "using `@SneakyThrows`, or written in another JVM language. Callers in the same source file that " +
            "catch the removed exception are cleaned up along with it, as are statements that only the removed " +
            "catch made reachable. A method that something depends on " +
            "only loses an exception that a supertype in the same `throws` clause already covers, as " +
            "`FileNotFoundException` in `throws IOException, FileNotFoundException`, unless a JavaDoc `@throws` " +
            "tag names it. Code outside the repository is not seen, so on a published library a caller that " +
            "catches the exception or a subclass that overrides the method while declaring it no longer compiles.\n\n" +
            "The `throws` declaration is also retained:\n" +
            "\n" +
            " - When an overridden method declares the same exception, or a non-`private`, non-`static`, " +
            "non-`final` method documents it via a JavaDoc `@throws` tag.\n" +
            " - When the method body contains a call whose type does not fully resolve, because such a " +
            "call may throw the exception.\n\n" +
            "When a `throws` declaration is removed, any `@throws` or `@exception` " +
            "JavaDoc tag documenting that exception is removed along with it, so that " +
            "the documentation does not describe an exception the method no longer declares.\n\n" +
            "Declaring exceptions that are never thrown misleads callers into " +
            "writing unnecessary error-handling code and obscures the method's " +
            "true behavior.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1130");

    public static class Accumulator {
        // Whether the scanner ran, and whether it saw only the file being edited
        boolean scanned;
        boolean fileLocal;

        // Method key -> catches that depend on the method's `throws`
        final Map<String, List<DependentCatch>> dependentCatches = new HashMap<>();

        // Methods whose whole `throws` is depended on in a way that retyping calls does not update
        final Set<String> pinned = new HashSet<>();

        void add(String key, @Nullable Path file, @Nullable List<JavaType> caught) {
            dependentCatches.computeIfAbsent(key, k -> new ArrayList<>()).add(new DependentCatch(file, caught));
        }

        boolean isDependedOn(JavaType.Method method, Path file, JavaType exception) {
            return isDependedOn(methodKey(method), file, exception) || isDependedOn(unresolvedKey(method.getName()), file, exception);
        }

        // A catch only depends on the exceptions it is related to. Retyping calls updates the catches of one file,
        // the declaring one, but not those of other files or of more than one.
        private boolean isDependedOn(String key, Path file, JavaType exception) {
            if (pinned.contains(key)) {
                return true;
            }
            Set<Path> files = new HashSet<>();
            for (DependentCatch d : dependentCatches.getOrDefault(key, emptyList())) {
                if (d.caught == null || d.caught.stream().anyMatch(c -> isRelatedType(c, exception))) {
                    if (d.file == null) {
                        return true;
                    }
                    files.add(d.file);
                }
            }
            return files.size() > 1 || files.size() == 1 && !files.contains(file) ||
                    keptCatches.getOrDefault(key, emptyList()).stream().anyMatch(k -> !k.file.equals(file) &&
                            k.caught.stream().anyMatch(c -> isRelatedType(c, exception) && !staysValid(k, c))) ||
                    overriders.getOrDefault(key, emptyList()).stream().anyMatch(o -> o.declared.stream().anyMatch(d ->
                            isRelatedType(d, exception) && removedFrom(o).stream().noneMatch(r -> TypeUtils.isOfType(r, d))));
        }

        // Method key -> catches of calls to it that other calls or `throw`s in their try may keep valid
        final Map<String, List<KeptCatch>> keptCatches = new HashMap<>();

        // A call only keeps a catch valid if its own `throws` can't lose anything
        private boolean staysValid(KeptCatch k, JavaType caught) {
            return k.thrown.stream().anyMatch(t -> isRelatedType(caught, t)) ||
                    k.calls.stream().anyMatch(call -> !removals.containsKey(methodKey(call)) &&
                            call.getThrownExceptions().stream().anyMatch(t -> isRelatedType(caught, t)));
        }

        // Method key -> overrides in Java that depend on the method's `throws` only while they keep one of their own
        final Map<String, List<Removal>> overriders = new HashMap<>();

        // Method key -> the methods with that key whose `throws` may lose exceptions
        final Map<String, List<Removal>> removals = new HashMap<>();

        final Map<Removal, Set<JavaType.FullyQualified>> removed = new HashMap<>();

        // Method key -> the files that declare it. More than one means modules declare a class of the same name.
        final Map<String, Set<Path>> declaringFiles = new HashMap<>();

        Set<JavaType.FullyQualified> removedFrom(Removal removal) {
            Set<JavaType.FullyQualified> unused = removedFromThisCopy(removal);
            String key = methodKey(removal.type);
            Set<Path> files = declaringFiles.getOrDefault(key, emptySet());
            if (files.size() < 2 || unused.isEmpty()) {
                return unused;
            }
            // A call's type doesn't say which copy it is of, so every copy loses only what all of them lose
            Set<JavaType.FullyQualified> common = new TreeSet<>(BY_NAME);
            common.addAll(unused);
            Set<Path> copies = new HashSet<>(singleton(removal.file));
            for (Removal other : removals.getOrDefault(key, emptyList())) {
                if (!other.file.equals(removal.file) && other.isCalledBy(removal.type)) {
                    common.retainAll(removedFromThisCopy(other));
                    copies.add(other.file);
                }
            }
            return copies.containsAll(files) ? common : emptySet();
        }

        private Set<JavaType.FullyQualified> removedFromThisCopy(Removal removal) {
            Set<JavaType.FullyQualified> result = removed.get(removal);
            if (result != null) {
                return result;
            }
            // A recursive call keeps what it throws
            removed.put(removal, emptySet());
            Set<JavaType.FullyQualified> unused = new TreeSet<>(BY_NAME);
            unused.addAll(removal.ifDependedOn);
            for (JavaType.FullyQualified exception : removal.ifIndependent) {
                if (!isDependedOn(removal.type, removal.file, exception)) {
                    unused.add(exception);
                }
            }
            List<JavaType> thrown = new ArrayList<>(removal.thrown);
            for (JavaType.Method call : removal.calls) {
                thrown.addAll(withoutRemoved(call).getThrownExceptions());
            }
            for (JavaType t : thrown) {
                unused.removeIf(c -> TypeUtils.isAssignableTo(c, t));
            }
            removed.put(removal, unused);
            return unused;
        }

        JavaType.Method withoutRemoved(JavaType.Method invoked) {
            Set<JavaType.FullyQualified> lost = new HashSet<>();
            for (Removal removal : removals.getOrDefault(methodKey(invoked), emptyList())) {
                if (removal.isCalledBy(invoked)) {
                    lost.addAll(removedFrom(removal));
                }
            }
            return withoutThrows(invoked, lost);
        }
    }

    @RequiredArgsConstructor
    static class DependentCatch {
        // Null when the catch depends on the method in every file
        final @Nullable Path file;

        // The caught types related to the call's exceptions, null when not known
        final @Nullable List<JavaType> caught;
    }

    @RequiredArgsConstructor
    static class KeptCatch {
        final Path file;

        // The caught types related to the call's exceptions, and the other calls and `throw`s in the try
        final List<JavaType> caught;
        final List<JavaType.Method> calls;
        final List<JavaType> thrown;
    }

    // A catch of either type is valid when the other may be thrown (JLS 11.2.3)
    private static boolean isRelatedType(JavaType caught, JavaType thrown) {
        return TypeUtils.isAssignableTo(caught, thrown) || TypeUtils.isAssignableTo(thrown, caught);
    }

    @RequiredArgsConstructor
    static class Removal {
        final UUID declaration;
        final Path file;
        final JavaType.Method type;

        // The checked exceptions it declares, what it may lose when nothing depends on its `throws`, and when
        // something does
        final Set<JavaType.FullyQualified> declared;
        final Set<JavaType.FullyQualified> ifIndependent;
        final Set<JavaType.FullyQualified> ifDependedOn;

        // What the body throws other than through calls, and its calls
        final List<JavaType> thrown;
        final List<JavaType.Method> calls;

        final MethodMatcher matcher;
        final List<MethodMatcher> overloads;
        final boolean matchByNameAndArity;

        boolean isCalledBy(JavaType.Method invoked) {
            return matcher.matches(invoked) || matchByNameAndArity && overloads.stream().noneMatch(o -> o.matches(invoked));
        }
    }

    private static final Comparator<JavaType.FullyQualified> BY_NAME = Comparator.comparing(JavaType.FullyQualified::getFullyQualifiedName);

    // Name and arity rather than the full signature: overloads only make the scan more conservative, and
    // a signature built from a declaration loses parameters typed by a type variable.
    private static String methodKey(JavaType.Method method) {
        return methodKey(method.getDeclaringType(), method.getName(), method.getParameterTypes().size());
    }

    private static String methodKey(JavaType.FullyQualified declaringType, String name, int arity) {
        return declaringType.getFullyQualifiedName() + "#" + name + "/" + arity;
    }

    // A call or method reference that does not resolve could be of any method with that name
    private static String unresolvedKey(String name) {
        return "?#" + name;
    }

    @Override
    public Accumulator getInitialValue(ExecutionContext ctx) {
        return new Accumulator();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Accumulator acc) {
        // Kotlin and Groovy sources are scanned too: their tests can stub Java methods
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public @Nullable J visit(@Nullable Tree tree, ExecutionContext ctx) {
                acc.scanned = true;
                return super.visit(tree, ctx);
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                JavaType.Method type = method.getMethodType();
                boolean resolved = TypeUtils.isWellFormedType(type);
                if (!resolved || !type.getThrownExceptions().isEmpty()) {
                    String key = resolved ? methodKey(type) : unresolvedKey(method.getSimpleName());
                    if (isStubbedToThrow(method)) {
                        // Mockito and EasyMock reject a checked exception that the stubbed method does not declare
                        acc.pinned.add(key);
                    } else {
                        addIfCaught(key, resolved ? type.getThrownExceptions() : null, false);
                    }
                }
                return super.visitMethodInvocation(method, ctx);
            }

            @Override
            public J.Try.Resource visitTryResource(J.Try.Resource tryResource, ExecutionContext ctx) {
                // The implicit `close()` has no invocation to retype, even in its own file
                for (JavaType.Method close : UnnecessaryCatch.closeMethods(tryResource)) {
                    if (!close.getThrownExceptions().isEmpty()) {
                        addIfCaught(methodKey(close), close.getThrownExceptions(), true);
                    }
                }
                return super.visitTryResource(tryResource, ctx);
            }

            @Override
            public J.MemberReference visitMemberReference(J.MemberReference memberRef, ExecutionContext ctx) {
                JavaType.Method type = memberRef.getMethodType();
                if (type == null) {
                    acc.pinned.add(unresolvedKey(memberRef.getReference().getSimpleName()));
                } else if (!type.getThrownExceptions().isEmpty() && mayInferThrows(getCursor())) {
                    acc.pinned.add(methodKey(type));
                }
                return super.visitMemberReference(memberRef, ctx);
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                JavaType.Method type = method.getMethodType();
                J.CompilationUnit cu = getCursor().firstEnclosing(J.CompilationUnit.class);
                boolean java = cu != null;
                // Only an override or a hiding static method that may throw a checked exception depends on the
                // `throws` of the method it overrides or hides, in any file, since retyping calls does not
                // update it. Outside Java, and with `@SneakyThrows`, it may throw one without declaring it.
                // Generated sources are scanned but never edited
                Removal removal = java && !cu.getMarkers().findFirst(Generated.class).isPresent() ? removal(method) : null;
                if (java && type != null && !type.getThrownExceptions().isEmpty()) {
                    acc.declaringFiles.computeIfAbsent(methodKey(type), k -> new HashSet<>()).add(sourcePath(getCursor()));
                }
                if (removal != null) {
                    acc.removals.computeIfAbsent(methodKey(removal.type), k -> new ArrayList<>()).add(removal);
                }
                if (type != null && !method.isConstructor() && !method.hasModifier(Private) &&
                        (!type.getThrownExceptions().isEmpty() || !java || isSneakyThrows(type))) {
                    // Every method of a supertype with this name and arity may be overridden here
                    addSupertypes(type.getDeclaringType(), type.getName(), type.getParameterTypes().size(), new HashSet<>(),
                            isSneakyThrows(type) ? null : removal);
                }
                return super.visitMethodDeclaration(method, ctx);
            }

            private @Nullable Removal removal(J.MethodDeclaration method) {
                JavaType.Method type = method.getMethodType();
                List<NameTree> declared = method.getThrows();
                if (type == null || declared == null || method.isAbstract() || method.isConstructor()) {
                    return null;
                }
                // Overrides in other files were not seen, so a method they could be of keeps its `throws`
                if (acc.fileLocal && !(method.hasModifier(Private) || method.hasModifier(Public) || method.hasModifier(Static) ||
                        method.hasModifier(Final) || type.getDeclaringType().getFlags().contains(Flag.Final))) {
                    return null;
                }

                Set<JavaType.FullyQualified> candidates = new TreeSet<>(BY_NAME);
                for (NameTree exception : declared) {
                    if (exception.getType() == null || exception.getType() instanceof JavaType.Unknown) {
                        return null;
                    }
                    if (exception.getType() instanceof JavaType.FullyQualified && !TypeUtils.isAssignableTo("java.lang.RuntimeException", exception.getType())) {
                        candidates.add(TypeUtils.asFullyQualified(exception.getType()));
                    }
                }
                if (candidates.isEmpty()) {
                    return null;
                }

                // Callers and overrides in other files, and pinned dependencies, can't be updated, so methods they
                // depend on only lose an exception that a supertype declared alongside it already covers.
                Set<JavaType.FullyQualified> ifDependedOn = new TreeSet<>(BY_NAME);
                for (JavaType.FullyQualified c : candidates) {
                    if (declared.stream().anyMatch(d -> !TypeUtils.isOfType(d.getType(), c) && TypeUtils.isAssignableTo(d.getType(), c))) {
                        ifDependedOn.add(c);
                    }
                }
                removeInheritedOrDocumented(method, ifDependedOn);
                Set<JavaType.FullyQualified> ifIndependent = new TreeSet<>(BY_NAME);
                ifIndependent.addAll(candidates);
                if (!(type.getDeclaringType().getFlags().contains(Flag.Final) ||
                        method.hasModifier(Static) || method.hasModifier(Private) || method.hasModifier(Final))) {
                    removeInheritedOrDocumented(method, ifIndependent);
                }
                if (ifIndependent.isEmpty() && ifDependedOn.isEmpty()) {
                    return null;
                }

                List<JavaType> thrown = new ArrayList<>();
                List<JavaType.Method> calls = new ArrayList<>();
                boolean unknown = new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, AtomicBoolean unknown) {
                        // Lombok's `@Cleanup` closes the variable in a generated `finally`, a call the LST doesn't show
                        if (multiVariable.getLeadingAnnotations().stream().anyMatch(a -> "Cleanup".equals(a.getSimpleName()))) {
                            unknown.set(true);
                        }
                        return super.visitVariableDeclarations(multiVariable, unknown);
                    }

                    @Override
                    public J.Try.Resource visitTryResource(J.Try.Resource tryResource, AtomicBoolean unknown) {
                        // A resource is closed implicitly at the end of the block, so its close() is a call
                        // site. It is commonly inherited, so it has to be looked up through the supertypes.
                        Optional<JavaType.Method> close = UnnecessaryCatch.closeMethod(tryResource);
                        if (close.isPresent()) {
                            add(close.get(), thrown, unknown);
                        } else {
                            unknown.set(true);
                        }
                        return super.visitTryResource(tryResource, unknown);
                    }

                    @Override
                    public J.Throw visitThrow(J.Throw aThrow, AtomicBoolean unknown) {
                        JavaType exception = aThrow.getException().getType();
                        if (TypeUtils.isWellFormedType(exception)) {
                            thrown.add(exception);
                        } else {
                            unknown.set(true);
                        }
                        return super.visitThrow(aThrow, unknown);
                    }

                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation invocation, AtomicBoolean unknown) {
                        if (add(invocation.getMethodType(), null, unknown) && !invocation.getMethodType().getThrownExceptions().isEmpty()) {
                            calls.add(invocation.getMethodType());
                        }
                        return super.visitMethodInvocation(invocation, unknown);
                    }

                    @Override
                    public J.NewClass visitNewClass(J.NewClass newClass, AtomicBoolean unknown) {
                        add(newClass.getConstructorType(), thrown, unknown);
                        return super.visitNewClass(newClass, unknown);
                    }

                    // A call site that does not fully resolve is indistinguishable from one that throws
                    // nothing, so it counts as possibly throwing every candidate. `isWellFormedType` does
                    // not reach a method's thrown exceptions, which are checked here.
                    private boolean add(JavaType.@Nullable Method called, @Nullable List<JavaType> to, AtomicBoolean unknown) {
                        if (!TypeUtils.isWellFormedType(called) || isSneakyThrows(called)) {
                            unknown.set(true);
                            return false;
                        }
                        for (JavaType thrownException : called.getThrownExceptions()) {
                            // A `throws E` is not substituted at the call, so it may be any candidate
                            if (!TypeUtils.isWellFormedType(thrownException) || thrownException instanceof JavaType.GenericTypeVariable) {
                                unknown.set(true);
                                return false;
                            }
                        }
                        if (to != null) {
                            to.addAll(called.getThrownExceptions());
                        }
                        return true;
                    }
                }.reduce(method, new AtomicBoolean(), getCursor().getParentOrThrow()).get();
                if (unknown) {
                    return null;
                }

                // `MethodMatcher` misses calls of a method taking a `T`, so also match a call with the same name
                // and arity that no other overload matches. That only works when no other overload takes a `T`
                // too; otherwise calls of a method taking a `T` can't be retyped, so its `throws` stays.
                List<MethodMatcher> overloads = new ArrayList<>();
                boolean overloadTakesTypeVariable = false;
                for (JavaType.Method other : type.getDeclaringType().getMethods()) {
                    if (hasSameNameAndArity(other, type) && !TypeUtils.isOfType(other, type)) {
                        overloads.add(new MethodMatcher(other));
                        overloadTakesTypeVariable |= takesTypeVariable(other);
                    }
                }
                if (overloadTakesTypeVariable && takesTypeVariable(type)) {
                    return null;
                }
                return new Removal(method.getId(), sourcePath(getCursor()), type, candidates, ifIndependent, ifDependedOn,
                        thrown, calls, new MethodMatcher(method), overloads, !overloadTakesTypeVariable);
            }

            // An exception the overridden method declares, or a JavaDoc `@throws` tag names, stays
            private void removeInheritedOrDocumented(J.MethodDeclaration method, Set<JavaType.FullyQualified> candidates) {
                TypeUtils.findOverriddenMethod(method.getMethodType())
                        .ifPresent(base -> base.getThrownExceptions().forEach(e -> {
                            if (e instanceof JavaType.FullyQualified) {
                                candidates.remove(e);
                            }
                        }));
                if (!candidates.isEmpty()) {
                    new JavaVisitor<Set<JavaType.FullyQualified>>() {
                        @Override
                        protected JavadocVisitor<Set<JavaType.FullyQualified>> getJavadocVisitor() {
                            return new JavadocVisitor<Set<JavaType.FullyQualified>>(this) {
                                @Override
                                public Javadoc visitThrows(Javadoc.Throws aThrows, Set<JavaType.FullyQualified> candidates) {
                                    if (aThrows.getExceptionName() instanceof TypeTree) {
                                        JavaType.FullyQualified exceptionType = TypeUtils.asFullyQualified(((TypeTree) aThrows.getExceptionName()).getType());
                                        if (exceptionType != null) {
                                            candidates.remove(exceptionType);
                                        }
                                    }
                                    return super.visitThrows(aThrows, candidates);
                                }
                            };
                        }
                    }.visit(method, candidates);
                }
            }

            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                // A method inherited from the superclass, which may be outside the repository, implements the
                // methods of the class's interfaces that it matches
                JavaType.FullyQualified type = classDecl.getType();
                if (type != null && !type.getInterfaces().isEmpty()) {
                    for (JavaType.FullyQualified s = type.getSupertype(); s != null; s = s.getSupertype()) {
                        for (JavaType.Method inherited : s.getMethods()) {
                            if (!inherited.getThrownExceptions().isEmpty()) {
                                Set<String> seen = new HashSet<>();
                                for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
                                    if (seen.add(anInterface.getFullyQualifiedName())) {
                                        acc.pinned.add(methodKey(anInterface, inherited.getName(), inherited.getParameterTypes().size()));
                                        addSupertypes(anInterface, inherited.getName(), inherited.getParameterTypes().size(), seen, null);
                                    }
                                }
                            }
                        }
                    }
                }
                return super.visitClassDeclaration(classDecl, ctx);
            }

            private void addSupertypes(JavaType.FullyQualified type, String name, int arity, Set<String> seen,
                                       @Nullable Removal overrider) {
                List<JavaType.FullyQualified> supertypes = new ArrayList<>(type.getInterfaces());
                if (type.getSupertype() != null) {
                    supertypes.add(type.getSupertype());
                }
                for (JavaType.FullyQualified supertype : supertypes) {
                    if (seen.add(supertype.getFullyQualifiedName())) {
                        String key = methodKey(supertype, name, arity);
                        if (overrider == null) {
                            acc.pinned.add(key);
                        } else {
                            acc.overriders.computeIfAbsent(key, k -> new ArrayList<>()).add(overrider);
                        }
                        addSupertypes(supertype, name, arity, seen, overrider);
                    }
                }
            }

            // Record a call inside a `try` that catches a checked type related to one of the thrown exceptions,
            // or to any exception when they are unknown
            private void addIfCaught(String key, @Nullable List<JavaType> thrown, boolean pin) {
                // UnnecessaryCatch doesn't see what a catch rethrows, so an outer catch it reaches can't be cleaned up
                boolean rethrown = false;
                Object child = getCursor().getValue();
                // A `try` or lambda outside the enclosing method or class can't catch the call or infer from it
                for (Cursor c = getCursor().getParentTreeCursor(); c.getValue() instanceof J &&
                        !(c.getValue() instanceof J.MethodDeclaration || c.getValue() instanceof J.ClassDeclaration);
                     child = c.getValue(), c = c.getParentTreeCursor()) {
                    if (c.getValue() instanceof J.Lambda) {
                        if (mayInferThrows(c)) {
                            acc.pinned.add(key);
                            return;
                        }
                        // A `try` outside the lambda doesn't catch the call
                        break;
                    }
                    // A catch or finally block is not covered by the catches of its own try
                    if (!(c.getValue() instanceof J.Try) ||
                            child != ((J.Try) c.getValue()).getBody() && !(child instanceof J.Try.Resource)) {
                        continue;
                    }
                    J.Try aTry = (J.Try) c.getValue();
                    // A catch that the `close()` of a resource needs stays as it is
                    if (catchesRelated(aTry, thrown) && (pin || !isNeededForClose(aTry, thrown))) {
                        Cursor tryCursor = c;
                        List<JavaType> caught = caughtRelated(aTry, thrown);
                        // UnnecessaryCatch leaves the catches of a try-with-resources and of a try it can't analyze
                        // alone, so callers in their own file can't be cleaned up either
                        if (pin || rethrown || aTry.getResources() != null || UnnecessaryCatch.thrownBy(aTry.getBody()) == null ||
                                UnnecessaryCatch.changesCompletion(tryCursor, aTry.withCatches(emptyList())) ||
                                aTry.getCatches().stream().anyMatch(aCatch -> isRelated(aCatch, thrown) && affectsOutside(aCatch, tryCursor))) {
                            acc.add(key, null, caught);
                        } else {
                            KeptCatch k = caught == null ? null : keptCatch(aTry, thrown, caught);
                            if (k == null) {
                                acc.add(key, sourcePath(getCursor()), caught);
                            } else {
                                acc.keptCatches.computeIfAbsent(key, x -> new ArrayList<>()).add(k);
                            }
                        }
                        // What a catch of a subtype leaves uncaught still reaches the enclosing tries and lambdas
                        if (catchesAll(aTry, thrown)) {
                            break;
                        }
                    }
                    // Rethrowing one of the thrown exceptions as the type it is caught as hides nothing
                    rethrown |= aTry.getCatches().stream().anyMatch(aCatch -> rethrowsParameter(aCatch) &&
                            !(thrown != null && UnnecessaryCatch.caughtTypes(aCatch).stream().allMatch(caught ->
                                    thrown.stream().anyMatch(t -> TypeUtils.isOfType(caught, t)))));
                }
            }

            // The caught types related to the thrown exceptions, null when one of them does not resolve
            private @Nullable List<JavaType> caughtRelated(J.Try aTry, @Nullable List<JavaType> thrown) {
                List<JavaType> caught = new ArrayList<>();
                for (J.Try.Catch aCatch : aTry.getCatches()) {
                    for (JavaType alternative : UnnecessaryCatch.caughtTypes(aCatch)) {
                        if (!TypeUtils.isWellFormedType(alternative)) {
                            return null;
                        }
                        if (isRelated(alternative, thrown)) {
                            caught.add(alternative);
                        }
                    }
                }
                return caught;
            }

            // The other calls and `throw`s in a try that may keep its related catches valid without this call
            private @Nullable KeptCatch keptCatch(J.Try aTry, @Nullable List<JavaType> thrown, List<JavaType> caught) {
                if (thrown == null) {
                    return null;
                }
                Object call = getCursor().getValue();
                List<JavaType.Method> calls = new ArrayList<>();
                List<JavaType> throwStatements = new ArrayList<>();
                AtomicBoolean nestedTry = new AtomicBoolean();
                new JavaIsoVisitor<Integer>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, Integer p) {
                        if (method != call && method.getMethodType() != null) {
                            calls.add(method.getMethodType());
                        }
                        return super.visitMethodInvocation(method, p);
                    }

                    @Override
                    public J.NewClass visitNewClass(J.NewClass newClass, Integer p) {
                        if (newClass.getMethodType() != null) {
                            calls.add(newClass.getMethodType());
                        }
                        visit(newClass.getEnclosing(), p);
                        for (Expression argument : newClass.getArguments()) {
                            visit(argument, p);
                        }
                        return newClass;
                    }

                    @Override
                    public J.Throw visitThrow(J.Throw aThrow, Integer p) {
                        throwStatements.add(aThrow.getException().getType());
                        return super.visitThrow(aThrow, p);
                    }

                    @Override
                    public J.Try visitTry(J.Try nested, Integer p) {
                        nestedTry.set(true);
                        return nested;
                    }

                    @Override
                    public J.Lambda visitLambda(J.Lambda lambda, Integer p) {
                        return lambda;
                    }

                    @Override
                    public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, Integer p) {
                        return classDecl;
                    }
                }.visit(aTry.getBody(), 0);
                if (nestedTry.get() || calls.isEmpty() && throwStatements.isEmpty()) {
                    return null;
                }
                return new KeptCatch(sourcePath(getCursor()), caught, calls, throwStatements);
            }

            private boolean rethrowsParameter(J.Try.Catch aCatch) {
                String name = aCatch.getParameter().getTree().getVariables().get(0).getSimpleName();
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Throw visitThrow(J.Throw aThrow, AtomicBoolean found) {
                        Expression thrown = aThrow.getException().unwrap();
                        found.set(found.get() || thrown instanceof J.Identifier && ((J.Identifier) thrown).getSimpleName().equals(name));
                        return aThrow;
                    }
                }.reduce(aCatch.getBody(), new AtomicBoolean()).get();
            }

            // A catch that rethrows its parameter passes it on to the enclosing tries
            private boolean catchesAll(J.Try aTry, @Nullable List<JavaType> thrown) {
                return thrown != null && thrown.stream().allMatch(t -> aTry.getCatches().stream().anyMatch(aCatch ->
                        !rethrowsParameter(aCatch) &&
                                UnnecessaryCatch.caughtTypes(aCatch).stream().anyMatch(a -> TypeUtils.isAssignableTo(a, t))));
            }

            // Whether every catch that the thrown exceptions keep valid would stay valid without them, because
            // the `close()` of a resource throws a related exception. That `close()` is pinned by such a catch.
            private boolean isNeededForClose(J.Try aTry, @Nullable List<JavaType> thrown) {
                if (aTry.getResources() == null) {
                    return false;
                }
                List<JavaType> closing = new ArrayList<>();
                for (J.Try.Resource resource : aTry.getResources()) {
                    UnnecessaryCatch.closeMethod(resource).ifPresent(close -> closing.addAll(
                            ListUtils.filter(close.getThrownExceptions(), JavaType.FullyQualified.class::isInstance)));
                }
                return aTry.getCatches().stream()
                        .flatMap(aCatch -> UnnecessaryCatch.caughtTypes(aCatch).stream())
                        .filter(alternative -> isRelated(alternative, thrown))
                        .allMatch(alternative -> TypeUtils.isWellFormedType(alternative) && isRelated(alternative, closing));
            }

            // `when(mock.m())..thenThrow(..)`, `doThrow(..)..when(mock).m()` and their BDDMockito and mockito-kotlin forms,
            // anywhere in the stubbing chain, and EasyMock's `expect(mock.m())..andThrow(..)` and
            // `mock.m(); expectLastCall()..andThrow(..)`
            private boolean isStubbedToThrow(J.MethodInvocation method) {
                if (method.getSelect() instanceof J.MethodInvocation && isNamed((J.MethodInvocation) method.getSelect(), "when", "whenever", "given")) {
                    for (Expression s = ((J.MethodInvocation) method.getSelect()).getSelect(); s instanceof J.MethodInvocation;
                         s = ((J.MethodInvocation) s).getSelect()) {
                        if (isNamed((J.MethodInvocation) s, "doThrow", "willThrow")) {
                            return true;
                        }
                    }
                }
                Cursor parent = getCursor().getParentTreeCursor();
                if (parent.getValue() instanceof J.MethodInvocation && isNamed((J.MethodInvocation) parent.getValue(), "when", "whenever", "given", "expect")) {
                    Object select = parent.getValue();
                    for (Cursor c = parent.getParentTreeCursor(); c.getValue() instanceof J.MethodInvocation &&
                            ((J.MethodInvocation) c.getValue()).getSelect() == select; c = c.getParentTreeCursor()) {
                        if (isNamed((J.MethodInvocation) c.getValue(), "thenThrow", "willThrow", "andThrow", "doThrow")) {
                            return true;
                        }
                        select = c.getValue();
                    }
                } else if (parent.getValue() instanceof J.Block) {
                    List<Statement> statements = ((J.Block) parent.getValue()).getStatements();
                    int next = statements.indexOf(method) + 1;
                    boolean andThrow = false;
                    for (Object s = next < statements.size() ? statements.get(next) : null; s instanceof J.MethodInvocation;
                         s = ((J.MethodInvocation) s).getSelect()) {
                        J.MethodInvocation call = (J.MethodInvocation) s;
                        andThrow |= isNamed(call, "andThrow");
                        if (!(call.getSelect() instanceof J.MethodInvocation)) {
                            return andThrow && isNamed(call, "expectLastCall");
                        }
                    }
                }
                return false;
            }

            private boolean isNamed(J.MethodInvocation method, String... names) {
                return Arrays.asList(names).contains(method.getSimpleName());
            }

            private boolean catchesRelated(J.Try aTry, @Nullable List<JavaType> thrown) {
                return aTry.getCatches().stream().anyMatch(aCatch -> isRelated(aCatch, thrown));
            }

            private boolean isRelated(J.Try.Catch aCatch, @Nullable List<JavaType> thrown) {
                return UnnecessaryCatch.caughtTypes(aCatch).stream().anyMatch(alternative -> isRelated(alternative, thrown));
            }

            // `catch (Exception e)` and `catch (Throwable t)` stay valid
            private boolean isRelated(JavaType alternative, @Nullable List<JavaType> thrown) {
                return !TypeUtils.isOfClassType(alternative, "java.lang.Exception") &&
                        !TypeUtils.isOfClassType(alternative, "java.lang.Throwable") &&
                        (thrown == null || !TypeUtils.isWellFormedType(alternative) ||
                                thrown.stream().anyMatch(t -> TypeUtils.isAssignableTo(alternative, t) || TypeUtils.isAssignableTo(t, alternative)));
            }

            // Removing the catch can break code outside its try: a `break` in it may be what makes later statements
            // reachable, and a checked exception it throws may be what a `throws E` inferred from a lambda depends
            // on, or an outer catch that UnnecessaryCatch can't remove in turn
            private boolean affectsOutside(J.Try.Catch aCatch, Cursor tryCursor) {
                List<JavaType> thrownByCatch = UnnecessaryCatch.thrownBy(aCatch.getBody());
                if (thrownByCatch == null || isOnlyWayOut(aCatch, tryCursor)) {
                    return true;
                }
                List<JavaType> checked = new ArrayList<>(thrownByCatch);
                checked.removeIf(t -> TypeUtils.isAssignableTo("java.lang.RuntimeException", t) || TypeUtils.isAssignableTo("java.lang.Error", t));
                Object child = tryCursor.getValue();
                for (Cursor c = tryCursor.getParentTreeCursor(); !checked.isEmpty() && c.getValue() instanceof J &&
                        !(c.getValue() instanceof J.MethodDeclaration || c.getValue() instanceof J.ClassDeclaration);
                     child = c.getValue(), c = c.getParentTreeCursor()) {
                    if (c.getValue() instanceof J.Lambda) {
                        return mayInferThrows(c);
                    }
                    if (!(c.getValue() instanceof J.Try) ||
                            child != ((J.Try) c.getValue()).getBody() && !(child instanceof J.Try.Resource)) {
                        continue;
                    }
                    J.Try outer = (J.Try) c.getValue();
                    for (J.Try.Catch outerCatch : outer.getCatches()) {
                        List<JavaType> caught = UnnecessaryCatch.caughtTypes(outerCatch);
                        // An outer catch that rethrows passes the exception on with a type that UnnecessaryCatch
                        // doesn't see, and one that is left with nothing to catch has to be removed in turn
                        if (rethrowsParameter(outerCatch) && checked.stream().anyMatch(t -> caught.stream().anyMatch(a ->
                                TypeUtils.isAssignableTo(a, t) || TypeUtils.isAssignableTo(t, a))) ||
                                isRelated(outerCatch, checked) && (outer.getResources() != null ||
                                        UnnecessaryCatch.thrownBy(outer.getBody()) == null || rethrowsCaught(outer.getBody(), aCatch) ||
                                        affectsOutside(outerCatch, c))) {
                            return true;
                        }
                        checked.removeIf(t -> caught.stream().anyMatch(a -> TypeUtils.isAssignableTo(a, t)));
                    }
                }
                return false;
            }

            // Whether a catch in the tree that stays rethrows its parameter, which UnnecessaryCatch takes for its
            // declared type
            private boolean rethrowsCaught(J tree, J.Try.Catch removed) {
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Try.Catch visitCatch(J.Try.Catch aCatch, AtomicBoolean found) {
                        found.set(found.get() || aCatch != removed && rethrowsParameter(aCatch));
                        return super.visitCatch(aCatch, found);
                    }
                }.reduce(tree, new AtomicBoolean()).get();
            }

            // Whether a `break` in the catch is the only way to reach the statements after the loop, `switch` or
            // labeled statement that it leaves
            private boolean isOnlyWayOut(J.Try.Catch aCatch, Cursor tryCursor) {
                if (!new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Break visitBreak(J.Break aBreak, AtomicBoolean found) {
                        found.set(true);
                        return aBreak;
                    }
                }.reduce(aCatch.getBody(), new AtomicBoolean()).get()) {
                    return false;
                }
                J.Try aTry = tryCursor.getValue();
                Object child = aTry;
                for (Cursor c = tryCursor.getParentTreeCursor(); c.getValue() instanceof J && !(c.getValue() instanceof J.Lambda ||
                        c.getValue() instanceof J.MethodDeclaration || c.getValue() instanceof J.ClassDeclaration);
                     child = c.getValue(), c = c.getParentTreeCursor()) {
                    if (c.getValue() instanceof Loop && UnnecessaryCatch.mayNotCompleteNormally(c.getValue())) {
                        return true;
                    }
                    List<Statement> statements = c.getValue() instanceof J.Block ? ((J.Block) c.getValue()).getStatements() :
                            c.getValue() instanceof J.Case ? ((J.Case) c.getValue()).getStatements() : emptyList();
                    if (statements.indexOf(child) < 0 || statements.indexOf(child) == statements.size() - 1) {
                        continue;
                    }
                    Statement withoutCatches = (Statement) new JavaIsoVisitor<Integer>() {
                        @Override
                        public J.Try visitTry(J.Try t, Integer p) {
                            return t == aTry ? t.withCatches(emptyList()) : super.visitTry(t, p);
                        }
                    }.visitNonNull((Statement) child, 0);
                    if (UnnecessaryCatch.canCompleteNormally((Statement) child) && !UnnecessaryCatch.canCompleteNormally(withoutCatches)) {
                        return true;
                    }
                }
                return false;
            }

            // Whether the `throws E` of the functional type of a lambda or method reference may be inferred from
            // its body, rather than fixed by a variable's type, a cast or a method's return type
            private boolean mayInferThrows(Cursor functional) {
                JavaType type = ((Expression) functional.getValue()).getType();
                Cursor target = functional.getParentTreeCursor();
                while (target.getValue() instanceof J.Parentheses) {
                    target = target.getParentTreeCursor();
                }
                Object value = target.getValue();
                boolean fixed = value instanceof J.VariableDeclarations.NamedVariable || value instanceof J.Assignment ||
                        value instanceof J.TypeCast || value instanceof J.Return && target.dropParentUntil(v ->
                        v instanceof J.Lambda || v instanceof J.MethodDeclaration).getValue() instanceof J.MethodDeclaration;
                return !(fixed && TypeUtils.isWellFormedType(type)) && UnnecessaryThrows.mayInferThrows(type);
            }
        };
    }

    // Whether a lambda or method reference of this functional type may infer a `throws E` from its body
    private static boolean mayInferThrows(@Nullable JavaType functionalType) {
        JavaType.FullyQualified type = TypeUtils.asFullyQualified(functionalType);
        if (type == null) {
            return true;
        }
        for (JavaType.Method method : type.getMethods()) {
            if (method.getThrownExceptions().stream().anyMatch(JavaType.GenericTypeVariable.class::isInstance)) {
                return true;
            }
        }
        return type.getInterfaces().stream().anyMatch(UnnecessaryThrows::mayInferThrows);
    }

    private static Path sourcePath(Cursor cursor) {
        return cursor.firstEnclosingOrThrow(JavaSourceFile.class).getSourcePath();
    }

    private static JavaType.Method withoutThrows(JavaType.Method method, Set<JavaType.FullyQualified> removed) {
        return method.withThrownExceptions(ListUtils.filter(method.getThrownExceptions(), t -> {
            JavaType.FullyQualified type = TypeUtils.asFullyQualified(t);
            return type == null || !removed.contains(type);
        }));
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Accumulator scanned) {
        // Sound only where the compiler enforces catch-or-declare: elsewhere a checked exception can be thrown
        // without any callee declaring it, so an undeclared exception is no evidence that the `throws` is unused.
        return Preconditions.check(new JavaFileChecker<>(), new JavaIsoVisitor<ExecutionContext>() {
            Accumulator acc = scanned;

            @Override
            public @Nullable J visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof JavaSourceFile && !scanned.scanned) {
                    // As a follow-up visitor, `doAfterVisit(new UnnecessaryThrows().getVisitor())`, there was no scan,
                    // so the file is all that is known
                    acc = new Accumulator();
                    acc.fileLocal = true;
                    getScanner(acc).visit(tree, ctx);
                }
                return super.visit(tree, ctx);
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = super.visitMethodInvocation(method, ctx);
                // In every file, so that later recipes, and UnnecessaryCatch, see what the call still throws
                JavaType.Method type = m.getMethodType();
                if (type == null || type.getThrownExceptions().isEmpty()) {
                    return m;
                }
                JavaType.Method retyped = acc.withoutRemoved(type);
                return retyped == type ? m : m.withMethodType(retyped).withName(m.getName().withType(retyped));
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                J.MethodDeclaration m = super.visitMethodDeclaration(method, ctx);
                JavaType.Method type = m.getMethodType();
                if (type == null) {
                    return m;
                }
                Set<JavaType.FullyQualified> unusedThrows = acc.removals.getOrDefault(methodKey(type), emptyList()).stream()
                        .filter(r -> r.declaration.equals(method.getId()))
                        .findFirst()
                        .map(acc::removedFrom)
                        .orElse(emptySet());
                if (unusedThrows.isEmpty()) {
                    return m;
                }

                JavaType.Method replacementMethodType = withoutThrows(type, unusedThrows);
                m = m.withThrows(ListUtils.map(m.getThrows(), t -> {
                            JavaType.FullyQualified thrown = TypeUtils.asFullyQualified(t.getType());
                            if (thrown != null && unusedThrows.contains(thrown)) {
                                maybeRemoveImport(thrown);
                                return null;
                            }
                            return t;
                        }))
                        .withMethodType(replacementMethodType)
                        .withName(m.getName().withType(replacementMethodType));

                // The `@throws` tags documenting the now-removed exceptions would otherwise
                // be left behind describing exceptions the method no longer declares.
                m = removeJavadocThrows(m, unusedThrows, ctx);

                // Only catches that no longer compile are removed; `catch (Exception e)` and
                // `catch (Throwable t)` remain valid, and removing those would alter behavior.
                doAfterVisit(new UnnecessaryCatch(false, false).getVisitor());
                return m;
            }

            /**
             * Drop the `@throws`/`@exception` tags documenting exceptions that were just removed from
             * the `throws` clause.
             */
            private J.MethodDeclaration removeJavadocThrows(J.MethodDeclaration m, Set<JavaType.FullyQualified> removed, ExecutionContext ctx) {
                if (m.getComments().stream().noneMatch(Javadoc.DocComment.class::isInstance)) {
                    return m;
                }
                Cursor parent = getCursor().getParentTreeCursor();
                return m.withComments(ListUtils.map(m.getComments(), c -> {
                    if (c instanceof Javadoc.DocComment) {
                        return (Comment) new RemoveThrowsTagVisitor(removed).visit((Javadoc.DocComment) c, ctx, parent);
                    }
                    return c;
                }));
            }
        });
    }

    private static boolean isSneakyThrows(JavaType.Method method) {
        return method.getAnnotations().stream().anyMatch(a -> TypeUtils.isOfClassType(a, "lombok.SneakyThrows"));
    }

    // Including `T[]` and `T...`
    private static boolean takesTypeVariable(JavaType.Method method) {
        for (JavaType parameter : method.getParameterTypes()) {
            while (parameter instanceof JavaType.Array) {
                parameter = ((JavaType.Array) parameter).getElemType();
            }
            if (parameter instanceof JavaType.GenericTypeVariable) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSameNameAndArity(JavaType.Method a, JavaType.Method b) {
        return a.getName().equals(b.getName()) && a.getParameterTypes().size() == b.getParameterTypes().size();
    }

    private static class RemoveThrowsTagVisitor extends JavadocVisitor<ExecutionContext> {
        private final Set<JavaType.FullyQualified> removed;

        RemoveThrowsTagVisitor(Set<JavaType.FullyQualified> removed) {
            super(new JavaIsoVisitor<>());
            this.removed = removed;
        }

        @Override
        public @Nullable Javadoc visitDocComment(Javadoc.DocComment javadoc, ExecutionContext ctx) {
            List<Javadoc> body = javadoc.getBody();
            List<Javadoc> newBody = new ArrayList<>(body.size());
            boolean changed = false;

            // Walk backwards so that the line break and margin preceding a removed tag, along with
            // any continuation lines belonging to its description, are dropped with it.
            boolean dropUntilLineBreak = false;
            for (int i = body.size() - 1; i >= 0; i--) {
                Javadoc doc = body.get(i);
                if (dropUntilLineBreak) {
                    if (doc instanceof Javadoc.LineBreak) {
                        dropUntilLineBreak = false;
                    }
                } else if (doc instanceof Javadoc.Throws && isRemoved((Javadoc.Throws) doc)) {
                    changed = true;
                    dropUntilLineBreak = true;
                } else {
                    newBody.add(doc);
                }
            }

            if (!changed) {
                return javadoc;
            }
            reverse(newBody);
            // Removing the last tag can strand the blank line that separated the description from
            // the tag block, so collapse any trailing empty lines back onto the closing delimiter.
            trimTrailingBlankLines(newBody);
            if (newBody.isEmpty() || RemoveJavaDocAuthorTag.isBlank(getCursor(), newBody)) {
                return null;
            }
            return javadoc.withBody(newBody);
        }

        private void trimTrailingBlankLines(List<Javadoc> body) {
            Javadoc.LineBreak lastLineBreak = null;
            while (!body.isEmpty()) {
                Javadoc last = body.get(body.size() - 1);
                if (last instanceof Javadoc.LineBreak) {
                    if (lastLineBreak == null) {
                        lastLineBreak = (Javadoc.LineBreak) last;
                    }
                } else if (!(last instanceof Javadoc.Text) || !StringUtils.isBlank(((Javadoc.Text) last).getText())) {
                    break;
                }
                body.remove(body.size() - 1);
            }
            if (!body.isEmpty() && lastLineBreak != null) {
                // The margin carries the leading `*` of the line that followed; the closing `*/`
                // supplies its own, so drop it to avoid printing a stray asterisk.
                String margin = lastLineBreak.getMargin();
                body.add(margin.endsWith("*") ?
                        lastLineBreak.withMargin(margin.substring(0, margin.length() - 1)) :
                        lastLineBreak);
            }
        }

        private boolean isRemoved(Javadoc.Throws aThrows) {
            if (aThrows.getExceptionName() instanceof TypeTree) {
                TypeTree exceptionName = (TypeTree) aThrows.getExceptionName();
                JavaType.FullyQualified type = TypeUtils.asFullyQualified(exceptionName.getType());
                if (type != null) {
                    return removed.contains(type);
                }
                // The tag may name an exception the compiler could not attribute; fall back to the
                // simple name so an unattributed tag is not left behind.
                if (exceptionName instanceof J.Identifier) {
                    String simpleName = ((J.Identifier) exceptionName).getSimpleName();
                    for (JavaType.FullyQualified fq : removed) {
                        if (fq.getClassName().equals(simpleName)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }
}
