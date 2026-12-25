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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ExpectedToFail;
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.Tree;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.style.FallThroughStyle;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.TextComment;
import org.openrewrite.style.NamedStyles;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

import static org.openrewrite.java.Assertions.java;

@SuppressWarnings({"EnhancedSwitchMigration", "ConstantConditions", "StatementWithEmptyBody", "SwitchStatementWithTooFewBranches", "ReassignedVariable", "UnusedAssignment"})
class FallThroughTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new FallThrough());
    }

    @DocumentExample
    @Test
    void addBreakWhenPreviousCaseHasCodeButLacksBreak() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    int i;
                                    {
                                        switch (i) {
                                        case 0:
                                            i++;
                                        case 99:
                                            i++;
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    int i;
                                    {
                                        switch (i) {
                                        case 0:
                                            i++;
                                            break;
                                        case 99:
                                            i++;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"drop through", "drop-through", "DROP THROUGH", "drops through", "fall through", "FALL-THROUGH", "$FALL-THROUGH$"})
    void switchHeaderReliefVariations(String comment) {
        rewriteRun(
                java(
                        """
                                class A {
                                    void test(int size) {
                                        switch (size) { // %s
                                            case 3:
                                                System.out.println(3);
                                            case 2:
                                                System.out.println(2);
                                            case 1:
                                                System.out.println(1);
                                        }
                                        switch (size) {
                                            case 2:
                                                System.out.println(2); // %s
                                            case 1:
                                                System.out.println(1);
                                        }
                                    }
                                }
                                """.formatted(comment, comment)
                )
        );
    }

    @Test
    void headerReliefDoesNotRelieveNestedSwitch() {
        rewriteRun(
                java(
                        """
                                class A {
                                    void test(int size, int nested) {
                                        switch (size) { // drop through
                                            case 3:
                                                switch (nested) {
                                                    case 1:
                                                        System.out.println(1);
                                                    case 2:
                                                        System.out.println(2);
                                                }
                                            case 2:
                                                System.out.println(2);
                                            case 1:
                                                System.out.println(1);
                                        }
                                    }
                                }
                                """,
                        """
                                class A {
                                    void test(int size, int nested) {
                                        switch (size) { // drop through
                                            case 3:
                                                switch (nested) {
                                                    case 1:
                                                        System.out.println(1);
                                                        break;
                                                    case 2:
                                                        System.out.println(2);
                                                }
                                            case 2:
                                                System.out.println(2);
                                            case 1:
                                                System.out.println(1);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"copy entries", "raindrop through the roof", "waterfall through rocks"})
    void unrelatedHeaderStillAddsBreak(String comment) {
        rewriteRun(
                java(
                        """
                                class A {
                                    void test(int size) {
                                        switch (size) { // %s
                                            case 2:
                                                System.out.println(2);
                                            case 1:
                                                System.out.println(1);
                                        }
                                    }
                                }
                                """.formatted(comment),
                        """
                                class A {
                                    void test(int size) {
                                        switch (size) { // %s
                                            case 2:
                                                System.out.println(2);
                                                break;
                                            case 1:
                                                System.out.println(1);
                                        }
                                    }
                                }
                                """.formatted(comment)
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/14")
    @Test
    void switchExpressionInsideSwitchStatement() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void statement() {
                                    }

                                    void test() {
                                        switch (2) {
                                            case 0:
                                                switch (3) {
                                                    case 1 -> statement();
                                                    case 3 -> {
                                                        statement();
                                                        statement();
                                                    }
                                                }
                                            case 2:
                                                statement();
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void statement() {
                                    }

                                    void test() {
                                        switch (2) {
                                            case 0:
                                                switch (3) {
                                                    case 1 -> statement();
                                                    case 3 -> {
                                                        statement();
                                                        statement();
                                                    }
                                                }
                                                break;
                                            case 2:
                                                statement();
                                                break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void checkLastCaseGroupAddsBreakToLastCase() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().styles(
                        List.of(
                                new NamedStyles(
                                        Tree.randomId(), "test", "test", "test", Set.of(),
                                        List.of(new FallThroughStyle(true)))))
                ),
                //language=java
                java(
                        """
                                public class A {
                                    int i;
                                    {
                                        switch (i) {
                                        case 0:
                                        case 99:
                                            i++;
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    int i;
                                    {
                                        switch (i) {
                                        case 0:
                                        case 99:
                                            i++;
                                            break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @ExpectedToFail
    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/229")
    @Test
    void switchAsLastStatement() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public int m(int i) {
                                        switch (i) {
                                            case 0:
                                                if (true) return i;
                                            default:
                                                throw new IllegalStateException();
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    public int m(int i) {
                                        switch (i) {
                                            case 0:
                                                if (true) return i;
                                                // fall through
                                            default:
                                                throw new IllegalStateException();
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void nestedBlocks() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public int n(int i) {
                                        switch (i) {
                                            case 1:
                                                try {
                                                    if (true) {
                                                        return 1;
                                                    }
                                                } catch (Exception e) {
                                                    if (true) {
                                                        return 1;
                                                    }
                                                }
                                            default:
                                                throw new IllegalStateException();
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    public int n(int i) {
                                        switch (i) {
                                            case 1:
                                                try {
                                                    if (true) {
                                                        return 1;
                                                    }
                                                } catch (Exception e) {
                                                    if (true) {
                                                        return 1;
                                                    }
                                                }
                                                break;
                                            default:
                                                throw new IllegalStateException();
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/460")
    @Test
    void addBreakWhenCodeFollowsGuardedEarlyExit() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    public void n(int i, boolean b) {
                                        switch (i) {
                                            case 0:
                                                if (b) {
                                                    break;
                                                }
                                                System.out.println("zero");
                                            case 1:
                                                System.out.println("one");
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    public void n(int i, boolean b) {
                                        switch (i) {
                                            case 0:
                                                if (b) {
                                                    break;
                                                }
                                                System.out.println("zero");
                                                break;
                                            case 1:
                                                System.out.println("one");
                                                break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void addBreakWhenElseCompletes() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void n(int i, boolean b) {
                                        switch (i) {
                                            case 0:
                                                if (b) {
                                                    return;
                                                } else {
                                                    System.out.println("zero");
                                                }
                                            case 1:
                                                System.out.println("one");
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class A {
                                    void n(int i, boolean b) {
                                        switch (i) {
                                            case 0:
                                                if (b) {
                                                    return;
                                                } else {
                                                    System.out.println("zero");
                                                }
                                                break;
                                            case 1:
                                                System.out.println("one");
                                                break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void addBreakAfterNestedSwitchThatCompletes() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void n(int i, int j) {
                                        switch (i) {
                                            case 0:
                                                switch (j) {
                                                    case 0:
                                                        System.out.println("zero");
                                                        break;
                                                    default:
                                                        return;
                                                }
                                            case 1:
                                                System.out.println("one");
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class A {
                                    void n(int i, int j) {
                                        switch (i) {
                                            case 0:
                                                switch (j) {
                                                    case 0:
                                                        System.out.println("zero");
                                                        break;
                                                    default:
                                                        return;
                                                }
                                                break;
                                            case 1:
                                                System.out.println("one");
                                                break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void addBreakAfterDoWhileThatContinues() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void n(int i, java.util.Iterator<String> it) {
                                        switch (i) {
                                            case 0:
                                                do {
                                                    if (it.next().isEmpty()) {
                                                        continue;
                                                    }
                                                    return;
                                                } while (it.hasNext());
                                            case 1:
                                                System.out.println("one");
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class A {
                                    void n(int i, java.util.Iterator<String> it) {
                                        switch (i) {
                                            case 0:
                                                do {
                                                    if (it.next().isEmpty()) {
                                                        continue;
                                                    }
                                                    return;
                                                } while (it.hasNext());
                                                break;
                                            case 1:
                                                System.out.println("one");
                                                break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void addBreaksFallthroughCasesComprehensive() {
        rewriteRun(
                //language=java
                java(
                        """
                                public class A {
                                    int i;
                                    {
                                        switch (i) {
                                        case 0:
                                            i++; // fall through

                                        case 1:
                                            i++;
                                            // falls through
                                        case 2:
                                        case 3: {{
                                        }}
                                        case 4: {
                                            i++;
                                        }
                                        // fallthrough
                                        case 5:
                                            i++;
                                        /* fallthrough */case 6:
                                            i++;
                                            // fall-through
                                        case 7:
                                            i++;
                                            break;
                                        case 8: {
                                            // fallthrough
                                        }
                                        case 9:
                                            i++;
                                        }
                                    }
                                }
                                """,
                        """
                                public class A {
                                    int i;
                                    {
                                        switch (i) {
                                        case 0:
                                            i++; // fall through

                                        case 1:
                                            i++;
                                            // falls through
                                        case 2:
                                        case 3: {{
                                            break;
                                        }}
                                        case 4: {
                                            i++;
                                        }
                                        // fallthrough
                                        case 5:
                                            i++;
                                        /* fallthrough */case 6:
                                            i++;
                                            // fall-through
                                        case 7:
                                            i++;
                                            break;
                                        case 8: {
                                            // fallthrough
                                        }
                                        case 9:
                                            i++;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void infiniteLoopWithBreak() {
        rewriteRun(
                //language=java
                java(
                        """
                                enum Enum {
                                    A, B
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        switch(a) {
                                            case A:
                                                while (true) {
                                                    break;
                                                }
                                            default:
                                        }
                                    }
                                }
                                """,
                        """
                                enum Enum {
                                    A, B
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        switch(a) {
                                            case A:
                                                while (true) {
                                                    break;
                                                }
                                                break;
                                            default:
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void nestedSwitch() {
        rewriteRun(
                //language=java
                java(
                        """
                                enum Enum {
                                    A, B
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        switch(a) {
                                            case A:
                                            default:
                                                switch (a) {
                                                    case B:
                                                        System.out.println("B");
                                                    default:
                                                        System.out.print("other");
                                                }
                                        }
                                    }
                                }
                                """,
                        """
                                enum Enum {
                                    A, B
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        switch(a) {
                                            case A:
                                            default:
                                                switch (a) {
                                                    case B:
                                                        System.out.println("B");
                                                        break;
                                                    default:
                                                        System.out.print("other");
                                                }
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void returnNestedInLiteralTrue() {
        rewriteRun(
                //language=java
                java(
                        """
                                enum Enum {
                                    A, B, C, D
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        switch(a) {
                                            case A:
                                                for (; true; ) {
                                                    return;
                                                }
                                            case B:
                                                while (true) {
                                                    return;
                                                }
                                            case C:
                                                for (; true; ) {
                                                    if (false) {
                                                        break;
                                                    }
                                                    return;
                                                }
                                            case D:
                                                while (true) {
                                                    if (false) {
                                                        break;
                                                    }
                                                    return;
                                                }
                                            default:
                                        }
                                    }
                                }
                                """,
                        """
                                enum Enum {
                                    A, B, C, D
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        switch(a) {
                                            case A:
                                                for (; true; ) {
                                                    return;
                                                }
                                            case B:
                                                while (true) {
                                                    return;
                                                }
                                            case C:
                                                for (; true; ) {
                                                    if (false) {
                                                        break;
                                                    }
                                                    return;
                                                }
                                                break;
                                            case D:
                                                while (true) {
                                                    if (false) {
                                                        break;
                                                    }
                                                    return;
                                                }
                                                break;
                                            default:
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void returnNestedInInfiniteForLoop() {
        rewriteRun(
                //language=java
                java(
                        """
                                enum Enum {
                                    A, B
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        switch(a) {
                                            case A:
                                                for (; ; ) {
                                                    return;
                                                }
                                            case B:
                                                for (; ; ) {
                                                    if (false) {
                                                        break;
                                                    }
                                                    return;
                                                }
                                            default:
                                        }
                                    }
                                }
                                """,
                        """
                                enum Enum {
                                    A, B
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        switch(a) {
                                            case A:
                                                for (; ; ) {
                                                    return;
                                                }
                                            case B:
                                                for (; ; ) {
                                                    if (false) {
                                                        break;
                                                    }
                                                    return;
                                                }
                                                break;
                                            default:
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void returnNestedInNonFinalBooleanInfiniteLoop() {
        rewriteRun(
                //language=java
                java(
                        """
                                enum Enum {
                                    A
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        boolean b = true;
                                        switch(a) {
                                            case A:
                                                while (b) {
                                                    return;
                                                }
                                            default:
                                        }
                                    }
                                }
                                """,
                        """
                                enum Enum {
                                    A
                                }
                                public class Test {
                                    void foo(Enum a) {
                                        boolean b = true;
                                        switch(a) {
                                            case A:
                                                while (b) {
                                                    return;
                                                }
                                                break;
                                            default:
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void switchHeaderDocumentsCountdownFallThrough() {
            rewriteRun(
                    java(
                            """
                                    class SmallMap {
                                        void copy(int size, java.util.Map<String, String> map) {
                                            switch (size) { // drop through
                                                case 3:
                                                    map.put("three", "3");
                                                case 2:
                                                    map.put("two", "2");
                                                case 1:
                                                    map.put("one", "1");
                                            }
                                        }
                                        int hash(int size) {
                                            int hash = 0;
                                            switch (size) { // drop through
                                                case 3:
                                                    hash += 3;
                                                case 2:
                                                    hash += 2;
                                                case 1:
                                                    hash += 1;
                                            }
                                            return hash;
                                        }
                                        String format(int size) {
                                            StringBuilder result = new StringBuilder();
                                            switch (size) { // drop through
                                                case 3:
                                                    result.append("three,");
                                                case 2:
                                                    result.append("two,");
                                                case 1:
                                                    result.append("one");
                                            }
                                            return result.toString();
                                        }
                                    }
                                    """,
                            spec -> spec.beforeRecipe(cu -> {
                                var type = cu.getClasses().getFirst();
                                var method = (J.MethodDeclaration) type.getBody().getStatements().getFirst();
                                var sw = (J.Switch) method.getBody().getStatements().getFirst();
                                assertThat(sw.getCases().getStatements().getFirst().getComments())
                                        .singleElement().satisfies(comment -> assertThat(
                                        ((TextComment) comment).getText()).isEqualTo(" drop through"));
                            })
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/173")
        @Test
        void switchInSwitch() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    class Test {
                                        void test(int day) {
                                            switch (day) {
                                                case 1:
                                                    int month = 1;
                                                    switch (month) {
                                                        case 1:
                                                            return "January";
                                                        default:
                                                            return "no valid month";
                                                    }
                                                default:
                                                    return "No valid day";
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void switchExpressions() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        int test(int n) {
                                            return switch(n) {
                                               case 1 -> n+1;
                                               case 2 -> n+2;
                                               default -> n;
                                            };
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotAddBreakWhenPreviousCaseDoesNotContainCode() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        int i;
                                        {
                                            switch (i) {
                                            case 0:
                                            case 99:
                                                i++;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void acceptableStatementsAreBreakOrReturnOrThrowOrContinue() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        int i;
                                        {
                                            switch (i) {
                                            case 0:
                                                i++;
                                                break;
                                            case 1:
                                                i++;
                                                return;
                                            case 2:
                                                i++;
                                                throw new Exception();
                                            case 3:
                                                i++;
                                                continue;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void reliefPatternExpectedMatchesVariations() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        int i;
                                        {
                                            switch (i) {
                                            case 0:
                                                i++; // fall through
                                            case 1:
                                                i++; // falls through
                                            case 2:
                                                i++; // fallthrough
                                            case 3:
                                                i++; // fallthrough
                                            case 4:
                                                i++; // fall-through
                                            case 5:
                                                i++; // fallthrough
                                            case 99:
                                                i++;
                                                break;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void handlesSwitchesWithOneOrNoneCases() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public void noCase(int i) {
                                            switch (i) {
                                            }
                                        }

                                        public void oneCase(int i) {
                                            switch (i) {
                                                case 0:
                                                    i++;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void abortOnAbruptCompletion() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public void noCase(int i) {
                                            for (;;) {
                                                switch (i) {
                                                    case 0:
                                                        if (true)
                                                            return;
                                                        else
                                                            break;
                                                    case 1:
                                                        if (true)
                                                            return;
                                                        else {
                                                            {
                                                                continue;
                                                            }
                                                        }
                                                    case 2:
                                                        try {
                                                            return;
                                                        } catch (Exception e) {
                                                            return;
                                                        }
                                                    default:
                                                        System.out.println("default");
                                                }
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/460")
        @Test
        void doNotAddBreakAfterGuardedEarlyExit() {
            // Reduced from quarkus JavadocToAsciidocTransformer.appendEscapedAsciiDoc; the `]` case
            // deliberately falls through to the shared escaping branch when not in inline macro mode.
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public void escape(String text, boolean inlineMacroMode) {
                                            StringBuilder sb = new StringBuilder();
                                            boolean escaping = false;
                                            for (int i = 0; i < text.length(); i++) {
                                                char ch = text.charAt(i);
                                                switch (ch) {
                                                    case ']':
                                                        if (inlineMacroMode) {
                                                            sb.append("&#93;");
                                                            break;
                                                        }
                                                    case '#':
                                                    case '*':
                                                        if (!escaping) {
                                                            sb.append("++");
                                                            escaping = true;
                                                        }
                                                        sb.append(ch);
                                                        break;
                                                    default:
                                                        sb.append(ch);
                                                }
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/460")
        @Test
        void doNotAddBreakAfterGuardedEarlyExitInsideBlock() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class A {
                                        public void n(int i, boolean b) {
                                            switch (i) {
                                                case 0: {
                                                    if (b) {
                                                        System.out.println("zero");
                                                        break;
                                                    }
                                                }
                                                case 1:
                                                    System.out.println("one");
                                                    break;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotAddBreakAfterSynchronizedReturn() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        int n(int i, Object lock) {
                                            switch (i) {
                                                case 0:
                                                    synchronized (lock) {
                                                        return 0;
                                                    }
                                                case 1:
                                                    return 1;
                                            }
                                            return 2;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void returnNestedInFinalBooleanInfiniteLoop() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    enum Enum {
                                        A, B, C
                                    }
                                    public class Test {

                                        final boolean classBoolean = true;

                                        void foo(Enum a) {
                                            final boolean methodBoolean = true;
                                            switch(a) {
                                                case A:
                                                    while (classBoolean) {
                                                        return;
                                                    }
                                                case B:
                                                    while (methodBoolean) {
                                                        return;
                                                    }
                                                case C:
                                                    final boolean caseBoolean = true;
                                                    while (caseBoolean) {
                                                        return;
                                                    }
                                                default:
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
