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
import org.openrewrite.Issue;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

@SuppressWarnings("ALL")
class UpperCaseLiteralSuffixesTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UpperCaseLiteralSuffixes());
    }

    @DocumentExample
    @Test
    void useUppercaseLiteralSuffix() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    long lp = 1l;
                                    Long l = 100l;
                                    Double d = 100.0d;
                                    Float f = 100f;
                                    Integer i = 0;
                                    Long l2 = 0x100000000l;
                                    String s = "hello";
                                }
                                """,
                        """
                                class Test {
                                    long lp = 1L;
                                    Long l = 100L;
                                    Double d = 100.0D;
                                    Float f = 100F;
                                    Integer i = 0;
                                    Long l2 = 0x100000000L;
                                    String s = "hello";
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2429")
    @Test
    void usesPrimitive() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    long lp = 1l;
                                    double dp = 1d;
                                    float df = 1f;
                                }
                                """,
                        """
                                class Test {
                                    long lp = 1L;
                                    double dp = 1D;
                                    float df = 1F;
                                }
                                """
                )
        );
    }

    @Test
    void useUpperCaseHexadecimalDigits() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int i = 0xff;
                                    long l = 0Xdeadbeefl;
                                    int masked = 0xff_ff;
                                    int alreadyUpperCase = 0xFF;
                                    int decimal = 255;
                                    String s = "0xff";
                                }
                                """,
                        """
                                class Test {
                                    int i = 0xFF;
                                    long l = 0xDEADBEEFL;
                                    int masked = 0xFF_FF;
                                    int alreadyUpperCase = 0xFF;
                                    int decimal = 255;
                                    String s = "0xff";
                                }
                                """
                )
        );
    }

    @Test
    void hexadecimalFloatingPointLiterals() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    double d = 0x1.aP3;
                                    float f = 0x1.bp1f;
                                }
                                """,
                        """
                                class Test {
                                    double d = 0x1.Ap3;
                                    float f = 0x1.Bp1F;
                                }
                                """
                )
        );
    }

    @Test
    void literalsOutsideOfVariableInitializers() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    long test(long l) {
                                        return test(0xab) & test(1l);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    long test(long l) {
                                        return test(0xAB) & test(1L);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotChangeOtherLiterals() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int binary = 0b1010;
                                    int octal = 0777;
                                    double exponent = 1.5e3;
                                    char c = 'f';
                                }
                                """
                )
        );
    }
}
