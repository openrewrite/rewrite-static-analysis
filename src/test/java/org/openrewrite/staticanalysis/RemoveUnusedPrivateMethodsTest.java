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
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class RemoveUnusedPrivateMethodsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveUnusedPrivateMethods())
                .parser(JavaParser.fromJavaVersion().classpath("junit-jupiter-params"));
    }

    @DocumentExample
    @Test
    void removeUnusedPrivateMethods() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    private void unused() {
                                    }

                                    public void dontRemove() {
                                        dontRemove2();
                                    }

                                    private void dontRemove2() {
                                    }
                                }
                                """,
                        """
                                class Test {

                                    public void dontRemove() {
                                        dontRemove2();
                                    }

                                    private void dontRemove2() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeOnlyTheImportsOfTheRemovedMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.Map;

                                class Test {
                                    private Map<String, String> unused() {
                                        return null;
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                class Test {
                                }
                                """
                )
        );
    }

    @Test
    void removeUnusedPrivateMethodsChainedUsage() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    private void unused() {
                                        unused2();
                                    }

                                    private void unused2() {
                                    }

                                    public void dontRemove() {
                                        dontRemove2();
                                    }

                                    private void dontRemove2() {
                                    }
                                }
                                """,
                        """
                                class Test {

                                    public void dontRemove() {
                                        dontRemove2();
                                    }

                                    private void dontRemove2() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeMethodsOnNestedClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    void test(String input) {
                                    }
                                    private Stream<Object> unused() {
                                        return null;
                                    }

                                    class InnerTest {
                                        void test(String input) {
                                        }
                                        private Stream<Object> unused() {
                                            return null;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test(String input) {
                                    }

                                    class InnerTest {
                                        void test(String input) {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {
        @SuppressWarnings("MissingSerialAnnotation")
        @Test
        void doNotRemoveCustomizedSerialization() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        private void writeObject(java.io.ObjectOutputStream out) {}
                                        private Object writeReplace() {}
                                        private void readObject(java.io.ObjectInputStream in) {}
                                        private void readObjectNoData() {}
                                        private Object readResolve() {}
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveMethodsWithAnnotations() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import org.junit.jupiter.params.provider.MethodSource;
                                    import java.util.stream.Stream;

                                    class Test {
                                        @MethodSource("sourceExample")
                                        void test(String input) {
                                        }
                                        private Stream<Object> sourceExample() {
                                            return null;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/877")
        @Test
        void privateMethodCalledWithRawCollectionArguments() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Collection;
                                    import java.util.Map;
                                    import java.util.Set;

                                    class Main {
                                        Main(Map templates) {
                                            compileTemplates(templates.keySet(), templates.values());
                                        }

                                        private Set<String> compileTemplates(
                                                final Set<String> compiledParam, final Collection<String> toCheck) {
                                            return compiledParam;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/877")
        @Test
        void privateMethodCalledWithParameterizedMapArguments() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Collection;
                                    import java.util.Map;
                                    import java.util.Set;

                                    class Main {
                                        Main(Map<String, String> templates) {
                                            compileTemplates(templates.keySet(), templates.values());
                                        }

                                        private Set<String> compileTemplates(
                                                final Set<String> compiledParam, final Collection<String> toCheck) {
                                            return compiledParam;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1536")
        @Test
        void privateMethodWithBoundedGenericTypes() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class TestClass {
                                        void method() {
                                            checkMethodInUse("String", "String");
                                        }

                                        private static void checkMethodInUse(String arg0, String arg1) {
                                        }

                                        private static <T> void checkMethodInUse(String arg0, T arg1) {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/294")
        @Test
        void doNotRemoveMethodsWithUnusedSuppressWarningsOnClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.stream.Stream;

                                    @SuppressWarnings("unused")
                                    class Test {
                                        void test(String input) {
                                        }
                                        private Stream<Object> unused() {
                                            return null;
                                        }
                                        private Stream<Object> anotherUnused() {
                                            return null;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/294")
        @Test
        void doNotRemoveMethodsWithUnusedSuppressWarningsOnClassNestedClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.stream.Stream;

                                    @SuppressWarnings("unused")
                                    class Test {
                                        void test(String input) {
                                        }
                                        private Stream<Object> unused() {
                                            return null;
                                        }

                                        class InnerTest {
                                            void test(String input) {
                                            }
                                            private Stream<Object> unused() {
                                                return null;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
