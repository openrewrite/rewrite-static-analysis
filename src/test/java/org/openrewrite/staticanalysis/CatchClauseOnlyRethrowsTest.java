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
import org.openrewrite.ExecutionContext;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.tree.J;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings("ALL")
class CatchClauseOnlyRethrowsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new CatchClauseOnlyRethrows());
    }

    @DocumentExample
    @Test
    void tryCanBeRemoved() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.FileReader;
              import java.io.IOException;

              class A {
                  void foo() throws IOException {
                      try {
                          new FileReader("").read();
                      } catch (IOException e) {
                          throw e;
                      }
                  }
              }
              """,
            """
              import java.io.FileReader;
              import java.io.IOException;

              class A {
                  void foo() throws IOException {
                      new FileReader("").read();
                  }
              }
              """
          )
        );
    }

    @Test
    void removeRethrowOfCodeThatThrows() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  int foo(int[] values, int index, int divisor) {
                      try {
                          return values[index] / divisor;
                      } catch (ArithmeticException e) {
                          throw e;
                      } catch (ArrayIndexOutOfBoundsException e) {
                          return -1;
                      }
                  }
              }
              """,
            """
              class A {
                  int foo(int[] values, int index, int divisor) {
                      try {
                          return values[index] / divisor;
                      } catch (ArrayIndexOutOfBoundsException e) {
                          return -1;
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void preserveUnnamedCatchThrowingOuterVariable() {
        ExecutionContext ctx = new InMemoryExecutionContext();
        var parsed = (J.CompilationUnit) JavaParser.fromJavaVersion().build().parse(ctx,
          """
            class Test {
                void run(Exception outer) throws Exception {
                    try {
                        System.out.println("run");
                    } catch (Exception ignored) {
                        throw outer;
                    }
                }
            }
            """).findFirst().orElseThrow();
        // C# permits a typed catch without a variable binding; its body may throw an outer variable.
        J.CompilationUnit unnamed = new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.Try.Catch visitCatch(J.Try.Catch aCatch, ExecutionContext context) {
                return aCatch.withParameter(aCatch.getParameter().withTree(
                  aCatch.getParameter().getTree().withVariables(List.of())));
            }
        }.visitCompilationUnit(parsed, ctx);
        assertThat(new CatchClauseOnlyRethrows().getVisitor().visit(unnamed, ctx)).isSameAs(unnamed);
    }

    @Test
    void tryCanBeRemovedWithMultiCatch() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.FileReader;
              import java.io.IOException;
              import java.io.FileNotFoundException;

              class A {
                  void foo() throws IOException {
                      try {
                          new FileReader("").read();
                      } catch (FileNotFoundException e) {
                          throw e;
                      } catch (IOException | ArrayIndexOutOfBoundsException e) {
                          throw e;
                      } catch (Exception e) {
                          throw e;
                      }
                  }
              }
              """,
            """
              import java.io.FileReader;
              import java.io.IOException;

              class A {
                  void foo() throws IOException {
                      new FileReader("").read();
                  }
              }
              """
          )
        );
    }

    @Test
    void tryShouldBePreservedBecauseFinally() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.FileReader;
              import java.io.IOException;

              class A {
                  void foo() throws IOException {
                      try {
                          new FileReader("").read();
                      } catch (IOException e) {
                          throw e;
                      } finally {
                          // should be untouched since this might do something
                      }
                  }
              }
              """,
            """
              import java.io.FileReader;
              import java.io.IOException;

              class A {
                  void foo() throws IOException {
                      try {
                          new FileReader("").read();
                      } finally {
                          // should be untouched since this might do something
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void tryShouldBePreservedBecauseResources() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.FileReader;
              import java.io.IOException;

              class A {
                  void foo() throws IOException {
                      try(FileReader fr = new FileReader("")) {
                          fr.read();
                      } catch (IOException e) {
                          throw e;
                      }
                  }
              }
              """,
            """
              import java.io.FileReader;
              import java.io.IOException;

              class A {
                  void foo() throws IOException {
                      try(FileReader fr = new FileReader("")) {
                          fr.read();
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void keepBlockThatDeclaresANameUsedLater() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.IOException;
              import java.io.Reader;

              class A {
                  void foo(Reader r) throws IOException {
                      try {
                          int c = r.read();
                          System.out.println(c);
                      } catch (IOException e) {
                          throw e;
                      }
                      int c = 2;
                      System.out.println(c);
                  }
              }
              """,
            """
              import java.io.IOException;
              import java.io.Reader;

              class A {
                  void foo(Reader r) throws IOException {
                      {
                          int c = r.read();
                          System.out.println(c);
                      }
                      int c = 2;
                      System.out.println(c);
                  }
              }
              """
          )
        );
    }

    @Test
    void keepBlockThatDeclaresTheNameOfAField() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.IOException;
              import java.io.Reader;

              class A {
                  int c;

                  int foo(Reader r) throws IOException {
                      try {
                          int c = r.read();
                          System.out.println(c);
                      } catch (IOException e) {
                          throw e;
                      }
                      return c;
                  }
              }
              """,
            """
              import java.io.IOException;
              import java.io.Reader;

              class A {
                  int c;

                  int foo(Reader r) throws IOException {
                      {
                          int c = r.read();
                          System.out.println(c);
                      }
                      return c;
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void preserveKotlinRethrowBeforeThrowableHandler() {
            rewriteRun(
              kotlin(
                """
                  class Aborted : RuntimeException()
                  fun run() {
                      try {
                          throw Aborted()
                      } catch (e: Aborted) {
                          throw e
                      } catch (e: Throwable) {
                          println("handled")
                      }
                  }
                  """
              )
            );
        }

        @Test
        void rethrownButWithDifferentMessage() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;

                  class A {
                      void foo() throws IOException {
                          try {
                              new FileReader("").read();
                          } catch (IOException e) {
                              throw new IOException("another message", e);
                          } catch (Exception e) {
                              throw new Exception("another message");
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void catchShouldBePreservedBecauseLessSpecificCatchFollows() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;

                  class A {
                      void foo() throws IOException {
                          try {
                              new FileReader("").read();
                          } catch (IOException e) {
                              throw e;
                          } catch (Exception e) {
                              System.out.println(e.getMessage());
                          } catch (Throwable t) {
                              t.printStackTrace();
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void catchShouldBePreservedBecauseLessSpecificCatchFollowsLater() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;
                  import java.io.FileNotFoundException;

                  class A {
                      void foo() throws IOException {
                          try {
                              new FileReader("").read();
                          } catch (FileNotFoundException e) {
                              throw e;
                          } catch (IOException e) {
                              throw e;
                          } catch (Exception e) {
                              System.out.println(e.getMessage());
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void multiCatchShouldBePreservedBecauseLessSpecificCatchFollows() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;

                  class A {
                      void foo() throws IOException {
                          try {
                              new FileReader("").read();
                          } catch (IOException | RuntimeException e) {
                              throw e;
                          } catch (Exception e) {
                              System.out.println(e.getMessage());
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void catchShouldBePreservedBecauseLessSpecificCatchFollowsWithMultiCatch() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;

                  class A {
                      void foo() throws IOException {
                          try {
                              new FileReader("").read();
                          } catch (IOException e) {
                              throw e;
                          } catch (Exception | Throwable t) {
                              t.printStackTrace();
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void mltiCatchShouldBePreservedBecauseLessSpecificCatchFollowsWithMultiCatch() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;

                  class A {
                      void foo() throws IOException {
                          try {
                              new FileReader("").read();
                          } catch (IOException | RuntimeException e) {
                              throw e;
                          } catch (Exception | Throwable t) {
                              t.printStackTrace();
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void multiCatchPreservedOnDifferentThrow() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;
                  import java.io.FileNotFoundException;

                  class A {
                      void foo() throws IOException {
                          try {
                              new FileReader("").read();
                          } catch (FileNotFoundException e) {
                              throw e;
                          } catch (IOException | ArrayIndexOutOfBoundsException e) {
                              throw new IOException("another message", e);
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void unknownSupertypePreservedWhenAWiderCatchFollows() {
            rewriteRun(
              spec -> spec.typeValidationOptions(TypeValidation.none()),
              //language=java
              java(
                """
                  import org.example.missing.ProtocolException;

                  class AuthenticationException extends ProtocolException {
                  }
                  """
              ),
              //language=java
              java(
                """
                  class A {
                      void foo() throws Exception {
                          try {
                              prepare();
                          } catch (AuthenticationException e) {
                              throw e;
                          } catch (Exception e) {
                              throw new IllegalStateException("wrapped", e);
                          }
                      }

                      void prepare() throws Exception {
                      }
                  }
                  """
              )
            );
        }

        @Test
        void wrappingAndRethrowingIsUnchanged() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;

                  class A {
                      void foo() {
                          try {
                              new FileReader("").read();
                          } catch (IOException e) {
                              throw new RuntimeException(e);
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void loggingAndRethrowingIsUnchanged() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.FileReader;
                  import java.io.IOException;

                  class A {
                      void foo() throws IOException {
                          try {
                              new FileReader("").read();
                          } catch (IOException e) {
                              System.out.println("Oh no an exception");
                              throw e;
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void tryThatIsNotDirectlyInABlockIsUnchanged() {
            rewriteRun(
              //language=java
              java(
                """
                  class A {
                      void foo(int n) {
                          if (n > 0)
                              try {
                                  n = 1 / n;
                              } catch (ArithmeticException e) {
                                  throw e;
                              }
                          switch (n) {
                              case 1:
                                  try {
                                      n = 1 / n;
                                  } catch (ArithmeticException e) {
                                      throw e;
                                  }
                                  break;
                              default:
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void patternVariableKeepsItsBlock() {
            rewriteRun(
              //language=java
              java(
                """
                  class A {
                      String s;

                      String foo(Object o) {
                          try {
                              if (!(o instanceof String s)) {
                                  return null;
                              }
                              o = s.trim();
                          } catch (IllegalStateException e) {
                              throw e;
                          }
                          return s;
                      }
                  }
                  """,
                """
                  class A {
                      String s;

                      String foo(Object o) {
                          {
                              if (!(o instanceof String s)) {
                                  return null;
                              }
                              o = s.trim();
                          }
                          return s;
                      }
                  }
                  """
              )
            );
        }
    }
}
