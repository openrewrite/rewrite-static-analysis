/*
 * Copyright 2026 the original author or authors.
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
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.format.ShiftFormat;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static java.util.Collections.*;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;

public class ReplaceCharsetNameWithStandardCharset extends Recipe {
    private static final String STANDARD_CHARSETS = "java.nio.charset.StandardCharsets";
    private static final String UNSUPPORTED_ENCODING_EXCEPTION = "java.io.UnsupportedEncodingException";
    private static final String UNREACHABLE_TYPES = "unreachableTypes";
    private static final MethodMatcher CHARSET_NAME = new MethodMatcher("java.nio.charset.Charset name()");
    private static final MethodMatcher GET_BYTES = new MethodMatcher("java.lang.String getBytes(java.lang.String)");
    private static final MethodMatcher NEW_STRING = new MethodMatcher("java.lang.String <constructor>(byte[], java.lang.String)");
    private static final MethodMatcher NEW_STRING_RANGE = new MethodMatcher("java.lang.String <constructor>(byte[], int, int, java.lang.String)");
    private static final MethodMatcher NEW_INPUT_STREAM_READER = new MethodMatcher("java.io.InputStreamReader <constructor>(java.io.InputStream, java.lang.String)");
    private static final MethodMatcher NEW_OUTPUT_STREAM_WRITER = new MethodMatcher("java.io.OutputStreamWriter <constructor>(java.io.OutputStream, java.lang.String)");

    @Getter
    final String displayName = "Replace charset names with `StandardCharsets` constants";

    @Getter
    final String description = "Passes a `StandardCharsets` constant instead of a charset name to `String#getBytes`, " +
            "`new String(..)`, `new InputStreamReader(..)` and `new OutputStreamWriter(..)`. " +
            "The `Charset` overloads avoid looking up by name the charsets that are guaranteed to exist on every JVM, " +
            "and don't throw the checked `UnsupportedEncodingException`. A `catch` clause that can no longer be reached " +
            "is removed. The call is left as it is where that can't be done safely.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S4719");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        TreeVisitor<?, ExecutionContext> precondition = Preconditions.and(
                new JavaFileChecker<>(),
                Preconditions.or(
                        new UsesMethod<>(GET_BYTES),
                        new UsesMethod<>(NEW_STRING),
                        new UsesMethod<>(NEW_STRING_RANGE),
                        new UsesMethod<>(NEW_INPUT_STREAM_READER),
                        new UsesMethod<>(NEW_OUTPUT_STREAM_WRITER)));
        return Preconditions.check(precondition, new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = super.visitMethodInvocation(method, ctx);
                JavaType.Method overload = charsetOverload(method);
                if (overload == null || !dropException(method.getMethodType(), getCursor())) {
                    return m;
                }
                return m.withArguments(ListUtils.mapLast(m.getArguments(), this::toConstant))
                        .withMethodType(overload)
                        .withName(m.getName().withType(overload));
            }

            @Override
            public J.NewClass visitNewClass(J.NewClass newClass, ExecutionContext ctx) {
                J.NewClass n = super.visitNewClass(newClass, ctx);
                JavaType.Method overload = charsetOverload(newClass);
                if (overload == null || !dropException(newClass.getMethodType(), getCursor())) {
                    return n;
                }
                return n.withArguments(ListUtils.mapLast(n.getArguments(), this::toConstant))
                        .withMethodType(overload);
            }

            @Override
            public J.Try visitTry(J.Try tryable, ExecutionContext ctx) {
                J.Try t = super.visitTry(tryable, ctx);
                Set<JavaType> unreachable = getCursor().pollMessage(UNREACHABLE_TYPES);
                if (unreachable == null) {
                    return t;
                }
                unreachable.forEach(this::removeImport);
                removedCatches(t, unreachable).forEach(c -> namedTypes(c.getBody()).forEach(this::removeImport));
                return UnnecessaryCatch.removeCaughtTypes(t, unreachable);
            }

            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = super.visitBlock(block, ctx);
                return b.withStatements(ListUtils.flatMap(b.getStatements(), statement -> {
                    if (!(statement instanceof J.Try) || !isBare((J.Try) statement)) {
                        return statement;
                    }
                    List<Statement> body = ListUtils.map(((J.Try) statement).getBody().getStatements(),
                            s -> ShiftFormat.indent(s, getCursor(), -1));
                    return ListUtils.mapFirst(body, first -> {
                        Space prefix = statement.getPrefix();
                        return first.withPrefix(prefix.withComments(
                                ListUtils.concatAll(prefix.getComments(), first.getPrefix().getComments())));
                    });
                }));
            }

            private void removeImport(JavaType type) {
                JavaType.FullyQualified removed = TypeUtils.asFullyQualified(type);
                if (removed != null && !staysImportedByWildcard(removed, getCursor().firstEnclosingOrThrow(J.CompilationUnit.class))) {
                    maybeRemoveImport(removed);
                }
            }

            private Expression toConstant(Expression argument) {
                Expression charset = argument.unwrap();
                if (charset instanceof J.MethodInvocation) {
                    return ((J.MethodInvocation) charset).getSelect().withPrefix(argument.getPrefix());
                }
                String constant = constantName(argument);
                JavaTemplate.Builder template;
                if (canImportStatically(constant, getCursor())) {
                    maybeAddImport(STANDARD_CHARSETS, constant);
                    template = JavaTemplate.builder(constant).staticImports(STANDARD_CHARSETS + "." + constant);
                } else {
                    maybeAddImport(STANDARD_CHARSETS);
                    template = JavaTemplate.builder("StandardCharsets." + constant).imports(STANDARD_CHARSETS);
                }
                Expression replacement = template.build().apply(new Cursor(getCursor(), argument), argument.getCoordinates().replace());
                return replacement.withPrefix(argument.getPrefix());
            }
        });
    }

    /**
     * Removing one type from a wildcard import would spell out each of the others, for a needlessly large change.
     */
    private static boolean staysImportedByWildcard(JavaType.FullyQualified type, J.CompilationUnit cu) {
        return cu.getImports().stream().anyMatch(i -> !i.isStatic() && "*".equals(i.getQualid().getSimpleName()) &&
                        type.getPackageName().equals(i.getPackageName())) &&
                cu.getTypesInUse().getTypesInUse().stream()
                        .map(TypeUtils::asFullyQualified)
                        .anyMatch(used -> used != null && type.getPackageName().equals(used.getPackageName()) &&
                                !TypeUtils.isOfType(type, used));
    }

    private static Set<JavaType> namedTypes(J tree) {
        return new JavaIsoVisitor<Set<JavaType>>() {
            @Override
            public J.Identifier visitIdentifier(J.Identifier identifier, Set<JavaType> types) {
                if (identifier.getType() != null) {
                    types.add(identifier.getType());
                }
                return identifier;
            }
        }.reduce(tree, new HashSet<>());
    }

    /**
     * Whether the bare constant name can only mean the {@code StandardCharsets} one here. A variable of that name,
     * such as {@code String UTF_8 = "UTF-8"}, would hide the import, even when it is inherited. A file that already
     * imports {@code StandardCharsets} keeps using that.
     */
    private static boolean canImportStatically(String constant, Cursor cursor) {
        J.CompilationUnit cu = cursor.firstEnclosingOrThrow(J.CompilationUnit.class);
        for (J.Import anImport : cu.getImports()) {
            boolean standardCharsets = STANDARD_CHARSETS.equals(anImport.getTypeName());
            if (anImport.isStatic() ? !standardCharsets && constant.equals(anImport.getQualid().getSimpleName()) : standardCharsets) {
                return false;
            }
        }
        if (cursor.getPathAsStream(tree -> tree instanceof J.ClassDeclaration || tree instanceof J.NewClass)
                .anyMatch(tree -> hasField(TypeUtils.asFullyQualified(((TypedTree) tree).getType()), constant))) {
            return false;
        }
        AtomicBoolean taken = new AtomicBoolean();
        JavaIsoVisitor<AtomicBoolean> visitor = new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public J.FieldAccess visitFieldAccess(J.FieldAccess fieldAccess, AtomicBoolean found) {
                visit(fieldAccess.getTarget(), found);
                return fieldAccess;
            }

            @Override
            public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                if (constant.equals(identifier.getSimpleName()) && !isStandardCharset(identifier.getFieldType())) {
                    found.set(true);
                }
                return identifier;
            }
        };
        cu.getClasses().forEach(c -> visitor.visit(c, taken));
        return !taken.get();
    }

    /**
     * Whether the code around the call at the cursor still compiles once that call no longer throws, noting on
     * the enclosing {@code try} which caught types to remove for that. The compiler rejects a {@code catch} of a
     * checked exception that the {@code try} can't throw. All calls directly in the same {@code try} get the same
     * answer, so that a type is only removed when each of them is replaced.
     */
    private static boolean dropException(JavaType.Method replaced, Cursor call) {
        Set<JavaType> dropped = new HashSet<>(replaced.getThrownExceptions());
        Cursor changedTry = null;
        Set<JavaType> unreachable = emptySet();

        Cursor child = call;
        for (Cursor c = child.getParentTreeCursor(); !isExceptionBoundary(c.getValue()); c = c.getParentTreeCursor()) {
            if (c.getValue() instanceof J.Try) {
                J.Try t = c.getValue();
                if (child.getValue() instanceof J.Try.Resource || t.getBody().isScope(child.getValue())) {
                    if (!t.getCatches().stream().flatMap(ReplaceCharsetNameWithStandardCharset::caughtTypes)
                            .allMatch(ReplaceCharsetNameWithStandardCharset::isResolved)) {
                        return false;
                    }
                    Set<JavaType> stillThrown = certainlyThrown(t);
                    Set<JavaType> notThrown = t.getCatches().stream()
                            .flatMap(ReplaceCharsetNameWithStandardCharset::caughtTypes)
                            .filter(UnnecessaryCatch::isCheckedException)
                            .filter(caught -> isRelatedToAny(caught, dropped) && !isRelatedToAny(caught, stillThrown))
                            .collect(toSet());
                    if (!notThrown.isEmpty()) {
                        if (changedTry != null || !canRemove(notThrown, c)) {
                            return false;
                        }
                        changedTry = c;
                        unreachable = notThrown;
                        removedCatches(t, notThrown).forEach(removed -> dropped.addAll(possiblyThrown(removed.getBody())));
                    }
                }
            }
            child = c;
        }

        if (changedTry != null) {
            changedTry.putMessage(UNREACHABLE_TYPES, unreachable);
        }
        return true;
    }

    private static boolean hasField(JavaType.@Nullable FullyQualified type, String name) {
        return type != null && (type.getMembers().stream().anyMatch(m -> name.equals(m.getName())) ||
                hasField(type.getSupertype(), name) ||
                type.getInterfaces().stream().anyMatch(i -> hasField(i, name)));
    }

    private static boolean isStandardCharset(JavaType.@Nullable Variable field) {
        return field != null && TypeUtils.isOfClassType(field.getOwner(), STANDARD_CHARSETS);
    }

    private static boolean isExceptionBoundary(Object tree) {
        return tree instanceof J.MethodDeclaration || tree instanceof J.ClassDeclaration || tree instanceof SourceFile;
    }

    private static boolean canRemove(Set<JavaType> types, Cursor tryCursor) {
        J.Try t = tryCursor.getValue();
        Set<JavaType> possiblyThrown = possiblyThrown(t.getBody());
        if (t.getResources() != null || types.stream().anyMatch(type -> isRelatedToAny(type, possiblyThrown))) {
            return false;
        }

        List<J.Try.Catch> removed = removedCatches(t, types);
        boolean bodyCompletes = Reachability.completesNormally(t.getBody());
        boolean othersComplete = bodyCompletes ||
                t.getCatches().stream().anyMatch(c -> !removed.contains(c) && Reachability.completesNormally(c.getBody()));
        // Code that only the removed `catch` leads to would become unreachable, which doesn't compile either
        if (removed.stream().anyMatch(c -> !othersComplete && Reachability.completesNormally(c.getBody()) ||
                contains(c.getBody(), J.Break.class) || !bodyCompletes && contains(c.getBody(), J.Continue.class))) {
            return false;
        }
        return removed.size() < t.getCatches().size() || t.getFinally() != null || canUnwrap(t, tryCursor);
    }

    private static boolean canUnwrap(J.Try t, Cursor tryCursor) {
        Object parent = tryCursor.getParentTreeCursor().getValue();
        if (!(parent instanceof J.Block) || !t.getBody().getEnd().getComments().isEmpty()) {
            return false;
        }
        Set<String> declared = new JavaIsoVisitor<Set<String>>() {
            @Override
            public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, Set<String> names) {
                names.add(variable.getSimpleName());
                return super.visitVariable(variable, names);
            }

            @Override
            public J.InstanceOf visitInstanceOf(J.InstanceOf instanceOf, Set<String> names) {
                if (instanceOf.getPattern() instanceof J.Identifier) {
                    names.add(((J.Identifier) instanceOf.getPattern()).getSimpleName());
                }
                return super.visitInstanceOf(instanceOf, names);
            }

            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, Set<String> names) {
                names.add(classDecl.getSimpleName());
                return super.visitClassDeclaration(classDecl, names);
            }
        }.reduce(t.getBody(), new HashSet<>());

        List<Statement> siblings = ((J.Block) parent).getStatements();
        AtomicBoolean conflict = new AtomicBoolean();
        for (Statement following : siblings.subList(siblings.indexOf(t) + 1, siblings.size())) {
            new JavaIsoVisitor<AtomicBoolean>() {
                @Override
                public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                    if (declared.contains(identifier.getSimpleName())) {
                        found.set(true);
                    }
                    return identifier;
                }
            }.visit(following, conflict);
        }
        return !conflict.get();
    }

    private static boolean isBare(J.Try t) {
        return t.getCatches().isEmpty() && t.getResources() == null && t.getFinally() == null;
    }

    private static List<J.Try.Catch> removedCatches(J.Try t, Set<JavaType> types) {
        return t.getCatches().stream().filter(c -> caughtTypes(c).allMatch(types::contains)).collect(toList());
    }

    private static Stream<JavaType> caughtTypes(J.Try.Catch aCatch) {
        TypeTree typeExpression = aCatch.getParameter().getTree().getTypeExpression();
        return typeExpression instanceof J.MultiCatch ?
                ((J.MultiCatch) typeExpression).getAlternatives().stream().map(NameTree::getType) :
                Stream.of(aCatch.getParameter().getTree().getType());
    }

    /**
     * Exceptions sure to be thrown out of the resources and body once each charset name is replaced. This leaves
     * out what depends on type inference or on rethrowing, and what a {@code catch} that might go would throw.
     */
    private static Set<JavaType> certainlyThrown(J.Try t) {
        Set<JavaType> thrown = new HashSet<>();
        JavaIsoVisitor<Set<JavaType>> visitor = new JavaIsoVisitor<Set<JavaType>>() {
            @Override
            public @Nullable J preVisit(J tree, Set<JavaType> types) {
                if (tree instanceof J.Lambda || isExceptionBoundary(tree)) {
                    stopAfterPreVisit();
                } else if (tree instanceof J.Try) {
                    J.Try nested = (J.Try) tree;
                    if (nested.getFinally() == null || Reachability.completesNormally(nested.getFinally())) {
                        certainlyThrown(nested).stream()
                                .filter(type -> nested.getCatches().stream()
                                        .flatMap(ReplaceCharsetNameWithStandardCharset::caughtTypes)
                                        .noneMatch(caught -> TypeUtils.isAssignableTo(caught, type)))
                                .forEach(types::add);
                        nested.getCatches().stream()
                                .filter(c -> caughtTypes(c).noneMatch(ReplaceCharsetNameWithStandardCharset::catchesUnsupportedEncoding))
                                .forEach(c -> visit(c.getBody(), types));
                    }
                    visit(nested.getFinally(), types);
                    stopAfterPreVisit();
                } else if (charsetOverload(tree) == null &&
                        !(tree instanceof J.Throw && ((J.Throw) tree).getException().unwrap() instanceof J.Identifier)) {
                    thrownBy(tree)
                            .filter(type -> isResolved(type) && !contains(tree, J.Lambda.class))
                            .forEach(types::add);
                }
                return tree;
            }
        };
        if (t.getResources() != null) {
            t.getResources().forEach(resource -> visitor.visit(resource, thrown));
        }
        visitor.visit(t.getBody(), thrown);
        return thrown;
    }

    /**
     * Every exception named by anything in the tree, even one that is caught within it or belongs to a lambda,
     * with an unresolved type for each call that can't be told. Leaves out charset names that are replaced along
     * with the call at hand, which are those not in a further {@code try}.
     */
    private static Set<JavaType> possiblyThrown(J body) {
        return new JavaIsoVisitor<Set<JavaType>>() {
            @Override
            public J preVisit(J tree, Set<JavaType> types) {
                if (charsetOverload(tree) == null || getCursor().firstEnclosing(J.Try.class) != null) {
                    thrownBy(tree).forEach(types::add);
                }
                return tree;
            }
        }.reduce(body, new HashSet<>());
    }

    private static Stream<JavaType> thrownBy(J tree) {
        if (tree instanceof J.Throw) {
            return Stream.of(((J.Throw) tree).getException().getType());
        }
        JavaType.Method called;
        if (tree instanceof MethodCall) {
            called = ((MethodCall) tree).getMethodType();
        } else if (tree instanceof J.Try.Resource) {
            JavaType.FullyQualified resource = TypeUtils.asFullyQualified(((J.Try.Resource) tree).getVariableDeclarations().getType());
            called = TypeUtils.findDeclaredMethod(resource, "close", emptyList()).orElse(null);
        } else {
            return Stream.empty();
        }
        return TypeUtils.isWellFormedType(called) && (!takesCharsetName(tree) || throwsUnsupportedEncoding(called)) ?
                called.getThrownExceptions().stream() :
                Stream.of(JavaType.Unknown.getInstance());
    }

    /**
     * A type variable, as in {@code <E extends IOException> void run() throws E}, counts as unresolved.
     */
    private static boolean isResolved(@Nullable JavaType exception) {
        return exception instanceof JavaType.Class && TypeUtils.isWellFormedType(exception);
    }

    private static boolean contains(J tree, Class<? extends J> type) {
        return new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public J preVisit(J visited, AtomicBoolean found) {
                if (type.isInstance(visited)) {
                    found.set(true);
                    stopAfterPreVisit();
                }
                return visited;
            }
        }.reduce(tree, new AtomicBoolean()).get();
    }

    /**
     * Whether the compiler lets a {@code catch} of the type stand for one of the exceptions, which holds for a
     * subtype as well as a supertype. An unresolved exception could be anything.
     */
    private static boolean isRelatedToAny(JavaType caught, Set<JavaType> exceptions) {
        return exceptions.stream().anyMatch(e -> !isResolved(e) ||
                TypeUtils.isAssignableTo(caught, e) || TypeUtils.isAssignableTo(e, caught));
    }

    private static boolean catchesUnsupportedEncoding(JavaType caught) {
        return TypeUtils.isOfClassType(caught, UNSUPPORTED_ENCODING_EXCEPTION) ||
                TypeUtils.isOfClassType(caught, "java.io.IOException");
    }

    private static boolean takesCharsetName(J tree) {
        return tree instanceof MethodCall && Stream.of(GET_BYTES, NEW_STRING, NEW_STRING_RANGE, NEW_INPUT_STREAM_READER, NEW_OUTPUT_STREAM_WRITER)
                .anyMatch(matcher -> matcher.matches((MethodCall) tree));
    }

    /**
     * Every method that takes a charset name does, but its type may come without exceptions from an incomplete classpath.
     */
    private static boolean throwsUnsupportedEncoding(JavaType.Method type) {
        return type.getThrownExceptions().stream().anyMatch(e -> TypeUtils.isOfClassType(e, UNSUPPORTED_ENCODING_EXCEPTION));
    }

    private static JavaType.@Nullable Method charsetOverload(J tree) {
        if (!takesCharsetName(tree)) {
            return null;
        }
        List<Expression> arguments = ((MethodCall) tree).getArguments();
        JavaType.Method type = ((MethodCall) tree).getMethodType();
        if (type == null || !throwsUnsupportedEncoding(type) || constantName(arguments.get(arguments.size() - 1)) == null) {
            return null;
        }
        List<JavaType> parameterTypes = type.getParameterTypes();
        int last = parameterTypes.size() - 1;
        return type.getDeclaringType().getMethods().stream()
                .filter(m -> m.getName().equals(type.getName()) &&
                        m.getParameterTypes().size() == parameterTypes.size() &&
                        m.getParameterTypes().subList(0, last).equals(parameterTypes.subList(0, last)) &&
                        TypeUtils.isOfClassType(m.getParameterTypes().get(last), "java.nio.charset.Charset"))
                .findFirst()
                .orElse(null);
    }

    private static @Nullable String constantName(Expression argument) {
        Expression charset = argument.unwrap();
        if (charset instanceof J.Literal) {
            Object value = ((J.Literal) charset).getValue();
            return value instanceof String ? UseStandardCharset.constantName((String) value) : null;
        }
        if (charset instanceof J.MethodInvocation && CHARSET_NAME.matches(charset)) {
            Expression select = ((J.MethodInvocation) charset).getSelect();
            JavaType.Variable field = select instanceof J.FieldAccess ? ((J.FieldAccess) select).getName().getFieldType() :
                    select instanceof J.Identifier ? ((J.Identifier) select).getFieldType() : null;
            return isStandardCharset(field) ? field.getName() : null;
        }
        return null;
    }
}
