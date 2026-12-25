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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.golang.Assertions.go;
import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.javascript.Assertions.typescript;
import static org.openrewrite.kotlin.Assertions.kotlin;
import static org.openrewrite.python.Assertions.python;

@SuppressWarnings("SelfAssignment")
class RemoveSelfAssignmentTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveSelfAssignment());
    }

    @DocumentExample
    @Test
    void removeSelfAssignment() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void test(int x) {
                                        x = x;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test(int x) {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeSelfAssignmentOfField() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int x;
                                    void test() {
                                        this.x = this.x;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int x;
                                    void test() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeSelfAssignmentPreservingSurroundingStatements() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void test(int x) {
                                        System.out.println("before");
                                        x = x;
                                        System.out.println("after");
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test(int x) {
                                        System.out.println("before");
                                        System.out.println("after");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeSelfAssignmentKotlin() {
        rewriteRun(
                //language=kotlin
                kotlin(
                        """
                                fun test(a: Int) {
                                    var x = a
                                    x = x
                                }
                                """,
                        """
                                fun test(a: Int) {
                                    var x = a
                                }
                                """
                )
        );
    }

    @Test
    void removeSelfAssignmentGroovy() {
        rewriteRun(
                //language=groovy
                groovy(
                        """
                                void test(int x) {
                                    println("before")
                                    x = x
                                    println("after")
                                }
                                """,
                        """
                                void test(int x) {
                                    println("before")
                                    println("after")
                                }
                                """
                )
        );
    }

    @Test
    void removeSelfAssignmentTypeScript() {
        rewriteRun(
                //language=typescript
                typescript(
                        """
                                function test(x: number) {
                                    x = x;
                                }
                                """,
                        """
                                function test(x: number) {
                                }
                                """
                )
        );
    }

    @Test
    void removeSelfAssignmentPython() {
        rewriteRun(
                //language=python
                python(
                        """
                                x = 1
                                x = x
                                print(x)
                                """,
                        """
                                x = 1
                                print(x)
                                """
                )
        );
    }

    @Test
    void removeSelfAssignmentGo() {
        rewriteRun(
                //language=go
                go(
                        """
                                package main

                                type Profile struct {
                                    Name string
                                }

                                func normalize(profile *Profile) {
                                    profile.Name = profile.Name
                                    trimName(profile)
                                }

                                func trimName(profile *Profile) {}
                                """,
                        """
                                package main

                                type Profile struct {
                                    Name string
                                }

                                func normalize(profile *Profile) {
                                    trimName(profile)
                                }

                                func trimName(profile *Profile) {}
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
                                class A {
                                    int x;
                                    void m(boolean d, int y) {
                                        if (d) x = x; else x = y;
                                        for (int i = 0; i < y; i++) x = x;
                                        for (x = x; x < y; x++, x = x) {}
                                    }
                                }
                                """,
                        """
                                class A {
                                    int x;
                                    void m(boolean d, int y) {
                                        if (d) {} else x = y;
                                        for (int i = 0; i < y; i++) {}
                                        for (; x < y; x++) {}
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doNotChangeFieldAssignedFromParameter() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int x;
                                        void test(int x) {
                                            this.x = x;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeDifferentVariables() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        void test(int x, int y) {
                                            x = y;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeCompoundAssignment() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        void test(int x) {
                                            x += x;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/953")
        @Test
        void doNotChangeFieldAssignedFromParameterGroovy() {
            rewriteRun(
                    //language=groovy
                    groovy(
                            """
                                    class Test {
                                        private final boolean readOnly

                                        Test(boolean readOnly) {
                                            this.readOnly = readOnly
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/953")
        @Test
        void doNotChangeFieldAssignedFromParameterWithoutTypeAttribution() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        private final int x;

                                        Test(int x) {
                                            this.x = x;
                                        }
                                    }
                                    """,
                            spec -> spec.mapBeforeRecipe(cu -> (J.CompilationUnit) new JavaIsoVisitor<Integer>() {
                                @Override
                                public J.Identifier visitIdentifier(J.Identifier identifier, Integer p) {
                                    return identifier.withFieldType(null).withType(null);
                                }
                            }.visitNonNull(cu, 0))
                    )
            );
        }

        @Test
        void doNotRemoveSelfAssignmentInExpressionPosition() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        int x;
                                        int m(int n) {
                                            return switch (n) {
                                                case 1 -> x = x;
                                                default -> x;
                                            };
                                        }
                                        int m() {
                                            return x = x;
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
