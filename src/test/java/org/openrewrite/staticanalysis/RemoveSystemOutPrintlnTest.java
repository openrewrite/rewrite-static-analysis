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
import org.openrewrite.DocumentExample;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

class RemoveSystemOutPrintlnTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveSystemOutPrintln());
    }

    @DocumentExample
    @Test
    void removePrintln() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.PrintStream;

              class Test {
                  void printOut() {
                      System.out.println("Hello, world!");
                  }
                  void printErr() {
                      System.err.println("Hello, world!");
                  }
                  void printStream(PrintStream printStream) {
                      printStream.println("Hello, world!");
                  }
              }
              """,
            """
              import java.io.PrintStream;

              class Test {
                  void printOut() {
                  }
                  void printErr() {
                  }
                  void printStream(PrintStream printStream) {
                      printStream.println("Hello, world!");
                  }
              }
              """
          )
        );
    }

    @Test
    void lambda() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.function.Consumer;

              class Test {
                  void test() {
                      Consumer<String> c = s -> System.out.println(s);
                  }
              }
              """,
            """
              import java.util.function.Consumer;

              class Test {
                  void test() {
                      Consumer<String> c = s -> {};
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceSoleBodyStatementWithEmptyBlock() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.List;

              class A {
                  void m(boolean d, String x, List<String> xs, int n) {
                      if (d) System.out.println(x); else log(x);
                      if (d) log(x); else System.err.println(x);
                      for (String s : xs) System.out.println(s);
                      while (d)
                          System.out.println(x);
                      switch (n) {
                          case 1 -> System.out.println(x);
                          default -> log(x);
                      }
                  }
                  void log(String s) {}
              }
              """,
            """
              import java.util.List;

              class A {
                  void m(boolean d, String x, List<String> xs, int n) {
                      if (d) {} else log(x);
                      if (d) log(x); else {}
                      for (String s : xs) {}
                      while (d) {}
                      switch (n) {
                          case 1 -> {}
                          default -> log(x);
                      }
                  }
                  void log(String s) {}
              }
              """
          )
        );
    }

    @Test
    void removeWhenArgumentOnlyProducesTheValue() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  int count;
                  void m(String s, Object o, int[] xs, boolean b, StringBuilder sb) {
                      System.out.println();
                      System.out.println("s = " + s + ", count = " + this.count + ", " + (b ? xs[0] : -count));
                      System.out.println(o.toString() + sb.toString());
                      System.out.println(String.format("%s has %d", s.trim(), s.length()));
                      System.err.println(String.valueOf(o) + Integer.toHexString(count));
                      System.out.println(o);
                  }
              }
              """,
            """
              class A {
                  int count;
                  void m(String s, Object o, int[] xs, boolean b, StringBuilder sb) {
                  }
              }
              """
          )
        );
    }

    @Test
    void removeOnlyWhenArgumentHasNoSideEffect() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.Iterator;
              import java.util.function.Supplier;

              class A {
                  int count;
                  public static void main(String[] args) {
                      System.out.println(run(args));
                      System.out.println("done");
                  }
                  void m(Iterator<String> it, StringBuilder sb, String s, String[] args) {
                      System.out.println("next: " + it.next());
                      System.out.println(count++);
                      System.out.println(--count);
                      System.out.println(args[count++]);
                      System.out.println(count = 1);
                      System.out.println(count += 1);
                      System.out.println(new A());
                      System.out.println(sb.append(s).toString());
                      System.out.println(String.valueOf(it.next()));
                      System.err.println(s.concat(it.next()));
                      System.out.println(s.transform(sb::append));
                      System.out.println(-count);
                      Supplier<String> supplier = () -> {
                          System.out.println(s);
                          return s;
                      };
                  }
                  static int run(String[] args) {
                      return args.length;
                  }
              }
              """,
            """
              import java.util.Iterator;
              import java.util.function.Supplier;

              class A {
                  int count;
                  public static void main(String[] args) {
                      System.out.println(run(args));
                  }
                  void m(Iterator<String> it, StringBuilder sb, String s, String[] args) {
                      System.out.println("next: " + it.next());
                      count++;
                      --count;
                      count++;
                      count = 1;
                      count += 1;
                      System.out.println(new A());
                      System.out.println(sb.append(s).toString());
                      System.out.println(String.valueOf(it.next()));
                      System.err.println(s.concat(it.next()));
                      System.out.println(s.transform(sb::append));
                      Supplier<String> supplier = () -> {
                          return s;
                      };
                  }
                  static int run(String[] args) {
                      return args.length;
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceSoleBodyOnlyWhenArgumentHasNoSideEffect() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.Iterator;
              import java.util.function.Consumer;

              class A {
                  void m(boolean d, Iterator<String> it) {
                      if (d) System.out.println(it.next()); else System.out.println(d);
                      while (it.hasNext())
                          System.out.println(it.next());
                      Consumer<Iterator<String>> next = i -> System.out.println(i.next());
                      Consumer<Iterator<String>> print = i -> System.out.println(i);
                  }
              }
              """,
            """
              import java.util.Iterator;
              import java.util.function.Consumer;

              class A {
                  void m(boolean d, Iterator<String> it) {
                      if (d) System.out.println(it.next()); else {}
                      while (it.hasNext())
                          System.out.println(it.next());
                      Consumer<Iterator<String>> next = i -> System.out.println(i.next());
                      Consumer<Iterator<String>> print = i -> {};
                  }
              }
              """
          )
        );
    }

    @Test
    void leaveIncrementsAndAssignmentsBehind() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.List;

              class A {
                  int id;
                  int count;
                  String getData() { return "data"; }
                  void m(A event, List<String> batch, int a, int b, int[] xs) {
                      System.out.println(id++ + ": date: " + event.getData());
                      System.out.println("n=" + (count += batch.size()));
                      System.out.println(++a + " " + b--);
                      // Progress
                      System.err.println(a++ + " of " + (b = batch.size()));
                      System.err.println("last: " + (xs[a++] = b--) + batch.get(count++));
                      System.out.println(a + b);
                  }
              }
              """,
            """
              import java.util.List;

              class A {
                  int id;
                  int count;
                  String getData() { return "data"; }
                  void m(A event, List<String> batch, int a, int b, int[] xs) {
                      id++;
                      count += batch.size();
                      ++a;
                      b--;
                      // Progress
                      a++;
                      b = batch.size();
                      xs[a++] = b--;
                      count++;
                  }
              }
              """
          )
        );
    }

    @Test
    void leaveBehindOnlyWhenNothingElseHasSideEffect() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.Iterator;

              class A {
                  int count;
                  void m(Iterator<String> it, String s) {
                      System.out.println(count++ + ": " + it.next());
                      System.out.println(new A() + " " + (count += 1));
                      System.out.println(count++ + ": " + (s = it.next()));
                      System.out.println(count++ + ": " + s);
                  }
              }
              """,
            """
              import java.util.Iterator;

              class A {
                  int count;
                  void m(Iterator<String> it, String s) {
                      System.out.println(count++ + ": " + it.next());
                      System.out.println(new A() + " " + (count += 1));
                      count++;
                      s = it.next();
                      count++;
                  }
              }
              """
          )
        );
    }

    @Test
    void leaveBehindOnlyWhenEvaluatedExactlyOnce() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.function.IntSupplier;

              class A {
                  int count;
                  void m(boolean b, int n) {
                      System.out.println(b ? count++ : n);
                      System.out.println(b && count++ > n);
                      System.out.println(b || (count = n) > 0);
                      System.out.println(String.valueOf((IntSupplier) () -> count++));
                      System.out.println(count++ > n ? "more" : "less");
                      System.out.println(count++ > n && b);
                      System.out.println((count = n) > 0 || b);
                  }
              }
              """,
            """
              import java.util.function.IntSupplier;

              class A {
                  int count;
                  void m(boolean b, int n) {
                      System.out.println(b ? count++ : n);
                      System.out.println(b && count++ > n);
                      System.out.println(b || (count = n) > 0);
                      System.out.println(String.valueOf((IntSupplier) () -> count++));
                      count++;
                      count++;
                      count = n;
                  }
              }
              """
          )
        );
    }

    @Test
    void leaveBehindInSoleBodyOnlyWhenOneStatementResults() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  int a;
                  int b;
                  void m(boolean d, int n) {
                      if (d) System.out.println(a++ + " " + b++);
                      if (d) System.out.println(a++ + " " + b); else System.out.println(b = a);
                      while (a < n)
                          System.out.println(a++);
                      Runnable print = () -> System.out.println(a++);
                      Runnable block = () -> {
                          System.out.println(a++ + " " + b++);
                      };
                      switch (n) {
                          case 1:
                              System.out.println(a++ + " " + b++);
                              break;
                          default:
                              System.out.println(a++);
                      }
                      switch (n) {
                          case 2 -> System.out.println(a++ + " " + b++);
                          default -> System.out.println(a++);
                      }
                  }
              }
              """,
            """
              class A {
                  int a;
                  int b;
                  void m(boolean d, int n) {
                      if (d) System.out.println(a++ + " " + b++);
                      if (d) a++; else b = a;
                      while (a < n)
                          a++;
                      Runnable print = () -> System.out.println(a++);
                      Runnable block = () -> {
                          a++;
                          b++;
                      };
                      switch (n) {
                          case 1:
                              a++;
                              b++;
                              break;
                          default:
                              a++;
                      }
                      switch (n) {
                          case 2 -> System.out.println(a++ + " " + b++);
                          default -> a++;
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void leaveBehindOnlyInJava() {
        rewriteRun(
          //language=kotlin
          kotlin(
            """
              class A {
                  var count = 0
                  fun m(s: String) {
                      System.out.println(count++)
                      System.out.println(s)
                  }
              }
              """,
            """
              class A {
                  var count = 0
                  fun m(s: String) {
                      System.out.println(count++)
                  }
              }
              """
          )
        );
    }

    @Test
    void removeWhenArgumentCallsAccessors() {
        rewriteRun(
          //language=java
          java(
            """
              import java.io.File;
              import java.util.Arrays;
              import java.util.List;
              import java.util.Map;
              import java.util.Objects;
              import java.util.concurrent.atomic.AtomicInteger;
              import java.util.regex.Matcher;

              class A {
                  enum Color { RED }
                  String getName() { return "a"; }
                  boolean isActive() { return true; }
                  String getOrder() { return "o"; }
                  void m(Exception e, File file, List<String> list, Map<String, A> map, AtomicInteger counter, Matcher matcher, Color color, int[] xs) {
                      System.out.println("Exception -> " + e.getMessage() + e.getCause().getLocalizedMessage());
                      System.out.println(file.getAbsolutePath() + getName() + this.isActive() + getOrder());
                      System.out.println(System.currentTimeMillis() + ": " + System.nanoTime() + Thread.currentThread().getName());
                      System.out.println(list.size() + list.get(0).length() + " " + list.isEmpty() + list.contains("a"));
                      System.out.println(map.get(list.get(0)).getName() + map.containsKey("a"));
                      System.out.println(counter.get() + matcher.group(1) + matcher.group());
                      System.out.println(color.name() + color.ordinal() + color.hashCode() + color.getClass().getSimpleName());
                      System.err.println(Objects.toString(e) + Arrays.toString(xs) + Arrays.asList(file, color));
                      System.err.println(Objects.requireNonNull(e) + Arrays.toString(xs.clone()));
                  }
              }
              """,
            """
              import java.io.File;
              import java.util.Arrays;
              import java.util.List;
              import java.util.Map;
              import java.util.Objects;
              import java.util.concurrent.atomic.AtomicInteger;
              import java.util.regex.Matcher;

              class A {
                  enum Color { RED }
                  String getName() { return "a"; }
                  boolean isActive() { return true; }
                  String getOrder() { return "o"; }
                  void m(Exception e, File file, List<String> list, Map<String, A> map, AtomicInteger counter, Matcher matcher, Color color, int[] xs) {
                      System.err.println(Objects.requireNonNull(e) + Arrays.toString(xs.clone()));
                  }
              }
              """
          )
        );
    }

    @Test
    void removeOnlyWhenAccessorHasNoSideEffect() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.Iterator;
              import java.util.List;
              import java.util.Map;
              import java.util.concurrent.atomic.AtomicInteger;

              class A {
                  int id;
                  int getNextId() { return ++id; }
                  int getNext() { return ++id; }
                  A getOrCreate() { return this; }
                  String getName() { return "a"; }
                  String getName(boolean load) { return "a"; }
                  String get() { return "a"; }
                  A create() { return new A(); }
                  void m(AtomicInteger counter, Iterator<A> it, List<String> list, Map<String, String> map) {
                      System.out.println(counter.getAndIncrement());
                      System.out.println(getNextId());
                      System.out.println(getNext());
                      System.out.println(getOrCreate());
                      System.out.println(create().getName());
                      System.out.println(new A().getName());
                      System.out.println(it.next().getName());
                      System.out.println(getName(true));
                      System.out.println(get());
                      System.out.println(list.get(id++));
                      System.out.println(map.get(it.next().getName()));
                      System.out.println(list.remove(0));
                      System.out.println(map.put("a", "b"));
                      System.out.println(getName());
                  }
              }
              """,
            """
              import java.util.Iterator;
              import java.util.List;
              import java.util.Map;
              import java.util.concurrent.atomic.AtomicInteger;

              class A {
                  int id;
                  int getNextId() { return ++id; }
                  int getNext() { return ++id; }
                  A getOrCreate() { return this; }
                  String getName() { return "a"; }
                  String getName(boolean load) { return "a"; }
                  String get() { return "a"; }
                  A create() { return new A(); }
                  void m(AtomicInteger counter, Iterator<A> it, List<String> list, Map<String, String> map) {
                      System.out.println(counter.getAndIncrement());
                      System.out.println(getNextId());
                      System.out.println(getNext());
                      System.out.println(getOrCreate());
                      System.out.println(create().getName());
                      System.out.println(new A().getName());
                      System.out.println(it.next().getName());
                      System.out.println(getName(true));
                      System.out.println(get());
                      id++;
                      System.out.println(map.get(it.next().getName()));
                      System.out.println(list.remove(0));
                      System.out.println(map.put("a", "b"));
                  }
              }
              """
          )
        );
    }

    @Test
    void removeWhenArgumentCallsConversionsAndKnownMethods() {
        rewriteRun(
          //language=java
          java(
            """
              package com.fasterxml.jackson.databind;

              public class ObjectWriter {
                  public String writeValueAsString(Object value) { return ""; }
              }
              """
          ),
          //language=java
          java(
            """
              package com.fasterxml.jackson.databind;

              public class ObjectMapper {
                  public String writeValueAsString(Object value) { return ""; }
                  public ObjectWriter writerWithDefaultPrettyPrinter() { return new ObjectWriter(); }
                  public ObjectWriter writer() { return new ObjectWriter(); }
              }
              """
          ),
          //language=java
          java(
            """
              package com.google.gson;

              public class Gson {
                  public String toJson(Object value) { return ""; }
              }
              """
          ),
          //language=java
          java(
            """
              import com.fasterxml.jackson.databind.ObjectMapper;
              import com.google.gson.Gson;

              import java.io.File;
              import java.math.BigDecimal;
              import java.time.Instant;
              import java.time.LocalDate;
              import java.util.Arrays;
              import java.util.Collections;
              import java.util.List;
              import java.util.Map;
              import java.util.Objects;
              import java.util.Optional;
              import java.util.Queue;

              class A {
                  String toJson() { return "{}"; }
                  String asString() { return "a"; }
                  String toJson(boolean pretty) { return "{}"; }
                  A copy() { return new A(); }
                  void m(ObjectMapper om, Gson gson, Object o, List<String> list, Map<String, String> map, Optional<String> opt,
                         Queue<String> queue, File file, BigDecimal n, Object[] xs) {
                      System.out.println(toJson() + this.asString() + list.toArray() + n.toBigInteger());
                      System.out.println(om.writeValueAsString(o) + om.writerWithDefaultPrettyPrinter().writeValueAsString(o) + gson.toJson(o));
                      System.out.println(o.equals(this) + " " + Objects.equals(o, this) + Objects.hash(o, list) + Objects.hashCode(o));
                      System.out.println(Math.max(1, list.size()) + Math.random() + n.intValue() + n.doubleValue());
                      System.out.println(System.getProperty("user.dir") + System.getenv("HOME") + System.lineSeparator() + System.identityHashCode(o));
                      System.out.println("" + map.keySet() + map.values() + map.entrySet() + map.getOrDefault("a", "b") + map.containsValue("b"));
                      System.out.println(list.indexOf("a") + Collections.emptyList().size() + Arrays.deepToString(xs));
                      System.out.println(opt.orElse("a") + opt.isPresent() + opt.get() + queue.peek() + file.exists());
                      System.out.println(Instant.now() + " " + LocalDate.now());
                      System.out.println(toJson(true));
                      System.out.println(copy().toJson());
                      System.out.println(om.writer().writeValueAsString(o));
                      System.out.println(queue.poll() + opt.orElseGet(() -> "a"));
                      System.out.println(file.delete() + map.remove("a"));
                  }
                  Object keepImports(Object[] xs) {
                      return Arrays.asList(Collections.emptyList(), Objects.requireNonNull(xs), Instant.MAX, LocalDate.MAX);
                  }
              }
              """,
            """
              import com.fasterxml.jackson.databind.ObjectMapper;
              import com.google.gson.Gson;

              import java.io.File;
              import java.math.BigDecimal;
              import java.time.Instant;
              import java.time.LocalDate;
              import java.util.Arrays;
              import java.util.Collections;
              import java.util.List;
              import java.util.Map;
              import java.util.Objects;
              import java.util.Optional;
              import java.util.Queue;

              class A {
                  String toJson() { return "{}"; }
                  String asString() { return "a"; }
                  String toJson(boolean pretty) { return "{}"; }
                  A copy() { return new A(); }
                  void m(ObjectMapper om, Gson gson, Object o, List<String> list, Map<String, String> map, Optional<String> opt,
                         Queue<String> queue, File file, BigDecimal n, Object[] xs) {
                      System.out.println(toJson(true));
                      System.out.println(copy().toJson());
                      System.out.println(om.writer().writeValueAsString(o));
                      System.out.println(queue.poll() + opt.orElseGet(() -> "a"));
                      System.out.println(file.delete() + map.remove("a"));
                  }
                  Object keepImports(Object[] xs) {
                      return Arrays.asList(Collections.emptyList(), Objects.requireNonNull(xs), Instant.MAX, LocalDate.MAX);
                  }
              }
              """
          )
        );
    }

    @Test
    void removeOnlyWhenAccessorIsNotKnownForItsSideEffect() {
        rewriteRun(
          //language=java
          java(
            """
              import java.net.HttpURLConnection;
              import java.net.URL;
              import java.nio.ByteBuffer;
              import java.util.function.IntSupplier;

              class A {
                  void m(HttpURLConnection connection, URL url, ByteBuffer buffer, IntSupplier supplier) throws Exception {
                      System.out.println(connection.getResponseCode());
                      System.out.println(url.getContent());
                      System.out.println(buffer.getInt());
                      System.out.println(supplier.getAsInt());
                      System.out.println(url.getHost() + buffer.isDirect());
                  }
              }
              """,
            """
              import java.net.HttpURLConnection;
              import java.net.URL;
              import java.nio.ByteBuffer;
              import java.util.function.IntSupplier;

              class A {
                  void m(HttpURLConnection connection, URL url, ByteBuffer buffer, IntSupplier supplier) throws Exception {
                      System.out.println(connection.getResponseCode());
                      System.out.println(url.getContent());
                      System.out.println(buffer.getInt());
                      System.out.println(supplier.getAsInt());
                  }
              }
              """
          )
        );
    }

    @Test
    void removeOnlyWhenCalledMethodIsResolved() {
        rewriteRun(
          spec -> spec.typeValidationOptions(TypeValidation.builder().identifiers(false).methodInvocations(false).build()),
          //language=java
          java(
            """
              class A {
                  String getName() { return "a"; }
                  void m() {
                      System.out.println("name: " + Missing.getName());
                      System.out.println("name: " + getName());
                  }
              }
              """,
            """
              class A {
                  String getName() { return "a"; }
                  void m() {
                      System.out.println("name: " + Missing.getName());
                  }
              }
              """
          )
        );
    }
}
