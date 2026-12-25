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
import org.openrewrite.Recipe;
import org.openrewrite.java.marker.JavaVersion;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import java.util.UUID;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;
import static org.openrewrite.scala.Assertions.scala;

@SuppressWarnings("ConstantConditions")
class RenameLocalVariablesToCamelCaseTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RenameLocalVariablesToCamelCase());
    }

    @DocumentExample
    @Test
    void renameAllCapsAcronyms() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void test() {
                                        String ID;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test() {
                                        String id;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void renameLocalVariables() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int DoNoTChange;

                                    public double addTen(int dont_rename_one) {
                                        double RenameTwo = 2.0;
                                        float __rename__three__ = 2.0f;
                                        long _Rename__Four = 2L;
                                        return dont_rename_one + RenameTwo + __rename__three__ + _Rename__Four + 10;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int DoNoTChange;

                                    public double addTen(int dont_rename_one) {
                                        double renameTwo = 2.0;
                                        float renameThree = 2.0f;
                                        long renameFour = 2L;
                                        return dont_rename_one + renameTwo + renameThree + renameFour + 10;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/171")
    @Test
    void renameMultipleOcurrencesDifferentScope() {
        rewriteRun(
                java(
                        """
                                class Test {
                                    void test() {
                                        String ID;
                                    }
                                    void test2() {
                                        String ID;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test() {
                                        String id;
                                    }
                                    void test2() {
                                        String id;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void renameFinalLocalVariables() {
        //language=java
        rewriteRun(
                java(
                        """
                                class Test {
                                    void test() {
                                        final String FINAL_VARIABLE;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void test() {
                                        final String finalVariable;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/7")
    @Test
    void renameVariableWithSameNameAsType() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Fizz {
                                    void bar() {
                                        final Fizz Fizz = new Fizz();
                                    }
                                }
                                """,
                        """
                                class Fizz {
                                    void bar() {
                                        final Fizz fizz = new Fizz();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void scalaSnakeCaseLocal() {
        rewriteRun(
                //language=scala
                scala(
                        """
                                class A {
                                  def foo(): Int = {
                                    val my_var = 1
                                    my_var
                                  }
                                }
                                """,
                        """
                                class A {
                                  def foo(): Int = {
                                    val myVar = 1
                                    myVar
                                  }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {
        @Issue("https://github.com/openrewrite/rewrite/issues/2227")
        @Test
        void lowerCamelVariableHasNonLowerCamelVariableSibling() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        void m()  {
                                            final int _secure = 0;
                                            boolean secure = _secure > 0;

                                            int _notSecure = 0;
                                            boolean notSecure = _notSecure < 1;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeStaticImports() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package p;
                                    public class B {
                                        public static int _staticImport_ = 0;
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import static p.B._staticImport_;

                                    class Test {
                                        public int addTen(int testValue) {
                                            _staticImport_++;
                                            return testValue;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeInheritedFields() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        public int _inheritedField_ = 0;
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Test extends A {
                                        public int addTen(int testValue) {
                                            _inheritedField_++;
                                            return testValue;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeIfToNameExists() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int DoNoTChange;

                                        public int addTen(int test_value) {
                                            int testValue = 10;
                                            return test_value + testValue;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeCatch() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int DoNoTChange;

                                        public int addTen(String value) {
                                            try {
                                                Integer.valueOf(value);
                                            // Rule does not apply to catch variables with 1 character.
                                            } catch (Exception E){
                                                throw new IllegalArgumentException("Test", E);
                                            }
                                            return DoNoTChange + 10;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotForLoop() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int DoNoTChange;

                                        public void addTen() {
                                            // Rule does not apply to for loop control variables.
                                            for (int do_not_change = 0; do_not_change < 10; do_not_change++) {
                                               DoNoTChange += do_not_change;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRenameConstantVariable() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                        import java.util.ArrayList;
                                        import java.util.List;
                                        class Test {
                                            public List<String> testFoo() {
                                                return new ArrayList<>() {
                                                    private final int DO_NOT_CHANGE = 1;

                                                };

                                            }
                                        }

                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/103")
        @Test
        void doNotRenameUnderscoreNumber() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public int testFoo() {
                                            int _20th = 20;
                                            int _40th = 40;
                                            return _20th + _40th;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/103")
        @Test
        void doNotRenameUnderscoresOnly() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public int testFoo() {
                                            int __ = 20;
                                            return __;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void recordCompactConstructor() {
            rewriteRun(
                    spec -> spec.beforeRecipe(cu -> {
                        var javaRuntimeVersion = System.getProperty("java.runtime.version");
                        var javaVendor = System.getProperty("java.vm.vendor");
                        if (new JavaVersion(UUID.randomUUID(), javaRuntimeVersion, javaVendor, javaRuntimeVersion, javaRuntimeVersion).getMajorVersion() != 17) {
                            spec.recipe(Recipe.noop());
                        }
                    }),
                    //language=java
                    java(
                            """
                                    public record MyRecord(
                                       boolean bar,
                                       String foo
                                    ) {
                                       public MyRecord {
                                          if (foo == null) {
                                              foo = "defaultValue";
                                          }
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void noChangeInAnonymousClass() {
            rewriteRun(
                    java(
                            """
                                    interface MyInterface {
                                        void doSomething();
                                    }

                                    public class A {
                                        void test() {
                                            new MyInterface() {
                                                int SOME_THING_NOT_LOCAL = 1;

                                                @Override
                                                public void doSomething() {
                                                }
                                            };
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRenameIfInParent() {
            rewriteRun(
                    java(
                            """
                                    class Test {
                                        String id;
                                        void test() {
                                            String ID;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRenameIfInParentFromInnerClass() {
            rewriteRun(
                    java(
                            """
                                    class Test {
                                        String id;
                                        class InnerClass {
                                            void test() {
                                                String ID;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/pull/205")
        @Test
        void doNotRenameMethodArguments() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    class MyController {
                                        String getHello(String your_name) {
                                            return "hello " + your_name;
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Nested
    class Kotlin {
        @DocumentExample
        @Test
        void regular() {
            rewriteRun(
                    kotlin(
                            """
                                    fun foo() {
                                        var EMPTY_METAS = HashMap<String, Any>()
                                        EMPTY_METAS.isEmpty()
                                    }
                                    """,
                            """
                                    fun foo() {
                                        var emptyMetas = HashMap<String, Any>()
                                        emptyMetas.isEmpty()
                                    }
                                    """
                    )
            );
        }

        @Test
        void renameBothVariableAndUsage() {
            rewriteRun(
                    kotlin(
                            """
                                    class MqttRegex (val topic : String)
                                    """
                    ),
                    kotlin(
                            """
                                    fun foo() {
                                        val MQTT = MqttRegex("topic1")
                                        val x = listOf("", MQTT.topic)
                                    }
                                    """,
                            """
                                    fun foo() {
                                        val mqtt = MqttRegex("topic1")
                                        val x = listOf("", mqtt.topic)
                                    }
                                    """
                    )
            );
        }

        // `internal` modifier means package-private in Kotlin, so it's not a local variable
        @Test
        void doNotChangeIfHasInternalModifier() {
            rewriteRun(
                    kotlin(
                            """
                                    internal val EMPTY_METAS = HashMap<String, Any>()
                                    """
                    )
            );
        }
    }

    @Test
    void renameBesideALocalOfTheNewNameInAnotherBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void m() {
                                        {
                                            int foo_bar = 1;
                                            use(foo_bar);
                                        }
                                        {
                                            int fooBar = 2;
                                            use(fooBar);
                                        }
                                    }

                                    void use(int i) {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void m() {
                                        {
                                            int fooBar = 1;
                                            use(fooBar);
                                        }
                                        {
                                            int fooBar = 2;
                                            use(fooBar);
                                        }
                                    }

                                    void use(int i) {
                                    }
                                }
                                """
                )
        );
    }
}
