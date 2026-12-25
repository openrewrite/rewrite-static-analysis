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
import org.junitpioneer.jupiter.ExpectedToFail;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Issue;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.staticanalysis.table.AnonymousFunctionalInterfaceImplementations;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.javascript.Assertions.javascript;

@SuppressWarnings({"Convert2Lambda", "Anonymous2MethodRef", "WriteOnlyObject", "Convert2Diamond", "Convert2MethodRef", "ResultOfMethodCallIgnored", "StatementWithEmptyBody", "ConstantValue", "NonFinalFieldInEnum", "LoopConditionNotUpdatedInsideLoop"})
class UseLambdaForFunctionalInterfaceTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UseLambdaForFunctionalInterface());
    }

    @DocumentExample
    @Test
    void useLambda() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;
                                class Test {
                                    Function<Integer, Integer> f = new Function<Integer, Integer>() {
                                        @Override
                                        public Integer apply(Integer n) {
                                            return n + 1;
                                        }
                                    };
                                }
                                """,
                        """
                                import java.util.function.Function;
                                class Test {
                                    Function<Integer, Integer> f = n -> n + 1;
                                }
                                """
                )
        );
    }

    @Test
    void removeOnlyTheImportsOfTheReplacedClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.Map;
                                import java.util.function.Function;

                                class Test {
                                    Integer lengthOf(Map<String, Integer> lengths, String key) {
                                        return lengths.computeIfAbsent(key, new Function<String, Integer>() {
                                            @Override
                                            public Integer apply(String s) {
                                                return s.length();
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.Map;

                                class Test {
                                    Integer lengthOf(Map<String, Integer> lengths, String key) {
                                        return lengths.computeIfAbsent(key, s -> s.length());
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/10")
    @SuppressWarnings("removal")
    @Test
    void castingAmbiguity() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.security.AccessController;
                                import java.security.PrivilegedAction;
                                import java.security.PrivilegedExceptionAction;

                                class Test {
                                    void test() throws java.security.PrivilegedActionException {
                                        AccessController.doPrivileged(new PrivilegedAction<Integer>() {
                                            @Override public Integer run() {
                                                return 0;
                                            }
                                        });
                                        AccessController.doPrivileged(new PrivilegedExceptionAction<Integer>() {
                                            @Override public Integer run() throws Exception {
                                                throw new Exception("i feel privileged to throw a checked exception");
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                import java.security.AccessController;
                                import java.security.PrivilegedAction;
                                import java.security.PrivilegedExceptionAction;

                                class Test {
                                    void test() throws java.security.PrivilegedActionException {
                                        AccessController.doPrivileged((PrivilegedAction<Integer>) () -> 0);
                                        AccessController.doPrivileged((PrivilegedExceptionAction<Integer>) () -> {
                                            throw new Exception("i feel privileged to throw a checked exception");
                                        });
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void varargsArgumentAfterFixedArguments() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    interface I { int run(); }
                                    static void of(Object... args) {}
                                    void test(Object first) {
                                        of(first, new I() {
                                            @Override public int run() {
                                                return 0;
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                class Test {
                                    interface I { int run(); }
                                    static void of(Object... args) {}
                                    void test(Object first) {
                                        of(first, (I) () -> 0);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void functionalInterfaceVarargsNeedsNoCast() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    interface I { int run(); }
                                    static void of(I... args) {}
                                    void test() {
                                        of(new I() {
                                            @Override public int run() {
                                                return 0;
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                class Test {
                                    interface I { int run(); }
                                    static void of(I... args) {}
                                    void test() {
                                        of(() -> 0);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/194")
    @SuppressWarnings("ConstantConditions")
    @Test
    void gson() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "gson-2")),
                //language=java
                java(
                        """
                                import com.google.gson.JsonSerializationContext;
                                import com.google.gson.GsonBuilder;
                                import com.google.gson.JsonElement;
                                import com.google.gson.JsonPrimitive;
                                import com.google.gson.JsonSerializer;
                                import java.time.LocalDateTime;
                                import java.lang.reflect.Type;

                                class Test {
                                    void test() {
                                        new GsonBuilder().registerTypeAdapter(LocalDateTime.class, new JsonSerializer<LocalDateTime>() {
                                            @Override
                                            public JsonElement serialize(LocalDateTime object, Type type, JsonSerializationContext context) {
                                                return new JsonPrimitive(object.format(null));
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                import com.google.gson.GsonBuilder;
                                import com.google.gson.JsonPrimitive;
                                import com.google.gson.JsonSerializer;
                                import java.time.LocalDateTime;

                                class Test {
                                    void test() {
                                        new GsonBuilder().registerTypeAdapter(LocalDateTime.class, (JsonSerializer<LocalDateTime>) (object, type, context) -> new JsonPrimitive(object.format(null)));
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/892")
    @SuppressWarnings("removal")
    @Test
    void diamondOperatorInAnonymousClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.security.AccessController;
                                import java.security.PrivilegedAction;

                                class Test {
                                    void test() {
                                        AccessController.doPrivileged(new PrivilegedAction<>() {
                                            @Override public Integer run() {
                                                return 0;
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                import java.security.AccessController;
                                import java.security.PrivilegedAction;

                                class Test {
                                    void test() {
                                        AccessController.doPrivileged((PrivilegedAction<Object>) () -> 0);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/892")
    @Test
    void diamondOperatorWithMultipleTypeParameters() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    interface A<T, R> { R run(T t); }
                                    interface B<T, R> { R run(T t); }
                                    static <T, R> R x(A<T, R> a, T arg) { return a.run(arg); }
                                    static <T, R> R x(B<T, R> b, T arg) { return b.run(arg); }
                                    void test() {
                                        x(new A<>() {
                                            @Override public String run(Integer t) {
                                                return t.toString();
                                            }
                                        }, 1);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    interface A<T, R> { R run(T t); }
                                    interface B<T, R> { R run(T t); }
                                    static <T, R> R x(A<T, R> a, T arg) { return a.run(arg); }
                                    static <T, R> R x(B<T, R> b, T arg) { return b.run(arg); }
                                    void test() {
                                        x((A<Integer, Object>) t -> t.toString(), 1);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/895")
    @Test
    void varLocalVariableReplacedWithInterfaceType() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    interface Action {
                                        String run(String input);
                                    }

                                    void execute() {
                                        final var action = new Action() {
                                            @Override
                                            public String run(String input) {
                                                return input.toUpperCase();
                                            }
                                        };
                                        action.run("hello");
                                    }
                                }
                                """,
                        """
                                class Test {
                                    interface Action {
                                        String run(String input);
                                    }

                                    void execute() {
                                        final Action action = input -> input.toUpperCase();
                                        action.run("hello");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/895")
    @Test
    void varLocalVariableWithDiamondReplacedWithResolvedType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;

                                class Test {
                                    void execute() {
                                        var f = new Function<String, Integer>() {
                                            @Override
                                            public Integer apply(String s) {
                                                return s.length();
                                            }
                                        };
                                        f.apply("hello");
                                    }
                                }
                                """,
                        """
                                import java.util.function.Function;

                                class Test {
                                    void execute() {
                                        Function<String, Integer> f = s -> s.length();
                                        f.apply("hello");
                                    }
                                }
                                """
                )
        );
    }

    @SuppressWarnings({"Convert2Lambda", "TrivialFunctionalExpressionUsage"})
    @Test
    void usedAsStatementWithNonInferrableType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Consumer;
                                class Test {
                                    public void test(int n) {
                                        new Consumer<Integer>() {
                                            public void accept(Integer n2) {
                                            }
                                        }.accept(n);
                                    }
                                }
                                """
                )
        );
    }

    @ExpectedToFail("Any `this` blocks the conversion, even a qualified `Test.this` that means the same inside a lambda")
    @Test
    void useLambdaThenSimplifyFurther() {
        rewriteRun(
                spec -> spec.recipes(
                        new UseLambdaForFunctionalInterface(),
                        new ReplaceLambdaWithMethodReference()
                ),
                //language=java
                java(
                        """
                                class Test {
                                    Runnable r = new Runnable() {
                                        @Override
                                        public void run() {
                                            Test.this.execute();
                                        }
                                    };

                                    void execute() {}
                                }
                                """,
                        """
                                class Test {
                                    Runnable r = Test.this::execute;

                                    void execute() {}
                                }
                                """
                )
        );
    }

    @Test
    void useLambdaNoParameters() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    Supplier<Integer> s = new Supplier<Integer>() {
                                        @Override
                                        public Integer get() {
                                            return 1;
                                        }
                                    };
                                }
                                """,
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    Supplier<Integer> s = () -> 1;
                                }
                                """
                )
        );
    }

    @SuppressWarnings("UnusedAssignment")
    @Test
    void emptyLambda() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Consumer;

                                class Test {
                                    void foo() {
                                        Consumer<Integer> s;
                                        s = new Consumer<Integer>() {
                                            @Override
                                            public void accept(Integer i) {
                                            }
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.function.Consumer;

                                class Test {
                                    void foo() {
                                        Consumer<Integer> s;
                                        s = i -> {
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1828")
    @Test
    void nestedLambdaInMethodArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Consumer;

                                class Test {
                                    void bar(Consumer<Integer> c) {
                                    }
                                    void foo() {
                                        bar(new Consumer<Integer>() {
                                            @Override
                                            public void accept(Integer i) {
                                                bar(new Consumer<Integer>() {
                                                    @Override
                                                    public void accept(Integer i2) {
                                                    }
                                                });
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                import java.util.function.Consumer;

                                class Test {
                                    void bar(Consumer<Integer> c) {
                                    }
                                    void foo() {
                                        bar(i ->
                                                bar(i2 -> {
                                                }));
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void dontUseLambdaWhenThis() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;
                                class Test {
                                    int n;
                                    Function<Integer, Integer> f = new Function<Integer, Integer>() {
                                        @Override
                                        public Integer apply(Integer n) {
                                            return this.hashCode();
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dontUseLambdaWhenUsingAMemberOfTheAnonymousClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Predicate;
                                import java.util.function.Supplier;

                                interface Check {
                                    int LIMIT = 3;
                                    boolean ok(int i);
                                }
                                class Test {
                                    int n;
                                    void run() {
                                    }
                                    Supplier<Integer> inheritedFromObject = new Supplier<Integer>() {
                                        @Override
                                        public Integer get() {
                                            return hashCode();
                                        }
                                    };
                                    Supplier<Class<?>> itsOwnClass = new Supplier<Class<?>>() {
                                        @Override
                                        public Class<?> get() {
                                            return getClass();
                                        }
                                    };
                                    Runnable itsOwnMethod = new Runnable() {
                                        @Override
                                        public void run() {
                                            if (n++ < 3) {
                                                run();
                                            }
                                        }
                                    };
                                    Predicate<String> defaultMethod = new Predicate<String>() {
                                        @Override
                                        public boolean test(String s) {
                                            return s.isEmpty() || negate() == null;
                                        }
                                    };
                                    Check constant = new Check() {
                                        @Override
                                        public boolean ok(int i) {
                                            return i < LIMIT;
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dontUseLambdaWhenSuper() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    Supplier<String> s = new Supplier<String>() {
                                        @Override
                                        public String get() {
                                            return super.toString();
                                        }
                                    };
                                    Supplier<Class<?>> c = new Supplier<Class<?>>() {
                                        @Override
                                        public Class<?> get() {
                                            return super.getClass();
                                        }
                                    };
                                    Supplier<Supplier<Class<?>>> r = new Supplier<Supplier<Class<?>>>() {
                                        @Override
                                        public Supplier<Class<?>> get() {
                                            return super::getClass;
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dontUseLambdaWhenImplicitGetClassIsNested() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    Supplier<String> supplier(boolean b) {
                                        return new Supplier<String>() {
                                            @Override
                                            public String get() {
                                                Supplier<Class<?>> nested = () -> getClass();
                                                return b ? String.valueOf(nested.get()) : "";
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void dontUseLambdaWhenEnclosingExpressionOfQualifiedNewCallsGetClass() {
        // The qualified `new`'s enclosing expression is evaluated in the outer anonymous class's scope
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    class Inner {
                                    }

                                    Test tag(Class<?> c) {
                                        return this;
                                    }

                                    Supplier<Object> supplier() {
                                        return new Supplier<Object>() {
                                            @Override
                                            public Object get() {
                                                return tag(getClass()).new Inner() {
                                                };
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void dontUseLambdaWhenGetClassCannotBeAttributed() {
        // Without a method type the receiver cannot be proven, so the site is left alone
        rewriteRun(
                spec -> spec.typeValidationOptions(TypeValidation.none()),
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    Supplier<String> s = new Supplier<String>() {
                                        @Override
                                        public String get() {
                                            return getClass(unknown);
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void useLambdaWhenGetClassIsCalledOnAnotherObject() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;

                                class Test {
                                    Function<Object, Class<?>> f = new Function<Object, Class<?>>() {
                                        @Override
                                        public Class<?> apply(Object o) {
                                            return o.getClass();
                                        }
                                    };
                                }
                                """,
                        """
                                import java.util.function.Function;

                                class Test {
                                    Function<Object, Class<?>> f = o -> o.getClass();
                                }
                                """
                )
        );
    }

    @Test
    void useLambdaWhenOnlyANestedAnonymousClassCallsGetClass() {
        // The nested anonymous class keeps its own `this` either way
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    Supplier<Supplier<Class<?>>> supplier() {
                                        return new Supplier<Supplier<Class<?>>>() {
                                            @Override
                                            public Supplier<Class<?>> get() {
                                                return new Supplier<Class<?>>() {
                                                    @Override
                                                    public Class<?> get() {
                                                        return getClass();
                                                    }
                                                };
                                            }
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    Supplier<Supplier<Class<?>>> supplier() {
                                        return () -> new Supplier<Class<?>>() {
                                            @Override
                                            public Class<?> get() {
                                                return getClass();
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void useLambdaWhenCallingAMethodOfTheEnclosingClass() {
        // A call resolving to the enclosing class keeps its receiver in a lambda
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    String name() {
                                        return "x";
                                    }

                                    Supplier<String> supplier() {
                                        return new Supplier<String>() {
                                            @Override
                                            public String get() {
                                                return name();
                                            }
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.function.Supplier;

                                class Test {
                                    String name() {
                                        return "x";
                                    }

                                    Supplier<String> supplier() {
                                        return () -> name();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void dontUseLambdaWhenAFieldInitializerReadsItsOwnField() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int n;
                                    Runnable r = new Runnable() {
                                        @Override
                                        public void run() {
                                            if (n++ < 3) {
                                                r.run();
                                            }
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dontUseLambdaWhenAFieldInitializerReadsItsOwnFieldFromAnArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int n;
                                    Thread t = new Thread(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (n++ < 3) {
                                                t.run();
                                            }
                                        }
                                    });
                                }
                                """
                )
        );
    }

    @SuppressWarnings("UnnecessaryLocalVariable")
    @Test
    void dontUseLambdaWhenShadowsLocalVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    void test() {
                                        int n = 1;
                                        Supplier<Integer> f = new Supplier<Integer>() {
                                            @Override
                                            public Integer get() {
                                                int n = 0;
                                                return n;
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @SuppressWarnings("UnnecessaryLocalVariable")
    @Test
    void useLambdaWhenALocalShadowsAField() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    int n = 1;
                                    void test() {
                                        Supplier<Integer> f = new Supplier<Integer>() {
                                            @Override
                                            public Integer get() {
                                                int n = 0;
                                                return n;
                                            }
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    int n = 1;
                                    void test() {
                                        Supplier<Integer> f = () -> {
                                            int n = 0;
                                            return n;
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1915")
    @SuppressWarnings("UnnecessaryLocalVariable")
    @Test
    void dontUseLambdaWhenShadowsMethodDeclarationParam() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    void test(int n) {
                                        Supplier<Integer> f = new Supplier<Integer>() {
                                            @Override
                                            public Integer get() {
                                                int n = 0;
                                                return n;
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void finalParameters() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;
                                class Test {
                                    Function<Integer, Integer> f = new Function<Integer, Integer>() {
                                        @Override
                                        public Integer apply(final Integer n) {
                                            return n + 1;
                                        }
                                    };
                                }
                                """,
                        """
                                import java.util.function.Function;
                                class Test {
                                    Function<Integer, Integer> f = n -> n + 1;
                                }
                                """
                )
        );
    }

    @Test
    void useLambdaThenRemoveUnusedImports() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashMap;
                                import java.util.function.Function;

                                public class Temp {
                                    public static void foo(){
                                        new HashMap<Integer, String>().computeIfAbsent(3, new Function<Integer, String>() {
                                            @Override
                                            public String apply(Integer integer) {
                                                return String.valueOf(integer + 1);
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                import java.util.HashMap;

                                public class Temp {
                                    public static void foo(){
                                        new HashMap<Integer, String>().computeIfAbsent(3, integer -> String.valueOf(integer + 1));
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void noReplaceOnReferenceToUninitializedFinalField() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                public class Temp {
                                    final Supplier<Integer> supplier;
                                    final Supplier<Integer> supplier1 = new Supplier<>() {
                                        @Override
                                        public Integer get() {
                                            return supplier.get();
                                        }
                                    };
                                    public Temp() {
                                        supplier = null;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceOnReferenceToUninitializedNonFinalField() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                public class Temp {
                                    Supplier<Integer> supplier;
                                    final Supplier<Integer> supplier1 = new Supplier<>() {
                                        @Override
                                        public Integer get() {
                                            return supplier.get();
                                        }
                                    };
                                    public Temp() {
                                        supplier = null;
                                    }
                                }
                                """,
                        """
                                import java.util.function.Supplier;

                                public class Temp {
                                    Supplier<Integer> supplier;
                                    final Supplier<Integer> supplier1 = () -> supplier.get();
                                    public Temp() {
                                        supplier = null;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void arrayTypes() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Temp {
                                    final TrustStrategy strategy = new TrustStrategy() {
                                        @Override
                                        public boolean isTrusted(Integer[] var1, String var2) {
                                            return true;
                                        }
                                    };
                                    public interface TrustStrategy {
                                        boolean isTrusted(Integer[] var1, String var2);
                                    }
                                }
                                """,
                        """
                                class Temp {
                                    final TrustStrategy strategy = (var1, var2) -> true;
                                    public interface TrustStrategy {
                                        boolean isTrusted(Integer[] var1, String var2);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void noChangeIfHasShallowVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void run(Runnable task) {}

                                    void method() {
                                        String name = "foo";
                                        for (int i = 0 ; i < 10; i ++) {
                                            run(new Runnable() {
                                                @Override
                                                public void run() {
                                                    String name = "bar";
                                                }
                                            });
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void outOfNameScopesShallowVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void run(Runnable task) {}

                                    void method() {
                                        {
                                            String name = "foo";
                                        }
                                        for (int i = 0 ; i < 10; i ++) {
                                            run(new Runnable() {
                                                @Override
                                                public void run() {
                                                    String name = "bar";
                                                }
                                            });
                                        }
                                    }
                                }
                                """,
                        """
                                class A {
                                    void run(Runnable task) {}

                                    void method() {
                                        {
                                            String name = "foo";
                                        }
                                        for (int i = 0 ; i < 10; i ++) {
                                            run(() -> {
                                                String name = "bar";
                                            });
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void noChangeIfHasShallowVariableForAndWhileLoop() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void run(Runnable task) {}

                                    void method() {
                                        for (int i = 0 ; i < 10; i ++) {
                                            run(new Runnable() {
                                                @Override
                                                public void run() {
                                                    for (int i = 0 ; i < 10; i ++) {
                                                    }
                                                }
                                            });
                                        }

                                        int j = 0;
                                        while (j < 20) {
                                            run(new Runnable() {
                                                @Override
                                                public void run() {
                                                    for (int j = 0 ; j < 20; j ++) {
                                                    }
                                                }
                                            });
                                        }
                                    }
                                }
                                """
                )
        );
    }

    // Anonymous class passed to a generic constructor needs a cast on the lambda to keep type inference working
    @Test
    void lambdaWithComplexTypeInference() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.LinkedHashMap;
                                import java.util.Map;
                                import java.util.function.Supplier;
                                import java.util.stream.Collectors;

                                class Test {
                                    void method() {
                                        Object o = new MapDropdownChoice<String, Integer>(
                                              new Supplier<Map<String, Integer>>() {
                                                  @Override
                                                  public Map<String, Integer> get() {
                                                      Map<String, Integer> choices = Map.of("id1", 1);
                                                      return choices.entrySet().stream()
                                                          .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (e1, e2) -> e1, LinkedHashMap::new));
                                                  }
                                              });
                                        Object o2 = new MapDropdownChoice<String, Integer>(
                                              new Supplier<Map<String, Integer>>() {
                                                  @Override
                                                  public Map<String, Integer> get() {
                                                      Map<String, Integer> choices = Map.of("id1", 2);
                                                      return choices.entrySet().stream()
                                                          .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
                                                  }
                                              });
                                    }
                                }

                                class MapDropdownChoice<K, V> {
                                    public MapDropdownChoice(Supplier<? extends Map<K, ? extends V>> choiceMap) {
                                    }
                                }
                                """,
                        """
                                import java.util.LinkedHashMap;
                                import java.util.Map;
                                import java.util.function.Supplier;
                                import java.util.stream.Collectors;

                                class Test {
                                    void method() {
                                        Object o = new MapDropdownChoice<String, Integer>(
                                                (Supplier<Map<String, Integer>>) () -> {
                                                    Map<String, Integer> choices = Map.of("id1", 1);
                                                    return choices.entrySet().stream()
                                                            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (e1, e2) -> e1, LinkedHashMap::new));
                                                });
                                        Object o2 = new MapDropdownChoice<String, Integer>(
                                                (Supplier<Map<String, Integer>>) () -> {
                                                    Map<String, Integer> choices = Map.of("id1", 2);
                                                    return choices.entrySet().stream()
                                                            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
                                                });
                                    }
                                }

                                class MapDropdownChoice<K, V> {
                                    public MapDropdownChoice(Supplier<? extends Map<K, ? extends V>> choiceMap) {
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/309")
    @Test
    void dontUseLambdaForMethodWithTypeParameter() {
        //language=java
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(
                        """
                                package com.helloworld;

                                import java.util.List;

                                public interface I {
                                  <T> List<T> call();
                                }
                                """
                )),
                java(
                        // can't transform to lambda because of the type argument of I#call()
                        """
                                package com.helloworld;

                                import java.util.List;

                                class Hello {
                                  public void hello() {
                                    final I i = new I() {
                                      @Override
                                      public <T> List<T> call() {
                                        return null;
                                      }
                                    };
                                    final List<String> list = i.call();
                                  }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/413")
    @Test
    void dontUseLambdaWhenEnumAccessesStaticFieldFromConstructor() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.time.LocalDate;
                                import java.time.format.DateTimeFormatter;
                                enum Test {
                                    A, B;

                                    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

                                    Test() {
                                        Runnable r = new Runnable() {
                                            @Override
                                            public void run() {
                                                DATE_FORMAT.format(LocalDate.now());
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/413")
    @Test
    void dontUseLambdaWhenEnumAccessesStaticFieldFromFromMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.time.LocalDate;
                                import java.time.format.DateTimeFormatter;
                                enum Test {
                                    A, B;

                                    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

                                    void test() {
                                        Runnable r = new Runnable() {
                                            @Override
                                            public void run() {
                                                DATE_FORMAT.format(LocalDate.now());
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/20")
    @Test
    void anonymousClassInsideParameterizedMethodCall() {
        // given / when / then
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                import java.util.concurrent.atomic.AtomicInteger;

                                class TypeLiteral<T> {
                                }

                                class Binder {
                                    <T> Binding<T> bind(TypeLiteral<T> typeLiteral) {
                                        return new Binding<>();
                                    }
                                }

                                class Binding<T> {
                                    void toInstance(T instance) {
                                    }
                                }

                                class Test {
                                    void test(Binder binder) {
                                        final AtomicInteger suffix = new AtomicInteger();
                                        binder.bind(new TypeLiteral<Supplier<String>>() {
                                        }).toInstance(new Supplier<String>() {
                                            @Override
                                            public String get() {
                                                return suffix.getAndIncrement() + "";
                                            }
                                        });
                                    }
                                }
                                """,
                        """
                                import java.util.function.Supplier;
                                import java.util.concurrent.atomic.AtomicInteger;

                                class TypeLiteral<T> {
                                }

                                class Binder {
                                    <T> Binding<T> bind(TypeLiteral<T> typeLiteral) {
                                        return new Binding<>();
                                    }
                                }

                                class Binding<T> {
                                    void toInstance(T instance) {
                                    }
                                }

                                class Test {
                                    void test(Binder binder) {
                                        final AtomicInteger suffix = new AtomicInteger();
                                        binder.bind(new TypeLiteral<Supplier<String>>() {
                                        }).toInstance(() -> suffix.getAndIncrement() + "");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/961")
    @Test
    void dontUseLambdaWhenOverridingDefaultMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                interface BusinessRule {
                                    default List<String> getConfigurationTexts() {
                                        return List.of();
                                    }
                                }

                                class Test {
                                    BusinessRule rule = new BusinessRule() {
                                        @Override
                                        public List<String> getConfigurationTexts() {
                                            return List.of("zero", "one", "two");
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/961")
    @Test
    void dontUseLambdaWhenOverridingDefaultMethodOfFunctionalInterface() {
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getFunctionalInterface()).isEqualTo("BusinessRule");
                    assertThat(rows.getFirst().isConvertible()).isFalse();
                    assertThat(rows.getFirst().getReason())
                            .isEqualTo("overrides a `default` method rather than the abstract method");
                }),
                //language=java
                java(
                        """
                                import java.util.List;

                                interface BusinessRule {
                                    void apply();

                                    default List<String> getConfigurationTexts() {
                                        return List.of();
                                    }
                                }

                                class Test {
                                    BusinessRule rule = new BusinessRule() {
                                        @Override
                                        public List<String> getConfigurationTexts() {
                                            return List.of("zero", "one", "two");
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dataTableRecordsConvertibleSite() {
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    AnonymousFunctionalInterfaceImplementations.Row row = rows.getFirst();
                    assertThat(row.getSourcePath()).isEqualTo("Test.java");
                    assertThat(row.getEnclosingClass()).isEqualTo("Test");
                    assertThat(row.getFunctionalInterface()).isEqualTo("java.util.function.Function");
                    assertThat(row.getMethod()).isEqualTo("apply");
                    assertThat(row.isConvertible()).isTrue();
                    assertThat(row.getReason()).isEmpty();
                }),
                //language=java
                java(
                        """
                                import java.util.function.Function;
                                class Test {
                                    Function<Integer, Integer> f = new Function<Integer, Integer>() {
                                        @Override
                                        public Integer apply(Integer n) {
                                            return n + 1;
                                        }
                                    };
                                }
                                """,
                        """
                                import java.util.function.Function;
                                class Test {
                                    Function<Integer, Integer> f = n -> n + 1;
                                }
                                """
                )
        );
    }

    @Test
    void dataTableRecordsSiteThatCannotBeConverted() {
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    AnonymousFunctionalInterfaceImplementations.Row row = rows.getFirst();
                    assertThat(row.getFunctionalInterface()).isEqualTo("java.util.function.Function");
                    assertThat(row.isConvertible()).isFalse();
                    assertThat(row.getReason()).isEqualTo("references `this`");
                }),
                //language=java
                java(
                        """
                                import java.util.function.Function;
                                class Test {
                                    int n;
                                    Function<Integer, Integer> f = new Function<Integer, Integer>() {
                                        @Override
                                        public Integer apply(Integer n) {
                                            return this.hashCode();
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dataTableRecordsAnonymousClassDeclaringMoreThanTheInterfaceMethod() {
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().isConvertible()).isFalse();
                    assertThat(rows.getFirst().getReason()).isEqualTo("declares more than the interface method");
                }),
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    Supplier<Integer> s = new Supplier<Integer>() {
                                        private int calls;

                                        @Override
                                        public Integer get() {
                                            return ++calls;
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dataTableRecordsUseOfAMemberOfTheAnonymousClass() {
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().isConvertible()).isFalse();
                    assertThat(rows.getFirst().getReason()).isEqualTo("uses a member of the anonymous class");
                }),
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                class Test {
                                    Supplier<Class<?>> s = new Supplier<Class<?>>() {
                                        @Override
                                        public Class<?> get() {
                                            return getClass();
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dataTableRecordsSiteInsideEnum() {
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().isConvertible()).isFalse();
                    assertThat(rows.getFirst().getReason()).isEqualTo("declared inside an enum");
                }),
                //language=java
                java(
                        """
                                import java.util.function.Supplier;
                                enum Test {
                                    INSTANCE;

                                    Supplier<String> s = new Supplier<String>() {
                                        @Override
                                        public String get() {
                                            return "";
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dataTableDoesNotDuplicateUnconvertedSitesWhenTheFileChanges() {
        // `Repeat` re-visits the site it left alone on every cycle, so a row emitted inline would
        // appear once per cycle rather than once per site.
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(2);
                    assertThat(rows).extracting("convertible").containsExactly(true, false);
                }),
                //language=java
                java(
                        """
                                import java.util.function.Function;
                                import java.util.function.Supplier;
                                class Test {
                                    int n;
                                    Function<Integer, Integer> converted = new Function<Integer, Integer>() {
                                        @Override
                                        public Integer apply(Integer i) {
                                            return i + 1;
                                        }
                                    };
                                    Supplier<Integer> untouched = new Supplier<Integer>() {
                                        @Override
                                        public Integer get() {
                                            return this.hashCode();
                                        }
                                    };
                                }
                                """,
                        """
                                import java.util.function.Function;
                                import java.util.function.Supplier;
                                class Test {
                                    int n;
                                    Function<Integer, Integer> converted = i -> i + 1;
                                    Supplier<Integer> untouched = new Supplier<Integer>() {
                                        @Override
                                        public Integer get() {
                                            return this.hashCode();
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dataTableRecordsInterfaceThatAlsoRedeclaresAnObjectMethod() {
        // Comparator declares both `compare` and `equals`; only `compare` counts toward SAM-ness (JLS 9.8).
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getFunctionalInterface()).isEqualTo("java.util.Comparator");
                    assertThat(rows.getFirst().getMethod()).isEqualTo("compare");
                }),
                //language=java
                java(
                        """
                                import java.util.Comparator;
                                class Test {
                                    Comparator<String> c = new Comparator<String>() {
                                        @Override
                                        public int compare(String a, String b) {
                                            return 0;
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void dataTableRecordsInheritedSingleAbstractMethod() {
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getFunctionalInterface()).isEqualTo("Task");
                    assertThat(rows.getFirst().getMethod()).isEqualTo("run");
                }),
                //language=java
                java(
                        """
                                interface Task extends Runnable {
                                }
                                class Test {
                                    Task t = new Task() {
                                        @Override
                                        public void run() {
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void unresolvedSupertypeIsRecordedAsUnconvertible() {
        // Missing type attribution is why a type-aware search can go quiet, so the site is reported with
        // the gap as its reason rather than silently dropped.
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getFunctionalInterface()).isEqualTo("Matcher");
                    assertThat(rows.getFirst().getEnclosingClass()).isEqualTo("Test");
                    assertThat(rows.getFirst().getMethod()).isEmpty();
                    assertThat(rows.getFirst().isConvertible()).isFalse();
                    assertThat(rows.getFirst().getReason()).isEqualTo("the supertype has no type attribution");
                }).typeValidationOptions(TypeValidation.none()),
                //language=java
                java(
                        """
                                import com.nowhere.Matcher;
                                class Test {
                                    Object m = new Matcher() {
                                        @Override
                                        public boolean matches(Object o) {
                                            return true;
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void defaultMethodsDoNotCountTowardsAbstractMethods() {
        // Some type tables record `Abstract` on interface methods but omit `Default` from the others,
        // which made every interface carrying a default method look like it had several abstract ones.
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getFunctionalInterface()).isEqualTo("WithDefaults");
                    assertThat(rows.getFirst().getMethod()).isEqualTo("act");
                }),
                //language=java
                java(
                        """
                                interface WithDefaults {
                                    void act();
                                    default void before() {
                                    }
                                    default void after() {
                                    }
                                }
                                class Test {
                                    WithDefaults w = new WithDefaults() {
                                        @Override
                                        public void act() {
                                        }
                                    };
                                }
                                """,
                        """
                                interface WithDefaults {
                                    void act();
                                    default void before() {
                                    }
                                    default void after() {
                                    }
                                }
                                class Test {
                                    WithDefaults w = () -> {
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void markerInterfaceIsRecordedAsUnconvertible() {
        // An interface with no abstract methods is either a genuine marker or one whose methods never made
        // it into the LST; the two are indistinguishable here, so report what was observed.
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getFunctionalInterface()).isEqualTo("Marker");
                    assertThat(rows.getFirst().isConvertible()).isFalse();
                    assertThat(rows.getFirst().getReason())
                            .isEqualTo("the interface has no abstract methods recorded in its type attribution");
                }),
                //language=java
                java(
                        """
                                interface Marker {
                                }
                                class Test {
                                    Marker m = new Marker() {
                                        void helper() {
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void anonymousSubclassOfAbstractClassIsNotReported() {
        // Genuinely out of scope rather than undecidable, so it stays out of the inventory entirely.
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getFunctionalInterface()).isEqualTo("java.util.function.Supplier");
                }),
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                abstract class Base {
                                    abstract void run();
                                }
                                class Test {
                                    Base b = new Base() {
                                        @Override
                                        void run() {
                                        }
                                    };
                                    Supplier<Integer> s = new Supplier<Integer>() {
                                        @Override
                                        public Integer get() {
                                            return 1;
                                        }
                                    };
                                }
                                """,
                        """
                                import java.util.function.Supplier;

                                abstract class Base {
                                    abstract void run();
                                }
                                class Test {
                                    Base b = new Base() {
                                        @Override
                                        void run() {
                                        }
                                    };
                                    Supplier<Integer> s = () -> 1;
                                }
                                """
                )
        );
    }

    @Test
    void interfaceWithTwoAbstractMethodsIsNotReported() {
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().getFunctionalInterface()).isEqualTo("java.util.function.Supplier");
                }),
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                interface TwoMethods {
                                    void first();
                                    void second();
                                }
                                class Test {
                                    TwoMethods t = new TwoMethods() {
                                        @Override
                                        public void first() {
                                        }

                                        @Override
                                        public void second() {
                                        }
                                    };
                                    Supplier<Integer> s = new Supplier<Integer>() {
                                        @Override
                                        public Integer get() {
                                            return 1;
                                        }
                                    };
                                }
                                """,
                        """
                                import java.util.function.Supplier;

                                interface TwoMethods {
                                    void first();
                                    void second();
                                }
                                class Test {
                                    TwoMethods t = new TwoMethods() {
                                        @Override
                                        public void first() {
                                        }

                                        @Override
                                        public void second() {
                                        }
                                    };
                                    Supplier<Integer> s = () -> 1;
                                }
                                """
                )
        );
    }

    @Test
    void doNotUseLambdaForInterfaceWithOnlyDefaultMethods() {
        // An interface whose only method is `default` is not functional, so a lambda would not compile.
        rewriteRun(
                //language=java
                java(
                        """
                                interface OnlyDefault {
                                    default void act() {
                                    }
                                }
                                class Test {
                                    OnlyDefault o = new OnlyDefault() {
                                        @Override
                                        public void act() {
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void doNotUseLambdaWhenSubinterfaceDefaultsTheInheritedAbstractMethod() {
        // `NoOp` implements the inherited abstract method with a `default`, leaving it with no abstract
        // method at all — not a functional interface.
        rewriteRun(
                //language=java
                java(
                        """
                                interface Task {
                                    void act();
                                }
                                interface NoOp extends Task {
                                    @Override
                                    default void act() {
                                    }
                                }
                                class Test {
                                    NoOp o = new NoOp() {
                                        @Override
                                        public void act() {
                                        }
                                    };
                                }
                                """
                )
        );
    }

    @Test
    void doNotUseLambdaForAllDefaultInterfaceAttributedFromBytecode() {
        // Without a `Default` flag to go on, the sole default method has to be recognised as non-abstract
        // from the absence of `Abstract`; treating it as the SAM produced a lambda that did not compile.
        rewriteRun(
                spec -> spec.dataTable(AnonymousFunctionalInterfaceImplementations.Row.class, rows -> {
                    assertThat(rows).hasSize(1);
                    assertThat(rows.getFirst().isConvertible()).isFalse();
                    assertThat(rows.getFirst().getReason())
                            .isEqualTo("the interface has no abstract methods recorded in its type attribution");
                }),
                //language=java
                java(
                        """
                                interface OnlyDefault {
                                    default void act() {
                                    }
                                }
                                class Test {
                                    OnlyDefault o = new OnlyDefault() {
                                        @Override
                                        public void act() {
                                        }
                                    };
                                }
                                """,
                        spec -> spec.mapBeforeRecipe(UseLambdaForFunctionalInterfaceTest::asBytecodeAttribution)
                )
        );
    }

    @Test
    void useLambdaWhenAbstractMethodSitsAlongsideDefaultAttributedFromBytecode() {
        rewriteRun(
                //language=java
                java(
                        """
                                interface WithDefault {
                                    void act();
                                    default void before() {
                                    }
                                }
                                class Test {
                                    WithDefault w = new WithDefault() {
                                        @Override
                                        public void act() {
                                        }
                                    };
                                }
                                """,
                        """
                                interface WithDefault {
                                    void act();
                                    default void before() {
                                    }
                                }
                                class Test {
                                    WithDefault w = () -> {
                                    };
                                }
                                """,
                        spec -> spec.mapBeforeRecipe(UseLambdaForFunctionalInterfaceTest::asBytecodeAttribution)
                )
        );
    }

    @Test
    void lambdaParametersKeepOnlyTheirNames() {
        rewriteRun(
                //language=java
                java(
                        """
                                interface Joiner {
                                    String join(String first, int[] counts, String... rest);
                                }
                                class Test {
                                    Joiner j = new Joiner() {
                                        @Override
                                        public String join(@Deprecated final String first,
                                                           int counts[],
                                                           String... rest) {
                                            return first + counts.length + rest.length;
                                        }
                                    };
                                }
                                """,
                        """
                                interface Joiner {
                                    String join(String first, int[] counts, String... rest);
                                }
                                class Test {
                                    Joiner j = (first, counts, rest) -> first + counts.length + rest.length;
                                }
                                """
                )
        );
    }

    @Test
    void variablesInTheLambdaAreAttributedAsInAFreshParse() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Function;
                                class Test {
                                    // Declared first, so javac names this anonymous class Test$1 both before and after the ones below are converted
                                    Object o = new Object() {
                                        Function<String, Integer> inner = new Function<String, Integer>() {
                                            @Override
                                            public Integer apply(String a) {
                                                return a.length();
                                            }
                                        };
                                    };
                                    static Function<String, Integer> s = new Function<String, Integer>() {
                                        @Override
                                        public Integer apply(String b) {
                                            int n = b.length();
                                            return n;
                                        }
                                    };
                                    Function<String, Integer> f = new Function<String, Integer>() {
                                        @Override
                                        public Integer apply(String c) {
                                            return c.length();
                                        }
                                    };
                                    {
                                        Function<String, Integer> g = new Function<String, Integer>() {
                                            @Override
                                            public Integer apply(String d) {
                                                return d.length();
                                            }
                                        };
                                    }
                                    interface Constants {
                                        Function<String, Integer> K = new Function<String, Integer>() {
                                            @Override
                                            public Integer apply(String e) {
                                                return e.length();
                                            }
                                        };
                                    }
                                    void m() {
                                        Function<String, Function<String, Integer>> h = new Function<String, Function<String, Integer>>() {
                                            @Override
                                            public Function<String, Integer> apply(String x) {
                                                return y -> x.length() + y.length();
                                            }
                                        };
                                    }
                                }
                                """,
                        """
                                import java.util.function.Function;
                                class Test {
                                    // Declared first, so javac names this anonymous class Test$1 both before and after the ones below are converted
                                    Object o = new Object() {
                                        Function<String, Integer> inner = a -> a.length();
                                    };
                                    static Function<String, Integer> s = b -> {
                                        int n = b.length();
                                        return n;
                                    };
                                    Function<String, Integer> f = c -> c.length();
                                    {
                                        Function<String, Integer> g = d -> d.length();
                                    }
                                    interface Constants {
                                        Function<String, Integer> K = e -> e.length();
                                    }
                                    void m() {
                                        Function<String, Function<String, Integer>> h = x -> y -> x.length() + y.length();
                                    }
                                }
                                """,
                        spec -> spec.afterRecipe(cu -> assertThat(lambdaVariables(cu)).containsExactlyElementsOf(lambdaVariables(
                                (J.CompilationUnit) JavaParser.fromJavaVersion().build().parse(cu.printAll()).findFirst().orElseThrow())))
                )
        );
    }

    private static List<String> lambdaVariables(J.CompilationUnit cu) {
        return new JavaIsoVisitor<List<String>>() {
            @Override
            public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, List<String> variables) {
                if (getCursor().firstEnclosing(J.Lambda.class) != null) {
                    variables.add("declared " + variable.getVariableType());
                }
                return super.visitVariable(variable, variables);
            }

            @Override
            public J.Identifier visitIdentifier(J.Identifier identifier, List<String> variables) {
                if (identifier.getFieldType() != null && identifier.getFieldType().getOwner() instanceof JavaType.Method &&
                        getCursor().firstEnclosing(J.Lambda.class) != null) {
                    variables.add(identifier.getSimpleName() + ": " + identifier.getType() + " " + identifier.getFieldType());
                }
                return super.visitIdentifier(identifier, variables);
            }
        }.reduce(cu, new ArrayList<>());
    }

    @Nested
    class JavaScript {
        @Test
        void doNotCrashOnOptionalCatchBinding() {
            rewriteRun(
                    javascript(
                            """
                                    function load() {
                                      try {
                                        doWork();
                                      } catch {
                                        return null;
                                      }
                                    }
                                    """
                    )
            );
        }
    }

    /// Rewrite the type attribution the way a source derived from bytecode records it: `default` is not an
    /// access flag, so a default method arrives carrying neither [Flag#Default] nor [Flag#Abstract],
    /// where javac marks it with both.
    private static J.CompilationUnit asBytecodeAttribution(J.CompilationUnit cu) {
        return (J.CompilationUnit) new JavaIsoVisitor<Integer>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, Integer p) {
                JavaType.FullyQualified type = classDecl.getType();
                if (type != null) {
                    for (JavaType.Method method : type.getMethods()) {
                        if (method.hasFlags(Flag.Default)) {
                            var flags = EnumSet.copyOf(method.getFlags());
                            flags.removeAll(EnumSet.of(Flag.Default, Flag.Abstract));
                            // Mutated in place because every reference to the interface shares this instance.
                            method.unsafeSet(method.getName(), Flag.flagsToBitMap(flags),
                                    method.getDeclaringType(), method.getReturnType(),
                                    method.getParameterNames().toArray(new String[0]),
                                    method.getParameterTypes().toArray(new JavaType[0]),
                                    method.getThrownExceptions().toArray(new JavaType[0]),
                                    method.getAnnotations().toArray(new JavaType.FullyQualified[0]),
                                    method.getDefaultValue(),
                                    method.getDeclaredFormalTypeNames().toArray(new String[0]));
                        }
                    }
                }
                return super.visitClassDeclaration(classDecl, p);
            }
        }.visitNonNull(cu, 0);
    }

    @Test
    void keepAnonymousClassWhoseLocalHasAPatternVariablesName() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void m(Object o) {
                                        if (o instanceof String s) {
                                            Runnable r = new Runnable() {
                                                @Override
                                                public void run() {
                                                    String s = "x";
                                                    System.out.println(s);
                                                }
                                            };
                                        }
                                    }
                                }
                                """
                )
        );
    }
}
