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
import static org.openrewrite.scala.Assertions.scala;

class AvoidBoxedBooleanExpressionsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new AvoidBoxedBooleanExpressions());
    }

    @DocumentExample
    @Test
    void guardAgainstNpe() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    Boolean b;
                                    int test() {
                                        if (b) {
                                            return 1;
                                        } else {
                                            return 2;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    Boolean b;
                                    int test() {
                                        if (Boolean.TRUE.equals(b)) {
                                            return 1;
                                        } else {
                                            return 2;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void unaryNotInIfCondition() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    boolean test(Boolean b) {
                                        if (!b) return false;
                                        return true;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    boolean test(Boolean b) {
                                        if (!Boolean.TRUE.equals(b)) return false;
                                        return true;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void guardAgainstNpeUnaryExpressions() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int test(Boolean b) {
                                        if (!b) {
                                            return 0;
                                        } else if (isTrue(b)) {
                                            return 1;
                                        }
                                        return -1;
                                    }
                                    Boolean isTrue(Boolean b) {
                                        return b != null && b.equals(true);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int test(Boolean b) {
                                        if (!Boolean.TRUE.equals(b)) {
                                            return 0;
                                        } else if (Boolean.TRUE.equals(isTrue(b))) {
                                            return 1;
                                        }
                                        return -1;
                                    }
                                    Boolean isTrue(Boolean b) {
                                        return b != null && b.equals(true);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void boxedBooleansInTernaryExpressions() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String whatToGet(Boolean forThing1) {
                                        return forThing1 ? "a fish" : "a bowl";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String whatToGet(Boolean forThing1) {
                                        return Boolean.TRUE.equals(forThing1) ? "a fish" : "a bowl";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void negatedMethodResultInIfCondition() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    Boolean hasPermission(String user) {
                                        return null;
                                    }
                                    String delete(String user) {
                                        if (!hasPermission(user)) {
                                            throw new SecurityException("denied");
                                        }
                                        return "deleted";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    Boolean hasPermission(String user) {
                                        return null;
                                    }
                                    String delete(String user) {
                                        if (!Boolean.TRUE.equals(hasPermission(user))) {
                                            throw new SecurityException("denied");
                                        }
                                        return "deleted";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void negatedBoxedBooleanInTernaryCondition() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String upload(Boolean succeeded) {
                                        return !succeeded ? "failed" : "completed";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String upload(Boolean succeeded) {
                                        return !Boolean.TRUE.equals(succeeded) ? "failed" : "completed";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void groovyNegationKeepsGroovyTruth() {
        rewriteRun(
                //language=groovy
                groovy(
                        """
                                class Test {
                                    int test(Boolean b) {
                                        if (b) {
                                            return 1
                                        }
                                        if (!b) {
                                            return 2
                                        }
                                        return 3
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int test(Boolean b) {
                                        if (Boolean.TRUE.equals(b)) {
                                            return 1
                                        }
                                        if (!Boolean.TRUE.equals(b)) {
                                            return 2
                                        }
                                        return 3
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/953")
        @Test
        void doNotChangeUnaryOutsideControlExpression() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        boolean test(Boolean b) {
                                            boolean x = !b;
                                            return x;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeConditionalAndOperands() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int test(Boolean b) {
                                            if (b != null && !b) {
                                                return 0;
                                            }
                                            if (b != null && b) {
                                                return 1;
                                            }
                                            return 2;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeScala() {
            rewriteRun(
                    //language=scala
                    scala(
                            """
                                    class Test {
                                      def test(s: String): Int = {
                                        if (java.lang.Boolean.valueOf(s)) {
                                          return 1
                                        }
                                        if (!java.lang.Boolean.valueOf(s)) 2 else 3
                                      }
                                    }
                                    """
                    )
            );
        }
    }
}
