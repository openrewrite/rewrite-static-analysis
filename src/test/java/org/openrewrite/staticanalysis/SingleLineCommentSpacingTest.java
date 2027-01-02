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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.golang.Assertions.go;
import static org.openrewrite.java.Assertions.java;

class SingleLineCommentSpacingTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new SingleLineCommentSpacing());
    }

    @DocumentExample
    @Test
    void addsSpaceAfterDoubleSlash() {
        rewriteRun(
            //language=java
            java(
                """
                class Test {
                    void method() {
                        //Hello
                        int a = 1;
                    }
                }
                """,
                """
                class Test {
                    void method() {
                        // Hello
                        int a = 1;
                    }
                }
                """
            )
        );
    }

    @Test
    void keepsGoDirectives() {
        rewriteRun(
            //language=go
            go(
                """
                //go:build linux

                package main

                //go:generate stringer -type=Pill

                //Adds one.
                //
                //go:noinline
                func next(a int) int {
                	return a + 1
                }
                """,
                """
                //go:build linux

                package main

                //go:generate stringer -type=Pill

                // Adds one.
                //
                //go:noinline
                func next(a int) int {
                	return a + 1
                }
                """
            )
        );
    }

    @Test
    void addsSpaceToJavaCommentWithColon() {
        rewriteRun(
            //language=java
            java(
                """
                class Test {
                    //todo:later
                    int a;
                }
                """,
                """
                class Test {
                    // todo:later
                    int a;
                }
                """
            )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doesNotChangeAlreadyCorrectComment() {
            rewriteRun(
                //language=java
                java(
                    """
                    class Test {
                        void method() {
                            // Hello
                            int a = 1;
                        }
                    }
                    """
                )
            );
        }

        @Test
        void doesNotChangeBlockComment() {
            rewriteRun(
                //language=java
                java(
                    """
                    class Test {
                        void method() {
                            /*message*/
                            int a = 1;
                        }
                    }
                    """
                )
            );
        }

        @Test
        void doesNotChangeBlockCommentDivider() {
            rewriteRun(
                //language=java
                java(
                    """
                    class Test {
                        /****divider****/
                        void method() {
                        }
                    }
                    """
                )
            );
        }

        @Test
        void skipsLanguageComment() {
            rewriteRun(
                //language=java
                java(
                    """
                    class Test {
                        void method() {
                            //language=java
                            int a = 1;
                        }
                    }
                    """
                )
            );
        }

        @Test
        void skipsNoinspectionComment() {
            rewriteRun(
                //language=java
                java(
                    """
                    class Test {
                        @SuppressWarnings("unchecked")
                        void method() {
                            //noinspection unchecked
                            int a = 1;
                        }
                    }
                    """
                )
            );
        }

        @Test
        void skipsRegionComments() {
            rewriteRun(
                //language=java
                java(
                    """
                    class Test {
                        //region MyRegion
                        void method() {
                        }
                        //endregion
                    }
                    """
                )
            );
        }
    }

    @Test
    void keepsJBangDirectives() {
        rewriteRun(
            //language=java
            java(
                """
                //JAVA 17+
                //DEPS info.picocli:picocli:4.6.3
                //SOURCES Other.java
                //PREVIEW

                //JAVADOC is missing
                class Test {
                }
                """,
                """
                //JAVA 17+
                //DEPS info.picocli:picocli:4.6.3
                //SOURCES Other.java
                //PREVIEW

                // JAVADOC is missing
                class Test {
                }
                """
            )
        );
    }
}
