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
import org.openrewrite.ExecutionContext;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Issue;
import org.openrewrite.Result;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.internal.InMemoryLargeSourceSet;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.tree.J;
import org.openrewrite.marker.Generated;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.srcMainJava;
import static org.openrewrite.test.RewriteTest.toRecipe;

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

    @Test
    void retainThrowsCaughtInAnotherFile() {
        rewriteRun(
          //language=java
          java(
            """
              public class S implements AutoCloseable {
                  public static void a() throws InterruptedException {}
                  public void b() throws InterruptedException {}
                  public void c() throws ReflectiveOperationException {}
                  @Override
                  public void close() throws ClassNotFoundException {}
                  public static void d() throws ReflectiveOperationException, ClassNotFoundException {}
                  void e() throws ClassNotFoundException, ReflectiveOperationException, InterruptedException {}
                  /** @throws ClassNotFoundException when missing */
                  public static void f() throws ReflectiveOperationException, ClassNotFoundException {}
                  static void g() {
                      try { d(); } catch (ClassNotFoundException x) { System.out.println(x); } catch (ReflectiveOperationException x) {}
                  }
              }
              """,
            """
              public class S implements AutoCloseable {
                  public static void a() throws InterruptedException {}
                  public void b() throws InterruptedException {}
                  public void c() throws ReflectiveOperationException {}
                  @Override
                  public void close() throws ClassNotFoundException {}
                  public static void d() throws ReflectiveOperationException {}
                  void e() throws ReflectiveOperationException, InterruptedException {}
                  /** @throws ClassNotFoundException when missing */
                  public static void f() throws ReflectiveOperationException, ClassNotFoundException {}
                  static void g() {
                      try { d(); } catch (ClassNotFoundException x) { System.out.println(x); } catch (ReflectiveOperationException x) {}
                  }
              }
              """
          ),
          //language=java
          java("class Sub extends S {}"),
          //language=java
          java(
            """
              class C {
                  void m(Sub s) {
                      try { S.a(); } catch (InterruptedException x) {}
                      try { s.b(); } catch (InterruptedException x) {}
                      try { s.c(); Thread.sleep(1); } catch (ClassNotFoundException | InterruptedException x) {}
                      try (S r = new S()) {} catch (ClassNotFoundException x) {}
                      try { S.d(); S.f(); s.e(); } catch (ReflectiveOperationException | InterruptedException x) {}
                  }
              }
              """
          )
        );
    }

    @Test
    void retainThrowsOverriddenWithThrowsInAnotherFile() {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok")),
          //language=java
          java(
            """
              public class B {
                  public void a() throws InterruptedException {}
                  public void b() throws InterruptedException {}
                  public void c() throws InterruptedException {}
                  public void d() throws InterruptedException {}
                  public void e() throws InterruptedException {}
                  public void f(String s) throws InterruptedException {}
              }
              """,
            """
              public class B {
                  public void a() throws InterruptedException {}
                  public void b() throws InterruptedException {}
                  public void c() {}
                  public void d() throws InterruptedException {}
                  public void e() throws InterruptedException {}
                  public void f(String s) {}
              }
              """
          ),
          //language=java
          java(
            """
              class O extends B {
                  @Override public void a() throws InterruptedException { throw new InterruptedException(); }
                  B anonymous = new B() {
                      @Override public void b() throws InterruptedException { throw new InterruptedException(); }
                  };
                  @Override public void c() {}
                  @Override @lombok.SneakyThrows public void d() { throw new InterruptedException(); }
              }
              """
          ),
          //language=java
          java(
            "class F extends B { public void f(Integer i) throws InterruptedException {} }",
            "class F extends B { public void f(Integer i) {} }"
          ),
          //language=groovy
          groovy("class G extends B { @Override void e() { throw new InterruptedException() } }")
        );
    }

    @Test
    void removeThrowsWhenNoOtherFileCatchesIt() {
        rewriteRun(
          //language=java
          java(
            """
              public class A {
                  public static String a() throws InterruptedException { return ""; }
                  String b() {
                      try {
                          return a();
                      } catch (InterruptedException e) {
                          return "";
                      }
                  }
              }
              """,
            """
              public class A {
                  public static String a() { return ""; }
                  String b() {
                      return a();
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class Ch {
                  static String b() throws InterruptedException { return A.a(); }
                  void c() throws InterruptedException { b(); }
                  String d() {
                      try { return A.a(); } catch (Exception e) { return null; }
                  }
              }
              """,
            """
              class Ch {
                  static String b() { return A.a(); }
                  void c() { b(); }
                  String d() {
                      try { return A.a(); } catch (Exception e) { return null; }
                  }
              }
              """
          )
        );
    }

    @Test
    void removeThrowsWhenAnotherCallInTheTryKeepsTheCatch() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.IOException;
              import java.text.ParseException;

              public class S {
                  public String load() throws IOException { return ""; }
                  public void check() throws IOException {}
                  public void save() throws IOException {}
                  public void flush() throws IOException {}
                  public void parse() throws ParseException {}
              }
              """,
            """
              import java.io.IOException;
              import java.text.ParseException;

              public class S {
                  public String load() { return ""; }
                  public void check() {}
                  public void save() throws IOException {}
                  public void flush() throws IOException {}
                  public void parse() throws ParseException {}
              }
              """
          ),
          //language=java
          java(
            """
              import java.io.FileNotFoundException;
              import java.io.IOException;
              import java.nio.file.Files;
              import java.nio.file.Path;
              import java.text.ParseException;

              class C {
                  void a(S s, Path p) {
                      try { s.load(); Files.readAllLines(p); } catch (IOException e) {}
                  }
                  void b(S s, boolean missing) {
                      try { s.check(); if (missing) throw new FileNotFoundException(); } catch (IOException e) {}
                  }
                  void c(S s) {
                      try { s.save(); s.flush(); } catch (IOException e) {}
                  }
                  void d(S s, Path p) {
                      try { s.parse(); Files.readAllLines(p); } catch (IOException | ParseException e) {}
                  }
              }
              """
          )
        );
    }

    @Test
    void removeExceptionsThatNoCatchInAnotherFileIsRelatedTo() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.IOException;

              public class B {
                  public static void o() throws IOException, InterruptedException { throw new IOException(); }
                  public static void p() throws IOException, InterruptedException {}
              }
              """,
            """
              import java.io.IOException;

              public class B {
                  public static void o() throws IOException { throw new IOException(); }
                  public static void p() throws IOException, InterruptedException {}
              }
              """
          ),
          //language=java
          java(
            """
              import java.io.IOException;
              import java.io.UncheckedIOException;

              class C {
                  void a() {
                      try { B.o(); } catch (IOException e) { throw new UncheckedIOException(e); }
                  }
                  void b() {
                      try {
                          try { B.p(); } catch (IOException e) { throw new UncheckedIOException(e); }
                      } catch (InterruptedException e) {}
                  }
              }
              """
          )
        );
    }

    @Test
    void keepCatchOfCallerInAnotherFileAsPartOfSonarMinor() {
        rewriteRun(
          spec -> spec.recipeFromResources("org.openrewrite.staticanalysis.sonar.Minor"),
          srcMainJava(
            //language=java
            java(
              "public class Service { public static String load() throws InterruptedException { return \"\"; } }",
              "public class Service { public static String load() { return \"\"; } }"
            ),
            //language=java
            java("class Caller { String call() { try { return Service.load(); } catch (Exception e) { return null; } } }")
          )
        );
    }

    @Test
    void matchCallsOfMethodsTakingTypeVariableByNameAndArity() {
        rewriteRun(
          //language=java
          java(
            """
              class Q<T> {
                  private void put(T t) throws InterruptedException {}
                  private void put(Integer i) {}
                  static void call(Q<String> q) {
                      try {
                          q.put("");
                      } catch (InterruptedException e) {}
                  }
              }
              """,
            """
              class Q<T> {
                  private void put(T t) {}
                  private void put(Integer i) {}
                  static void call(Q<String> q) {
                      q.put("");
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class W<T> {
                  private void a(String s) throws InterruptedException {}
                  private void a(T t) throws InterruptedException { throw new InterruptedException(); }
                  private void b(T t) throws InterruptedException {}
                  private void b(String s) throws InterruptedException { throw new InterruptedException(); }
                  private void c(T t) throws InterruptedException { throw new InterruptedException(); }
                  @SafeVarargs
                  private final void c(T... ts) throws InterruptedException {}
                  static void call(W<Integer> w) {
                      try { w.a(1); } catch (InterruptedException e) {}
                      try { w.b(""); } catch (InterruptedException e) {}
                  }
              }
              """,
            """
              class W<T> {
                  private void a(String s) {}
                  private void a(T t) throws InterruptedException { throw new InterruptedException(); }
                  private void b(T t) {}
                  private void b(String s) throws InterruptedException { throw new InterruptedException(); }
                  private void c(T t) throws InterruptedException { throw new InterruptedException(); }
                  @SafeVarargs
                  private final void c(T... ts) throws InterruptedException {}
                  static void call(W<Integer> w) {
                      try { w.a(1); } catch (InterruptedException e) {}
                      try { w.b(""); } catch (InterruptedException e) {}
                  }
              }
              """
          )
        );
    }

    @Test
    void dropStatementsThatOnlyTheRemovedCatchMadeReachable() {
        rewriteRun(
          //language=java
          java(
            """
              class P {
                  private int p() throws InterruptedException { return 1; }
                  int ifElse(boolean b) {
                      try {
                          if (b) return 0;
                          else return p();
                      } catch (InterruptedException e) {}
                      return -1;
                  }
                  int loopWithBreak() {
                      try {
                          for (; ; ) if (p() > 3) break;
                      } catch (InterruptedException e) {}
                      return -1;
                  }
                  int switchWithDefault(int k) {
                      try {
                          switch (k) {
                              case 1:
                                  return p();
                              default:
                                  throw new IllegalStateException();
                          }
                      } catch (InterruptedException e) {}
                      return -1;
                  }
                  int switchWithoutDefault(int k) {
                      try {
                          switch (k) {
                              case 1:
                                  return p();
                          }
                      } catch (InterruptedException e) {}
                      return -1;
                  }
                  int nestedTry() {
                      try {
                          synchronized (this) {
                              try {
                                  return p();
                              } finally {
                                  System.out.println();
                              }
                          }
                      } catch (InterruptedException e) {}
                      return -1;
                  }
                  int catchThrowsConditionally(boolean b) {
                      try {
                          return p();
                      } catch (InterruptedException e) {
                          if (b) throw new IllegalStateException(e);
                      }
                      return -1;
                  }
                  boolean continueOfNestedLoop(int[] parts) {
                      int i = 0;
                      do {
                          for (int part : parts) if (part == 0) continue;
                          try {
                              p();
                              return true;
                          } catch (InterruptedException e) {}
                      } while (++i < 3);
                      return false;
                  }
                  boolean continueOfThisLoop(int[] parts) {
                      int i = 0;
                      do {
                          if (parts[i] == 0) continue;
                          try {
                              p();
                              return true;
                          } catch (InterruptedException e) {}
                      } while (++i < 3);
                      return false;
                  }
              }
              """,
            """
              class P {
                  private int p() { return 1; }
                  int ifElse(boolean b) {
                      if (b) return 0;
                      else return p();
                  }
                  int loopWithBreak() {
                      for (; ; ) if (p() > 3) break;
                      return -1;
                  }
                  int switchWithDefault(int k) {
                      switch (k) {
                          case 1:
                              return p();
                          default:
                              throw new IllegalStateException();
                      }
                  }
                  int switchWithoutDefault(int k) {
                      switch (k) {
                          case 1:
                              return p();
                      }
                      return -1;
                  }
                  int nestedTry() {
                      synchronized (this) {
                          try {
                              return p();
                          } finally {
                              System.out.println();
                          }
                      }
                  }
                  int catchThrowsConditionally(boolean b) {
                      return p();
                  }
                  boolean continueOfNestedLoop(int[] parts) {
                      int i = 0;
                      do {
                          for (int part : parts) if (part == 0) continue;
                          p();
                          return true;
                      } while (++i < 3);
                  }
                  boolean continueOfThisLoop(int[] parts) {
                      int i = 0;
                      do {
                          if (parts[i] == 0) continue;
                          p();
                          return true;
                      } while (++i < 3);
                      return false;
                  }
              }
              """
          )
        );
    }

    @Test
    void keepBlockOfUnwrappedTryDeclaringLocals() {
        rewriteRun(
          //language=java
          java(
            """
              class K {
                  private String name = "";
                  private int p(Object o) throws InterruptedException { return 1; }
                  void clash() {
                      try {
                          String s = "a";
                          p(s);
                      } catch (InterruptedException e) {}
                      String s = "b";
                  }
                  void shadowsField() {
                      try {
                          String name = "a";
                          p(name);
                      } catch (InterruptedException e) {}
                      System.out.println(name);
                  }
                  void pattern(Object o) {
                      try {
                          if (!(o instanceof String s)) return;
                          p(s);
                      } catch (InterruptedException e) {}
                      String s = "";
                  }
                  void inCase(int k) {
                      switch (k) {
                          case 1:
                              try {
                                  p(k);
                              } catch (InterruptedException e) {}
                              break;
                          default:
                      }
                  }
                  int yielding(int k) {
                      return switch (k) {
                          case 1 -> {
                              try {
                                  yield p(k);
                              } catch (InterruptedException e) {}
                              yield -1;
                          }
                          default -> 0;
                      };
                  }
              }
              """,
            """
              class K {
                  private String name = "";
                  private int p(Object o) { return 1; }
                  void clash() {
                      {
                          String s = "a";
                          p(s);
                      }
                      String s = "b";
                  }
                  void shadowsField() {
                      {
                          String name = "a";
                          p(name);
                      }
                      System.out.println(name);
                  }
                  void pattern(Object o) {
                      {
                          if (!(o instanceof String s)) return;
                          p(s);
                      }
                      String s = "";
                  }
                  void inCase(int k) {
                      switch (k) {
                          case 1:
                              p(k);
                              break;
                          default:
                      }
                  }
                  int yielding(int k) {
                      return switch (k) {
                          case 1 -> {
                              yield p(k);
                          }
                          default -> 0;
                      };
                  }
              }
              """
          )
        );
    }

    @Test
    void removeThrowsWhenRemovedCatchDoesNotMatterOutsideItsTry() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.concurrent.Callable;

              public class L {
                  interface Task<E extends Exception> { void run() throws E; }
                  static class R implements AutoCloseable { public void close() throws ClassNotFoundException {} }
                  private final Object lock = new Object();
                  private void a() throws InterruptedException {}
                  private void b() throws InterruptedException {}
                  private void c() throws InterruptedException {}
                  private void d() throws InterruptedException {}
                  private void e() throws InterruptedException {}
                  private void f() throws InterruptedException {}
                  private void g() throws ClassNotFoundException {}
                  private void h() throws InterruptedException {}
                  private void i() throws InterruptedException {}
                  void outerCatchIsRemovedInTurn() {
                      try {
                          try {
                              c();
                          } catch (InterruptedException e) {
                              throw new ClassNotFoundException();
                          }
                      } catch (ClassNotFoundException e) {}
                  }
                  void outerCatchOfExceptionStaysValid() {
                      try {
                          try {
                              d();
                          } catch (InterruptedException e) {
                              throw new ClassNotFoundException();
                          }
                      } catch (Exception e) {} finally { System.out.println(); }
                  }
                  Callable<String> lambdaDeclaresItsExceptions() {
                      return () -> {
                          try {
                              e();
                          } catch (InterruptedException x) {
                              throw new ClassNotFoundException();
                          }
                          return "";
                      };
                  }
                  void loopEndsWithoutBreak(int n) {
                      for (int x = 0; x < n; x++) {
                          try {
                              f();
                          } catch (InterruptedException e) {
                              break;
                          }
                      }
                      System.out.println();
                  }
                  void breaksOutOfLoopWithCondition() {
                      while (lock != null) {
                          try {
                              i();
                          } catch (InterruptedException e) {
                              break;
                          }
                      }
                      System.out.println();
                  }
                  void closeStillThrows() {
                      try (R r = new R()) { g(); } catch (ClassNotFoundException e) {}
                  }
                  void callInInnerCatchBlock() {
                      try {
                          try {
                              Thread.sleep(1);
                          } catch (InterruptedException e) {
                              h();
                          }
                      } catch (InterruptedException e) {
                          throw new RuntimeException(e);
                      }
                  }
                  Object anonymousClassInitializer() {
                      try { return new Object() {{ Thread.sleep(1); }}; } catch (InterruptedException e) { return null; }
                  }
                  private void generic(Task<InterruptedException> t) throws InterruptedException { t.run(); }
                  void genericQuietly(Task<InterruptedException> t) {
                      try { t.run(); } catch (InterruptedException e) {}
                  }
                  public void wrap() throws ClassNotFoundException {
                      try {
                          a();
                      } catch (InterruptedException e) {
                          throw new ClassNotFoundException();
                      }
                  }
                  public void rethrow() throws InterruptedException {
                      try {
                          b();
                      } catch (InterruptedException e) {
                          throw e;
                      }
                  }
              }
              """,
            """
              import java.util.concurrent.Callable;

              public class L {
                  interface Task<E extends Exception> { void run() throws E; }
                  static class R implements AutoCloseable { public void close() throws ClassNotFoundException {} }
                  private final Object lock = new Object();
                  private void a() {}
                  private void b() {}
                  private void c() {}
                  private void d() {}
                  private void e() {}
                  private void f() {}
                  private void g() {}
                  private void h() {}
                  private void i() {}
                  void outerCatchIsRemovedInTurn() {
                      c();
                  }
                  void outerCatchOfExceptionStaysValid() {
                      try {
                          d();
                      } catch (Exception e) {} finally { System.out.println(); }
                  }
                  Callable<String> lambdaDeclaresItsExceptions() {
                      return () -> {
                          e();
                          return "";
                      };
                  }
                  void loopEndsWithoutBreak(int n) {
                      for (int x = 0; x < n; x++) {
                          f();
                      }
                      System.out.println();
                  }
                  void breaksOutOfLoopWithCondition() {
                      while (lock != null) {
                          i();
                      }
                      System.out.println();
                  }
                  void closeStillThrows() {
                      try (R r = new R()) { g(); } catch (ClassNotFoundException e) {}
                  }
                  void callInInnerCatchBlock() {
                      try {
                          Thread.sleep(1);
                      } catch (InterruptedException e) {
                          h();
                      }
                  }
                  Object anonymousClassInitializer() {
                      try { return new Object() {{ Thread.sleep(1); }}; } catch (InterruptedException e) { return null; }
                  }
                  private void generic(Task<InterruptedException> t) throws InterruptedException { t.run(); }
                  void genericQuietly(Task<InterruptedException> t) {
                      try { t.run(); } catch (InterruptedException e) {}
                  }
                  public void wrap() throws ClassNotFoundException {
                      a();
                  }
                  public void rethrow() throws InterruptedException {
                      b();
                  }
              }
              """
          ),
          //language=java
          java(
            """
              class LC {
                  void m(L l) {
                      try { l.wrap(); l.rethrow(); } catch (ClassNotFoundException | InterruptedException e) {}
                  }
              }
              """
          )
        );
    }

    @Test
    void removeThrowsFromMethodsCalledInLambdasOrReferenced() {
        rewriteRun(
          //language=java
          java(
            """
              public class SV {
                  interface X { void x() throws Throwable; }
                  static void t(X x) {}
                  public String a() throws InterruptedException { return ""; }
                  private void b(String s) throws InterruptedException {}
                  private void c() throws InterruptedException {}
                  void m() {
                      t(() -> b(null));
                      X x = this::c;
                  }
              }
              """,
            """
              public class SV {
                  interface X { void x() throws Throwable; }
                  static void t(X x) {}
                  public String a() { return ""; }
                  private void b(String s) {}
                  private void c() {}
                  void m() {
                      t(() -> b(null));
                      X x = this::c;
                  }
              }
              """
          ),
          //language=java
          java("class CL { java.util.concurrent.Callable<String> f = new SV()::a; }")
        );
    }

    @Test
    void removeThrowsAsFollowUpVisitorWithoutScan() {
        rewriteRun(
          spec -> spec.recipe(toRecipe(() -> new JavaIsoVisitor<>() {
              @Override
              public J.CompilationUnit visitCompilationUnit(J.CompilationUnit cu, ExecutionContext ctx) {
                  doAfterVisit(new UnnecessaryThrows().getVisitor());
                  return super.visitCompilationUnit(cu, ctx);
              }
          })),
          //language=java
          java(
            """
              public class FU {
                  public void a() throws Exception {}
                  private void b() throws InterruptedException {}
                  void overridableInAnotherFile() throws InterruptedException {}
                  void c() {
                      try {
                          b();
                      } catch (InterruptedException e) {}
                  }
              }
              """,
            """
              public class FU {
                  public void a() {}
                  private void b() {}
                  void overridableInAnotherFile() throws InterruptedException {}
                  void c() {
                      b();
                  }
              }
              """
          )
        );
    }

    @Test
    void doNotChangeCallerWhenAnotherModuleDeclaresTheSameClass() {
        List<SourceFile> sources = inModule("a", "package d; public class A { public static void m() throws Exception {} }");
        sources.addAll(inModule("b",
          "package d; public class A { public static void m() throws Exception { throw new Exception(); } }",
          "package d; class R { void r() throws Exception { A.m(); } }"));
        assertThat(runOn(sources)).isEmpty();
    }

    @Test
    void removeThrowsFromEveryCopyOfTheSameClass() {
        List<SourceFile> sources = new ArrayList<>();
        for (String module : List.of("a", "b")) {
            sources.addAll(inModule(module,
              "package d; public class A { public static void m() throws Exception {} }",
              "package d; class R { void r() throws Exception { A.m(); } }"));
        }
        assertThat(runOn(sources)).hasSize(4)
          .allSatisfy(result -> assertThat(requireNonNull(result.getAfter()).printAll()).doesNotContain("throws"));
    }

    // Each module is parsed apart, as one parser rejects a second class of the same name
    private static List<SourceFile> inModule(String module, String... sources) {
        List<SourceFile> parsed = new ArrayList<>();
        JavaParser.fromJavaVersion().build().parse(sources)
          .forEach(source -> parsed.add(source.withSourcePath(Path.of(module).resolve(source.getSourcePath()))));
        return parsed;
    }

    private static List<Result> runOn(List<SourceFile> sources) {
        return new UnnecessaryThrows().run(new InMemoryLargeSourceSet(sources), new InMemoryExecutionContext())
          .getChangeset().getAllResults();
    }

    @Nested
    class NoChange {
        @Test
        void overriddenOrHiddenElsewhere() {
            rewriteRun(
              //language=java
              java(
                """
                  public class H {
                      public static void a() throws InterruptedException {}
                      static void b() throws InterruptedException {}
                  }
                  class HS extends H {
                      static void b() throws InterruptedException { throw new InterruptedException(); }
                  }
                  """
              ),
              //language=java
              java("public class HO extends H { public static void a() throws InterruptedException { throw new InterruptedException(); } }"),
              //language=java
              java("public interface Res { default void close() throws java.io.IOException {} }"),
              //language=java
              java("class Empty extends java.io.InputStream implements Res { public int read() { return -1; } }")
            );
        }

        @Test
        void inferredThroughLambdaOrMethodReference() {
            rewriteRun(
              //language=java
              java(
                """
                  interface Task<E extends Exception> { void run() throws E; }
                  class T {
                      static <E extends Exception> void x(Task<E> t) throws E { t.run(); }
                      void a() throws InterruptedException {}
                      void b() throws InterruptedException {}
                      void d() throws InterruptedException {}
                      void m() {
                          try { x(this::a); } catch (InterruptedException e) {}
                          try { x(() -> b()); } catch (InterruptedException e) {}
                          try {
                              x(() -> {
                                  try { d(); } catch (InterruptedException e) { throw new ClassNotFoundException(); }
                              });
                          } catch (ClassNotFoundException e) {}
                      }
                  }
                  """
              )
            );
        }

        @Test
        void stubbedToThrow() {
            rewriteRun(
              spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(
                "package org.mockito; import org.mockito.stubbing.*; public class Mockito { public static <T> T mock(Class<T> c) { return null; }" +
                " public static <T> OngoingStubbing<T> when(T t) { return null; } public static Stubber doThrow(Throwable... t) { return null; }" +
                " public static Stubber doReturn(Object o) { return null; } }",
                "package org.mockito.stubbing; public interface OngoingStubbing<T> { OngoingStubbing<T> thenThrow(Throwable... t); OngoingStubbing<T> thenReturn(T t); }",
                "package org.mockito.stubbing; public interface Stubber { <T> T when(T mock); Stubber doReturn(Object o); }",
                "package org.easymock; public class EasyMock { public static <T> IExpectationSetters<T> expect(T t) { return null; }" +
                " public static <T> IExpectationSetters<T> expectLastCall() { return null; } }",
                "package org.easymock; public interface IExpectationSetters<T> { IExpectationSetters<T> andThrow(Throwable t); IExpectationSetters<T> times(int n); }"
              )),
              //language=java
              java(
                """
                  public class Svc {
                      public String a() throws InterruptedException { return ""; }
                      public void b() throws InterruptedException {}
                      public String c() throws InterruptedException { return ""; }
                      public void d() throws InterruptedException {}
                      public String e() throws InterruptedException { return ""; }
                      public void f() throws InterruptedException {}
                  }
                  """
              ),
              //language=java
              java(
                """
                  import org.easymock.EasyMock;

                  import static org.easymock.EasyMock.expect;
                  import static org.mockito.Mockito.*;

                  class SvcTest {
                      void stub() throws Exception {
                          Svc s = mock(Svc.class);
                          when(s.a()).thenThrow(new InterruptedException());
                          doThrow(new InterruptedException()).when(s).b();
                          when(s.c()).thenReturn("").thenThrow(new InterruptedException());
                          doThrow(new InterruptedException()).doReturn("").when(s).d();
                          expect(s.e()).andThrow(new InterruptedException());
                          s.f();
                          EasyMock.expectLastCall().andThrow(new InterruptedException()).times(2);
                          when(s.a()).thenReturn("");
                          doReturn("").when(s).a();
                          String.valueOf(s.c());
                          mock(Svc.class).b();
                      }
                  }
                  """
              )
            );
        }

        @Test
        void catchOfRemovedExceptionMattersOutsideItsTry() {
            rewriteRun(
              //language=java
              java(
                """
                  class M {
                      static class R implements AutoCloseable { public void close() {} }
                      interface Q1 extends AutoCloseable { void close() throws ClassNotFoundException; }
                      interface Q2 extends AutoCloseable { void close(); }
                      interface Both extends Q1, Q2 {}
                      private void a() throws InterruptedException {}
                      private void b() throws InterruptedException {}
                      private void c() throws InterruptedException {}
                      private void d() throws InterruptedException {}
                      private void e() throws ReflectiveOperationException {}
                      private void f() throws InterruptedException {}
                      private void g() throws InterruptedException {}
                      private void h() throws InterruptedException {}
                      private void i() throws InterruptedException {}
                      void wrapIntoCatchOfTryWithResources(R res) {
                          try (R r = res) {
                              try { a(); } catch (InterruptedException e) { throw new ClassNotFoundException(); }
                          } catch (ClassNotFoundException e) {}
                      }
                      void breakIsTheOnlyWayOut() {
                          while (true) { try { b(); } catch (InterruptedException e) { break; } }
                          System.out.println();
                      }
                      void rethrowToOuterCatch() {
                          try {
                              try { c(); } catch (Exception e) { throw e; }
                          } catch (InterruptedException e) {}
                      }
                      void rethrowInParenthesesToOuterCatch() {
                          try {
                              try { d(); } catch (Exception e) { throw (e); }
                          } catch (InterruptedException e) {}
                      }
                      boolean siblingCatchRethrowsPrecisely() {
                          try {
                              try { e(); } catch (ClassNotFoundException x) { return false; } catch (Exception x) { throw x; }
                              return true;
                          } catch (ReflectiveOperationException x) {
                              return false;
                          }
                      }
                      void tryWithResourcesCatches() {
                          try (R r = new R()) { f(); } catch (InterruptedException e) {}
                      }
                      {
                          try { g(); throw new IllegalStateException(); } catch (InterruptedException e) {}
                      }
                      void anotherCatchRethrows() {
                          try {
                              try { h(); } catch (InterruptedException e) { throw e; }
                              try { System.out.println(); } catch (Exception e) { throw e; }
                          } catch (InterruptedException e) {}
                      }
                      void twoInheritedCloseMethods(Both both) {
                          try (Both b = both) { i(); } catch (InterruptedException e) {}
                      }
                  }
                  """
              ),
              //language=java
              java(
                """
                  public class TR implements AutoCloseable {
                      @Override
                      public void close() throws ClassNotFoundException {}
                      void a() {
                          try (TR r = new TR()) {} catch (ClassNotFoundException e) {}
                      }
                  }
                  """
              )
            );
        }

        @Test
        void unresolvedOrHidden() {
            rewriteRun(
              spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok"))
                .typeValidationOptions(TypeValidation.none()),
              //language=java
              java(
                """
                  public class U {
                      public static String a() throws InterruptedException { return ""; }
                      public String b() throws InterruptedException { return ""; }
                      public String c() throws InterruptedException { return ""; }
                  }
                  """
              ),
              //language=java
              java(
                """
                  class UC {
                      Object ref = Unknown::b;
                      void m(Unknown unknown, U u) {
                          try { unknown.a(); } catch (InterruptedException e) {}
                          try { u.c(); } catch (UnknownException e) {}
                      }
                  }
                  """
              ),
              //language=java
              java(
                """
                  import java.io.InputStream;
                  import lombok.Cleanup;
                  import lombok.SneakyThrows;

                  class UL {
                      private void a() throws InterruptedException {}
                      void b(com.missing.Thing t) {
                          try { a(); t.doIt(); } catch (InterruptedException e) {}
                      }
                      void c() throws java.io.IOException {
                          @Cleanup InputStream in = System.in;
                      }
                      @SneakyThrows
                      static void d() { Thread.sleep(1); }
                      static void e() throws InterruptedException { d(); }
                      static void f() {
                          try { e(); } catch (InterruptedException x) {}
                      }
                      static void g() throws InterruptedException { h(); }
                      static void h() throws InterruptedException { g(); }
                  }
                  """
              ),
              //language=java
              java(
                "public class Stub { public static String load() throws InterruptedException { return null; } }",
                spec -> spec.markers(new Generated(Tree.randomId()))
              ),
              //language=java
              java("class App { String read() throws InterruptedException { return Stub.load(); } }")
            );
        }
    }
}
