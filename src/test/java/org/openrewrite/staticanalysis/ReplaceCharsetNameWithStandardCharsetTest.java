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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import static java.util.Collections.emptyList;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.javaVersion;

@SuppressWarnings({"CharsetObjectCanBeUsed", "ResultOfMethodCallIgnored"})
class ReplaceCharsetNameWithStandardCharsetTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new ReplaceCharsetNameWithStandardCharset());
    }

    @DocumentExample
    @Test
    void replaceNameInEachCall() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.*;

              class Test {
                  byte[] encode(String s) throws IOException {
                      return s.getBytes("UTF-8");
                  }

                  String decode(byte[] bytes) throws IOException {
                      return new String(bytes, "UTF-8") + new String(bytes, 0, 10, "ISO-8859-1");
                  }

                  Reader reader(InputStream in) throws IOException {
                      return new BufferedReader(new InputStreamReader(in, "UTF-16"));
                  }

                  Writer writer(OutputStream out) throws IOException {
                      return new OutputStreamWriter(out, "US-ASCII");
                  }
              }
              """,
            """
              import java.io.*;

              import static java.nio.charset.StandardCharsets.*;

              class Test {
                  byte[] encode(String s) throws IOException {
                      return s.getBytes(UTF_8);
                  }

                  String decode(byte[] bytes) throws IOException {
                      return new String(bytes, UTF_8) + new String(bytes, 0, 10, ISO_8859_1);
                  }

                  Reader reader(InputStream in) throws IOException {
                      return new BufferedReader(new InputStreamReader(in, UTF_16));
                  }

                  Writer writer(OutputStream out) throws IOException {
                      return new OutputStreamWriter(out, US_ASCII);
                  }
              }
              """
          )
        );
    }

    @Test
    void aliasesInAnyCase() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;

              class Test {
                  void test(String s) throws UnsupportedEncodingException {
                      s.getBytes("utf-8");
                      s.getBytes("UTF8");
                      s.getBytes("ASCII");
                      s.getBytes("ISO8859-1");
                      s.getBytes("latin1");
                  }
              }
              """,
            """
              import java.io.UnsupportedEncodingException;

              import static java.nio.charset.StandardCharsets.*;

              class Test {
                  void test(String s) throws UnsupportedEncodingException {
                      s.getBytes(UTF_8);
                      s.getBytes(UTF_8);
                      s.getBytes(US_ASCII);
                      s.getBytes(ISO_8859_1);
                      s.getBytes(ISO_8859_1);
                  }
              }
              """
          )
        );
    }

    @Test
    void nameOfStandardCharset() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;
              import java.nio.charset.StandardCharsets;

              import static java.nio.charset.StandardCharsets.US_ASCII;

              class Test {
                  String test(String s) throws UnsupportedEncodingException {
                      return new String(s.getBytes(StandardCharsets.UTF_8.name()), US_ASCII.name());
                  }
              }
              """,
            """
              import java.io.UnsupportedEncodingException;
              import java.nio.charset.StandardCharsets;

              import static java.nio.charset.StandardCharsets.US_ASCII;

              class Test {
                  String test(String s) throws UnsupportedEncodingException {
                      return new String(s.getBytes(StandardCharsets.UTF_8), US_ASCII);
                  }
              }
              """
          )
        );
    }

    @Test
    void qualifyConstantWhenNameIsTaken() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;

              class Test {
                  static final String UTF_8 = "UTF-8";

                  byte[] encode(String s) throws UnsupportedEncodingException {
                      return s.getBytes("UTF-8");
                  }
              }
              """,
            """
              import java.io.UnsupportedEncodingException;
              import java.nio.charset.StandardCharsets;

              class Test {
                  static final String UTF_8 = "UTF-8";

                  byte[] encode(String s) throws UnsupportedEncodingException {
                      return s.getBytes(StandardCharsets.UTF_8);
                  }
              }
              """
          )
        );
    }

    @Test
    void qualifyConstantWhenNameIsInherited() {
        rewriteRun(
          //language=java
          java(
            """
              interface Constants {
                  String UTF_8 = "UTF-8";
              }
              """
          ),
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;

              class Test implements Constants {
                  byte[] encode(String s) throws UnsupportedEncodingException {
                      return s.getBytes("UTF-8");
                  }
              }
              """,
            """
              import java.io.UnsupportedEncodingException;
              import java.nio.charset.StandardCharsets;

              class Test implements Constants {
                  byte[] encode(String s) throws UnsupportedEncodingException {
                      return s.getBytes(StandardCharsets.UTF_8);
                  }
              }
              """
          )
        );
    }

    @Test
    void qualifyConstantWhenStandardCharsetsIsImported() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;
              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Test {
                  Charset charset = StandardCharsets.UTF_8;

                  byte[] encode(String s) throws UnsupportedEncodingException {
                      return s.getBytes("UTF-8");
                  }
              }
              """,
            """
              import java.io.UnsupportedEncodingException;
              import java.nio.charset.Charset;
              import java.nio.charset.StandardCharsets;

              class Test {
                  Charset charset = StandardCharsets.UTF_8;

                  byte[] encode(String s) throws UnsupportedEncodingException {
                      return s.getBytes(StandardCharsets.UTF_8);
                  }
              }
              """
          )
        );
    }

    @Test
    void unwrapTryThatReturns() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UncheckedIOException;
              import java.io.UnsupportedEncodingException;

              class Test {
                  byte[] encode(String s) {
                      try {
                          return s.getBytes("UTF-8");
                      } catch (UnsupportedEncodingException e) {
                          throw new RuntimeException(e);
                      }
                  }

                  String decode(byte[] bytes) {
                      try {
                          return new String(bytes, "UTF-8");
                      } catch (UnsupportedEncodingException e) {
                          throw new UncheckedIOException(e);
                      }
                  }
              }
              """,
            """
              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  byte[] encode(String s) {
                      return s.getBytes(UTF_8);
                  }

                  String decode(byte[] bytes) {
                      return new String(bytes, UTF_8);
                  }
              }
              """
          )
        );
    }

    @Test
    void unwrapTryThatAssigns() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;

              class Test {
                  int length(String s) {
                      byte[] bytes;

                      // Encode first
                      try {
                          // always supported
                          bytes = s.getBytes("UTF-8");
                          if (bytes.length == 0) {
                              return -1;
                          }
                      } catch (UnsupportedEncodingException e) {
                          // Can't happen
                          bytes = s.getBytes();
                      }
                      return bytes.length;
                  }
              }
              """,
            """
              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  int length(String s) {
                      byte[] bytes;

                      // Encode first
                      // always supported
                      bytes = s.getBytes(UTF_8);
                      if (bytes.length == 0) {
                          return -1;
                      }
                      return bytes.length;
                  }
              }
              """
          )
        );
    }

    @Test
    void keepWildcardImport() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.*;

              class Test {
                  void test(OutputStream out, String s) throws IOException {
                      byte[] bytes = null;
                      try {
                          bytes = s.getBytes("UTF-8");
                      } catch (UnsupportedEncodingException e) {
                          e.printStackTrace();
                      }
                      out.write(bytes);
                  }
              }
              """,
            """
              import java.io.*;

              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  void test(OutputStream out, String s) throws IOException {
                      byte[] bytes = null;
                      bytes = s.getBytes(UTF_8);
                      out.write(bytes);
                  }
              }
              """
          )
        );
    }

    @Test
    void unwrapTryInLambda() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;
              import java.util.function.Function;

              class Test {
                  Function<String, byte[]> encoder = s -> {
                      try {
                          return s.getBytes("UTF-8");
                      } catch (UnsupportedEncodingException e) {
                          throw new IllegalStateException(e);
                      }
                  };
              }
              """,
            """
              import java.util.function.Function;

              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  Function<String, byte[]> encoder = s -> {
                      return s.getBytes(UTF_8);
                  };
              }
              """
          )
        );
    }

    @Test
    void removeOnlyTheUnreachableCatch() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;
              import java.security.MessageDigest;
              import java.security.NoSuchAlgorithmException;

              class Test {
                  byte[] md5(String s) {
                      try {
                          return MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
                      } catch (NoSuchAlgorithmException e) {
                          throw new RuntimeException("no MD5", e);
                      } catch (UnsupportedEncodingException e) {
                          throw new RuntimeException("no UTF-8", e);
                      }
                  }

                  byte[] sha1(String s) {
                      try {
                          return MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"));
                      } catch (NoSuchAlgorithmException | UnsupportedEncodingException e) {
                          throw new RuntimeException(e);
                      }
                  }
              }
              """,
            """
              import java.security.MessageDigest;
              import java.security.NoSuchAlgorithmException;

              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  byte[] md5(String s) {
                      try {
                          return MessageDigest.getInstance("MD5").digest(s.getBytes(UTF_8));
                      } catch (NoSuchAlgorithmException e) {
                          throw new RuntimeException("no MD5", e);
                      }
                  }

                  byte[] sha1(String s) {
                      try {
                          return MessageDigest.getInstance("SHA-1").digest(s.getBytes(UTF_8));
                      } catch (NoSuchAlgorithmException e) {
                          throw new RuntimeException(e);
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void removeCatchBeforeFinally() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.UnsupportedEncodingException;

              class Test {
                  void test(String s) {
                      try {
                          System.out.println(s.getBytes("UTF-8").length);
                      } catch (UnsupportedEncodingException e) {
                          e.printStackTrace();
                      } finally {
                          System.out.println("done");
                      }
                  }
              }
              """,
            """
              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  void test(String s) {
                      try {
                          System.out.println(s.getBytes(UTF_8).length);
                      } finally {
                          System.out.println("done");
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void removeCatchOfIOException() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.IOException;

              class Test {
                  byte[] encode(String s) {
                      try {
                          return s.getBytes("UTF-8");
                      } catch (IOException e) {
                          return null;
                      }
                  }
              }
              """,
            """
              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  byte[] encode(String s) {
                      return s.getBytes(UTF_8);
                  }
              }
              """
          )
        );
    }

    @Test
    void keepCatchThatIsStillReachable() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.*;
              import java.net.URLEncoder;

              class Test {
                  String readLine(InputStream in) {
                      try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
                          return reader.readLine();
                      } catch (IOException e) {
                          return null;
                      }
                  }

                  void write(OutputStream out, String s) {
                      try {
                          out.write(s.getBytes("UTF-8"));
                      } catch (UnsupportedEncodingException e) {
                          throw new IllegalStateException(e);
                      } catch (IOException e) {
                          throw new UncheckedIOException(e);
                      }
                  }

                  String urlEncode(byte[] bytes) {
                      try {
                          return URLEncoder.encode(new String(bytes, "UTF-8"), "UTF-8");
                      } catch (UnsupportedEncodingException e) {
                          throw new IllegalStateException(e);
                      }
                  }

                  byte[] encode(String s) {
                      try {
                          return s.getBytes("UTF-8");
                      } catch (Exception e) {
                          return null;
                      }
                  }
              }
              """,
            """
              import java.io.*;
              import java.net.URLEncoder;

              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  String readLine(InputStream in) {
                      try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, UTF_8))) {
                          return reader.readLine();
                      } catch (IOException e) {
                          return null;
                      }
                  }

                  void write(OutputStream out, String s) {
                      try {
                          out.write(s.getBytes(UTF_8));
                      } catch (UnsupportedEncodingException e) {
                          throw new IllegalStateException(e);
                      } catch (IOException e) {
                          throw new UncheckedIOException(e);
                      }
                  }

                  String urlEncode(byte[] bytes) {
                      try {
                          return URLEncoder.encode(new String(bytes, UTF_8), "UTF-8");
                      } catch (UnsupportedEncodingException e) {
                          throw new IllegalStateException(e);
                      }
                  }

                  byte[] encode(String s) {
                      try {
                          return s.getBytes(UTF_8);
                      } catch (Exception e) {
                          return null;
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void unwrapTryNestedInTry() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.IOException;
              import java.io.OutputStream;
              import java.io.UncheckedIOException;
              import java.io.UnsupportedEncodingException;

              class Test {
                  void test(OutputStream out, String s) {
                      try {
                          byte[] bytes;
                          try {
                              bytes = s.getBytes("UTF-8");
                          } catch (UnsupportedEncodingException e) {
                              throw new IOException(e);
                          }
                          out.write(bytes);
                      } catch (IOException e) {
                          throw new UncheckedIOException(e);
                      }
                  }
              }
              """,
            """
              import java.io.IOException;
              import java.io.OutputStream;
              import java.io.UncheckedIOException;

              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test {
                  void test(OutputStream out, String s) {
                      try {
                          byte[] bytes;
                          bytes = s.getBytes(UTF_8);
                          out.write(bytes);
                      } catch (IOException e) {
                          throw new UncheckedIOException(e);
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void superConstructorCall() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.*;

              class Test extends InputStreamReader {
                  Test(InputStream in) throws IOException {
                      super(in, "UTF-8");
                  }
              }
              """,
            """
              import java.io.*;

              import static java.nio.charset.StandardCharsets.UTF_8;

              class Test extends InputStreamReader {
                  Test(InputStream in) throws IOException {
                      super(in, UTF_8);
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void otherCharsetArguments() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      static final String UTF_8 = "UTF-8";

                      void test(String s, String charsetName) throws UnsupportedEncodingException {
                          s.getBytes(charsetName);
                          s.getBytes(UTF_8);
                          s.getBytes(System.getProperty("file.encoding"));
                          s.getBytes("windows-1252");
                          s.getBytes("no such charset");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void caughtTypeIsUnresolved() {
            rewriteRun(
              spec -> spec.typeValidationOptions(TypeValidation.none()),
              //language=java
              java(
                """
                  class Test {
                      byte[] test(String s) {
                          try {
                              return s.getBytes("UTF-8");
                          } catch (MissingException e) {
                              return null;
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void exceptionMissingFromMethodType() {
            rewriteRun(
              java(
                //language=java
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      String test(String s) {
                          try {
                              return new String(s.getBytes("UTF-8"), "UTF-8");
                          } catch (UnsupportedEncodingException e) {
                              throw new IllegalStateException(e);
                          }
                      }
                  }
                  """,
                spec -> spec.mapBeforeRecipe(cu -> (J.CompilationUnit) new JavaIsoVisitor<Integer>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, Integer p) {
                        return method.withMethodType(method.getMethodType().withThrownExceptions(emptyList()));
                    }
                }.visitNonNull(cu, 0))
              )
            );
        }

        @Test
        void overloadNewerThanJava8() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;
                  import java.net.URLEncoder;

                  class Test {
                      String test(String s) throws UnsupportedEncodingException {
                          return URLEncoder.encode(s, "UTF-8");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void statementAfterTryWouldBecomeUnreachable() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      byte[] test(String s) {
                          try {
                              return s.getBytes("UTF-8");
                          } catch (UnsupportedEncodingException e) {
                              e.printStackTrace();
                          }
                          return null;
                      }
                  }
                  """
              )
            );
        }

        @Test
        void catchBreaksOutOfEndlessLoop() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      void test(String s) {
                          while (true) {
                              try {
                                  System.out.println(s.getBytes("UTF-8").length);
                              } catch (UnsupportedEncodingException e) {
                                  break;
                              }
                          }
                          System.out.println("done");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void variableInTryIsDeclaredAgainAfterIt() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      void test(String s) {
                          try {
                              byte[] bytes = s.getBytes("UTF-8");
                              System.out.println(bytes.length);
                          } catch (UnsupportedEncodingException e) {
                              e.printStackTrace();
                          }
                          byte[] bytes = s.getBytes();
                          System.out.println(bytes.length);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void classInTryIsDeclaredAgainAfterIt() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      void test(String s) {
                          try {
                              class Local {
                              }
                              System.out.println(s.getBytes("UTF-8").length + " " + new Local());
                          } catch (UnsupportedEncodingException e) {
                              e.printStackTrace();
                          }
                          class Local {
                          }
                          System.out.println(new Local());
                      }
                  }
                  """
              )
            );
        }

        @Test
        void patternVariableInTryIsDeclaredAgainAfterIt() {
            rewriteRun(
              spec -> spec.allSources(source -> source.markers(javaVersion(17))),
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      void test(Object o) {
                          try {
                              if (!(o instanceof String text)) {
                                  return;
                              }
                              System.out.println(text.getBytes("UTF-8").length);
                          } catch (UnsupportedEncodingException e) {
                              throw new IllegalStateException(e);
                          }
                          String text = "done";
                          System.out.println(text);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void tryInSwitchCase() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      void test(int i, String s) {
                          switch (i) {
                              case 1:
                                  try {
                                      System.out.println(s.getBytes("UTF-8").length);
                                  } catch (UnsupportedEncodingException e) {
                                      e.printStackTrace();
                                  }
                                  break;
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void outerCatchDependsOnRemovedCatch() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      static class EncodingException extends Exception {
                      }

                      byte[] test(String s) {
                          try {
                              try {
                                  return s.getBytes("UTF-8");
                              } catch (UnsupportedEncodingException e) {
                                  throw new EncodingException();
                              }
                          } catch (EncodingException e) {
                              return null;
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void outerCatchDependsOnRethrow() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      byte[] test(String s) {
                          try {
                              try {
                                  return s.getBytes("UTF-8");
                              } catch (Exception e) {
                                  System.out.println("failed");
                                  throw e;
                              }
                          } catch (UnsupportedEncodingException e) {
                              return null;
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void exceptionTypeInferredFromLambda() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.UnsupportedEncodingException;

                  class Test {
                      interface Encoder<E extends Exception> {
                          byte[] encode() throws E;
                      }

                      static <E extends Exception> byte[] run(Encoder<E> encoder) throws E {
                          return encoder.encode();
                      }

                      byte[] test(String s) {
                          try {
                              return run(() -> s.getBytes("UTF-8"));
                          } catch (UnsupportedEncodingException e) {
                              return null;
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void typeVariableMayStandForCaughtException() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.IOException;

                  class Test {
                      interface Sink<E extends IOException> {
                          void write(byte[] bytes) throws E;
                      }

                      <E extends IOException> void test(Sink<E> sink, String s) {
                          try {
                              sink.write(s.getBytes("UTF-8"));
                          } catch (IOException e) {
                              e.printStackTrace();
                          }
                      }
                  }
                  """
              )
            );
        }

        @Test
        void exceptionThrownInNestedLambdaDoesNotKeepCatchReachable() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.IOException;
                  import java.util.concurrent.Callable;

                  class Test {
                      byte[] test(String s) {
                          try {
                              Callable<Void> task = () -> {
                                  throw new IOException();
                              };
                              System.out.println(task);
                              return s.getBytes("UTF-8");
                          } catch (IOException e) {
                              return null;
                          }
                      }
                  }
                  """
              )
            );
        }
    }
}
