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
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.Tree;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.style.DefaultComesLastStyle;
import org.openrewrite.style.NamedStyles;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpec;

import java.util.List;
import java.util.Set;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.javascript.Assertions.typescript;

@SuppressWarnings({"ConstantConditions", "EnhancedSwitchMigration", "SwitchStatementWithTooFewBranches", "DefaultNotLastCaseInSwitch"})
class DefaultComesLastTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new DefaultComesLast());
    }

    @DocumentExample
    @Test
    void moveDefaultToLastAlongWithItsStatementsAndAddBreakIfNecessary() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 2:
                                                break;
                                            default:
                                                System.out.println("default");
                                                break;
                                            case 3:
                                                System.out.println("case3");
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 2:
                                                break;
                                            case 3:
                                                System.out.println("case3");
                                                break;
                                            default:
                                                System.out.println("default");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void moveDefaultToLastWhenSharedWithAnotherCaseStatement() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 2:
                                                break;
                                            case 3:
                                            default:
                                                break;
                                            case 4:
                                            case 5:
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 2:
                                                break;
                                            case 4:
                                            case 5:
                                                break;
                                            case 3:
                                            default:
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void defaultIsNotLastAndReturnsNonVoid() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    public int foo(int n) {
                                        switch (n) {
                                            default:
                                                return 2;
                                            case 1:
                                                return 1;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    public int foo(int n) {
                                        switch (n) {
                                            case 1:
                                                return 1;
                                            default:
                                                return 2;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/4")
    @Test
    void moveDefaultToLastWithFallThrough() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 2:
                                                break;
                                            default:
                                            case 3:
                                                System.out.println("case3");
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 2:
                                                break;
                                            case 3:
                                            default:
                                                System.out.println("case3");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/4")
    @Test
    void moveFallThroughBlockWithDefaultWithStatements() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 3:
                                                System.out.println("case3");
                                            default:
                                                System.out.println("default");
                                            case 4:
                                                System.out.println("case4");
                                                break;
                                            case 2:
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 2:
                                                break;
                                            case 3:
                                                System.out.println("case3");
                                            default:
                                                System.out.println("default");
                                            case 4:
                                                System.out.println("case4");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/4")
    @Test
    void moveFallThroughBlockWithDefaultWithoutStatements() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 3:
                                                System.out.println("case3");
                                            default:
                                            case 4:
                                                System.out.println("case4");
                                                break;
                                            case 2:
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int n;
                                    {
                                        switch (n) {
                                            case 1:
                                                break;
                                            case 2:
                                                break;
                                            case 3:
                                                System.out.println("case3");
                                            case 4:
                                            default:
                                                System.out.println("case4");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void breakOuterLoop() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int n;
                                    {
                                        loop: for (;;) {
                                            switch (n) {
                                                default:
                                                    break loop;
                                                case 1:
                                                case 2:
                                                    break;
                                                case 3:
                                                case 4:
                                            }
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int n;
                                    {
                                        loop: for (;;) {
                                            switch (n) {
                                                case 1:
                                                case 2:
                                                    break;
                                                case 3:
                                                case 4:
                                                    break;
                                                default:
                                                    break loop;
                                            }
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void casesContainBlocks() {
        //language=java
        rewriteRun(
                java(
                        """
                                class Test {
                                    void test (int state) {
                                        switch (state) {
                                            default:
                                            case 1: {
                                                break;
                                            }
                                            case 2:
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test (int state) {
                                        switch (state) {
                                            case 2:
                                                break;
                                            case 1:
                                            default: {
                                                break;
                                            }
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void addBreakToBlockCase() {
        //language=java
        rewriteRun(
                java(
                        """
                                class Test {
                                    void test (int state) {
                                        switch (state) {
                                            default:
                                                System.out.println();
                                                break;
                                            case 1: {
                                                System.out.println();
                                            }
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test (int state) {
                                        switch (state) {
                                            case 1: {
                                                System.out.println();
                                                break;
                                            }
                                            default:
                                                System.out.println();
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void differentIndentation() {
        //language=java
        rewriteRun(
                java(
                        """
                                class Test {
                                  void test (int state) {
                                    switch (state) {
                                      default:
                                        System.out.println();
                                        break;
                                      case 1: {
                                        System.out.println();
                                      }
                                    }
                                  }
                                }
                                """,
                        """
                                class Test {
                                  void test (int state) {
                                    switch (state) {
                                      case 1: {
                                        System.out.println();
                                        break;
                                      }
                                      default:
                                        System.out.println();
                                    }
                                  }
                                }
                                """
                )
        );
    }

    @Test
    void groupedCases() {
        //language=java
        rewriteRun(
                java(
                        """
                                class Test {
                                  void test (int state) {
                                    switch (state) {
                                      default:
                                        System.out.println();
                                        break;
                                      case 0: case 1: case 2:
                                        System.out.println();
                                    }
                                  }
                                }
                                """,
                        """
                                class Test {
                                  void test (int state) {
                                    switch (state) {
                                      case 0: case 1: case 2:
                                        System.out.println();
                                        break;
                                      default:
                                        System.out.println();
                                    }
                                  }
                                }
                                """
                )
        );
    }

    @Test
    void defaultPartOfGroupedCases() {
        //language=java
        rewriteRun(
                java(
                        """
                                class Test {
                                  void test (int state) {
                                    switch (state) {
                                      case 0: case 1: case 2: default: case 3:
                                        System.out.println();
                                        break;
                                      case 4: case 5: case 6:
                                        System.out.println();
                                    }
                                  }
                                }
                                """,
                        """
                                class Test {
                                  void test (int state) {
                                    switch (state) {
                                      case 4: case 5: case 6:
                                        System.out.println();
                                        break;
                                      case 0: case 1: case 2: case 3: default:
                                        System.out.println();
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
        void skipIfLastAndSharedWithCase() {
            rewriteRun(
                    spec -> spec.parser(
                            JavaParser.fromJavaVersion().styles(List.of(new NamedStyles(
                                    Tree.randomId(), "test", "test", "test", Set.of(),
                                    List.of(new DefaultComesLastStyle(true)))))
                    ),
                    //language=java
                    java(
                            """
                                    class Test {
                                        int n;
                                        {
                                            switch (n) {
                                                case 1:
                                                    break;
                                                case 2:
                                                default:
                                                    break;
                                                case 3:
                                                    break;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void defaultIsLastAndThrows() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int n;
                                        {
                                            switch (n) {
                                                case 1:
                                                    break;
                                                default:
                                                    throw new RuntimeException("unexpected value");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void defaultIsLastAndReturnsNonVoid() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public int foo(int n) {
                                            switch (n) {
                                                case 1:
                                                    return 1;
                                                default:
                                                    return 2;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void dontAddBreaksIfCasesArentMoving() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int n;
                                        boolean foo() {
                                            switch (n) {
                                                case 1:
                                                case 2:
                                                    System.out.println("side effect");
                                                default:
                                                    return true;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void dontRemoveExtraneousDefaultCaseBreaks() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int n;
                                        void foo() {
                                            switch (n) {
                                                default:
                                                    break;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void allCasesGroupedWithDefault() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int n;
                                        boolean foo() {
                                            switch (n) {
                                                case 1:
                                                case 2:
                                                default:
                                                    return true;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void defensivelySkipSwitchExpressionsForNow() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    enum Product {
                                        A, B, C
                                    }
                                    """,
                            SourceSpec::skip
                    ),
                    java(
                            """
                                    class Foo {
                                        int bar(Product product) {
                                            int var = 0;
                                            switch (product) {
                                                default -> var = 1;
                                                case B -> { var = 2; }
                                                case C -> { var = 3; }
                                            }
                                            return var;
                                        }
                                    }
                                    """
                    )
            );
        }

        @EnabledForJreRange(min = JRE.JAVA_21)
        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/461")
        @Test
        void exhaustiveSwitch() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    public class ExhaustiveSwitch {
                                        static int coverage(Object obj) {
                                            return switch (obj) {
                                                case String s -> s.length();
                                                case Integer i -> i;
                                                default -> 0;
                                            };
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/4")
        @Test
        void dontMoveDefaultToLastWithFallThroughAndStatements() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int n;
                                        {
                                            switch (n) {
                                                case 1:
                                                    break;
                                                case 2:
                                                    break;
                                                default:
                                                    System.out.println("default");
                                                case 3:
                                                    System.out.println("case3");
                                                case 4:
                                                    System.out.println("case4");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/4")
        @Test
        void dontMoveDefaultToLastFromMiddleWithFallThroughAndStatements() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int n;
                                        {
                                            switch (n) {
                                                case 1:
                                                    break;
                                                case 2:
                                                    break;
                                                case 3:
                                                    System.out.println("case3");
                                                default:
                                                    System.out.println("default");
                                                case 4:
                                                    System.out.println("case4");
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeNonJavaLanguages() {
            rewriteRun(
                    typescript(
                            """
                                    function test(n) {
                                        switch (n) {
                                            default:
                                                console.log("default");
                                                break;
                                            case 1:
                                                console.log("one");
                                                break;
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
