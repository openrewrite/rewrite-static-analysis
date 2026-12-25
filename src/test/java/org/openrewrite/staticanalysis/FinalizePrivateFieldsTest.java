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
import org.junitpioneer.jupiter.ExpectedToFail;
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.assertj.core.api.Assertions.assertThat;

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.javascript.Assertions.typescript;
import static org.openrewrite.kotlin.Assertions.kotlin;

class FinalizePrivateFieldsTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new FinalizePrivateFields());
    }

    @DocumentExample("Finalize private field.")
    @Test
    void fieldWithInitializerMadeFinal() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private String name = "ABC";

                                    String getName() {
                                        return name;
                                    }
                                }
                                """,
                        """
                                class A {
                                    private final String name = "ABC";

                                    String getName() {
                                        return name;
                                    }
                                }
                                """
                ));
    }

    @Test
    void finalizeFieldAssignedBeforeConstructorReturn() {
        rewriteRun(
                java(
                        """
                                class Login {
                                    private Thread t;
                                    Login(boolean ticket) {
                                        t = new Thread();
                                        if (!ticket) {
                                            return;
                                        }
                                    }
                                }
                                """,
                        """
                                class Login {
                                    private final Thread t;
                                    Login(boolean ticket) {
                                        t = new Thread();
                                        if (!ticket) {
                                            return;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void finalizeInitializedFieldAndIgnoreLambdaReturns() {
        rewriteRun(
                java(
                        """
                                class Login {
                                    private Thread t;
                                    private Object token = null;
                                    Login() {
                                        Runnable task = () -> { return; };
                                        t = new Thread(task);
                                    }
                                }
                                """,
                        """
                                class Login {
                                    private final Thread t;
                                    private final Object token = null;
                                    Login() {
                                        Runnable task = () -> { return; };
                                        t = new Thread(task);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void explicitInitializationBeforeFinalizationPreservesEarlyReturn() {
        rewriteRun(
                spec -> spec.recipes(new ExplicitInitialization(), new FinalizePrivateFields()),
                java(
                        """
                                class Login {
                                    private Thread t = null;
                                    Login(boolean ticket) {
                                        if (!ticket) {
                                            return;
                                        }
                                        t = new Thread();
                                    }
                                }
                                """,
                        """
                                class Login {
                                    private Thread t;
                                    Login(boolean ticket) {
                                        if (!ticket) {
                                            return;
                                        }
                                        t = new Thread();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void finalizationBeforeExplicitInitializationPreservesEarlyReturn() {
        rewriteRun(
                spec -> spec.recipes(new FinalizePrivateFields(), new ExplicitInitialization()),
                java(
                        """
                                class Login {
                                    private Thread t = null;
                                    Login(boolean ticket) {
                                        if (!ticket) {
                                            return;
                                        }
                                        t = new Thread();
                                    }
                                }
                                """,
                        """
                                class Login {
                                    private Thread t;
                                    Login(boolean ticket) {
                                        if (!ticket) {
                                            return;
                                        }
                                        t = new Thread();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void assignmentsInOwnInitializersStillFinalizeFields() {
        rewriteRun(
                java(
                        """
                                class Outer {
                                    private static boolean classInitializerRan;
                                    private boolean instanceInitializerRan;
                                    private boolean constructorRan;

                                    static {
                                        classInitializerRan = true;
                                    }

                                    {
                                        instanceInitializerRan = true;
                                    }

                                    Outer() {
                                        constructorRan = true;
                                    }
                                }
                                """,
                        """
                                class Outer {
                                    private static final boolean classInitializerRan;
                                    private final boolean instanceInitializerRan;
                                    private final boolean constructorRan;

                                    static {
                                        classInitializerRan = true;
                                    }

                                    {
                                        instanceInitializerRan = true;
                                    }

                                    Outer() {
                                        constructorRan = true;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void modifierAndVariableTypeFlagSet() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private static String TEST_STRING = "ABC";
                                }
                                """,
                        """
                                class A {
                                    private static final String TEST_STRING = "ABC";
                                }
                                """,
                        spec -> spec.afterRecipe(cu -> {
                            var declarations = (J.VariableDeclarations) cu.getClasses().getFirst().getBody().getStatements().getFirst();
                            assertThat(declarations.getModifiers()).anySatisfy(
                                    m -> assertThat(m.getType()).isEqualTo(J.Modifier.Type.Final));
                            assertThat(declarations.getVariables().getFirst().getVariableType().getFlags()).contains(Flag.Final);
                        })));
    }

    @Test
    void fieldWithInitializerViaMethodMadeFinal() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private String name = initName();

                                    String initName() {
                                        return "A name";
                                    }
                                }
                                """,
                        """
                                class A {
                                    private final String name = initName();

                                    String initName() {
                                        return "A name";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void fieldAssignedInConstructorMadeFinal() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private String name;

                                    A() {
                                        name = "XYZ";
                                    }
                                }
                                """,
                        """
                                class A {
                                    private final String name;

                                    A() {
                                        name = "XYZ";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void multiVariablesMadeFinal() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private int a, b;

                                    A() {
                                        a = 0;
                                        b = 1;
                                    }

                                    int func() {
                                        return a + b;
                                    }
                                }
                                """,
                        """
                                class A {
                                    private final int a, b;

                                    A() {
                                        a = 0;
                                        b = 1;
                                    }

                                    int func() {
                                        return a + b;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void fieldOfAFieldReassignedByAMethodUsingThis() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private B b = new B();

                                    void func() {
                                        this.b.num = 1;
                                    }
                                }
                                """,
                        """
                                class A {
                                    private final B b = new B();

                                    void func() {
                                        this.b.num = 1;
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class B {
                                    public int num = 0;
                                }
                                """
                )
        );
    }

    @Test
    void fieldAssignedInConstructorViaThis() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private String name;

                                    A() {
                                      this.name = "XYZ";
                                    }
                                }
                                """,
                        """
                                class A {
                                    private final String name;

                                    A() {
                                      this.name = "XYZ";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void fieldReferencedByNonModifyingUnaryOperator() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private int i = 42;
                                    private int j = -i;
                                }
                                """,
                        """
                                class A {
                                    private final int i = 42;
                                    private final int j = -i;
                                }
                                """
                )
        );
    }

    @ExpectedToFail("Assignments are counted rather than analysed for definite assignment, so one per `if`/`else` branch counts as two")
    @Test
    void fieldAssignedInIfElseStatementsInConstructor() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private String name;

                                    A(boolean condition) {
                                        if (condition) {
                                            name = "ABC";
                                        } else {
                                            name = "XYZ";
                                        }
                                    }
                                }
                                """,
                        """
                                class A {
                                    private final String name;

                                    A(boolean condition) {
                                        if (condition) {
                                            name = "ABC";
                                        } else {
                                            name = "XYZ";
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void staticFieldsMadeFinal() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private static int num = 10;
                                    int func() {
                                        return num;
                                    }
                                }
                                """,
                        """
                                class A {
                                    private static final int num = 10;
                                    int func() {
                                        return num;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void initializedByInitializerBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class Person {
                                    {
                                        name = "N1";
                                        age = 10;
                                        address = "CA";
                                    }

                                    private String name = "N2";
                                    private int age = 15;
                                    private String address;

                                    public Person() {
                                        name = "N3";
                                        age = 20;
                                    }
                                }
                                """,
                        """
                                public class Person {
                                    {
                                        name = "N1";
                                        age = 10;
                                        address = "CA";
                                    }

                                    private String name = "N2";
                                    private int age = 15;
                                    private final String address;

                                    public Person() {
                                        name = "N3";
                                        age = 20;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void staticInitializerBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    static {
                                        num = 10;
                                    }
                                    private static int num;

                                    int func() {
                                        return num;
                                    }
                                }
                                """,
                        """
                                class A {
                                    static {
                                        num = 10;
                                    }
                                    private static final int num;

                                    int func() {
                                        return num;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void fieldReadByInstanceFieldInitializer() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private int x;
                                    private int y = x + 1;

                                    A() {
                                        x = 5;
                                    }
                                }
                                """,
                        """
                                class A {
                                    private int x;
                                    private final int y = x + 1;

                                    A() {
                                        x = 5;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void fieldReadByInitializerBlockBeforeAssignment() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private int x;
                                    private int y;
                                    {
                                        System.out.println(this.x);
                                        y = 1;
                                    }
                                    private int z = y + 1;

                                    A() {
                                        x = 5;
                                    }
                                }
                                """,
                        """
                                class A {
                                    private int x;
                                    private final int y;
                                    {
                                        System.out.println(this.x);
                                        y = 1;
                                    }
                                    private final int z = y + 1;

                                    A() {
                                        x = 5;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void staticFieldReadByInstanceFieldInitializer() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    private static int x;
                                    static {
                                        x = 5;
                                    }
                                    private int y = x + 1;
                                }
                                """,
                        """
                                class A {
                                    private static final int x;
                                    static {
                                        x = 5;
                                    }
                                    private final int y = x + 1;
                                }
                                """
                )
        );
    }

    @Test
    void kotlinVarBecomesVal() {
        rewriteRun(
                //language=kotlin
                kotlin(
                        """
                                class A {
                                    private var count = 0
                                    fun get() = count
                                }
                                """,
                        """
                                class A {
                                    private val count = 0
                                    fun get() = count
                                }
                                """
                )
        );
    }

    @Test
    void keepIndentation() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.InputStream;

                                class A {
                                  private InputStream in;

                                  public A(InputStream aInputStream) {
                                    in = aInputStream;
                                  }
                                }
                                """,
                        """
                                import java.io.InputStream;

                                class A {
                                  private final InputStream in;

                                  public A(InputStream aInputStream) {
                                    in = aInputStream;
                                  }
                                }
                                """
                ));
    }

    @Test
    void doNotFinalizeTypeScriptPrivateFields() {
        rewriteRun(
                typescript(
                        """
                                class A {
                                    private name: string = "ABC";
                                }
                                """,
                        spec -> spec.afterRecipe(cu -> new JavaIsoVisitor<Integer>() {
                            @Override
                            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, Integer p) {
                                assertThat(multiVariable.getModifiers()).noneSatisfy(
                                        m -> assertThat(m.getType()).isEqualTo(J.Modifier.Type.Final));
                                for (J.VariableDeclarations.NamedVariable variable : multiVariable.getVariables()) {
                                    if (variable.getVariableType() != null) {
                                        assertThat(variable.getVariableType().getFlags()).doesNotContain(Flag.Final);
                                    }
                                }
                                return super.visitVariableDeclarations(multiVariable, p);
                            }
                        }.visit(cu, 0))
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void retainFinalDefaultInitializerWithConstructorReturn() {
            rewriteRun(
                    spec -> spec.recipes(new ExplicitInitialization(), new FinalizePrivateFields()),
                    java(
                            """
                                    class Login {
                                        private final Object token = null;
                                        Login(boolean ticket) {
                                            if (!ticket) {
                                                return;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void preserveBlankFieldWhenConstructorReturnsBeforeAssignment() {
            rewriteRun(
                    java(
                            """
                                    class Login {
                                        private Thread t;
                                        Login(boolean ticket) {
                                            if (!ticket) {
                                                return;
                                            }
                                            t = new Thread();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void assignmentsInNestedClassInitializersDoNotFinalizeOuterFields() {
            rewriteRun(
                    java(
                            """
                                    class Outer {
                                        private static boolean classInitializerRan;
                                        private boolean instanceInitializerRan;
                                        private boolean constructorRan;

                                        static class Plugin {
                                            static {
                                                classInitializerRan = true;
                                            }
                                        }

                                        class Inner {
                                            {
                                                instanceInitializerRan = true;
                                            }

                                            Inner() {
                                                constructorRan = true;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2807")
        @Test
        void fieldAssignedInConstructorMightHaveBeenNotInitializedIgnored() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private int a;
                                        private int b;

                                        A(boolean condition, int type) {
                                            if (condition) {
                                                a = 1;
                                            }

                                            switch (type) {
                                                case 0:
                                                    b = 2;
                                                    break;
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
        void multiVariablesReassigned() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private int a, b;

                                        A() {
                                            a = 0;
                                            b = 1;
                                        }

                                        int func(int c) {
                                            b += c;
                                            return a + b;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldReassignedByAMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private String name = "ABC";

                                        void func() {
                                            name = "XYZ";
                                        }

                                        String getName() {
                                            return name;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldReassignedByAMethodUsingThis() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private String name = "ABC";
                                        private int a = 0;

                                        void func() {
                                            this.name = "XYZ";
                                            this.a += 1;
                                        }

                                        String getName() {
                                            return name;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldReassignedByAMethodUsingClassAndThis() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private String name = "ABC";

                                        void func() {
                                            A.this.name = "XYZ";
                                        }

                                        String getName() {
                                            return name;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldReassignedInConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private String name = "ABC";

                                        A() {
                                            name = "XYZ";
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldReassignedInAlternateConstructors() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private String name;

                                        A() {
                                          this("ABC");
                                          name = "XYZ";
                                        }
                                        A(String name) {
                                          this.name = name;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldReassignedInConstructorMultipleTimes() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private String name;

                                        A() {
                                            name = "ABC";
                                            name = "XYZ";
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldsReassignedInLoops() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private int a;
                                        private int b;
                                        private int c;

                                        A() {
                                            for (int i = 0; i< 10; i++) {
                                                a = i;
                                            }

                                            int k = 0;
                                            while (k < 10) {
                                                b = k;
                                                k++;
                                            }

                                            do {
                                                k--;
                                                c = k;
                                            } while(k > 5);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void nonPrivateFieldsIgnored() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        int a = 0;
                                        public int b = 1;
                                        protected int c = 2;
                                    }
                                    """
                    )
            );
        }

        @Test
        void finalFieldsIgnored() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private final int a = 0;
                                    }
                                    """
                    )
            );
        }


        @Test
        void ignoreInnerClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class OuterClass {
                                        void method() {
                                            new InnerStaticClass().innerPrivate = 2;
                                        }

                                        static class InnerStaticClass {
                                            private int innerPrivate = 1;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void notInitializedByClassIgnored() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        private int a;
                                        void func() {
                                            a = 1;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldAssignedInLambdaInsideConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;

                                    class A {
                                        private int x;
                                        private int y;
                                        A() {
                                            List.of(1,2,3).forEach(n -> x = n);
                                            Runnable r = () -> y = 2;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void anyFieldAnnotationAppliedIgnored() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok")),
                    //language=java
                    java(
                            """
                                    import lombok.Setter;

                                    public class A {
                                        @Setter
                                        private int num = 1;
                                        private @Setter String name = "ABC";

                                        static void test() {
                                            A a = new A();
                                            // a.setNum(2);
                                            // a.setName("XYZ");
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void anyAnnotationAppliedClassIgnored() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok")),
                    //language=java
                    java(
                            """
                                    import lombok.Data;

                                    @Data
                                    public class B {
                                        private int num = 0;

                                        void func() {
                                            B b = new B();
                                            // b.setNum(1);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2865")
        @Test
        void additionalConstructorIgnored() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Reproducer {
                                        private String potentiallyFinal;

                                        Reproducer(String potentiallyFinal) {
                                            this.potentiallyFinal = potentiallyFinal;
                                        }

                                        Reproducer() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/121")
        @Test
        void mustNotChangeVolatileFields() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    public final class Reproducer {

                                        private Reproducer() {
                                        }

                                        private static volatile String foo = "this becomes final volatile, which is invalid";

                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/177")
        @Test
        void staticFieldAssignedInConstructorNotMadeFinal() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    public class Reproducer {
                                        private static Reproducer instance;
                                        public Reproducer() {
                                            instance = this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/177")
        @Test
        void staticFieldAssignedInBlockNotMadeFinal() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    public class Reproducer {
                                        private static Reproducer instance;
                                        {
                                            instance = new Reproducer();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/861")
        @Test
        void fieldReadByLambdaInInstanceFieldInitializer() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Function;

                                    public class Foo {
                                        private String name;
                                        protected Function<Throwable, Void> logAndAccept =
                                            throwable -> {
                                                System.out.println(name);
                                                return null;
                                            };

                                        public Foo(String name) {
                                            this.name = name;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/861")
        @Test
        void fieldReadByAnonymousClassInInstanceFieldInitializer() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class Foo {
                                        private String name;
                                        protected Runnable runner = new Runnable() {
                                            @Override
                                            public void run() {
                                                System.out.println(name);
                                            }
                                        };

                                        public Foo(String name) {
                                            this.name = name;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void kotlinReassignedVarUnchanged() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    class A {
                                        private var count = 0
                                        fun inc() {
                                            count = count + 1
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void kotlinLateinitVarUnchanged() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    class A {
                                        private lateinit var name: String
                                        init {
                                            name = "A"
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotFinalizeGroovyPrivateFields() {
            rewriteRun(
                    //language=groovy
                    groovy(
                            """
                                    class A {
                                        private int count = 0
                                    }
                                    """
                    )
            );
        }
    }
}
