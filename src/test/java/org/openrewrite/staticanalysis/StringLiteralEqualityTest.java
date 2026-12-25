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

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings({
        "ConstantConditions",
        "NewObjectEquality",
        "StatementWithEmptyBody",
        "LoopConditionNotUpdatedInsideLoop",
        "EqualsWithItself",
        "ResultOfMethodCallIgnored"
, "StringEquality", "StringOperationCanBeSimplified"})
class StringLiteralEqualityTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new StringLiteralEquality());
    }

    @DocumentExample
    @Test
    void stringLiteralEqualityReplacedWithEquals() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                class Test {
                                    public String getString() {
                                        return "stringy";
                                    }

                                    public void method(String str) {
                                        if (str.length() > 1 && str == "test") ;
                                        if ("test" == str) ;
                                        if ("test" == "test") ;
                                        if ("test" == new String("test")) ;
                                        if ("test" == getString());
                                        boolean flag = (str == "test");
                                        while ("test" == str) {
                                        }
                                    }

                                    public void findPeter(List<Friend> friends) {
                                        friends.stream().filter(e -> e.name == "peter");
                                    }

                                    class Friend {
                                        String name;
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                class Test {
                                    public String getString() {
                                        return "stringy";
                                    }

                                    public void method(String str) {
                                        if (str.length() > 1 && "test".equals(str)) ;
                                        if ("test".equals(str)) ;
                                        if ("test".equals("test")) ;
                                        if ("test".equals(new String("test"))) ;
                                        if ("test".equals(getString()));
                                        boolean flag = ("test".equals(str));
                                        while ("test".equals(str)) {
                                        }
                                    }

                                    public void findPeter(List<Friend> friends) {
                                        friends.stream().filter(e -> "peter".equals(e.name));
                                    }

                                    class Friend {
                                        String name;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepUnrelatedEqualsCalls() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    boolean unrelated(String s) {
                                        return s.equals("x");
                                    }

                                    boolean method(String s) {
                                        return s == "y";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    boolean unrelated(String s) {
                                        return s.equals("x");
                                    }

                                    boolean method(String s) {
                                        return "y".equals(s);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void stringLiteralEqualityReplacedWithNotEquals() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    public String getString() {
                                        return "stringy";
                                    }

                                    public void method(String str) {
                                        if (str.length() > 1 && str != "test") ;
                                        if ("test" != str) ;
                                        if ("test" != "test") ;
                                        if ("test" != new String("test")) ;
                                        if ("test" != getString());
                                        boolean flag = (str != "test");
                                        while ("test" != str) {
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    public String getString() {
                                        return "stringy";
                                    }

                                    public void method(String str) {
                                        if (str.length() > 1 && !"test".equals(str)) ;
                                        if (!"test".equals(str)) ;
                                        if (!"test".equals("test")) ;
                                        if (!"test".equals(new String("test"))) ;
                                        if (!"test".equals(getString()));
                                        boolean flag = (!"test".equals(str));
                                        while (!"test".equals(str)) {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void changeNotNeeded() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    public String getString() {
                                        return "stringy";
                                    }

                                    public void method(String str0, String str1) {
                                        if (str0 == new String("str0")) ;
                                        if (str1 != new String("str1")) ;
                                        if (str0 == str1) ;
                                        if (getString() == str0) ;
                                        if (str1 != str0) ;
                                        if (getString() != str1) ;
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class Kotlin {
        // Don't change for Kotlin because In Kotlin, `==` means structural equality and it's redundant to call equals().
        @Test
        void doNotChangeForKotlin() {
            rewriteRun(
                    kotlin(
                            """
                                    class MqttRegex() {
                                        val str: java.lang.String = java.lang.String("123")
                                        fun processToken(token: String?) {
                                            if (token == null || "" == token.trim { it <= ' ' }) {
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Nested
    class Groovy {
        // Don't change for Groovy because in Groovy, `==` means structural equality and it's redundant to call equals().
        @Test
        void doNotChangeForGroovy() {
            rewriteRun(
                    groovy(
                            """
                                    def foo(String token) {
                                        if (token == "Foo" ) {
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
