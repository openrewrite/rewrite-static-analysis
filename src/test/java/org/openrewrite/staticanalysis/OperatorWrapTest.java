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
import org.openrewrite.Tree;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.format.AutoFormatVisitor;
import org.openrewrite.java.style.Checkstyle;
import org.openrewrite.java.style.OperatorWrapStyle;
import org.openrewrite.java.tree.J;
import org.openrewrite.style.NamedStyles;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpec;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings({"StringConcatenationMissingWhitespace", "ConstantConditions", "CStyleArrayDeclaration"})
class OperatorWrapTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new OperatorWrap(null));
    }

    @DocumentExample
    @Test
    void binaryOnNewline() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle())),
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        String s = "aaa" +
                                                "b" + "c";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        String s = "aaa"
                                                + "b" + "c";
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    private static List<NamedStyles> operatorWrapStyle() {
        return operatorWrapStyle(style -> style);
    }

    private static List<NamedStyles> operatorWrapStyle(UnaryOperator<OperatorWrapStyle> with) {
        return List.of(
                new NamedStyles(
                        Tree.randomId(), "test", "test", "test", Set.of(),
                        List.of(with.apply(Checkstyle.operatorWrapStyle()))
                )
        );
    }

    @Test
    void binaryOnEndOfLine() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withWrapOption(OperatorWrapStyle.WrapOption.EOL)))),
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        String s = "aaa"
                                                + "b" + "c";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        String s = "aaa" +
                                                "b" + "c";
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void typeParameterOnNewline() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle())),
                //language=java
                java(
                        """
                                import java.io.Serializable;

                                class Test {
                                    static <T extends Serializable &
                                            Comparable<T>> T method0() {
                                        return null;
                                    }

                                    static <T extends Serializable> T method1() {
                                        return null;
                                    }
                                }
                                """,
                        """
                                import java.io.Serializable;

                                class Test {
                                    static <T extends Serializable
                                            & Comparable<T>> T method0() {
                                        return null;
                                    }

                                    static <T extends Serializable> T method1() {
                                        return null;
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void typeParameterOnEndOfLine() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withWrapOption(OperatorWrapStyle.WrapOption.EOL)))),
                //language=java
                java(
                        """
                                import java.io.Serializable;

                                class Test {
                                    static <T extends Serializable
                                            & Comparable<T>> T method0() {
                                        return null;
                                    }

                                    static <T extends Serializable> T method1() {
                                        return null;
                                    }
                                }
                                """,
                        """
                                import java.io.Serializable;

                                class Test {
                                    static <T extends Serializable &
                                            Comparable<T>> T method0() {
                                        return null;
                                    }

                                    static <T extends Serializable> T method1() {
                                        return null;
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void instanceOfOnNewline() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle())),
                //language=java
                java(
                        """
                                class Test {
                                    static Object method(Object s) {
                                        if (s instanceof
                                                String) {
                                            return null;
                                        }
                                        return s;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static Object method(Object s) {
                                        if (s
                                                instanceof String) {
                                            return null;
                                        }
                                        return s;
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void instanceOfOnEndOfLine() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withWrapOption(OperatorWrapStyle.WrapOption.EOL)))),
                //language=java
                java(
                        """
                                class Test {
                                    static Object method(Object s) {
                                        if (s
                                                instanceof String) {
                                            return null;
                                        }
                                        return s;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static Object method(Object s) {
                                        if (s instanceof
                                                String) {
                                            return null;
                                        }
                                        return s;
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void ternaryOnNewline() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle())),
                //language=java
                java(
                        """
                                class Test {
                                    static String method(String s) {
                                        return s.contains("a") ?
                                                "truePart" :
                                                "falsePart";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static String method(String s) {
                                        return s.contains("a")
                                                ? "truePart"
                                                : "falsePart";
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void ternaryOnNewlineIgnoringColon() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withColon(false)))),
                //language=java
                java(
                        """
                                class Test {
                                    static String method(String s) {
                                        return s.contains("a") ?
                                                "truePart" :
                                                "falsePart";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static String method(String s) {
                                        return s.contains("a")
                                                ? "truePart" :
                                                "falsePart";
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void ternaryOnEndOfLine() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withWrapOption(OperatorWrapStyle.WrapOption.EOL)))),
                //language=java
                java(
                        """
                                class Test {
                                    static String method(String s) {
                                        return s.contains("a")
                                                ? "truePart"
                                                : "falsePart";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static String method(String s) {
                                        return s.contains("a") ?
                                                "truePart" :
                                                "falsePart";
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void assignmentOperatorOnNewline() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withAssign(true)
                                .withDivAssign(true)
                                .withPlusAssign(true)
                                .withMinusAssign(true)
                                .withStarAssign(true)
                                .withModAssign(true)
                                .withSrAssign(true)
                                .withBsrAssign(true)
                                .withSlAssign(true)
                                .withBxorAssign(true)
                                .withBorAssign(true)
                                .withBandAssign(true)
                ))),
                //language=java
                java(
                        """
                                class Test {
                                    static int method() {
                                        int a = 0;
                                        a /=
                                                1;
                                        a +=
                                                1;
                                        return a;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static int method() {
                                        int a = 0;
                                        a
                                                /= 1;
                                        a
                                                += 1;
                                        return a;
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void assignmentOperatorOnEndOfLine() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withWrapOption(OperatorWrapStyle.WrapOption.EOL)
                                .withAssign(true)
                                .withDivAssign(true)
                                .withPlusAssign(true)
                                .withMinusAssign(true)
                                .withStarAssign(true)
                                .withModAssign(true)
                                .withSrAssign(true)
                                .withBsrAssign(true)
                                .withSlAssign(true)
                                .withBxorAssign(true)
                                .withBorAssign(true)
                                .withBandAssign(true)
                ))),
                //language=java
                java(
                        """
                                class Test {
                                    static int method() {
                                        int a = 0;
                                        a
                                                /= 1;
                                        a
                                                += 1;
                                        return a;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static int method() {
                                        int a = 0;
                                        a /=
                                                1;
                                        a +=
                                                1;
                                        return a;
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void memberReferenceOnNewline() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withMethodRef(true)))),
                //language=java
                java(
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    static void methodStream(Stream<Object> stream) {
                                        stream.forEach(System.out::
                                                println);
                                    }
                                }
                                """,
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    static void methodStream(Stream<Object> stream) {
                                        stream.forEach(System.out
                                                ::println);
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void memberReferenceOnEndOfLine() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withWrapOption(OperatorWrapStyle.WrapOption.EOL).withMethodRef(true)))),
                //language=java
                java(
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    static void methodStream(Stream<Object> stream) {
                                        stream.forEach(System.out
                                                ::println);
                                    }
                                }
                                """,
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    static void methodStream(Stream<Object> stream) {
                                        stream.forEach(System.out::
                                                println);
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void assignmentOnNewline() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withAssign(true)))),
                //language=java
                java(
                        """
                                class Test {
                                    static int method() {
                                        int n;
                                        n =
                                                1;
                                        return n;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static int method() {
                                        int n;
                                        n
                                                = 1;
                                        return n;
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void assignmentOnEndOfLine() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withWrapOption(OperatorWrapStyle.WrapOption.EOL).withAssign(true)))),
                //language=java
                java(
                        """
                                class Test {
                                    static int method() {
                                        int n;
                                        n
                                                = 1;
                                        return n;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static int method() {
                                        int n;
                                        n =
                                                1;
                                        return n;
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void variableOnNewline() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withAssign(true)))),
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        int n =
                                                1;
                                        int nArr[] =
                                                new int[0];
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        int n
                                                = 1;
                                        int nArr[]
                                                = new int[0];
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void variableOnEndOfLine() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle(style ->
                        style.withWrapOption(OperatorWrapStyle.WrapOption.EOL).withAssign(true)))),
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        int n
                                                = 1;
                                        int nArr[]
                                                = new int[0];
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        int n =
                                                1;
                                        int nArr[] =
                                                new int[0];
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    private static Consumer<SourceSpec<J.CompilationUnit>> autoFormatIsIdempotent() {
        return spec -> spec.afterRecipe(cu ->
                assertThat(new AutoFormatVisitor<>().visit(cu, 0)).isEqualTo(cu));
    }

    @Test
    void allowOverrideOfDetectedStyle() {
        rewriteRun(
                spec -> spec
                        .recipe(new OperatorWrap(OperatorWrapStyle.WrapOption.EOL))
                        .parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle())),
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        String s = "aaa" +
                                                "b"
                                                + "c";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        String s = "aaa" +
                                                "b" +
                                                "c";
                                    }
                                }
                                """,
                        autoFormatIsIdempotent()
                )
        );
    }

    @Test
    void recordPatternInstanceOf() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(operatorWrapStyle())),
                //language=java
                java(
                        """
                                import java.util.Arrays;
                                import java.util.Objects;

                                record SomeRecord(int field, byte[] value) {
                                    @Override
                                    public boolean equals(Object o) {
                                        if (this == o) return true;
                                        if (!(o instanceof SomeRecord f)) {
                                            return false;
                                        }
                                        return field == f.field
                                               && Arrays.equals(value, f.value);
                                    }

                                    @Override
                                    public int hashCode() {
                                        return 31 * Objects.hash(field) + Arrays.hashCode(value);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void binaryOnEndOfLineKeepsCommentOnOwnLine() {
        rewriteRun(
                spec -> spec.recipe(new OperatorWrap(OperatorWrapStyle.WrapOption.EOL)),
                //language=java
                java(
                        """
                                class Test {
                                    static boolean method(Object o) {
                                        return o instanceof String
                                                /* only strings */
                                                && !((String) o).isEmpty();
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static boolean method(Object o) {
                                        return o instanceof String &&
                                                /* only strings */
                                                !((String) o).isEmpty();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void ternaryOnEndOfLineKeepsLineComment() {
        rewriteRun(
                spec -> spec.recipe(new OperatorWrap(OperatorWrapStyle.WrapOption.EOL)),
                //language=java
                java(
                        """
                                class Test {
                                    static String method(boolean b) {
                                        return b
                                                ? "yes"
                                                // fallback
                                                : "no";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static String method(boolean b) {
                                        return b ?
                                                "yes" :
                                                // fallback
                                                "no";
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void binaryOnNewlineKeepsCommentOnOwnLine() {
        rewriteRun(
                spec -> spec.recipe(new OperatorWrap(OperatorWrapStyle.WrapOption.NL)),
                //language=java
                java(
                        """
                                class Test {
                                    static boolean method(Object o) {
                                        return o instanceof String &&
                                                // only strings
                                                !((String) o).isEmpty();
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static boolean method(Object o) {
                                        return o instanceof String
                                                // only strings
                                                && !((String) o).isEmpty();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotChangeOperatorOnNewlineNextToComment() {
        rewriteRun(
                spec -> spec.recipe(new OperatorWrap(OperatorWrapStyle.WrapOption.NL)),
                //language=java
                java(
                        """
                                class Test {
                                    static boolean method(boolean cheap, boolean expensive) {
                                        return cheap /* evaluated first */ &&
                                                expensive;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void typeParameterOnNewlineKeepsCommentOnOwnLine() {
        rewriteRun(
                spec -> spec.recipe(new OperatorWrap(OperatorWrapStyle.WrapOption.NL)),
                //language=java
                java(
                        """
                                import java.io.Serializable;

                                class Test {
                                    static <T extends Serializable &
                                            // comparable too
                                            Comparable<T> &
                                            Cloneable> T method() {
                                        return null;
                                    }
                                }
                                """,
                        """
                                import java.io.Serializable;

                                class Test {
                                    static <T extends Serializable
                                            // comparable too
                                            & Comparable<T>
                                            & Cloneable> T method() {
                                        return null;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void typeParameterOnEndOfLineKeepsCommentOnOwnLine() {
        rewriteRun(
                spec -> spec.recipe(new OperatorWrap(OperatorWrapStyle.WrapOption.EOL)),
                //language=java
                java(
                        """
                                import java.io.Serializable;

                                class Test {
                                    static <T extends Serializable
                                            // comparable too
                                            & Comparable<T>
                                            & Cloneable> T method() {
                                        return null;
                                    }
                                }
                                """,
                        """
                                import java.io.Serializable;

                                class Test {
                                    static <T extends Serializable &
                                            // comparable too
                                            Comparable<T> &
                                            Cloneable> T method() {
                                        return null;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotChangeOperatorOnEndOfLineNextToComment() {
        rewriteRun(
                spec -> spec.recipe(new OperatorWrap(OperatorWrapStyle.WrapOption.EOL)),
                //language=java
                java(
                        """
                                class Test {
                                    static boolean method(boolean cheap, boolean expensive) {
                                        return cheap
                                                && /* evaluated last */ expensive;
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class Kotlin {
        @Test
        void doesNotMoveBinaryOperatorToNewLineInKotlin() {
            // In Kotlin a newline ends an expression, so a leading binary operator is parsed as a unary
            // operator on a new statement. Moving `+` to the start of the next line breaks the code.
            rewriteRun(
                    kotlin(
                            """
                                    fun method(): String {
                                        val s = "aaa" + "b" +
                                            "c"
                                        return s
                                    }
                                    """
                    )
            );
        }
    }
}
