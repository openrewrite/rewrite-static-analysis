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
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static java.util.Collections.singleton;

public class NoToStringOnStringType extends Recipe {
    private static final AnnotationMatcher BEFORE_TEMPLATE =
            new AnnotationMatcher("@com.google.errorprone.refaster.annotation.BeforeTemplate");
    private static final MethodMatcher TO_STRING = new MethodMatcher("java.lang.String toString()");
    private static final MethodMatcher TRIM = new MethodMatcher("java.lang.String trim()");
    private static final MethodMatcher VALUE_OF = new MethodMatcher("java.lang.String valueOf(..)");
    private static final MethodMatcher VALUE_OF_OBJECT = new MethodMatcher("java.lang.String valueOf(java.lang.Object)");

    @Getter
    final String displayName = "Unnecessary `String#toString`";

    @Getter
    final String description = "Remove unnecessary `String#toString` invocations on objects which are already a string. " +
            "Calling `toString()` on something that is already a `String` is redundant and clutters the code.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1858");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(TO_STRING), new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitMethodDeclaration(J.MethodDeclaration method, ExecutionContext ctx) {
                if (service(AnnotationService.class).getAllAnnotations(getCursor()).stream().anyMatch(BEFORE_TEMPLATE::matches)) {
                    return method;
                }
                return super.visitMethodDeclaration(method, ctx);
            }

            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);
                if (mi.getSelect() != null && TO_STRING.matches(mi) &&
                        !(catchesNpeInSameBody() && !isKnownNonNullReceiver(mi.getSelect())) &&
                        !StringConversion.createsConstantExpression(getCursor(), mi.getSelect()) &&
                        (!StatementRemoval.needsStatementExpression(getCursor()) ||
                        mi.getSelect() instanceof J.MethodInvocation || mi.getSelect() instanceof J.NewClass)) {
                    return mi.getSelect().withPrefix(mi.getPrefix());
                }
                return mi;
            }

            private boolean catchesNpeInSameBody() {
                Cursor child = getCursor();
                for (Cursor parent = child.getParentTreeCursor(); !parent.isRoot(); parent = parent.getParentTreeCursor()) {
                    Object tree = parent.getValue();
                    if (tree instanceof J.MethodDeclaration || tree instanceof J.Lambda || tree instanceof J.ClassDeclaration) {
                        return false;
                    }
                    if (tree instanceof J.Try) {
                        J.Try tried = (J.Try) tree;
                        boolean protectedPart = child.getValue() == tried.getBody() ||
                                tried.getResources() != null && tried.getResources().contains(child.getValue());
                        if (protectedPart && tried.getCatches().stream().anyMatch(caught ->
                                canCatchNpe(caught.getParameter().getTree().getType()))) {
                            return true;
                        }
                    }
                    child = parent;
                }
                return false;
            }

            private boolean canCatchNpe(JavaType type) {
                if (type instanceof JavaType.MultiCatch) {
                    return ((JavaType.MultiCatch) type).getThrowableTypes().stream().anyMatch(this::canCatchNpe);
                }
                return TypeUtils.isOfClassType(type, "java.lang.NullPointerException") ||
                        TypeUtils.isOfClassType(type, "java.lang.RuntimeException") ||
                        TypeUtils.isOfClassType(type, "java.lang.Exception") ||
                        TypeUtils.isOfClassType(type, "java.lang.Throwable");
            }

            private boolean isKnownNonNullReceiver(Expression expression) {
                return isKnownNonNullReceiver(expression, true);
            }

            private boolean isKnownNonNullReceiver(Expression expression, boolean inspectVisibleMethod) {
                Expression e = expression.unwrap();
                if (e instanceof J.Literal) {
                    return ((J.Literal) e).getValue() instanceof String;
                }
                if (e instanceof J.NewClass) {
                    return TypeUtils.isString(e.getType());
                }
                if (e instanceof J.Binary) {
                    return ((J.Binary) e).getOperator() == J.Binary.Type.Addition && TypeUtils.isString(e.getType());
                }
                // These final String APIs return a nonnull String whenever they complete normally.
                if (!(e instanceof J.MethodInvocation)) {
                    return false;
                }
                J.MethodInvocation call = (J.MethodInvocation) e;
                if (TO_STRING.matches(call) || TRIM.matches(call)) {
                    return true;
                }
                if (VALUE_OF.matches(call)) {
                    // An arbitrary Object.toString override may itself return null.
                    return !VALUE_OF_OBJECT.matches(call) || TypeUtils.isString(call.getArguments().get(0).getType()) ||
                            J.Literal.isLiteralValue(call.getArguments().get(0), null);
                }
                JavaType.Method called = call.getMethodType();
                J.CompilationUnit cu = getCursor().firstEnclosing(J.CompilationUnit.class);
                if (!inspectVisibleMethod || called == null || cu == null ||
                        !called.hasFlags(Flag.Static) && !called.hasFlags(Flag.Private) && !called.hasFlags(Flag.Final)) {
                    return false;
                }
                AtomicReference<Expression> returned = new AtomicReference<>();
                new JavaIsoVisitor<AtomicReference<Expression>>() {
                    @Override
                    public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration declaration,
                                                                      AtomicReference<Expression> result) {
                        if (called.equals(declaration.getMethodType()) && declaration.getBody() != null &&
                                declaration.getBody().getStatements().size() == 1 &&
                                declaration.getBody().getStatements().get(0) instanceof J.Return) {
                            result.set(((J.Return) declaration.getBody().getStatements().get(0)).getExpression());
                            return declaration;
                        }
                        return super.visitMethodDeclaration(declaration, result);
                    }
                }.visit(cu, returned);
                return returned.get() != null && isKnownNonNullReceiver(returned.get(), false);
            }
        });
    }
}
