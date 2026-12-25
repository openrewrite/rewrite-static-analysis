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

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ExpectedToFail;
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import static org.assertj.core.api.Assertions.assertThat;

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings({"unchecked", "RedundantCast", "SimplifyStreamApiCallChains", "Convert2MethodRef", "CodeBlock2Expr", "RedundantOperationOnEmptyContainer", "ResultOfMethodCallIgnored", "rawtypes", "UnusedAssignment", "OptionalGetWithoutIsPresent"})
class ReplaceLambdaWithMethodReferenceTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new ReplaceLambdaWithMethodReference());
    }

    @DocumentExample
    @Test
    void functionMultiParamReference() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;
                                class Test {

                                    ChangeListener listener = (o, oldVal, newVal) -> {
                                        onChange(o, oldVal, newVal);
                                    };

                                    protected void onChange(ObservableValue<?> o, Object oldVal, Object newVal) {
                                        String strVal = newVal.toString();
                                        System.out.println(strVal);
                                    }

                                    interface ObservableValue<T> {
                                    }

                                    @FunctionalInterface
                                    interface ChangeListener<T> {
                                        void changed(ObservableValue<? extends T> observable, T oldValue, T newValue);
                                    }
                                }
                                """,
                        """
                                import java.util.function.Function;
                                class Test {

                                    ChangeListener listener = this::onChange;

                                    protected void onChange(ObservableValue<?> o, Object oldVal, Object newVal) {
                                        String strVal = newVal.toString();
                                        System.out.println(strVal);
                                    }

                                    interface ObservableValue<T> {
                                    }

                                    @FunctionalInterface
                                    interface ChangeListener<T> {
                                        void changed(ObservableValue<? extends T> observable, T oldValue, T newValue);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainExplicitLambdaParameterWithWildcardTarget() {
        rewriteRun(
                java(
                        """
                                import java.util.function.Consumer;
                                class Test {
                                    Consumer<?> field = (String value) -> value.trim();
                                    void accept(Consumer<?> consumer) {}
                                    void test() {
                                        accept((String value) -> value.trim());
                                        Consumer<?> local = (String value) -> value.trim();
                                        local = (String value) -> value.trim();
                                    }
                                    Consumer<?> create() { return (String value) -> value.trim(); }
                                }
                                """
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"@BeforeTemplate", "public @BeforeTemplate",
            "public @com.google.errorprone.refaster.annotation.BeforeTemplate"})
    void preserveRefasterBeforeTemplate(String annotation) {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(
                        """
                                package com.google.errorprone.refaster.annotation;
                                @java.lang.annotation.Target(java.lang.annotation.ElementType.METHOD)
                                public @interface BeforeTemplate {}
                                """
                )),
                java(
                        """
                                import com.google.errorprone.refaster.annotation.BeforeTemplate;
                                import java.util.Comparator;

                                class Test {
                                    %s
                                    Comparator<String> fromLambda() {
                                        return (a, b) -> a.compareToIgnoreCase(b);
                                    }
                                }
                                """.formatted(annotation)
                )
        );
    }

    @Test
    void preserveNullableBoundReceiverTiming() {
        rewriteRun(
                java(
                        """
                                import java.util.function.Supplier;
                                class A {
                                    final Object field = null;
                                    Supplier<String> parameter(Object value) {
                                        return () -> value.toString();
                                    }
                                    Supplier<String> local() {
                                        Object value = null;
                                        return () -> value.toString();
                                    }
                                    Supplier<String> field() {
                                        return () -> field.toString();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveStaticQualifierEvaluation() {
        rewriteRun(
                java(
                        """
                                import java.util.function.Supplier;
                                class A {
                                    static class Target { static String f() { return "value"; } }
                                    static class Holder { final Target target = null; }
                                    Supplier<String> field(Holder holder) {
                                        return () -> holder.target.f();
                                    }
                                    Supplier<String> array(Target[] values, int index) {
                                        return () -> values[index].f();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void stableNonNullBoundReceivers() {
        rewriteRun(
                java(
                        """
                                import java.util.function.Supplier;
                                class A {
                                    Supplier<String> literal() { return () -> " text ".trim(); }
                                    Supplier<String> type() { return () -> String.class.getName(); }
                                }
                                """,
                        """
                                import java.util.function.Supplier;
                                class A {
                                    Supplier<String> literal() { return " text "::trim; }
                                    Supplier<String> type() { return String.class::getName; }
                                }
                                """
                )
        );
    }

    @Test
    void instanceOf() {
        rewriteRun(
                //language=java
                java(
                        """
                                package org.test;
                                public class CheckType {
                                }
                                """
                ),
                java(
                        //language=java
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                import org.test.CheckType;

                                class Test {
                                    List<Object> method(List<Object> input) {
                                        return input.stream().filter(n -> n instanceof CheckType).collect(Collectors.toList());
                                    }
                                }
                                """,
                        //language=java
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                import org.test.CheckType;

                                class Test {
                                    List<Object> method(List<Object> input) {
                                        return input.stream().filter(CheckType.class::isInstance).collect(Collectors.toList());
                                    }
                                }
                                """,
                        spec -> spec.afterRecipe(cu -> new JavaIsoVisitor<>() {
                            @Override
                            public J.MemberReference visitMemberReference(J.MemberReference memberRef, Object o) {
                                assertThat(TypeUtils.isOfClassType(((J.FieldAccess) memberRef.getContaining()).getTarget().getType(),
                                        "org.test.CheckType")).isTrue();
                                return memberRef;
                            }
                        }.visit(cu, 0))
                )
        );
    }

    @Test
    void qualifiedInstanceOf() {
        rewriteRun(
                //language=java
                java(
                        """
                                package org.test;
                                public class CheckType {
                                }
                                """
                ),
                java(
                        //language=java
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> method(List<Object> input) {
                                        return input.stream().filter(n -> n instanceof org.test.CheckType).collect(Collectors.toList());
                                    }
                                }
                                """,
                        //language=java
                        """
                                import org.test.CheckType;

                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> method(List<Object> input) {
                                        return input.stream().filter(CheckType.class::isInstance).collect(Collectors.toList());
                                    }
                                }
                                """,
                        spec -> spec.afterRecipe(cu -> new JavaIsoVisitor<>() {
                            @Override
                            public J.MemberReference visitMemberReference(J.MemberReference memberRef, Object o) {
                                assertThat(TypeUtils.isOfClassType(((J.FieldAccess) memberRef.getContaining()).getTarget().getType(),
                                        "org.test.CheckType")).isTrue();
                                return memberRef;
                            }
                        }.visit(cu, 0))
                )
        );
    }

    @Test
    void typeFromSourcePath() {
        rewriteRun(
                //language=java
                java(
                        """
                                package org.test;
                                public class CheckType {
                                    Integer foo() {
                                        return 0;
                                    }
                                }
                                """
                ),
                java(
                        //language=java
                        """
                                import java.util.List;
                                import java.util.stream.Stream;
                                import org.test.CheckType;

                                class Test {
                                    Stream<Integer> method(List<CheckType> input) {
                                        return input.stream().map(n -> n.foo());
                                    }
                                }
                                """,
                        //language=java
                        """
                                import java.util.List;
                                import java.util.stream.Stream;
                                import org.test.CheckType;

                                class Test {
                                    Stream<Integer> method(List<CheckType> input) {
                                        return input.stream().map(CheckType::foo);
                                    }
                                }
                                """,
                        spec -> spec.afterRecipe(cu -> new JavaIsoVisitor<>() {
                            @Override
                            public J.MemberReference visitMemberReference(J.MemberReference memberRef, Object o) {
                                assertThat(TypeUtils.isOfClassType(((J.Identifier) memberRef.getContaining()).getType(),
                                        "org.test.CheckType")).isTrue();
                                return memberRef;
                            }
                        }.visit(cu, 0))
                )
        );
    }

    @Test
    void nonStaticMethods() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Collections;

                                class Test2 {
                                    class Test {
                                        Runnable r = () -> run();
                                        public void run() {
                                            Collections.singletonList(1).forEach(n -> run());
                                        }
                                    }
                                    void foo() {
                                        Test t = new Test();
                                        Runnable r = () -> t.run();
                                    }
                                }
                                """,
                        """
                                import java.util.Collections;

                                class Test2 {
                                    class Test {
                                        Runnable r = this::run;
                                        public void run() {
                                            Collections.singletonList(1).forEach(n -> run());
                                        }
                                    }
                                    void foo() {
                                        Test t = new Test();
                                        Runnable r = () -> t.run();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void staticMethods() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Collections;
                                class Test {
                                    Runnable r = () -> run();
                                    public static void run() {
                                        Collections.singletonList(1).forEach(n -> run());
                                    }
                                    static class Test2 {
                                        Runnable r = () -> Test.run();
                                    }
                                }
                                """,
                        """
                                import java.util.Collections;
                                class Test {
                                    Runnable r = Test::run;
                                    public static void run() {
                                        Collections.singletonList(1).forEach(n -> run());
                                    }
                                    static class Test2 {
                                        Runnable r = Test::run;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveSystemOutPrintReceiver() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                class Test {
                                    void method(List<Integer> input) {
                                        input.forEach(x -> System.out.println(x));
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveSystemOutPrintReceiverInBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                class Test {
                                    void method(List<Integer> input) {
                                        input.forEach(x -> { System.out.println(x); });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void castType() {
        rewriteRun(
                java(
                        //language=java
                        """
                                package org.test;
                                public class CheckType {
                                }
                                """
                ),
                java(
                        //language=java
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                import org.test.CheckType;

                                class Test {
                                    List<Object> filter(List<Object> l) {
                                        return l.stream()
                                            .filter(CheckType.class::isInstance)
                                            .map(o -> (CheckType) o)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """,
                        //language=java
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                import org.test.CheckType;

                                class Test {
                                    List<Object> filter(List<Object> l) {
                                        return l.stream()
                                            .filter(CheckType.class::isInstance)
                                            .map(CheckType.class::cast)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """,
                        spec -> spec.afterRecipe(cu -> new JavaIsoVisitor<>() {
                            @Override
                            public J.MemberReference visitMemberReference(J.MemberReference memberRef, Object o) {
                                assertThat(TypeUtils.isOfClassType(((J.FieldAccess) memberRef.getContaining()).getTarget().getType(),
                                        "org.test.CheckType")).isTrue();
                                return memberRef;
                            }
                        }.visit(cu, 0))
                )
        );
    }

    @Test
    void qualifiedCastType() {
        rewriteRun(
                //language=java
                java(
                        """
                                package org.test;
                                public class CheckType {
                                }
                                """
                ),
                java(
                        //language=java
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> filter(List<Object> l) {
                                        return l.stream()
                                            .filter(org.test.CheckType.class::isInstance)
                                            .map(o -> (org.test.CheckType) o)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """,
                        //language=java
                        """
                                import org.test.CheckType;

                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> filter(List<Object> l) {
                                        return l.stream()
                                            .filter(CheckType.class::isInstance)
                                            .map(CheckType.class::cast)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """,
                        spec -> spec.afterRecipe(cu -> new JavaIsoVisitor<>() {
                            @Override
                            public J.MemberReference visitMemberReference(J.MemberReference memberRef, Object o) {
                                assertThat(TypeUtils.isOfClassType(((J.FieldAccess) memberRef.getContaining()).getTarget().getType(),
                                        "org.test.CheckType")).isTrue();
                                return memberRef;
                            }
                        }.visit(cu, 0))
                )
        );
    }

    @Test
    void methodSelectMatchingSingleLambdaParameter() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<String> filter(List<Object> l) {
                                        return l.stream()
                                            .map(o -> o.toString())
                                            .collect(Collectors.toList());
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<String> filter(List<Object> l) {
                                        return l.stream()
                                            .map(Object::toString)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void methodSelectMatchingMultipleLambdaParameters() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.BiFunction;

                                class Test {
                                    void foo() {
                                        BiFunction<Integer, Integer, Integer> f = (i1, i2) -> i1.compareTo(i2);
                                    }
                                }
                                """,
                        """
                                import java.util.function.BiFunction;

                                class Test {
                                    void foo() {
                                        BiFunction<Integer, Integer, Integer> f = Integer::compareTo;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void notEqualToNull() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> filter(List<Object> l) {
                                        return l.stream()
                                            .filter(o -> o != null)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.Objects;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> filter(List<Object> l) {
                                        return l.stream()
                                            .filter(Objects::nonNull)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2897")
    @Test
    void notNullToObjectsNonNullError() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Collection;

                                public class A {
                                    private static Class<?> determineCommonAncestor(Class<?> clazz1, Class<?> clazz2) {
                                        return clazz1;
                                    }

                                    private static String forClass(Class<?> clazz) {
                                        return clazz.getName();
                                    }

                                    private static String deriveElementType(Collection<?> elements, String fallbackType) {

                                        if (elements.isEmpty()) {
                                            return fallbackType;
                                        }

                                        return elements.stream()
                                            .filter(it -> it != null)
                                            .<Class<?>> map(Object::getClass)
                                            .reduce(A::determineCommonAncestor)
                                            .map(A::forClass)
                                            .orElse(fallbackType);
                                    }
                                }
                                """,
                        """
                                import java.util.Collection;
                                import java.util.Objects;

                                public class A {
                                    private static Class<?> determineCommonAncestor(Class<?> clazz1, Class<?> clazz2) {
                                        return clazz1;
                                    }

                                    private static String forClass(Class<?> clazz) {
                                        return clazz.getName();
                                    }

                                    private static String deriveElementType(Collection<?> elements, String fallbackType) {

                                        if (elements.isEmpty()) {
                                            return fallbackType;
                                        }

                                        return elements.stream()
                                            .filter(Objects::nonNull)
                                            .<Class<?>> map(Object::getClass)
                                            .reduce(A::determineCommonAncestor)
                                            .map(A::forClass)
                                            .orElse(fallbackType);
                                    }
                                }
                                """
                )
        );
    }

    @SuppressWarnings("Convert2MethodRef")
    @Test
    void isEqualToNull() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    boolean containsNull(List<Object> l) {
                                        return l.stream()
                                            .anyMatch(o -> o == null);
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.Objects;
                                import java.util.stream.Collectors;

                                class Test {
                                    boolean containsNull(List<Object> l) {
                                        return l.stream()
                                            .anyMatch(Objects::isNull);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void voidMethodReference() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    Runnable r = () -> {
                                        this.execute();
                                    };

                                    void execute() {}
                                }
                                """,
                        """
                                class Test {
                                    Runnable r = this::execute;

                                    void execute() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/941")
    @Test
    void qualifiedThisForOuterClassMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                class Outer {
                                    class Inner {
                                        void caller() {
                                            List.of("something").forEach((s) -> test(s));
                                        }
                                    }

                                    void test(String something) {}
                                }
                                """,
                        """
                                import java.util.List;

                                class Outer {
                                    class Inner {
                                        void caller() {
                                            List.of("something").forEach(Outer.this::test);
                                        }
                                    }

                                    void test(String something) {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1116")
    @Test
    void nestedLambdaCallsOwnAndInheritedMethods() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Base {
                                    void log(String s) {}
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import java.util.List;

                                class A extends Base {
                                    void own(String s) {}

                                    void run(List<List<String>> ls) {
                                        ls.forEach(l -> l.forEach(s -> log(s)));
                                        ls.forEach(l -> l.forEach(s -> own(s)));
                                    }

                                    class Inner {
                                        void caller(List<List<String>> ls) {
                                            ls.forEach(l -> l.forEach(s -> log(s)));
                                        }
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                class A extends Base {
                                    void own(String s) {}

                                    void run(List<List<String>> ls) {
                                        ls.forEach(l -> l.forEach(this::log));
                                        ls.forEach(l -> l.forEach(this::own));
                                    }

                                    class Inner {
                                        void caller(List<List<String>> ls) {
                                            ls.forEach(l -> l.forEach(A.this::log));
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inheritedMethodOfGenericSuperclass() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Base<T> {
                                    void log(T t) {}
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import java.util.List;

                                class A extends Base<String> {
                                    void run(List<String> l) {
                                        l.forEach(s -> log(s));
                                    }

                                    class Inner {
                                        void caller(List<String> l) {
                                            l.forEach(s -> log(s));
                                        }
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                class A extends Base<String> {
                                    void run(List<String> l) {
                                        l.forEach(this::log);
                                    }

                                    class Inner {
                                        void caller(List<String> l) {
                                            l.forEach(A.this::log);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void functionReference() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;

                                class Test {
                                    Function<Integer, String> f = (i) -> {
                                        return this.execute(i);
                                    };

                                    String execute(Integer i) {
                                        return i.toString();
                                    }
                                }
                                """,
                        """
                                import java.util.function.Function;

                                class Test {
                                    Function<Integer, String> f = this::execute;

                                    String execute(Integer i) {
                                        return i.toString();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replacedConstructorCalls() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.function.Function;
                                import java.util.function.Supplier;

                                class A {
                                    void foo() {
                                        Supplier<?> s;
                                        s = () -> new Object();
                                        s = () -> new java.lang.Object();
                                        s = () -> new java.util.ArrayList();
                                        s = () -> new java.util.ArrayList<>();
                                        s = () -> new java.util.ArrayList<Object>();
                                        s = () -> new ArrayList<Object>();
                                        s = () -> new java.util.HashSet<Object>();
                                        Function<Integer, ?> f;
                                        f = i -> new ArrayList(i);
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.function.Function;
                                import java.util.function.Supplier;

                                class A {
                                    void foo() {
                                        Supplier<?> s;
                                        s = Object::new;
                                        s = java.lang.Object::new;
                                        s = java.util.ArrayList::new;
                                        s = java.util.ArrayList::new;
                                        s = java.util.ArrayList::new;
                                        s = ArrayList::new;
                                        s = java.util.HashSet::new;
                                        Function<Integer, ?> f;
                                        f = ArrayList::new;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2958")
    @Test
    void insideIfConditionAfterInstanceOfPatternVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Collection;
                                class A {
                                    Collection<?> test(Object value) {
                                        if (value instanceof Collection<?> values && values.stream().allMatch(it -> it instanceof Class)) {
                                            return values;
                                        }
                                        return null;
                                    }
                                }
                                """,
                        """
                                import java.util.Collection;
                                class A {
                                    Collection<?> test(Object value) {
                                        if (value instanceof Collection<?> values && values.stream().allMatch(Class.class::isInstance)) {
                                            return values;
                                        }
                                        return null;
                                    }
                                }
                                """
                )
        );
    }

    @SuppressWarnings("EmptyTryBlock")
    @Test
    void tryInAForLoop() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.nio.file.DirectoryStream;
                                import java.nio.file.Files;
                                import java.nio.file.Path;
                                import java.util.Set;

                                class A {
                                    void cleanOldBackups(Set<Path> backupPaths) throws Exception {
                                        for (Path backupDirPath : backupPaths)
                                            try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(backupDirPath, path -> Files.isDirectory(path))) {
                                            }
                                    }
                                }
                                """,
                        """
                                import java.nio.file.DirectoryStream;
                                import java.nio.file.Files;
                                import java.nio.file.Path;
                                import java.util.Set;

                                class A {
                                    void cleanOldBackups(Set<Path> backupPaths) throws Exception {
                                        for (Path backupDirPath : backupPaths)
                                            try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(backupDirPath, Files::isDirectory)) {
                                            }
                                    }
                                }
                                """
                )
        );
    }


    @Issue("https://github.com/openrewrite/rewrite/issues/3071")
    @SuppressWarnings("OptionalOfNullableMisuse")
    @Test
    void missingImportForDeclaringType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.net.URI;
                                import java.nio.file.Paths;
                                import java.util.Optional;

                                class A {
                                    void m() {
                                        URI uri = Optional.ofNullable("path")
                                              .map(Paths::get)
                                              .map(path -> path.toUri())
                                              .orElse(null);
                                    }
                                }
                                """,
                        """
                                import java.net.URI;
                                import java.nio.file.Path;
                                import java.nio.file.Paths;
                                import java.util.Optional;

                                class A {
                                    void m() {
                                        URI uri = Optional.ofNullable("path")
                                              .map(Paths::get)
                                              .map(Path::toUri)
                                              .orElse(null);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/200")
    @SuppressWarnings({"ConstantValue"})
    @Test
    void nestedType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashMap;

                                class A {
                                    Boolean m() {
                                        return new HashMap<String, String>()
                                              .entrySet()
                                              .stream()
                                              .map(e -> e instanceof java.util.Map.Entry)
                                              .findFirst()
                                              .orElse(null);
                                    }
                                }
                                """,
                        """
                                import java.util.HashMap;
                                import java.util.Map;

                                class A {
                                    Boolean m() {
                                        return new HashMap<String, String>()
                                              .entrySet()
                                              .stream()
                                              .map(Map.Entry.class::isInstance)
                                              .findFirst()
                                              .orElse(null);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/722")
    @Test
    void stillReplaceInRegularInnerClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    class Inner {
                                        public void run() {
                                            new Thread(() -> run()).start();
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    class Inner {
                                        public void run() {
                                            new Thread(this::run).start();
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/744")
    @Test
    void methodReferenceNestedClassImportInvalid() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.Map.Entry;

                                public class Foo {
                                    private void foo() {
                                        List.of().stream().filter(i -> i instanceof Entry);
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.Map.Entry;

                                public class Foo {
                                    private void foo() {
                                        List.of().stream().filter(Entry.class::isInstance);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/744")
    @Test
    void methodReferenceNestedClassFullyQualified() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                public class Foo {
                                    private void foo() {
                                        List.of().stream().filter(i -> i instanceof java.util.Map.Entry);
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.Map;

                                public class Foo {
                                    private void foo() {
                                        List.of().stream().filter(Map.Entry.class::isInstance);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/744")
    @Test
    void methodReferenceNestedClassCast() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.Map.Entry;

                                public class Foo {
                                    private void foo() {
                                        List.of().stream().map(i -> (Entry) i);
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.Map.Entry;

                                public class Foo {
                                    private void foo() {
                                        List.of().stream().map(Entry.class::cast);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void simpleGenericMethodTest() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Foo {
                                    <R> R fold(final Supplier<R> supplier) {return null;}

                                    String getString() { return "test"; }

                                    void bar() {
                                        String result = fold(() -> getString());
                                    }
                                }
                                """,
                        """
                                import java.util.function.Supplier;

                                class Foo {
                                    <R> R fold(final Supplier<R> supplier) {return null;}

                                    String getString() { return "test"; }

                                    void bar() {
                                        String result = fold(this::getString);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/336")
    @Test
    void localRecordMethodReference() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    String method() {
                                        record R(String s) {}
                                        return Stream.of(new R("hello world"))
                                            .map(r -> r.s())
                                            .findFirst()
                                            .orElse(null);
                                    }
                                }
                                """,
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    String method() {
                                        record R(String s) {}
                                        return Stream.of(new R("hello world"))
                                            .map(R::s)
                                            .findFirst()
                                            .orElse(null);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/336")
    @Test
    void localClassMethodReference() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    String method() {
                                        class Local {
                                            String getValue() { return "test"; }
                                        }
                                        return Stream.of(new Local())
                                            .map(l -> l.getValue())
                                            .findFirst()
                                            .orElse(null);
                                    }
                                }
                                """,
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    String method() {
                                        class Local {
                                            String getValue() { return "test"; }
                                        }
                                        return Stream.of(new Local())
                                            .map(Local::getValue)
                                            .findFirst()
                                            .orElse(null);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/336")
    @Test
    void localRecordWithInstanceOfCheck() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> method(List<Object> input) {
                                        record R(String s) {}
                                        return input.stream()
                                            .filter(o -> o instanceof R)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> method(List<Object> input) {
                                        record R(String s) {}
                                        return input.stream()
                                            .filter(R.class::isInstance)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/336")
    @Test
    void localRecordWithCast() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> method(List<Object> input) {
                                        record R(String s) {}
                                        return input.stream()
                                            .filter(R.class::isInstance)
                                            .map(o -> (R) o)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    List<Object> method(List<Object> input) {
                                        record R(String s) {}
                                        return input.stream()
                                            .filter(R.class::isInstance)
                                            .map(R.class::cast)
                                            .collect(Collectors.toList());
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/906")
    @Test
    void useReceiverTypeWhenDeclaringTypeIsPackagePrivate() {
        rewriteRun(
                //language=java
                java(
                        """
                                package com.helloworld.internal;

                                import java.util.Optional;

                                abstract class Base {
                                    public Optional<String> getValue() {
                                        return Optional.empty();
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                package com.helloworld.internal;

                                public class Child extends Base {}
                                """
                ),
                //language=java
                java(
                        """
                                package com.helloworld;

                                import com.helloworld.internal.Child;
                                import java.util.Optional;

                                public class Main {
                                    String get(final Optional<Child> opt) {
                                        return opt.flatMap(s -> s.getValue()).orElse("");
                                    }
                                }
                                """,
                        """
                                package com.helloworld;

                                import com.helloworld.internal.Child;
                                import java.util.Optional;

                                public class Main {
                                    String get(final Optional<Child> opt) {
                                        return opt.flatMap(Child::getValue).orElse("");
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {
        @Test
        void dontSelectCastFromTypeVariable() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Supplier;
                                    class Test<T> {
                                        Supplier<T> test() {
                                              return () -> (T) this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1926")
        @Test
        void multipleMethodInvocations() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.nio.file.Path;
                                    import java.nio.file.Paths;
                                    import java.util.List;
                                    import java.util.stream.Collectors;

                                    class Test {
                                        Path path = Paths.get("");
                                        List<String> method(List<String> l) {
                                            return l.stream()
                                                .filter(s -> path.getFileName().toString().equals(s))
                                                .collect(Collectors.toList());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/96")
        @Test
        void ignoreAmbiguousMethodReference() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.stream.Stream;

                                    class Test {
                                        Stream<String> method() {
                                            return Stream.of(1, 32, 12, 15, 23).map(x -> Integer.toString(x));
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void containsMultipleStatements() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;
                                    import java.util.stream.Collectors;

                                    class Test {
                                        List<Integer> even(List<Integer> l) {
                                            return l.stream().map(n -> {
                                                if (n % 2 == 0) return n;
                                                return n * 2;
                                            }).collect(Collectors.toList());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1772")
        @Test
        void typeCastOnMethodInvocationReturnType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;
                                    import java.util.stream.Collectors;
                                    import java.util.stream.Stream;

                                    class Test {
                                        public void foo() {
                                            List<String> bar = Stream.of("A", "b")
                                                    .map(s -> (String) s.toLowerCase())
                                                    .collect(Collectors.toList());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/201")
        @Test
        void typeCastOnConstructorCall() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;
                                    import java.util.stream.Collectors;
                                    import java.util.stream.Stream;

                                    class Test {
                                        public void foo() {
                                            List<Object> bar = Stream.of("A", "b")
                                                    .map(s -> (Object) new String(s + ":"))
                                                    .collect(Collectors.toList());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2875")
        @Test
        void instanceOfLeftHandIsNotLambdaParameter() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package org.test;
                                    public class CheckType {
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.List;
                                    import java.util.Optional;
                                    import java.util.stream.Collectors;

                                    import org.test.CheckType;

                                    class Test {
                                        List<Optional<Object>> method(List<Optional<Object>> input) {
                                            return input.stream().filter(n -> n.get() instanceof CheckType).collect(Collectors.toList());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/900")
        @Test
        void doNotChangeBiPredicateInstanceOf() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.BiPredicate;

                                    class Test {
                                        BiPredicate<String, Throwable> pred = (r, t) -> t instanceof IllegalArgumentException;
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/900")
        @Test
        void doNotChangeInstanceOfOnCapturedVariable() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Predicate;

                                    class Test {
                                        Object field;
                                        Predicate<String> pred = s -> field instanceof String;
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/873")
        @Test
        void zeroArgNullCheckLambdaCannotBecomeObjectsNonNull() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.concurrent.Callable;

                                    public class Main {
                                        private Object importerSource;

                                        void awaitReady(final ConditionFactory await) {
                                            await.until(() -> importerSource != null);
                                        }

                                        interface ConditionFactory {
                                            void until(Callable<Boolean> condition);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void returnExpressionIsNotAMethodInvocation() {
            rewriteRun(
                    spec -> spec.typeValidationOptions(TypeValidation.builder().methodInvocations(false).build()),
                    //language=java
                    java(
                            """
                                    class T {
                                        public void killBatchJob() {
                                            return deleteSparkBatchRequest()
                                                    .map(resp -> {
                                                        return this;
                                                    })
                                                    .defaultIfEmpty(this);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void lambdaReturnsFunctionalInterface() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package abc;
                                    @FunctionalInterface
                                    public interface MyFunction {
                                        String get();
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    package abc;

                                    class M {
                                        MyFunction getFunction(String fcn) {
                                            return () -> fcn;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2178")
        @Test
        void doNotReplaceInvocationWhichAcceptsArgument() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.*;

                                    class A {
                                        void foo() {
                                            new ArrayList<List<Integer>>().stream()
                                                    .map(it -> it.addAll(List.of(1, 2, 3)));
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void notReplacedConstructorCalls() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.function.Function;
                                    import java.util.function.Supplier;

                                    class A {
                                        void foo() {
                                            Supplier<?> s;
                                            s = () -> new Object() {};
                                            s = () -> new java.util.ArrayList(1);

                                            Function<Integer, ?> f;
                                            f = i -> new ArrayList();
                                            f = i -> new ArrayList(i) {};

                                            Object o;
                                            o = i -> new ArrayList(1);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2949")
        @Test
        void multipleConstructors() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Predicate;

                                    class B {
                                        B () {}
                                        B (Predicate<String> predicate) {}
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.function.Function;
                                    import java.util.function.Supplier;

                                    class A {
                                        void method(Supplier<B> supplier) {}
                                        void method(Function<B, B> function) {}

                                        void test() {
                                            method(() -> new B());            // OK
                                            method(() -> new B(t -> false));  // OK
                                            method((x) -> new B(t -> false)); // OK
                                            // method(B::new);                // Error
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void multipleConstructorsOnGenericTypeWithDiamond() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class B<T> {
                                        B() {}
                                        B(boolean flag) {}
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.function.Function;
                                    import java.util.function.Supplier;

                                    class A {
                                        void method(Supplier<B<?>> supplier) {}
                                        void method(Function<A, B<?>> function) {}

                                        void test() {
                                            method(() -> new B<>());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2949")
        @Test
        void anotherMultipleConstructorsCaseEasyUnderstanding() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class B {
                                        B () {}
                                        B (String name) {}
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.function.Function;
                                    import java.util.function.Supplier;

                                    class A {
                                        void method(Supplier<B> supplier) {}
                                        void method(Function<String, B> function) {}

                                        void test() {
                                            method(() -> new B());         // OK
                                            method(name -> new B(name));   // OK
                                            // method(B::new);             // Error
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2949")
        @SuppressWarnings("StringOperationCanBeSimplified")
        @Test
        void anotherSimplerMultipleConstructorsCase() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Function;
                                    import java.util.function.Supplier;

                                    public class A {
                                        void method(Supplier<String> visitor) {}
                                        void method(Function<String, String> visitor) {}

                                        void test() {
                                            method(() -> new String());
                                            // method(String::new); // Error
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/pull/132")
        @Test
        void dontReplaceLambdaSupplierOfMethodReference() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Optional;
                                    import java.util.function.Function;

                                    class A {
                                      public void testCase() {
                                        Function<String, Integer> function = str -> 1;
                                        Optional.of(function).orElseGet(() -> this::foo);
                                      }

                                      private Integer foo(String bar) {
                                        return 1;
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void newClassSelector() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    class A {
                                        int seen = 0;
                                        String lower(String s) {
                                            seen++;
                                            return s.toLowerCase();
                                        }
                                    }
                                    """
                    ),
                    java(
                            """
                                    import java.util.stream.Stream;
                                    class B {
                                        void bar(Stream<String> stream) {
                                            stream.map(s -> new A().lower(s));
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/237")
        @Test
        void groupingByGetClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.*;
                                    import java.util.stream.*;

                                    class Animal {}
                                    class Cat extends Animal {}
                                    class Dog extends Animal {}

                                    class Test {
                                      public void groupOnGetClass() {
                                        List<Animal> animals = List.of(new Cat(), new Dog());
                                        Map<Class<? extends Animal>, List<Animal>> collect;
                                        collect = animals.stream().collect(Collectors.groupingBy(a -> a.getClass()));
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void dontReplaceNullableFieldReferences() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    import java.util.function.Supplier;
                                    class A {
                                        Object field;
                                        void foo() {
                                            // Runtime exception when replaced with field::toString
                                            Supplier<String> supplierA = () -> field.toString();
                                            Supplier<String> supplierB = () -> this.field.toString();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void noMethodReferenceForParentheses() {
            rewriteRun(
                    java(
                            """
                                    @FunctionalInterface
                                    interface Foo {
                                        void foo();
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.function.Consumer;
                                    import java.util.function.Function;
                                    class Test {
                                        void onChange(Foo a, Foo b, boolean c) {
                                            Consumer<?> processor = () -> (c ? a : b).foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/722")
        @Test
        void doNotReplaceInAnonymousInnerClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public void foo() {
                                            B b = new B() {
                                                @Override
                                                public void run() {
                                                    new Thread(() -> run()).start();
                                                }
                                            };
                                        }

                                        interface B {
                                            void run();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/722")
        @Test
        void doNotReplaceInAnonymousInnerClassWithOtherMethods() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public void foo() {
                                            B b = new B() {
                                                @Override
                                                public void run() {
                                                    execute(() -> doSomething());
                                                }

                                                private void doSomething() {
                                                    System.out.println("doing something");
                                                }

                                                private void execute(Runnable r) {
                                                    r.run();
                                                }
                                            };
                                        }

                                        interface B {
                                            void run();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/774")
        @Test
        void methodRefWithGenerics() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Optional;
                                    import java.util.function.Supplier;

                                    class Foo {
                                        <R> R fold(final Supplier<R> supplier) {return null;}

                                        void foo(String l) {}
                                        void foo(Optional<String> l) {}

                                        void bar() {
                                            foo(fold(() -> Optional.empty()));
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/20")
        @Test
        void castToTypeParameterInLambda() {
            // given / when / then
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class SequenceFileReader<K, V> {
                                        interface Converter<T> {
                                            T convert(Object o);
                                        }

                                        private Converter<K> keyConverter = o -> (K) o;
                                        private Converter<V> valConverter = o -> (V) o;
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1116")
        @Test
        void doNotReplaceWhenEnclosingOwnerIsAnonymousClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;

                                    class Base {
                                        void log(String s) {}
                                    }

                                    class A extends Base {
                                        void m(List<String> l) {
                                            new Base() {
                                                class Local {
                                                    void f() {
                                                        l.forEach(s -> log(s));
                                                    }
                                                }
                                            };
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Nested
    class Kotlin {
        @ExpectedToFail("The Kotlin visitor is an empty stub; see #1092")
        @Test
        void toQualifiedMethodReference() {
            rewriteRun(
                    kotlin(
                            """
                                    interface Pet {
                                        fun move() {
                                        }
                                    }

                                    class Cat : Pet {
                                        override fun move() {
                                            println("Cat is moving")
                                        }
                                    }

                                    class Dog : Pet {
                                        override fun move() {
                                            println("Dog is moving")
                                        }
                                    }
                                    """
                    ),
                    kotlin(
                            """
                                    fun main() {
                                        val pets = listOf(Cat(), Dog())
                                        pets.forEach { it.move() }
                                    }
                                    """,
                            """
                                    fun main() {
                                        val pets = listOf(Cat(), Dog())
                                        pets.forEach ( Pet::move )
                                    }
                                    """
                    )
            );
        }

        @ExpectedToFail("The Kotlin visitor is an empty stub; see #1092")
        @Test
        void toUnqualifiedMethodReference() {
            rewriteRun(
                    kotlin(
                            """
                                    fun isEven(number: Int): Boolean {
                                        return number % 2 == 0
                                    }
                                    """
                    ),
                    kotlin(
                            """
                                    val numbers = listOf(1, 2, 3, 4, 5)
                                    val evenNumbers = numbers.filter{isEven(it)}
                                    """
                    ,
                            """
                                    val numbers = listOf(1, 2, 3, 4, 5)
                                    val evenNumbers = numbers.filter(::isEven)
                                    """
                    )
            );
        }
    }

    @Nested
    class Groovy {
        @Issue("https://github.com/openrewrite/rewrite/issues/2566")
        @Test
        void groovyLangClosure() {
            rewriteRun(
                    groovy(
                            """
                                    repositories {
                                        mavenLocal()
                                    }
                                    """
                    )
            );
        }
    }
}
