/*
 * Copyright 2025 the original author or authors.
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
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

@SuppressWarnings({"EqualsBetweenUnconvertibleTypes", "ArrayEquals", "ConstantConditions"})
class SillyEqualsCheckTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new SillyEqualsCheck());
    }

    @DocumentExample
    @Test
    void replaceEqualsNullWithEqualityCheck() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo(String s) {
                      return s.equals(null);
                  }
              }
              """,
            """
              class A {
                  boolean foo(String s) {
                      return s == null;
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceNegatedEqualsNull() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo(String s) {
                      return !s.equals(null);
                  }
              }
              """,
            """
              class A {
                  boolean foo(String s) {
                      return s != null;
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceArrayEqualsWithArraysEquals() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo(String[] a, String[] b) {
                      return a.equals(b);
                  }
              }
              """,
            """
              import java.util.Arrays;

              class A {
                  boolean foo(String[] a, String[] b) {
                      return Arrays.equals(a, b);
                  }
              }
              """
          )
        );
    }

    @Test
    void replacePrimitiveArrayEquals() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo(int[] a, int[] b) {
                      return a.equals(b);
                  }
              }
              """,
            """
              import java.util.Arrays;

              class A {
                  boolean foo(int[] a, int[] b) {
                      return Arrays.equals(a, b);
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceArrayEqualsWithMethodSelect() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo(int[] b) {
                      return getArr().equals(b);
                  }

                  int[] getArr() {
                      return new int[]{1, 2, 3};
                  }
              }
              """,
            """
              import java.util.Arrays;

              class A {
                  boolean foo(int[] b) {
                      return Arrays.equals(getArr(), b);
                  }

                  int[] getArr() {
                      return new int[]{1, 2, 3};
                  }
              }
              """
          )
        );
    }

    @Test
    void detectArrayVsNonArray() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo(String[] arr, String s) {
                      return arr.equals(s);
                  }
              }
              """,
            """
              class A {
                  boolean foo(String[] arr, String s) {
                      return /*~~(An array is never equal to a value that is not an array, so this is always `false`.)~~>*/arr.equals(s);
                  }
              }
              """
          )
        );
    }

    @Test
    void detectUnrelatedTypes() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo(Integer i, String s) {
                      return i.equals(s);
                  }
              }
              """,
            """
              class A {
                  boolean foo(Integer i, String s) {
                      return /*~~(`java.lang.Integer` and `java.lang.String` are unrelated types, so this is always `false`.)~~>*/i.equals(s);
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceMultidimensionalArrayEqualsWithDeepEquals() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo(int[][] a, int[][] b) {
                      return a.equals(b);
                  }
              }
              """,
            """
              import java.util.Arrays;

              class A {
                  boolean foo(int[][] a, int[][] b) {
                      return Arrays.deepEquals(a, b);
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceEqualsNullInIfCondition() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  void foo(String s) {
                      if (s.equals(null)) {
                          System.out.println("null");
                      }
                  }
              }
              """,
            """
              class A {
                  void foo(String s) {
                      if (s == null) {
                          System.out.println("null");
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceEqualsNullWithMethodSelect() {
        rewriteRun(
          //language=java
          java(
            """
              class A {
                  boolean foo() {
                      return getObj().equals(null);
                  }

                  Object getObj() {
                      return new Object();
                  }
              }
              """,
            """
              class A {
                  boolean foo() {
                      return getObj() == null;
                  }

                  Object getObj() {
                      return new Object();
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceEqualsNullOutsideAssertionInTest() {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion().classpath("junit-jupiter-api")),
          //language=java
          java(
            """
              import static org.junit.jupiter.api.Assertions.assertFalse;

              class A {
                  void test(String s) {
                      assertFalse(s.equals(null) ? s.isEmpty() : s.length() > 1);
                      assert s.isEmpty() : s.equals(null);
                  }
              }
              """,
            """
              import static org.junit.jupiter.api.Assertions.assertFalse;

              class A {
                  void test(String s) {
                      assertFalse(s == null ? s.isEmpty() : s.length() > 1);
                      assert s.isEmpty() : s == null;
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceArrayEqualsInAssertion() {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion().classpath("junit-jupiter-api")),
          //language=java
          java(
            """
              import static org.junit.jupiter.api.Assertions.assertTrue;

              class A {
                  void test(int[] a, int[] b) {
                      assertTrue(a.equals(b));
                  }
              }
              """,
            """
              import java.util.Arrays;

              import static org.junit.jupiter.api.Assertions.assertTrue;

              class A {
                  void test(int[] a, int[] b) {
                      assertTrue(Arrays.equals(a, b));
                  }
              }
              """
          )
        );
    }

    @Test
    void detectUnrelatedTypeOfStringGetter() {
        rewriteRun(
          //language=java
          java(
            """
              class Path {
                  String getName() {
                      return "";
                  }

                  boolean foo(Path path) {
                      return path.getName().equals(path);
                  }
              }
              """,
            """
              class Path {
                  String getName() {
                      return "";
                  }

                  boolean foo(Path path) {
                      return /*~~(`java.lang.String` and `Path` are unrelated types, so this is always `false`.)~~>*/path.getName().equals(path);
                  }
              }
              """
          )
        );
    }

    @Test
    void detectCollectionsThatAreNeverEqual() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.*;

              class A {
                  boolean listAndSet(List<String> a, Set<String> b) {
                      return a.equals(b);
                  }

                  boolean mapAndCollection(Map<String, String> a, Collection<String> b) {
                      return a.equals(b);
                  }

                  boolean queues(ArrayDeque<String> a, PriorityQueue<String> b) {
                      return a.equals(b);
                  }

                  boolean queueAndList(ArrayDeque<String> a, ArrayList<String> b) {
                      return a.equals(b);
                  }
              }
              """,
            """
              import java.util.*;

              class A {
                  boolean listAndSet(List<String> a, Set<String> b) {
                      return /*~~(`java.util.List` and `java.util.Set` are unrelated types, so this is always `false`.)~~>*/a.equals(b);
                  }

                  boolean mapAndCollection(Map<String, String> a, Collection<String> b) {
                      return /*~~(`java.util.Map` and `java.util.Collection` are unrelated types, so this is always `false`.)~~>*/a.equals(b);
                  }

                  boolean queues(ArrayDeque<String> a, PriorityQueue<String> b) {
                      return /*~~(`java.util.ArrayDeque` and `java.util.PriorityQueue` are unrelated types, so this is always `false`.)~~>*/a.equals(b);
                  }

                  boolean queueAndList(ArrayDeque<String> a, ArrayList<String> b) {
                      return /*~~(`java.util.ArrayDeque` and `java.util.ArrayList` are unrelated types, so this is always `false`.)~~>*/a.equals(b);
                  }
              }
              """
          )
        );
    }

    @Test
    void detectFinalClassAgainstUnrelatedInterface() {
        rewriteRun(
          //language=java
          java(
            """
              import java.nio.file.Path;

              class A {
                  enum Color { RED }
                  enum Size { SMALL }

                  boolean path(Path path, String s) {
                      return path.equals(s);
                  }

                  boolean enums(Color color, Size size) {
                      return color.equals(size);
                  }
              }
              """,
            """
              import java.nio.file.Path;

              class A {
                  enum Color { RED }
                  enum Size { SMALL }

                  boolean path(Path path, String s) {
                      return /*~~(`java.nio.file.Path` and `java.lang.String` are unrelated types, so this is always `false`.)~~>*/path.equals(s);
                  }

                  boolean enums(Color color, Size size) {
                      return /*~~(`A$Color` and `A$Size` are unrelated types, so this is always `false`.)~~>*/color.equals(size);
                  }
              }
              """
          )
        );
    }

    // Every record has an `equals`, but the generated one only accepts the same record
    @Test
    void recordWithAnEqualsOfItsOwnMayAcceptOtherTypes() {
        rewriteRun(
          //language=java
          java(
            """
              record Dog(String name) {
              }

              record Code(String value) {
                  @Override
                  public boolean equals(Object o) {
                      return o instanceof String s && value.equals(s) || o instanceof Code c && value.equals(c.value);
                  }
              }

              class A {
                  boolean generated(Dog dog, String s) {
                      return dog.equals(s);
                  }

                  boolean declared(Code code, String s) {
                      return code.equals(s);
                  }
              }
              """,
            """
              record Dog(String name) {
              }

              record Code(String value) {
                  @Override
                  public boolean equals(Object o) {
                      return o instanceof String s && value.equals(s) || o instanceof Code c && value.equals(c.value);
                  }
              }

              class A {
                  boolean generated(Dog dog, String s) {
                      return /*~~(`Dog` and `java.lang.String` are unrelated types, so this is always `false`.)~~>*/dog.equals(s);
                  }

                  boolean declared(Code code, String s) {
                      return /*~~(`Code` and `java.lang.String` are unrelated types, so this is probably always `false`.)~~>*/code.equals(s);
                  }
              }
              """
          )
        );
    }

    @Test
    void classWithAnEqualsOfItsOwnMayAcceptOtherTypes() {
        rewriteRun(
          //language=java
          java(
            """
              class CaseInsensitiveName {
                  String name;

                  @Override
                  public boolean equals(Object o) {
                      return o instanceof String && name.equalsIgnoreCase((String) o) ||
                             o instanceof char[] && name.equalsIgnoreCase(new String((char[]) o));
                  }
              }

              class LastName extends CaseInsensitiveName {
              }

              class Address {
              }

              class A {
                  boolean declared(CaseInsensitiveName name, String s) {
                      return name.equals(s);
                  }

                  boolean inherited(LastName name, String s) {
                      return name.equals(s);
                  }

                  boolean argument(LastName name, String s) {
                      return s.equals(name);
                  }

                  boolean array(LastName name, char[] chars) {
                      return name.equals(chars);
                  }

                  <T extends LastName> boolean bound(T name, char[] chars) {
                      return name.equals(chars);
                  }

                  boolean withoutEquals(Address address, String s) {
                      return address.equals(s);
                  }

                  boolean arrayWithoutEquals(Address address, char[] chars) {
                      return address.equals(chars);
                  }
              }
              """,
            """
              class CaseInsensitiveName {
                  String name;

                  @Override
                  public boolean equals(Object o) {
                      return o instanceof String && name.equalsIgnoreCase((String) o) ||
                             o instanceof char[] && name.equalsIgnoreCase(new String((char[]) o));
                  }
              }

              class LastName extends CaseInsensitiveName {
              }

              class Address {
              }

              class A {
                  boolean declared(CaseInsensitiveName name, String s) {
                      return /*~~(`CaseInsensitiveName` and `java.lang.String` are unrelated types, so this is probably always `false`.)~~>*/name.equals(s);
                  }

                  boolean inherited(LastName name, String s) {
                      return /*~~(`LastName` and `java.lang.String` are unrelated types, so this is probably always `false`.)~~>*/name.equals(s);
                  }

                  boolean argument(LastName name, String s) {
                      return /*~~(`java.lang.String` and `LastName` are unrelated types, so this is probably always `false`.)~~>*/s.equals(name);
                  }

                  boolean array(LastName name, char[] chars) {
                      return /*~~(One side is an array and the other is not, so this is probably always `false`.)~~>*/name.equals(chars);
                  }

                  <T extends LastName> boolean bound(T name, char[] chars) {
                      return /*~~(One side is an array and the other is not, so this is probably always `false`.)~~>*/name.equals(chars);
                  }

                  boolean withoutEquals(Address address, String s) {
                      return /*~~(`Address` and `java.lang.String` are unrelated types, so this is always `false`.)~~>*/address.equals(s);
                  }

                  boolean arrayWithoutEquals(Address address, char[] chars) {
                      return /*~~(An array is never equal to a value that is not an array, so this is always `false`.)~~>*/address.equals(chars);
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void unchangedWhenSameType() {
            rewriteRun(
              //language=java
              java(
                """
                  class A {
                      boolean foo(String a, String b) {
                          return a.equals(b);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void unchangedWhenRelatedTypes() {
            rewriteRun(
              //language=java
              java(
                """
                  class A {
                      boolean foo(Object obj, String s) {
                          return s.equals(obj);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void unchangedWhenComparedToObject() {
            rewriteRun(
              //language=java
              java(
                """
                  class A {
                      boolean foo(String s, Object obj) {
                          return s.equals(obj);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void unchangedWhenInterfaceRelated() {
            rewriteRun(
              //language=java
              java(
                """
                  class A implements Comparable<A> {
                      boolean foo(Comparable<?> c) {
                          return this.equals(c);
                      }

                      @Override
                      public int compareTo(A o) {
                          return 0;
                      }
                  }
                  """
              )
            );
        }

        @SuppressWarnings("ResultOfMethodCallIgnored")
        @Test
        void doNotChangeExpressionStatement() {
            rewriteRun(
              //language=java
              java(
                """
                  class A {
                      void foo(Object o) {
                          o.equals(null);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotChangeEqualsNullInAssertion() {
            rewriteRun(
              spec -> spec.parser(JavaParser.fromJavaVersion().classpath("junit-jupiter-api", "assertj-core")),
              //language=java
              java(
                """
                  import static org.assertj.core.api.Assertions.assertThat;
                  import static org.junit.jupiter.api.Assertions.assertEquals;
                  import static org.junit.jupiter.api.Assertions.assertFalse;
                  import static org.junit.jupiter.api.Assertions.assertTrue;

                  class A {
                      void test(Object o) {
                          assertFalse(o.equals(null));
                          assertTrue(!o.equals(null));
                          assertEquals(false, (o.equals(null)));
                          assertThat(o.equals(null)).isFalse();
                          assert !o.equals(null);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotFlagCollectionsThatAreEqualAcrossImplementations() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.util.*;

                  class A {
                      boolean lists(ArrayList<String> a, LinkedList<String> b) {
                          return a.equals(b);
                      }

                      boolean sets(HashSet<String> a, TreeSet<String> b) {
                          return a.equals(b);
                      }

                      boolean maps(HashMap<String, String> a, TreeMap<String, String> b) {
                          return a.equals(b);
                      }

                      boolean entries(AbstractMap.SimpleEntry<String, String> a, AbstractMap.SimpleImmutableEntry<String, String> b) {
                          return a.equals(b);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotFlagTypesThatOneObjectCanHave() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.util.*;

                  class A {
                      boolean interfaces(Runnable a, AutoCloseable b) {
                          return a.equals(b);
                      }

                      boolean linkedListIsBoth(Queue<String> a, List<String> b) {
                          return a.equals(b);
                      }

                      boolean integerIsBoth(Number a, Comparable<Integer> b) {
                          return a.equals(b) || b.equals(a);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotFlagTypesThatShareAnEqualsMethod() {
            rewriteRun(
              //language=java
              java(
                """
                  abstract class Shape {
                      abstract double area();

                      @Override
                      public boolean equals(Object o) {
                          return o instanceof Shape && ((Shape) o).area() == area();
                      }

                      @Override
                      public int hashCode() {
                          return Double.hashCode(area());
                      }
                  }

                  abstract class Circle extends Shape {
                  }

                  abstract class Square extends Shape {
                      boolean foo(Circle circle) {
                          return equals(circle) || this.equals(circle);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotFlagArrayAgainstTypesOfAnArray() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.io.Serializable;
                  import java.util.List;

                  class A<T, U extends Serializable> {
                      boolean superOfInteger(List<? super Integer> list, int[] array) {
                          return list.get(0).equals(array);
                      }

                      boolean foo(Object object, Serializable serializable, Cloneable cloneable, T t, U u, int[] array) {
                          return object.equals(array) || array.equals(object) ||
                                 serializable.equals(array) || array.equals(serializable) ||
                                 cloneable.equals(array) || array.equals(cloneable) ||
                                 t.equals(array) || array.equals(t) ||
                                 u.equals(array) || array.equals(u);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotChangeDifferentTypeArguments() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.util.Collections;
                  import java.util.List;

                  class A {
                      <T> boolean isString(Class<T> type) {
                          return type.equals(String.class);
                      }

                      boolean isNumber(Class<? super Integer> rawType) {
                          return Number.class.equals(rawType);
                      }

                      boolean foo(List<Class<? extends Number>> classes) {
                          return classes.equals(Collections.singletonList(Number.class));
                      }
                  }
                  """
              )
            );
        }
    }
}
