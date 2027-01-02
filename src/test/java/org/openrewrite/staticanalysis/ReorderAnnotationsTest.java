/*
 * Copyright 2025 the original author or authors.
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

class ReorderAnnotationsTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new ReorderAnnotations());
    }

    @Test
    void keepsASeparatorBeforeAModifier() {
        rewriteRun(
          java(
            """
              class C {
                  @SafeVarargs @Deprecated(since = "1")final int size(String... names) {
                      return names.length;
                  }
              }
              """,
            """
              class C {
                  @Deprecated(since = "1") @SafeVarargs final int size(String... names) {
                      return names.length;
                  }
              }
              """
          )
        );
    }

    @Test
    void keepsASeparatorBeforeTheClassKeyword() {
        rewriteRun(
          java(
            """
              @interface A { int value(); }
              @interface Z {}
              @Z @A(1)class C {}
              """,
            """
              @interface A { int value(); }
              @interface Z {}
              @A(1) @Z class C {}
              """
          )
        );
    }

    @Test
    void keepsASeparatorBeforeAFieldType() {
        rewriteRun(
          java(
            """
              @interface A { int value(); }
              @interface Z {}
              class C {
                  @Z @A(1)int value;
              }
              """,
            """
              @interface A { int value(); }
              @interface Z {}
              class C {
                  @A(1) @Z int value;
              }
              """
          )
        );
    }

    @Test
    void keepsASeparatorBeforeAConstructorNameOrReturnType() {
        rewriteRun(
          java(
            """
              @interface A { int value(); }
              @interface Z {}
              class C {
                  @Z @A(1)C() {}
                  @Z @A(1)int size() { return 0; }
              }
              """,
            """
              @interface A { int value(); }
              @interface Z {}
              class C {
                  @A(1) @Z C() {}
                  @A(1) @Z int size() { return 0; }
              }
              """
          )
        );
    }

    @Test
    void keepsExistingCommentAndParenthesisSeparators() {
        rewriteRun(
          java(
            """
              @interface A { int value(); }
              @interface Z {}
              class C {
                  @Z @A(1)/* boundary */final int commented() { return 0; }
                  @Z() @A(1)final int parenthesized() { return 0; }
              }
              """,
            """
              @interface A { int value(); }
              @interface Z {}
              class C {
                  @A(1) @Z/* boundary */final int commented() { return 0; }
                  @A(1) @Z()final int parenthesized() { return 0; }
              }
              """
          )
        );
    }

    @Test
    void keepsExistingAnnotationAndTypeParameterSeparators() {
        rewriteRun(
          java(
            """
              @interface A { int value(); }
              @interface Z {}
              @Z @A(1)@interface C {}
              class D {
                  @Z @A(1)<T>T identity(T value) { return value; }
              }
              """,
            """
              @interface A { int value(); }
              @interface Z {}
              @A(1) @Z@interface C {}
              class D {
                  @A(1) @Z<T>T identity(T value) { return value; }
              }
              """
          )
        );
    }

    @DocumentExample
    @Test
    void reordersMethodAnnotations() {
        rewriteRun(
          //language=java
          java(
            """
              import org.junit.jupiter.api.Test;
              import org.junitpioneer.jupiter.ExpectedToFail;
              import org.junitpioneer.jupiter.Issue;
              class A {
                  @Issue("https://github.com/openrewrite/rewrite/issues/2973")
                  @Test
                  @ExpectedToFail
                  void explicitImplementationClassInApi() {
                  }
              }
              """,
            """
              import org.junit.jupiter.api.Test;
              import org.junitpioneer.jupiter.ExpectedToFail;
              import org.junitpioneer.jupiter.Issue;
              class A {
                  @ExpectedToFail
                  @Issue("https://github.com/openrewrite/rewrite/issues/2973")
                  @Test
                  void explicitImplementationClassInApi() {
                  }
              }
              """
          )
        );
    }

    @Test
    void reordersClassAnnotations() {
        rewriteRun(
          //language=java
          java(
            """
              import org.junit.jupiter.api.Disabled;

              @SuppressWarnings("all")
              @Disabled
              class A {
              }
              """,
            """
              import org.junit.jupiter.api.Disabled;

              @Disabled
              @SuppressWarnings("all")
              class A {
              }
              """
          )
        );
    }

    @Test
    void reordersFieldAnnotations() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  @SuppressWarnings("all")
                  @Deprecated
                  String field;
              }
              """,
            """
              class A {
                  @Deprecated
                  @SuppressWarnings("all")
                  String field;
              }
              """
          )
        );
    }

    @Test
    void withComments() {
        // Not entirely sure if we'd want to keep comments in the same place, but this at least documents what we do now
        rewriteRun(
          //language=java
          java(
            """
              import org.junit.jupiter.api.Test;
              import org.junitpioneer.jupiter.ExpectedToFail;
              import org.junitpioneer.jupiter.Issue;
              class A {
                  // Before first
                  @Issue("https://github.com/openrewrite/rewrite/issues/2973")
                  // Before second
                  @Test
                  // Before third
                  @ExpectedToFail
                  // Before method
                  void explicitImplementationClassInApi() {
                  }
              }
              """,
            """
              import org.junit.jupiter.api.Test;
              import org.junitpioneer.jupiter.ExpectedToFail;
              import org.junitpioneer.jupiter.Issue;
              class A {
                  // Before first
                  @ExpectedToFail
                  // Before second
                  @Issue("https://github.com/openrewrite/rewrite/issues/2973")
                  // Before third
                  @Test
                  // Before method
                  void explicitImplementationClassInApi() {
                  }
              }
              """
          )
        );
    }

    @Test
    void typeAnnotationsLast() {
        rewriteRun(
          //language=java
          java(
            """
              import org.jspecify.annotations.Nullable;
              class A {
                  @Nullable
                  @SuppressWarnings("all")
                  Object typeAnnotationsShould() {
                      return null;
                  }
              }
              """,
            """
              import org.jspecify.annotations.Nullable;
              class A {
                  @SuppressWarnings("all")
                  @Nullable
                  Object typeAnnotationsShould() {
                      return null;
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {
        @Test
        void alreadySorted() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.junit.jupiter.api.Test;
                  import org.junitpioneer.jupiter.ExpectedToFail;
                  import org.junitpioneer.jupiter.Issue;
                  class A {
                      @ExpectedToFail
                      @Issue("https://github.com/openrewrite/rewrite/issues/2973")
                      @Test
                      void explicitImplementationClassInApi() {
                      }
                  }
                  """
              )
            );
        }

        @Test
        void lessThanTwo() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.junit.jupiter.api.Test;
                  class A {
                      @Test
                      void explicitImplementationClassInApi() {
                      }
                  }
                  """
              )
            );
        }

        @Test
        void typeAnnotationAlreadyLast() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.jspecify.annotations.Nullable;
                  class A {
                      @SuppressWarnings("all")
                      @Nullable
                      Object typeAnnotationsShould() {
                      }
                  }
                  """
              )
            );
        }
    }
}
