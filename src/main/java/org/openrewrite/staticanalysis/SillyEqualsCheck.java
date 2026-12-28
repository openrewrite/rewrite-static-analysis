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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.SearchResult;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static java.util.Collections.singleton;

@Value
@EqualsAndHashCode(callSuper = false)
public class SillyEqualsCheck extends Recipe {
    private static final MethodMatcher EQUALS_MATCHER = new MethodMatcher("java.lang.Object equals(java.lang.Object)", true);
    private static final Set<String> ARRAY_SUPERTYPES = new HashSet<>(Arrays.asList(
            "java.lang.Object", "java.lang.Cloneable", "java.io.Serializable"));

    // These declare `equals`, but do not let objects of unrelated subtypes equal each other
    private static final Set<String> EQUALS_WITHIN_ONE_CLASS = new HashSet<>(Arrays.asList(
            "java.lang.Object", "java.lang.Enum", "java.lang.Record", "java.util.Collection"));

    final String displayName = "Silly equality checks should not be made";

    final String description = "Detects `.equals()` calls that compare incompatible types and return `false`, unless a class has an `equals` that accepts other types. " +
            "Replaces `.equals(null)` with `== null` and array `.equals()` with `Arrays.equals()`. " +
            "An `.equals(null)` call checked by an `assert` statement or an `assert*` method is left alone, as it tests that `equals` method. " +
            "Flags comparisons between unrelated types or between arrays and non-arrays.";

    final Set<String> tags = singleton("RSPEC-S2159");

    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(5);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(EQUALS_MATCHER), new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);
                if (!EQUALS_MATCHER.matches(mi) || mi.getSelect() == null) {
                    return mi;
                }

                Expression arg = mi.getArguments().get(0);

                // Case: x.equals(null) -> x == null
                if (J.Literal.isLiteralValue(arg, null)) {
                    if (StatementRemoval.needsStatementExpression(getCursor())) {
                        return mi;
                    }
                    // Stops at `JLeftPadded`, so the detail message of an `assert` does not count as its condition
                    Cursor parent = getCursor().dropParentWhile(is -> !(is instanceof Tree || is instanceof JLeftPadded) ||
                            is instanceof J.Parentheses ||
                            is instanceof J.Unary && ((J.Unary) is).getOperator() == J.Unary.Type.Not);
                    // An assertion on what `equals(null)` returns tests that `equals`, rather than checking for null.
                    // Matched by name, so assertion libraries missing from the classpath still count.
                    if (parent.getValue() instanceof J.Assert ||
                        parent.getValue() instanceof J.MethodInvocation &&
                        ((J.MethodInvocation) parent.getValue()).getSimpleName().startsWith("assert")) {
                        return mi;
                    }
                    return replaceWithEqualityCheck(mi);
                }

                JavaType selectType = mi.getSelect().getType();
                JavaType argType = arg.getType();
                if (selectType == null || argType == null) {
                    return mi;
                }

                JavaType.Array selectArray = TypeUtils.asArray(selectType);
                JavaType.Array argArray = TypeUtils.asArray(argType);

                // Case: both arrays -> Arrays.equals() or Arrays.deepEquals() for multidimensional
                if (selectArray != null && argArray != null) {
                    maybeAddImport("java.util.Arrays");
                    boolean multidimensional = selectArray.getElemType() instanceof JavaType.Array;
                    String arrayMethod = multidimensional ? "deepEquals" : "equals";
                    return JavaTemplate.builder("Arrays." + arrayMethod + "(#{any()}, #{any()})")
                            .imports("java.util.Arrays")
                            .build()
                            .apply(getCursor(), mi.getCoordinates().replace(), mi.getSelect(), arg);
                }

                // Case: array vs non-array -> always false, unless the other side's type is one that arrays have
                if (selectArray != null || argArray != null) {
                    JavaType other = selectArray != null ? argType : selectType;
                    return mayBeArray(other) ? mi : SearchResult.found(mi, hasOwnEquals(other) ?
                            "One side is an array and the other is not, so this is probably always `false`." :
                            "An array is never equal to a value that is not an array, so this is always `false`.");
                }

                // Case: unrelated types -> always false
                JavaType.FullyQualified selectFq = TypeUtils.asFullyQualified(selectType);
                JavaType.FullyQualified argFq = TypeUtils.asFullyQualified(argType);
                if (selectFq == null || argFq == null) {
                    return mi;
                }
                if (TypeUtils.isOfClassType(selectType, "java.lang.Object") ||
                    TypeUtils.isOfClassType(argType, "java.lang.Object")) {
                    return mi;
                }
                if (neverEqual(selectFq, argFq)) {
                    return SearchResult.found(mi, "`" + selectFq.getFullyQualifiedName() + "` and `" +
                            argFq.getFullyQualifiedName() + "` are unrelated types, so this is " +
                            (hasOwnEquals(selectFq) || hasOwnEquals(argFq) ? "probably " : "") + "always `false`.");
                }

                return mi;
            }

            private J replaceWithEqualityCheck(J.MethodInvocation mi) {
                Cursor parent = getCursor().getParentTreeCursor();
                while (parent.getValue() instanceof J.Parentheses) {
                    parent = parent.getParentTreeCursor();
                }
                boolean isNot = parent.getValue() instanceof J.Unary &&
                        ((J.Unary) parent.getValue()).getOperator() == J.Unary.Type.Not;
                if (isNot) {
                    parent.putMessage("REMOVE_UNARY_NOT", parent.getValue());
                }
                String operator = isNot ? "!=" : "==";
                return JavaTemplate.apply("#{any()} " + operator + " null",
                        updateCursor(mi),
                        mi.getCoordinates().replace(),
                        mi.getSelect());
            }

            @Override
            public J visitUnary(J.Unary unary, ExecutionContext ctx) {
                J j = super.visitUnary(unary, ctx);
                J.Unary asUnary = (J.Unary) j;
                if (asUnary.equals(getCursor().pollMessage("REMOVE_UNARY_NOT"))) {
                    return asUnary.getExpression().unwrap().withPrefix(asUnary.getPrefix());
                }
                return j;
            }
        });
    }

    private static boolean mayBeArray(JavaType type) {
        if (type instanceof JavaType.GenericTypeVariable) {
            JavaType.GenericTypeVariable variable = (JavaType.GenericTypeVariable) type;
            return variable.getVariance() == JavaType.GenericTypeVariable.Variance.CONTRAVARIANT ||
                   variable.getBounds().stream().allMatch(SillyEqualsCheck::mayBeArray);
        }
        if (type instanceof JavaType.FullyQualified && !(type instanceof JavaType.Unknown)) {
            return ARRAY_SUPERTYPES.contains(((JavaType.FullyQualified) type).getFullyQualifiedName());
        }
        return !(type instanceof JavaType.Primitive);
    }

    // Types are compared by name, as type arguments do not decide what `equals` returns
    private static boolean neverEqual(JavaType.FullyQualified a, JavaType.FullyQualified b) {
        // The contract of `Collection.equals` keeps a list from equaling a set, and no class can implement both `Map` and `Collection`
        if (areOneEach("java.util.List", "java.util.Set", a, b) || areOneEach("java.util.Map", "java.util.Collection", a, b)) {
            return true;
        }
        return !mayBeInstanceOf(a, b) && !mayBeInstanceOf(b, a) && !shareEquals(a, b);
    }

    private static boolean areOneEach(String type, String otherType, JavaType.FullyQualified a, JavaType.FullyQualified b) {
        return TypeUtils.isAssignableTo(type, a) && TypeUtils.isAssignableTo(otherType, b) ||
               TypeUtils.isAssignableTo(type, b) && TypeUtils.isAssignableTo(otherType, a);
    }

    /**
     * Whether an object of type `a` can also be a `b`. A subclass of `a` can implement an interface that `a` does not.
     */
    private static boolean mayBeInstanceOf(JavaType.FullyQualified a, JavaType.FullyQualified b) {
        return TypeUtils.isAssignableTo(b.getFullyQualifiedName(), a) ||
               b.getKind() == JavaType.FullyQualified.Kind.Interface && !a.hasFlags(Flag.Final);
    }

    /**
     * Whether a supertype of both types declares `equals`, as `List`, `Set` and `Map` do to let their implementations
     * equal each other.
     */
    private static boolean shareEquals(JavaType.@Nullable FullyQualified a, JavaType.FullyQualified b) {
        if (a == null) {
            return false;
        }
        if (!EQUALS_WITHIN_ONE_CLASS.contains(a.getFullyQualifiedName()) &&
            TypeUtils.isAssignableTo(a.getFullyQualifiedName(), b) &&
            declaresEquals(a)) {
            return true;
        }
        return shareEquals(a.getSupertype(), b) || a.getInterfaces().stream().anyMatch(i -> shareEquals(i, b));
    }

    /**
     * Whether a type outside the JDK declares or inherits an `equals` of its own, which may accept other types. The one
     * that the compiler generates for a record is `final` and only accepts that record.
     */
    private static boolean hasOwnEquals(@Nullable JavaType type) {
        if (type instanceof JavaType.GenericTypeVariable) {
            return ((JavaType.GenericTypeVariable) type).getBounds().stream().anyMatch(SillyEqualsCheck::hasOwnEquals);
        }
        if (!(type instanceof JavaType.FullyQualified) || ((JavaType.FullyQualified) type).getFullyQualifiedName().startsWith("java.")) {
            return false;
        }
        JavaType.FullyQualified fq = (JavaType.FullyQualified) type;
        boolean generated = fq.getKind() == JavaType.FullyQualified.Kind.Record &&
                fq.getMethods().stream().anyMatch(m -> isEquals(m) && m.hasFlags(Flag.Final));
        return declaresEquals(fq) && !generated || hasOwnEquals(fq.getSupertype()) || fq.getInterfaces().stream().anyMatch(SillyEqualsCheck::hasOwnEquals);
    }

    private static boolean declaresEquals(JavaType.FullyQualified type) {
        return type.getMethods().stream().anyMatch(SillyEqualsCheck::isEquals);
    }

    private static boolean isEquals(JavaType.Method method) {
        return "equals".equals(method.getName()) && method.getParameterTypes().size() == 1 &&
                TypeUtils.isObject(method.getParameterTypes().get(0));
    }
}
