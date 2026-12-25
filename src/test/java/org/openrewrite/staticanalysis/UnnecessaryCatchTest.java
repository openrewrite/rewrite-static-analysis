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
import org.openrewrite.test.TypeValidation;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings("RedundantThrows")
class UnnecessaryCatchTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UnnecessaryCatch(false, false));
    }

    @DocumentExample
    @Test
    void unwrapTry() {
        rewriteRun(
                java(
                        """
                                import java.io.IOException;

                                class AnExample {
                                    void method() {
                                        try {
                                            java.util.Base64.getDecoder().decode("abc".getBytes());
                                        } catch (IOException e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """,
                        """
                                class AnExample {
                                    void method() {
                                        java.util.Base64.getDecoder().decode("abc".getBytes());
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeCatch() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;

                                class AnExample {
                                    void method() {
                                        try {
                                            java.util.Base64.getDecoder().decode("abc".getBytes());
                                        } catch (IOException e1) {
                                            System.out.println("an exception!");
                                        } catch (IllegalStateException e2) {
                                            System.out.println("another exception!");
                                        }
                                    }
                                }
                                """,
                        """
                                class AnExample {
                                    void method() {
                                        try {
                                            java.util.Base64.getDecoder().decode("abc".getBytes());
                                        } catch (IllegalStateException e2) {
                                            System.out.println("another exception!");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeFirstFromMultiCatch() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;

                                class AnExample {
                                    void method() {
                                        try {
                                            java.util.Base64.getDecoder().decode("abc".getBytes());
                                        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """,
                        """
                                class AnExample {
                                    void method() {
                                        try {
                                            java.util.Base64.getDecoder().decode("abc".getBytes());
                                        } catch (IllegalArgumentException | IllegalStateException e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeMiddleFromMultiCatch() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;

                                class AnExample {
                                    void method() {
                                        try {
                                            java.util.Base64.getDecoder().decode("abc".getBytes());
                                        } catch (IllegalArgumentException | IllegalStateException | IOException e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """,
                        """
                                class AnExample {
                                    void method() {
                                        try {
                                            java.util.Base64.getDecoder().decode("abc".getBytes());
                                        } catch (IllegalArgumentException | IllegalStateException e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeMultiCatch() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;
                                import java.sql.SQLException;

                                class AnExample {
                                    void method() {
                                        try {
                                            java.util.Base64.getDecoder().decode("abc".getBytes());
                                        } catch (IOException | SQLException e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """,
                        """
                                class AnExample {
                                    void method() {
                                        java.util.Base64.getDecoder().decode("abc".getBytes());
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeJavaLangException() {
        rewriteRun(
                spec -> spec.recipe(new UnnecessaryCatch(true, false)),
                //language=java
                java(
                        """
                                class Scratch {
                                    void method() {
                                        try {
                                            throw new RuntimeException();
                                        } catch (Exception e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """,
                        """
                                class Scratch {
                                    void method() {
                                        throw new RuntimeException();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeJavaLangThrowable() {
        rewriteRun(
                spec -> spec.recipe(new UnnecessaryCatch(false, true)),
                //language=java
                java(
                        """
                                class Scratch {
                                    void method() {
                                        try {
                                            throw new RuntimeException();
                                        } catch (Throwable e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """,
                        """
                                class Scratch {
                                    void method() {
                                        throw new RuntimeException();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeCatchForSourceDeclaredMethodWithoutThrows() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;

                                class Scratch {
                                    void foo() {}

                                    void method() {
                                        try {
                                            foo();
                                        } catch (IOException e) {
                                            System.out.println("an exception!");
                                        }
                                    }
                                }
                                """,
                        """
                                class Scratch {
                                    void foo() {}

                                    void method() {
                                        foo();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeCatchWhenNestedResourceInheritsClose() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.DataInputStream;
                                import java.io.IOException;
                                import java.io.InputStream;

                                class Scratch {
                                    void method(InputStream in) {
                                        try {
                                            try (DataInputStream d = new DataInputStream(in)) {
                                                d.readInt();
                                            } catch (IOException e) {
                                                // Handled
                                            }
                                        } catch (ClassNotFoundException e) {
                                            // Never thrown
                                        }
                                    }
                                }
                                """,
                        """
                                import java.io.DataInputStream;
                                import java.io.IOException;
                                import java.io.InputStream;

                                class Scratch {
                                    void method(InputStream in) {
                                        try (DataInputStream d = new DataInputStream(in)) {
                                            d.readInt();
                                        } catch (IOException e) {
                                            // Handled
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doNotRemoveRuntimeException() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class AnExample {
                                        void method() {
                                            try {
                                                java.util.Base64.getDecoder().decode("abc".getBytes());
                                            } catch (IllegalStateException e) {
                                                System.out.println("an exception!");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveThrownException() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    class AnExample {
                                        void method() {
                                            try {
                                                fred();
                                            } catch (IOException e) {
                                                System.out.println("an exception!");
                                            }
                                        }

                                        void fred() throws IOException {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveThrownExceptionFromConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    class AnExample {
                                        void method() {
                                            try {
                                                new Fred();
                                            } catch (IOException e) {
                                                System.out.println("an exception!");
                                            }
                                        }

                                        static class Fred {
                                            Fred() throws IOException {}
                                        }

                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveJavaLangException() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Scratch {
                                        void method() {
                                            try {
                                                throw new RuntimeException();
                                            } catch (Exception e) {
                                                System.out.println("an exception!");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1002")
        @Test
        void doNotRemoveJavaLangExceptionCoveringCheckedException() {
            rewriteRun(
                    spec -> spec.recipe(new UnnecessaryCatch(true, false)),
                    //language=java
                    java(
                            """
                                    import java.io.FileInputStream;

                                    class Scratch {
                                        void method() {
                                            try {
                                                new FileInputStream("something");
                                            } catch (Exception e) {
                                                System.out.println("an exception!");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1002")
        @Test
        void doNotRemoveJavaLangThrowableCoveringCheckedException() {
            rewriteRun(
                    spec -> spec.recipe(new UnnecessaryCatch(false, true)),
                    //language=java
                    java(
                            """
                                    import java.io.FileInputStream;

                                    class Scratch {
                                        void method() {
                                            try {
                                                new FileInputStream("something");
                                            } catch (Throwable t) {
                                                System.out.println("an exception!");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveJavaLangThrowable() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Scratch {
                                        void method() {
                                            try {
                                                throw new RuntimeException();
                                            } catch (Throwable e) {
                                                System.out.println("an exception!");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveCatchOfThrownException() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Scratch {
                                        void method() {
                                            try {
                                                throw new ClassNotFoundException();
                                            } catch (ClassNotFoundException e) {
                                                // Caught
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveCatchForCloseOnTryWithResources() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;
                                    import java.io.StringWriter;

                                    class Scratch {
                                        void method() {
                                            try (StringWriter sw = new StringWriter()) {
                                            } catch (IOException e) {
                                                // Caught on .close()
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/677")
        @Test
        void doNotRemoveCatchForCloseOnNestedTryWithResources() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.ByteArrayOutputStream;
                                    import java.io.IOException;

                                    class Scratch {
                                        void method() {
                                            try {
                                                try (ByteArrayOutputStream os = new ByteArrayOutputStream()) {
                                                    os.write(1);
                                                }
                                            } catch (IOException e) {
                                                throw new RuntimeException(e);
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/677")
        @Test
        void doNotRemoveMultiCatchForCloseOnNestedTryWithResources() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import javax.xml.transform.Transformer;
                                    import javax.xml.transform.TransformerException;
                                    import javax.xml.transform.stream.StreamResult;
                                    import javax.xml.transform.stream.StreamSource;
                                    import java.io.ByteArrayOutputStream;
                                    import java.io.IOException;

                                    class Scratch {
                                        static String transform(Transformer transformer, StreamSource text) {
                                            try {
                                                try (ByteArrayOutputStream os = new ByteArrayOutputStream()) {
                                                    transformer.transform(text, new StreamResult(os));
                                                    return os.toString();
                                                }
                                            } catch (IOException | TransformerException e) {
                                                throw new RuntimeException(e);
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveCatchForConstructorThatThrows() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.jar.JarFile;
                                    import java.util.zip.ZipException;

                                    class Scratch {
                                        JarFile method(String name) {
                                            try {
                                                return new JarFile(name); // throws IOException
                                            } catch (ZipException e) { // extends IOException
                                                // Catches subset
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveCatchForWiderCatch() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;
                                    import java.io.FileNotFoundException;

                                    class Scratch {
                                        void foo() throws FileNotFoundException {} // extends IOException

                                        void method(String name) {
                                            try {
                                                foo();
                                            } catch (IOException e) {
                                                // Catches FileNotFoundException
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveCatchOnMethodChain() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;
                                    import java.net.InetAddress;

                                    class Scratch {
                                        void method(String name) {
                                            String host;
                                            try {
                                                host = InetAddress.getLocalHost().getCanonicalHostName();
                                            } catch (IOException ignore) {
                                                host = "ignored";
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveCatchWhenTryBodyHasUnresolvedInvocation() {
            rewriteRun(
                    // The input deliberately contains code that does not resolve, so parts of it have no type.
                    spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false).methodDeclarations(false)),
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    class Scratch {
                                        void method(Unresolved u) {
                                            try {
                                                u.doSomething();
                                            } catch (IOException e) {
                                                System.out.println("an exception!");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeKotlinSources() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    class A {
                                        fun waitFor(ms: Long) {
                                            try {
                                                Thread.sleep(ms)
                                            } catch (e: InterruptedException) {
                                                // Nothing we can do here
                                            }
                                        }
                                    }
                                    """
                    ),

                    // A try expression admits no unwrap at all: a `try` with neither catch nor finally is invalid Kotlin.
                    //language=kotlin
                    kotlin(
                            """
                                    import java.text.NumberFormat
                                    import java.text.ParseException

                                    class B {
                                        fun parse(s: String) =
                                            try {
                                                NumberFormat.getInstance().parse(s)
                                            } catch (ignore: ParseException) {
                                                null
                                            }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveCatchWhenCalleeThrowsUnresolvedType() {
            rewriteRun(
                    // The input refers to `Unresolved`, which is not on the classpath, so it has no type.
                    spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false)),
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    class Scratch {
                                        void foo() throws Unresolved {}

                                        void method() {
                                            try {
                                                foo();
                                            } catch (IOException e) {
                                                System.out.println("an exception!");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
