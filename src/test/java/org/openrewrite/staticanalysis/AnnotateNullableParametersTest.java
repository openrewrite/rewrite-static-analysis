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

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpec;

import java.util.List;

import static org.openrewrite.java.Assertions.java;

class AnnotateNullableParametersTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new AnnotateNullableParameters(null, null))
                .parser(
                        JavaParser.fromJavaVersion()
                                .dependsOn(
                                        // language=java
                                        """
                                                package org.jspecify.annotations;
                                                public @interface Nullable {}
                                                """,
                                        // language=java
                                        """
                                                package org.openrewrite.jgit.annotations;
                                                public @interface Nullable {}
                                                """,
                                        // language=java
                                        """
                                                package javax.annotation;
                                                public @interface CheckForNull {}
                                                """,
                                        // language=java
                                        """
                                                package javax.annotation;
                                                public @interface Nullable {}
                                                """,
                                        // language=java
                                        """
                                                package edu.umd.cs.findbugs.annotations;
                                                public @interface Nullable {}
                                                """,
                                        // language=java
                                        """
                                                package edu.umd.cs.findbugs.annotations;
                                                public @interface CheckForNull {}
                                                """,
                                        // language=java
                                        """
                                                package org.jetbrains.annotations;
                                                public @interface Nullable {}
                                                """,
                                        // language=java
                                        """
                                                package org.springframework.lang;
                                                public @interface Nullable {}
                                                """,
                                        // language=java
                                        """
                                                package org.apache.commons.lang3;

                                                public interface StringUtils {
                                                    boolean isBlank(String s);
                                                    boolean isEmpty(String s);
                                                    boolean isNotBlank(String s);
                                                    boolean isNotEmpty(String s);
                                                }
                                                """,
                                        // language=java
                                        """
                                                package org.springframework.util;

                                                public interface ObjectUtils {
                                                    boolean hasText(String s);
                                                    boolean isEmpty(String s);
                                                    boolean hasLength(String s);
                                                    boolean hasText(String s);
                                                }
                                                """,
                                        // language=java
                                        """
                                                package org.my.util;

                                                public interface Text {
                                                    boolean hasText(String s);
                                                    boolean isEmptyOrNull(String s);
                                                }
                                                """));
    }


    @Nested
    class SimpleNullComparison {
        @DocumentExample
        @Test
        void singleEqualsNullCase() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(String name) {
                                            if (name == null) {
                                                return this;
                                            }
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            return this;
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(@Nullable String name) {
                                            if (name == null) {
                                                return this;
                                            }
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void singleEqualsNotNullCase() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(String name) {
                                            if (name != null) {
                                                this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            }
                                            return this;
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(@Nullable String name) {
                                            if (name != null) {
                                                this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            }
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void compoundCondition() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(String name) {
                                            if (name == null || name.isBlank()) {
                                                return this;
                                            }
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            return this;
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(@Nullable String name) {
                                            if (name == null || name.isBlank()) {
                                                return this;
                                            }
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void nestedType() {
            rewriteRun(
                    //language=java
                    java(
                            "package a; public class B { public static class C {} }",
                            SourceSpec::skip
                    ),
                    //language=java
                    java(
                            """
                                    import a.B;
                                    public class PersonBuilder {
                                        public PersonBuilder setName(B.C name) {
                                            if (name == null) {
                                                return this;
                                            }
                                            return this;
                                        }
                                    }
                                    """,
                            """
                                    import a.B;
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        public PersonBuilder setName(B.@Nullable C name) {
                                            if (name == null) {
                                                return this;
                                            }
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void nestedTypeWithNonTypeUseAnnotation() {
            rewriteRun(
                    spec -> spec.recipe(new AnnotateNullableParameters("javax.annotation.CheckForNull", null)),
                    //language=java
                    java(
                            "package a; public class B { public static class C {} }",
                            SourceSpec::skip
                    ),
                    //language=java
                    java(
                            """
                                    import a.B;
                                    public class PersonBuilder {
                                        public PersonBuilder setName(B.C name) {
                                            if (name == null) {
                                                return this;
                                            }
                                            return this;
                                        }
                                    }
                                    """,
                            """
                                    import a.B;

                                    import javax.annotation.CheckForNull;

                                    public class PersonBuilder {
                                        public PersonBuilder setName(@CheckForNull B.C name) {
                                            if (name == null) {
                                                return this;
                                            }
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void finalVariableSpacing() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class Foo {
                                        public void bar(final String name) {
                                            if (name == null) {}
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    public class Foo {
                                        public void bar(@Nullable final String name) {
                                            if (name == null) {}
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-migrate-java/issues/934")
        @Test
        void arrayParameter() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class ArrayProcessor {
                                        public void processItems(String[] items) {
                                            if (items == null) {
                                                return;
                                            }
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    public class ArrayProcessor {
                                        public void processItems(String @Nullable[] items) {
                                            if (items == null) {
                                                return;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void annotateWhenDereferencedAfterGuardClause() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class Foo {
                                        public void process(String name) {
                                            if (name == null) {
                                                return;
                                            }
                                            System.out.println(name.toLowerCase());
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    public class Foo {
                                        public void process(@Nullable String name) {
                                            if (name == null) {
                                                return;
                                            }
                                            System.out.println(name.toLowerCase());
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Nested
    class UnchangedCode {

        @ParameterizedTest
        @ValueSource(strings = {"", "protected", "private"})
        void methodIsNotPublic(String accessModifier) {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package org.example;

                                    public class Test {
                                        %s String toUpperCase(String text) {
                                            if (text == null) {
                                                return "NA";
                                            }
                                            return text.toUpperCase();
                                        }
                                    }
                                    """.formatted(accessModifier)
                    )
            );
        }

        @Test
        void parameterIsNullableButIsAlreadyAnnotated() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import org.apache.commons.lang3.StringUtils;
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String first = "Unknown";
                                        private String last = "Unknown";

                                        public PersonBuilder setName(@Nullable String first, @Nullable String last) {
                                            if (first != null) {
                                                this.first = first;
                                            }
                                            if (last != null) {
                                                this.last = last;
                                            }
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @CsvSource({
                ", javax.annotation.CheckForNull",
                ", javax.annotation.Nullable",
                ", edu.umd.cs.findbugs.annotations.Nullable",
                ", edu.umd.cs.findbugs.annotations.CheckForNull",
                ", org.jetbrains.annotations.Nullable",
                ", org.springframework.lang.Nullable",
                "org.openrewrite.jgit.annotations.Nullable, javax.annotation.CheckForNull",
                "org.openrewrite.jgit.annotations.Nullable, javax.annotation.Nullable",
                "org.openrewrite.jgit.annotations.Nullable, edu.umd.cs.findbugs.annotations.Nullable",
                "org.openrewrite.jgit.annotations.Nullable, edu.umd.cs.findbugs.annotations.CheckForNull",
                "org.openrewrite.jgit.annotations.Nullable, org.jetbrains.annotations.Nullable",
                "org.openrewrite.jgit.annotations.Nullable, org.springframework.lang.Nullable",
        })
        @ParameterizedTest
        void parameterAlreadyAnnotatedWithKnownNullableAnnotation(@Nullable String targetAnnotation, String existingAnnotation) {
            String simpleAnnotation = existingAnnotation.substring(existingAnnotation.lastIndexOf('.') + 1);
            rewriteRun(
                    spec -> spec.recipe(new AnnotateNullableParameters(targetAnnotation, null)),
                    //language=java
                    java(
                            """
                                    import %s;

                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(@%s String name) {
                                            if (name == null) {
                                                return this;
                                            }
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            return this;
                                        }
                                    }
                                    """.formatted(existingAnnotation, simpleAnnotation)
                    )
            );
        }

        @Test
        void mixedAnnotationsOnlyAnnotatesUnannotatedParams() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import javax.annotation.CheckForNull;

                                    public class PersonBuilder {
                                        private String first = "Unknown";
                                        private String last = "Unknown";

                                        public PersonBuilder setName(@CheckForNull String first, String last) {
                                            if (first != null) {
                                                this.first = first;
                                            }
                                            if (last == null) {
                                                return this;
                                            }
                                            this.last = last;
                                            return this;
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    import javax.annotation.CheckForNull;

                                    public class PersonBuilder {
                                        private String first = "Unknown";
                                        private String last = "Unknown";

                                        public PersonBuilder setName(@CheckForNull String first, @Nullable String last) {
                                            if (first != null) {
                                                this.first = first;
                                            }
                                            if (last == null) {
                                                return this;
                                            }
                                            this.last = last;
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void parameterIsNotNullChecked() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package org.example;

                                    public class Test {
                                        public String toUpperCase(String text) {
                                            return text.toUpperCase();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void noChangeForOverrides() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class Foo {
                                        @Override
                                        public boolean equals(Object obj) {
                                            if (obj == null) {
                                                return false;
                                            }
                                            return true;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void noChangeForDifferentScopeVariableCheck() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class Foo {
                                        public void foo(Object obj) {
                                            new Object() {
                                                boolean bar(Object obj) {
                                                    if (obj == null) {
                                                        return false;
                                                    }
                                                   return true;
                                                }
                                            };
                                            return true;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void noChangeWhenParameterDereferencedBeforeNullCheck() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import org.jspecify.annotations.Nullable;

                                    public class Foo {
                                        public void processName(@Nullable String foo, String bar) {
                                            if (foo == null) {
                                                System.out.printf("Foo is null, but for some reason I'm also dereferencing bar for log purposes %s", bar.toLowerCase());
                                            }

                                            if (bar == null) {
                                                return;
                                            }
                                            System.out.println(bar);
                                        }
                                    }
                                    """
                    )
            );
        }
    }


    @Nested
    class KnownNullCheckers {

        @Test
        void objectsRequireNonNullElse() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Objects;

                                    class PersonBuilder {
                                        private String name;
                                        private String email;

                                        public PersonBuilder setName(String name) {
                                            this.name = Objects.requireNonNullElse(name, "Unknown");
                                            return this;
                                        }

                                        public PersonBuilder setNameWithFallback(String name, String fallback) {
                                            this.name = Objects.requireNonNullElse(name, fallback);
                                            return this;
                                        }

                                        public PersonBuilder setEmail(String email) {
                                            this.email = Objects.requireNonNullElseGet(email, () -> "default@example.com");
                                            return this;
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    import java.util.Objects;

                                    class PersonBuilder {
                                        private String name;
                                        private String email;

                                        public PersonBuilder setName(@Nullable String name) {
                                            this.name = Objects.requireNonNullElse(name, "Unknown");
                                            return this;
                                        }

                                        public PersonBuilder setNameWithFallback(@Nullable String name, String fallback) {
                                            this.name = Objects.requireNonNullElse(name, fallback);
                                            return this;
                                        }

                                        public PersonBuilder setEmail(@Nullable String email) {
                                            this.email = Objects.requireNonNullElseGet(email, () -> "default@example.com");
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void optionalOfNullable() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Optional;

                                    public class PersonService {

                                        public Optional<String> processValue(String value) {
                                            return Optional.ofNullable(value)
                                                    .filter(v -> !v.isEmpty())
                                                    .map(String::toUpperCase);
                                        }

                                        public Optional<String> wrapValue(String input) {
                                            // Direct usage of parameter in Optional.ofNullable
                                            return Optional.ofNullable(input);
                                        }

                                        public void conditionalWrap(String data) {
                                            Optional.ofNullable(data).ifPresent(d -> System.out.println(d));
                                        }
                                    }
                                    """,
                            """
                                    import org.jspecify.annotations.Nullable;

                                    import java.util.Optional;

                                    public class PersonService {

                                        public Optional<String> processValue(@Nullable String value) {
                                            return Optional.ofNullable(value)
                                                    .filter(v -> !v.isEmpty())
                                                    .map(String::toUpperCase);
                                        }

                                        public Optional<String> wrapValue(@Nullable String input) {
                                            // Direct usage of parameter in Optional.ofNullable
                                            return Optional.ofNullable(input);
                                        }

                                        public void conditionalWrap(@Nullable String data) {
                                            Optional.ofNullable(data).ifPresent(d -> System.out.println(d));
                                        }
                                    }
                                    """
                    )
            );
        }

        @CsvSource({
                "java.util.Objects, Objects.nonNull",
                "org.apache.commons.lang3.StringUtils, StringUtils.isNotBlank",
                "org.apache.commons.lang3.StringUtils, StringUtils.isNotEmpty",
        })
        @ParameterizedTest
        void knownMethodsPositiveInvocation(String pkg, String methodCall) {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import %s;
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(String name) {
                                            if (%s(name)) {
                                              this.name = name;
                                            }
                                            return this;
                                        }
                                    }
                                    """.formatted(pkg, methodCall),
                            """
                                    import %s;
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(@Nullable String name) {
                                            if (%s(name)) {
                                              this.name = name;
                                            }
                                            return this;
                                        }
                                    }
                                    """.formatted(pkg, methodCall)
                    )
            );
        }

        @CsvSource({
                "java.util.Objects, Objects.isNull",
                "org.apache.commons.lang3.StringUtils, StringUtils.isBlank",
                "org.apache.commons.lang3.StringUtils, StringUtils.isEmpty",
        })
        @ParameterizedTest
        void knownMethodsNegatedUnary(String pkg, String methodCall) {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import %s;
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(String name) {
                                            if (!%s(name)) {
                                                this.name = name;
                                            }
                                            return this;
                                        }
                                    }
                                    """.formatted(pkg, methodCall),
                            """
                                    import %s;
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String name = "Unknown";

                                        public PersonBuilder setName(@Nullable String name) {
                                            if (!%s(name)) {
                                                this.name = name;
                                            }
                                            return this;
                                        }
                                    }
                                    """.formatted(pkg, methodCall)
                    )
            );
        }

        @Test
        void withExpandedTrueFalseCheck() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import org.apache.commons.lang3.StringUtils;

                                    public class PersonBuilder {
                                        private String name = "Unknown";
                                        private String surname = "Unknown";

                                        public PersonBuilder setName(String name) {
                                            if (StringUtils.isEmpty(name) == true) {
                                                return this;
                                            }
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            return this;
                                        }

                                        public PersonBuilder setSurname(String surname) {
                                            if (StringUtils.isEmpty(surname) == false) {
                                                this.surname = surname.substring(0, 1).toUpperCase() + surname.substring(1);
                                            }
                                            return this;
                                        }
                                    }
                                    """,
                            """
                                    import org.apache.commons.lang3.StringUtils;
                                    import org.jspecify.annotations.Nullable;

                                    public class PersonBuilder {
                                        private String name = "Unknown";
                                        private String surname = "Unknown";

                                        public PersonBuilder setName(@Nullable String name) {
                                            if (StringUtils.isEmpty(name) == true) {
                                                return this;
                                            }
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                            return this;
                                        }

                                        public PersonBuilder setSurname(@Nullable String surname) {
                                            if (StringUtils.isEmpty(surname) == false) {
                                                this.surname = surname.substring(0, 1).toUpperCase() + surname.substring(1);
                                            }
                                            return this;
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Test
    void provideCustomNullableAnnotation() {
        rewriteRun(
                spec -> spec.recipe(new AnnotateNullableParameters("org.openrewrite.jgit.annotations.Nullable", null)),
                //language=java
                java(
                        """
                                public class PersonBuilder {
                                    private String name = "Unknown";

                                    public PersonBuilder setName(String name) {
                                        if (name == null) {
                                            return this;
                                        }
                                        this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                        return this;
                                    }
                                }
                                """,
                        """
                                import org.openrewrite.jgit.annotations.Nullable;

                                public class PersonBuilder {
                                    private String name = "Unknown";

                                    public PersonBuilder setName(@Nullable String name) {
                                        if (name == null) {
                                            return this;
                                        }
                                        this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                        return this;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void provideAdditionalNullCheckingMethods() {
        var additionalNullCheckingMethods = List.of("org.my.util.Text hasText(java.lang.String)", "org.my.util.Text isEmptyOrNull(java.lang.String)");
        rewriteRun(
                spec -> spec.recipe(new AnnotateNullableParameters(null, additionalNullCheckingMethods)),
                //language=java
                java(
                        """
                                import org.my.util.Text;

                                public class PersonBuilder {
                                    private String name = "Unknown";
                                    private String lastName = "Unknown";

                                    public PersonBuilder setInfo(String name, String lastName) {
                                        if (Text.hasText(name)) {
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                        }
                                        if (!Text.isEmptyOrNull(lastName)) {
                                            this.lastName = lastName.substring(0, 1).toUpperCase() + lastName.substring(1);
                                        }
                                        return this;
                                    }
                                }
                                """,
                        """
                                import org.jspecify.annotations.Nullable;
                                import org.my.util.Text;

                                public class PersonBuilder {
                                    private String name = "Unknown";
                                    private String lastName = "Unknown";

                                    public PersonBuilder setInfo(@Nullable String name, @Nullable String lastName) {
                                        if (Text.hasText(name)) {
                                            this.name = name.substring(0, 1).toUpperCase() + name.substring(1);
                                        }
                                        if (!Text.isEmptyOrNull(lastName)) {
                                            this.lastName = lastName.substring(0, 1).toUpperCase() + lastName.substring(1);
                                        }
                                        return this;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void unchangedWhenParameterDereferencedBeforeNullCheckingMethod() {
        var additionalNullCheckingMethods = List.of("org.my.util.Text isEmptyOrNull(java.lang.String)");
        rewriteRun(
                spec -> spec.recipe(new AnnotateNullableParameters(null, additionalNullCheckingMethods)),
                //language=java
                java(
                        """
                                import java.util.Map;
                                import org.my.util.Text;

                                public class PersonBuilder {
                                    private String name = "Unknown";

                                    public PersonBuilder setInfo(Map<String, String> infoMap) {
                                        if (!Text.isEmptyOrNull(infoMap.get("name"))) {
                                            this.name = infoMap.get("name");
                                        }
                                        return this;
                                    }
                                }
                                """
                )
        );
    }
}
