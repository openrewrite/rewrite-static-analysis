/*
 * Copyright 2025 the original author or authors.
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
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

@SuppressWarnings({"EqualsBetweenUnconvertibleTypes", "ArrayEquals", "ConstantConditions"})
class SillyEqualsCheckTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new SillyEqualsCheck());
    }

    @DocumentExample
    @Test
    void replaceEqualsNullWithEqualityCheck() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo(String s) {
                                        return s.equals(null);
                                    }
                                }
                                """,
                        """
                                class A {
                                    boolean foo(String s) {
                                        return s == null;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceNegatedEqualsNull() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo(String s) {
                                        return !s.equals(null);
                                    }
                                }
                                """,
                        """
                                class A {
                                    boolean foo(String s) {
                                        return s != null;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceArrayEqualsWithArraysEquals() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo(String[] a, String[] b) {
                                        return a.equals(b);
                                    }
                                }
                                """,
                        """
                                import java.util.Arrays;

                                class A {
                                    boolean foo(String[] a, String[] b) {
                                        return Arrays.equals(a, b);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replacePrimitiveArrayEquals() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo(int[] a, int[] b) {
                                        return a.equals(b);
                                    }
                                }
                                """,
                        """
                                import java.util.Arrays;

                                class A {
                                    boolean foo(int[] a, int[] b) {
                                        return Arrays.equals(a, b);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceArrayEqualsWithMethodSelect() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo(int[] b) {
                                        return getArr().equals(b);
                                    }

                                    int[] getArr() {
                                        return new int[]{1, 2, 3};
                                    }
                                }
                                """,
                        """
                                import java.util.Arrays;

                                class A {
                                    boolean foo(int[] b) {
                                        return Arrays.equals(getArr(), b);
                                    }

                                    int[] getArr() {
                                        return new int[]{1, 2, 3};
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void detectArrayVsNonArray() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo(String[] arr, String s) {
                                        return arr.equals(s);
                                    }
                                }
                                """,
                        """
                                class A {
                                    boolean foo(String[] arr, String s) {
                                        return /*~~(Comparing array with non-array always returns false)~~>*/arr.equals(s);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void detectUnrelatedTypes() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo(Integer i, String s) {
                                        return i.equals(s);
                                    }
                                }
                                """,
                        """
                                class A {
                                    boolean foo(Integer i, String s) {
                                        return /*~~(Comparing unrelated types java.lang.Integer and java.lang.String always returns false)~~>*/i.equals(s);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceMultidimensionalArrayEqualsWithDeepEquals() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo(int[][] a, int[][] b) {
                                        return a.equals(b);
                                    }
                                }
                                """,
                        """
                                import java.util.Arrays;

                                class A {
                                    boolean foo(int[][] a, int[][] b) {
                                        return Arrays.deepEquals(a, b);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceEqualsNullInIfCondition() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void foo(String s) {
                                        if (s.equals(null)) {
                                            System.out.println("null");
                                        }
                                    }
                                }
                                """,
                        """
                                class A {
                                    void foo(String s) {
                                        if (s == null) {
                                            System.out.println("null");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceEqualsNullWithMethodSelect() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    boolean foo() {
                                        return getObj().equals(null);
                                    }

                                    Object getObj() {
                                        return new Object();
                                    }
                                }
                                """,
                        """
                                class A {
                                    boolean foo() {
                                        return getObj() == null;
                                    }

                                    Object getObj() {
                                        return new Object();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceEqualsNullOutsideAssertionInTest() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().classpath("junit-jupiter-api")),
                //language=java
                java(
                        """
                                import static org.junit.jupiter.api.Assertions.assertFalse;

                                class A {
                                    void test(String s) {
                                        assertFalse(s.equals(null) ? s.isEmpty() : s.length() > 1);
                                        assert s.isEmpty() : s.equals(null);
                                    }
                                }
                                """,
                        """
                                import static org.junit.jupiter.api.Assertions.assertFalse;

                                class A {
                                    void test(String s) {
                                        assertFalse(s == null ? s.isEmpty() : s.length() > 1);
                                        assert s.isEmpty() : s == null;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void replaceArrayEqualsInAssertion() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().classpath("junit-jupiter-api")),
                //language=java
                java(
                        """
                                import static org.junit.jupiter.api.Assertions.assertTrue;

                                class A {
                                    void test(int[] a, int[] b) {
                                        assertTrue(a.equals(b));
                                    }
                                }
                                """,
                        """
                                import java.util.Arrays;

                                import static org.junit.jupiter.api.Assertions.assertTrue;

                                class A {
                                    void test(int[] a, int[] b) {
                                        assertTrue(Arrays.equals(a, b));
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void detectUnrelatedTypeOfStringGetter() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Path {
                                    String getName() {
                                        return "";
                                    }

                                    boolean foo(Path path) {
                                        return path.getName().equals(path);
                                    }
                                }
                                """,
                        """
                                class Path {
                                    String getName() {
                                        return "";
                                    }

                                    boolean foo(Path path) {
                                        return /*~~(Comparing unrelated types java.lang.String and Path always returns false)~~>*/path.getName().equals(path);
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void unchangedWhenSameType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        boolean foo(String a, String b) {
                                            return a.equals(b);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void unchangedWhenRelatedTypes() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        boolean foo(Object obj, String s) {
                                            return s.equals(obj);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void unchangedWhenComparedToObject() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        boolean foo(String s, Object obj) {
                                            return s.equals(obj);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void unchangedWhenInterfaceRelated() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A implements Comparable<A> {
                                        boolean foo(Comparable<?> c) {
                                            return this.equals(c);
                                        }

                                        @Override
                                        public int compareTo(A o) {
                                            return 0;
                                        }
                                    }
                                    """
                    )
            );
        }

        @SuppressWarnings("ResultOfMethodCallIgnored")
        @Test
        void doNotChangeExpressionStatement() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        void foo(Object o) {
                                            o.equals(null);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeEqualsNullInAssertion() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("junit-jupiter-api", "assertj-core")),
                    //language=java
                    java(
                            """
                                    import static org.assertj.core.api.Assertions.assertThat;
                                    import static org.junit.jupiter.api.Assertions.assertEquals;
                                    import static org.junit.jupiter.api.Assertions.assertFalse;
                                    import static org.junit.jupiter.api.Assertions.assertTrue;

                                    class A {
                                        void test(Object o) {
                                            assertFalse(o.equals(null));
                                            assertTrue(!o.equals(null));
                                            assertEquals(false, (o.equals(null)));
                                            assertThat(o.equals(null)).isFalse();
                                            assert !o.equals(null);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeDifferentTypeArguments() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Collections;
                                    import java.util.List;

                                    class A {
                                        <T> boolean isString(Class<T> type) {
                                            return type.equals(String.class);
                                        }

                                        boolean isNumber(Class<? super Integer> rawType) {
                                            return Number.class.equals(rawType);
                                        }

                                        boolean foo(List<Class<? extends Number>> classes) {
                                            return classes.equals(Collections.singletonList(Number.class));
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
