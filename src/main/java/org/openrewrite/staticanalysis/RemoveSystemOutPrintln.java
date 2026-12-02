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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.SourceFile;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.TypeUtils;

import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.util.Collections.singleton;
import static java.util.stream.Collectors.toList;

public class RemoveSystemOutPrintln extends Recipe {
    private static final MethodMatcher SYSTEM_OUT_PRINTLN = new MethodMatcher("java.io.PrintStream println(..)");

    // No-argument accessors and conversions by convention. `getAndIncrement()`, `getNextId()` and `getOrCreate()`
    // are named for what they change
    private static final Pattern ACCESSOR = Pattern.compile(
            "(?!get(And|Or)[A-Z]|getNext)(get|is|to|as)[A-Z].*|size|length|name|ordinal|hashCode");

    // Named as accessors, but they send a request, advance a position or run code they are handed
    private static final List<MethodMatcher> ACCESSORS_WITH_SIDE_EFFECT = matchers(
            "java.net.URLConnection get*()",
            "java.net.URL getContent()",
            "java.nio.Buffer get*()",
            "java.util.function.* getAs*()",
            "javax.xml.stream.XMLStreamReader getElementText()",
            "java.sql.Statement getMoreResults()",
            "javax.sql.DataSource getConnection()");

    private static final List<MethodMatcher> SIDE_EFFECT_FREE_METHODS = matchers(
            // Final and immutable, so none of their methods changes state
            "java.lang.String *(..)",
            "java.lang.Boolean *(..)",
            "java.lang.Byte *(..)",
            "java.lang.Character *(..)",
            "java.lang.Short *(..)",
            "java.lang.Integer *(..)",
            "java.lang.Long *(..)",
            "java.lang.Float *(..)",
            "java.lang.Double *(..)",
            "java.lang.Object equals(..)",
            "java.lang.Math *(..)",
            "java.lang.Number *Value()",
            "java.lang.System currentTimeMillis()",
            "java.lang.System nanoTime()",
            "java.lang.System getProperty(..)",
            "java.lang.System getenv(..)",
            "java.lang.System lineSeparator()",
            "java.lang.System identityHashCode(..)",
            "java.lang.Thread currentThread()",
            "java.io.File exists()",
            "java.time..* now()",
            "java.util.Objects toString(..)",
            "java.util.Objects equals(..)",
            "java.util.Objects hash(..)",
            "java.util.Objects hashCode(..)",
            "java.util.Arrays toString(..)",
            "java.util.Arrays deepToString(..)",
            "java.util.Arrays asList(..)",
            "java.util.Collections empty*()",
            "java.util.Collection contains(..)",
            "java.util.List get(int)",
            "java.util.List indexOf(..)",
            "java.util.Queue peek()",
            "java.util.Map get(..)",
            "java.util.Map getOrDefault(..)",
            "java.util.Map containsKey(..)",
            "java.util.Map containsValue(..)",
            "java.util.Map keySet()",
            "java.util.Map values()",
            "java.util.Map entrySet()",
            "java.util.Optional get()",
            "java.util.Optional orElse(..)",
            "java.util.concurrent.atomic.* get()",
            "java.util.regex.Matcher group(..)",
            "com.fasterxml.jackson.databind.ObjectMapper writeValueAsString(..)",
            "com.fasterxml.jackson.databind.ObjectMapper writerWithDefaultPrettyPrinter()",
            "com.fasterxml.jackson.databind.ObjectWriter writeValueAsString(..)",
            "com.google.gson.Gson toJson(..)");

    private static List<MethodMatcher> matchers(String... patterns) {
        return Stream.of(patterns).map(pattern -> new MethodMatcher(pattern, true)).collect(toList());
    }

    @Getter
    final String displayName = "Remove `System.out#println` and `System.err#println` statements";

    @Getter
    final String description = "Print statements are often left accidentally after debugging an issue. " +
            "This recipe removes `System.out#println` and `System.err#println` statements whose argument has no side effect. " +
            "Assignments, increments and decrements in the argument are left behind as statements of their own, " +
            "so `System.out.println(count++)` becomes `count++;`. A statement whose argument calls any other method or a constructor " +
            "is left alone, except for methods of `String` and the primitive wrappers, calls without arguments named as accessors or " +
            "conversions such as `getName()`, `size()` or `toJson()`, and a few well-known methods such as `Map#get`. " +
            "Production code should use a logging framework instead.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S106");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(10);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(SYSTEM_OUT_PRINTLN), new JavaVisitor<ExecutionContext>() {
            private static final String HOISTED = "hoisted";

            @Override
            public @Nullable J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                if (SYSTEM_OUT_PRINTLN.matches(method) &&
                        method.getSelect() instanceof J.FieldAccess &&
                        TypeUtils.isAssignableTo("java.lang.System", ((J.FieldAccess) method.getSelect()).getTarget().getType())) {
                    ArgumentEffects effects = new ArgumentEffects();
                    for (Expression argument : method.getArguments()) {
                        effects.visit(argument, 0);
                    }
                    if (!effects.other) {
                        if (effects.hoistable.isEmpty()) {
                            return StatementRemoval.remove(getCursor(), method);
                        }
                        if (canHoist(effects.hoistable.size())) {
                            return hoist(method, effects.hoistable);
                        }
                    }
                }
                return super.visitMethodInvocation(method, ctx);
            }

            private boolean canHoist(int statements) {
                Object parent = getCursor().getParentTreeCursor().getValue();
                return getCursor().firstEnclosing(SourceFile.class) instanceof J.CompilationUnit &&
                        (statements == 1 ? !(parent instanceof J.Lambda) :
                                parent instanceof J.Block || parent instanceof J.Case && StatementRemoval.isListElement(getCursor()));
            }

            private Statement hoist(J.MethodInvocation println, List<Statement> hoistable) {
                Space prefix = println.getPrefix();
                Statement first = hoistable.get(0).withPrefix(prefix);
                if (hoistable.size() > 1) {
                    String last = prefix.getLastWhitespace();
                    Space indent = Space.format(last.contains("\n") ? last : prefix.getWhitespace());
                    // The block or `case` that holds the statement adds the others after the first
                    getCursor().getParentTreeCursor().computeMessageIfAbsent(HOISTED, k -> new HashMap<UUID, List<Statement>>())
                            .put(first.getId(), ListUtils.map(hoistable.subList(1, hoistable.size()), statement -> statement.withPrefix(indent)));
                }
                return first;
            }

            @Override
            public J visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = (J.Block) super.visitBlock(block, ctx);
                return b.withStatements(withHoisted(b.getStatements()));
            }

            @Override
            public J visitCase(J.Case case_, ExecutionContext ctx) {
                J.Case c = (J.Case) super.visitCase(case_, ctx);
                return c.withStatements(withHoisted(c.getStatements()));
            }

            private List<Statement> withHoisted(List<Statement> statements) {
                Map<UUID, List<Statement>> hoisted = getCursor().getMessage(HOISTED);
                return hoisted == null ? statements : ListUtils.flatMap(statements, statement -> {
                    List<Statement> others = hoisted.get(statement.getId());
                    return others == null ? statement : ListUtils.concat(statement, others);
                });
            }
        });
    }

    /**
     * What evaluating an expression does besides producing its value: the assignments, increments and decrements
     * that are evaluated exactly once, in evaluation order, and whether there is any other effect.
     */
    private static class ArgumentEffects extends JavaIsoVisitor<Integer> {
        final List<Statement> hoistable = new ArrayList<>();
        boolean other;
        private int conditional;

        @Override
        public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, Integer p) {
            JavaType.Method type = method.getMethodType();
            if (type != null && (
                    (method.getArguments().get(0) instanceof J.Empty &&
                            ACCESSOR.matcher(method.getSimpleName()).matches() &&
                            ACCESSORS_WITH_SIDE_EFFECT.stream().noneMatch(matcher -> matcher.matches(method))) ||
                    SIDE_EFFECT_FREE_METHODS.stream().anyMatch(matcher -> matcher.matches(method)))) {
                return super.visitMethodInvocation(method, p);
            }
            other = true;
            return method;
        }

        @Override
        public J.NewClass visitNewClass(J.NewClass newClass, Integer p) {
            other = true;
            return newClass;
        }

        @Override
        public J.Assignment visitAssignment(J.Assignment assignment, Integer p) {
            return found(assignment);
        }

        @Override
        public J.AssignmentOperation visitAssignmentOperation(J.AssignmentOperation assignOp, Integer p) {
            return found(assignOp);
        }

        @Override
        public J.Unary visitUnary(J.Unary unary, Integer p) {
            return unary.getOperator().isModifying() ? found(unary) : super.visitUnary(unary, p);
        }

        // Not visited any further: what it holds stays with it
        private <T extends Statement> T found(T statement) {
            if (conditional > 0) {
                other = true;
            } else {
                hoistable.add(statement);
            }
            return statement;
        }

        @Override
        public J.Binary visitBinary(J.Binary binary, Integer p) {
            if (binary.getOperator() != J.Binary.Type.And && binary.getOperator() != J.Binary.Type.Or) {
                return super.visitBinary(binary, p);
            }
            visit(binary.getLeft(), p);
            conditional++;
            visit(binary.getRight(), p);
            conditional--;
            return binary;
        }

        @Override
        public J.Ternary visitTernary(J.Ternary ternary, Integer p) {
            visit(ternary.getCondition(), p);
            conditional++;
            visit(ternary.getTruePart(), p);
            visit(ternary.getFalsePart(), p);
            conditional--;
            return ternary;
        }

        @Override
        public J.Lambda visitLambda(J.Lambda lambda, Integer p) {
            conditional++;
            super.visitLambda(lambda, p);
            conditional--;
            return lambda;
        }

        @Override
        public J.MemberReference visitMemberReference(J.MemberReference memberRef, Integer p) {
            // Whoever receives it may call it
            other = true;
            return memberRef;
        }

        @Override
        public J.SwitchExpression visitSwitchExpression(J.SwitchExpression switch_, Integer p) {
            conditional++;
            super.visitSwitchExpression(switch_, p);
            conditional--;
            return switch_;
        }
    }
}
