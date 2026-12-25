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
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.marker.JavaVersion;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.Tree.randomId;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.javaVersion;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings({"Convert2Diamond", "unchecked", "rawtypes", "ClassEscapesDefinedScope", "CodeBlock2Expr", "Convert2Lambda"})
class UseDiamondOperatorTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UseDiamondOperator());
    }

    @DocumentExample
    @Test
    void useDiamondOperator() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.*;

                                class Test<X, Y> {
                                    void test() {
                                        List<String> ls = new ArrayList<String>();
                                        Map<X,Y> map = new HashMap<X,Y>();
                                        List<String> ls2 = new ArrayList<String>() {
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.*;

                                class Test<X, Y> {
                                    void test() {
                                        List<String> ls = new ArrayList<>();
                                        Map<X,Y> map = new HashMap<>();
                                        List<String> ls2 = new ArrayList<String>() {
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.5", "1.6"})
    void retainExplicitTypesBeforeJava7(String source) {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(new JavaVersion(randomId(), "21", "test", source, source))),
                java(
                        """
                                import java.util.List;
                                import java.util.ArrayList;
                                class Test {
                                    List<String> values = new ArrayList<String>();
                                    List<String> create() {
                                        values = new ArrayList<String>();
                                        accept(new ArrayList<String>());
                                        return new ArrayList<String>();
                                    }
                                    void accept(List<String> values) {}
                                }
                                """
                )
        );
    }

    @Test
    void useDiamondAtSource7WithNewerCompiler() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(new JavaVersion(randomId(), "21", "test", "1.7", "1.7"))),
                java(
                        "import java.util.*; class Test { List<String> values = new ArrayList<String>(); }",
                        "import java.util.*; class Test { List<String> values = new ArrayList<>(); }"
                )
        );
    }

    @Test
    void retainAnonymousTypeArgumentsAtSource8WithNewerCompiler() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(new JavaVersion(randomId(), "21", "test", "1.8", "1.8"))),
                java("import java.util.*; class Test { List<String> values = new ArrayList<String>() {}; }")
        );
    }

    @Test
    void retainAnonymousTypeArgumentsAtSource9() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(new JavaVersion(randomId(), "21", "test", "9", "9"))),
                java(
                        "import java.util.*; class Test { List<String> values = new ArrayList<String>() {}; }"
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"8", "9", "25.0.5+8-LTS"})
    void retainAnonymousTypeArgumentsWithRelease8OrJsoupModel(String source) {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(new JavaVersion(randomId(), "25.0.5+8-LTS", "Eclipse Adoptium", source, source.startsWith("25.") ? source : "8"))),
                java(
                        """
                                import java.util.Iterator;
                                class Test {
                                    Iterator<String> values = new Iterator<String>() {
                                        public boolean hasNext() { return false; }
                                        public String next() { return null; }
                                    };
                                    Iterator<String> create() {
                                        values = new Iterator<String>() {
                                            public boolean hasNext() { return false; }
                                            public String next() { return null; }
                                        };
                                        accept(new Iterator<String>() {
                                            public boolean hasNext() { return false; }
                                            public String next() { return null; }
                                        });
                                        return new Iterator<String>() {
                                            public boolean hasNext() { return false; }
                                            public String next() { return null; }
                                        };
                                    }
                                    void accept(Iterator<String> values) {}
                                }
                                """
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"6", "7"})
    void respectReleaseForOrdinaryDiamond(String release) {
        var before = "import java.util.*; class Test { List<String> values = new ArrayList<String>(); }";
        String after = "6".equals(release) ? before : before.replace("new ArrayList<String>()", "new ArrayList<>()");
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(new JavaVersion(randomId(), "25", "test", "25", release))),
                before.equals(after) ? java(before) : java(before, after)
        );
    }

    @Test
    void retainVarargsConstructorWithGenericArrayFactory() {
        rewriteRun(
                java(
                        """
                                interface Predicate<T> {}
                                class AllPredicate<T> implements Predicate<T> {
                                    AllPredicate(Predicate<? super T>... predicates) {}
                                    static <T> T[] copy(T... values) { return values.clone(); }
                                    static <T> Predicate<T> all(Predicate<? super T>... predicates) {
                                        Predicate<T> result = new AllPredicate<T>(copy(predicates));
                                        result = new AllPredicate<T>(copy(predicates));
                                        return new AllPredicate<T>(copy(predicates));
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void useDiamondWithNonGenericArrayFactory() {
        rewriteRun(
                java(
                        """
                                class Box<T> {
                                    Box(T... values) {}
                                    static String[] values() { return new String[0]; }
                                    static Box<String> create() { return new Box<String>(values()); }
                                }
                                """,
                        """
                                class Box<T> {
                                    Box(T... values) {}
                                    static String[] values() { return new String[0]; }
                                    static Box<String> create() { return new Box<>(values()); }
                                }
                                """
                )
        );
    }

    @Test
    void varArgIsParameterizedNewClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.*;

                                class Foo {
                                    void something(List<Integer>... lists) {}
                                    void somethingElse(Object[] o, List<Integer> s){}
                                    void doSomething() {
                                        something(new ArrayList<Integer>(), new ArrayList<Integer>());
                                        something(new ArrayList<Integer>());
                                        somethingElse(new String[0], new ArrayList<Integer>());
                                    }
                                }
                                """,
                        """
                                import java.util.*;

                                class Foo {
                                    void something(List<Integer>... lists) {}
                                    void somethingElse(Object[] o, List<Integer> s){}
                                    void doSomething() {
                                        something(new ArrayList<>(), new ArrayList<>());
                                        something(new ArrayList<>());
                                        somethingElse(new String[0], new ArrayList<>());
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void diamondWhereTargetTypeIsKnown() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.HashMap;
                                import java.util.function.Predicate;
                                import java.util.List;
                                import java.util.Map;

                                class Foo<T> {
                                    Map<String, Integer> map;
                                    Map unknownMap;
                                    public Foo(Predicate<T> p) {}
                                    public void something(Foo<List<String>> foos){}
                                    public void somethingEasy(List<List<String>> l){}

                                    Foo getFoo() {
                                        // variable type initializer
                                        Foo<List<String>> f = new Foo<List<String>>(it -> it.stream().anyMatch(baz -> true));
                                        // assignment
                                        map = new HashMap<String, Integer>();
                                        unknownMap = new HashMap<String, Integer>();
                                        // method argument type assignment
                                        something(new Foo<List<String>>(it -> it.stream().anyMatch(b -> true)));
                                        somethingEasy(new ArrayList<List<String>>());
                                        // return type and assignment type unknown
                                        Object o = new Foo<List<String>>(it -> it.stream().anyMatch(baz -> true));
                                        // return type unknown
                                        return new Foo<List<String>>(it -> it.stream().anyMatch(baz -> true));
                                    }

                                    Foo<List<String>> getFoo2() {
                                        // return type expression
                                        return new Foo<List<String>>(it -> it.stream().anyMatch(baz -> true));
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.HashMap;
                                import java.util.function.Predicate;
                                import java.util.List;
                                import java.util.Map;

                                class Foo<T> {
                                    Map<String, Integer> map;
                                    Map unknownMap;
                                    public Foo(Predicate<T> p) {}
                                    public void something(Foo<List<String>> foos){}
                                    public void somethingEasy(List<List<String>> l){}

                                    Foo getFoo() {
                                        // variable type initializer
                                        Foo<List<String>> f = new Foo<>(it -> it.stream().anyMatch(baz -> true));
                                        // assignment
                                        map = new HashMap<>();
                                        unknownMap = new HashMap<String, Integer>();
                                        // method argument type assignment
                                        something(new Foo<>(it -> it.stream().anyMatch(b -> true)));
                                        somethingEasy(new ArrayList<>());
                                        // return type and assignment type unknown
                                        Object o = new Foo<List<String>>(it -> it.stream().anyMatch(baz -> true));
                                        // return type unknown
                                        return new Foo<List<String>>(it -> it.stream().anyMatch(baz -> true));
                                    }

                                    Foo<List<String>> getFoo2() {
                                        // return type expression
                                        return new Foo<>(it -> it.stream().anyMatch(baz -> true));
                                    }
                                }
                                """
                )
        );

    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2274")
    @Test
    void returnTypeParamsDoNotMatchNewClassParams() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.function.Predicate;

                                class Test {
                                    interface MyInterface<T> { }
                                    class MyClass<S, T> implements MyInterface<T>{
                                        public MyClass(Predicate<S> p, T check) {}
                                    }

                                    public MyInterface<Integer> a() {
                                        return new MyClass<List<String>, Integer>(l -> l.stream().anyMatch(String::isEmpty), 0);
                                    }
                                    public MyClass<List<String>, Integer> b() {
                                        return new MyClass<List<String>, Integer>(l -> l.stream().anyMatch(String::isEmpty), 0);
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.function.Predicate;

                                class Test {
                                    interface MyInterface<T> { }
                                    class MyClass<S, T> implements MyInterface<T>{
                                        public MyClass(Predicate<S> p, T check) {}
                                    }

                                    public MyInterface<Integer> a() {
                                        return new MyClass<List<String>, Integer>(l -> l.stream().anyMatch(String::isEmpty), 0);
                                    }
                                    public MyClass<List<String>, Integer> b() {
                                        return new MyClass<>(l -> l.stream().anyMatch(String::isEmpty), 0);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1297")
    @Test
    void doNotUseDiamondOperatorsForVariablesHavingNullOrUnknownTypes() {
        rewriteRun(
                //language=java
                java(
                        """
                                import lombok.val;
                                import java.util.ArrayList;

                                class Test<X, Y> {
                                    void test() {
                                        var ls = new ArrayList<String>();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void noLeftSide() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashMap;
                                class Test {
                                    static {
                                        new HashMap<String, String>();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void notAsAChainedMethodInvocation() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    public static ResponseBuilder<String> bResponseEntity(String entity) {
                                        return new ResponseBuilder<String>().entity(entity);
                                    }
                                    public static ResponseBuilder<String> bResponse(String entity) {
                                        return new ResponseBuilder<String>();
                                    }

                                    public static class ResponseBuilder<T> {
                                        public ResponseBuilder<T> entity(T entity) {
                                            return this;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    public static ResponseBuilder<String> bResponseEntity(String entity) {
                                        return new ResponseBuilder<String>().entity(entity);
                                    }
                                    public static ResponseBuilder<String> bResponse(String entity) {
                                        return new ResponseBuilder<>();
                                    }

                                    public static class ResponseBuilder<T> {
                                        public ResponseBuilder<T> entity(T entity) {
                                            return this;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotConvertVar() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.*;
                                class Test {
                                    void test() {
                                        var ls1 = new ArrayList<String>();
                                        List<String> ls2 = new ArrayList<String>();
                                    }
                                }
                                """,
                        """
                                import java.util.*;
                                class Test {
                                    void test() {
                                        var ls1 = new ArrayList<String>();
                                        List<String> ls2 = new ArrayList<>();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotChangeIfAsParam() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.BiFunction;
                                import java.util.function.Consumer;

                                public class Observable<T> {

                                    public static <T> Observable<T> from(Iterable<? extends T> iterable) {
                                        return new Observable();
                                    }

                                    public final <R> Observable<R> reduce(R initialValue, BiFunction<R, ? super T, R> accumulator) {
                                        return new Observable();
                                    }

                                    void subscribe(Consumer<? super T> onNext) {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class A {
                                    void print(List<String> strings) {
                                    }

                                    void method() {
                                        List<String> regions = new ArrayList<>();
                                        Observable.from(regions)
                                            .reduce(new ArrayList<String>(), (list, t) -> list)
                                            .subscribe(result -> print(result)
                                        );
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainAnonymousNewClassJava9Plus() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(javaVersion(11))),
                java(
                        """
                                import java.util.*;

                                class Foo {
                                    List<String> l = new ArrayList<String>() {};
                                }
                                """
                )
        );
    }

    @Test
    void retainAnonymousArgumentsJava9Plus() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(javaVersion(11))),
                java(
                        """
                                interface Serializer<T> {
                                    byte[] serialize(T t);
                                }

                                public class Printer {
                                    public static void setSerializerGenericType(Serializer<?> serializer) {}
                                    public static void setSerializerConcreteType(Serializer<Integer> serializer) {}
                                }
                                """
                ),
                java(
                        """
                                class Test {
                                    void method() {
                                        // Generic type, no infer type, can NOT use diamond operator
                                        Printer.setSerializerGenericType(new Serializer<Integer>() {
                                            @Override
                                            public byte[] serialize(Integer integer) {
                                                return new byte[0];
                                            }
                                        });

                                        // Concrete type, retain explicit arguments for anonymous classes
                                        Printer.setSerializerConcreteType(new Serializer<Integer>() {
                                            @Override
                                            public byte[] serialize(Integer integer) {
                                                return new byte[0];
                                            }
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1116")
    @Test
    void doNotUseDiamondForAnonymousClassWithWildcardTarget() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(javaVersion(11))),
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;
                                import java.util.function.Consumer;

                                class Test {
                                    // `new Consumer<>() {...}` would infer `Consumer<Object>`, so `accept(String)` no longer overrides
                                    Consumer<?> field = new Consumer<String>() {
                                        @Override
                                        public void accept(String s) {
                                        }
                                    };

                                    void assign(Consumer<?> c, Consumer<? extends CharSequence> e, List<?> l) {
                                        c = new Consumer<String>() {
                                            @Override
                                            public void accept(String s) {
                                            }
                                        };

                                        // `new Consumer<>() {...}` would infer `Consumer<CharSequence>`
                                        e = new Consumer<String>() {
                                            @Override
                                            public void accept(String s) {
                                            }
                                        };

                                        // Not an anonymous class, so the diamond is still fine
                                        l = new ArrayList<String>();
                                    }

                                    Consumer<? extends CharSequence> ret() {
                                        return new Consumer<String>() {
                                            @Override
                                            public void accept(String s) {
                                            }
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;
                                import java.util.function.Consumer;

                                class Test {
                                    // `new Consumer<>() {...}` would infer `Consumer<Object>`, so `accept(String)` no longer overrides
                                    Consumer<?> field = new Consumer<String>() {
                                        @Override
                                        public void accept(String s) {
                                        }
                                    };

                                    void assign(Consumer<?> c, Consumer<? extends CharSequence> e, List<?> l) {
                                        c = new Consumer<String>() {
                                            @Override
                                            public void accept(String s) {
                                            }
                                        };

                                        // `new Consumer<>() {...}` would infer `Consumer<CharSequence>`
                                        e = new Consumer<String>() {
                                            @Override
                                            public void accept(String s) {
                                            }
                                        };

                                        // Not an anonymous class, so the diamond is still fine
                                        l = new ArrayList<>();
                                    }

                                    Consumer<? extends CharSequence> ret() {
                                        return new Consumer<String>() {
                                            @Override
                                            public void accept(String s) {
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class Kotlin {
        @Test
        void doNotChange() {
            rewriteRun(
                    kotlin(
                            """
                                    class test {
                                        fun method() {
                                           val foo = listOf<String>()
                                           var schemaPaths = mutableListOf<Any>("a")
                                           var typeMapping = mutableMapOf<String, String>()
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Test
    void doNotChangeInferredGenericTypes() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(javaVersion(9))),
                //language=java
                java(
                        """
                                @FunctionalInterface
                                public interface IVisitor<T, R> {
                                    void visit(T object, R ret);
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Test {
                                    public <S, R> R method(IVisitor<S, R> visitor) {
                                        return null;
                                    }
                                    private void test(Object t) {
                                        String s = method(new IVisitor<Integer, String>() {
                                            @Override
                                            public void visit(Integer object, String ret) { }
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotChangeAnnotatedTypeParameters() {
        rewriteRun(
                spec -> spec
                        .allSources(s -> s.markers(javaVersion(9)))
                        .parser(JavaParser.fromJavaVersion().classpath("annotations")),
                //language=java
                java(
                        """
                                import org.jetbrains.annotations.Nullable;
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    private void test(Object t) {
                                        List<List<String>> l = new ArrayList<List<@Nullable String>>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/603")
    @Test
    void doNotRemoveTypeParameterWhenItCausesAmbiguity() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    static class Ambiguous<T> {
                                        Ambiguous(Supplier<? extends T> supplier, Runnable runnable) {}
                                        Ambiguous(T object, Runnable runnable) {}
                                    }

                                    <T extends AutoCloseable> Ambiguous<T> m(T t) {
                                        return new Ambiguous<T>(() -> { return t; }, () -> { System.out.println("A"); });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotRemoveTypeParameterWhenItCausesAmbiguityInVariableDeclaration() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    static class Ambiguous<T> {
                                        Ambiguous(Supplier<T> supplier, String s) {}
                                        Ambiguous(T object, String s) {}
                                    }

                                    void test() {
                                        Ambiguous<String> amb = new Ambiguous<String>(() -> "test", "arg");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/214")
    @Test
    void preserveTypeAnnotations() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(
                        """
                                package org.jspecify.annotations;

                                import java.lang.annotation.*;

                                @Retention(RetentionPolicy.RUNTIME)
                                @Target({ElementType.TYPE_USE})
                                public @interface Nullable {}
                                """
                )),
                //language=java
                java(
                        """
                                import org.jspecify.annotations.Nullable;
                                import java.util.concurrent.atomic.AtomicReferenceFieldUpdater;

                                class QueryExecutorCloseAction {
                                    private volatile @Nullable PGStream pgStream;

                                    private static final AtomicReferenceFieldUpdater<QueryExecutorCloseAction, @Nullable PGStream> PG_STREAM_UPDATER =
                                        AtomicReferenceFieldUpdater.<QueryExecutorCloseAction, @Nullable PGStream>newUpdater(
                                            QueryExecutorCloseAction.class, PGStream.class, "pgStream");
                                }

                                class PGStream {}
                                """
                )
        );
    }

    @Test
    void preserveVariousTypeAnnotations() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(
                        """
                                package org.jspecify.annotations;

                                import java.lang.annotation.*;

                                @Retention(RetentionPolicy.RUNTIME)
                                @Target({ElementType.TYPE_USE})
                                public @interface Nullable {}
                                """,
                        """
                                package javax.annotation;

                                import java.lang.annotation.*;

                                @Retention(RetentionPolicy.RUNTIME)
                                @Target({ElementType.TYPE_USE})
                                public @interface Nonnull {}
                                """
                )),
                //language=java
                java(
                        """
                                import org.jspecify.annotations.Nullable;
                                import javax.annotation.Nonnull;
                                import java.util.*;

                                class Test {
                                    List<@Nullable String> list1 = new ArrayList<@Nullable String>();
                                    Map<@Nonnull String, @Nullable Integer> map = new HashMap<@Nonnull String, @Nullable Integer>();
                                    List<String> list2 = new ArrayList<String>(); // This should use diamond operator
                                }
                                """,
                        """
                                import org.jspecify.annotations.Nullable;
                                import javax.annotation.Nonnull;
                                import java.util.*;

                                class Test {
                                    List<@Nullable String> list1 = new ArrayList<@Nullable String>();
                                    Map<@Nonnull String, @Nullable Integer> map = new HashMap<@Nonnull String, @Nullable Integer>();
                                    List<String> list2 = new ArrayList<>(); // This should use diamond operator
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/919")
    @Test
    void newClassArgBeyondVarargsParameter() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(javaVersion(17))),
                //language=java
                java(
                        """
                                class SqlParameterValue {
                                    SqlParameterValue(int sqlType, int scale, Object value) {}
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Template {
                                    int update(String sql, Object... args) {
                                        return 0;
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Test {
                                    void test(Template template, String sql) {
                                        int rows = template.update(sql, 4, new SqlParameterValue(2, 2, 1.4142f));
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1012")
    @Test
    void doNotChangeRecursivelyBoundTypeParameterWithNestedDiamondArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Wrapper<T> {
                                    Wrapper(Object target, String key) {}
                                }

                                class Container<T extends Number & Comparable<T>> {
                                    Container(String id, Wrapper<T> wrapper) {}
                                }

                                class Test {
                                    void test() {
                                        Container<Integer> panel = new Container<Integer>("id", new Wrapper<>(null, "key"));
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1012")
    @Test
    void doNotChangeRecursivelyBoundTypeParameterWithGenericMethodArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Wrapper<T> {
                                    Wrapper(Object target, String key) {}
                                }

                                class Container<T extends Comparable<T>> {
                                    Container(String id, Wrapper<T> wrapper) {}
                                }

                                class Test {
                                    static <X> Wrapper<X> wrapper() {
                                        return null;
                                    }

                                    void test() {
                                        Container<Integer> panel = new Container<Integer>("id", wrapper());
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1012")
    @Test
    void nestedDiamondArgumentWithoutRecursiveBound() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Wrapper<T> {
                                    Wrapper(Object target, String key) {}
                                }

                                class Container<T> {
                                    Container(String id, Wrapper<T> wrapper) {}
                                }

                                class Test {
                                    void test() {
                                        Container<Integer> panel = new Container<Integer>("id", new Wrapper<>(null, "key"));
                                    }
                                }
                                """,
                        """
                                class Wrapper<T> {
                                    Wrapper(Object target, String key) {}
                                }

                                class Container<T> {
                                    Container(String id, Wrapper<T> wrapper) {}
                                }

                                class Test {
                                    void test() {
                                        Container<Integer> panel = new Container<>("id", new Wrapper<>(null, "key"));
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1012")
    @Test
    void doNotChangeEnumMapWithNestedDiamondArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.*;

                                enum Day { MONDAY }

                                class Test {
                                    void test() {
                                        EnumMap<Day, String> map = new EnumMap<Day, String>(new HashMap<>());
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1012")
    @Test
    void enumMapWithNonGenericMethodArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.*;

                                enum Day { MONDAY }

                                class Test {
                                    static Map<Day, String> source() {
                                        return null;
                                    }

                                    void test() {
                                        EnumMap<Day, String> map = new EnumMap<Day, String>(source());
                                    }
                                }
                                """,
                        """
                                import java.util.*;

                                enum Day { MONDAY }

                                class Test {
                                    static Map<Day, String> source() {
                                        return null;
                                    }

                                    void test() {
                                        EnumMap<Day, String> map = new EnumMap<>(source());
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void anonymousClassArgBeyondVarargsParameterWithoutVarargsFlag() {
        rewriteRun(
                spec -> spec.allSources(s -> s.markers(javaVersion(17))),
                //language=java
                java(
                        """
                                import java.lang.reflect.Method;
                                import java.util.function.Supplier;

                                class Test {
                                    void test(Method m, Object target) throws Exception {
                                        m.invoke(target, "arg", new Supplier<Object>() {
                                            @Override
                                            public Object get() {
                                                return null;
                                            }
                                        });
                                    }
                                }
                                """
                )
        );
    }
}
