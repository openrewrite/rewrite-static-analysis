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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

@SuppressWarnings({"RedundantMethodOverride"})
class RemoveMethodsOnlyCallSuperTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveMethodsOnlyCallSuper());
    }

    @DocumentExample
    @Test
    void removeVoidMethodOnlyCallingSuper() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Parent {
                                    void foo() {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Child extends Parent {
                                    @Override
                                    void foo() {
                                        super.foo();
                                    }
                                }
                                """,
                        """
                                class Child extends Parent {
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

                                class Parent {
                                    void foo(List<String> list) {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import java.util.List;
                                import java.util.Map;

                                class Child extends Parent {
                                    @Override
                                    void foo(List<String> list) {
                                        super.foo(list);
                                    }
                                }
                                """,
                        """
                                import java.util.Map;

                                class Child extends Parent {
                                }
                                """
                )
        );
    }

    @Test
    void removeMethodWithReturnValue() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Parent {
                                    int calculate() {
                                        return 42;
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Child extends Parent {
                                    @Override
                                    int calculate() {
                                        return super.calculate();
                                    }
                                }
                                """,
                        """
                                class Child extends Parent {
                                }
                                """
                )
        );
    }

    @Test
    void removeMethodWithArguments() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Parent {
                                    void foo(int a, String b) {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Child extends Parent {
                                    @Override
                                    void foo(int a, String b) {
                                        super.foo(a, b);
                                    }
                                }
                                """,
                        """
                                class Child extends Parent {
                                }
                                """
                )
        );
    }

    @Test
    void removePlainOverrideAlongsideSynchronizedAndDeprecatedOverrides() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Parent {
                                    void foo() {
                                    }
                                    void bar() {
                                    }
                                    void baz() {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Child extends Parent {
                                    @Override
                                    synchronized void foo() {
                                        super.foo();
                                    }

                                    @Deprecated
                                    @Override
                                    void bar() {
                                        super.bar();
                                    }

                                    @Override
                                    void baz() {
                                        super.baz();
                                    }
                                }
                                """,
                        """
                                class Child extends Parent {
                                    @Override
                                    synchronized void foo() {
                                        super.foo();
                                    }

                                    @Deprecated
                                    @Override
                                    void bar() {
                                        super.bar();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeMethodWithOverrideAnnotationAfterModifier() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Parent {
                                    public void foo() {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Child extends Parent {
                                    public @Override void foo() {
                                        super.foo();
                                    }
                                }
                                """,
                        """
                                class Child extends Parent {
                                }
                                """
                )
        );
    }

    @Test
    void removeSynchronizedMethodWhenSuperIsSynchronizedToo() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Parent {
                                    synchronized void foo() {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Child extends Parent {
                                    @Override
                                    synchronized void foo() {
                                        super.foo();
                                    }
                                }
                                """,
                        """
                                class Child extends Parent {
                                }
                                """
                )
        );
    }

    @Test
    void removeStrictfpMethodWhenSuperIsStrictfpToo() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Parent {
                                    strictfp void foo() {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Child extends Parent {
                                    @Override
                                    strictfp void foo() {
                                        super.foo();
                                    }
                                }
                                """,
                        """
                                class Child extends Parent {
                                }
                                """
                )
        );
    }

    @Test
    void removeImportOnlyUsedByRemovedMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                package com.example.holder;

                                public class Holder {
                                }
                                """
                ),
                //language=java
                java(
                        """
                                package com.example.base;

                                import com.example.holder.Holder;

                                public class Base {
                                    public void report(Holder holder) {
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                package com.example.child;

                                import com.example.base.Base;
                                import com.example.holder.Holder;

                                public class Child extends Base {
                                    @Override
                                    public void report(Holder holder) {
                                        super.report(holder);
                                    }
                                }
                                """,
                        """
                                package com.example.child;

                                import com.example.base.Base;

                                public class Child extends Base {
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doNotChangeDeprecatedMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Deprecated
                                        @Override
                                        void foo() {
                                            super.foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeSynchronizedMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        synchronized void foo() {
                                            super.foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeDeprecatedMethodWithAnnotationAfterModifier() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        public void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        public @Deprecated void foo() {
                                            super.foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMethodWithJavadoc() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        /**
                                         * Important documentation.
                                         */
                                        @Override
                                        void foo() {
                                            super.foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMethodWithSemanticAnnotation() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.lang.annotation.ElementType;
                                    import java.lang.annotation.Target;

                                    @Target(ElementType.METHOD)
                                    @interface Transactional {}
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void save() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Transactional
                                        @Override
                                        void save() {
                                            super.save();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMethodsWithSignatureAnnotations() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.lang.annotation.ElementType;
                                    import java.lang.annotation.Target;

                                    @Target({ElementType.PARAMETER, ElementType.TYPE_USE})
                                    @interface Nullable {}

                                    class Parent {
                                        void foo(String s) {
                                        }

                                        String[] bar() {
                                            return new String[0];
                                        }
                                    }

                                    class Child extends Parent {
                                        @Override
                                        void foo(@Nullable String s) {
                                            super.foo(s);
                                        }

                                        @Override
                                        String @Nullable [] bar() {
                                            return super.bar();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeStrictfpMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        strictfp void foo() {
                                            super.foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMethodThatWidensVisibility() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        protected void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        public void foo() {
                                            super.foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMethodWithDifferentArgOrder() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo(int a, int b) {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        void foo(int a, int b) {
                                            super.foo(b, a);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMethodWithExtraLogic() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        void foo() {
                                            System.out.println("logging");
                                            super.foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMethodCallingDifferentSuperMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo() {
                                        }
                                        void bar() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        void foo() {
                                            super.bar();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        Parent() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        Child() {
                                            super();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeFinalMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        final void foo() {
                                            super.foo();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMethodNotCallingSuper() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void foo() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        void foo() {
                                            this.toString();
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
