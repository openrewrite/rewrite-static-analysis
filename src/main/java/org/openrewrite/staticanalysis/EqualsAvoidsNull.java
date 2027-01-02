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
import org.openrewrite.java.AnnotationMatcher;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.service.AnnotationService;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;

import java.time.Duration;
import java.util.Set;
import java.util.regex.Pattern;

import static java.time.Duration.ofMinutes;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;
import static java.util.Objects.requireNonNull;

import static org.openrewrite.java.ParenthesizeVisitor.maybeParenthesize;
import static org.openrewrite.java.search.SemanticallyEqual.areEqual;
import static org.openrewrite.java.tree.J.Literal.isLiteralValue;
import static org.openrewrite.staticanalysis.SideEffects.mayHaveSideEffects;

@EqualsAndHashCode(callSuper = false)
@Value
public class EqualsAvoidsNull extends Recipe {

    private static final AnnotationMatcher BEFORE_TEMPLATE =
            new AnnotationMatcher("@com.google.errorprone.refaster.annotation.BeforeTemplate");

    private static final String JAVA_LANG_STRING = "java.lang.String";
    private static final String JAVA_LANG_OBJECT = "java.lang.Object";

    private static final MethodMatcher EQUALS_STRING = new MethodMatcher(JAVA_LANG_STRING + " equals(" + JAVA_LANG_OBJECT + ")");
    private static final MethodMatcher EQUALS_IGNORE_CASE = new MethodMatcher(JAVA_LANG_STRING + " equalsIgnoreCase(" + JAVA_LANG_STRING + ")");
    private static final MethodMatcher CONTENT_EQUALS = new MethodMatcher(JAVA_LANG_STRING + " contentEquals(java.lang.CharSequence)");

    private static final Pattern READ_NAME = Pattern.compile("(?:get(?!And)|is|has|to)(?:\\P{Lower}.*)?|name|value|key");

    String displayName = "Equals avoids null";

    String description = "Checks that any combination of `String` literals is on the left side " +
                "of an `equals()` comparison. Also checks for `String` literals assigned " +
                "to some field (such as `someString.equals(anotherString = \"text\")`). " +
                "It also removes redundant null checks in conjunction with `equals()` comparisons. " +
                "Placing the literal on the left side prevents `NullPointerException`s, " +
                "since a literal can never be null and its `equals` method handles null " +
                "arguments safely. Comparisons on `Object` receivers are left unchanged because their `equals` " +
                "implementation may have observable effects. Groovy source is left unchanged because equality receiver dispatch can be customized.";

    Set<String> tags = singleton("RSPEC-S1132");

    Duration estimatedEffortPerOccurrence = ofMinutes(10);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(
                Preconditions.or(
                        new UsesMethod<>(EQUALS_STRING),
                        new UsesMethod<>(EQUALS_IGNORE_CASE),
                        new UsesMethod<>(CONTENT_EQUALS)),
                new JavaVisitor<ExecutionContext>() {
                    @Override
                    public @Nullable J visit(@Nullable Tree tree, ExecutionContext ctx) {
                        if (tree instanceof SourceFile) {
                            SourceFile source = (SourceFile) tree;
                            String path = source.getSourcePath().toString();
                            // Avoid an optional Groovy class reference and retain dynamic equality dispatch.
                            // A standalone invocation is a Statement, but replacing it with a bare Binary is not.
                            if (tree.getClass().getName().startsWith("org.openrewrite.groovy.") ||
                                path.endsWith(".groovy") || path.endsWith(".gradle")) {
                                return (J) tree;
                            }
                        }
                        return super.visit(tree, ctx);
                    }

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

                        if (mi.getSelect() == null || mi.getSelect() instanceof J.Literal ||
                            !isStringComparisonMethod(mi) || !hasCompatibleArgument(mi)) {
                            return mi;
                        }

                        Expression firstArgument = mi.getArguments().get(0);
                        if (firstArgument.getType() != JavaType.Primitive.Null) {
                            return literalsFirstInComparisons(mi, firstArgument);
                        }
                        return StatementRemoval.needsStatementExpression(getCursor()) ? mi : literalsFirstInComparisonsNull(mi, firstArgument);
                    }

                    @Override
                    public J visitBinary(J.Binary binary, ExecutionContext ctx) {
                        // First swap order of method invocation select and argument
                        J.Binary b = (J.Binary) super.visitBinary(binary, ctx);

                        // Independent of changes above, clear out unnecessary null comparisons
                        if (b.getLeft() instanceof J.Binary &&
                                b.getOperator() == J.Binary.Type.And &&
                                isStringComparisonMethod(b.getRight()) &&
                                // Unlike equals, contentEquals throws on a null argument
                                !CONTENT_EQUALS.matches(b.getRight())) {
                            Expression nullCheckedLeft = nullCheckedArgument((J.Binary) b.getLeft());
                            if (nullCheckedLeft != null &&
                                !mayHaveSideEffects(nullCheckedLeft, EqualsAvoidsNull::isRead) &&
                                areEqual(nullCheckedLeft, ((J.MethodInvocation) b.getRight()).getArguments().get(0))) {
                                return b.getRight().withPrefix(prefixOfWord(binary, binary.getLeft(), b.getRight()));
                            }
                        }
                        return b;
                    }

                    /**
                     * The prefix for a replacement of {@code original}. In {@code return(a) != null && ...} nothing has
                     * to separate the keyword from the parenthesis, but a name would join it.
                     */
                    private Space prefixOfWord(Expression original, Expression originalStart, Expression replacement) {
                        return original.getPrefix().isEmpty() && startsWithParenthesis(originalStart) &&
                               !startsWithParenthesis(replacement) && !(firstOperand(replacement) instanceof J.Literal) &&
                               followsKeyword(original) ? Space.SINGLE_SPACE : original.getPrefix();
                    }

                    private boolean startsWithParenthesis(Expression expression) {
                        return firstOperand(expression) instanceof J.Parentheses;
                    }

                    private Expression firstOperand(Expression expression) {
                        Expression first = expression instanceof J.Binary ? ((J.Binary) expression).getLeft() :
                                expression instanceof J.MethodInvocation ? ((J.MethodInvocation) expression).getSelect() :
                                        expression instanceof J.FieldAccess ? ((J.FieldAccess) expression).getTarget() :
                                                expression instanceof J.ArrayAccess ? ((J.ArrayAccess) expression).getIndexed() : null;
                        return first == null ? expression : firstOperand(first);
                    }

                    private boolean followsKeyword(J expression) {
                        J child = expression;
                        for (Cursor cursor = getCursor().getParentTreeCursor(); child.getPrefix().isEmpty(); cursor = cursor.getParentTreeCursor()) {
                            Object parent = cursor.getValue();
                            if (parent instanceof J.Return || parent instanceof J.Yield) {
                                return true;
                            }
                            if (parent instanceof J.Assert) {
                                return ((J.Assert) parent).getCondition().isScope(child);
                            }
                            if (parent instanceof J.Case) {
                                Expression guard = ((J.Case) parent).getGuard();
                                return guard != null && guard.isScope(child);
                            }
                            if (!(parent instanceof J.Binary && ((J.Binary) parent).getLeft().isScope(child) ||
                                  parent instanceof J.Ternary && ((J.Ternary) parent).getCondition().isScope(child))) {
                                return false;
                            }
                            child = (J) parent;
                        }
                        return false;
                    }

                    private @Nullable Expression nullCheckedArgument(J.Binary binary) {
                        if (binary.getOperator() == J.Binary.Type.NotEqual) {
                            if (isLiteralValue(binary.getLeft(), null)) {
                                return binary.getRight();
                            }
                            if (isLiteralValue(binary.getRight(), null)) {
                                return binary.getLeft();
                            }
                        }
                        return null;
                    }

                    private boolean hasCompatibleArgument(J.MethodInvocation m) {
                        if (m.getArguments().isEmpty()) {
                            return false;
                        }
                        Expression firstArgument = m.getArguments().get(0);
                        if (firstArgument instanceof J.Literal) {
                            return true;
                        }
                        if (firstArgument instanceof J.FieldAccess) {
                            firstArgument = ((J.FieldAccess) firstArgument).getName();
                        }
                        if (firstArgument instanceof J.Identifier) {
                            JavaType.Variable fieldType = ((J.Identifier) firstArgument).getFieldType();
                            // Another class has its own equals, and no contentEquals
                            return fieldType != null && fieldType.hasFlags(Flag.Static, Flag.Final) &&
                                   TypeUtils.isString(fieldType.getType());
                        }
                        return false;
                    }

                    private boolean isStringComparisonMethod(J j) {
                        if (j instanceof J.MethodInvocation) {
                            J.MethodInvocation mi = (J.MethodInvocation) j;
                            return EQUALS_STRING.matches(mi) ||
                                    EQUALS_IGNORE_CASE.matches(mi) ||
                                    CONTENT_EQUALS.matches(mi);
                        }
                        return false;
                    }

                    private J literalsFirstInComparisonsNull(J.MethodInvocation m, Expression firstArgument) {
                        return maybeParenthesize(new J.Binary(Tree.randomId(),
                                m.getPrefix(),
                                Markers.EMPTY,
                                requireNonNull(m.getSelect()),
                                JLeftPadded.build(J.Binary.Type.Equal).withBefore(Space.SINGLE_SPACE),
                                firstArgument.withPrefix(Space.SINGLE_SPACE),
                                JavaType.Primitive.Boolean), getCursor());
                    }

                    private J.MethodInvocation literalsFirstInComparisons(J.MethodInvocation m,
                                                                          Expression firstArgument) {
                        if (!(firstArgument instanceof J.Literal) && !(m.getSelect() instanceof J.Literal)) {
                            if (firstArgument.toString().compareTo(m.getSelect().toString()) > 0) {
                                // Don't swap the order to avoid thrashing.
                                // toString() is a somewhat arbitrary criterion, but at least it's deterministic.
                                return m;
                            }
                        }

                        Space prefix = requireNonNull(m.getSelect()).getPrefix();
                        boolean wouldJoinKeyword = prefix.isEmpty() && startsWithParenthesis(m.getSelect()) &&
                                                   !(firstArgument instanceof J.Literal) && followsKeyword(m);
                        return m.withSelect(firstArgument.withPrefix(wouldJoinKeyword ? Space.SINGLE_SPACE : prefix))
                                .withArguments(singletonList(m.getSelect().withPrefix(Space.EMPTY)));
                    }
                });
    }

    /**
     * Whether a call reads a value, so that it answers the same a second time. {@code next()} or {@code readLine()} does not.
     */
    private static boolean isRead(J.MethodInvocation method) {
        if (method.getMethodType() != null && TypeUtils.isOfClassType(method.getMethodType().getDeclaringType(), JAVA_LANG_STRING)) {
            return true;
        }
        return READ_NAME.matcher(method.getSimpleName()).matches();
    }
}
