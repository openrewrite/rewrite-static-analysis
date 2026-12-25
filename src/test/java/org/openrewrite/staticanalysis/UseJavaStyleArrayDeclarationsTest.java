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

@SuppressWarnings("CStyleArrayDeclaration")
class UseJavaStyleArrayDeclarationsTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UseJavaStyleArrayDeclarations());
    }

    @DocumentExample
    @Test
    void javaStyleArrayForVariableDeclarations() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    int i[];
                                    int j[][];
                                    int c[], d[];

                                    void someMethod(int i[]) {
                                    }
                                }
                                """,
                        """
                                class A {
                                    int[] i;
                                    int[][] j;
                                    int[] c, d;

                                    void someMethod(int[] i) {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void javaStyleArrayDeclarations() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    int[] i = null;
                                    public int[] getCount(int[] val) {
                                        return null;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1116")
    @Test
    void doNotChangeMultiVariableDeclarationsWithMismatchedDimensions() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    int a, b[];
                                    int c[], d;
                                    int e[], f[][];

                                    void m() {
                                        for (int i = 0, arr[] = {1, 2, 3}; i < arr.length; i++) {
                                        }
                                    }
                                }
                                """
                )
        );
    }
}
