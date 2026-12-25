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
import org.openrewrite.test.TypeValidation;

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;

@SuppressWarnings({"RedundantThrows", "resource"})
class UnnecessaryThrowsTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UnnecessaryThrows());
    }

    @DocumentExample
    @Test
    void unnecessaryThrows() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.FileInputStream;
                                import java.io.FileNotFoundException;
                                import java.io.IOException;
                                import java.io.UncheckedIOException;
                                class Test {
                                    private void changed() throws FileNotFoundException, UncheckedIOException {
                                    }

                                    void unchanged() throws IOException, UncheckedIOException {
                                        new FileInputStream("test");
                                    }
                                }
                                """,
                        """
                                import java.io.FileInputStream;
                                import java.io.IOException;
                                import java.io.UncheckedIOException;
                                class Test {
                                    private void changed() throws UncheckedIOException {
                                    }

                                    void unchanged() throws IOException, UncheckedIOException {
                                        new FileInputStream("test");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void retainJavadocThrowsForRetainedException() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.FileNotFoundException;

                                class Test {
                                    /**
                                     * @throws FileNotFoundException never actually thrown
                                     * @throws InterruptedException when interrupted while sleeping
                                     */
                                    private void changed() throws FileNotFoundException, InterruptedException {
                                        Thread.sleep(1);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    /**
                                     * @throws InterruptedException when interrupted while sleeping
                                     */
                                    private void changed() throws InterruptedException {
                                        Thread.sleep(1);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeJavadocExceptionTag() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.FileNotFoundException;

                                class Test {
                                    /**
                                     * Does a thing.
                                     *
                                     * @exception FileNotFoundException when the file is missing
                                     */
                                    static void changed() throws FileNotFoundException {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    /**
                                     * Does a thing.
                                     */
                                    static void changed() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeJavadocThrowsWithMultiLineDescription() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.FileNotFoundException;

                                class Test {
                                    /**
                                     * Does a thing.
                                     *
                                     * @param name the name
                                     * @throws FileNotFoundException when the file is missing,
                                     *         which cannot actually happen here
                                     */
                                    private void changed(String name) throws FileNotFoundException {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    /**
                                     * Does a thing.
                                     *
                                     * @param name the name
                                     */
                                    private void changed(String name) {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeJavadocEntirelyWhenOnlyThrowsRemains() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.FileNotFoundException;

                                class Test {
                                    /**
                                     * @throws FileNotFoundException when the file is missing
                                     */
                                    private void changed() throws FileNotFoundException {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    private void changed() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeJavadocThrowsOnAnnotatedMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.FileNotFoundException;

                                class Test {
                                    /**
                                     * Does a thing.
                                     *
                                     * @throws FileNotFoundException when the file is missing
                                     */
                                    @Deprecated
                                    private void changed() throws FileNotFoundException {
                                    }
                                }
                                """,
                        """
                                class Test {
                                    /**
                                     * Does a thing.
                                     */
                                    @Deprecated
                                    private void changed() {
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/429")
    @Test
    void interfaceWithGenericTypeThrown() {
        rewriteRun(

                //language=java
                java(
                        """
                                public interface FooVisitor<T, E extends Exception> {
                                    T visit(Foo.Event event) throws E;
                                }
                                """

                ),
                //language=java
                java(
                        """
                                public class Foo implements FooVisitor<Void, Foo.MyException> {
                                    @Override
                                    public Void visit(Event event) throws MyException {
                                        return null;
                                    }

                                    public record Event() { }
                                    public static class MyException extends Exception { }
                                }
                                """,
                        """
                                public class Foo implements FooVisitor<Void, Foo.MyException> {
                                    @Override
                                    public Void visit(Event event) {
                                        return null;
                                    }

                                    public record Event() { }
                                    public static class MyException extends Exception { }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/apache/maven/pull/2291")
    @Test
    void retainExceptionsForOverrides() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.FileNotFoundException;
                                class A {
                                    // Someone marked this protected, and added exceptions that implementers can optionally use
                                    protected void method() throws FileNotFoundException {
                                    }
                                }
                                """
                ),
                java(
                        """
                                import java.io.FileNotFoundException;
                                class B extends A {
                                    @Override
                                    protected void method() throws FileNotFoundException {
                                    }
                                }
                                """
                ),
                java(
                        """
                                import java.io.FileNotFoundException;
                                class C1 extends B {
                                    @Override
                                    protected final void method() throws FileNotFoundException {
                                    }
                                }
                                """,
                        """
                                class C1 extends B {
                                    @Override
                                    protected final void method() {
                                    }
                                }
                                """
                ),
                java(
                        """
                                import java.io.FileNotFoundException;
                                final class C2 extends B {
                                    @Override
                                    protected void method() throws FileNotFoundException {
                                    }
                                }
                                """,
                        """
                                final class C2 extends B {
                                    @Override
                                    protected void method() {
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeThrowsWhenResolvedCalleeThrowsNothing() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Helper {
                                    void validate(String p) {}
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class Test {
                                    private void process(Helper helper, String p) throws InterruptedException {
                                        helper.validate(p);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    private void process(Helper helper, String p) {
                                        helper.validate(p);
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/605")
    @Test
    void removeUnnecessaryCatchAfterRemovingThrows() {
        rewriteRun(
                java(
                        """
                                class UnnecessaryThrowsTest {

                                    private void methodThrowing() throws NoSuchMethodException { }

                                    void methodCatching() {
                                        try {
                                            methodThrowing();
                                        }
                                        catch (NoSuchMethodException e) { }
                                    }
                                }
                                """,
                        """
                                class UnnecessaryThrowsTest {

                                    private void methodThrowing() { }

                                    void methodCatching() {
                                        methodThrowing();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1002")
    @Test
    void retainCatchOfExceptionInUnrelatedMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.FileInputStream;
                                import java.io.IOException;

                                class A {
                                    private void handleException() {
                                        try {
                                            new FileInputStream("something");
                                        } catch (Exception e) {
                                        }
                                    }

                                    private void doSomething() throws IOException {
                                    }
                                }
                                """,
                        """
                                import java.io.FileInputStream;

                                class A {
                                    private void handleException() {
                                        try {
                                            new FileInputStream("something");
                                        } catch (Exception e) {
                                        }
                                    }

                                    private void doSomething() {
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1002")
    @Test
    void retainCatchOfExceptionAroundUncheckedExceptions() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.IOException;

                                class A {
                                    private void handleException() {
                                        try {
                                            throw new IllegalStateException();
                                        } catch (Exception e) {
                                        }
                                    }

                                    private void doSomething() throws IOException {
                                    }
                                }
                                """,
                        """
                                class A {
                                    private void handleException() {
                                        try {
                                            throw new IllegalStateException();
                                        } catch (Exception e) {
                                        }
                                    }

                                    private void doSomething() {
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Issue("https://github.com/openrewrite/rewrite/issues/2144")
        @Test
        void genericException() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        public <E extends Exception> void accept(Class<E> e) throws E {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/728")
        @SuppressWarnings("EmptyTryBlock")
        @Test
        void necessaryThrowsFromInputStreamClose() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.InputStream;

                                    class Test {
                                        void customStripSpaceXSL() throws Exception {
                                            try (InputStream is = getClass().getClassLoader().getResourceAsStream("foo.xsl")) {
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/631")
        @SuppressWarnings("EmptyTryBlock")
        @Test
        void necessaryThrowsFromCloseable() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;
                                    import java.net.URL;
                                    import java.net.URLClassLoader;

                                    class Test {
                                        public void closeable() throws IOException {
                                            // URLClassLoader implements Closeable and throws IOException from its close() method
                                            try (URLClassLoader cl = new URLClassLoader(new URL[0])) {
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void necessaryThrows() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    class Test {

                                        void test() throws IOException {
                                            throw new IOException();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/519")
        @Test
        void interfaces() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    interface Test {
                                        void test() throws IOException;
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/519")
        @Test
        void abstractMethods() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    abstract class Test {
                                        abstract void test() throws IOException;
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1059")
        @Test
        void necessaryThrowsFromStaticMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import javax.xml.datatype.DatatypeFactory;

                                    class Test {
                                        void test() throws Exception {
                                            DatatypeFactory.newInstance();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/443")
        @Test
        void necessaryThrowsFromConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;

                                    class Test {
                                        String str = test();
                                        Test() throws IOException {}
                                        String test() throws IOException {
                                            throw new IOException();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/443")
        @Test
        void keepUnusedThrowsOnConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.IOException;
                                    import java.util.concurrent.ExecutionException;

                                    class Test {
                                        String str = test();
                                        Test() throws IOException, ExecutionException {}
                                        String test() throws IOException {
                                            throw new IOException();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/897")
        @Test
        void necessaryThrowsOnInterfaceWithExplicitOverride() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public interface Foo {
                                        void bar() throws Exception;
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    public class FooImpl implements Foo {
                                        @Override
                                        public void bar() throws Exception {
                                            // no-op
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void necessaryThrowsOnInterfaceWithImplicitOverride() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public interface Foo {
                                        void bar() throws Exception;
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    public class FooImpl implements Foo {
                                        public void bar() throws Exception {
                                            // no-op
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveDocumentedExceptions() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    public class ParentFoo {
                                        /**
                                         * @throws Exception Throws an exception
                                         */
                                        public void bar() throws Exception { // this throws should not be removed
                                        }
                                    }

                                    class Foo extends ParentFoo {
                                        @Override
                                        public void bar() throws Exception {
                                            // no-op
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1298")
        @Test
        void doNotRemoveExceptionCoveringOtherExceptions() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package com.yourorg;

                                    import java.io.IOException;

                                    class A {
                                        void foo() throws Exception {
                                            throw new IOException("");
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/2105")
        @Test
        void preventTransformationIfAnyThrownExceptionHasNullOrUnknownType() {
            rewriteRun(
                    // The input refers to `ExceptionWithUnknownType`, which is not on the classpath, so it has no type.
                    spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false).methodInvocations(false)),
                    //language=java
                    java(
                            """
                                    package com.yourorg;

                                    import java.io.IOException;

                                    class A {
                                        void foo() throws ExceptionWithUnknownType {
                                            someUnknownMethodInvocation();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/939")
        @Test
        void retainThrowsOnPackagePrivateOverridableMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        void test() throws Exception {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Child extends Parent {
                                        @Override
                                        void test() throws Exception {
                                            throw new Exception("test");
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainThrowsOnPublicMethodOverriddenInSameFile() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Parent {
                                        public void test() throws Exception {
                                        }
                                    }

                                    class Child extends Parent {
                                        @Override
                                        public void test() throws Exception {
                                            throw new Exception("test");
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeGroovySources() {
            rewriteRun(
                    //language=groovy
                    groovy(
                            """
                                    class A {
                                        private void quiet() throws IOException {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void necessaryThrowsFromReflection() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        private void locateHandler() throws NoSuchMethodException {
                                            Test.class.getDeclaredMethod("locateHandler");
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void necessaryThrowsFromInheritedResourceClose() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    abstract class BaseCursor implements AutoCloseable {
                                        @Override
                                        public void close() throws InterruptedException {
                                            throw new InterruptedException();
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    final class Cursor extends BaseCursor {
                                        void collectAll() {}
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    class Test {
                                        private void drain(Cursor cursor) throws InterruptedException {
                                            try (cursor) {
                                                cursor.collectAll();
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void necessaryThrowsFromThrownExceptionArgument() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        private String read() throws InterruptedException {
                                            throw new InterruptedException();
                                        }

                                        private void go() throws InterruptedException {
                                            throw new IllegalStateException(read());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainThrowsWhenAnInvocationDoesNotResolve() {
            rewriteRun(
                    // The input refers to `Unresolved`, which is not on the classpath, so it has no type.
                    spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false)),
                    //language=java
                    java(
                            """
                                    class Test {
                                        private void process() throws InterruptedException {
                                            Unresolved.doThing();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainThrowsWhenCalleeThrowsUnresolvedType() {
            rewriteRun(
                    // The input refers to `Unresolved`, which is not on the classpath, so it has no type.
                    spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false)),
                    //language=java
                    java(
                            """
                                    class Test {
                                        private void helper() throws Unresolved {}

                                        private void process() throws InterruptedException {
                                            helper();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainThrowsWhenCalleeSignatureDoesNotResolve() {
            rewriteRun(
                    // The input refers to `Unresolved`, which is not on the classpath, so it has no type.
                    spec -> spec.typeValidationOptions(TypeValidation.all().identifiers(false).methodDeclarations(false)),
                    //language=java
                    java(
                            """
                                    class Test {
                                        private void helper(Unresolved u) {}

                                        private void process(Unresolved u) throws InterruptedException {
                                            helper(u);
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
