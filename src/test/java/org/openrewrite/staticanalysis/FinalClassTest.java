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

class FinalClassTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new FinalClass());
    }

    @DocumentExample
    @Test
    void finalizeClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private A(String s) {
                                    }

                                    private A() {
                                    }
                                }
                                """,
                        """
                                final class A {
                                    private A(String s) {
                                    }

                                    private A() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void finalizeInternalNestedClasses() {
        rewriteRun(java(
                """
                        class Internal {
                            static class Nested {
                                private Nested() {}
                            }
                        }
                        """,
                """
                        class Internal {
                            static final class Nested {
                                private Nested() {}
                            }
                        }
                        """), java(
                """
                        public class Api {
                            private static class Internal {
                                private Internal() {}
                            }
                        }
                        """,
                """
                        public class Api {
                            private static final class Internal {
                                private Internal() {}
                            }
                        }
                        """));
    }

    @Test
    void innerClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {

                                    class B {
                                        private B() {}
                                    }
                                }
                                """,
                        """
                                class A {

                                    final class B {
                                        private B() {}
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2339")
    @Test
    void classWithAnnotation() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {

                                    @Deprecated
                                    class B {
                                        private B() {}
                                    }
                                }
                                """,
                        """
                                class A {

                                    @Deprecated
                                    final class B {
                                        private B() {}
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void preserveInheritedPublicNestedClass() {
            rewriteRun(java(
                    """
                            public class Api extends Internal {}
                            class Internal {
                                public static class Nested {
                                    private Nested() {}
                                }
                            }
                            """));
        }

        @Test
        void preservePublicRangeModifiers() {
            rewriteRun(java(
                    """
                            package org.jsoup.nodes;
                            public class Range {
                                private Range(int startPos, int endPos) {}
                                public static class Position {
                                    private Position(int pos, int line, int column) {}
                                }
                                public static class AttributeRange {
                                    private AttributeRange(Range nameRange, Range valueRange) {}
                                }
                            }
                            """));
        }

        @Test
        void preserveProtectedAndImplicitPublicNestedClasses() {
            rewriteRun(java(
                    """
                            public class Api {
                                protected static class ProtectedType {
                                    private ProtectedType() {}
                                }
                                public interface Contract {
                                    class ImplicitlyPublic {
                                        private ImplicitlyPublic() {}
                                    }
                                }
                            }
                            """));
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2954")
        @Test
        void nestedClassWithSubclass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private A() {
                                        }

                                        private static class C extends B {
                                            private C() {
                                            }

                                            private static class D extends C {
                                            }
                                        }

                                        private static class B extends A {
                                            private B() {
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void hasPublicConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        private A(String s) {
                                        }

                                        public A() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void hasImplicitConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1061")
        @Test
        void abstractClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public abstract class A {
                                        public static void foo() {
                                        }

                                        private A() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/729")
        @Test
        void doNotFinalizeSpringConfigurationClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package org.springframework.context.annotation;
                                    public @interface Configuration {}
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import org.springframework.context.annotation.Configuration;

                                    @Configuration
                                    class MyConfig {
                                        private MyConfig() {}
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/729")
        @Test
        void doNotFinalizeSpringTestConfigurationClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package org.springframework.context.annotation;
                                    public @interface Configuration {}
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    package org.springframework.boot.test.context;
                                    import org.springframework.context.annotation.Configuration;
                                    @Configuration
                                    public @interface TestConfiguration {}
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import org.springframework.boot.test.context.TestConfiguration;

                                    @TestConfiguration
                                    class MyTestConfig {
                                        private MyTestConfig() {}
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/372")
        @Test
        void doNotFinalizeClassWithNestedStaticFinalSubclass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class Reproducer {
                                        private Reproducer() {}

                                        public static final class Sub extends Reproducer {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/885")
        @Test
        void doNotFinalizeClassWithAnonymousSubclass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Factory {
                                        private Factory() {}

                                        static Factory create() {
                                            return new Factory() {};
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/372")
        @Test
        void doNotFinalizeClassWithNestedStaticSubclass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class Reproducer {
                                        private Reproducer() {}

                                        public static class Sub extends Reproducer {
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
