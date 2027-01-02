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

import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class UseAsBuilderTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UseAsBuilder("Buildable.Builder", true, "Buildable builder()"));
    }

    @Test
    void keepCallWhoseResultAnImmutableBuilderDrops() {
        rewriteRun(
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  void test() {
                      Buildable.Builder builder = Buildable.builder();
                      builder.option("a");
                  }
              }
              """
          )
        );
    }

    @Test
    void chainCallsOnMutableBuilder() {
        rewriteRun(
          spec -> spec.recipe(new UseAsBuilder("Buildable.Builder", false, "Buildable builder()")),
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  void test() {
                      Buildable.Builder builder = Buildable.builder();
                      builder.option("a");
                  }
              }
              """,
            """
              class Test {
                  void test() {
                      Buildable.Builder builder = Buildable.builder()
                              .option("a");
                  }
              }
              """
          )
        );
    }

    @DocumentExample
    @Test
    void useAsBuilder() {
        rewriteRun(
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  void test() {
                      int a = 0;
                      Buildable.Builder builder = Buildable.builder();
                      String b = "rewrite-java";
                      int c = 0;
                      builder = builder.option(b);
                      int d = 0;
                  }
              }
              """,
            """
              class Test {
                  void test() {
                      int a = 0;
                      String b = "rewrite-java";
                      int c = 0;
                      Buildable.Builder builder = Buildable.builder()
                              .option(b);
                      int d = 0;
                  }
              }
              """
          )
        );
    }

    @Test
    void keepEveryCallOfAChain() {
        rewriteRun(
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }

                      public String build() {
                          return "";
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  void test() {
                      Buildable.Builder builder = Buildable.builder();
                      builder = builder.option("a").option("b");
                      builder = builder.option("c");
                  }
              }
              """
          )
        );
    }

    @Test
    void keepArgumentThatChangesBetweenCalls() {
        rewriteRun(
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }

                      public String build() {
                          return "";
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  void test() {
                      String name = "a";
                      Buildable.Builder builder = Buildable.builder();
                      builder = builder.option(name);
                      name = "b";
                      builder = builder.option(name);
                  }
              }
              """
          )
        );
    }

    @Test
    void keepFieldThatAMethodMayChangeBetweenCalls() {
        rewriteRun(
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }

                      public String build() {
                          return "";
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  String name = "a";

                  void next() {
                      name += "a";
                  }

                  void test() {
                      Buildable.Builder builder = Buildable.builder();
                      builder = builder.option(name);
                      next();
                      builder = builder.option(name);
                  }
              }
              """
          )
        );
    }

    @Test
    void keepStatementThatUsesTheBuilder() {
        rewriteRun(
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }

                      public String build() {
                          return "";
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  void test() {
                      Buildable.Builder builder = Buildable.builder();
                      builder = builder.option("a");
                      System.out.println(builder);
                      builder = builder.option("b");
                  }
              }
              """
          )
        );
    }

    @Test
    void keepBuildersDeclaredTogether() {
        rewriteRun(
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }

                      public String build() {
                          return "";
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  void test() {
                      Buildable.Builder builder = Buildable.builder(), other = Buildable.builder();
                      builder = builder.option("a");
                  }
              }
              """
          )
        );
    }

    @Test
    void keepCallOnAnotherBuilder() {
        rewriteRun(
          //language=java
          java(
            """
              class Buildable {
                  public static Builder builder() {
                      return new Builder();
                  }

                  public static class Builder {
                      public Builder option(String option) {
                          return this;
                      }

                      public String build() {
                          return "";
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Test {
                  Buildable.Builder other = Buildable.builder().option("b");

                  void test() {
                      Buildable.Builder builder = Buildable.builder();
                      builder = other.option("a");
                  }
              }
              """
          )
        );
    }
}
