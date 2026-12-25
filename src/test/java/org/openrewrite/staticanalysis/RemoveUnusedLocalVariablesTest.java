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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import static org.openrewrite.golang.Assertions.go;
import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.version;
import static org.openrewrite.javascript.Assertions.typescript;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings({
        "ConstantConditions",
        "StatementWithEmptyBody",
        "EmptyTryBlock",
        "UnusedAssignment",
        "ResultOfMethodCallIgnored",
        "BooleanMethodNameMustStartWithQuestion",
        "PointlessBooleanExpression",
        "UseOfObsoleteCollectionType",
        "UnnecessaryLocalVariable",
        "EmptyFinallyBlock",
        "ClassInitializerMayBeStatic",
        "FunctionName",
        "ParameterCanBeLocal"
})
class RemoveUnusedLocalVariablesTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveUnusedLocalVariables(new String[0], null, null));
    }

    @DocumentExample
    @Test
    void removeUnusedLocalVariables() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static int method(int x) {
                                        int a = 0;
                                        int b = 0;
                                        return a;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static int method(int x) {
                                        int a = 0;
                                        return a;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/841")
    @Test
    void ignoreSuppressWarnings() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static int method(int x) {
                                        int a = 0;
                                        @SuppressWarnings("unused") int b = 0;
                                        return a + 1;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1332")
    @SuppressWarnings("MethodMayBeStatic")
    @Test
    void ignoreVariablesNamed() {
        rewriteRun(
                spec -> spec.recipe(new RemoveUnusedLocalVariables(new String[]{"unused"}, null, null)),
                //language=java
                java(
                        """
                                class Test {
                                    void method(Object someData) {
                                        int unused = 123;
                                        int removed = 123;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void method(Object someData) {
                                        int unused = 123;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1278")
    @SuppressWarnings("MethodMayBeStatic")
    @Test
    void keepRightHandSideStatement() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void method(Object someData) {
                                        int doNotRemoveMe = writeDataToTheDB(someData);
                                        int doNotRemoveMeEither = 1 + writeDataToTheDB(someData);
                                    }

                                    int writeDataToTheDB(Object save) {
                                        return 1;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepStatementWhenSideEffectInInitialization() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void method(Object someData) {
                                        // Don't write code like this.... Please
                                        int a = null == (someData = null) ? 0 : 9;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepStatementWhenSideEffectInAccess() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void method(java.util.Scanner reader, Object someData) {
                                        String a = "";
                                        while((a = reader.nextLine()) != null) {
                                            System.out.println(a);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1742")
    @Test
    void preserveComment() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    Long method() {
                                        // Keep comment
                                        String foo;
                                        return Long.parseLong("123");
                                    }
                                }
                                """,
                        """
                                class Test {
                                    Long method() {
                                        // Keep comment
                                        return Long.parseLong("123");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeUnusedLocalVariablesReassignedButNeverUsed() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static int method() {
                                        int isRead = -1;
                                        int notRead = 0;
                                        notRead = 1;
                                        notRead += 1;
                                        notRead = isRead + 1;
                                        return isRead + 1;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static int method() {
                                        int isRead = -1;
                                        return isRead + 1;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void ignoreClassFields() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int a = 0;
                                    int b = 1;

                                    int method(int x) {
                                        b = 2;
                                        return x + 1;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeUnusedLocalVariablesInClassInitializer() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static {
                                        int unused = 0;
                                        int used = 1;
                                        System.out.println(used);
                                    }

                                    {
                                        int unused = 0;
                                        int used = 1;
                                        System.out.println(used);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static {
                                        int used = 1;
                                        System.out.println(used);
                                    }

                                    {
                                        int used = 1;
                                        System.out.println(used);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void handleLocalVariablesShadowingClassFields() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int a = 0;
                                    int unused = 1;

                                    static int method(int x) {
                                        int unused = 2;
                                        return x + 1;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int a = 0;
                                    int unused = 1;

                                    static int method(int x) {
                                        return x + 1;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void localVariableUnusedIncrementOperation() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static boolean isTrue() {
                                        return false;
                                    }

                                    static int method(int x) {
                                        int a = 0;
                                        int b = 99;
                                        a++;
                                        for (int i = 0; isTrue(); i++) {
                                            a++;
                                        }
                                        return b++;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static boolean isTrue() {
                                        return false;
                                    }

                                    static int method(int x) {
                                        int b = 99;
                                        for (int i = 0; isTrue(); i++) {
                                        }
                                        return b++;
                                    }
                                }
                                """
                )
        );
    }

    // Reduced from https://github.com/apache/dubbo/blob/747282cdf851c144af562d3f92e10349cc315e36/dubbo-metadata/dubbo-metadata-definition-protobuf/src/test/java/org/apache/dubbo/metadata/definition/protobuf/model/GooglePB.java#L938-L944
    @Test
    void keepLocalVariablesAssignmentOperationToOtherVariables() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static int method() {
                                        int dataSize = 0;
                                        int size = 0;
                                        for (int j = 0; j < 10; j++) {
                                            dataSize += 1;
                                        }
                                        size += dataSize;
                                        return size;
                                    }
                                }
                                """
                )
        );
    }

    // Reduced from https://github.com/openrewrite/rewrite/blob/706a172ed5449214a4a08637a27dbe768fb4eecd/rewrite-core/src/main/java/org/openrewrite/internal/StringUtils.java#L55-L65
    @Test
    void keepLocalVariableAssignmentOperation() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static boolean method() {
                                        boolean a = false;
                                        return a |= false;
                                    }
                                }
                                """
                )
        );
    }

    // Reduced from https://github.com/openrewrite/rewrite/blob/706a172ed5449214a4a08637a27dbe768fb4eecd/rewrite-core/src/main/java/org/openrewrite/internal/StringUtils.java#L55-L65
    @Test
    void removeUnusedLocalVariableBitwiseAssignmentOperation() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static boolean method() {
                                        boolean a = false;
                                        boolean b = false;
                                        b &= true;
                                        return a |= false;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static boolean method() {
                                        boolean a = false;
                                        return a |= false;
                                    }
                                }
                                """
                )
        );
    }

    // Reduced from https://github.com/openrewrite/rewrite/blob/706a172ed5449214a4a08637a27dbe768fb4eecd/rewrite-core/src/main/java/org/openrewrite/internal/StringUtils.java#L55-L65
    @Test
    void keepLocalVariableBitwiseAssignmentOperationWithinExpression() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static boolean method(String string) {
                                        boolean a = false;
                                        for (char c : string.toCharArray()) {
                                            if (false || (a |= !Character.isWhitespace(c))) {
                                                break;
                                            }
                                        }
                                        return a;
                                    }
                                }
                                """
                )
        );
    }

    // Reduced from https://github.com/openrewrite/rewrite/blob/706a172ed5449214a4a08637a27dbe768fb4eecd/rewrite-core/src/main/java/org/openrewrite/internal/StringUtils.java#L55-L65
    @Test
    void handleInstanceOf() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Stack;

                                class Test {
                                    static boolean method(Stack<Object> typeStack) {
                                        for (Object e = typeStack.pop(); ; e = typeStack.pop()) {
                                            if (e instanceof String) {
                                                break;
                                            }
                                        }
                                        return true;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeUnusedLocalVariablesFromMultiVariablesDeclaration() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static int method(int x) {
                                        int a = 0, b = 0, c = 0, d = 0;
                                        return b + c;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static int method(int x) {
                                        int b = 0, c = 0;
                                        return b + c;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepLocalVariablesWhenUsedAsMethodInvocationArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        int a = 0;
                                        System.out.println(a);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepLocalVariablesWhenMethodInvocationsCalledOnThem() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void method() {
                                        Worker worker = new Worker();
                                        worker.doWork();
                                    }

                                    class Worker {
                                        void doWork() {
                                            //
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void ignoreClassVariables() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static int someClassVariable = 0;
                                    int someInstanceVariable = 0;

                                    static void method() {
                                        // do nothing
                                    }
                                }
                                """
                )
        );
    }

    @SuppressWarnings("All")
    @Test
    void ignoreAnonymousClassVariables() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.File;

                                class Test {
                                    static File method(File dir) {
                                        final File src = new File(dir, "child") {
                                            private static final long serialVersionUID = 1L;
                                        };
                                        return src;
                                    }
                                }
                                """
                )
        );
    }

    // Reduced from https://github.com/apache/dubbo/blob/747282cdf851c144af562d3f92e10349cc315e36/dubbo-rpc/dubbo-rpc-api/src/main/java/org/apache/dubbo/rpc/RpcStatus.java#L108-L118
    @Test
    void forLoopWithExternalIncrementLogic() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        for (int i; ; ) {
                                            i = 41;
                                            if (i == 42) {
                                                break;
                                            }
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void forLoopIncrementVariableReadInEvaluationCondition() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        for (int j = 0; j < 10; j++) {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeUnusedLocalVariablesWithinTryCatch() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        try {
                                            int a = 0;
                                            int b = 1;
                                            System.out.println(b);
                                        } catch (Exception e) {
                                            int a = 3;
                                            int b = 4;
                                            System.out.println(a);
                                        } finally {
                                            int a = 5;
                                            int b = 6;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        try {
                                            int b = 1;
                                            System.out.println(b);
                                        } catch (Exception e) {
                                            int a = 3;
                                            System.out.println(a);
                                        } finally {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void ignoreTryWithResourceUnusedVariables() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.stream.Stream;

                                class Test {
                                    static void method() {
                                        try (Stream<Object> unused = Stream.of()) {
                                            // do nothing
                                        } catch (Exception e) {
                                            // do nothing
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void handleVariablesReadWithinTry() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void assertEquals(Object expected, Object actual) {
                                        // do nothing
                                    }

                                    static void method() {
                                        Object used, unused;
                                        try {
                                            used = new Object();
                                            assertEquals(used, null);
                                            unused = used;
                                        } catch (Exception e) {
                                            // do nothing
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void assertEquals(Object expected, Object actual) {
                                        // do nothing
                                    }

                                    static void method() {
                                        Object used;
                                        try {
                                            used = new Object();
                                            assertEquals(used, null);
                                        } catch (Exception e) {
                                            // do nothing
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void ignoreUnusedTryCatchExceptionVariableDeclaration() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        try {
                                            // do nothing
                                        } catch (Exception e) {
                                            // do nothing
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void ignoreUnusedLambdaExpressionParameters() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.BinaryOperator;
                                import java.util.function.UnaryOperator;

                                class Test {
                                    static BinaryOperator<UnaryOperator<Object>> method() {
                                        return (a, b) -> input -> {
                                            Object o = a.apply(input);
                                            o.toString();
                                            return o;
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void ignoreUnusedLambdaExpressionParametersForEach() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                class Test {
                                    static void method(List<Object> list) {
                                        list.forEach(item -> {
                                            // do nothing with "item"
                                        });
                                    }
                                }
                                """
                )
        );
    }

    // Reduced from https://github.com/txazo/spring-cloud-sourcecode/blob/5ffe615558e76f3bb37f19026ece5cbaff4d0404/eureka-client/src/main/java/com/netflix/discovery/converters/jackson/builder/StringInterningAmazonInfoBuilder.java#L114-L124
    @Test
    void recognizeUsedVariableWithinWhileLoop() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    TestToken testToken;

                                    static void method(Test tp) {
                                        int isUsed = 0;
                                        TestToken token = tp.nextToken();
                                        while ((token = tp.nextToken()) != TestToken.END_TOKEN) {
                                            // do anything except read the value of "token"
                                            tp.nextToken();
                                            int unused = 11;
                                            unused = isUsed;
                                            System.out.println(isUsed);
                                        }
                                    }

                                    TestToken nextToken() {
                                        return this.testToken;
                                    }

                                    enum TestToken {
                                        START_TOKEN,
                                        END_TOKEN
                                    }
                                }
                                """,
                        """
                                class Test {
                                    TestToken testToken;

                                    static void method(Test tp) {
                                        int isUsed = 0;
                                        TestToken token = tp.nextToken();
                                        while ((token = tp.nextToken()) != TestToken.END_TOKEN) {
                                            // do anything except read the value of "token"
                                            tp.nextToken();
                                            System.out.println(isUsed);
                                        }
                                    }

                                    TestToken nextToken() {
                                        return this.testToken;
                                    }

                                    enum TestToken {
                                        START_TOKEN,
                                        END_TOKEN
                                    }
                                }
                                """
                )
        );
    }

    // This still causes SonarQube to warn, but there isn't much that can be done in these cases. Maybe change to a while loop?
    @Test
    void ignoreForLoopIncrementVariableNeverRead() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static boolean isTrue() {
                                        return true;
                                    }

                                    static void method() {
                                        for (int j = 0; isTrue(); j++) {
                                        }
                                    }
                                }
                                """
                )
        );
    }

    // This still causes SonarQube to warn, but there isn't much that can be done in these cases. Maybe change to a forEach?
    @Test
    void ignoreEnhancedForLoops() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                class Test {
                                    static void method(List<String> list) {
                                        for (String s : list) {
                                            // do nothing
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeFileGetterMethodsAsTheyDoNotHaveSideEffects() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.File;

                                class Test {
                                    static void method(File file) throws java.io.IOException {
                                        String canonicalPath = file.getCanonicalPath();
                                    }
                                }
                                """,
                        """
                                import java.io.File;

                                class Test {
                                    static void method(File file) throws java.io.IOException {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeFileGetterMethodsWhenChainedAsTheyDoNotHaveSideEffects() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.File;

                                class Test {
                                    static void method(File file) throws java.io.IOException {
                                        String canonicalPath = file.getParentFile().getCanonicalPath();
                                    }
                                }
                                """,
                        """
                                import java.io.File;

                                class Test {
                                    static void method(File file) throws java.io.IOException {
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1743")
    @Test
    void assignmentWithinExpression() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void foo() {
                                        String foo;
                                        Long.parseLong(foo = "123");
                                    }
                                }
                                """,
                        """
                                class A {
                                    void foo() {
                                        Long.parseLong("123");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void assignmentWithinExpressionSubBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.function.Supplier;

                                class A {
                                    void foo() {
                                        consumer(() -> {
                                            String removeMeLiteral;
                                            String removeMeIdentifier;
                                            String bar = "abc";
                                            removeMeLiteral = "123";
                                            removeMeIdentifier = bar;
                                            return bar;
                                        });
                                    }

                                    void consumer(Supplier<String> supplier) {}
                                }
                                """,
                        """
                                import java.util.function.Supplier;

                                class A {
                                    void foo() {
                                        consumer(() -> {
                                            String bar = "abc";
                                            return bar;
                                        });
                                    }

                                    void consumer(Supplier<String> supplier) {}
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/2509")
    @Test
    void recordCompactConstructor() {
        rewriteRun(
                version(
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
                        ), 17)
        );
    }

    @Test
    void retainJavaUnusedLocalVariableWithNewClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {}
                                class B {
                                  void foo() {
                                    A a = new A();
                                  }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/152")
    @Test
    void retainUnusedInsideCase() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    static void method() {
                                        int x = 10;
                                        char y = 20;
                                        switch (x) {
                                            case 10:
                                                byte unused;
                                                break;
                                        }
                                    }
                                }
                                """,
                        """
                                class Test {
                                    static void method() {
                                        int x = 10;
                                        switch (x) {
                                            case 10:
                                                byte unused;
                                                break;
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-feature-flags/pull/35")
    @Test
    void removeDespiteSideEffects() {
        rewriteRun(
                spec -> spec.recipe(new RemoveUnusedLocalVariables(null, null, true)),
                //language=java
                java(
                        """
                                class Test {
                                    int sideEffect() { return 123; }
                                    void method(Object someData) {
                                        int unused = sideEffect();
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int sideEffect() { return 123; }
                                    void method(Object someData) {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeOnlyUnusedLocalVariablesOfTypeString() {
        rewriteRun(
                spec -> spec.recipe(new RemoveUnusedLocalVariables(
                        null,
                        "java.lang.String",
                        null
                )),
                //language=java
                java(
                        """
                                class Test {
                                    void method() {
                                        String unusedString = "abc";
                                        Integer unusedInteger = 123;
                                        String usedString = "def";
                                        System.out.println(usedString);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void method() {
                                        Integer unusedInteger = 123;
                                        String usedString = "def";
                                        System.out.println(usedString);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeOnlyUnusedLocalVariablesOfTypeInteger() {
        rewriteRun(
                spec -> spec.recipe(new RemoveUnusedLocalVariables(
                        null,
                        "java.lang.Integer",
                        null
                )),
                //language=java
                java(
                        """
                                class Test {
                                    void method() {
                                        String unusedString = "abc";
                                        Integer unusedInteger = 123;
                                        Integer usedInteger = 456;
                                        System.out.println(usedInteger);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void method() {
                                        String unusedString = "abc";
                                        Integer usedInteger = 456;
                                        System.out.println(usedInteger);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeAllUnusedLocalVariablesWhenWithTypeNull() {
        rewriteRun(
                spec -> spec.recipe(new RemoveUnusedLocalVariables(
                        null,
                        null,
                        null
                )),
                //language=java
                java(
                        """
                                class Test {
                                    void method() {
                                        String unusedString = "abc";
                                        Integer unusedInteger = 123;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void method() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void doNotRemoveUnusedLocalVariablesWhenWithTypeDoesNotMatch() {
        rewriteRun(
                spec -> spec.recipe(new RemoveUnusedLocalVariables(
                        null,
                        "java.lang.BigInteger",
                        null
                )),
                //language=java
                java(
                        """
                                class Test {
                                    void method() {
                                        String unusedString = "abc";
                                        Integer unusedInteger = 123;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/740")
    @Test
    void doNotRemoveVariableAssignmentWithPotentialSideEffects() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    private String baz() {
                                        String foo;
                                        try {
                                            foo = String.valueOf(1);
                                        } catch (RuntimeException e) {
                                            return "error";
                                        }
                                        return "ok";
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/760")
    @Test
    void doNotRemoveUnusedPatternMatchingVariables() {
        rewriteRun(
                version(
                        java(
                                """
                                        public sealed interface ArtifactStage permits ArtifactStage.Generated {

                                          sealed interface Generated extends ArtifactStage permits Generated.Baz {
                                            record Baz(String a, String b) implements Generated {}
                                          }
                                        }
                                        """
                        ), 21
                ),
                version(
                        java(
                                """
                                        class Foo {
                                          record MyRecord(String a, String b) {}

                                          private void bar(String s) {}

                                          void foo(MyRecord r) {
                                            if (r instanceof MyRecord(String a, String b)) {bar(b);}
                                            if (r instanceof MyRecord(String __, String b)) {bar(b);}
                                          }

                                          void bar(final Object generatedArtifact) {
                                            if (generatedArtifact instanceof ArtifactStage.Generated.Baz(String aaa, String b)) {
                                              bar(b);
                                            }
                                          }
                                        }
                                        """
                        ), 21
                )
        );
    }

    @Test
    void keepFieldWriteShadowedByUnusedLocalVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int count;

                                    void method() {
                                        count = 5;
                                        count++;
                                        int count = 0;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    int count;

                                    void method() {
                                        count = 5;
                                        count++;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepIncrementAndCompoundAssignmentSideEffects() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int counter;
                                    int total;

                                    int next(int delta) {
                                        int incremented = counter++;
                                        int decremented = --counter;
                                        int added = total += delta;
                                        int reassigned = 0;
                                        reassigned = counter++;
                                        return counter;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepCompoundAssignmentWithSideEffect() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    int next() {
                                        return 1;
                                    }

                                    void method() {
                                        int sum = 0;
                                        sum += next();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepCommentOfRemovedVariableInPlace() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void method() {
                                        // explains unused
                                        int unused = 0;
                                    }

                                    void other() {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void method() {
                                        // explains unused
                                    }

                                    void other() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void groovyScriptVariableWithComment() {
        rewriteRun(
                //language=groovy
                groovy(
                        """
                                // explains unused
                                def unused = 0
                                println "done"
                                """,
                        """
                                // explains unused
                                println "done"
                                """
                )
        );
    }

    @Nested
    class Kotlin {

        @Test
        void retainUnusedLocalVariableWithNewClass() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    class A {}
                                    class B {
                                      fun foo() {
                                        val a = A()
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainUnusedLocalVariableConst() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    package constants
                                    const val FOO = "bar"
                                    """
                    ),
                    //language=kotlin
                    kotlin(
                            """
                                    package config
                                    import constants.FOO
                                    fun baz() {
                                      val foo = FOO
                                      println(foo)
                                    }
                                    """
                    )
            );
        }

        @Test
        void removeKotlinUnusedLocalVariable() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    class A (val b: String) {
                                        fun foo() {
                                            val foo = b
                                        }
                                        fun underscoreRemoved() : String {
                                            val (_, tail) = Regex("(.)(.*)").find("abc").destructured
                                            return tail
                                        }
                                        fun initializerRemoved() : String {
                                            val matchResult = Regex("(.)(.*)").find("abc")
                                            return if (matchResult != null) {
                                                val (tip, tail) = matchResult.destructured
                                                val first = if (tip == "a") "A" else "V"
                                                "$first$tail"
                                            } else {
                                                throw IllegalStateException("Regex should match")
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Nested
    class Typescript {
        @Test
        void noChange() {
            rewriteRun(
                    typescript(
                            """
                                    class Foo {
                                      bar: string;
                                    }
                                    """
                    )
            );
        }
    }

    @Nested
    class Go {
        @Test
        void doNotChangeStructFields() {
            assumeTrue(GoEngineTestListener.isAvailable(), "rewrite-go-rpc engine unavailable");
            rewriteRun(
                    go(
                            """
                                    package main

                                    import "sync"

                                    type BaseCache struct {
                                        CacheName    string
                                        KvStoreItems sync.Map
                                    }
                                    """
                    )
            );
        }
    }

    @Test
    void removeUnusedLocalNamedLikeAUsedOneInAnotherBlock() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void m() {
                                        {
                                            int x = 0;
                                            System.out.println(x);
                                        }
                                        int x = 1;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void m() {
                                        {
                                            int x = 0;
                                            System.out.println(x);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeUnusedLocalNamedLikeAnEarlierPatternVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void m(Object o) {
                                        if (o instanceof String s) {
                                            System.out.println(s);
                                        }
                                        String s = "x";
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void m(Object o) {
                                        if (o instanceof String s) {
                                            System.out.println(s);
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeUnusedLocalNamedLikeAnInheritedFieldANestedClassReads() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Base {
                                    protected int x;
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Test {
                                    Object m() {
                                        int x = 1;
                                        return new Base() {
                                            int get() {
                                                return x;
                                            }
                                        };
                                    }
                                }
                                """,
                        """
                                class Test {
                                    Object m() {
                                        return new Base() {
                                            int get() {
                                                return x;
                                            }
                                        };
                                    }
                                }
                                """
                )
        );
    }
}
