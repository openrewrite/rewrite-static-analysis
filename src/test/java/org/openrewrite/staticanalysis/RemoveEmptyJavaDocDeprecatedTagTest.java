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

@Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1169")
@SuppressWarnings({"JavadocDeclaration", "DeprecatedIsStillUsed", "unused"})
class RemoveEmptyJavaDocDeprecatedTagTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveEmptyJavaDocDeprecatedTag());
    }

    @DocumentExample
    @Test
    void removeEmptyTagFromDeprecatedMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    /**
                                     * Does something.
                                     *
                                     * @deprecated
                                     */
                                    @Deprecated
                                    void method() {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    /**
                                     * Does something.
                                     */
                                    @Deprecated
                                    void method() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeJavadocThatOnlyHadTheEmptyTag() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    /**
                                     * @deprecated
                                     */
                                    @Deprecated
                                    void method() {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    @Deprecated
                                    void method() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeEmptyTagFollowedByOtherTags() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    /**
                                     * Does something.
                                     * @deprecated
                                     * @param arg the argument
                                     */
                                    @Deprecated
                                    void method(int arg) {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    /**
                                     * Does something.
                                     * @param arg the argument
                                     */
                                    @Deprecated
                                    void method(int arg) {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepBlankLineAfterRemovedTag() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    /**
                                     * Does something.
                                     * @deprecated
                                     *
                                     * @param arg the argument
                                     */
                                    @Deprecated
                                    void method(int arg) {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    /**
                                     * Does something.
                                     *
                                     * @param arg the argument
                                     */
                                    @Deprecated
                                    void method(int arg) {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeEmptyTagBetweenBlankLines() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    /**
                                     * Does something.
                                     *
                                     * @deprecated
                                     *
                                     * @param arg the argument
                                     */
                                    @Deprecated
                                    void method(int arg) {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    /**
                                     * Does something.
                                     *
                                     * @param arg the argument
                                     */
                                    @Deprecated
                                    void method(int arg) {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeEmptyTagFromDeprecatedClassAndField() {
        rewriteRun(
                //language=java
                java(
                        """
                                /**
                                 * A class.
                                 * @deprecated
                                 */
                                @Deprecated
                                class Test {
                                    /**
                                     * A field.
                                     * @deprecated
                                     */
                                    @Deprecated
                                    int field;
                                }
                                """,
                        """
                                /**
                                 * A class.
                                 */
                                @Deprecated
                                class Test {
                                    /**
                                     * A field.
                                     */
                                    @Deprecated
                                    int field;
                                }
                                """
                )
        );
    }

    @Test
    void removeEmptyTagFromDeprecatedEnumConstants() {
        rewriteRun(
                //language=java
                java(
                        """
                                enum Test {
                                    /**
                                     * First.
                                     * @deprecated
                                     */
                                    @Deprecated
                                    FIRST,
                                    /**
                                     * Second.
                                     * @deprecated
                                     */
                                    @Deprecated
                                    SECOND
                                }
                                """,
                        """
                                enum Test {
                                    /**
                                     * First.
                                     */
                                    @Deprecated
                                    FIRST,
                                    /**
                                     * Second.
                                     */
                                    @Deprecated
                                    SECOND
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {
        @Test
        void tagWithDescription() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        /**
                                         * @deprecated use {@link #other()} instead
                                         */
                                        @Deprecated
                                        void method() {
                                        }

                                        void other() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void withoutDeprecatedAnnotation() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        /**
                                         * Does something.
                                         * @deprecated
                                         */
                                        void method() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void memberOfDeprecatedClassWithoutAnnotation() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    @Deprecated
                                    class Test {
                                        /**
                                         * Does something.
                                         * @deprecated
                                         */
                                        void method() {
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
