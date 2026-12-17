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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.DocumentExample;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.scala.Assertions.scala;

class NoToStringOnStringTypeTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new NoToStringOnStringType());
    }

    @Test
    void retainCallsThatWouldCreateConstantConcatenations() {
        rewriteRun(
          java(
            """
              class A {
                  String left() { return "x".toString() + "y"; }
                  String right() { return "y" + "x".toString(); }
                  String grouped() { return (("x".toString())) + "y"; }
                  String conditional() { return (true ? "x".toString() : "x") + "y"; }
              }
              """
          )
        );
    }

    @Test
    void retainCallsThatWouldCreateConstantVariables() {
        rewriteRun(
          java(
            """
              class A {
                  final String field = "x".toString();
                  String fieldConcat() { return field + "y"; }
                  String local() {
                      final String value = "x".toString();
                      return value + "y";
                  }
              }
              """
          )
        );
    }

    @Test
    void retainCallsInPotentiallyConstantLoopConditions() {
        rewriteRun(
          java(
            """
              class A {
                  int method() {
                      while ("x".toString() == "x") {}
                      return 1;
                  }
              }
              """
          )
        );
    }

    @Test
    void retainPotentiallyNullReceiver() {
        rewriteRun(
          java(
            """
              class A {
                  String caught(String value) {
                      try {
                          return value.toString();
                      } catch (NullPointerException e) {
                          return "caught";
                      }
                  }
                  String reference(String value) { return value.toString(); }
                  String call() { return nullable().toString(); }
                  String nullable() { return null; }
              }
              """
          )
        );
    }

    @Test
    void retainCallsWhenBothConcatOperandsCanLoseTheirConversion() {
        rewriteRun(
          java(
            """
              class A {
                  String method() { return "x".toString() + "y".toString(); }
              }
              """
          )
        );
    }

    @Test
    void removeCallsInContextsWithPreservedNullAndIdentityBehavior() {
        rewriteRun(
          java(
            """
              class A {
                  String literal() { return "x".toString(); }
                  String concat(String prefix) { return (prefix + "x").toString(); }
                  String allocated() { return new String("x").toString(); }
              }
              """,
            """
              class A {
                  String literal() { return "x"; }
                  String concat(String prefix) { return (prefix + "x"); }
                  String allocated() { return new String("x"); }
              }
              """
          )
        );
    }

    @Test
    void retainValueOfWhenAnObjectReturnsNullFromToString() {
        rewriteRun(
          java(
            """
              class A {
                  String test(Object value) {
                      try {
                          return String.valueOf(value).toString();
                      } catch (NullPointerException failure) {
                          return "caught";
                      }
                  }
              }
              """
          )
        );
    }

    @DocumentExample
    @SuppressWarnings("StringOperationCanBeSimplified")
    @Test
    void toStringOnString() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  static String method() {
                      return "hello".toString();
                  }
              }
              """,
            """
              class Test {
                  static String method() {
                      return "hello";
                  }
              }
              """
          )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"@BeforeTemplate", "public @BeforeTemplate",
      "public @com.google.errorprone.refaster.annotation.BeforeTemplate"})
    void preserveRefasterPattern(String annotation) {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(
            """
              package com.google.errorprone.refaster.annotation;
              @java.lang.annotation.Target(java.lang.annotation.ElementType.METHOD)
              public @interface BeforeTemplate {}
              """
          )),
          java(
            """
              import com.google.errorprone.refaster.annotation.BeforeTemplate;

              class Test {
                  %s
                  String before(String string) {
                      return string.toString();
                  }

                  String helper() {
                      return "helper".toString();
                  }
              }
              """.formatted(annotation),
            """
              import com.google.errorprone.refaster.annotation.BeforeTemplate;

              class Test {
                  %s
                  String before(String string) {
                      return string.toString();
                  }

                  String helper() {
                      return "helper";
                  }
              }
              """.formatted(annotation)
          )
        );
    }

    @Test
    void doNotChangeOnObject() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  static String method(Object obj) {
                      return obj.toString();
                  }
              }
              """
          )
        );
    }

    @SuppressWarnings("StringOperationCanBeSimplified")
    @Test
    void toStringOnStringVariable() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  static String method(String str) {
                      return str.toString();
                  }
              }
              """
          )
        );
    }

    @SuppressWarnings("StringOperationCanBeSimplified")
    @Test
    void toStringOnMethodInvocation() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  static void method1() {
                      String str = method2().toString();
                  }

                  static String method2() {
                      return "";
                  }
              }
              """,
            """
              class Test {
                  static void method1() {
                      String str = method2();
                  }

                  static String method2() {
                      return "";
                  }
              }
              """
          )
        );
    }

    @SuppressWarnings({"StringOperationCanBeSimplified", "ResultOfMethodCallIgnored", "RedundantStringConstructorCall"})
    @Test
    void toStringAsStatement() {
        rewriteRun(
          //language=java
          java(
            """
              class Test {
                  static void method(String str) {
                      str.toString().toString().toString();
                      str.trim().toString();
                      new String(str).toString();
                  }
              }
              """,
            """
              class Test {
                  static void method(String str) {
                      str.toString();
                      str.trim();
                      new String(str);
                  }
              }
              """
          )
        );
    }

    @SuppressWarnings({"StringOperationCanBeSimplified", "ResultOfMethodCallIgnored"})
    @Test
    void toStringAsLambdaBody() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.function.UnaryOperator;

              class Test {
                  static void method(String str) {
                      Runnable r = () -> str.toString();
                      UnaryOperator<String> u = s -> s.toString();
                  }
              }
              """
          )
        );
    }

    @Test
    void scalaToStringOnString() {
        rewriteRun(
          //language=scala
          scala(
            """
              class A {
                def foo(s: String): String = s.toString()
              }
              """
          )
        );
    }
}
