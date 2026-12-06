/*
 * Copyright 2026 the original author or authors.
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

@Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1168")
@SuppressWarnings({"UnnecessaryCallToStringValueOf", "StringOperationCanBeSimplified", "unused"})
class NoInternOnStringConstantTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new NoInternOnStringConstant());
    }

    @DocumentExample
    @Test
    void removeInternOnLiteral() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  String name = "constant".intern();
              }
              """,
            """
              class Test {
                  String name = "constant";
              }
              """
          )
        );
    }

    @Test
    void removeInternOnTextBlock() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  String query = \"""
                      SELECT 1
                      \""".intern();
              }
              """,
            """
              class Test {
                  String query = \"""
                      SELECT 1
                      \""";
              }
              """
          )
        );
    }

    @Test
    void removeInternOnConcatenatedLiterals() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  String key = ("prefix." + "name").intern();
                  String version = ("v" + 2).intern();
              }
              """,
            """
              class Test {
                  String key = ("prefix." + "name");
                  String version = ("v" + 2);
              }
              """
          )
        );
    }

    @Test
    void removeInternInsideCallChainAndArgument() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  int length() {
                      return "constant".intern().length();
                  }

                  boolean same(String s) {
                      return s.equals("constant".intern());
                  }
              }
              """,
            """
              class Test {
                  int length() {
                      return "constant".length();
                  }

                  boolean same(String s) {
                      return s.equals("constant");
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void internOnVariable() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      String intern(String s) {
                          return s.intern();
                      }
                  }
                  """
              )
            );
        }

        @Test
        void internOnNewString() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      String name = new String("constant").intern();
                  }
                  """
              )
            );
        }

        @Test
        void internOnConcatenationWithVariable() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      String key(String name) {
                          return ("prefix." + name).intern();
                      }
                  }
                  """
              )
            );
        }

        @Test
        void internAsStatement() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      void method() {
                          "constant".intern();
                      }
                  }
                  """
              )
            );
        }
    }
}
