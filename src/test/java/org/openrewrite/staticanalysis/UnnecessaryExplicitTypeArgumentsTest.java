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
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpecs;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings({"RedundantTypeArguments", "InfiniteRecursion", "CodeBlock2Expr"})
class UnnecessaryExplicitTypeArgumentsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UnnecessaryExplicitTypeArguments());
    }

    @DocumentExample
    @Test
    void unnecessaryExplicitTypeArguments() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    <T> T test() {
                                        String s = this.<String>test();
                                        Object o = this.<String>test();
                                        return this.<T>test();
                                    }

                                    Object o() {
                                        return this.<String>test();
                                    }
                                }
                                """,
                        """
                                class Test {
                                    <T> T test() {
                                        String s = this.test();
                                        Object o = this.<String>test();
                                        return this.test();
                                    }

                                    Object o() {
                                        return this.<String>test();
                                    }
                                }
                                """
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"value -> value.trim()", "(value) -> value.trim()", "(var value) -> value.trim()"})
    void retainWitnessThatTypesLambdaParameter(String lambda) {
        rewriteRun(
                java(
                        """
                                import java.util.function.UnaryOperator;

                                class Test {
                                    static <T extends CharSequence> int apply(Object context, UnaryOperator<T> operator) {
                                        return 0;
                                    }

                                    int test() {
                                        return Test.<String>apply(new Object(), %s);
                                    }
                                }
                                """.formatted(lambda)
                )
        );
    }

    @Test
    void preserveWitnessUnderCast() {
        rewriteRun(java(
                """
                        interface Descriptor {}
                        interface ActiveDescriptor<T> {}
                        interface Config { <T> ActiveDescriptor<T> bind(Descriptor descriptor); }
                        class MyService {}
                        class A {
                            ActiveDescriptor<MyService> bind(Config config, Descriptor descriptor) {
                                return (ActiveDescriptor<MyService>) config.<MyService>bind(descriptor);
                            }
                        }
                        """
        ));
    }

    @Test
    void preserveFieldReceiverWitness() {
        rewriteRun(java(
                """
                        import java.util.List;
                        class Box<T> {
                            Box<T> next;
                            List<T> values;
                            static <T> Box<T> of(T value) { return null; }
                        }
                        class A {
                            Box<Number> recursive() { return Box.<Number>of(1).next; }
                            List<Number> list() { return Box.<Number>of(1).values; }
                        }
                        """
        ));
    }

    @Test
    void preserveReceiverWitnessWideningArgumentType() {
        rewriteRun(java(
                """
                        import java.util.Collections;
                        import java.util.Iterator;
                        interface ValueMap {}
                        class SimpleValueMapImpl implements ValueMap {}
                        class A {
                            Iterator<ValueMap> queryResources() {
                                SimpleValueMapImpl valueMap = new SimpleValueMapImpl();
                                return Collections.<ValueMap>singletonList(valueMap).iterator();
                            }
                        }
                        """
        ));
    }

    @Test
    void preserveReceiverWitnessForNullArgument() {
        rewriteRun(java(
                """
                        import java.util.concurrent.CompletableFuture;
                        class A {
                            CompletableFuture<Integer> length() {
                                return CompletableFuture.<String>completedFuture(null).thenApply(String::length);
                            }
                        }
                        """
        ));
    }

    @Test
    void retainWitnessForOverloadedMethodReference() {
        rewriteRun(
                java(
                        """
                                import java.util.function.Function;

                                class Test {
                                    static <T> String apply(Function<T, String> function) {
                                        return function.apply(null);
                                    }

                                    static String label(Object value) { return "Object"; }
                                    static String label(String value) { return "String"; }

                                    String test() {
                                        return Test.<String>apply(Test::label);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainWitnessForNestedTargetTypedLambda() {
        rewriteRun(
                java(
                        """
                                import java.util.function.UnaryOperator;

                                class Test {
                                    static class Wrapper<T> {
                                        Wrapper(UnaryOperator<T> operator) {}
                                    }

                                    static <T extends CharSequence> int apply(Wrapper<T> wrapper) {
                                        return 0;
                                    }

                                    int test() {
                                        return Test.<String>apply(new Wrapper<>(value -> value.trim()));
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/670")
    @Test
    void withinLambda() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;

                                class Test {
                                    Function<Object, Object> f = (d1) -> {
                                        return this.<Object>test();
                                    };

                                    <T> T test() {
                                        return this.test();
                                    }
                                }
                                """,
                        """
                                import java.util.function.Function;

                                class Test {
                                    Function<Object, Object> f = (d1) -> {
                                        return this.test();
                                    };

                                    <T> T test() {
                                        return this.test();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1211")
    @Test
    void doesNotIntroduceAmbiguity() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Collection;

                                public class Test {

                                    <G> G foo() {
                                        return null;
                                    }

                                    <E> E fetch(E entity) {
                                        return null;
                                    }

                                    <E> Collection<E> fetch(Collection<E> entity) {
                                        return null;
                                    }

                                    void test() {
                                        Integer bar = fetch(this.<Integer>foo());
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/164")
    @Test
    void doesNotRemoveNecessaryTypeArguments() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Optional;
                                import java.util.stream.Stream;
                                public class Test {
                                    void test(String s) {
                                        Stream.of(s)
                                                .map(it -> it == null ? Optional.<String>empty() : Optional.of(it))
                                                .flatMap(Optional::stream)
                                                .map(this::mapper); //this requires the type information
                                    }
                                    Optional<String> mapper(String value) {
                                        return Optional.ofNullable(value)
                                                .filter("hi"::equals);
                                    }
                                }
                                """
                )
        );
    }


    @Issue("https://github.com/openrewrite/rewrite/issues/2818")
    @SuppressWarnings("UnnecessaryLocalVariable")
    @Test
    void assignedToVar() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                public class Test {

                                    List<String> test() {
                                        var l = List.<String>of("x");
                                        return l;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void containerInitialization() {
        rewriteRun(
                java(
                        """
                                import java.util.List;

                                public class Test {
                                    List<String> test() {
                                        List<String> l = List.<String> of("x");
                                        return l;
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                public class Test {
                                    List<String> test() {
                                        List<String> l = List. of("x");
                                        return l;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainsWitnessOnGenericInstanceMethodWithConcreteArgumentsAsSelect() {
        // T is method-level but appears in neither argument, so it's not inferable from them.
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Map;
                                import java.util.Optional;

                                class PayloadValue {}
                                class Datasource {}

                                class Handler {
                                    <T> Optional<T> getPayloadOptionalValue(Map<String, PayloadValue> map, Datasource datasource) {
                                        return Optional.empty();
                                    }

                                    String test(Map<String, PayloadValue> map, Datasource datasource) {
                                        return this.<String>getPayloadOptionalValue(map, datasource).orElse(null);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainsWitnessOnNoArgStaticMethodReturnedFromBlockBodiedLambdaArgument() {
        // Optional.empty() takes no args, and the lambda itself is a .map() argument, so
        // neither provides an independent target type to infer T from.
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.Optional;
                                import java.util.stream.Stream;

                                class Test {
                                    Stream<Optional<List<String>>> test(Stream<String> contents) {
                                        return contents.map(content -> {
                                            if (content == null) {
                                                return Optional.<List<String>>empty();
                                            }
                                            return Optional.of(List.of(content));
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainsWitnessWhenResultIsSelectOfMethodInvocation() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                class VarDec {
                                    List<String> getVariables() {
                                        return null;
                                    }
                                }

                                class Cursor {
                                    <T> T getValue() {
                                        return null;
                                    }
                                }

                                class Test {
                                    String test(Cursor c) {
                                        return c.<VarDec>getValue().getVariables().get(0);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainsWitnessOnVarargsMethodWithBoundedTypeVariableAsSelect() {
        // Mirrors JavaTemplate.apply(); without the witness J2 resolves to its bound, which lacks withName(..).
        rewriteRun(
                //language=java
                java(
                        """
                                class Tree {}

                                class MethodCall extends Tree {
                                    MethodCall withName(String name) {
                                        return this;
                                    }
                                }

                                class Template {
                                    <J2 extends Tree> J2 apply(Object... parameters) {
                                        return null;
                                    }
                                }

                                class Test {
                                    MethodCall test(Template t) {
                                        return t.<MethodCall>apply("x").withName("y");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainsWitnessOnInstanceMethodPassedAsArgumentToGenericMethod() {
        // STATE_VALUE isn't inferable from source()'s (zero) args or from of()'s target type.
        rewriteRun(
                //language=java
                java(
                        """
                                interface Transition {
                                    <STATE_VALUE> STATE_VALUE source();
                                }

                                class Pair<STATE_VALUE extends Enum<STATE_VALUE>> {
                                    static <STATE_VALUE extends Enum<STATE_VALUE>> Pair<STATE_VALUE> of(STATE_VALUE a, STATE_VALUE b) {
                                        return new Pair<>();
                                    }
                                }

                                class Test<STATE_VALUE extends Enum<STATE_VALUE>> {
                                    Pair<STATE_VALUE> test(Transition t, STATE_VALUE b) {
                                        return Pair.of(t.<STATE_VALUE>source(), b);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/783")
    @Test
    void retainsWitnessOnNoArgArgumentToMethodWithDependentTypeParameters() {
        // naturalOrder() takes no arguments, so T is only inferable from lexicographical's target type.
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Comparator;

                                class Test {
                                    static <T, S extends T> Comparator<Iterable<S>> lexicographical(Comparator<T> comparator) {
                                        return null;
                                    }

                                    static final Comparator<Iterable<Integer>> COMPARATOR =
                                        lexicographical(Comparator.<Integer>naturalOrder());
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/783")
    @Test
    void retainsWitnessWhenEnclosingMethodHasDependentTypeParameters() {
        // S depends on T, so lexicographical resolves both jointly against its target type. Without the
        // witness, U infers as Comparable rather than Integer and the enclosing call no longer compiles.
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Comparator;

                                class Test {
                                    static <T, S extends T> Comparator<Iterable<S>> lexicographical(Comparator<T> comparator) {
                                        return null;
                                    }

                                    static <U> Comparator<U> reverse(Comparator<U> comparator) {
                                        return null;
                                    }

                                    static final Comparator<Iterable<Integer>> COMPARATOR =
                                        lexicographical(Test.<Integer>reverse(Comparator.naturalOrder()));
                                }
                                """
                )
        );
    }

    @Test
    void removesWitnessOnInstanceMethodArgumentWhenInferableFromOwnArguments() {
        // Unlike above, T is inferable from identity()'s own argument, so it's still removable.
        rewriteRun(
                //language=java
                java(
                        """
                                class Holder {
                                    <T> T identity(T value) {
                                        return value;
                                    }
                                }

                                class Test {
                                    void accept(Object o) {
                                    }

                                    void test(Holder h) {
                                        accept(h.<String>identity("x"));
                                    }
                                }
                                """,
                        """
                                class Holder {
                                    <T> T identity(T value) {
                                        return value;
                                    }
                                }

                                class Test {
                                    void accept(Object o) {
                                    }

                                    void test(Holder h) {
                                        accept(h.identity("x"));
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class StaticMethods {
        static final SourceSpecs GENERIC_CLASS_SOURCE = java(
                //language=java
                """
                        class GenericClass<T> {
                            static <T> GenericClassBuilder<T> typedBuilder() {
                                return new GenericClassBuilder<T>();
                            }

                            static <T> GenericClassBuilder<T> typedBuilderWithClass(Class<T> clazz) {
                                return new GenericClassBuilder<T>();
                            }

                            static class GenericClassBuilder<T> {
                                GenericClassBuilder<T> type(String type) {
                                    return null;
                                }

                                GenericClass<T> build() {
                                    return null;
                                }
                            }
                        }
                        """
        );

        @Test
        void staticMethodInvocationWithTypeArguments() {
            //language=java
            rewriteRun(
                    GENERIC_CLASS_SOURCE,
                    java(
                            """
                                    class Test {
                                        <T> void test(Class<T> clazz) {
                                            final GenericClass<T> gc1 = GenericClass.<T>typedBuilder().type("thing").build();
                                            var gc2 = GenericClass.<T>typedBuilder().type("thing").build();
                                            var gcb1 = GenericClass.<T>typedBuilder();
                                        }
                                    }
                                    """
                    )
            );
        }

        // Explicit type argument on a generic static method call passed as an argument to another generic method
        @Test
        void retainsExplicitTypeOnStaticMethodWithoutTypeBoundParameters() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;

                                    interface RowMapper<T> {}

                                    class ArgumentMatchers {
                                        public static <T> T any() { return null; }
                                    }

                                    class Test {
                                        <R> List<R> query(String sql, RowMapper<R> rowMapper) { return null; }

                                        void test() {
                                            List<String> result = query("sql", ArgumentMatchers.<RowMapper<String>>any());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainReceiverWitnessWhileRemovingTargetTypedWitness() {
            //language=java
            rewriteRun(
                    GENERIC_CLASS_SOURCE,
                    java(
                            """
                                    class Test {
                                        <T> void test(Class<T> clazz) {
                                            final GenericClass<T> gc = GenericClass.<T>typedBuilderWithClass(clazz).build();
                                            final GenericClass.GenericClassBuilder<T> gcb = GenericClass.<T>typedBuilder();
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        <T> void test(Class<T> clazz) {
                                            final GenericClass<T> gc = GenericClass.<T>typedBuilderWithClass(clazz).build();
                                            final GenericClass.GenericClassBuilder<T> gcb = GenericClass.typedBuilder();
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Nested
    class Kotlin {
        @Test
        void doNotChangeIfHasNotTypeInference() {
            rewriteRun(
                    kotlin(
                            """
                                    val foo = listOf<String>()
                                    var bar = mutableMapOf<String, String>()
                                    """
                    )
            );
        }

        @Test
        void doNotChangeEvenIfHasTypeInference() {
            rewriteRun(
                    kotlin(
                            """
                                    val foo = listOf<String>("a", "b")
                                    var bar = mutableMapOf<String, Int>("a" to 1)
                                    """
                    )
            );
        }

        @Test
        void doNotChangeSinceCompilerHasNoEnoughInformationToInferType() {
            rewriteRun(
                    kotlin(
                            """
                                    fun <TClass, TValue> default(arg: String): TValue? {
                                        return null
                                    }

                                    fun method() {
                                        val email = default<Int, String?>("email")
                                    }
                                    """
                    )
            );
        }
    }
}
