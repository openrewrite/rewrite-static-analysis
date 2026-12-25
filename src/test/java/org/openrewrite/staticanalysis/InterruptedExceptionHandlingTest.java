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
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.openrewrite.DocumentExample;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings({"EmptyCatchBlock", "CatchMayIgnoreException", "InterruptedExceptionSwallowed"})
class InterruptedExceptionHandlingTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new InterruptedExceptionHandling());
    }

    @DocumentExample
    @Test
    void addInterruptToEmptyCatch() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void foo() {
                                        try {
                                            Thread.sleep(1000);
                                        } catch (InterruptedException e) {
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void foo() {
                                        try {
                                            Thread.sleep(1000);
                                        } catch (InterruptedException e) {
                                            Thread.currentThread().interrupt();
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void addInterruptBeforeExistingStatements() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void foo() {
                                        try {
                                            Thread.sleep(1000);
                                        } catch (InterruptedException e) {
                                            System.out.println("interrupted");
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void foo() {
                                        try {
                                            Thread.sleep(1000);
                                        } catch (InterruptedException e) {
                                            Thread.currentThread().interrupt();
                                            System.out.println("interrupted");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void multiCatchWithInterruptedException() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;

                                class Test {
                                    void foo(java.io.InputStream in) {
                                        try {
                                            in.read();
                                            Thread.sleep(1000);
                                        } catch (IOException | InterruptedException e) {
                                            System.out.println("error");
                                        }
                                    }
                                }
                                """,
                        """
                                import java.io.IOException;

                                class Test {
                                    void foo(java.io.InputStream in) {
                                        try {
                                            in.read();
                                            Thread.sleep(1000);
                                        } catch (IOException | InterruptedException e) {
                                            if (e instanceof InterruptedException) {
                                                Thread.currentThread().interrupt();
                                            }
                                            System.out.println("error");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void interruptOnDifferentThreadDoesNotSatisfyRule() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void foo(Thread other) {
                                        try {
                                            Thread.sleep(1000);
                                        } catch (InterruptedException e) {
                                            other.interrupt();
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void foo(Thread other) {
                                        try {
                                            Thread.sleep(1000);
                                        } catch (InterruptedException e) {
                                            Thread.currentThread().interrupt();
                                            other.interrupt();
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @EnabledForJreRange(min = JRE.JAVA_25)
    @Test
    void multiCatchWithUnnamedVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.nio.file.ClosedWatchServiceException;
                                import java.nio.file.WatchService;

                                class Test {
                                    void foo(WatchService watcher) {
                                        try {
                                            watcher.take();
                                        } catch (InterruptedException | ClosedWatchServiceException _) {
                                            return;
                                        }
                                    }
                                }
                                """,
                        """
                                import java.nio.file.ClosedWatchServiceException;
                                import java.nio.file.WatchService;

                                class Test {
                                    void foo(WatchService watcher) {
                                        try {
                                            watcher.take();
                                        } catch (InterruptedException | ClosedWatchServiceException e) {
                                            if (e instanceof InterruptedException) {
                                                Thread.currentThread().interrupt();
                                            }
                                            return;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @EnabledForJreRange(min = JRE.JAVA_25)
    @Test
    void multiCatchWithUnnamedVariableAvoidsNameClash() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;

                                class Test {
                                    void foo(String e, java.io.InputStream in) {
                                        try {
                                            in.read();
                                            Thread.sleep(1000);
                                        } catch (IOException | InterruptedException _) {
                                            System.out.println(e);
                                        }
                                    }
                                }
                                """,
                        """
                                import java.io.IOException;

                                class Test {
                                    void foo(String e, java.io.InputStream in) {
                                        try {
                                            in.read();
                                            Thread.sleep(1000);
                                        } catch (IOException | InterruptedException e1) {
                                            if (e1 instanceof InterruptedException) {
                                                Thread.currentThread().interrupt();
                                            }
                                            System.out.println(e);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void kotlinClassWithPrimaryConstructorAndSupertype() {
        rewriteRun(
                //language=kotlin
                kotlin(
                        """
                                class Test(val name: String) : Runnable {
                                    override fun run() {
                                        execute {
                                            try {
                                                Thread.sleep(1000)
                                            } catch (e: InterruptedException) {
                                            }
                                        }
                                    }
                                    fun execute(block: () -> Unit) = block()
                                }
                                """,
                        """
                                class Test(val name: String) : Runnable {
                                    override fun run() {
                                        execute {
                                            try {
                                                Thread.sleep(1000)
                                            } catch (e: InterruptedException) {
                                                Thread.currentThread().interrupt()
                                            }
                                        }
                                    }
                                    fun execute(block: () -> Unit) = block()
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doNotChangeWhenInterruptAlreadyPresent() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        void foo() {
                                            try {
                                                Thread.sleep(1000);
                                            } catch (InterruptedException e) {
                                                Thread.currentThread().interrupt();
                                                System.out.println("interrupted");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeForNonInterruptedException() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    class Test {
                                        void foo() {
                                            try {
                                                System.out.println("hello");
                                            } catch (IOException e) {
                                                System.out.println("error");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeWhenInterruptExistsInMultiCatch() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    class Test {
                                        void foo() {
                                            try {
                                                Thread.sleep(1000);
                                            } catch (IOException | InterruptedException e) {
                                                if (e instanceof InterruptedException) {
                                                    Thread.currentThread().interrupt();
                                                }
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
