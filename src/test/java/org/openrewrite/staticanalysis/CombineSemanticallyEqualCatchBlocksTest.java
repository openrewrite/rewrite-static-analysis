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
import org.openrewrite.Issue;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

@SuppressWarnings({"EmptyTryBlock", "TryWithIdenticalCatches", "CatchMayIgnoreException"})
class CombineSemanticallyEqualCatchBlocksTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new CombineSemanticallyEqualCatchBlocks());
    }

    @DocumentExample
    @Test
    void blocksContainSameComments() {
        rewriteRun(
          //language=java
          java("class A extends RuntimeException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A ex) {
                          // Same
                      } catch (B ex) {
                          // Same
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B ex) {
                          // Same
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void combineCatchesOfCodeThatThrows() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  static int method(int[] values, int index, int divisor) {
                      try {
                          return values[index] / divisor;
                      } catch (ArithmeticException e) {
                          return -1;
                      } catch (ArrayIndexOutOfBoundsException e) {
                          return -1;
                      }
                  }
              }
              """,
            """
              class Test {
                  static int method(int[] values, int index, int divisor) {
                      try {
                          return values[index] / divisor;
                      } catch (ArithmeticException | ArrayIndexOutOfBoundsException e) {
                          return -1;
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void doNotCombineAcrossASubclassWithAnotherBody() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.FileNotFoundException;
              import java.io.FileReader;
              import java.io.IOException;

              class Test {
                  void method() {
                      try {
                          new FileReader("").read();
                      } catch (IllegalStateException ex) {
                          first();
                      } catch (FileNotFoundException ex) {
                          second();
                      } catch (IOException ex) {
                          first();
                      } catch (IllegalArgumentException ex) {
                          second();
                      }
                  }

                  void first() {
                  }

                  void second() {
                  }
              }
              """,
            """
              import java.io.FileNotFoundException;
              import java.io.FileReader;
              import java.io.IOException;

              class Test {
                  void method() {
                      try {
                          new FileReader("").read();
                      } catch (IllegalStateException ex) {
                          first();
                      } catch (FileNotFoundException | IllegalArgumentException ex) {
                          second();
                      } catch (IOException ex) {
                          first();
                      }
                  }

                  void first() {
                  }

                  void second() {
                  }
              }
              """
          )
        );
    }

    @ExpectedToFail
    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/506")
    @Test
    void combineSameSemanticallyEquivalentMethodTypes() {
        rewriteRun(
          //language=java
          java("class A extends BaseException {}"),
          //language=java
          java("class B extends BaseException {}"),
          //language=java
          java("class BaseException extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A ex) {
                          base(ex);
                      } catch (B ex) {
                          base(ex);
                      }
                  }
                  void base(BaseException ex) {}
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B ex) {
                          base(ex);
                      }
                  }
                  void base(BaseException ex) {}
              }
              """
          )
        );
    }

    @Test
    void combineCatchesIntoNewMultiCatch() {
        rewriteRun(
          //language=java
          java("class A extends RuntimeException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A ex) {
                      } catch (B ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B ex) {
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void fromMultiCatchCombineWithCatch() {
        rewriteRun(
          //language=java
          java("class A extends RuntimeException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java("class C extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A ex) {
                      } catch (B | C ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B | C ex) {
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void fromCatchCombineWithMultiCatch() {
        rewriteRun(
          //language=java
          java("class A extends RuntimeException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java("class C extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B ex) {
                      } catch (C ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B | C ex) {
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void fromMultiCatchCombineWithMultiCatch() {
        rewriteRun(
          //language=java
          java("class A extends RuntimeException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java("class C extends RuntimeException {}"),
          //language=java
          java("class D extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B ex) {
                      } catch (C | D ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B | C | D ex) {
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void preserveOrderOfCatchesWhenPossible() {
        rewriteRun(
          //language=java
          java("class A extends RuntimeException {}"),
          //language=java
          java("class B extends BaseException {}"),
          //language=java
          java("class C extends BaseException {}"),
          //language=java
          java("class BaseException extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A ex) {
                      } catch (B ex) {
                          String diff;
                      } catch (C ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | C ex) {
                      } catch (B ex) {
                          String diff;
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void removeRedundantChildClasses() {
        rewriteRun(
          //language=java
          java("class A extends BaseException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java("class BaseException extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A ex) {
                      } catch (B ex) {
                      } catch (BaseException ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (B | BaseException ex) {
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void removeRedundantChildClassesWithExistingMultiCatches() {
        rewriteRun(
          //language=java
          java("class A extends BaseException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java("class BaseException extends RuntimeException {}"),
          //language=java
          java("class Other extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B ex) {
                      } catch (BaseException | Other ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (B | BaseException | Other ex) {
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void removeRedundantChildClassesOfMultiCatch() {
        rewriteRun(
          //language=java
          java("class A extends BaseException {}"),
          //language=java
          java("class B extends BaseException {}"),
          //language=java
          java("class BaseException extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B ex) {
                      } catch (BaseException ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (BaseException ex) {
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void combineSameCatchBlocksWithVariableDeclaration() {
        rewriteRun(
          //language=java
          java("class A extends RuntimeException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A ex) {
                          String s = "foo";
                      } catch (B ex) {
                          String s = "foo";
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A | B ex) {
                          String s = "foo";
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void catchingNestedClassName() {
        //language=java
        rewriteRun(
          java(
            """
              class A {
                  public static class Exception extends RuntimeException {}
              }

              class B {
                  public static class Exception extends RuntimeException {}
              }
              """
          ),
          java(
            """
              class Test {
                  void method() {
                      try {
                      } catch (A.Exception ex) {
                      } catch (B.Exception ex) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                      } catch (A.Exception | B.Exception ex) {
                      }
                  }
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/771")
    @Test
    void removeRedundantInnerExceptionWhenParentIsCaught() {
        rewriteRun(
          //language=java
          java(
            """
              class Outer {
                  public static class InnerException extends Exception {}
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  void method() {
                      try {
                          throw new Outer.InnerException();
                      } catch (Outer.InnerException e) {
                      } catch (Exception e) {
                      }
                  }
              }
              """,
            """
              class Test {
                  void method() {
                      try {
                          throw new Outer.InnerException();
                      } catch (Exception e) {
                      }
                  }
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/985")
    @Test
    void combineCatchBlocksWithSameSwitch() {
        rewriteRun(
          //language=java
          java("class A extends RuntimeException {}"),
          //language=java
          java("class B extends RuntimeException {}"),
          //language=java
          java(
            """
              class Test {
                  void method(int i) {
                      try {
                      } catch (A ex) {
                          switch (i) {
                              case 1, 2:
                                  log(1);
                                  break;
                              default:
                                  log(0);
                          }
                      } catch (B ex) {
                          switch (i) {
                              case 1, 2:
                                  log(1);
                                  break;
                              default:
                                  log(0);
                          }
                      }
                  }

                  void log(int code) {
                  }
              }
              """,
            """
              class Test {
                  void method(int i) {
                      try {
                      } catch (A | B ex) {
                          switch (i) {
                              case 1, 2:
                                  log(1);
                                  break;
                              default:
                                  log(0);
                          }
                      }
                  }

                  void log(int code) {
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doNotCombineDifferentCatchBlocks() {
            rewriteRun(
              //language=java
              java("class A extends RuntimeException {}"),
              //language=java
              java("class B extends RuntimeException {}"),
              //language=java
              java(
                """
                  class Test {
                      void method() {
                          try {
                          } catch (A ex) {
                              String s = "foo";
                          } catch (B ex) {
                              String s = "bar";
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void childClassIsCaughtBeforeParentClass() {
            rewriteRun(
              //language=java
              java("class A extends RuntimeException {}"),
              //language=java
              java("class B extends BaseException {}"),
              //language=java
              java("class BaseException extends RuntimeException {}"),
              //language=java
              java(
                """
                  class Test {
                      void method() {
                          try {
                          } catch (A ex) {
                          } catch (B ex) { // Is subtype of BaseException with a unique block.
                              String diff;
                          } catch (BaseException ex) {
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void blocksContainDifferentComments() {
            rewriteRun(
              //language=java
              java("class A extends RuntimeException {}"),
              //language=java
              java("class B extends RuntimeException {}"),
              //language=java
              java(
                """
                  class Test {
                      void method() {
                          try {
                          } catch (A ex) {
                              // Comment 1
                          } catch (B ex) {
                              // Comment 2
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void dontCombineCatchBlocksWithDifferentMethodInvocationParameters() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      void test() {
                          try {
                          } catch (IllegalStateException e) {
                              log("ise" + e.getMessage());
                          } catch (RuntimeException e) {
                              log(e.getMessage());
                          }
                      }
                      void log(String msg) {}
                  }
                  """
              )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/985")
        @Test
        void doNotCombineWhenLaterCaseLabelsDiffer() {
            rewriteRun(
              //language=java
              java("class A extends RuntimeException {}"),
              //language=java
              java("class B extends RuntimeException {}"),
              //language=java
              java(
                """
                  class Test {
                      void method(int i) {
                          try {
                          } catch (A ex) {
                              switch (i) {
                                  case 1, 2:
                                      log(1);
                              }
                          } catch (B ex) {
                              switch (i) {
                                  case 1, 3:
                                      log(1);
                              }
                          }
                      }

                      void log(int code) {
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotCombineWhenArrowCaseBodiesDiffer() {
            rewriteRun(
              //language=java
              java("class A extends RuntimeException {}"),
              //language=java
              java("class B extends RuntimeException {}"),
              //language=java
              java(
                """
                  class Test {
                      void method(int i) {
                          try {
                          } catch (A ex) {
                              switch (i) {
                                  case 1 -> log(1);
                                  default -> log(0);
                              }
                          } catch (B ex) {
                              switch (i) {
                                  case 1 -> log(2);
                                  default -> log(0);
                              }
                          }
                      }

                      void log(int code) {
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotCombineWhenSwitchSelectorsDiffer() {
            rewriteRun(
              //language=java
              java("class A extends RuntimeException {}"),
              //language=java
              java("class B extends RuntimeException {}"),
              //language=java
              java(
                """
                  class Test {
                      void method(int i, int j) {
                          try {
                          } catch (A ex) {
                              switch (i) {
                                  case 1:
                                      log(1);
                              }
                          } catch (B ex) {
                              switch (j) {
                                  case 1:
                                      log(1);
                              }
                          }
                      }

                      void log(int code) {
                      }
                  }
                  """
              )
            );
        }
    }
}
