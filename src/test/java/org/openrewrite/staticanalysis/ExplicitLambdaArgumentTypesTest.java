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
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.javascript.Assertions.typescript;

@SuppressWarnings({
        "ComparatorCombinators",
        "Convert2MethodRef",
        "ResultOfMethodCallIgnored",
        "CodeBlock2Expr"
})
class ExplicitLambdaArgumentTypesTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new ExplicitLambdaArgumentTypes());
    }

    @DocumentExample
    @Test
    void twoArgumentsWithBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.BiPredicate;

                                class Test {
                                    static void run(BiPredicate<String, Object> bc) {
                                    }

                                    static void method() {
                                        run((a, b) -> {
                                            return a.isEmpty();
                                        });
                                    }
                                }
                                """,
                        """
                                import java.util.function.BiPredicate;

                                class Test {
                                    static void run(BiPredicate<String, Object> bc) {
                                    }

                                    static void method() {
                                        run((String a, Object b) -> {
                                            return a.isEmpty();
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void handlePrimitiveArrays() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.BiFunction;

                                class Test {
                                    private final BiFunction<Integer, byte[], byte[]> func = (a, b) -> {
                                        return null;
                                    };
                                }
                                """,
                        """
                                import java.util.function.BiFunction;

                                class Test {
                                    private final BiFunction<Integer, byte[], byte[]> func = (Integer a, byte[] b) -> {
                                        return null;
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void handleMultiDimensionalPrimitiveArrays() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.BiFunction;

                                class Test {
                                    private final BiFunction<Integer, byte[][], byte[][]> func = (a, b) -> {
                                        return null;
                                    };
                                }
                                """,
                        """
                                import java.util.function.BiFunction;

                                class Test {
                                    private final BiFunction<Integer, byte[][], byte[][]> func = (Integer a, byte[][] b) -> {
                                        return null;
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void handleMultiDimensionalFullyQualifiedArrays() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.BiFunction;

                                class Test {
                                    private final BiFunction<Integer, Integer[][], Integer[][]> func = (a, b) -> {
                                        return null;
                                    };
                                }
                                """,
                        """
                                import java.util.function.BiFunction;

                                class Test {
                                    private final BiFunction<Integer, Integer[][], Integer[][]> func = (Integer a, Integer[][] b) -> {
                                        return null;
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void oneArgumentWithBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Predicate;

                                class Test {
                                    static void run(Predicate<String> c) {
                                    }

                                    static void method() {
                                        run(a -> {
                                            return a.isEmpty();
                                        });
                                    }
                                }
                                """,
                        """
                                import java.util.function.Predicate;

                                class Test {
                                    static void run(Predicate<String> c) {
                                    }

                                    static void method() {
                                        run((String a) -> {
                                            return a.isEmpty();
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void threeArgumentsNoBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void run(TriConsumer tc) {
                                    }

                                    static void method() {
                                        run((a, b, c) -> a.toUpperCase());
                                    }

                                    private interface TriConsumer {
                                        String method(String a, String b, String c);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void run(TriConsumer tc) {
                                    }

                                    static void method() {
                                        run((String a, String b, String c) -> a.toUpperCase());
                                    }

                                    private interface TriConsumer {
                                        String method(String a, String b, String c);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void threeArgumentsWithBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void run(TriConsumer tc) {
                                    }

                                    static void method() {
                                        run((a, b, c) -> {
                                            return a.toUpperCase();
                                        });
                                    }

                                    private interface TriConsumer {
                                        String method(String a, String b, String c);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void run(TriConsumer tc) {
                                    }

                                    static void method() {
                                        run((String a, String b, String c) -> {
                                            return a.toUpperCase();
                                        });
                                    }

                                    private interface TriConsumer {
                                        String method(String a, String b, String c);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void threeArgumentsWithBlockPrimitive() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void run(TriConsumer tc) {
                                    }

                                    static void method() {
                                        run((a, b, c) -> {
                                            return a + b - c;
                                        });
                                    }

                                    private interface TriConsumer {
                                        int method(int a, int b, int c);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void run(TriConsumer tc) {
                                    }

                                    static void method() {
                                        run((int a, int b, int c) -> {
                                            return a + b - c;
                                        });
                                    }

                                    private interface TriConsumer {
                                        int method(int a, int b, int c);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void threeArgumentsWithBlockGeneric() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static <T> void run(TriConsumer<T> tc) {
                                    }

                                    static void method() {
                                        run((a, b, c) -> {
                                            return a.toString();
                                        });
                                    }

                                    private interface TriConsumer<T> {
                                        T method(T a, T b, T c);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static <T> void run(TriConsumer<T> tc) {
                                    }

                                    static void method() {
                                        run((Object a, Object b, Object c) -> {
                                            return a.toString();
                                        });
                                    }

                                    private interface TriConsumer<T> {
                                        T method(T a, T b, T c);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void arraysSortExample() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Arrays;

                                class Test {
                                    static void method(String[] arr) {
                                        Arrays.sort(arr, (a, b) -> {
                                            return a.length() - b.length();
                                        });
                                    }
                                }
                                """,
                        """
                                import java.util.Arrays;

                                class Test {
                                    static void method(String[] arr) {
                                        Arrays.sort(arr, (String a, String b) -> {
                                            return a.length() - b.length();
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void arraysSortExampleWithGeneric() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Arrays;

                                class Test {
                                    static <T> void method(T[] arr) {
                                        Arrays.sort(arr, (a, b) -> {
                                            return a.toString().length() - b.toString().length();
                                        });
                                    }
                                }
                                """,
                        """
                                import java.util.Arrays;

                                class Test {
                                    static <T> void method(T[] arr) {
                                        Arrays.sort(arr, (T a, T b) -> {
                                            return a.toString().length() - b.toString().length();
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void parameterizedTypes() {
        rewriteRun(
                //language=java
                java(
                        """
                                package javafx.beans.value;

                                public interface ObservableValue<T> {
                                    void addListener(ChangeListener<? super T> listener);
                                }
                                """
                ),
                //language=java
                java(
                        """
                                package javafx.beans.value;

                                @FunctionalInterface
                                public interface ChangeListener<T> {
                                    void changed(ObservableValue<? extends T> observable, T oldValue, T newValue);
                                }
                                """
                ),
                //language=java
                java(
                        """
                                package example;

                                import javafx.beans.value.ObservableValue;
                                import javafx.beans.value.ChangeListener;

                                public class Fred implements ObservableValue<String>{
                                    public void addListener(ChangeListener<? super String> listener) {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import javafx.beans.value.ObservableValue;
                                import example.Fred;

                                class Test {
                                    void foo() {
                                        Fred fred = new Fred();
                                        fred.addListener((ov, oldState, newState) -> {
                                        });
                                    }
                                }
                                """,
                        """
                                import javafx.beans.value.ObservableValue;
                                import example.Fred;

                                class Test {
                                    void foo() {
                                        Fred fred = new Fred();
                                        fred.addListener((ObservableValue<? extends String> ov, String oldState, String newState) -> {
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/323")
    @Test
    void doesNotImportConflictingClassName() {
        rewriteRun(
                java(
                        """
                                package foo;
                                public class A { }
                                """
                ),
                java(
                        """
                                package buzz;
                                public class A { }
                                """
                ),
                //language=java
                java(
                        """
                                import foo.A;
                                import java.util.List;

                                class Test {
                                    A field;
                                    void method(List<List<buzz.A>> outer) {
                                        outer.forEach((inner) -> {
                                            inner.forEach((a) -> {
                                                System.out.println(a);
                                            });
                                        });
                                    }
                                }
                                """,
                        """
                                import foo.A;
                                import java.util.List;

                                class Test {
                                    A field;
                                    void method(List<List<buzz.A>> outer) {
                                        outer.forEach((List<buzz.A> inner) -> {
                                            inner.forEach((buzz.A a) -> {
                                                System.out.println(a);
                                            });
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2177")
    @Test
    void extendsConstraint() {
        rewriteRun(
                //language=java
                java(
                        """
                                package com.test;

                                import java.util.List;

                                class A {
                                    void foo(List<? extends A> a) {
                                        a.forEach(it -> { });
                                    }
                                }
                                """,
                        """
                                package com.test;

                                import java.util.List;

                                class A {
                                    void foo(List<? extends A> a) {
                                        a.forEach((A it) -> { });
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Issue("https://github.com/openrewrite/rewrite/issues/1459")
        @Test
        void unknownArgumentType() {
            rewriteRun(
                    spec -> spec.typeValidationOptions(TypeValidation.builder().identifiers(false).methodDeclarations(false).build()),
                    //language=java
                    java(
                            """
                                    import java.util.function.Predicate;

                                    class Test {
                                        static void run(Predicate<WillyWonka> c) {
                                        }

                                        static void method() {
                                            run(a -> {
                                                return a.isEmpty();
                                            });
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void oneArgumentExistingExplicitType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;
                                    import java.util.function.Consumer;

                                    class Test {
                                        static void run(Consumer<List<String>> c) {
                                        }

                                        static void method() {
                                            run(a -> a.size());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void oneArgumentNoBlock() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Consumer;

                                    class Test {
                                        static void run(Consumer<String> c) {
                                        }

                                        static void method() {
                                            run(q -> q.length());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void twoArgumentsExistingExplicitType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.BiConsumer;

                                    class Test {
                                        static void run(BiConsumer<String, Object> bc) {
                                        }

                                        static void method() {
                                            run((String a, Object b) -> a.length());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void twoArgumentsNoBlock() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.BiConsumer;

                                    class Test {
                                        static void run(BiConsumer<String, Object> bc) {
                                        }

                                        static void method() {
                                            run((a, b) -> a.length());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void noArguments() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Supplier;

                                    class Test {
                                        static void run(Supplier<String> s) {
                                        }

                                        static void method() {
                                            run(() -> {
                                                return "example";
                                            });
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotStackOverflowOnRecursiveGenericType() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("assertj-core")),
                    //language=java
                    java(
                            """
                                    import org.assertj.core.api.AbstractStringAssert;

                                    class Test {
                                        static <C> void inject(C carrier, Setter<C> setter) {
                                        }

                                        interface Setter<C> {
                                            void set(C carrier);
                                        }

                                        static void method(AbstractStringAssert<?> assertion) {
                                            inject(assertion, a -> {
                                                a.isNotNull();
                                            });
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotFailOnTypeScriptArrowFunction() {
            rewriteRun(
                    typescript(
                            """
                                    namespace com.example {
                                      export class Foo {}
                                    }
                                    function run(cb: (x: com.example.Foo) => void) {}
                                    run(x => {
                                      console.log(x);
                                    });
                                    """
                    )
            );
        }
    }
}
