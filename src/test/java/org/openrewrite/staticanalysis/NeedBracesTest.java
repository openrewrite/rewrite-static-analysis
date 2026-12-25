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
import org.openrewrite.Tree;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.style.Checkstyle;
import org.openrewrite.java.style.NeedBracesStyle;
import org.openrewrite.style.NamedStyles;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;
import static org.openrewrite.ruby.Assertions.ruby;

@SuppressWarnings({
        "InfiniteLoopStatement",
        "IfStatementWithIdenticalBranches",
        "LoopStatementThatDoesntLoop",
        "StatementWithEmptyBody",
        "UnusedAssignment",
        "ConstantConditions",
        "ClassInitializerMayBeStatic",
        "UnnecessaryReturnStatement",
        "DuplicateCondition"})
class NeedBracesTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new NeedBraces());
    }

    @DocumentExample
    @Test
    void addBraces() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void addToWhile() {
                                        while (true) ;
                                    }

                                    static void addToWhileWithBody() {
                                        while (true) return;
                                    }

                                    static void addToIf(int n) {
                                        if (n == 1) return;
                                        // foo
                                    }

                                    static void addToIfElse(int n) {
                                        if (n == 1) return;
                                        else return;
                                    }

                                    static void addToIfElseIfElse(int n) {
                                        if (n == 1) return;
                                        else if (n == 2) return;
                                        else return;
                                    }

                                    static void addToDoWhile(Object obj) {
                                        do obj.notify(); while (true);
                                    }

                                    static void addToIterativeFor(Object obj) {
                                        for (int i = 0; ; ) obj.notify();
                                    }

                                    static void addToForEach(int[] arr) {
                                        for (int i : arr) System.out.println(i);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void addToWhile() {
                                        while (true) {
                                        }
                                    }

                                    static void addToWhileWithBody() {
                                        while (true) {
                                            return;
                                        }
                                    }

                                    static void addToIf(int n) {
                                        if (n == 1) {
                                            return;
                                        }
                                        // foo
                                    }

                                    static void addToIfElse(int n) {
                                        if (n == 1) {
                                            return;
                                        } else {
                                            return;
                                        }
                                    }

                                    static void addToIfElseIfElse(int n) {
                                        if (n == 1) {
                                            return;
                                        } else if (n == 2) {
                                            return;
                                        } else {
                                            return;
                                        }
                                    }

                                    static void addToDoWhile(Object obj) {
                                        do {
                                            obj.notify();
                                        } while (true);
                                    }

                                    static void addToIterativeFor(Object obj) {
                                        for (int i = 0; ; ) {
                                            obj.notify();
                                        }
                                    }

                                    static void addToForEach(int[] arr) {
                                        for (int i : arr) {
                                            System.out.println(i);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    private static Consumer<RecipeSpec> needsBraces(UnaryOperator<NeedBracesStyle> with) {
        return spec -> spec.parser(JavaParser.fromJavaVersion().styles(
                List.of(
                        new NamedStyles(
                                Tree.randomId(), "test", "test", "test", Set.of(),
                                List.of(with.apply(Checkstyle.needBracesStyle())))))
        );
    }

    @Test
    void allowEmptyLoopBody() {
        rewriteRun(
                needsBraces(style -> style.withAllowEmptyLoopBody(true)),
                //language=java
                java(
                        """
                                class Test {
                                    static void emptyWhile() {
                                        while (true) ;
                                    }

                                    static void emptyForIterative() {
                                        for (int i = 0; i < 10; i++) ;
                                    }

                                    static void emptyForEach(int[] arr) {
                                        for (int i : arr) ;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void allowSingleLineStatement() {
        rewriteRun(
                needsBraces(style -> style.withAllowSingleLineStatement(true)),
                //language=java
                java(
                        """
                                class Test {
                                    static void allowIf(int n) {
                                        if (n == 1) return;
                                    }

                                    static void allowIfElse(int n) {
                                        if (n == 1) return;
                                        else return;
                                    }

                                    static void allowIfElseIfElse(int n) {
                                        if (n == 1) return;
                                        else if (n == 2) return;
                                        else return;
                                    }

                                    static void allowWhileWithBody() {
                                        while (true) return;
                                    }

                                    static void allowDoWhileWithBody(Object obj) {
                                        do obj.notify(); while (true);
                                    }

                                    static void allowForIterativeWithBody(Object obj) {
                                        for (int i = 0; ; ) obj.notify();
                                    }

                                    static void allowForEachWithBody(int[] arr) {
                                        for (int i : arr) System.out.println(i);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotAllowLoopsWithEmptyBodyWhenSingleLineStatementAreAllowed() {
        rewriteRun(
                needsBraces(style -> style.withAllowSingleLineStatement(true)),
                //language=java
                java(
                        """
                                class Test {
                                    static void doNotAllowWhileWithEmptyBody() {
                                        while (true) ;
                                    }

                                    static void doNotAllowDoWhileWithEmptyBody(Object obj) {
                                        do ; while (true);
                                    }

                                    static void doNotAllowForIterativeWithEmptyBody(Object obj) {
                                        for (int i = 0; ; ) ;
                                    }

                                    static void doNotAllowForEachWithEmptyBody(int[] arr) {
                                        for (int i : arr) ;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void doNotAllowWhileWithEmptyBody() {
                                        while (true) {
                                        }
                                    }

                                    static void doNotAllowDoWhileWithEmptyBody(Object obj) {
                                        do {
                                        } while (true);
                                    }

                                    static void doNotAllowForIterativeWithEmptyBody(Object obj) {
                                        for (int i = 0; ; ) {
                                        }
                                    }

                                    static void doNotAllowForEachWithEmptyBody(int[] arr) {
                                        for (int i : arr) {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void allowSingleLineStatementInSwitch() {
        rewriteRun(
                needsBraces(style -> style.withAllowSingleLineStatement(true)),
                //language=java
                java(
                        """
                                class Test {
                                    {
                                        int counter = 0;
                                        int n = 1;
                                        switch (n) {
                                          case 1: counter++; break;
                                          case 6: counter += 10; break;
                                          default: counter = 100; break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void initializeStyleWhenOtherwiseNotProvided() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        if (true) {
                                            return;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void trailingComment() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        if (true) return; // comment
                                        if (true) return; // comment 2
                                        return;
                                    }
                                    static void commentWhile(Object obj, boolean running) {
                                        while (running); // while comment
                                        while (running) return; // while comment with body
                                        do obj.notify(); while (true); // do while comment
                                    }
                                    static void commentIterative(Object obj, boolean running) {
                                        for (int i = 0; running; ); // iterative comment
                                        for (int i = 0; ; ) obj.notify(); // iterative with body comment
                                    }
                                    static void commentForEach(int[] arr) {
                                        for (int i : arr); // foreach comment
                                        for (int i : arr) System.out.println(i); // foreach with body comment
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        if (true) {
                                            return; // comment
                                        }
                                        if (true) {
                                            return; // comment 2
                                        }
                                        return;
                                    }
                                    static void commentWhile(Object obj, boolean running) {
                                        while (running) { // while comment
                                        }
                                        while (running) {
                                            return; // while comment with body
                                        }
                                        do {
                                            obj.notify();
                                        } while (true); // do while comment
                                    }
                                    static void commentIterative(Object obj, boolean running) {
                                        for (int i = 0; running; ) { // iterative comment
                                        }
                                        for (int i = 0; ; ) {
                                            obj.notify(); // iterative with body comment
                                        }
                                    }
                                    static void commentForEach(int[] arr) {
                                        for (int i : arr) { // foreach comment
                                        }
                                        for (int i : arr) {
                                            System.out.println(i); // foreach with body comment
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/748")
    @Test
    void forEachLoop() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Arrays;
                                import java.util.List;

                                class Foo {
                                    void foo() {
                                        List<String> strings = Arrays.asList("a", "b", "c");

                                        for (int i = 0; i < strings.size(); i++)
                                            System.out.println(strings.get(i));

                                        for (String s : strings)
                                            System.out.println(s);
                                    }
                                }
                                """,
                        """
                                import java.util.Arrays;
                                import java.util.List;

                                class Foo {
                                    void foo() {
                                        List<String> strings = Arrays.asList("a", "b", "c");

                                        for (int i = 0; i < strings.size(); i++) {
                                            System.out.println(strings.get(i));
                                        }

                                        for (String s : strings) {
                                            System.out.println(s);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/315")
    @Test
    void commentsBeforeElseBlockWithNoBraces() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        if (true) {
                                            return;
                                        }
                                        /*
                                         * comment should be in else block
                                         */
                                        else System.out.println("else");
                                        if(true) {
                                            return;
                                        } // comment on if
                                        else return;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        if (true) {
                                            return;
                                        } else {
                                            /*
                                             * comment should be in else block
                                             */
                                            System.out.println("else");
                                        }
                                        if(true) {
                                            return;
                                        } // comment on if
                                        else {
                                            return;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/315")
    @Test
    void commentsBeforeElseBlockWithBraces() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        if (true)
                                            return;
                                        // if comment
                                        else{
                                            return;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        if (true) {
                                            return;
                                            // if comment
                                        } else {
                                            return;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/611")
    @Test
    void trailingCommentPreservedOnDoWhileBody() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void method(Object obj, boolean running) {
                                        do
                                            obj.notify(); // notify
                                        while (running);
                                        System.out.println("done");
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void method(Object obj, boolean running) {
                                        do {
                                            obj.notify(); // notify
                                        } while (running);
                                        System.out.println("done");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/611")
    @Test
    void trailingCommentPreservedOnIfBodyBeforeElse() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    boolean method(boolean nullable, String columnName) {
                                        if (nullable)
                                            return false; // skip
                                        else
                                            throw new IllegalArgumentException("cannot write non-nullable column with null value: " + columnName);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    boolean method(boolean nullable, String columnName) {
                                        if (nullable) {
                                            return false; // skip
                                        } else {
                                            throw new IllegalArgumentException("cannot write non-nullable column with null value: " + columnName);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/315")
    @Test
    void trailingCommentsElseBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        if (true) return; // if comment
                                        else System.out.println("else"); // else comment
                                        if (true) return; // if comment 2
                                        else if (true) return; // else if comment 2
                                        else if (true) return; // second else if comment 2
                                        else return; // else comment 2
                                    }
                                    static void methodTwo() {
                                        if (true) return; // if comment
                                        else System.out.println("else"); // else comment
                                        return; // return comment
                                    }
                                    static void methodThreeNested() {
                                        if (true){
                                            if (true) return; // nested if comment
                                            else return; // nested else comment
                                        }
                                        else return; // else comment
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        if (true) {
                                            return; // if comment
                                        } else {
                                            System.out.println("else"); // else comment
                                        }
                                        if (true) {
                                            return; // if comment 2
                                        } else if (true) {
                                            return; // else if comment 2
                                        } else if (true) {
                                            return; // second else if comment 2
                                        } else {
                                            return; // else comment 2
                                        }
                                    }
                                    static void methodTwo() {
                                        if (true) {
                                            return; // if comment
                                        } else {
                                            System.out.println("else"); // else comment
                                        }
                                        return; // return comment
                                    }
                                    static void methodThreeNested() {
                                        if (true) {
                                            if (true) {
                                                return; // nested if comment
                                            } else {
                                                return; // nested else comment
                                            }
                                        } else {
                                            return; // else comment
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class Kotlin {
        @Test
        void addBracesForIfBranch() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    fun getSymbol(num : Int) : String {
                                        if (num > 0) return "+"

                                        return "-"
                                    }
                                    """,
                            """
                                    fun getSymbol(num : Int) : String {
                                        if (num > 0) {
                                            return "+"
                                        }

                                        return "-"
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeForArguments() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    fun run(foo: String, bar: String) {}
                                    var x = run( if (true) "" else "",
                                        if (true) "" else "")
                                    """
                    )
            );
        }
    }

    @Test
    void doNotChangeRuby() {
        rewriteRun(
                //language=ruby
                ruby(
                        """
                                def render(template, model)
                                  return "" if template.nil?
                                  if model.empty?
                                    template
                                  else
                                    template + model.to_s
                                  end
                                  puts model while model.pop
                                  for x in model
                                    puts x
                                  end
                                end
                                """
                )
        );
    }
}
