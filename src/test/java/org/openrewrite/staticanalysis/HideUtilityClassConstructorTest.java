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
import org.openrewrite.java.style.HideUtilityClassConstructorStyle;
import org.openrewrite.style.NamedStyles;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpec;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.openrewrite.Tree.randomId;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.version;
import static org.openrewrite.javascript.Assertions.typescript;

class HideUtilityClassConstructorTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new HideUtilityClassConstructor());
    }

    @DocumentExample
    @Test
    void changePublicConstructorToPrivate() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public A() {
                                    }

                                    public static void utility() {
                                    }
                                }
                                """,
                        """
                                public class A {
                                    private A() {
                                    }

                                    public static void utility() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void changePackagePrivateConstructorToPrivate() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    A() {
                                    }

                                    public static void utility() {
                                    }
                                }
                                """,
                        """
                                public class A {
                                    private A() {
                                    }

                                    public static void utility() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void changeApplicableNestedClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public A() {}
                                    public static String foo() { return "foo"; }
                                    private static class Builder {
                                        public Builder() {}
                                        public static String foo() { return "foo"; }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    private A() {}
                                    public static String foo() { return "foo"; }
                                    private static class Builder {
                                        private Builder() {}
                                        public static String foo() { return "foo"; }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void changeUtilityClassesWithMixedExposedConstructors() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    protected A() {
                                    }

                                    public A(String a) {
                                    }

                                    A(String a, String b) {
                                    }

                                    private A(String a, String b, String c) {
                                    }

                                    public static void utility() {
                                    }
                                }
                                """,
                        """
                                public class A {
                                    protected A() {
                                    }

                                    private A(String a) {
                                    }

                                    private A(String a, String b) {
                                    }

                                    private A(String a, String b, String c) {
                                    }

                                    public static void utility() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void addPrivateConstructorWhenOnlyDefaultConstructor() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class Math {
                                    public static final int TWO = 2;

                                    public static int addTwo(int a) {
                                        return a + TWO;
                                    }
                                }
                                """,
                        """
                                public class Math {
                                    public static final int TWO = 2;

                                    public static int addTwo(int a) {
                                        return a + TWO;
                                    }

                                    private Math() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void identifyUtilityClassesOnlyStaticFields() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public A() {
                                    }

                                    public static int a;
                                }
                                """,
                        """
                                public class A {
                                    private A() {
                                    }

                                    public static int a;
                                }
                                """
                )
        );
    }

    @Test
    void identifyUtilityClassesOnlyStaticMethods() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public A() {
                                    }

                                    public static void utility() {
                                    }

                                    public static void utility(String[] args) {
                                        utility();
                                    }
                                }
                                """,
                        """
                                public class A {
                                    private A() {
                                    }

                                    public static void utility() {
                                    }

                                    public static void utility(String[] args) {
                                        utility();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void identifyUtilityClassesInnerStaticClasses() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {

                                    static class Inner {
                                        public Inner() {
                                        }

                                        public static void utility() {
                                        }
                                    }

                                    public void utility() {
                                    }
                                }
                                """,
                        """
                                public class A {

                                    static class Inner {
                                        private Inner() {
                                        }

                                        public static void utility() {
                                        }
                                    }

                                    public void utility() {
                                    }
                                }
                                """
                )
        );
    }

    private static Consumer<RecipeSpec> hideUtilityClassConstructor(String... ignoreIfAnnotatedBy) {
        return spec -> spec.parser(JavaParser.fromJavaVersion().styles(
                List.of(
                        new NamedStyles(
                                randomId(), "test", "test", "test", Set.of(), List.of(
                                new HideUtilityClassConstructorStyle(List.of(ignoreIfAnnotatedBy))
                        )
                        )
                )
        ));
    }

    @Test
    void dontChangeSuppressedUtilityClasses() {
        rewriteRun(
                hideUtilityClassConstructor(
                        "@lombok.experimental.UtilityClass",
                        "@java.lang.SuppressWarnings(\"checkstyle:HideUtilityClassConstructor\")"
                ),
                //language=java
                java(
                        """
                                package lombok.experimental;
                                public @interface UtilityClass {}
                                """
                ),
                //language=java
                java(
                        """
                                import lombok.experimental.UtilityClass;

                                @UtilityClass
                                public class DoNotChangeMeA {
                                    public static void utility() {
                                    }
                                }

                                @SuppressWarnings("checkstyle:HideUtilityClassConstructor")
                                class DoNotChangeMeB {
                                    public static void utility() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void suppressedUtilityClassWithDifferentArgument() {
        rewriteRun(
                hideUtilityClassConstructor("@java.lang.SuppressWarnings(\"checkstyle:HideUtilityClassConstructor\")"),
                //language=java
                java(
                        """
                                class ChangeMeA {
                                    public static void utility() {
                                    }
                                }
                                """,
                        """
                                class ChangeMeA {
                                    public static void utility() {
                                    }

                                    private ChangeMeA() {
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Issue("https://github.com/openrewrite/rewrite/issues/1780")
        @SuppressWarnings("UnnecessaryModifier")
        @Test
        void doNotAddConstructorToInterface() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public interface A {
                                        public static final String utility = "";
                                    }
                                    """
                    )
            );
        }

        @Test
        void identifyUtilityClassesWithProtectedConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        protected A() {
                                        }

                                        public static void utility() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeInapplicableNestedClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        private A() {}
                                        public static String foo() { return "foo"; }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/538")
        @Test
        void ignoreClassesWithMainMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package a;

                                    public class A {
                                        public static void main(String[] args) {
                                            // SpringApplication.run(A.class, args);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void identifyNonUtilityClassesWhenImplementsInterface() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public interface B {
                                        static void utility() {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    public class A implements B {
                                        public A() {
                                        }

                                        public static void utility() {
                                            B.utility();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void identifyNonUtilityClassesWhenExtendsClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class B {
                                        public static void utility() {}
                                    }
                                    """,
                            SourceSpec::skip
                    ),
                    //language=java
                    java(
                            """
                                    public class A extends B {
                                        public A() {
                                        }

                                        public static void doSomething() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void identifyNonUtilityClassesMixedFields() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public A() {
                                        }

                                        public int a;

                                        public static int b;
                                    }
                                    """
                    )
            );
        }

        @Test
        void identifyNonUtilityClassesMixedMethods() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public A() {
                                        }

                                        public static void someStatic() {
                                        }

                                        public void notStatic() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1060")
        @Test
        void identifyAbstractClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public abstract class A {
                                        public A() {
                                        }

                                        public static void someStatic1() {
                                        }

                                        public static void someStatic2() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void identifyNonUtilityClassesOnlyPublicConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public A() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void identifyNonUtilityClassesTotallyEmpty() {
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

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/729")
        @Test
        void doNotChangeSpringConfigurationClass() {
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
                                        public static String someBean() {
                                            return "bean";
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/729")
        @Test
        void doNotChangeSpringTestConfigurationClass() {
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
                                        public static String someBean() {
                                            return "bean";
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1058")
        @Test
        void doesNotChangePackagePrivateEnumConstructorToPrivate() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public enum SomeEnum {
                                        A,B,C;

                                        SomeEnum() {
                                        }

                                        public static void utility() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1058")
        @Test
        void enumClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public enum SomeEnum {
                                        A,B,C;

                                        public static void utility() {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1058")
        @Test
        void emptyRecord() {
            rewriteRun(
                    version(java(
                            """
                                    public record SomeRecord(String component) {
                                        static void utility() {
                                        }
                                    }
                                    """
                    ), 17)
            );
        }

        @Test
        void doNotChangeTypeScriptUtilityClass() {
            rewriteRun(
                    //language=typescript
                    typescript(
                            """
                                    class Utils {
                                        static foo(): void {
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
