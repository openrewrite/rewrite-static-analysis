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
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;

@SuppressWarnings({"SwitchStatementWithTooFewBranches", "EnhancedSwitchMigration"})
class MinimumSwitchCasesTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new MinimumSwitchCases());
    }

    @ParameterizedTest
    @ValueSource(strings = {"next()", "counter++"})
    void preserveSelectorEvaluationAcrossTwoCases(String selector) {
        rewriteRun(java("""
                class Example {
                    int counter;
                    int next() { return ++counter; }
                    void use(int value) {}
                    void test() {
                        switch (%s) {
                            case 1: use(1); break;
                            case 2: use(2); break;
                        }
                    }
                }
                """.formatted(selector)));
    }

    @Test
    void preserveMultipleColonCaseLabels() {
        rewriteRun(java(
                """
                        class Example {
                            void f(int n) {
                                switch (n) {
                                    case 1, 2:
                                        System.out.println(n);
                                        break;
                                }
                            }
                        }
                        """
        ));
    }

    @Test
    void preserveDefaultOnlySelectorEvaluation() {
        rewriteRun(java(
                """
                        class Example {
                            int counter;
                            int next() { return ++counter; }
                            void test() {
                                switch (next()) {
                                    default: System.out.println(counter);
                                }
                            }
                        }
                        """));
    }

    @Test
    void caseWithReturnInsteadOfBreak() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    int test() {
                                        switch (variable) {
                                          case 0:
                                              return 0;
                                          default:
                                              doSomethingElse();
                                        }
                                        return 1;
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    int variable;
                                    int test() {
                                        if (variable == 0) {
                                            return 0;
                                        } else {
                                            doSomethingElse();
                                        }
                                        return 1;
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/800")
    @Test
    void primitiveAndDefault() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0:
                                              doSomething();
                                              break;
                                          default:
                                              doSomethingElse();
                                              break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        if (variable == 0) {
                                            doSomething();
                                        } else {
                                            doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void caseWithFallthrough() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0:
                                              doSomething();
                                          default:
                                              doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void caseWithFallthroughInDefault() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0:
                                              doSomething();
                                              break;
                                          default:
                                              doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        if (variable == 0) {
                                            doSomething();
                                        } else {
                                            doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void multipleExpressions() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0:
                                          case 1:
                                              doSomething();
                                              break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/800")
    @Test
    void twoPrimitives() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0:
                                              doSomething();
                                              break;
                                          case 1:
                                              doSomethingElse();
                                              break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        if (variable == 0) {
                                            doSomething();
                                        } else if (variable == 1) {
                                            doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/800")
    @Test
    void stringAndDefault() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String name;
                                    void test() {
                                        switch (name) {
                                          case "jonathan":
                                              doSomething();
                                              break;
                                          default:
                                              doSomethingElse();
                                              break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    String name;
                                    void test() {
                                        if ("jonathan".equals(name)) {
                                            doSomething();
                                        } else {
                                            doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/800")
    @Test
    void twoStrings() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String name;
                                    void test() {
                                        switch (name) {
                                          case "jonathan":
                                              doSomething();
                                              break;
                                          case "jon":
                                              doSomethingElse();
                                              break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    String name;
                                    void test() {
                                        if ("jonathan".equals(name)) {
                                            doSomething();
                                        } else if ("jon".equals(name)) {
                                            doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/800")
    @Test
    void onePrimitive() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0:
                                              doSomething();
                                              break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        if (variable == 0) {
                                            doSomething();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/800")
    @Test
    void oneString() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String name;
                                    void test() {
                                        switch (name) {
                                          case "jonathan":
                                              doSomething();
                                              break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    String name;
                                    void test() {
                                        if ("jonathan".equals(name)) {
                                            doSomething();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/800")
    @SuppressWarnings("StatementWithEmptyBody")
    @Test
    void noCases() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1212")
    @Test
    void importsOnEnum() {
        //noinspection EnhancedSwitchMigration
        rewriteRun(
                //language=java
                java(
                        """
                                import java.time.DayOfWeek;

                                class Test {
                                    DayOfWeek day;

                                    void test() {
                                        switch(day) {
                                            case MONDAY:
                                                someMethod();
                                                break;
                                        }
                                        switch(day) {
                                            case MONDAY:
                                                someMethod();
                                                break;
                                            default:
                                                someMethod();
                                                break;
                                        }
                                        switch (day) {
                                            case MONDAY:
                                                someMethod();
                                                break;
                                            case TUESDAY:
                                                someMethod();
                                                break;
                                        }
                                    }

                                    void someMethod() {
                                    }
                                }
                                """,
                        """
                                import java.time.DayOfWeek;

                                class Test {
                                    DayOfWeek day;

                                    void test() {
                                        if (day == DayOfWeek.MONDAY) {
                                            someMethod();
                                        }
                                        if (day == DayOfWeek.MONDAY) {
                                            someMethod();
                                        } else {
                                            someMethod();
                                        }
                                        if (day == DayOfWeek.MONDAY) {
                                            someMethod();
                                        } else if (day == DayOfWeek.TUESDAY) {
                                            someMethod();
                                        }
                                    }

                                    void someMethod() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void importsOnEnumImplied() {
        //noinspection EnhancedSwitchMigration
        rewriteRun(
                //language=java
                java(
                        """
                                import java.time.LocalDate;

                                class Test {
                                    void test(LocalDate date) {
                                        switch(date.getDayOfWeek()) {
                                            case MONDAY:
                                                someMethod();
                                                break;
                                            default:
                                                someMethod();
                                                break;
                                        }
                                    }

                                    void someMethod() {
                                    }
                                }
                                """,
                        """
                                import java.time.DayOfWeek;
                                import java.time.LocalDate;

                                class Test {
                                    void test(LocalDate date) {
                                        if (date.getDayOfWeek() == DayOfWeek.MONDAY) {
                                            someMethod();
                                        } else {
                                            someMethod();
                                        }
                                    }

                                    void someMethod() {
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1701")
    @Test
    void removeBreaksFromCaseBody() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String name;
                                    void test() {
                                        switch (name) {
                                          case "jonathan": {
                                              doSomething();
                                              break;
                                          }
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    String name;
                                    void test() {
                                        if ("jonathan".equals(name)) {
                                            doSomething();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void preserveDefaultOnlyRuleBody() {
        rewriteRun(
                java(
                        """
                                class A {
                                    void f(int n) {
                                        switch (n) {
                                            default -> System.out.println(n);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveDefaultOnlyScope() {
        rewriteRun(
                java(
                        """
                                class A {
                                    void f(int n) {
                                        switch (n) {
                                            default:
                                                int value = n;
                                                System.out.println(value);
                                                break;
                                        }
                                        int value = 2;
                                        System.out.println(value);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveDefaultOnlyNullSelectorCheck() {
        rewriteRun(
                java(
                        """
                                class A {
                                    enum Kind { ONE }
                                    void string(String value) {
                                        switch (value) {
                                            default: System.out.println("body");
                                        }
                                    }
                                    void boxed(Integer value) {
                                        switch (value) {
                                            default: System.out.println("body");
                                        }
                                    }
                                    void enumeration(Kind value) {
                                        switch (value) {
                                            default: System.out.println("body");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveDefaultOnlyLocalClassScope() {
        rewriteRun(
                java(
                        """
                                class A {
                                    void f(int n) {
                                        switch (n) {
                                            default:
                                                class Local {}
                                                System.out.println(new Local());
                                                break;
                                        }
                                        class Local {}
                                        System.out.println(new Local());
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveDefaultOnlySelectorExceptions() {
        rewriteRun(
                java(
                        """
                                class A {
                                    int value;
                                    void division(int denominator) {
                                        switch (1 / denominator) {
                                            default: System.out.println("body");
                                        }
                                    }
                                    void field(A holder) {
                                        switch (holder.value) {
                                            default: System.out.println("body");
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"n", "1"})
    void defaultOnlySafePrimitiveSelector(String selector) {
        rewriteRun(
                java(
                        """
                                class A {
                                    void f(int n) {
                                        switch (%s) {
                                            default: System.out.println("body");
                                        }
                                    }
                                }
                                """.formatted(selector),
                        """
                                class A {
                                    void f(int n) {
                                        System.out.println("body");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveExplicitNullCase() {
        rewriteRun(
                java(
                        """
                                class A {
                                    void f(String value) {
                                        switch (value) {
                                            case null: System.out.println("null"); break;
                                            default: System.out.println("other"); break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2258")
    @Test
    void defaultOnly() {
        rewriteRun(
                //language=java
                java(
                        """
                                enum Test {
                                    A, B, C;

                                    @Override
                                    public String toString() {
                                        String s;
                                        switch (this) {
                                            default:
                                                s = this.name();
                                                break;
                                        }
                                        switch(this) {
                                            default:
                                                return s;
                                        }
                                    }
                                }
                                """,
                        """
                                enum Test {
                                    A, B, C;

                                    @Override
                                    public String toString() {
                                        String s;
                                        s = this.name();
                                        return s;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/3076")
    @Test
    void switchExpressions() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0 -> doSomething();
                                          default -> doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        if (variable == 0) {
                                            doSomething();
                                        } else {
                                            doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void multipleCaseConstants() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0, 1: doSomething(); break;
                                          default: doSomethingElse(); break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void nestedEnum() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int test(java.io.ObjectInputFilter filter) {
                                        switch (filter.checkInput(null)) {
                                          case ALLOWED: return 0;
                                          default: return 1;
                                        }
                                    }
                                }
                                """,
                        """
                                import java.io.ObjectInputFilter;

                                class Test {
                                    int test(ObjectInputFilter filter) {
                                        if (filter.checkInput(null) == ObjectInputFilter.Status.ALLOWED) {
                                            return 0;
                                        } else {
                                            return 1;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @SuppressWarnings({"ConstantValue", "DataFlowIssue"})
    @Test
    void nestedSwitches() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int test(E e) {
                                        switch (e) {
                                          case A:
                                              switch (e) {
                                                  case A:
                                                      return 0;
                                                  default:
                                                      return 1;
                                              }
                                          case B:
                                          default:
                                              return 1;
                                        }
                                    }
                                    enum E {
                                        A, B
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int test(E e) {
                                        switch (e) {
                                          case A:
                                              if (e == Test.E.A) {
                                                  return 0;
                                              } else {
                                                  return 1;
                                              }
                                          case B:
                                          default:
                                              return 1;
                                        }
                                    }
                                    enum E {
                                        A, B
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/3076")
    @Test
    void multipleSwitchExpressions() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                          case 0, 1 -> doSomething();
                                          default -> doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void multipleBreaks() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        Object returnValue;
                                        switch (variable) {
                                            case 0:
                                                if(someCondition()) {
                                                    break;
                                                }
                                                returnValue = new Object();
                                                break;
                                            default:
                                                throw new RuntimeException();
                                         }
                                    }
                                    boolean someCondition() { return false; }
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
                                class Test {
                                    int variableA;
                                    int variableB;
                                    void test() {
                                        Object returnValue;
                                        switch(variableA) {
                                            case 0:
                                                switch (variableB) {
                                                    case 0: break;
                                                    default: break;
                                                }
                                                break;
                                            default:
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int variableA;
                                    int variableB;
                                    void test() {
                                        Object returnValue;
                                        if (variableA == 0) {
                                            if (variableB == 0) {
                                            } else {
                                            }
                                        } else {
                                        }
                                    }
                                }
                                """
                )
        );
    }


    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/284")
    @Test
    void caseWithBitwiseOperation() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    int test() {
                                        switch (variable & 7) {
                                          case 0:
                                              return 0;
                                          default:
                                              doSomethingElse();
                                        }
                                        return 1;
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    int variable;
                                    int test() {
                                        if ((variable & 7) == 0) {
                                            return 0;
                                        } else {
                                            doSomethingElse();
                                        }
                                        return 1;
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    // Case label is a statically imported String constant from a nested class
    @Test
    void switchOnStringWithStaticConstant() {
        rewriteRun(
                //language=java
                java(
                        """
                                package com.example;

                                public class Dialog {
                                    public static class PredefinedButton {
                                        public static final String YES = "Yes";
                                        public static final String NO = "No";
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import static com.example.Dialog.PredefinedButton.YES;

                                class Test {
                                    String button;
                                    void test() {
                                        switch (button) {
                                            case YES:
                                                doSomething();
                                                break;
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """,
                        """
                                import static com.example.Dialog.PredefinedButton.YES;

                                class Test {
                                    String button;
                                    void test() {
                                        if (YES.equals(button)) {
                                            doSomething();
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """
                )
        );
    }

    // Case label is a statically imported int constant from a nested class
    @Test
    void switchOnIntWithStaticConstant() {
        rewriteRun(
                //language=java
                java(
                        """
                                package com.example;

                                public class Dialog {
                                    public static class PredefinedButton {
                                        public static final int YES = 1;
                                        public static final int NO = 0;
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import static com.example.Dialog.PredefinedButton.YES;

                                class Test {
                                    int button;
                                    void test() {
                                        switch (button) {
                                            case YES:
                                                doSomething();
                                                break;
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """,
                        """
                                import static com.example.Dialog.PredefinedButton.YES;

                                class Test {
                                    int button;
                                    void test() {
                                        if (button == YES) {
                                            doSomething();
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """
                )
        );
    }

    // Case label from a nested enum must be qualified with its outer class in the resulting if
    @Test
    void switchOnEnumWithNestedClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                package com.example;

                                public class Dialog {
                                    public enum PredefinedButton {
                                        YES, NO
                                    }

                                    PredefinedButton hideButton;

                                    public PredefinedButton getHideButton() {
                                        return hideButton;
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import com.example.Dialog;

                                class Test {
                                    void test(Dialog event) {
                                        switch (event.getHideButton()) {
                                            case YES:
                                                doSomething();
                                                break;
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """,
                        """
                                import com.example.Dialog;

                                class Test {
                                    void test(Dialog event) {
                                        if (event.getHideButton() == Dialog.PredefinedButton.YES) {
                                            doSomething();
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """
                )
        );
    }

    @Test
    void doNotRewriteWhenSelectorTypeIsUnresolved() {
        // Unresolved selector type: case labels may really be an unrelated same-named symbol (here, a statically imported constant), so the recipe must not transform it.
        rewriteRun(
                spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false).methodDeclarations(false)),
                //language=java
                java(
                        """
                                package com.example;

                                public class Constants {
                                    public static final String RED = "red";
                                    public static final String BLUE = "blue";
                                }
                                """
                ),
                //language=java
                java(
                        """
                                package com.example;

                                import static com.example.Constants.RED;
                                import static com.example.Constants.BLUE;

                                class Test {
                                    void test(Unresolved u) {
                                        switch (u.getColor()) {
                                            case RED:
                                                doSomething();
                                                break;
                                            case BLUE:
                                                doSomethingElse();
                                                break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void doNotRewriteStringLiteralCasesWhenSelectorTypeIsUnresolved() {
        // An unresolved selector type reads as not-a-String, which would produce `==` instead of `equals()`.
        rewriteRun(
                spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false).methodDeclarations(false)),
                //language=java
                java(
                        """
                                class Test {
                                    void test(Unresolved u) {
                                        switch (u.getColor()) {
                                            case "red":
                                                doSomething();
                                                break;
                                            case "blue":
                                                doSomethingElse();
                                                break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void rewritesNonStringLiteralCasesWhenSelectorTypeIsUnresolved() {
        // `==` is correct for any integral selector, so an unresolved type is no reason to skip these.
        rewriteRun(
                spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false).methodDeclarations(false)),
                //language=java
                java(
                        """
                                class Test {
                                    void test(Unresolved u) {
                                        switch (u.code) {
                                            case 1:
                                                doSomething();
                                                break;
                                            case 2:
                                                doSomethingElse();
                                                break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                class Test {
                                    void test(Unresolved u) {
                                        if (u.code == 1) {
                                            doSomething();
                                        } else if (u.code == 2) {
                                            doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Test
    void rewritesWhenSelectorTypeIsResolvedDespiteShadowingStaticImport() {
        // Same shadowing shape as doNotRewriteWhenSelectorTypeIsUnresolved, but with a resolvable selector type: the recipe should still transform and correctly qualify the enum constants.
        rewriteRun(
                //language=java
                java(
                        """
                                package com.example;

                                public class Constants {
                                    public static final String RED = "red";
                                    public static final String BLUE = "blue";
                                }
                                """
                ),
                //language=java
                java(
                        """
                                package com.example;

                                public class Widget {
                                    public enum Color {
                                        RED,
                                        BLUE
                                    }

                                    private final Color color;

                                    public Widget(Color color) {
                                        this.color = color;
                                    }

                                    public Color getColor() {
                                        return color;
                                    }
                                }
                                """
                ),
                //language=java
                java(
                        """
                                package com.example;

                                import static com.example.Constants.RED;
                                import static com.example.Constants.BLUE;

                                class Test {
                                    void test(Widget.Color color) {
                                        switch (color) {
                                            case RED:
                                                doSomething();
                                                break;
                                            case BLUE:
                                                doSomethingElse();
                                                break;
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """,
                        """
                                package com.example;

                                import static com.example.Constants.RED;
                                import static com.example.Constants.BLUE;

                                class Test {
                                    void test(Widget.Color color) {
                                        if (color == Widget.Color.RED) {
                                            doSomething();
                                        } else if (color == Widget.Color.BLUE) {
                                            doSomethingElse();
                                        }
                                    }
                                    void doSomething() {}
                                    void doSomethingElse() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/6")
    @Test
    void preserveDefaultCaseComments() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                            case 0:
                                                doSomething();
                                                break;
                                            default:
                                                // Pass other keys to children
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """,
                        """
                                class Test {
                                    int variable;
                                    void test() {
                                        if (variable == 0) {
                                            doSomething();
                                        } else {
                                            // Pass other keys to children
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/687")
    @Test
    void variableRedeclaredInElseBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                @SuppressWarnings("ConstantConditions")
                                class Test {
                                    int variable;
                                    void test() {
                                        switch (variable) {
                                            case 1:
                                                String data = getSomeString();
                                                doThingWith(data);
                                                break;
                                            case 2:
                                                data = getSomeOtherString();
                                                doThingWith(data);
                                                break;
                                        }
                                    }
                                    String getSomeString() { return ""; }
                                    String getSomeOtherString() { return ""; }
                                    void doThingWith(String s) {}
                                }
                                """,
                        """
                                @SuppressWarnings("ConstantConditions")
                                class Test {
                                    int variable;
                                    void test() {
                                        if (variable == 1) {
                                            String data = getSomeString();
                                            doThingWith(data);
                                        } else if (variable == 2) {
                                            String data = getSomeOtherString();
                                            doThingWith(data);
                                        }
                                    }
                                    String getSomeString() { return ""; }
                                    String getSomeOtherString() { return ""; }
                                    void doThingWith(String s) {}
                                }
                                """
                )
        );
    }

    @Test
    void skipsTransformationWhenTypeInfoMissing() {
        // When type info is missing (e.g., incomplete classpath), the recipe should NOT transform
        // the switch, because it cannot properly qualify the identifier in the resulting if statement.
        // Without this check, the recipe would produce broken code like `if (x == YES)` instead of
        // `if (x == Dialog.PredefinedButton.YES)`.
        rewriteRun(
                spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false).methodDeclarations(false)),
                //language=java
                java(
                        """
                                import com.example.Dialog;
                                import com.example.Dialog.PredefinedButton;

                                class Test {
                                    void test(Dialog event) {
                                        switch (event.getHideButton()) {
                                            case YES:
                                                doSomething();
                                                break;
                                        }
                                    }
                                    void doSomething() {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/8039")
    @Test
    void sealedInterfacePatternSwitch() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                sealed interface LifecycleCommand permits LifecycleCommand.Sequential, LifecycleCommand.Parallel {
                                    record Sequential(List<String> args) implements LifecycleCommand {}
                                    record Parallel(List<String> steps) implements LifecycleCommand {}
                                }

                                class Test {
                                    void test(LifecycleCommand command) {
                                        switch (command) {
                                            case LifecycleCommand.Sequential s -> System.out.println(s.args());
                                            case LifecycleCommand.Parallel p -> System.out.println(p.steps());
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class Groovy {
        @DocumentExample
        @Test
        void twoCases() {
            rewriteRun(
                    //language=groovy
                    groovy(
                            """
                                    def s = "prod"
                                    switch(s) {
                                        case "prod":
                                            println("prod")
                                            break
                                        default:
                                            println("default")
                                            break
                                    }
                                    """,
                            """
                                    def s = "prod"
                                    if ("prod".equals(s)) {
                                        println("prod")
                                    } else {
                                        println("default")
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2566")
        @SuppressWarnings("GrMethodMayBeStatic")
        @Test
        void nonIdentifierEnum() {
            rewriteRun(
                    //language=groovy
                    groovy(
                            """
                                    import java.nio.file.*
                                    class Test {
                                        void test(OpenOption o) {
                                            switch(o) {
                                                case StandardOpenOption.READ:
                                                    System.out.println("read")
                                            }
                                        }
                                    }
                                    """,
                            """
                                    import java.nio.file.*
                                    class Test {
                                        void test(OpenOption o) {
                                            if (o == StandardOpenOption.READ) {
                                                System.out.println("read")
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void threeCases() {
            rewriteRun(
                    //language=groovy
                    groovy(
                            """
                                    def s = "prod"
                                    switch(s) {
                                        case "prod":
                                            println("prod")
                                            break
                                        case "test":
                                            println("test")
                                            break
                                        default:
                                            println("default")
                                            break
                                    }
                                    """
                    )
            );
        }
    }

    @Test
    void redeclareACaseLocalOnlyAtItsFirstAssignment() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void m(int k) {
                                        switch (k) {
                                            case 1:
                                                int x = 1;
                                                System.out.println(x);
                                                break;
                                            default:
                                                x = 2;
                                                x = 3;
                                                System.out.println(x);
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void m(int k) {
                                        if (k == 1) {
                                            int x = 1;
                                            System.out.println(x);
                                        } else {
                                            int x = 2;
                                            x = 3;
                                            System.out.println(x);
                                        }
                                    }
                                }
                                """
                )
        );
    }
}
