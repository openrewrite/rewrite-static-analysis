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

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;

@SuppressWarnings("CharsetObjectCanBeUsed")
class UseStandardCharsetTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UseStandardCharset());
    }

    @Test
    void inheritedMemberTypeFromAnotherSourceFile() {
        rewriteRun(
          java(
            """
              package p;

              import java.nio.charset.Charset;

              class Base {
                  static class StandardCharsets {
                      static Charset UTF_8 = java.nio.charset.StandardCharsets.US_ASCII;
                  }
              }
              """,
            spec -> spec.path("p/Base.java")
          ),
          java(
            """
              package p;

              import java.nio.charset.Charset;

              class Child extends Base {
                  Charset charset() {
                      return Charset.forName("UTF-8");
                  }
              }
              """,
            """
              package p;

              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Child extends Base {
                  Charset charset() {
                      return java.nio.charset.StandardCharsets.UTF_8;
                  }
              }
              """,
            spec -> spec.path("p/Child.java")
          )
        );
    }

    @Test
    void keepGroovyStandardCharsetFieldQualifiers() {
        rewriteRun(
          groovy(
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              import static java.nio.charset.StandardCharsets.UTF_8

              class Test {
                  Charset read() {
                      StandardCharsets.UTF_8.forName("UTF-8")
                  }
                  Charset imported() {
                      UTF_8.forName("UTF-8")
                  }
              }
              """,
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              import static java.nio.charset.StandardCharsets.UTF_8

              class Test {
                  Charset read() {
                      StandardCharsets.UTF_8
                  }
                  Charset imported() {
                      StandardCharsets.UTF_8
                  }
              }
              """
          )
        );
    }

    @Test
    void keepGroovyInitializedLocalQualifier() {
        rewriteRun(
          groovy(
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              class Test {
                  Charset read() {
                      Charset value = StandardCharsets.UTF_8
                      value.forName("UTF-8")
                  }
              }
              """,
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              class Test {
                  Charset read() {
                      Charset value = StandardCharsets.UTF_8
                      StandardCharsets.UTF_8
                  }
              }
              """
          )
        );
    }

    @Test
    void preserveGroovyReassignedLocalQualifier() {
        rewriteRun(
          groovy(
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              class Test {
                  Charset read() {
                      Charset value = StandardCharsets.UTF_8
                      value = null
                      value.forName("UTF-8")
                  }
              }
              """
          )
        );
    }

    @Test
    void preserveGroovyNullableLocalQualifier() {
        rewriteRun(
          groovy(
            """
              import java.nio.charset.Charset

              class Test {
                  Charset read(Charset value) {
                      value.forName("UTF-8")
                  }
              }
              """
          )
        );
    }

    @Test
    void keepGroovyTypeAndImportedCalls() {
        rewriteRun(
          groovy(
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              import static java.nio.charset.Charset.forName

              class Test {
                  Charset read() {
                      Charset.forName("UTF-8")
                  }
                  Charset qualified() {
                      java.nio.charset.Charset.forName("UTF-8")
                  }
                  Charset imported() {
                      forName("UTF-8")
                  }
              }
              """,
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              import static java.nio.charset.Charset.forName

              class Test {
                  Charset read() {
                      StandardCharsets.UTF_8
                  }
                  Charset qualified() {
                      StandardCharsets.UTF_8
                  }
                  Charset imported() {
                      StandardCharsets.UTF_8
                  }
              }
              """
          )
        );
    }

    @Test
    void preserveGroovyGetterQualifier() {
        rewriteRun(
          groovy(
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              class Test {
                  int calls
                  Charset getCharset() {
                      calls++
                      StandardCharsets.UTF_8
                  }
                  Charset read() {
                      this.charset.forName("UTF-8")
                  }
              }
              """
          )
        );
    }

    @Test
    void preserveGroovyImplicitGetterQualifier() {
        rewriteRun(
          groovy(
            """
              import java.nio.charset.Charset
              import java.nio.charset.StandardCharsets

              class Test {
                  int calls
                  Charset getCharset() {
                      calls++
                      StandardCharsets.UTF_8
                  }
                  Charset read() {
                      charset.forName("UTF-8")
                  }
              }
              """
          )
        );
    }

    @Test
    void keepAnonymousOwnStaticQualifier() {
        rewriteRun(
          java(
            """
              import java.nio.charset.Charset;

              class Test {
                  Object make() {
                      return new Object() {
                          static Charset value;
                          Charset field = value.forName("UTF8");
                          Charset charset() {
                              return value.forName("UTF8");
                          }
                      };
                  }
              }
              """,
            """
              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Test {
                  Object make() {
                      return new Object() {
                          static Charset value;
                          Charset field = StandardCharsets.UTF_8;
                          Charset charset() {
                              return StandardCharsets.UTF_8;
                          }
                      };
                  }
              }
              """
          )
        );
    }

    @Test
    void preserveAnonymousEnclosingClassInitialization() {
        rewriteRun(
          java(
            """
              import java.nio.charset.Charset;

              class Test {
                  static int calls;
                  static Charset value = initialize();
                  static Charset initialize() {
                      calls++;
                      return null;
                  }
                  static Object make() {
                      return new Object() {
                          Charset charset() {
                              return value.forName("UTF8");
                          }
                      };
                  }
              }
              """
          )
        );
    }

    @Test
    void keepAnonymousConstructorArgumentRewrite() {
        rewriteRun(
          java(
            """
              import java.nio.charset.Charset;

              class Test {
                  static Charset value;
                  Object make() {
                      return new Helper(value.forName("UTF8")) {};
                  }
                  static class Helper {
                      Helper(Charset charset) {}
                  }
              }
              """,
            """
              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Test {
                  static Charset value;
                  Object make() {
                      return new Helper(StandardCharsets.UTF_8) {};
                  }
                  static class Helper {
                      Helper(Charset charset) {}
                  }
              }
              """
          )
        );
    }

    @DocumentExample
    @Test
    void changeCharsetForName() {
        rewriteRun(
          //language=java
          java(
            """
              import java.nio.charset.Charset;

              class Test {
                  Charset US_ASCII = Charset.forName("US-ASCII");
                  Charset ISO_8859_1 = Charset.forName("ISO-8859-1");
                  Charset UTF_8 = Charset.forName("UTF-8");
                  Charset UTF_16 = Charset.forName("UTF-16");
                  Charset UTF_16BE = Charset.forName("UTF-16BE");
                  Charset UTF_16LE = Charset.forName("UTF-16LE");
              }
              """,
            """
              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Test {
                  Charset US_ASCII = StandardCharsets.US_ASCII;
                  Charset ISO_8859_1 = StandardCharsets.ISO_8859_1;
                  Charset UTF_8 = StandardCharsets.UTF_8;
                  Charset UTF_16 = StandardCharsets.UTF_16;
                  Charset UTF_16BE = StandardCharsets.UTF_16BE;
                  Charset UTF_16LE = StandardCharsets.UTF_16LE;
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2450")
    @Test
    void convertAnyValidName() {
        rewriteRun(
          //language=java
          java(
            """
              import java.nio.charset.Charset;

              class Test {
                  Charset UTF_8_A = Charset.forName("utf-8");
                  Charset UTF_8_B = Charset.forName("utf8");
                  Charset UTF_8_C = Charset.forName("UTF8");
              }
              """,
            """
              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Test {
                  Charset UTF_8_A = StandardCharsets.UTF_8;
                  Charset UTF_8_B = StandardCharsets.UTF_8;
                  Charset UTF_8_C = StandardCharsets.UTF_8;
              }
              """
          )
        );
    }

    @Test
    void keepInertQualifiedRewrites() {
        rewriteRun(
          java(
            """
              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Test {
                  Charset value;

                  Charset local(Charset charset) {
                      return charset.forName("UTF8");
                  }

                  Charset cast(Charset charset) {
                      return ((Charset) charset).forName("UTF8");
                  }

                  Charset field() {
                      return this.value.forName("UTF8");
                  }

                  Charset standard() {
                      return StandardCharsets.US_ASCII.forName("UTF8");
                  }

                  Charset qualified() {
                      return java.nio.charset.Charset.forName("UTF8");
                  }
              }
              """,
            """
              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Test {
                  Charset value;

                  Charset local(Charset charset) {
                      return StandardCharsets.UTF_8;
                  }

                  Charset cast(Charset charset) {
                      return StandardCharsets.UTF_8;
                  }

                  Charset field() {
                      return StandardCharsets.UTF_8;
                  }

                  Charset standard() {
                      return StandardCharsets.UTF_8;
                  }

                  Charset qualified() {
                      return StandardCharsets.UTF_8;
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void preserveQualifierClassInitialization() {
            rewriteRun(
              java(
                """
                  import java.nio.charset.Charset;

                  class Test {
                      static int calls;

                      static class Holder {
                          static final Charset VALUE = create();

                          static Charset create() {
                              calls++;
                              return null;
                          }
                      }

                      Charset charset() {
                          return Holder.VALUE.forName("UTF8");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void preserveQualifierCast() {
            rewriteRun(
              java(
                """
                  import java.nio.charset.Charset;

                  class Test {
                      Charset charset(Object value) {
                          return ((Charset) value).forName("UTF8");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void preserveQualifierArrayAccess() {
            rewriteRun(
              java(
                """
                  import java.nio.charset.Charset;

                  class Test {
                      Charset charset(Charset[] values) {
                          return values[0].forName("UTF8");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void preserveVolatileQualifierRead() {
            rewriteRun(
              java(
                """
                  import java.nio.charset.Charset;

                  class Test {
                      volatile Charset value;

                      Charset charset() {
                          return value.forName("UTF8");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void preserveQualifierEvaluation() {
            rewriteRun(
              java(
                """
                  import java.nio.charset.Charset;

                  class Test {
                      static int calls;

                      static Charset touch() {
                          calls++;
                          return null;
                      }

                      Charset charset() {
                          return touch().forName("UTF8");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void notAStandardCharset() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.nio.charset.Charset;

                  class Test {
                      Charset WINDOWS_1252 = Charset.forName("Windows-1252");
                      Charset ILLEGAL_NAME = Charset.forName("no such charset");
                  }
                  """
              )
            );
        }

        // Charset name is not a compile-time constant
        @Test
        void nonConstantCharset() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.nio.charset.Charset;

                  class Test {
                      void m(String charsetName) {
                          Charset cs = Charset.forName(charsetName);
                      }
                  }
                  """
              )
            );
        }

        @SuppressWarnings("ResultOfMethodCallIgnored")
        @Test
        void doNotChangeExpressionStatement() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.nio.charset.Charset;

                  class A {
                      void foo() {
                          Charset.forName("UTF-8");
                      }
                  }
                  """
              )
            );
        }
    }
}
