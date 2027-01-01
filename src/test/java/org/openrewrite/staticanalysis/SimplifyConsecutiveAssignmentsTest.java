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
import static org.openrewrite.javascript.Assertions.typescript;
import static org.openrewrite.python.Assertions.python;

@SuppressWarnings("ConstantValue")
class SimplifyConsecutiveAssignmentsTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new SimplifyConsecutiveAssignments());
    }

    @DocumentExample
    @Test
    void assignmentAndIncrement() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  int test() {
                      int x = 1;
                      x++;
                      x *= 2;
                      return x;
                  }
              }
              """,
            """
              class Test {
                  int test() {
                      int x = (1 + 1) * 2;
                      return x;
                  }
              }
              """
          )
        );
    }

    @Test
    void combineWhereNoValueIsLost() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  int f;
                  double d;

                  int test(int y, int[] a) {
                      int x = y;
                      x = 5;
                      x /= y;
                      f = 5;
                      f += y;
                      f = y;
                      f /= 2;
                      d = 5.0;
                      d /= y;
                      try {
                          int z = 5;
                          z /= y;
                          x = y;
                          x += z;
                      } catch (ArithmeticException e) {
                      }
                      return x;
                  }
              }
              """,
            """
              class Test {
                  int f;
                  double d;

                  int test(int y, int[] a) {
                      int x = y;
                      x = 5 / y;
                      f = 5 + y;
                      f = y / 2;
                      d = 5.0 / y;
                      try {
                          int z = 5 / y;
                          x = y + z;
                      } catch (ArithmeticException e) {
                      }
                      return x;
                  }
              }
              """
          )
        );
    }

    @Test
    void combineTypeScriptAssignments() {
        rewriteRun(
          //language=typescript
          typescript(
            """
              function f(y: number) {
                  let x = 1;
                  x += y;
                  return x;
              }
              """,
            """
              function f(y: number) {
                  let x = 1 + y;
                  return x;
              }
              """
          )
        );
    }

    @Test
    void combinePythonAssignments() {
        rewriteRun(
          //language=python
          python(
            """
              def f(y: int):
                  x = 1
                  x += y
                  return x
              """,
            """
              def f(y: int):
                  x = 1 + y
                  return x
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void intermediatePrint() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      int test() {
                          int x = 1;
                          System.out.println("hi");
                          x++;
                          return x;
                      }
                  }
                  """
              )
            );
        }

        @Test
        void assignmentAsLastStatement() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      int test() {
                          int x = 1;
                          if (true) {
                              x = 2;
                          }
                          return x;
                      }
                  }
                  """
              )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/881")
        @Test
        void doNotInlineWhenInitializerWouldBeSelfReferential() {
            rewriteRun(
              //language=java
              java(
                """
                  class Main {
                      int swizzle(int state) {
                          int result = state;
                          result ^= result >>> 1;
                          return result;
                      }
                  }
                  """
              )
            );
        }

        @Test
        void preservesCommentBetweenAssignments() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      void foo() {
                          int bar = 1;
                          // some comment
                          bar += 2;
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotChangeTypeOfOperation() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      double divide() {
                          double d = 1;
                          d /= 2;
                          return d;
                      }

                      long add(int a, int b) {
                          long sum = a;
                          sum += b;
                          return sum;
                      }

                      int narrow(int a) {
                          int x = a;
                          x += 1.5;
                          return x;
                      }

                      byte increment(byte a) {
                          byte b = a;
                          b++;
                          return b;
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotReadPreviousValue() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      int test(int a) {
                          int x = 5;
                          System.out.println(x);
                          x = a;
                          x += x;
                          return x;
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotChangeValueReadByLaterVariable() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      int test() {
                          int a = 1, b = a;
                          a++;
                          return a + b;
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotMoveCallBeforeFieldAssignment() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      int x;

                      int next() {
                          return x + 1;
                      }

                      void test() {
                          x = 1;
                          x += next();
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotLoseValueWhenSecondStatementThrows() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      int f;

                      static int call() {
                          throw new IllegalStateException();
                      }

                      int divide(int y) {
                          int x = 1;
                          try {
                              x = 5;
                              x /= y;
                          } catch (ArithmeticException e) {
                          }
                          return x;
                      }

                      int call(int x) {
                          try {
                              x = 5;
                              x += call();
                          } catch (IllegalStateException e) {
                          }
                          return x;
                      }

                      int length(int[] a) {
                          int x = 1;
                          try {
                              x = 5;
                              x += a.length;
                          } finally {
                              System.out.println(x);
                          }
                          return x;
                      }

                      void field(int y, int[] a) {
                          f = 5;
                          f %= y;
                          f = 6;
                          f += a[9];
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotChangeTypeScriptBigintIncrement() {
            rewriteRun(
              //language=typescript
              typescript(
                """
                  function f() {
                      let x = 1n;
                      x++;
                      return x;
                  }
                  """
              )
            );
        }
    }
}
