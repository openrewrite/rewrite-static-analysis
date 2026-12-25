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

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.python.Assertions.python;

@SuppressWarnings("ALL")
class SimplifyBooleanReturnTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new SimplifyBooleanReturn());
    }

    @DocumentExample
    @Test
    void simplifyBooleanReturn() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    boolean ifNoElse() {
                                        if (isOddMillis()) {
                                            return true;
                                        }
                                        return false;
                                    }

                                    static boolean isOddMillis() {
                                        boolean even = System.currentTimeMillis() % 2 == 0;
                                        if (even == true) {
                                            return false;
                                        }
                                        else {
                                            return true;
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    boolean ifNoElse() {
                                        return isOddMillis();
                                    }

                                    static boolean isOddMillis() {
                                        boolean even = System.currentTimeMillis() % 2 == 0;
                                        return !(even == true);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveBoxedConditionUnboxing() {
        rewriteRun(
                java(
                        """
                                class A {
                                    Object impliedElse(Boolean value) {
                                        if (value) {
                                            return true;
                                        }
                                        return false;
                                    }
                                    Boolean explicitElse(Boolean value) {
                                        if (value) {
                                            return true;
                                        } else {
                                            return false;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveNegatedBoxedConditionUnboxing() {
        rewriteRun(
                java(
                        """
                                class A {
                                    Object impliedElse(Boolean value) {
                                        if (!value) {
                                            return false;
                                        }
                                        return true;
                                    }
                                    Boolean explicitElse(Boolean value) {
                                        if (!value) {
                                            return false;
                                        } else {
                                            return true;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void dontSimplifyToReturnUnlessLastStatement() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public boolean absurdEquals(Object o) {
                                        if(this == o) {
                                            return true;
                                        }
                                        if(this == o) {
                                            return true;
                                        }
                                        return false;
                                    }
                                }
                                """,
                        """
                                public class A {
                                    public boolean absurdEquals(Object o) {
                                        if(this == o) {
                                            return true;
                                        }
                                        return this == o;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void nestedIfsWithNoBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public boolean absurdEquals(Object o) {
                                        if(this == o)
                                            if(this == null)
                                                return true;
                                        return false;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void dontAlterWhenElseIfPresent() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public boolean foo(int n) {
                                        if (n == 1) {
                                            return false;
                                        }
                                        else if (n == 2) {
                                            return true;
                                        }
                                        else {
                                            return false;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void dontAlterWhenElseContainsSomethingOtherThanReturn() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public boolean foo(int n) {
                                        if (n == 1) {
                                            return true;
                                        }
                                        else {
                                            System.out.println("side effect");
                                            return false;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void onlySimplifyToReturnWhenLastStatement() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.*;
                                public class A {
                                    public static boolean deepEquals(List<byte[]> l, List<byte[]> r) {
                                        for (int i = 0; i < l.size(); ++i) {
                                            if (!Arrays.equals(l.get(i), r.get(i))) {
                                                return false;
                                            }
                                        }
                                        return true;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void wrapNotReturnsOfTernaryIfConditionsInParentheses() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    Object failure;
                                    public boolean equals(Object o) {
                                        if (failure != null ? !failure.equals(this.failure) : this.failure != null) {
                                            return false;
                                        }
                                        return true;
                                    }
                                }
                                """,
                        """
                                public class A {
                                    Object failure;
                                    public boolean equals(Object o) {
                                        return !(failure != null ? !failure.equals(this.failure) : this.failure != null);
                                    }
                                }
                                """
                )
        );
    }


    @Issue("https://github.com/openrewrite/rewrite-migrate-java/pull/671#discussion_r1947004208")
    @Test
    void avoidDoubleNegation() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    boolean foo(boolean bar) {
                                        if (!bar) {
                                            return false;
                                        }
                                        return true;
                                    }
                                }
                                """,
                        """
                                public class A {
                                    boolean foo(boolean bar) {
                                        return bar;
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class RetainComments {
        @Test
        void onIfReturn() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        boolean foo(int n) {
                                            if (n == 1) {
                                                // A comment that provides important context
                                                return true;
                                            }
                                            else {
                                                return false;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void onElseBlockReturn() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        boolean foo(int n) {
                                            if (n == 1) {
                                                return true;
                                            }
                                            else {
                                                // A comment that provides important context
                                                return false;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void onElseReturn() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        boolean foo(int n) {
                                            if (n == 1) {
                                                return true;
                                            }
                                            else
                                                // A comment that provides important context
                                                return false;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void onImpliedElse() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        boolean foo(int n) {
                                            if (n == 1) {
                                                return true;
                                            }
                                            // A comment that provides important context
                                            return false;
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Test
    void pythonImpliedElse() {
        rewriteRun(
                //language=python
                python(
                        """
                                def is_ip(address):
                                    if re.match(regexp, address):
                                        return True

                                    return False
                                """
                )
        );
    }

    @Test
    void pythonInClass() {
        rewriteRun(
                //language=python
                python(
                        """
                                class A:
                                    def is_ip(self, address):
                                        if re.match(regexp, address):
                                            return True

                                        return False
                                """
                )
        );
    }
}
