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
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.scala.Assertions.scala;

class InlineVariableTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new InlineVariable());
    }

    @DocumentExample
    @SuppressWarnings({"UnnecessaryLocalVariable", "CodeBlock2Expr", "Convert2MethodRef"})
    @Test
    void inlineVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    int test() {
                                        int n = 0;
                                        return n;
                                    }

                                    int test2() {
                                        int n = 0;
                                        System.out.println(n);
                                        return n;
                                    }

                                    void test3() {}

                                    void test4(String arg) throws IllegalArgumentException {
                                        if (arg == null || arg.isEmpty()) {
                                            IllegalArgumentException e = new IllegalArgumentException("arg should not be empty or null");
                                            throw e;
                                        }
                                    }

                                    List<String> testLambda(List<String> names) {
                                        return names.stream().map(n -> {
                                            String un = n.toLowerCase();
                                            return un;
                                        }).collect(Collectors.toList());
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    int test() {
                                        return 0;
                                    }

                                    int test2() {
                                        int n = 0;
                                        System.out.println(n);
                                        return n;
                                    }

                                    void test3() {}

                                    void test4(String arg) throws IllegalArgumentException {
                                        if (arg == null || arg.isEmpty()) {
                                            throw new IllegalArgumentException("arg should not be empty or null");
                                        }
                                    }

                                    List<String> testLambda(List<String> names) {
                                        return names.stream().map(n -> {
                                            return n.toLowerCase();
                                        }).collect(Collectors.toList());
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineConstructorsWithStableTypeArguments() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.lang.reflect.Constructor;
                                import java.util.stream.Stream;

                                class Test {
                                    static class Box<T> {
                                        Box(T value) {}
                                    }

                                    Stream<Box<String>> concrete(Stream<String> values) {
                                        return values.map(value -> {
                                            Box<String> box = new Box<>(value);
                                            return box;
                                        }).filter(box -> box != null);
                                    }

                                    Stream<Box<Constructor<?>>> explicit(Stream<Constructor<?>> values) {
                                        return values.map(value -> {
                                            Box<Constructor<?>> box = new Box<Constructor<?>>(value);
                                            return box;
                                        }).filter(box -> box != null);
                                    }

                                    Stream<Box<Constructor<?>>> witness(Stream<Constructor<?>> values) {
                                        return values.<Box<Constructor<?>>>map(value -> {
                                            Box<Constructor<?>> box = new Box<>(value);
                                            return box;
                                        }).filter(box -> box != null);
                                    }

                                    Box<Constructor<?>> fixed(Constructor<?> value) {
                                        Box<Constructor<?>> box = new Box<>(value);
                                        return box;
                                    }
                                }
                                """,
                        """
                                import java.lang.reflect.Constructor;
                                import java.util.stream.Stream;

                                class Test {
                                    static class Box<T> {
                                        Box(T value) {}
                                    }

                                    Stream<Box<String>> concrete(Stream<String> values) {
                                        return values.map(value -> {
                                            return new Box<>(value);
                                        }).filter(box -> box != null);
                                    }

                                    Stream<Box<Constructor<?>>> explicit(Stream<Constructor<?>> values) {
                                        return values.map(value -> {
                                            return new Box<Constructor<?>>(value);
                                        }).filter(box -> box != null);
                                    }

                                    Stream<Box<Constructor<?>>> witness(Stream<Constructor<?>> values) {
                                        return values.<Box<Constructor<?>>>map(value -> {
                                            return new Box<>(value);
                                        }).filter(box -> box != null);
                                    }

                                    Box<Constructor<?>> fixed(Constructor<?> value) {
                                        return new Box<>(value);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineSafeGenericExpressionsWithWiderReturn() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.Collections;
                                import java.util.List;
                                class Test {
                                    static class Box<T> {
                                        String label;
                                        List<T> values;
                                        String label() { return label; }
                                    }

                                    Object diamond() {
                                        List<String> result = new ArrayList<>();
                                        return result;
                                    }

                                    Object factory() {
                                        List<String> result = Collections.emptyList();
                                        return result;
                                    }

                                    Object singleton() {
                                        List<String> result = Collections.singletonList("one");
                                        return result;
                                    }

                                    Object field(Box<String> box) {
                                        String result = box.label;
                                        return result;
                                    }

                                    Object parameterizedField(Box<String> box) {
                                        List<String> result = box.values;
                                        return result;
                                    }

                                    Object method(Box<String> box) {
                                        String result = box.label();
                                        return result;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.Collections;
                                import java.util.List;
                                class Test {
                                    static class Box<T> {
                                        String label;
                                        List<T> values;
                                        String label() { return label; }
                                    }

                                    Object diamond() {
                                        return new ArrayList<>();
                                    }

                                    Object factory() {
                                        return Collections.emptyList();
                                    }

                                    Object singleton() {
                                        return Collections.singletonList("one");
                                    }

                                    Object field(Box<String> box) {
                                        return box.label;
                                    }

                                    Object parameterizedField(Box<String> box) {
                                        return box.values;
                                    }

                                    Object method(Box<String> box) {
                                        return box.label();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineNarrowedCheckedThrowWithoutCatch() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void method() throws Exception {
                                        Exception failure = new RuntimeException();
                                        throw failure;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void method() throws Exception {
                                        throw new RuntimeException();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineConcreteMethodOnGenericOwner() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Optional;
                                class Test {
                                    Object method(Optional<String> value) {
                                        String result = value.toString();
                                        return result;
                                    }
                                }
                                """,
                        """
                                import java.util.Optional;
                                class Test {
                                    Object method(Optional<String> value) {
                                        return value.toString();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineCheckedThrowWithoutEnclosingCatch() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;
                                class Test {
                                    void method() throws Exception {
                                        Exception failure = new IOException("x");
                                        throw failure;
                                    }
                                }
                                """,
                        """
                                import java.io.IOException;
                                class Test {
                                    void method() throws Exception {
                                        throw new IOException("x");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineDiamondInLambdaWithSameTarget() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;
                                import java.util.function.Supplier;
                                class Test {
                                    Supplier<List<String>> method() {
                                        return () -> {
                                            List<String> result = new ArrayList<>();
                                            return result;
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;
                                import java.util.function.Supplier;
                                class Test {
                                    Supplier<List<String>> method() {
                                        return () -> {
                                            return new ArrayList<>();
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineVarargsInLambdaWithSameTarget() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    static class Box<T> {
                                        @SafeVarargs
                                        Box(T... values) { }
                                    }
                                    Supplier<Box<String>> method() {
                                        return () -> {
                                            Box<String> result = new Box<>();
                                            return result;
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    static class Box<T> {
                                        @SafeVarargs
                                        Box(T... values) { }
                                    }
                                    Supplier<Box<String>> method() {
                                        return () -> {
                                            return new Box<>();
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineWhenAnotherCallKeepsCheckedCatchReachable() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;
                                class Test {
                                    void read() throws IOException { }
                                    void method() throws Exception {
                                        try {
                                            read();
                                            Exception failure = new RuntimeException();
                                            throw failure;
                                        } catch (IOException ignored) {
                                        }
                                    }
                                }
                                """,
                        """
                                import java.io.IOException;
                                class Test {
                                    void read() throws IOException { }
                                    void method() throws Exception {
                                        try {
                                            read();
                                            throw new RuntimeException();
                                        } catch (IOException ignored) {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineFixedArityGenericVarargsArrayArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static class Box<T> {
                                        @SafeVarargs
                                        Box(T... values) { }
                                    }
                                    @SafeVarargs
                                    static <T> Box<T> create(T... values) { return new Box<>(values); }
                                    Object constructor(String[] values) {
                                        Box<String> result = new Box<>(values);
                                        return result;
                                    }
                                    Object factory(String[] values) {
                                        Box<String> result = create(values);
                                        return result;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static class Box<T> {
                                        @SafeVarargs
                                        Box(T... values) { }
                                    }
                                    @SafeVarargs
                                    static <T> Box<T> create(T... values) { return new Box<>(values); }
                                    Object constructor(String[] values) {
                                        return new Box<>(values);
                                    }
                                    Object factory(String[] values) {
                                        return create(values);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineGenericReadWithSameBoxedReturnTarget() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                class Test {
                                    static <T> T create() { return null; }
                                    int list(List<Integer> values) {
                                        Integer result = values.get(0);
                                        return result;
                                    }
                                    int factory() {
                                        Integer result = create();
                                        return result;
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                class Test {
                                    static <T> T create() { return null; }
                                    int list(List<Integer> values) {
                                        return values.get(0);
                                    }
                                    int factory() {
                                        return create();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineGenericExpressionWithSameReturnTarget() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static class Box<T> {
                                        @SafeVarargs
                                        Box(T... values) {
                                        }
                                    }

                                    @SafeVarargs
                                    static <T> Box<T> create(T... values) {
                                        return new Box<>(values);
                                    }

                                    Box<String> constructor() {
                                        Box<String> result = new Box<>();
                                        return result;
                                    }

                                    Box<String> factory() {
                                        Box<String> result = create();
                                        return result;
                                    }

                                    Object explicitConstructor() {
                                        Box<String> result = new Box<String>();
                                        return result;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static class Box<T> {
                                        @SafeVarargs
                                        Box(T... values) {
                                        }
                                    }

                                    @SafeVarargs
                                    static <T> Box<T> create(T... values) {
                                        return new Box<>(values);
                                    }

                                    Box<String> constructor() {
                                        return new Box<>();
                                    }

                                    Box<String> factory() {
                                        return create();
                                    }

                                    Object explicitConstructor() {
                                        return new Box<String>();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineSwitch() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    String test(int n) {
                                        String s = switch (n) {
                                            case 1 -> "one";
                                            case 2 -> "two";
                                            case 3 -> "three";
                                            default -> "unknown";
                                        };
                                        return s;
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.stream.Collectors;

                                class Test {
                                    String test(int n) {
                                        return switch (n) {
                                            case 1 -> "one";
                                            case 2 -> "two";
                                            case 3 -> "three";
                                            default -> "unknown";
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @SuppressWarnings("UnnecessaryLocalVariable")
    @Test
    void preserveComments() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String getGreeting() {
                                        // sometimes there are comments
                                        // keep them
                                        String s = "hello";
                                        return s;
                                    }

                                    void test4(String arg) throws IllegalArgumentException {
                                        if (arg == null || arg.isEmpty()) {
                                            // some comment for the illegal argument
                                            IllegalArgumentException e = new IllegalArgumentException("arg should not be empty or null");
                                            throw e;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String getGreeting() {
                                        // sometimes there are comments
                                        // keep them
                                        return "hello";
                                    }

                                    void test4(String arg) throws IllegalArgumentException {
                                        if (arg == null || arg.isEmpty()) {
                                            // some comment for the illegal argument
                                            throw new IllegalArgumentException("arg should not be empty or null");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/3201")
    @SuppressWarnings("UnnecessaryLocalVariable")
    @Test
    void preserveComment() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int test(int i1, int i2) {
                                        // leading var comment
                                        int result = i1 - i2; // trailing var comment
                                        return result;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int test(int i1, int i2) {
                                        // leading var comment
                                        // trailing var comment
                                        return i1 - i2;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineAssignmentReturn() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test() {
                                        String result;
                                        result = "hello";
                                        return result;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test() {
                                        return "hello";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineAssignmentThrow() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void test() {
                                        RuntimeException e;
                                        e = new RuntimeException("error");
                                        throw e;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test() {
                                        throw new RuntimeException("error");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineComplexAssignmentReturn() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test(String input) {
                                        String result;
                                        result = input.trim().toUpperCase();
                                        return result;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test(String input) {
                                        return input.trim().toUpperCase();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeOnlyTheDeclarationLeftUnusedByInlining() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int counter;

                                    void unrelated() {
                                        int unused = 42;
                                        int incremented = counter++;
                                    }

                                    int test(int a) {
                                        int r, other = 0;
                                        int kept = counter++;
                                        kept = 0;
                                        r = a * 2;
                                        return r;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int counter;

                                    void unrelated() {
                                        int unused = 42;
                                        int incremented = counter++;
                                    }

                                    int test(int a) {
                                        int other = 0;
                                        int kept = counter++;
                                        kept = 0;
                                        return a * 2;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepDeclarationStillReferencedAfterInlining() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test(boolean condition) {
                                        String result;
                                        if (condition) {
                                            result = "a";
                                            System.out.println(result);
                                        }
                                        result = "b";
                                        return result;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test(boolean condition) {
                                        String result;
                                        if (condition) {
                                            result = "a";
                                            System.out.println(result);
                                        }
                                        return "b";
                                    }
                                }
                                """
                )
        );
    }


    @Test
    void preserveCommentsOnAssignment() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test() {
                                        String result;
                                        // important assignment
                                        result = "value"; // trailing comment
                                        return result;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test() {
                                        // important assignment
                                        // trailing comment
                                        return "value";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineAssignmentToParameter() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test(String param) {
                                        param = toString();
                                        return param;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test(String param) {
                                        return toString();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineMultipleAssignmentsBeforeReturn() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test() {
                                        String variable = null;
                                        variable = toString();
                                        return variable;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test() {
                                        return toString();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineAssignmentWithMethodCall() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String spy() { return "spy"; }

                                    String test() {
                                        String variable = spy();
                                        return variable;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String spy() { return "spy"; }

                                    String test() {
                                        return spy();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineAssignmentInElseBlockWhilePreservingIfBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test(boolean condition) {
                                        String variable = toString();
                                        if (condition) {
                                            return variable;
                                        } else {
                                            variable = "foo";
                                            return variable;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test(boolean condition) {
                                        String variable = toString();
                                        if (condition) {
                                            return variable;
                                        } else {
                                            return "foo";
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineVariableInElseBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test(boolean condition) {
                                        if (condition) {
                                            return "bar";
                                        } else {
                                            String variable = "foo";
                                            return variable;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test(boolean condition) {
                                        if (condition) {
                                            return "bar";
                                        } else {
                                            return "foo";
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineAssignmentInTryBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test() {
                                        try {
                                            String result = someMethod();
                                            return result;
                                        } catch (Exception e) {
                                            return null;
                                        }
                                    }

                                    String someMethod() throws Exception {
                                        return "value";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test() {
                                        try {
                                            return someMethod();
                                        } catch (Exception e) {
                                            return null;
                                        }
                                    }

                                    String someMethod() throws Exception {
                                        return "value";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineVariableWithCast() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    Object test() {
                                        String str = (String) getObject();
                                        return str;
                                    }

                                    Object getObject() {
                                        return "string";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    Object test() {
                                        return (String) getObject();
                                    }

                                    Object getObject() {
                                        return "string";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineVariableWithTernary() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String test(boolean flag) {
                                        String result = flag ? "yes" : "no";
                                        return result;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String test(boolean flag) {
                                        return flag ? "yes" : "no";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void inlineWhenInitializerIsSubtypeOfDeclaredType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    List<String> list() {
                                        List<String> l = new ArrayList<>();
                                        return l;
                                    }

                                    Object string() {
                                        Object o = "value";
                                        return o;
                                    }

                                    RuntimeException exception() {
                                        RuntimeException e = new IllegalStateException();
                                        throw e;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    List<String> list() {
                                        return new ArrayList<>();
                                    }

                                    Object string() {
                                        return "value";
                                    }

                                    RuntimeException exception() {
                                        throw new IllegalStateException();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void scalaInlineReturnedLocal() {
        rewriteRun(
                //language=scala
                scala(
                        """
                                class A {
                                  def foo(): Int = {
                                    val x = compute()
                                    x
                                  }
                                  def compute(): Int = 1
                                }
                                """,
                        """
                                class A {
                                  def foo(): Int = {
                                    compute()
                                  }
                                  def compute(): Int = 1
                                }
                                """
                )
        );
    }

    @Test
    void anotherLocalOfTheNameIsNotAUse() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int nested() {
                                        {
                                            int x = 0;
                                            System.out.println(x);
                                        }
                                        int x;
                                        x = 1;
                                        return x;
                                    }

                                    int inFinally() {
                                        try {
                                            int y;
                                            y = compute();
                                            return y;
                                        } finally {
                                            int y = 2;
                                            System.out.println(y);
                                        }
                                    }

                                    int compute() {
                                        return 1;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int nested() {
                                        {
                                            int x = 0;
                                            System.out.println(x);
                                        }
                                        return 1;
                                    }

                                    int inFinally() {
                                        try {
                                            return compute();
                                        } finally {
                                            int y = 2;
                                            System.out.println(y);
                                        }
                                    }

                                    int compute() {
                                        return 1;
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void preserveDiamondTargetForWildcardCaptureInMap() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.lang.reflect.AnnotatedElement;
                                    import java.lang.reflect.Constructor;
                                    import java.util.List;
                                    import java.util.stream.Collectors;
                                    import java.util.stream.Stream;

                                    class Test {
                                        interface Annotated<T> {}
                                        static class IncludesClassfile<T extends AnnotatedElement> implements Annotated<T> {
                                            IncludesClassfile(T element, List<String> annotations) {}
                                        }
                                        interface MethodInfo {
                                            Object get() throws ClassNotFoundException;
                                            List<String> annotations();
                                        }

                                        List<Annotated<Constructor<?>>> find(Stream<MethodInfo> methods) {
                                            return methods.map(methodInfo -> {
                                                try {
                                                    final IncludesClassfile<Constructor<?>> annotated = new IncludesClassfile<>(
                                                        (Constructor<?>) methodInfo.get(), methodInfo.annotations());
                                                    return annotated;
                                                } catch (ClassNotFoundException e) {
                                                    return null;
                                                }
                                            }).filter(a -> a != null).collect(Collectors.toList());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainCheckedThrowTypeForMultiCatchReachability() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;
                                    import java.sql.SQLException;
                                    class Test {
                                        void method() throws Exception {
                                            try {
                                                Exception failure = new RuntimeException();
                                                throw failure;
                                            } catch (IOException | SQLException ignored) {
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainExpandedGenericVarargsArrayArgument() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        static class Box<T> {
                                            @SafeVarargs
                                            Box(T... values) { }
                                        }
                                        @SafeVarargs
                                        static <T> Box<T> create(T... values) { return new Box<>(values); }
                                        Object constructor(int[] values) {
                                            Box<java.io.Serializable> result = new Box<>(values);
                                            return result;
                                        }
                                        Object factory(int[] values) {
                                            Box<java.io.Serializable> result = create(values);
                                            return result;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainGenericReadBeforeWideningUnboxTarget() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        @SuppressWarnings("unchecked")
                                        static <T> T create() { return (T) Integer.valueOf(5); }
                                        long method() {
                                            Integer result = create();
                                            return result;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainTargetTypeForGenericVarargsConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        static class Box<T> {
                                            final Class<?> arrayType;

                                            @SafeVarargs
                                            Box(T... values) {
                                                arrayType = values.getClass();
                                            }
                                        }

                                        Object method() {
                                            Box<String> result = new Box<>();
                                            return result;
                                        }

                                        @SafeVarargs
                                        static <T> Box<T> create(T... values) {
                                            return new Box<>(values);
                                        }

                                        Object factory() {
                                            Box<String> result = create();
                                            return result;
                                        }

                                        Object assignment() {
                                            Box<String> result;
                                            result = create();
                                            return result;
                                        }

                                        java.util.function.Supplier<Object> lambda() {
                                            return () -> {
                                                Box<String> result = create();
                                                return result;
                                            };
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainCheckedThrowTypeForCatchReachability() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;
                                    class Test {
                                        void method() throws Exception {
                                            try {
                                                Exception failure = new RuntimeException();
                                                throw failure;
                                            } catch (IOException ignored) {
                                            }
                                        }

                                        void assignment() throws Exception {
                                            Exception failure;
                                            try {
                                                failure = new RuntimeException();
                                                throw failure;
                                            } catch (IOException ignored) {
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainGenericReadCastBeforeWideningReturn() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;
                                    class Test {
                                        static class Box<T> {
                                            T value;
                                        }

                                        Object list(List<String> values) {
                                            String result = values.get(0);
                                            return result;
                                        }

                                        Object field(Box<String> box) {
                                            String result = box.value;
                                            return result;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void annotatedReturnIdentifier() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        String test() {
                                            @SuppressWarnings("all")
                                            String someString = (String) getSomething();
                                            return someString;
                                        }

                                        Object getSomething() {return null;}
                                    }
                                    """
                    )
            );
        }

        @Test
        void preserveArray() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int[] test() {
                                            int[] arr = {1, 2, 3};
                                            return arr;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/9")
        @Test
        void preserveEnumArray() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    enum ImportType {
                                        TIMETABLE, DUTIES
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Test {
                                        static ImportType[] getList() {
                                            ImportType[] list = {ImportType.TIMETABLE, ImportType.DUTIES};
                                            return list;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotInlineFieldAssignment() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        private String field;

                                        String test() {
                                            field = "value";
                                            return field;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotInlineWhenMultipleVariables() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        String getString() {
                                            String a = "Hello", b = "World";
                                            return a;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotInlineWhenVariableIsReassigned() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        String test(boolean condition) {
                                            String result = "initial";
                                            if (condition) {
                                                result = "changed";
                                            }
                                            return result;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1116")
        @Test
        void doNotInlineWhenDeclaredTypeDiffersFromInitializer() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        Object primitiveWidening() {
                                            long v = 1;
                                            return v;
                                        }

                                        Object assignmentPrimitiveWidening(long v) {
                                            v = 1;
                                            return v;
                                        }

                                        Object unboxing(Integer x) {
                                            int v = x;
                                            return v;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1116")
        @Test
        void doNotInlineLambdaOrMethodReference() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        Object lambda() {
                                            Runnable r = () -> {};
                                            return r;
                                        }

                                        Object methodReference() {
                                            Runnable r = this::lambda;
                                            return r;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1116")
        @Test
        void doNotInlineAssignmentReadInFinallyOrCatch() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int compute() {
                                            return 42;
                                        }

                                        void log(int v) {
                                        }

                                        int readInFinally(int res) {
                                            try {
                                                res = compute();
                                                return res;
                                            } finally {
                                                log(res);
                                            }
                                        }

                                        RuntimeException readInCatch(RuntimeException ex) {
                                            try {
                                                ex = new RuntimeException();
                                                throw ex;
                                            } catch (RuntimeException e) {
                                                return ex;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
