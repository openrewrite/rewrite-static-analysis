/*
 * Copyright 2026 the original author or authors.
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
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.javaVersion;

@SuppressWarnings("ALL")
class UseSequencedCollectionMethodsTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UseSequencedCollectionMethods());
    }

    @DocumentExample
    @Test
    void firstAndLast() {
        rewriteRun(
          spec -> spec.allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.List;

              class T {
                  String[] m(List<String> list) {
                      return new String[] {list.get(0), list.get(list.size() - 1)};
                  }
              }
              """,
            """
              import java.util.List;

              class T {
                  String[] m(List<String> list) {
                      return new String[] {list.getFirst(), list.getLast()};
                  }
              }
              """
          )
        );
    }

    @Test
    void removeAndAdd() {
        rewriteRun(
          spec -> spec.allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.ArrayList;

              class T {
                  private final ArrayList<String> items = new ArrayList<>();

                  String m(String s) {
                      this.items.add(0, s);
                      items.remove(items.size() - 1);
                      return this.items.remove(0);
                  }
              }
              """,
            """
              import java.util.ArrayList;

              class T {
                  private final ArrayList<String> items = new ArrayList<>();

                  String m(String s) {
                      this.items.addFirst(s);
                      items.removeLast();
                      return this.items.removeFirst();
                  }
              }
              """
          )
        );
    }

    @Test
    void doNotChangeBelowJava21() {
        rewriteRun(
          spec -> spec.allSources(s -> s.markers(javaVersion(17))),
          //language=java
          java(
            """
              import java.util.List;

              class T {
                  String m(List<String> list) {
                      return list.get(0);
                  }
              }
              """
          )
        );
    }

    @Test
    void doNotChangeOtherIndexesOrDifferentLists() {
        rewriteRun(
          spec -> spec.allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.List;

              class T {
                  String m(List<String> a, List<String> b, int i) {
                      a.get(1);
                      a.get(i);
                      a.get(b.size() - 1);
                      a.get(a.size() - 2);
                      a.add(1, "x");
                      List.copyOf(a).get(0);
                      return a.get(0).isEmpty() ? null : b.get(a.size());
                  }
              }
              """,
            """
              import java.util.List;

              class T {
                  String m(List<String> a, List<String> b, int i) {
                      a.get(1);
                      a.get(i);
                      a.get(b.size() - 1);
                      a.get(a.size() - 2);
                      a.add(1, "x");
                      List.copyOf(a).get(0);
                      return a.getFirst().isEmpty() ? null : b.get(a.size());
                  }
              }
              """
          )
        );
    }

    @Test
    void doNotChangeNonListReceivers() {
        rewriteRun(
          spec -> spec.allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.Map;

              class T {
                  static class Custom {
                      String get(int i) { return ""; }
                      String remove(int i) { return ""; }
                  }

                  void m(Map<Integer, String> map, Custom custom, String s, int[] arr) {
                      map.get(0);
                      map.remove(0);
                      custom.get(0);
                      custom.remove(custom.hashCode() - 1);
                      s.charAt(0);
                      int x = arr[0];
                  }
              }
              """
          )
        );
    }

    @Test
    void unqualifiedAndThisCallsInsideListSubclass() {
        rewriteRun(
          spec -> spec.allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.ArrayList;

              class T extends ArrayList<String> {
                  String m() {
                      String a = get(0);
                      return a + this.get(0);
                  }
              }
              """,
            """
              import java.util.ArrayList;

              class T extends ArrayList<String> {
                  String m() {
                      String a = get(0);
                      return a + this.getFirst();
                  }
              }
              """
          )
        );
    }

    @Test
    void doNotChangeRemoveObject() {
        rewriteRun(
          spec -> spec.allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.List;

              class T {
                  void m(List<Integer> list) {
                      list.remove(Integer.valueOf(0));
                      list.remove((Object) 0);
                  }
              }
              """
          )
        );
    }

    @Test
    void otherListTypesAndSelects() {
        rewriteRun(
          spec -> spec.allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.LinkedList;
              import java.util.List;
              import java.util.Vector;

              class T {
                  List<String> list() { return null; }

                  void m(LinkedList<String> linked, Vector<String> vector, List<String> immutable) {
                      linked.get(0);
                      vector.get(vector.size() - 1);
                      immutable.get(0);
                      List.of("a").get(0);
                      list().get(0);
                      list().remove(list().size() - 1);
                  }
              }
              """,
            """
              import java.util.LinkedList;
              import java.util.List;
              import java.util.Vector;

              class T {
                  List<String> list() { return null; }

                  void m(LinkedList<String> linked, Vector<String> vector, List<String> immutable) {
                      linked.getFirst();
                      vector.getLast();
                      immutable.getFirst();
                      List.of("a").get(0);
                      list().get(0);
                      list().remove(list().size() - 1);
                  }
              }
              """
          )
        );
    }

    private static final String[] MOCKITO_STUBS = {
      "package org.mockito; public @interface Mock {}",
      "package org.mockito.stubbing; public interface OngoingStubbing<T> { OngoingStubbing<T> thenReturn(T t); }",
      "package org.mockito.stubbing; public interface Stubber { <T> T when(T mock); }",
      "package org.mockito.verification; public interface VerificationMode {}",
      """
        package org.mockito;
        public class BDDMockito {
            public interface BDDMyOngoingStubbing<T> { BDDMyOngoingStubbing<T> willReturn(T t); }
            public interface BDDStubber { <T> T given(T mock); }
            public interface Then<T> { T should(); T should(org.mockito.verification.VerificationMode mode); }
            public static <T> BDDMyOngoingStubbing<T> given(T call) { return null; }
            public static <T> Then<T> then(T mock) { return null; }
            public static BDDStubber willReturn(Object value) { return null; }
        }
        """,
      """
        package org.mockito;
        public class Mockito {
            public static <T> org.mockito.stubbing.OngoingStubbing<T> when(T call) { return null; }
            public static <T> T verify(T mock) { return null; }
            public static <T> T verify(T mock, org.mockito.verification.VerificationMode mode) { return null; }
            public static org.mockito.verification.VerificationMode never() { return null; }
            public static org.mockito.stubbing.Stubber doReturn(Object value) { return null; }
        }
        """
    };

    @Test
    void stubbingInsideWhenIsRewrittenAlongsideProductionCode() {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(MOCKITO_STUBS))
            .allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.List;
              import org.mockito.Mock;
              import static org.mockito.Mockito.when;

              class T {
                  @Mock List<String> list;

                  void stub() {
                      when(list.get(0)).thenReturn("a");
                      when(list.get(list.size() - 1)).thenReturn("b");
                  }
              }
              """,
            """
              import java.util.List;
              import org.mockito.Mock;
              import static org.mockito.Mockito.when;

              class T {
                  @Mock List<String> list;

                  void stub() {
                      when(list.getFirst()).thenReturn("a");
                      when(list.getLast()).thenReturn("b");
                  }
              }
              """
          )
        );
    }

    @Test
    void verifyAndDoReturnChainsAreRewrittenAlongsideStubbing() {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(MOCKITO_STUBS))
            .allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.List;
              import org.mockito.Mock;
              import static org.mockito.Mockito.*;

              class T {
                  @Mock List<String> list;

                  void check() {
                      verify(list).get(0);
                      verify(list, never()).remove(list.size() - 1);
                      doReturn("a").when(list).get(0);
                      verify(list).get(1);
                  }
              }
              """,
            """
              import java.util.List;
              import org.mockito.Mock;
              import static org.mockito.Mockito.*;

              class T {
                  @Mock List<String> list;

                  void check() {
                      verify(list).getFirst();
                      verify(list, never()).removeLast();
                      doReturn("a").when(list).getFirst();
                      verify(list).get(1);
                  }
              }
              """
          )
        );
    }

    @Test
    void bddStyleStubbingAndVerification() {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion().dependsOn(MOCKITO_STUBS))
            .allSources(s -> s.markers(javaVersion(21))),
          //language=java
          java(
            """
              import java.util.List;
              import org.mockito.Mock;
              import static org.mockito.BDDMockito.*;
              import static org.mockito.Mockito.never;

              class T {
                  @Mock List<String> list;

                  void check() {
                      given(list.get(0)).willReturn("a");
                      willReturn("b").given(list).get(list.size() - 1);
                      then(list).should().get(0);
                      then(list).should(never()).remove(0);
                      then(list).should().get(1);
                  }
              }
              """,
            """
              import java.util.List;
              import org.mockito.Mock;
              import static org.mockito.BDDMockito.*;
              import static org.mockito.Mockito.never;

              class T {
                  @Mock List<String> list;

                  void check() {
                      given(list.getFirst()).willReturn("a");
                      willReturn("b").given(list).getLast();
                      then(list).should().getFirst();
                      then(list).should(never()).removeFirst();
                      then(list).should().get(1);
                  }
              }
              """
          )
        );
    }
}
