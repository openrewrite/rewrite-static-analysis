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

class RemoveCallsToSystemGcTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveCallsToSystemGc());
    }

    @DocumentExample
    @Test
    void noGc() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public static String gc() {
                                       return "here gc stands for good call";
                                    }

                                    public static void main(String[] args) {
                                        gc();
                                        System.gc();
                                        if (1 > 0) {
                                            System.gc();
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    public static String gc() {
                                       return "here gc stands for good call";
                                    }

                                    public static void main(String[] args) {
                                        gc();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void cleanUpOnlyWhatTheRemovalEmptied() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void unrelated(boolean b) {
                                        synchronized (this) {
                                        }
                                        if (b) {
                                        }
                                    }

                                    void m(boolean low, java.util.Iterator<String> it) {
                                        if (low) {
                                            System.gc();
                                        }
                                        if (it.hasNext()) {
                                            Runtime.getRuntime().gc();
                                        }
                                        {
                                            System.gc();
                                        }
                                    }
                                }
                                """,
                        """
                                class A {
                                    void unrelated(boolean b) {
                                        synchronized (this) {
                                        }
                                        if (b) {
                                        }
                                    }

                                    void m(boolean low, java.util.Iterator<String> it) {
                                        if (it.hasNext()) {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceSoleBodyStatementWithEmptyBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                class A {
                                    void m(boolean low, boolean d, List<String> c) {
                                        if (low) System.gc();
                                        c.clear();
                                        if (d) System.gc(); else c.clear();
                                        while (d) Runtime.getRuntime().gc();
                                        Runnable r = () -> System.gc();
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                class A {
                                    void m(boolean low, boolean d, List<String> c) {
                                        c.clear();
                                        if (d) {} else c.clear();
                                        while (d) {}
                                        Runnable r = () -> {};
                                    }
                                }
                                """
                )
        );
    }
}
