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

import static org.openrewrite.java.Assertions.java;

class LambdaBlockToExpressionTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new LambdaBlockToExpression())
            .parser(JavaParser.fromJavaVersion().logCompilationWarningsAndErrors(true));
    }

    @DocumentExample
    @SuppressWarnings("CodeBlock2Expr")
    @Test
    void simplifyLambdaBlockToExpression() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.function.Function;
              class Test {
                  Function<Integer, Integer> f = n -> {
                      return n+1;
                  };
              }
              """,
            """
              import java.util.function.Function;
              class Test {
                  Function<Integer, Integer> f = n -> n+1;
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1")
    @Test
    void simplifyLambdaBlockToExpressionWithComments() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.function.Function;
              class Test {
                  Function<Integer, Integer> f = n -> {
                      // The buttonType will always be "cancel", even if we pressed one of the entry type buttons
                      return n + 1;
                  };
              }
              """,
            """
              import java.util.function.Function;
              class Test {
                  Function<Integer, Integer> f = n ->
                      // The buttonType will always be "cancel", even if we pressed one of the entry type buttons
                      n + 1;
              }
              """
          )
        );
    }

    @Test
    void simplifyLambdaNestedInArgumentOfAmbiguousMethod() {
        //language=java
        rewriteRun(
          java(
            """
              import java.util.function.Function;
              import java.util.function.Consumer;
              class A {
                  void aMethod(Consumer<Integer> consumer) {}
                  void aMethod(Function<Integer,String> function) {}
              }
              """
          ),
          java(
            """
              import java.util.Optional;
              class Test {
                  void doTest(A a) {
                      a.aMethod(value -> {
                          return Optional.of(value).map(v -> {
                              return v.toString();
                          }).get();
                      });
                  }
              }
              """,
            """
              import java.util.Optional;
              class Test {
                  void doTest(A a) {
                      a.aMethod(value -> {
                          return Optional.of(value).map(v -> v.toString()).get();
                      });
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyLambdaPassedToOverloadsTakingTheSameInterface() {
        //language=java
        rewriteRun(
          java(
            """
              import java.util.function.Consumer;
              class A {
                  void aMethod(Consumer<String> consumer, String... strings) {}
                  void aMethod(Consumer<String> consumer, Integer... integers) {}
              }
              """
          ),
          java(
            """
              class Test {
                  void doTest(A a) {
                      a.aMethod(s -> {
                          System.out.println(s);
                      }, "value");
                  }
              }
              """,
            """
              class Test {
                  void doTest(A a) {
                      a.aMethod(s ->
                          System.out.println(s), "value");
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyLambdaWhereOverloadTakesNoInterface() {
        //language=java
        rewriteRun(
          java(
            """
              import java.util.function.Consumer;
              class A {
                  void aMethod(String before, Consumer<String> consumer) {}
                  void aMethod(String before, String after) {}
              }
              """
          ),
          java(
            """
              class Test {
                  void doTest(A a) {
                      a.aMethod("before", s -> {
                          System.out.println(s);
                      });
                  }
              }
              """,
            """
              class Test {
                  void doTest(A a) {
                      a.aMethod("before", s ->
                          System.out.println(s));
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyLambdaWhereOverloadTakesInterfaceOfOtherArity() {
        //language=java
        rewriteRun(
          java(
            """
              import java.util.function.Consumer;
              class A {
                  void aMethod(Iterable<String>... iterables) {}
                  void aMethod(Consumer<String> consumer, Iterable<String>... iterables) {}
              }
              """
          ),
          java(
            """
              import java.util.List;
              class Test {
                  void doTest(A a, List<String> list) {
                      a.aMethod(s -> {
                          System.out.println(s);
                      }, list);
                  }
              }
              """,
            """
              import java.util.List;
              class Test {
                  void doTest(A a, List<String> list) {
                      a.aMethod(s ->
                          System.out.println(s), list);
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyLambdaWhereOverloadsBothReturnValue() {
        //language=java
        rewriteRun(
          java(
            """
              import java.util.function.Function;
              import java.util.function.UnaryOperator;
              class A {
                  void aMethod(Function<String, String> function) {}
                  void aMethod(UnaryOperator<String> operator) {}
              }
              """
          ),
          java(
            """
              class Test {
                  void doTest(A a) {
                      a.aMethod(s -> {
                          return s.trim();
                      });
                  }
              }
              """,
            """
              class Test {
                  void doTest(A a) {
                      a.aMethod(s -> s.trim());
                  }
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/236")
    @Test
    void simplifyLambdaBlockReturningVoidAsWell2() {
        //language=java
        rewriteRun(
          java(
            """
              public class Main {

                public void run() {
                  Runnable runHelloWorld = () -> {
                      System.out.println("Hello world!");
                  };
                  runHelloWorld.run();
                }
              }
              """,
            """
              public class Main {

                public void run() {
                  Runnable runHelloWorld = () ->
                      System.out.println("Hello world!");
                  runHelloWorld.run();
                }
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-testing-frameworks/pull/582")
    @Test
    void simplifyAssertThrows() {
        rewriteRun(
          spec-> spec.parser(JavaParser.fromJavaVersion().classpath("junit")),
          //language=java
          java(
            """
            import static org.junit.jupiter.api.Assertions.assertThrows;

            class Test {
                void test() {
                    assertThrows(IllegalArgumentException.class, () -> {
                        foo();
                    });
                }
                void foo() {
                    throw new IllegalArgumentException("boom");
                }
            }
            """,
            """
            import static org.junit.jupiter.api.Assertions.assertThrows;

            class Test {
                void test() {
                    assertThrows(IllegalArgumentException.class, () ->
                        foo());
                }
                void foo() {
                    throw new IllegalArgumentException("boom");
                }
            }
            """
          )
        );
    }

    @Test
    void keepLambdaBlockWhenStaticImportsHaveCompetingOverloads() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "consumer"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return action.apply("value"); }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              public class LambdaStaticImportsProbe {
                  public static void main(String[] args) {
                      System.out.println(choose(value -> {
                          return value.trim();
                      }));
                  }
              }
              """
          )
        );
    }

    @Test
    void keepLambdaBlockWhenWildcardImportsCompete() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.*;
              import static p.B.*;
              class Test {
                  String call() {
                      return choose(value -> {
                          return value.trim();
                      });
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyWhenExplicitImportHidesWildcardOverload() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.*;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          return value.trim();
                      });
                  }
              }
              """,
            """
              import static p.A.*;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> value.trim());
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyWhenMemberMethodHidesStaticImports() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  static String choose(java.util.function.Function<String, String> action) { return "member"; }
                  String call() {
                      return choose(value -> {
                          return value.trim();
                      });
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  static String choose(java.util.function.Function<String, String> action) { return "member"; }
                  String call() {
                      return choose(value -> value.trim());
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyWhenOtherArgumentExcludesImportedOverload() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action, String text) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action, int number) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          value.trim();
                      }, "text");
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value ->
                          value.trim(), "text");
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyVoidCallWithStaticImports() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          System.out.println(value);
                      });
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value ->
                          System.out.println(value));
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyNonStatementReturnWithStaticImports() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, Integer> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          return value.length() + 1;
                      });
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> value.length() + 1);
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyWhenImportedFunctionalParametersDiffer() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<Integer> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          return value.trim();
                      });
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> value.trim());
                  }
              }
              """
          )
        );
    }

    @Test
    void keepValueStatementsWhenImportedOverloadsCompete() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, Object> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  static int count;
                  void test() {
                      choose(value -> {
                          return new String(value);
                      });
                      choose(value -> {
                          return ++count;
                      });
                      choose(value -> {
                          return count += 1;
                      });
                      choose(value -> {
                          return count = 2;
                      });
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyNonStatementUnaryReturnWithImports() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, Integer> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          return -value.length();
                      });
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> -value.length());
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyWhenImportedReturnTypeIsIncompatible() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, Integer> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          value.trim();
                      });
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value ->
                          value.trim());
                  }
              }
              """
          )
        );
    }

    @Test
    void keepBlockWhenResultOfImportedOverloadIsUnknown() {
        rewriteRun(
          //language=java
          java(
            """
              package p;

              public class Runs {
                  public static void run(Runnable r) {
                  }

                  public static void call(Runnable r) {
                  }
              }
              """
          ),
          //language=java
          java(
            """
              package p;

              import java.util.concurrent.Callable;

              public class Calls {
                  public static void run(Callable<?> c) {
                  }

                  public static <T> void call(Callable<T> c) {
                  }
              }
              """
          ),
          //language=java
          java(
            """
              import static p.Calls.call;
              import static p.Calls.run;
              import static p.Runs.call;
              import static p.Runs.run;

              class Test {
                  int count() {
                      return 1;
                  }

                  void test() {
                      run(() -> {
                          count();
                      });
                      call(() -> {
                          count();
                      });
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyWhenInheritedGenericReturnIsIncompatible() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public interface Result<R, Q> extends Function<String, Q> {}
                  public static String choose(Result<String, ? extends Integer> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          value.trim();
                      });
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value ->
                          value.trim());
                  }
              }
              """
          )
        );
    }

    @Test
    void keepDiscardedValueWhenImportedOverloadsCompete() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String call() {
                      return choose(value -> {
                          value.trim();
                      });
                  }
              }
              """
          )
        );
    }

    @Test
    void staticInterfaceMethodsAreImportedOnlyFromTheirDeclaringInterface() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public interface Parent {
                  static String choose(Consumer<String> action) { return "consumer"; }
              }
              """
          ),
          java(
            """
              package p;
              public class A implements Parent {}
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "function"; }
              }
              """
          ),
          java(
            """
              import static p.A.*;
              import static p.B.*;
              class NonInheritedInterfaceImport {
                  String call() {
                      return choose(value -> {
                          return value.trim();
                      });
                  }
              }
              """,
            """
              import static p.A.*;
              import static p.B.*;
              class NonInheritedInterfaceImport {
                  String call() {
                      return choose(value -> value.trim());
                  }
              }
              """
          ),
          java(
            """
              import static p.Parent.*;
              import static p.B.*;
              class DirectInterfaceImport {
                  String call() {
                      return choose(value -> {
                          return value.trim();
                      });
                  }
              }
              """
          )
        );
    }

    @Test
    void keepLambdaWhenImportedClassInheritsCompetingStaticMethod() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class Parent {
                  public static String choose(Consumer<String> action) { return "consumer"; }
              }
              """
          ),
          java(
            """
              package p;
              public class A extends Parent {}
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "function"; }
              }
              """
          ),
          java(
            """
              import static p.A.*;
              import static p.B.*;
              class Test {
                  String call() {
                      return choose(value -> {
                          return value.trim();
                      });
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyExplicitValueLambdasAndInapplicableImportedParameters() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "consumer"; }
                  public static String choose(Runnable action) { return "runnable"; }
                  public static String different(Consumer<String> action) { return "consumer"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              import java.util.function.Supplier;
              public class B {
                  public static String choose(Function<String, String> action) { return "function"; }
                  public static String choose(Supplier<String> action) { return "supplier"; }
                  public static String different(Function<Object, String> action) { return "function"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              import static p.A.different;
              import static p.B.different;
              class Test {
                  String explicitValue() {
                      return choose((String value) -> {
                          return value.trim();
                      });
                  }
                  String noParameters() {
                      return choose(() -> {
                          return "value".trim();
                      });
                  }
                  String differentParameterTypes() {
                      return different((String value) -> {
                          value.trim();
                      });
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              import static p.A.different;
              import static p.B.different;
              class Test {
                  String explicitValue() {
                      return choose((String value) -> value.trim());
                  }
                  String noParameters() {
                      return choose(() -> "value".trim());
                  }
                  String differentParameterTypes() {
                      return different((String value) ->
                          value.trim());
                  }
              }
              """
          )
        );
    }

    @Test
    void keepExplicitVoidAndVarLambdasWhenImportedOverloadChanges() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "consumer"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "function"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              class Test {
                  String explicitVoid() {
                      return choose((String value) -> {
                          value.trim();
                      });
                  }
                  String inferredWithVar() {
                      return choose((var value) -> {
                          return value.trim();
                      });
                  }
              }
              """
          )
        );
    }

    @Test
    void keepSimplifyingWhenConditionalHasASeparateTypedBranch() {
        rewriteRun(
          java(
            """
              package p;
              import java.util.function.Consumer;
              public class A {
                  public static String choose(Consumer<String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              package p;
              import java.util.function.Function;
              public class B {
                  public static String choose(Function<String, String> action) { return "selected"; }
              }
              """
          ),
          java(
            """
              import static p.A.choose;
              import static p.B.choose;
              import java.util.function.Function;
              class Test {
                  static Function<String, String> fallback = String::trim;
                  String call(boolean flag) {
                      return choose(flag ? value -> {
                          return value.trim();
                      } : fallback);
                  }
              }
              """,
            """
              import static p.A.choose;
              import static p.B.choose;
              import java.util.function.Function;
              class Test {
                  static Function<String, String> fallback = String::trim;
                  String call(boolean flag) {
                      return choose(flag ? value -> value.trim() : fallback);
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {
        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/162")
        @Test
        void noChangeIfLambdaBlockWithAmbiguousMethod() {
            //language=java
            rewriteRun(
              java(
                """
                  import java.util.function.Function;
                  import java.util.function.Consumer;
                  class A {
                      void aMethod(Consumer<Integer> consumer) {}
                      void aMethod(Function<Integer,String> function) {}
                  }
                  """
              ),
              java(
                """
                  class Test {
                      void doTest() {
                          A a = new A();
                          a.aMethod(value -> {
                            return value.toString();
                          });
                      }
                  }
                  """
              )
            );
        }

        @Test
        void noChangeIfLambdaBlockWithOverloadInheritedFromSupertype() {
            //language=java
            rewriteRun(
              java(
                """
                  import java.util.function.Consumer;
                  import java.util.function.Function;
                  class A {
                      void aMethod(Consumer<Integer> consumer) {}
                  }
                  class B extends A {
                      void aMethod(Function<Integer, String> function) {}
                  }
                  """
              ),
              java(
                """
                  class Test {
                      void doTest(B b) {
                          b.aMethod(value -> {
                              return value.toString();
                          });
                      }
                  }
                  """
              )
            );
        }

        @Test
        void noChangeIfInheritingClassDeclaresTheOverload() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.util.function.Supplier;

                  class A {
                      String aMethod(Runnable runnable) {
                          return "runnable";
                      }

                      static int f() {
                          return 1;
                      }

                      A anonymous() {
                          return new A() {
                              String aMethod(Supplier<Integer> supplier) {
                                  return "supplier";
                              }

                              String test() {
                                  return aMethod(() -> { f(); });
                              }
                          };
                      }
                  }

                  class B extends A {
                      String aMethod(Supplier<Integer> supplier) {
                          return "supplier";
                      }

                      String test() {
                          return aMethod(() -> { f(); });
                      }

                      class Inner {
                          String test() {
                              return aMethod(() -> { f(); });
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void noChangeIfLambdaBlockWithVarargsOverload() {
            //language=java
            rewriteRun(
              java(
                """
                  import java.util.concurrent.Callable;
                  class A {
                      void aMethod(Callable<String> callable) {}
                      void aMethod(Runnable runnable, String... strings) {}
                  }
                  """
              ),
              java(
                """
                  class Test {
                      String value() {
                          return "";
                      }
                      void doTest(A a) {
                          a.aMethod(() -> {
                              value();
                          });
                      }
                  }
                  """
              )
            );
        }

        @Test
        void noChangeIfLambdaBlockPassedToAmbiguousConstructor() {
            //language=java
            rewriteRun(
              java(
                """
                  import java.util.function.Consumer;
                  import java.util.function.Function;
                  class A {
                      A(Consumer<Integer> consumer) {}
                      A(Function<Integer, String> function) {}
                  }
                  """
              ),
              java(
                """
                  class Test {
                      Object doTest(boolean b) {
                          return new A(b ? value -> {
                              return value.toString();
                          } : null) {};
                      }
                  }
                  """
              )
            );
        }

        @Test
        void noChangeIfLambdaBlockYieldedToAmbiguousMethod() {
            //language=java
            rewriteRun(
              java(
                """
                  import java.util.function.Consumer;
                  import java.util.function.Function;
                  class A {
                      void aMethod(Consumer<Integer> consumer) {}
                      void aMethod(Function<Integer, String> function) {}
                  }
                  """
              ),
              java(
                """
                  class Test {
                      void doTest(A a, int k) {
                          a.aMethod(switch (k) {
                              default -> value -> {
                                  value.toString();
                              };
                          });
                      }
                  }
                  """
              )
            );
        }

        @SuppressWarnings("CodeBlock2Expr")
        @Test
        void doNotChangeLambdaWithEmptyReturn() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      Runnable r = () -> { return; };
                  }
                  """
              )
            );
        }
    }
}
