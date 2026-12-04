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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.*;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

@EqualsAndHashCode(callSuper = false)
@Value
public class UnnecessaryCatch extends Recipe {

    @Option(displayName = "Include `java.lang.Exception`",
            description = "Whether to include `java.lang.Exception` in the list of checked exceptions to remove. " +
                    "Unlike other checked exceptions, `java.lang.Exception` is also the superclass of unchecked exceptions. " +
                    "So removing `catch(Exception e)` may result in changed runtime behavior in the presence of unchecked exceptions. " +
                    "Default `false`.",
            required = false)
    boolean includeJavaLangException;

    @Option(displayName = "Include `java.lang.Throwable`",
            description = "Whether to include `java.lang.Throwable` in the list of exceptions to remove. " +
                    "Unlike other checked exceptions, `java.lang.Throwable` is also the superclass of unchecked exceptions. " +
                    "So removing `catch(Throwable e)` may result in changed runtime behavior in the presence of unchecked exceptions. " +
                    "Default `false`.",
            required = false)
    boolean includeJavaLangThrowable;

    String displayName = "Remove catch for a checked exception if the try block does not throw that exception";

    String description = "A refactoring operation may result in a checked exception that is no longer thrown from a `try` block. This recipe will find and remove unnecessary catch blocks.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        // Sound only where the compiler enforces catch-or-declare: elsewhere a checked exception can be thrown
        // without any callee declaring it, so an undeclared exception is no evidence that the catch is dead.
        return Preconditions.check(new JavaFileChecker<>(), new JavaIsoVisitor<ExecutionContext>() {
            private static final String JAVA_LANG_EXCEPTION = "java.lang.Exception";
            private static final String JAVA_LANG_ERROR = "java.lang.Error";
            private static final String JAVA_LANG_RUNTIME_EXCEPTION = "java.lang.RuntimeException";
            private static final String JAVA_LANG_THROWABLE = "java.lang.Throwable";

            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = super.visitBlock(block, ctx);
                // The members of a class are not statements that an initializer before them makes unreachable
                Object parent = getCursor().getParentTreeCursor().getValue();
                return parent instanceof J.ClassDeclaration || parent instanceof J.NewClass ? b :
                        b.withStatements(unwrapTries(block.getStatements(), b.getStatements(), false, ctx));
            }

            // The statements of an old-style `case X:` are not in a block, and share their scope with later cases
            @Override
            public J.Case visitCase(J.Case _case, ExecutionContext ctx) {
                J.Case c = super.visitCase(_case, ctx);
                return c.withStatements(unwrapTries(_case.getStatements(), c.getStatements(), true, ctx));
            }

            // A try that is the body of a loop, `if` or label, not in a block, becomes its own body
            @Override
            public @Nullable J postVisit(J tree, ExecutionContext ctx) {
                if (tree instanceof J.Try) {
                    J.Try aTry = (J.Try) tree;
                    Object parent = getCursor().getParentTreeCursor().getValue();
                    if (aTry.getCatches().isEmpty() && aTry.getResources() == null && aTry.getFinally() == null &&
                            !(parent instanceof J.Block) && !(parent instanceof J.Case)) {
                        return aTry.getBody().withPrefix(aTry.getPrefix());
                    }
                }
                return super.postVisit(tree, ctx);
            }

            private List<Statement> unwrapTries(List<Statement> before, List<Statement> statements, boolean sharedScope, ExecutionContext ctx) {
                List<Statement> unwrapped = new ArrayList<>();
                for (int i = 0; i < statements.size(); i++) {
                    Statement statement = statements.get(i);
                    J.Try aTry = statement instanceof J.Try ? (J.Try) statement : null;
                    if (aTry == null || !aTry.getCatches().isEmpty() || aTry.getResources() != null || aTry.getFinally() != null) {
                        unwrapped.add(statement);
                    } else if (sharedScope ? !declaredNames(aTry.getBody()).isEmpty() :
                            mentionsAny(statements.subList(i + 1, statements.size()), declaredNames(aTry.getBody()))) {
                        // Its names would clash with, or shadow, the same names after it
                        unwrapped.add(aTry.getBody().withPrefix(aTry.getPrefix()));
                    } else {
                        for (Statement tryStat : aTry.getBody().getStatements()) {
                            unwrapped.add(autoFormat(tryStat, ctx, getCursor()));
                        }
                    }
                    // A removed catch may have been the only way to reach the statements after this one
                    if (before.size() == statements.size() && statement != before.get(i) &&
                            !canCompleteNormally(statement) && canCompleteNormally(before.get(i))) {
                        break;
                    }
                }
                return unwrapped.equals(statements) ? statements : unwrapped;
            }

            // Locals, local classes, and pattern bindings that stay in scope after an `if`
            private Set<String> declaredNames(J.Block body) {
                Set<String> names = new HashSet<>();
                for (Statement statement : body.getStatements()) {
                    if (statement instanceof J.VariableDeclarations) {
                        for (J.VariableDeclarations.NamedVariable variable : ((J.VariableDeclarations) statement).getVariables()) {
                            names.add(variable.getSimpleName());
                        }
                    } else if (statement instanceof J.ClassDeclaration) {
                        names.add(((J.ClassDeclaration) statement).getSimpleName());
                    }
                }
                new JavaIsoVisitor<Set<String>>() {
                    @Override
                    public J.InstanceOf visitInstanceOf(J.InstanceOf instanceOf, Set<String> names) {
                        if (instanceOf.getPattern() != null) {
                            new JavaIsoVisitor<Set<String>>() {
                                @Override
                                public J.Identifier visitIdentifier(J.Identifier identifier, Set<String> names) {
                                    names.add(identifier.getSimpleName());
                                    return identifier;
                                }
                            }.visit(instanceOf.getPattern(), names);
                        }
                        return super.visitInstanceOf(instanceOf, names);
                    }
                }.visit(body, names);
                return names;
            }

            private boolean mentionsAny(List<Statement> statements, Set<String> names) {
                if (names.isEmpty()) {
                    return false;
                }
                AtomicBoolean found = new AtomicBoolean();
                for (Statement statement : statements) {
                    new JavaIsoVisitor<AtomicBoolean>() {
                        @Override
                        public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                            found.set(found.get() || names.contains(identifier.getSimpleName()));
                            return identifier;
                        }
                    }.visit(statement, found);
                }
                return found.get();
            }

            @Override
            public J.Try visitTry(J.Try tryable, ExecutionContext ctx) {
                J.Try t = super.visitTry(tryable, ctx);

                if (t.getResources() != null) {
                    // Hard to determine if `close()` might throw any exceptions, so do not make any changes for now
                    return t;
                }

                List<JavaType> thrownExceptions = thrownBy(t.getBody());
                if (thrownExceptions == null) {
                    return t;
                }

                Set<JavaType> unnecessaryTypes = getUnnecessaryTypes(t, thrownExceptions);
                if (unnecessaryTypes.isEmpty()) {
                    return t;
                }

                J.Try result = t.withCatches(ListUtils.map(t.getCatches(), (i, aCatch) -> {
                    J.ControlParentheses<J.VariableDeclarations> parameter = aCatch.getParameter();
                    TypeTree typeExpression = aCatch.getParameter().getTree().getTypeExpression();
                    if (typeExpression instanceof J.MultiCatch) {
                        J.MultiCatch multiCatch = (J.MultiCatch) typeExpression;
                        List<NameTree> alternatives = ListUtils.filter(multiCatch.getAlternatives(), typeTree ->
                                !(typeTree != null && unnecessaryTypes.contains(typeTree.getType()))
                        );
                        if (alternatives.isEmpty()) {
                            return null;
                        }
                        List<NameTree> leftTrimmed = ListUtils.mapFirst(alternatives, first -> first.withPrefix(multiCatch.getAlternatives().get(0).getPrefix()));
                        J.MultiCatch.Padding padding = multiCatch.withAlternatives(leftTrimmed).getPadding();
                        List<JRightPadded<NameTree>> rightTrimmed = ListUtils.mapLast(padding.getAlternatives(), last -> last.withAfter(Space.EMPTY));
                        return aCatch.withParameter(aCatch.getParameter().withTree(
                                aCatch.getParameter().getTree().withTypeExpression(padding.withAlternatives(rightTrimmed))));
                    }
                    if (unnecessaryTypes.contains(parameter.getType())) {
                        return null;
                    }
                    return aCatch;
                }));
                if (changesCompletion(getCursor(), result)) {
                    return t;
                }
                for (JavaType type : unnecessaryTypes) {
                    maybeRemoveImport(TypeUtils.asFullyQualified(type));
                }
                // Types that only a removed catch used, such as the one it wraps the exception in, and the owners
                // of the statically imported methods and fields it used
                Set<JavaType.FullyQualified> used = new HashSet<>();
                for (J.Try.Catch aCatch : t.getCatches()) {
                    if (!result.getCatches().contains(aCatch)) {
                        new JavaIsoVisitor<Set<JavaType.FullyQualified>>() {
                            @Override
                            public J.Identifier visitIdentifier(J.Identifier identifier, Set<JavaType.FullyQualified> types) {
                                add(identifier.getType(), types);
                                if (identifier.getFieldType() != null) {
                                    add(identifier.getFieldType().getOwner(), types);
                                }
                                return identifier;
                            }

                            @Override
                            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, Set<JavaType.FullyQualified> types) {
                                if (method.getMethodType() != null) {
                                    add(method.getMethodType().getDeclaringType(), types);
                                }
                                return super.visitMethodInvocation(method, types);
                            }

                            private void add(@Nullable JavaType type, Set<JavaType.FullyQualified> types) {
                                JavaType.FullyQualified fq = TypeUtils.asFullyQualified(type);
                                if (fq != null) {
                                    types.add(fq);
                                }
                            }
                        }.visit(aCatch, used);
                    }
                }
                used.forEach(this::maybeRemoveImport);
                return result;
            }

            private Set<JavaType> getUnnecessaryTypes(J.Try aTry, Collection<JavaType> thrownExceptions) {
                Set<JavaType> caughtExceptions = new HashSet<>();

                for (J.Try.Catch c : aTry.getCatches()) {
                    JavaType type = c.getParameter().getType();
                    if (!TypeUtils.isWellFormedType(type)) {
                        continue;
                    }

                    if (type instanceof JavaType.MultiCatch) {
                        for (JavaType throwable : ((JavaType.MultiCatch) type).getThrowableTypes()) {
                            if (isCheckedException(throwable) || isGenericTypeRemovableByOption(throwable)) {
                                caughtExceptions.add(throwable);
                            }
                        }
                    } else {
                        if (isCheckedException(type) || isGenericTypeRemovableByOption(type)) {
                            caughtExceptions.add(c.getParameter().getType());
                        }
                    }
                }

                Set<JavaType> unnecessaryExceptions = new HashSet<>(caughtExceptions);
                unnecessaryExceptions.removeAll(thrownExceptions);

                // Also filter out caught exceptions that are subtypes of thrown exceptions
                // For example, if IOException is thrown, don't remove catch for ZipException
                Set<JavaType> toKeep = new HashSet<>();
                for (JavaType caughtException : unnecessaryExceptions) {
                    // `Exception` and `Throwable` are only removable by option because they also cover
                    // unchecked exceptions; any checked exception they cover still has to be caught.
                    boolean checkedOnly = isGenericTypeRemovableByOption(caughtException);
                    for (JavaType thrownException : thrownExceptions) {
                        if (checkedOnly && !requiresCatching(thrownException)) {
                            continue;
                        }
                        if (TypeUtils.isAssignableTo(thrownException, caughtException) ||
                                TypeUtils.isAssignableTo(caughtException, thrownException)) {
                            toKeep.add(caughtException);
                            break;
                        }
                    }
                }
                unnecessaryExceptions.removeAll(toKeep);

                return unnecessaryExceptions;
            }

            /**
             * Unlike {@link #isCheckedException(JavaType)} this also covers {@code Exception} and
             * {@code Throwable} themselves, as those too have to be caught or declared when thrown.
             */
            private boolean requiresCatching(JavaType type) {
                return TypeUtils.isAssignableTo(JAVA_LANG_THROWABLE, type) &&
                        !TypeUtils.isAssignableTo(JAVA_LANG_RUNTIME_EXCEPTION, type) &&
                        !TypeUtils.isAssignableTo(JAVA_LANG_ERROR, type);
            }

            private boolean isGenericTypeRemovableByOption(JavaType type) {
                if (includeJavaLangException && TypeUtils.isOfClassType(type, JAVA_LANG_EXCEPTION)) {
                    return true;
                }
                return includeJavaLangThrowable && TypeUtils.isOfClassType(type, JAVA_LANG_THROWABLE);
            }

            private boolean isCheckedException(JavaType type) {
                if (!(type instanceof JavaType.Class)) {
                    return false;
                }
                JavaType.Class exceptionClass = (JavaType.Class) type;
                return TypeUtils.isAssignableTo(JAVA_LANG_EXCEPTION, exceptionClass) &&
                        !TypeUtils.isAssignableTo(JAVA_LANG_RUNTIME_EXCEPTION, exceptionClass) &&
                        !TypeUtils.isAssignableTo(JAVA_LANG_ERROR, exceptionClass) &&
                        !TypeUtils.isOfClassType(exceptionClass, JAVA_LANG_EXCEPTION) &&
                        !TypeUtils.isOfClassType(exceptionClass, JAVA_LANG_THROWABLE);
            }
        });
    }

    /**
     * JLS 14.22, erring towards `true`: only a literal `true` is taken for a constant condition, every `break` and
     * `continue` for reachable, and a `switch` is exhaustive only with a `default` or a pattern.
     */
    static boolean canCompleteNormally(Statement statement) {
        if (statement instanceof J.Return || statement instanceof J.Throw || statement instanceof J.Break ||
                statement instanceof J.Continue || statement instanceof J.Yield) {
            return false;
        }
        if (statement instanceof J.Block) {
            return ((J.Block) statement).getStatements().stream().allMatch(UnnecessaryCatch::canCompleteNormally);
        }
        if (statement instanceof J.Label) {
            J.Label label = (J.Label) statement;
            return canCompleteNormally(label.getStatement()) || hasBreak(label.getStatement(), label.getLabel().getSimpleName());
        }
        if (statement instanceof J.If) {
            J.If anIf = (J.If) statement;
            return anIf.getElsePart() == null || canCompleteNormally(anIf.getThenPart()) || canCompleteNormally(anIf.getElsePart().getBody());
        }
        if (statement instanceof J.Synchronized) {
            return canCompleteNormally(((J.Synchronized) statement).getBody());
        }
        if (statement instanceof J.Try) {
            J.Try aTry = (J.Try) statement;
            return (aTry.getFinally() == null || canCompleteNormally(aTry.getFinally())) &&
                    (canCompleteNormally(aTry.getBody()) || aTry.getCatches().stream().anyMatch(c -> canCompleteNormally(c.getBody())));
        }
        if (statement instanceof J.WhileLoop) {
            J.WhileLoop loop = (J.WhileLoop) statement;
            return !isLiteralTrue(loop.getCondition().getTree()) || hasBreak(loop.getBody(), null);
        }
        if (statement instanceof J.DoWhileLoop) {
            J.DoWhileLoop loop = (J.DoWhileLoop) statement;
            return !isLiteralTrue(loop.getWhileCondition().getTree()) && (canCompleteNormally(loop.getBody()) || hasContinue(loop.getBody())) ||
                    hasBreak(loop.getBody(), null);
        }
        if (statement instanceof J.ForLoop) {
            J.ForLoop loop = (J.ForLoop) statement;
            Expression condition = loop.getControl().getCondition();
            return !(condition instanceof J.Empty || isLiteralTrue(condition)) || hasBreak(loop.getBody(), null);
        }
        if (statement instanceof J.Switch) {
            List<Statement> cases = ((J.Switch) statement).getCases().getStatements();
            boolean exhaustive = false;
            for (Statement aCase : cases) {
                if (!(aCase instanceof J.Case)) {
                    return true;
                }
                for (J label : ((J.Case) aCase).getCaseLabels()) {
                    exhaustive |= label instanceof J.Identifier && "default".equals(((J.Identifier) label).getSimpleName()) ||
                            label instanceof J.VariableDeclarations || label instanceof J.DeconstructionPattern ||
                            label instanceof J.Literal && ((J.Literal) label).getType() == JavaType.Primitive.Null;
                }
                J body = ((J.Case) aCase).getBody();
                if (body != null && (!(body instanceof Statement) || canCompleteNormally((Statement) body))) {
                    return true;
                }
            }
            if (!exhaustive || hasBreak(((J.Switch) statement).getCases(), null)) {
                return true;
            }
            // Every statement group falls through to the last one
            J.Case last = (J.Case) cases.get(cases.size() - 1);
            return last.getBody() == null && last.getStatements().stream().allMatch(UnnecessaryCatch::canCompleteNormally);
        }
        return true;
    }

    // Whether a loop's condition may be a constant `true` that is not taken for one. A constant expression has
    // no call, no `null` and only `final` variables of a primitive type or `String`.
    static boolean mayNotCompleteNormally(Statement statement) {
        Expression condition = statement instanceof J.WhileLoop ? ((J.WhileLoop) statement).getCondition().getTree() :
                statement instanceof J.DoWhileLoop ? ((J.DoWhileLoop) statement).getWhileCondition().getTree() :
                        statement instanceof J.ForLoop ? ((J.ForLoop) statement).getControl().getCondition() : null;
        return condition != null && !(condition instanceof J.Empty) && !isLiteralTrue(condition) &&
                !new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean variable) {
                        variable.set(true);
                        return method;
                    }

                    @Override
                    public J.Literal visitLiteral(J.Literal literal, AtomicBoolean variable) {
                        variable.set(variable.get() || literal.getValue() == null);
                        return literal;
                    }

                    @Override
                    public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean variable) {
                        JavaType.Variable field = identifier.getFieldType();
                        variable.set(variable.get() || field != null && !(field.hasFlags(Flag.Final) &&
                                (field.getType() instanceof JavaType.Primitive || TypeUtils.isString(field.getType()))));
                        return identifier;
                    }
                }.reduce(condition, new AtomicBoolean()).get();
    }

    /**
     * Whether the try can't be replaced by `without`, which lacks some of its catches: an initializer has to be
     * able to complete normally, and whether a lambda body can decides which overloads it fits.
     */
    static boolean changesCompletion(Cursor tryCursor, J.Try without) {
        for (Cursor c = tryCursor.getParentTreeCursor(); c.getValue() instanceof J &&
                !(c.getValue() instanceof J.MethodDeclaration || c.getValue() instanceof J.ClassDeclaration);
             c = c.getParentTreeCursor()) {
            Object owner = c.getParentTreeCursor().getParentTreeCursor().getValue();
            J body = c.getValue() instanceof J.Lambda ? ((J.Lambda) c.getValue()).getBody() :
                    c.getValue() instanceof J.Block && c.getParentTreeCursor().getValue() instanceof J.Block &&
                            (owner instanceof J.ClassDeclaration || owner instanceof J.NewClass) ? c.getValue() : null;
            if (body != null) {
                return body instanceof J.Block && canCompleteNormally((J.Block) body) &&
                        !canCompleteNormally((J.Block) new JavaIsoVisitor<Integer>() {
                            @Override
                            public J.Try visitTry(J.Try aTry, Integer p) {
                                return aTry.getId().equals(without.getId()) ? without : super.visitTry(aTry, p);
                            }
                        }.visitNonNull(body, 0));
            }
        }
        return false;
    }

    // The alternatives of a multi-catch, or the one caught type
    static List<JavaType> caughtTypes(J.Try.Catch aCatch) {
        JavaType caught = aCatch.getParameter().getType();
        return caught instanceof JavaType.MultiCatch ? ((JavaType.MultiCatch) caught).getThrowableTypes() : singletonList(caught);
    }

    /**
     * The `close()` that closes the resource. It is commonly inherited, so it is looked up through the
     * supertypes, and there is none to go by when unrelated supertypes each declare one.
     */
    static Optional<JavaType.Method> closeMethod(J.Try.Resource resource) {
        List<JavaType.Method> closeMethods = closeMethods(resource);
        return closeMethods.size() == 1 ? Optional.of(closeMethods.get(0)) : Optional.empty();
    }

    // Every `close()` the resource's type declares or inherits that no other of them overrides
    static List<JavaType.Method> closeMethods(J.Try.Resource resource) {
        List<JavaType.Method> all = new ArrayList<>();
        collectCloseMethods(TypeUtils.asFullyQualified(resource.getVariableDeclarations().getType()), all, new HashSet<>());
        return ListUtils.filter(all, close -> all.stream().noneMatch(other -> other != close &&
                !TypeUtils.isOfType(other.getDeclaringType(), close.getDeclaringType()) &&
                TypeUtils.isAssignableTo(close.getDeclaringType(), other.getDeclaringType())));
    }

    private static void collectCloseMethods(JavaType.@Nullable FullyQualified type, List<JavaType.Method> closeMethods, Set<String> seen) {
        if (type == null || !seen.add(type.getFullyQualifiedName())) {
            return;
        }
        for (JavaType.Method method : type.getMethods()) {
            if ("close".equals(method.getName()) && method.getParameterTypes().isEmpty()) {
                closeMethods.add(method);
            }
        }
        collectCloseMethods(type.getSupertype(), closeMethods, seen);
        for (JavaType.FullyQualified anInterface : type.getInterfaces()) {
            collectCloseMethods(anInterface, closeMethods, seen);
        }
    }

    private static boolean isLiteralTrue(Expression condition) {
        Expression unwrapped = condition.unwrap();
        return unwrapped instanceof J.Literal && Boolean.TRUE.equals(((J.Literal) unwrapped).getValue());
    }

    // A `break` with that label, or without one and not of a loop or `switch` nested in the tree
    private static boolean hasBreak(J tree, @Nullable String label) {
        return new JumpVisitor() {
            @Override
            public J.Break visitBreak(J.Break aBreak, AtomicBoolean found) {
                found.set(found.get() || (label == null ? aBreak.getLabel() == null :
                        aBreak.getLabel() != null && label.equals(aBreak.getLabel().getSimpleName())));
                return aBreak;
            }

            @Override
            public @Nullable J visit(@Nullable Tree t, AtomicBoolean found) {
                return label == null && t != tree && (t instanceof Loop || t instanceof J.Switch) ? (J) t : super.visit(t, found);
            }
        }.reduce(tree, new AtomicBoolean()).get();
    }

    // A `continue` with a label, or without one and not of a loop nested in the tree
    private static boolean hasContinue(J tree) {
        return new JumpVisitor() {
            @Override
            public J.Continue visitContinue(J.Continue aContinue, AtomicBoolean found) {
                found.set(found.get() || aContinue.getLabel() != null || getCursor().firstEnclosing(Loop.class) == null);
                return aContinue;
            }
        }.reduce(tree, new AtomicBoolean()).get();
    }

    // A jump in a lambda or class body does not leave it
    private static class JumpVisitor extends JavaIsoVisitor<AtomicBoolean> {
        @Override
        public J.Lambda visitLambda(J.Lambda lambda, AtomicBoolean found) {
            return lambda;
        }

        @Override
        public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, AtomicBoolean found) {
            return classDecl;
        }

        @Override
        public J.NewClass visitNewClass(J.NewClass newClass, AtomicBoolean found) {
            return newClass;
        }
    }

    /**
     * The exceptions a statement can throw out of it, or `null` when a call, `new` or `throw` in it doesn't fully
     * resolve: an empty list is then indistinguishable from one that was never populated.
     */
    static @Nullable List<JavaType> thrownBy(J tree) {
        List<JavaType> thrown = new ArrayList<>();
        AtomicBoolean incomplete = new AtomicBoolean();
        new JavaIsoVisitor<Integer>() {
            @Override
            public J.NewClass visitNewClass(J.NewClass newClass, Integer p) {
                addThrown(newClass.getMethodType());
                visit(newClass.getEnclosing(), p);
                for (Expression argument : newClass.getArguments()) {
                    visit(argument, p);
                }
                // Of an anonymous class body, only instance initializers run here, and they may throw (JLS 11.2.3)
                if (newClass.getBody() != null) {
                    for (Statement member : newClass.getBody().getStatements()) {
                        if (member instanceof J.Block && !((J.Block) member).isStatic() ||
                                member instanceof J.VariableDeclarations && !((J.VariableDeclarations) member).hasModifier(J.Modifier.Type.Static)) {
                            visit(member, p);
                        }
                    }
                }
                return newClass;
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, Integer p) {
                addThrown(method.getMethodType());
                return super.visitMethodInvocation(method, p);
            }

            @Override
            public J.Lambda visitLambda(J.Lambda lambda, Integer p) {
                return lambda;
            }

            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, Integer p) {
                return classDecl;
            }

            @Override
            public J.Throw visitThrow(J.Throw aThrow, Integer p) {
                JavaType type = aThrow.getException().getType();
                if (TypeUtils.isWellFormedType(type)) {
                    thrown.add(type);
                } else {
                    incomplete.set(true);
                }
                return super.visitThrow(aThrow, p);
            }

            @Override
            public J.Try visitTry(J.Try nestedTry, Integer p) {
                List<JavaType> fromBody = new ArrayList<>();
                if (nestedTry.getResources() != null) {
                    for (J.Try.Resource resource : nestedTry.getResources()) {
                        Optional<JavaType.Method> close = closeMethod(resource);
                        if (close.isPresent()) {
                            fromBody.addAll(close.get().getThrownExceptions());
                        } else {
                            incomplete.set(true);
                        }
                        collect(resource, fromBody);
                    }
                }
                collect(nestedTry.getBody(), fromBody);
                // What the nested try catches doesn't reach this one
                for (J.Try.Catch aCatch : nestedTry.getCatches()) {
                    fromBody.removeIf(t -> caughtTypes(aCatch).stream().anyMatch(a -> TypeUtils.isAssignableTo(a, t)));
                    visit(aCatch.getBody(), p);
                }
                thrown.addAll(fromBody);
                visit(nestedTry.getFinally(), p);
                return nestedTry;
            }

            private void collect(J j, List<JavaType> into) {
                List<JavaType> nested = thrownBy(j);
                if (nested == null) {
                    incomplete.set(true);
                } else {
                    into.addAll(nested);
                }
            }

            // A `throws E` is not substituted at the call, so it may be any exception. `isWellFormedType` does
            // not reach a method's thrown exceptions, and an `Unknown` among them is assignable to nothing.
            private void addThrown(JavaType.@Nullable Method type) {
                if (!TypeUtils.isWellFormedType(type) || type.getThrownExceptions().stream().anyMatch(t ->
                        t instanceof JavaType.GenericTypeVariable || !TypeUtils.isWellFormedType(t))) {
                    incomplete.set(true);
                } else {
                    thrown.addAll(type.getThrownExceptions());
                }
            }
        }.visit(tree, 0);
        return incomplete.get() || !thrown.stream().allMatch(TypeUtils::isWellFormedType) ? null : thrown;
    }
}
