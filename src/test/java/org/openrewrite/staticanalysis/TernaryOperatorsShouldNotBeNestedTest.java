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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.javaVersion;

class TernaryOperatorsShouldNotBeNestedTest {

    @Nested
    class SwitchExpressionNotSupported implements RewriteTest {

        @Override
        public void defaults(RecipeSpec spec) {
            spec.recipe(new TernaryOperatorsShouldNotBeNested()).allSources(s -> s.markers(javaVersion(11)));
        }

        @DocumentExample
        @Test
        void doReplaceNestedOrTernaryWithIfFollowedByTernary() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                        return "a".equals(a) ? "a" : "b".equals(b) ? "b" : "nope";
                                      }
                                    }
                                    """,
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                          if ("a".equals(a)) {
                                              return "a";
                                          }
                                          return "b".equals(b) ? "b" : "nope";
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void keepUnrelatedBlocks() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        String determineSomething(int a, int b, int c) {
                                            {
                                                System.out.println("unrelated");
                                            }
                                            return a == 1 ? "one" : b == 2 ? "two" : c == 3 ? "three" : "other";
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        String determineSomething(int a, int b, int c) {
                                            {
                                                System.out.println("unrelated");
                                            }
                                            if (a == 1) {
                                                return "one";
                                            }
                                            if (b == 2) {
                                                return "two";
                                            }
                                            return c == 3 ? "three" : "other";
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryPrimitiveCondition() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      public String determineSomething(int a, int b) {
                                        return a == 1 ? "one" : b == 2 ? "two" : "other";
                                      }
                                    }
                                    """,
                            """
                                    class Test {
                                      public String determineSomething(int a, int b) {
                                          if (a == 1) {
                                              return "one";
                                          }
                                          return b == 2 ? "two" : "other";
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryPrimitiveConditionInverted() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      public String determineSomething(int a, int b) {
                                        return 1 == a ? "one" : 2 == b ? "two" : "other";
                                      }
                                    }
                                    """,
                            """
                                    class Test {
                                      public String determineSomething(int a, int b) {
                                          if (1 == a) {
                                              return "one";
                                          }
                                          return 2 == b ? "two" : "other";
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryRecursive() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public String determineSomething(String a, String b, String c) {
                                            return "a".equals(a) ? "a" : "b".equals(b) ? "b" : "c".equals(b) ? "c" :"nope";
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public String determineSomething(String a, String b, String c) {
                                            if ("a".equals(a)) {
                                                return "a";
                                            }
                                            if ("b".equals(b)) {
                                                return "b";
                                            }
                                            return "c".equals(b) ? "c" : "nope";
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedAndTernaryWithIfThenTernary() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public String determineSomething(String a, String b) {
                                            return "a".equals(a) ? "b".equals(b) ? "b" : "a" : "nope";
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public String determineSomething(String a, String b) {
                                            if ("a".equals(a)) {
                                                return "b".equals(b) ? "b" : "a";
                                            }
                                            return "nope";
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedAndOrTernaryWithIfThenTernaryElseTernary() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public String determineSomething(String a, String b, String c) {
                                            return "a".equals(a) ? "b".equals(b) ? "b" : "a" : "c".equals(c) ? "c" : "nope";
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public String determineSomething(String a, String b, String c) {
                                            if ("a".equals(a)) {
                                                return "b".equals(b) ? "b" : "a";
                                            }
                                            return "c".equals(c) ? "c" : "nope";
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceMultiLevelTernaries() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public String determineSomething(String letter) {
                                            return "a".equals(letter) ? "a" :
                                            "b".equals(letter) ? "b" :
                                            "c".equals(letter) ? "c" :
                                            letter.contains("d") ? letter.startsWith("d") ? letter.equals("d") ? "equals" : "startsWith" : "contains" :
                                            "e".equals(letter) ? "e" :
                                            "f".equals(letter) ? "f" :
                                            "g".equals(letter) ? "g" : "nope";
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public String determineSomething(String letter) {
                                            if ("a".equals(letter)) {
                                                return "a";
                                            }
                                            if ("b".equals(letter)) {
                                                return "b";
                                            }
                                            if ("c".equals(letter)) {
                                                return "c";
                                            }
                                            if (letter.contains("d")) {
                                                if (letter.startsWith("d")) {
                                                    return letter.equals("d") ? "equals" : "startsWith";
                                                }
                                                return "contains";
                                            }
                                            if ("e".equals(letter)) {
                                                return "e";
                                            }
                                            if ("f".equals(letter)) {
                                                return "f";
                                            }
                                            return "g".equals(letter) ? "g" : "nope";
                                        }
                                    }
                                    """
                    )
            );
        }

        @ExpectedToFail("Comment `dont forget about c` falls off. It is part of a `before` that is dropped when falsePart is extracted")
        @Test
        void doReplaceMultiLevelTernariesWithComments() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public String determineSomething(String letter) {
                                            return "a".equals(letter) ? "a" : //look its a
                                            "b".equals(letter) ? "b" : //b is also here
                                            "c".equals(letter) ? "c" /* dont forget about c */ :
                                            // d is important too
                                            letter.contains("d") ? letter.startsWith("d") ? letter.equals("d") ? "equals" : "startsWith" : "contains" :
                                            "e".equals(letter) ? "e" : //e
                                            "f".equals(letter) ? "f" : //f
                                            "g".equals(letter) ? "g" : "nope"; //and nope if nope
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public String determineSomething(String letter) {
                                            if ("a".equals(letter)) {
                                                return "a";
                                            }
                                            //look its a
                                            if ("b".equals(letter)) {
                                                return "b";
                                            }
                                            //b is also here
                                            if ("c".equals(letter)) {
                                                return "c"; /* dont forget about c */
                                            }
                                            // d is important too
                                            if (letter.contains("d")) {
                                                if (letter.startsWith("d")) {
                                                    return letter.equals("d") ? "equals" : "startsWith";
                                                }
                                                return "contains";
                                            }
                                            if ("e".equals(letter)) {
                                                return "e";
                                            }
                                            //e
                                            if ("f".equals(letter)) {
                                                return "f";
                                            }//f
                                            return "g".equals(letter) ? "g" : "nope"; //and nope if nope
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/112")
        @Test
        void doReplaceNestedOrAssignmentTernaryWithIfElse() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public void doThing(String a, String b) {
                                            String result = "a".equals(a) ? "a" : "b".equals(b) ? "b" : "nope";
                                            System.out.println(result);
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public void doThing(String a, String b) {
                                            String result;
                                            if ("a".equals(a)) {
                                                result = "a";
                                            } else {
                                                result = "b".equals(b) ? "b" : "nope";
                                            }
                                            System.out.println(result);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/112")
        @Test
        void doReplaceNestedTernaryInFinalVariableDeclaration() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public void doThing(int a, int b) {
                                            final int result = a == 1 ? 1 : b == 2 ? 2 : 3;
                                            Runnable r = () -> System.out.println(result);
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public void doThing(int a, int b) {
                                            final int result;
                                            if (a == 1) {
                                                result = 1;
                                            } else {
                                                result = b == 2 ? 2 : 3;
                                            }
                                            Runnable r = () -> System.out.println(result);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/112")
        @Test
        void doReplaceNestedTernaryInAssignmentWithElseIfChain() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        private String result;

                                        public void doThing(String a, String b, String c) {
                                            // pick one
                                            result = "a".equals(a) ? "a" : "b".equals(b) ? "b" : "c".equals(c) ? "c" : "nope";
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        private String result;

                                        public void doThing(String a, String b, String c) {
                                            // pick one
                                            if ("a".equals(a)) {
                                                result = "a";
                                            } else if ("b".equals(b)) {
                                                result = "b";
                                            } else {
                                                result = "c".equals(c) ? "c" : "nope";
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/112")
        @Test
        void doReplaceNestedTernaryInTruePartOfAssignmentOperation() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public int doThing(boolean a, boolean b, boolean c) {
                                            int result = 0;
                                            result += a ? b ? 1 : c ? 2 : 3 : 4;
                                            return result;
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public int doThing(boolean a, boolean b, boolean c) {
                                            int result = 0;
                                            if (a) {
                                                if (b) {
                                                    result += 1;
                                                } else {
                                                    result += c ? 2 : 3;
                                                }
                                            } else {
                                                result += 4;
                                            }
                                            return result;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/112")
        @Test
        void doReplaceNestedTernaryAssignmentInLambdaBlock() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Function;
                                    class Test {
                                        Function<String, String> f = s -> {
                                            String result = s.isEmpty() ? "empty" : s.length() == 1 ? "one" : "many";
                                            return result.toUpperCase();
                                        };
                                    }
                                    """,
                            """
                                    import java.util.function.Function;
                                    class Test {
                                        Function<String, String> f = s -> {
                                            String result;
                                            if (s.isEmpty()) {
                                                result = "empty";
                                            } else {
                                                result = s.length() == 1 ? "one" : "many";
                                            }
                                            return result.toUpperCase();
                                        };
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/112")
        @Test
        void doNotReplaceNestedTernaryInFieldVarMultiVariableDeclarationOrComplexAssignmentTarget() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        private final String field = Math.random() > 0.5 ? "a" : Math.random() > 0.5 ? "b" : "c";

                                        public void doThing(String a, String b, String[] arr, int i) {
                                            arr[i++] = "a".equals(a) ? "a" : "b".equals(b) ? "b" : "nope";
                                            var inferred = "a".equals(a) ? "a" : "b".equals(b) ? "b" : "nope";
                                            String first = a, second = "a".equals(a) ? "a" : "b".equals(b) ? "b" : "nope";
                                            for (String s = "a".equals(a) ? "a" : "b".equals(b) ? "b" : "nope"; s.isEmpty(); ) {
                                            }
                                            System.out.println(inferred + first + second);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/112")
        @Test
        void doNotReplaceNonNestedTernaryAssignment() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public void doThing(String a) {
                                            String result = "a".equals(a) ? "a" : "nope";
                                            result = "a".equals(a) ? "a" : "nope";
                                            System.out.println(result);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceMixedNumericTernaryAssignedToSamePrimitive() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        double doThing(boolean c, boolean d) {
                                            double result = c ? 1 : d ? 2.0 : 3;
                                            return result;
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        double doThing(boolean c, boolean d) {
                                            double result;
                                            if (c) {
                                                result = 1;
                                            } else {
                                                result = d ? 2.0 : 3;
                                            }
                                            return result;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotReplaceMixedNumericTernaryAssignedToObject() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        Object doThing(boolean c, boolean d, Integer n, Object previous) {
                                            Object declared = c ? 1 : d ? 2.0 : 3;
                                            previous = c ? n : d ? 1 : 2;
                                            return declared.equals(previous);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotReplaceMixedNumericTernaryInCompoundAssignment() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        String doThing(boolean c, boolean d, String s, int i) {
                                            s += c ? 'a' : d ? 1 : 2;
                                            i += c ? 1 : d ? 2.0 : 3;
                                            return s + i;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotReplaceNonNestedOrTernaryInStream() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Set;
                                    import java.util.Arrays;
                                    import java.util.List;
                                    import java.util.stream.Collectors;
                                    class Test {
                                        public Set<String> makeASet() {
                                           List<String> s = Arrays.asList("a","b","c","nope");
                                           return s.stream().map(item -> item.startsWith("a") ? "a" : "nope").collect(Collectors.toSet());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryInStreamWithIfInBlock() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Set;
                                    import java.util.Arrays;
                                    import java.util.List;
                                    import java.util.stream.Collectors;
                                    class Test {
                                      public Set<String> makeASet() {
                                          List<String> s = Arrays.asList("a","b","c","nope");
                                          return s.stream().map(item -> item.startsWith("a") ? "a" : item.startsWith("b") ? "b" : "nope").collect(Collectors.toSet());
                                      }
                                    }
                                    """,
                            """
                                    import java.util.Set;
                                    import java.util.Arrays;
                                    import java.util.List;
                                    import java.util.stream.Collectors;
                                    class Test {
                                      public Set<String> makeASet() {
                                          List<String> s = Arrays.asList("a","b","c","nope");
                                          return s.stream().map(item -> {
                                              if (item.startsWith("a")) {
                                                  return "a";
                                              }
                                              return item.startsWith("b") ? "b" : "nope";
                                          }).collect(Collectors.toSet());
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryInStreamContainingComments() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Set;
                                    import java.util.Arrays;
                                    import java.util.List;
                                    import java.util.stream.Collectors;
                                    class Test {
                                      public Set<String> makeASet() {
                                          List<String> s = Arrays.asList("a","b","c","nope");
                                          return s.stream().map( /* look a lambda */ item ->
                                               //look a ternary
                                               item.startsWith("a") ? "a" : item.startsWith("b") ? "b" : "nope"
                                               ).collect(Collectors.toSet());
                                      }
                                    }
                                    """,
                            """
                                    import java.util.Set;
                                    import java.util.Arrays;
                                    import java.util.List;
                                    import java.util.stream.Collectors;
                                    class Test {
                                      public Set<String> makeASet() {
                                          List<String> s = Arrays.asList("a","b","c","nope");
                                          return s.stream().map( /* look a lambda */ item -> {
                                                      //look a ternary
                                                      if (item.startsWith("a")) {
                                                          return "a";
                                                      }
                                                      return item.startsWith("b") ? "b" : "nope";
                                                  }
                                               ).collect(Collectors.toSet());
                                      }
                                    }
                                    """
                    )
            );
        }


        @Test
        void doReplaceNestedOrTernaryContainingNull() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public String determineSomething(String a, String b) {
                                            return "a".equals(a) ? null : "b".equals(b) ? "b" : null;
                                        }
                                    }
                                    """,
                            """
                                    class Test {
                                        public String determineSomething(String a, String b) {
                                            if ("a".equals(a)) {
                                                return null;
                                            }
                                            return "b".equals(b) ? "b" : null;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryContainingExpression() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                          return "a".equals(a) ? "foo" + "bar" : "b".equals(b) ? a + b : b + a;
                                      }
                                    }
                                    """,
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                          if ("a".equals(a)) {
                                              return "foo" + "bar";
                                          }
                                          return "b".equals(b) ? a + b : b + a;
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryContainingComments() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                        //this should be before the if and followed by a new line

                                        return "a".equals(a) ? "a" : "b".equals(b) ? "b" : "nope"; //this should be behind the ternary
                                      }
                                    }
                                    """,
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                          //this should be before the if and followed by a new line

                                          if ("a".equals(a)) {
                                              return "a";
                                          }
                                          return "b".equals(b) ? "b" : "nope"; //this should be behind the ternary
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryContainingMethodCall() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    class M{
                                      static String a(){return "a";}
                                      static String b(){return "b";}
                                      static String c(){return "c";}
                                      static String nope(){return "nope";}
                                    }
                                    """
                    ),
                    java(
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                        return "a".equals(a) ? M.a() : "b".equals(b) ? M.b() : M.nope();
                                      }
                                    }
                                    """,
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                          if ("a".equals(a)) {
                                              return M.a();
                                          }
                                          return "b".equals(b) ? M.b() : M.nope();
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceNestedOrTernaryContainingNewlines() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                        return "a".equals(a)
                                        ? null
                                        : "b".equals(b)
                                        ? "b"
                                        : null;
                                      }
                                    }
                                    """,
                            """
                                    class Test {
                                      public String determineSomething(String a, String b) {
                                          if ("a".equals(a)) {
                                              return null;
                                          }
                                          return "b".equals(b)
                                                  ? "b"
                                                  : null;
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doReplaceMixedNumericTernaryReturningSamePrimitive() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      double determineSomething(boolean c, boolean d) {
                                        return c ? 1 : d ? 2.0 : 3;
                                      }
                                    }
                                    """,
                            """
                                    class Test {
                                      double determineSomething(boolean c, boolean d) {
                                          if (c) {
                                              return 1;
                                          }
                                          return d ? 2.0 : 3;
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotReplaceMixedNumericTernaryReturningObject() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      Object determineSomething(boolean c, boolean d) {
                                        return c ? 1 : d ? 2.0 : 3;
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotReplaceTernaryUnboxingIntoObject() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      Object determineSomething(boolean c, boolean d, Integer n) {
                                        return c ? n : d ? 1 : 2;
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotReplaceMixedNumericTernaryInLambda() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Supplier;
                                    class Test {
                                      Supplier<Object> determineSomething(boolean c, boolean d) {
                                        return () -> c ? 'a' : d ? 1 : 2;
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotReplaceMixedNumericTernaryNestedInReferenceTernary() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      Object determineSomething(boolean c, boolean d, boolean e) {
                                        return c ? "a" : d ? 1 : e ? 2.0 : 3;
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotReplaceMixedNumericTernaryWidenedToReturnType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                      double determineSomething(boolean c, boolean d, boolean e) {
                                        return c ? 1.0 : d ? 16777217 : e ? 1f : 2;
                                      }
                                    }
                                    """
                    )
            );
        }
    }

    @Nested
    class SwitchExpressionSupported implements RewriteTest {


        @Override
        public void defaults(RecipeSpec spec) {
            spec.recipe(new TernaryOperatorsShouldNotBeNested()).allSources(s -> s.markers(javaVersion(14)));
        }

        @Nested
        class ReplaceWithSwitchExpression {
            @DocumentExample
            @Test
            void doReplaceNestedOrTernaryWithSwitchExpression() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return "a".equals(a) ? "a" : "b".equals(a) ? "b" : "nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return switch (a) {
                                                case "a" -> "a";
                                                case "b" -> "b";
                                                default -> "nope";
                                            };
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryPrimitiveCondition() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(int a) {
                                              return a == 1 ? "one" : a == 2 ? "two" : "other";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(int a) {
                                              return switch (a) {
                                                  case 1 -> "one";
                                                  case 2 -> "two";
                                                  default -> "other";
                                              };
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryPrimitiveConditionWithConstants() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          private static final int ONE = 1;
                                          private static final int TWO = 2;
                                          public String determineSomething(int a) {
                                              return a == ONE ? "one" : a == TWO ? "two" : "other";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          private static final int ONE = 1;
                                          private static final int TWO = 2;
                                          public String determineSomething(int a) {
                                              return switch (a) {
                                                  case ONE -> "one";
                                                  case TWO -> "two";
                                                  default -> "other";
                                              };
                                          }
                                        }
                                        """
                        )
                );
            }


            @Test
            void doReplaceNestedOrTernaryPrimitiveNotEqualsCondition() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(int a) {
                                              return a >= 3 ? "a lot" : a == 2 ? "two" : "other";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(int a) {
                                              if (a >= 3) {
                                                  return "a lot";
                                              }
                                              return a == 2 ? "two" : "other";
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryPrimitiveConditionInverted() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(int a) {
                                              return 1 == a ? "one" : 2 == a ? "two" : "other";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(int a) {
                                              return switch (a) {
                                                  case 1 -> "one";
                                                  case 2 -> "two";
                                                  default -> "other";
                                              };
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryWithSwitchExpressionInvertedEquals() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return a.equals("a") ? "a" : a.equals("b") ? b : "nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return switch (a) {
                                                case "a" -> "a";
                                                case "b" -> b;
                                                default -> "nope";
                                            };
                                          }
                                        }
                                        """
                        )
                );
            }

            @ExpectedToFail("switch(null) is not supported before Java 18. This would break null safety.")
            @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/157")
            @Test
            void doReplaceNestedOrTernaryWithSwitchExpressionNullSafeEquals() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        import java.util.Objects;
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return Objects.equals(a, "a") ? "a" : Objects.equals(a, "b") ? b : "nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return switch (a) {
                                                case "a" -> "a";
                                                case "b" -> b;
                                                default -> "nope";
                                            };
                                          }
                                        }
                                        """
                        )
                );
            }

            @ExpectedToFail("switch(null) is not supported before Java 18. This would break null safety.")
            @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/157")
            @Test
            void doReplaceNestedOrTernaryWithSwitchExpressionNullSafeEqualsInverted() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        import java.util.Objects;
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return Objects.equals("a", a) ? "a" : Objects.equals("b", a) ? b : "nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return switch (a) {
                                                case "a" -> "a";
                                                case "b" -> b;
                                                default -> "nope";
                                            };
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryRecursive() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a) {
                                              return "a".equals(a) ? "a" : "b".equals(a) ? "b" : "c".equals(a) ? "c" : "nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a) {
                                              return switch (a) {
                                                  case "a" -> "a";
                                                  case "b" -> "b";
                                                  case "c" -> "c";
                                                  default -> "nope";
                                              };
                                          }
                                        }
                                        """
                        )
                );
            }


            @Test
            void doReplaceMultiLevelTernariesWithSwitchExpression() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String letter) {
                                            return "a".equals(letter) ? "a" : //look its a
                                            "b".equals(letter) ? "b" : //b is also here
                                            "c".equals(letter) ? "c" : /* dont forget about c */
                                            // d is important too
                                            "d".equals(letter) ? "d" :
                                            "e".equals(letter) ? "e" : //e
                                            "f".equals(letter) ? "f" : //f
                                            "g".equals(letter) ? "g" : "nope"; //and nope if nope
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String letter) {
                                            return switch (letter) {
                                                case "a" -> "a"; //look its a
                                                case "b" -> "b"; //b is also here
                                                case "c" -> "c"; /* dont forget about c */
                                                // d is important too
                                                case "d" -> "d";
                                                case "e" -> "e"; //e
                                                case "f" -> "f"; //f
                                                case "g" -> "g";
                                                default -> "nope";
                                            }; //and nope if nope
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrAssignmentTernaryWithSwitch() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public void doThing(String a, String b) {
                                              String result = "a".equals(a) ? "a" : "b".equals(a) ? b : "nope";
                                              System.out.println(result);
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public void doThing(String a, String b) {
                                              String result = switch (a) {
                                                  case "a" -> "a";
                                                  case "b" -> b;
                                                  default -> "nope";
                                              };
                                              System.out.println(result);
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryInStreamWithSwitch() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        import java.util.Set;
                                        import java.util.Arrays;
                                        import java.util.List;
                                        import java.util.stream.Collectors;
                                        class Test {
                                          public Set<String> makeASet() {
                                              List<String> s = Arrays.asList("a","b","c","nope");
                                              return s.stream().map(item -> item.equals("a") ? "a" : item.equals("b") ? "b" : "nope").collect(Collectors.toSet());
                                          }
                                        }
                                        """,
                                """
                                        import java.util.Set;
                                        import java.util.Arrays;
                                        import java.util.List;
                                        import java.util.stream.Collectors;
                                        class Test {
                                          public Set<String> makeASet() {
                                              List<String> s = Arrays.asList("a","b","c","nope");
                                              return s.stream().map(item -> switch (item) {
                                                  case "a" -> "a";
                                                  case "b" -> "b";
                                                  default -> "nope";
                                              }).collect(Collectors.toSet());
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryInStreamContainingComments() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        import java.util.Set;
                                        import java.util.Arrays;
                                        import java.util.List;
                                        import java.util.stream.Collectors;
                                        class Test {
                                          public Set<String> makeASet() {
                                             List<String> s = Arrays.asList("a","b","c","nope");
                                             return s.stream().map( /* look a lambda */ item ->
                                                  //look a ternary
                                                  item.equals("a") ? "a" : item.equals("b") ? "b" : "nope"
                                                  ).collect(Collectors.toSet());
                                          }
                                        }
                                        """,
                                """
                                        import java.util.Set;
                                        import java.util.Arrays;
                                        import java.util.List;
                                        import java.util.stream.Collectors;
                                        class Test {
                                          public Set<String> makeASet() {
                                             List<String> s = Arrays.asList("a","b","c","nope");
                                             return s.stream().map( /* look a lambda */ item -> switch (item) { //look a ternary
                                                      case "a" -> "a";
                                                      case "b" -> "b";
                                                      default -> "nope";
                                                  }
                                                  ).collect(Collectors.toSet());
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryContainingNull() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a) {
                                            return "a".equals(a) ? null : "b".equals(a) ? "b" : null;
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a) {
                                            return switch (a) {
                                                case "a" -> null;
                                                case "b" -> "b";
                                                default -> null;
                                            };
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryContainingExpression() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              return "a".equals(a) ? "foo" + "bar" : "b".equals(a) ? a + b : b + a;
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              return switch (a) {
                                                  case "a" -> "foo" + "bar";
                                                  case "b" -> a + b;
                                                  default -> b + a;
                                              };
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryContainingComments() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              //this should be before the if and followed by a new line

                                              return "a".equals(a) ? "a" : "b".equals(a) ? "b" : "nope"; //this should be behind the ternary
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              //this should be before the if and followed by a new line

                                              return switch (a) {
                                                  case "a" -> "a";
                                                  case "b" -> "b";
                                                  default -> "nope";
                                              }; //this should be behind the ternary
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryContainingMethodCall() {
                //language=java
                rewriteRun(
                        java(
                                """
                                        class M{
                                          static String a(){return "a";}
                                          static String b(){return "b";}
                                          static String c(){return "c";}
                                          static String nope(){return "nope";}
                                        }
                                        """
                        ),
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              return "a".equals(a) ? M.a() : "b".equals(a) ? M.b() : M.nope();
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              return switch (a) {
                                                  case "a" -> M.a();
                                                  case "b" -> M.b();
                                                  default -> M.nope();
                                              };
                                          }
                                        }
                                        """
                        )
                );
            }

            @ExpectedToFail("Pattern matching not yet implemented")
            @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/158")
            @Test
            void doReplaceNestedOrTernaryInStreamWithPatternMatchingSwitch() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        import java.util.Set;
                                        import java.util.Arrays;
                                        import java.util.List;
                                        import java.util.stream.Collectors;
                                        class Test {
                                          public Set<String> makeASet() {
                                             List<String> s = Arrays.asList("a","b","c","nope");
                                             return s.stream().map(item -> item.startsWith("a") ? "a" : item.startsWith("b") ? "b" : "nope").collect(Collectors.toSet());
                                          }
                                        }
                                        """,
                                """
                                        import java.util.Set;
                                        import java.util.Arrays;
                                        import java.util.List;
                                        import java.util.stream.Collectors;
                                        class Test {
                                          public Set<String> makeASet() {
                                             List<String> s = Arrays.asList("a","b","c","nope");
                                             return s.stream().map(item ->
                                              switch (item) {
                                                case String st && st.startsWith("a") -> "a";
                                                case String st && st.startsWith("b") -> "b";
                                                default -> "nope";
                                              }
                                             ).collect(Collectors.toSet());
                                          }
                                        }
                                        """
                        )
                );
            }

            @ExpectedToFail("not yet implemented collapsing cases")
            @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/159")
            @Test
            void doReplaceNestedOrTernaryContainingNullCollapsingSameCases() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a) {
                                            return "a".equals(a) ? null : "b".equals(a) ? "b" : "c".equals(a) ? "c" : null;
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              return switch (a) {
                                                  case "b" -> "b";
                                                  case "c" -> "c";
                                                  default -> null;
                                              };
                                          }
                                        }
                                        """
                        )
                );
            }
        }

        @Nested
        class ReplaceWithIf {

            @Test
            void doReplaceNestedOrTernaryRecursiveWithIfsWhenMultipleVariablesAreUsed() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b, String c) {
                                              return "a".equals(a) ? "a" : "b".equals(b) ? "b" : "c".equals(c) ? "c" :"nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b, String c) {
                                              if ("a".equals(a)) {
                                                  return "a";
                                              }
                                              if ("b".equals(b)) {
                                                  return "b";
                                              }
                                              return "c".equals(c) ? "c" : "nope";
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedAndTernaryWithIfThenTernary() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return "a".equals(a) ? "b".equals(b) ? "b" : "a" : "nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              if ("a".equals(a)) {
                                                  return "b".equals(b) ? "b" : "a";
                                              }
                                              return "nope";
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedAndOrTernaryWithIfThenTernaryElseTernary() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b, String c) {
                                            return "a".equals(a) ? "b".equals(b) ? "b" : "a" : "c".equals(c) ? "c" : "nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b, String c) {
                                              if ("a".equals(a)) {
                                                  return "b".equals(b) ? "b" : "a";
                                              }
                                              return "c".equals(c) ? "c" : "nope";
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doNotReplaceNestedOrTernaryWithIfWhenUsingNullSafeEquals() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        import java.util.Objects;
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                            return Objects.equals(a, "a") ? "a" : Objects.equals(a, "b") ? b : "nope";
                                          }
                                        }
                                        """,
                                """
                                        import java.util.Objects;
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              if (Objects.equals(a, "a")) {
                                                  return "a";
                                              }
                                              return Objects.equals(a, "b") ? b : "nope";
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doReplaceNestedOrTernaryWithNonConstantEqualsWithIf() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              return a.equals("a".toString()) ? "a" : "b".equals(a) ? "b" : "nope";
                                          }
                                        }
                                        """,
                                """
                                        class Test {
                                          public String determineSomething(String a, String b) {
                                              if (a.equals("a".toString())) {
                                                  return "a";
                                              }
                                              return "b".equals(a) ? "b" : "nope";
                                          }
                                        }
                                        """
                        )
                );
            }

        }

        @Nested
        class DoNotReplace {

            @Test
            void doNotReplaceNonNestedOrTernaryInStreamWithSwitch() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        import java.util.Set;
                                        import java.util.Arrays;
                                        import java.util.List;
                                        import java.util.stream.Collectors;
                                        class Test {
                                          public Set<String> makeASet() {
                                             List<String> s = Arrays.asList("a","b","c","nope");
                                             return s.stream().map(item -> item.startsWith("a") ? "a" : "nope").collect(Collectors.toSet());
                                          }
                                        }
                                        """
                        )
                );
            }

            @Test
            void doNotReplaceMixedNumericTernaryReturningObjectWithSwitch() {
                rewriteRun(
                        //language=java
                        java(
                                """
                                        class Test {
                                          Object determineSomething(int x) {
                                            return x == 1 ? 1L : x == 2 ? 2 : 3L;
                                          }
                                        }
                                        """
                        )
                );
            }

        }

    }


}
