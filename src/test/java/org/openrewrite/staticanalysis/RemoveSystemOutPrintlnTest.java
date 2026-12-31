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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

class RemoveSystemOutPrintlnTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveSystemOutPrintln());
    }

    @DocumentExample
    @Test
    void removePrintln() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.PrintStream;

              class Test {
                  void printOut() {
                      System.out.println("Hello, world!");
                  }
                  void printErr() {
                      System.err.println("Hello, world!");
                  }
                  void printStream(PrintStream printStream) {
                      printStream.println("Hello, world!");
                  }
              }
              """,
            """
              import java.io.PrintStream;

              class Test {
                  void printOut() {
                  }
                  void printErr() {
                  }
                  void printStream(PrintStream printStream) {
                      printStream.println("Hello, world!");
                  }
              }
              """
          )
        );
    }

    @Test
    void lambda() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.function.Consumer;

              class Test {
                  void test() {
                      Consumer<String> c = s -> System.out.println(s);
                  }
              }
              """,
            """
              import java.util.function.Consumer;

              class Test {
                  void test() {
                      Consumer<String> c = s -> {};
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceSoleBodyStatementWithEmptyBlock() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.List;

              class A {
                  void m(boolean d, String x, List<String> xs, int n) {
                      if (d) System.out.println(x); else log(x);
                      if (d) log(x); else System.err.println(x);
                      for (String s : xs) System.out.println(s);
                      while (d)
                          System.out.println(x);
                      switch (n) {
                          case 1 -> System.out.println(x);
                          default -> log(x);
                      }
                  }
                  void log(String s) {}
              }
              """,
            """
              import java.util.List;

              class A {
                  void m(boolean d, String x, List<String> xs, int n) {
                      if (d) {} else log(x);
                      if (d) log(x); else {}
                      for (String s : xs) {}
                      while (d) {}
                      switch (n) {
                          case 1 -> {}
                          default -> log(x);
                      }
                  }
                  void log(String s) {}
              }
              """
          )
        );
    }

    @Test
    void removeInClassWithUnrelatedMainMethod() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  void main(int count) {
                      System.out.println(count);
                  }
              }
              """,
            """
              class Test {
                  void main(int count) {
                  }
              }
              """
          )
        );
    }

    @Test
    void removeInKotlinFileWithoutMainMethod() {
        rewriteRun(
          //language=kotlin
          kotlin(
            """
              fun debug() {
                  System.out.println("debug")
              }

              class Program {
                  fun main(count: Int) {
                      System.out.println(count)
                  }
              }
              """,
            """
              fun debug() {
              }

              class Program {
                  fun main(count: Int) {
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void classWithMainMethod() {
            rewriteRun(
              //language=java
              java(
                """
                  class Program {
                      public static void main(String... args) {
                          System.out.println("start");
                          new Program().report();
                      }

                      void report() {
                          System.err.println("failed");
                      }

                      static class Step {
                          void run() {
                              System.out.println("step");
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void classNextToClassWithMainMethod() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      void report() {
                          System.out.println("result");
                      }

                      static class Program {
                          public static void main(String[] args) {
                              new Test().report();
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void classWithInstanceMainMethod() {
            rewriteRun(
              //language=java
              java(
                """
                  class Program {
                      void main() {
                          System.out.println("result");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void kotlinObjectWithMainMethod() {
            rewriteRun(
              //language=kotlin
              kotlin(
                """
                  object Program {
                      @JvmStatic
                      fun main(args: Array<String>) {
                          System.out.println("result")
                      }
                  }
                  """
              )
            );
        }

        @Test
        void kotlinClassWithMainMethodInCompanionObject() {
            rewriteRun(
              //language=kotlin
              kotlin(
                """
                  class Program {
                      fun report() {
                          System.out.println("result")
                      }

                      companion object {
                          @JvmStatic
                          fun main(args: Array<String>) {
                              Program().report()
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void kotlinFileWithMainMethod() {
            rewriteRun(
              //language=kotlin
              kotlin(
                """
                  fun main() {
                      report()
                  }

                  fun report() {
                      System.out.println("result")
                  }

                  class Step {
                      fun run() {
                          System.out.println("step")
                      }
                  }
                  """
              )
            );
        }
    }
}
