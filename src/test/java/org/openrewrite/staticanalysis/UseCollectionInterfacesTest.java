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
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.marker.JavaVersion;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.TypeValidation;

import java.util.UUID;

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.javaVersion;
import static org.openrewrite.scala.Assertions.scala;

@SuppressWarnings({"rawtypes", "StatementWithEmptyBody"})
class UseCollectionInterfacesTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new UseCollectionInterfaces());
    }

    @DocumentExample
    @Test
    void rawReturnType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;

                                class Test {
                                    public HashSet method() {
                                        return new HashSet<>();
                                    }
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    public Set method() {
                                        return new HashSet<>();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void parameterizedReturnType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;

                                class Test {
                                    public HashSet<Integer> method() {
                                        return new HashSet<>();
                                    }
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    public Set<Integer> method() {
                                        return new HashSet<>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/223")
    @Test
    void annotatedReturnType() {
        rewriteRun(
                spec -> spec
                        .allSources(s -> s.markers(javaVersion(9)))
                        .parser(JavaParser.fromJavaVersion().classpath("annotations")),
                //language=java
                java(
                        """
                                import java.util.HashSet;
                                import org.jetbrains.annotations.Nullable;

                                class Test {
                                    public @Nullable HashSet<@Nullable Integer> method() {
                                        return new HashSet<>();
                                    }
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                import org.jetbrains.annotations.Nullable;

                                class Test {
                                    public @Nullable Set<@Nullable Integer> method() {
                                        return new HashSet<>();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void preserveParameters() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;

                                class Test {
                                    public HashSet<Integer> method(int primitive, Integer integer) {
                                        return new HashSet<>();
                                    }
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    public Set<Integer> method(int primitive, Integer integer) {
                                        return new HashSet<>();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void rawFieldType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;

                                class Test {
                                    public HashSet values = new HashSet();
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    public Set values = new HashSet();
                                }
                                """
                )
        );
    }

    @Test
    void parameterizedFieldType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;

                                class Test {
                                    public HashSet<Integer> values = new HashSet<>();
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    public Set<Integer> values = new HashSet<>();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/223")
    @Test
    void annotatedFieldType() {
        rewriteRun(
                spec -> spec
                        .allSources(s -> s.markers(javaVersion(9)))
                        .parser(JavaParser.fromJavaVersion().classpath("annotations")),
                //language=java
                java(
                        """
                                import java.util.HashSet;
                                import org.jetbrains.annotations.Nullable;

                                class Test {
                                    public @Nullable HashSet<@Nullable Integer> values = new HashSet<>();
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                import org.jetbrains.annotations.Nullable;

                                class Test {
                                    public @Nullable Set<@Nullable Integer> values = new HashSet<>();
                                }
                                """
                )
        );
    }

    @Test
    void arrayDeque() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayDeque;

                                class Test {
                                    public ArrayDeque values = new ArrayDeque();
                                }
                                """,
                        """
                                import java.util.ArrayDeque;
                                import java.util.Deque;

                                class Test {
                                    public Deque values = new ArrayDeque();
                                }
                                """
                )
        );
    }

    @Test
    void concurrentLinkedDeque() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.ConcurrentLinkedDeque;

                                class Test {
                                    public ConcurrentLinkedDeque values = new ConcurrentLinkedDeque();
                                }
                                """,
                        """
                                import java.util.Deque;
                                import java.util.concurrent.ConcurrentLinkedDeque;

                                class Test {
                                    public Deque values = new ConcurrentLinkedDeque();
                                }
                                """
                )
        );
    }

    @Test
    void abstractList() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.AbstractList;

                                class Test {
                                    public AbstractList values = new ArrayList();
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    public List values = new ArrayList();
                                }
                                """
                )
        );
    }

    @Test
    void abstractSequentialList() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.AbstractSequentialList;
                                import java.util.LinkedList;

                                class Test {
                                    public AbstractSequentialList values = new LinkedList();
                                }
                                """,
                        """
                                import java.util.LinkedList;
                                import java.util.List;

                                class Test {
                                    public List values = new LinkedList();
                                }
                                """
                )
        );
    }

    @Test
    void arrayList() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;

                                class Test {
                                    public ArrayList values = new ArrayList();
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    public List values = new ArrayList();
                                }
                                """
                )
        );
    }

    @Test
    void copyOnWriteArrayList() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.CopyOnWriteArrayList;

                                class Test {
                                    public CopyOnWriteArrayList values = new CopyOnWriteArrayList();
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.concurrent.CopyOnWriteArrayList;

                                class Test {
                                    public List values = new CopyOnWriteArrayList();
                                }
                                """
                )
        );
    }

    @Test
    void abstractMap() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.AbstractMap;
                                import java.util.HashMap;

                                class Test {
                                    public AbstractMap values = new HashMap();
                                }
                                """,
                        """
                                import java.util.HashMap;
                                import java.util.Map;

                                class Test {
                                    public Map values = new HashMap();
                                }
                                """
                )
        );
    }

    @SuppressWarnings("unchecked")
    @Test
    void enumMap() {
        rewriteRun(
                //language=java
                java("public enum A {}"),
                //language=java
                java(
                        """
                                import java.util.EnumMap;

                                class Test {
                                    public EnumMap values = new EnumMap(A.class);
                                }
                                """,
                        """
                                import java.util.EnumMap;
                                import java.util.Map;

                                class Test {
                                    public Map values = new EnumMap(A.class);
                                }
                                """
                )
        );
    }

    @Test
    void hashMap() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashMap;

                                class Test {
                                    public HashMap values = new HashMap();
                                }
                                """,
                        """
                                import java.util.HashMap;
                                import java.util.Map;

                                class Test {
                                    public Map values = new HashMap();
                                }
                                """
                )
        );
    }

    @Test
    void hashtable() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Hashtable;

                                class Test {
                                    public Hashtable values = new Hashtable();
                                }
                                """,
                        """
                                import java.util.Hashtable;
                                import java.util.Map;

                                class Test {
                                    public Map values = new Hashtable();
                                }
                                """
                )
        );
    }

    @Test
    void identityHashMap() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.IdentityHashMap;

                                class Test {
                                    public IdentityHashMap values = new IdentityHashMap();
                                }
                                """,
                        """
                                import java.util.IdentityHashMap;
                                import java.util.Map;

                                class Test {
                                    public Map values = new IdentityHashMap();
                                }
                                """
                )
        );
    }

    @Test
    void linkedHashMap() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.LinkedHashMap;

                                class Test {
                                    public LinkedHashMap values = new LinkedHashMap();
                                }
                                """,
                        """
                                import java.util.LinkedHashMap;
                                import java.util.Map;

                                class Test {
                                    public Map values = new LinkedHashMap();
                                }
                                """
                )
        );
    }

    @Test
    void weakHashMap() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.WeakHashMap;

                                class Test {
                                    public WeakHashMap values = new WeakHashMap();
                                }
                                """,
                        """
                                import java.util.Map;
                                import java.util.WeakHashMap;

                                class Test {
                                    public Map values = new WeakHashMap();
                                }
                                """
                )
        );
    }

    @Test
    void concurrentHashMap() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.ConcurrentHashMap;

                                class Test {
                                    public ConcurrentHashMap values = new ConcurrentHashMap();
                                }
                                """,
                        """
                                import java.util.concurrent.ConcurrentHashMap;
                                import java.util.concurrent.ConcurrentMap;

                                class Test {
                                    public ConcurrentMap values = new ConcurrentHashMap();
                                }
                                """
                )
        );
    }

    @Test
    void concurrentSkipListMap() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.ConcurrentSkipListMap;

                                class Test {
                                    public ConcurrentSkipListMap values = new ConcurrentSkipListMap();
                                }
                                """,
                        """
                                import java.util.concurrent.ConcurrentMap;
                                import java.util.concurrent.ConcurrentSkipListMap;

                                class Test {
                                    public ConcurrentMap values = new ConcurrentSkipListMap();
                                }
                                """
                )
        );
    }

    @Test
    void abstractQueue() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.AbstractQueue;
                                import java.util.PriorityQueue;

                                class Test {
                                    public AbstractQueue values = new PriorityQueue();
                                }
                                """,
                        """
                                import java.util.PriorityQueue;
                                import java.util.Queue;

                                class Test {
                                    public Queue values = new PriorityQueue();
                                }
                                """
                )
        );
    }

    @Test
    void concurrentLinkedQueue() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.ConcurrentLinkedQueue;

                                class Test {
                                    public ConcurrentLinkedQueue values = new ConcurrentLinkedQueue();
                                }
                                """,
                        """
                                import java.util.Queue;
                                import java.util.concurrent.ConcurrentLinkedQueue;

                                class Test {
                                    public Queue values = new ConcurrentLinkedQueue();
                                }
                                """
                )
        );
    }

    @Test
    void abstractSet() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.AbstractSet;
                                import java.util.HashSet;

                                class Test {
                                    public AbstractSet values = new HashSet();
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    public Set values = new HashSet();
                                }
                                """
                )
        );
    }

    @Test
    void hashSet() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;

                                class Test {
                                    public HashSet values = new HashSet();
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    public Set values = new HashSet();
                                }
                                """
                )
        );
    }

    @Test
    void linkedHashSet() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.LinkedHashSet;

                                class Test {
                                    public LinkedHashSet values = new LinkedHashSet();
                                }
                                """,
                        """
                                import java.util.LinkedHashSet;
                                import java.util.Set;

                                class Test {
                                    public Set values = new LinkedHashSet();
                                }
                                """
                )
        );
    }

    @Test
    void copyOnWriteArraySet() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.CopyOnWriteArraySet;

                                class Test {
                                    public CopyOnWriteArraySet values = new CopyOnWriteArraySet();
                                }
                                """,
                        """
                                import java.util.Set;
                                import java.util.concurrent.CopyOnWriteArraySet;

                                class Test {
                                    public Set values = new CopyOnWriteArraySet();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1703")
    @Test
    void privateVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;

                                class Test {
                                    private ArrayList<Integer> values = new ArrayList<>();
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    private List<Integer> values = new ArrayList<>();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1703")
    @Test
    void noModifierOnVariable() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;

                                class Test {
                                    ArrayList<Integer> values = new ArrayList<>();
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    List<Integer> values = new ArrayList<>();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1703")
    @Test
    void privateMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;

                                class Test {
                                    private HashSet<Integer> method() {
                                        return new HashSet<>();
                                    }
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    private Set<Integer> method() {
                                        return new HashSet<>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1703")
    @Test
    void noModifierOnMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;

                                class Test {
                                    HashSet<Integer> method() {
                                        return new HashSet<>();
                                    }
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    Set<Integer> method() {
                                        return new HashSet<>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1771")
    @Test
    void variableWithVar() {
        var javaRuntimeVersion = System.getProperty("java.runtime.version");
        var javaVendor = System.getProperty("java.vm.vendor");
        if (new JavaVersion(UUID.randomUUID(), javaRuntimeVersion, javaVendor, javaRuntimeVersion, javaRuntimeVersion)
                .getMajorVersion() >= 10) {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    class Test {
                                        public void method() {
                                            var list = new ArrayList<>();
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/357")
    @Test
    void danglingGenericReference() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.ConcurrentLinkedQueue;

                                class B {
                                    private final ConcurrentLinkedQueue<String> widgetDataList = null;
                                    public void foo() {
                                      widgetDataList.add("TEST");
                                    }
                                }
                                """,
                        """
                                import java.util.Queue;

                                class B {
                                    private final Queue<String> widgetDataList = null;
                                    public void foo() {
                                      widgetDataList.add("TEST");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/357")
    @Test
    void danglingReference() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.ConcurrentLinkedQueue;

                                class B {
                                    private final ConcurrentLinkedQueue widgetDataList = null;
                                    public void foo() {
                                      widgetDataList.add("TEST");
                                    }
                                }
                                """,
                        """
                                import java.util.Queue;

                                class B {
                                    private final Queue widgetDataList = null;
                                    public void foo() {
                                      widgetDataList.add("TEST");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/357")
    @Test
    void removeImportWhenUsingFieldAccess() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class Test {
                                    private final HashSet<Integer> set = null;
                                    public int method() {
                                        return this.set.size();
                                    }
                                }
                                """,
                        """
                                import java.util.Set;

                                class Test {
                                    private final Set<Integer> set = null;
                                    public int method() {
                                        return this.set.size();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void hashtableWithOnlyMapMethods() {
        rewriteRun(
                java(
                        """
                                import java.util.Hashtable;

                                class A {
                                    Hashtable<String, Integer> useOnlyMapMethods() {
                                        Hashtable<String, Integer> table = new Hashtable<>();
                                        table.put("key", 1);
                                        return table;
                                    }
                                }
                                """,
                        """
                                import java.util.Hashtable;
                                import java.util.Map;

                                class A {
                                    Map<String, Integer> useOnlyMapMethods() {
                                        Map<String, Integer> table = new Hashtable<>();
                                        table.put("key", 1);
                                        return table;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void vectorWithOnlyListMethods() {
        rewriteRun(
                java(
                        """
                                import java.util.Vector;

                                class A {
                                    Vector getData() {
                                        Vector<String> vector = new Vector<>();
                                        vector.add("item");
                                        return vector;
                                    }
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.Vector;

                                class A {
                                    List getData() {
                                        List<String> vector = new Vector<>();
                                        vector.add("item");
                                        return vector;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void usesVectorElementsMethod() {
        rewriteRun(
                java(
                        """
                                import java.util.Enumeration;
                                import java.util.Vector;

                                class A {
                                    Enumeration<String> usesVectorElements() {
                                        Vector<String> vector = new Vector<>();
                                        return vector.elements();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/713")
    @Test
    void annotatedReturnTypeRawArrayList() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().classpath("jspecify")),
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import org.jspecify.annotations.Nullable;

                                class Test {
                                    public @Nullable ArrayList transform() {
                                        ArrayList res = new ArrayList();
                                        return res;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                import org.jspecify.annotations.Nullable;

                                class Test {
                                    public @Nullable List transform() {
                                        List res = new ArrayList();
                                        return res;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/713")
    @Test
    void annotatedFieldTypeRawArrayList() {
        rewriteRun(
                spec -> spec.parser(JavaParser.fromJavaVersion().classpath("jspecify")),
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import org.jspecify.annotations.Nullable;

                                class Test {
                                    public @Nullable ArrayList values = new ArrayList();
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                import org.jspecify.annotations.Nullable;

                                class Test {
                                    public @Nullable List values = new ArrayList();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/716")
    @Test
    void fullyQualifiedRawType() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    public java.util.HashSet method() {
                                        return new java.util.HashSet<>();
                                    }
                                }
                                """,
                        """
                                import java.util.Set;

                                class Test {
                                    public Set method() {
                                        return new java.util.HashSet<>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/716")
    @Test
    void fullyQualifiedParameterizedType() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    public java.util.HashSet<String> method() {
                                        return new java.util.HashSet<>();
                                    }
                                }
                                """,
                        """
                                import java.util.Set;

                                class Test {
                                    public Set<String> method() {
                                        return new java.util.HashSet<>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/716")
    @Test
    void fullyQualifiedFieldType() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    public java.util.HashSet values = new java.util.HashSet();
                                }
                                """,
                        """
                                import java.util.Set;

                                class Test {
                                    public Set values = new java.util.HashSet();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
    @Test
    void linkedListToList() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.LinkedList;

                                class Test {
                                    public LinkedList<String> method() {
                                        return new LinkedList<>();
                                    }
                                }
                                """,
                        """
                                import java.util.LinkedList;
                                import java.util.List;

                                class Test {
                                    public List<String> method() {
                                        return new LinkedList<>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
    @Test
    void stackToList() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.Stack;

                                class Test {
                                    public Stack<Integer> values = new Stack<>();
                                }
                                """,
                        """
                                import java.util.List;
                                import java.util.Stack;

                                class Test {
                                    public List<Integer> values = new Stack<>();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
    @Test
    void treeMapToMap() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.TreeMap;

                                class Test {
                                    private TreeMap<String, Integer> createMap() {
                                        return new TreeMap<>();
                                    }
                                }
                                """,
                        """
                                import java.util.Map;
                                import java.util.TreeMap;

                                class Test {
                                    private Map<String, Integer> createMap() {
                                        return new TreeMap<>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
    @Test
    void treeSetToSet() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.TreeSet;

                                class Test {
                                    TreeSet<String> items = new TreeSet<>();
                                }
                                """,
                        """
                                import java.util.Set;
                                import java.util.TreeSet;

                                class Test {
                                    Set<String> items = new TreeSet<>();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
    @Test
    void priorityQueueToQueue() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.PriorityQueue;

                                class Test {
                                    public PriorityQueue<String> getQueue() {
                                        return new PriorityQueue<>();
                                    }
                                }
                                """,
                        """
                                import java.util.PriorityQueue;
                                import java.util.Queue;

                                class Test {
                                    public Queue<String> getQueue() {
                                        return new PriorityQueue<>();
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
    @Test
    void linkedListMethodInvocation() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.LinkedList;

                                class Test {
                                    public LinkedList<String> list = new LinkedList<>();

                                    public void useListMethod() {
                                        list.add("item");
                                    }
                                }
                                """,
                        """
                                import java.util.LinkedList;
                                import java.util.List;

                                class Test {
                                    public List<String> list = new LinkedList<>();

                                    public void useListMethod() {
                                        list.add("item");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void keepSortedTypeRequiredByMethodArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashMap;
                                import java.util.List;
                                import java.util.Map;
                                import java.util.SortedMap;
                                import java.util.TreeMap;

                                class Test {
                                    public static String header(String query) {
                                        TreeMap<String, List<String>> queryParams = extractQueryParams(query);
                                        HashMap<String, String> oauthParams = new HashMap<>();
                                        oauthParams.put("oauth_version", "1.0");
                                        return toParamString(queryParams, oauthParams);
                                    }

                                    static TreeMap<String, List<String>> extractQueryParams(String query) {
                                        return new TreeMap<>();
                                    }

                                    static String toParamString(SortedMap<String, List<String>> queryParams, Map<String, String> oauthParams) {
                                        return queryParams.toString() + oauthParams;
                                    }
                                }
                                """,
                        """
                                import java.util.HashMap;
                                import java.util.List;
                                import java.util.Map;
                                import java.util.SortedMap;
                                import java.util.TreeMap;

                                class Test {
                                    public static String header(String query) {
                                        TreeMap<String, List<String>> queryParams = extractQueryParams(query);
                                        Map<String, String> oauthParams = new HashMap<>();
                                        oauthParams.put("oauth_version", "1.0");
                                        return toParamString(queryParams, oauthParams);
                                    }

                                    static TreeMap<String, List<String>> extractQueryParams(String query) {
                                        return new TreeMap<>();
                                    }

                                    static String toParamString(SortedMap<String, List<String>> queryParams, Map<String, String> oauthParams) {
                                        return queryParams.toString() + oauthParams;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void widenValueReturnedFromWidenedMethod() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashMap;

                                class Test {
                                    private HashMap<String, Integer> build() {
                                        HashMap<String, Integer> counts = new HashMap<>();
                                        counts.put("a", 1);
                                        return counts;
                                    }

                                    int size() {
                                        HashMap<String, Integer> built = build();
                                        return built.size();
                                    }
                                }
                                """,
                        """
                                import java.util.HashMap;
                                import java.util.Map;

                                class Test {
                                    private Map<String, Integer> build() {
                                        Map<String, Integer> counts = new HashMap<>();
                                        counts.put("a", 1);
                                        return counts;
                                    }

                                    int size() {
                                        Map<String, Integer> built = build();
                                        return built.size();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void widenValueInObjectArray() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;

                                class Test {
                                    Object[] args() {
                                        ArrayList<Object> args = new ArrayList<>();
                                        args.add("a");
                                        return new Object[]{"b", args};
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    Object[] args() {
                                        List<Object> args = new ArrayList<>();
                                        args.add("a");
                                        return new Object[]{"b", args};
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void overridesKeepParameterTypesAndWidenReturnTypeTogether() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.HashSet;

                                interface Source {
                                    ArrayList<String> names();

                                    void accept(HashSet<String> seen);
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.List;

                                interface Source {
                                    List<String> names();

                                    void accept(HashSet<String> seen);
                                }
                                """
                ),
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.HashSet;

                                class FileSource implements Source {
                                    @Override
                                    public ArrayList<String> names() {
                                        return new ArrayList<>();
                                    }

                                    @Override
                                    public void accept(HashSet<String> seen) {
                                        seen.add("a");
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.HashSet;
                                import java.util.List;

                                class FileSource implements Source {
                                    @Override
                                    public List<String> names() {
                                        return new ArrayList<>();
                                    }

                                    @Override
                                    public void accept(HashSet<String> seen) {
                                        seen.add("a");
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void widenVariableUsedAsLockIterableTernaryOperandAndMethodReference() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    List<String> m(boolean flag, List<String> other) {
                                        ArrayList<String> list = new ArrayList<>();
                                        synchronized (list) {
                                            for (String s : list) {
                                            }
                                        }
                                        other.forEach(list::add);
                                        list.forEach(System.out::println);
                                        return flag ? list : other;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    List<String> m(boolean flag, List<String> other) {
                                        List<String> list = new ArrayList<>();
                                        synchronized (list) {
                                            for (String s : list) {
                                            }
                                        }
                                        other.forEach(list::add);
                                        list.forEach(System.out::println);
                                        return flag ? list : other;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void widenFieldNamedLikePackageSegment() {
        rewriteRun(
                //language=java
                java(
                        """
                                package com.acme.orders;

                                import java.util.ArrayList;

                                /**
                                 * See {@link com.acme.orders} and {@link java.util.concurrent.locks}.
                                 */
                                class Test {
                                    private final ArrayList<String> orders = new ArrayList<>();
                                    private final java.util.ArrayList<String> util = new java.util.ArrayList<>();
                                }
                                """,
                        """
                                package com.acme.orders;

                                import java.util.ArrayList;
                                import java.util.List;

                                /**
                                 * See {@link com.acme.orders} and {@link java.util.concurrent.locks}.
                                 */
                                class Test {
                                    private final List<String> orders = new ArrayList<>();
                                    private final List<String> util = new java.util.ArrayList<>();
                                }
                                """
                )
        );
    }

    @Test
    void widenReceiverWhenResultAcceptsInterfaceReturnType() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.concurrent.ConcurrentHashMap;

                                class Test {
                                    int m() {
                                        ConcurrentHashMap<String, String> map = new ConcurrentHashMap<>();
                                        for (String key : map.keySet()) {
                                        }
                                        return map.keySet().size();
                                    }
                                }
                                """,
                        """
                                import java.util.concurrent.ConcurrentHashMap;
                                import java.util.concurrent.ConcurrentMap;

                                class Test {
                                    int m() {
                                        ConcurrentMap<String, String> map = new ConcurrentHashMap<>();
                                        for (String key : map.keySet()) {
                                        }
                                        return map.keySet().size();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void widenToInterfaceAlreadyNamedDespiteStarImports() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.awt.*;
                                import java.util.*;

                                class NamesFrame extends Frame {
                                    private Map<String, String> labels = new HashMap<>();
                                    private HashMap<String, String> names = new HashMap<>();
                                    private ArrayList<String> order = new ArrayList<>();
                                }
                                """,
                        """
                                import java.awt.*;
                                import java.util.*;

                                class NamesFrame extends Frame {
                                    private Map<String, String> labels = new HashMap<>();
                                    private Map<String, String> names = new HashMap<>();
                                    private ArrayList<String> order = new ArrayList<>();
                                }
                                """
                )
        );
    }

    @Test
    void widenVariableAssignedInSwitchCase() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;

                                class Test {
                                    int m(int n) {
                                        ArrayList<String> names;
                                        switch (n) {
                                            case 1:
                                                names = new ArrayList<>();
                                                break;
                                            default:
                                                names = null;
                                        }
                                        return names.size();
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    int m(int n) {
                                        List<String> names;
                                        switch (n) {
                                            case 1:
                                                names = new ArrayList<>();
                                                break;
                                            default:
                                                names = null;
                                        }
                                        return names.size();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void widenReturnTypeLinkedFromJavadoc() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;

                                class Test {
                                    private ArrayList<String> items = new ArrayList<>();

                                    /** Same as {@link #getItems()} but sorted. See {@link Test#getItems} and {@link #items}. */
                                    void sorted() {
                                    }

                                    public ArrayList<String> getItems() {
                                        return items;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    private List<String> items = new ArrayList<>();

                                    /** Same as {@link #getItems()} but sorted. See {@link Test#getItems} and {@link #items}. */
                                    void sorted() {
                                    }

                                    public List<String> getItems() {
                                        return items;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void widenReturnTypeDespiteUnrelatedMethodOfSameNameInSupertype() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;

                                class Base {
                                    String find(long id) {
                                        return "";
                                    }
                                }

                                class Repo extends Base {
                                    ArrayList<String> find(String name) {
                                        return new ArrayList<>();
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Base {
                                    String find(long id) {
                                        return "";
                                    }
                                }

                                class Repo extends Base {
                                    List<String> find(String name) {
                                        return new ArrayList<>();
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void noTargetInUse() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Collections;
                                    import java.util.Set;

                                    class Test {
                                        Set<Integer> method() {
                                            return Collections.emptySet();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void returnIsAlreadyInterface() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashSet;
                                    import java.util.Set;

                                    class Test {
                                        public Set<Integer> method() {
                                            return new HashSet<>();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void fieldIsAlreadyInterface() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashSet;
                                    import java.util.Set;

                                    class Test {
                                        public Set<Integer> values = new HashSet<>();
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/179")
        @Test
        void enumSetHasDifferentGenericTypeThanSet() {
            rewriteRun(
                    //language=java
                    java("public enum A {}"),
                    //language=java
                    java(
                            """
                                    import java.util.EnumSet;

                                    class Test {
                                        public EnumSet values = EnumSet.allOf(A.class);
                                        void iterate() {
                                            for (Enum<?> e : values) {
                                                // the for loop wouldn't compile anymore if the EnumSet declaration were changed
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/671")
        @Test
        void explicitImplementationClassInApi() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.List;

                                    class Test {
                                        List<Integer> m() {
                                            ArrayList<Integer> result = new ArrayList<>();
                                            m2(result);
                                            return result;
                                        }

                                        void m2(ArrayList<Integer> l) {
                                            l.ensureCapacity(1);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void groovyDefVariable() {
            rewriteRun(
                    groovy(
                            //language=groovy
                            """
                                    library('other-library')
                                    def myMap = [
                                        myEntry: [[ key: value ]]
                                    ]
                                    runPipeline(myMap: myMap)
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/592")
        @Test
        void anonymousInstanceInvocation() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashSet;
                                    import java.util.Set;

                                    class Test {
                                        public int method(Set<Integer> input) {
                                            return new HashSet<>(input).size();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/688")
        @Test
        void hashtableMethodNotOnInterface() {
            rewriteRun(
                    java(
                            """
                                    import java.util.Enumeration;
                                    import java.util.Hashtable;

                                    class A {
                                        Enumeration<Integer> usesMethodNotOnInterface() {
                                            Hashtable<Integer,Object> table = new Hashtable<>();
                                            return table.keys();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
        @Test
        void doNotChangeLinkedListWhenUsingDequeMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.LinkedList;

                                    class Test {
                                        public LinkedList<String> list = new LinkedList<>();

                                        void useDequeMethod() {
                                            list.addFirst("first");
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
        @Test
        void doNotChangeStackWhenUsingStackMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Stack;

                                    class Test {
                                        Stack<String> createStack() {
                                            Stack<String> stack = new Stack<>();
                                            stack.push("item");
                                            return stack;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
        @Test
        void doNotChangeTreeMapWhenUsingNavigableMapMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.TreeMap;

                                    class Test {
                                        TreeMap<String, Integer> map = new TreeMap<>();

                                        String getFirstKey() {
                                            return map.firstKey();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
        @Test
        void doNotChangeTreeSetWhenUsingNavigableSetMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.TreeSet;

                                    class Test {
                                        public TreeSet<String> set = new TreeSet<>();

                                        public String first() {
                                            return set.first();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
        @Test
        void stackEmptyMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Stack;

                                    class Test {
                                        public Stack<String> stack = new Stack<>();

                                        boolean isEmpty() {
                                            return stack.empty();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
        @Test
        void treeMapCeilingEntry() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.TreeMap;
                                    import java.util.Map;

                                    class Test {
                                        TreeMap<Integer, String> map = new TreeMap<>();

                                        Map.Entry<Integer, String> getCeiling(Integer key) {
                                            return map.ceilingEntry(key);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/710")
        @Test
        void treeSetDescendingIterator() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.TreeSet;
                                    import java.util.Iterator;

                                    class Test {
                                        public TreeSet<String> set = new TreeSet<>();

                                        Iterator<String> getDescending() {
                                            return set.descendingIterator();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeTypeRequiredByConstructorArgument() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import javax.naming.Context;
                                    import javax.naming.InitialContext;
                                    import javax.naming.NamingException;
                                    import java.util.Hashtable;

                                    class Test {
                                        private Hashtable<String, String> env = new Hashtable<>();

                                        public Test(Hashtable<String, String> env) {
                                            this.env = env;
                                        }

                                        Context connect() throws NamingException {
                                            env.put(Context.SECURITY_PRINCIPAL, "user");
                                            return new InitialContext(env);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeTypeAddedToCollectionOfConcreteType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashMap;
                                    import java.util.List;
                                    import java.util.concurrent.ConcurrentHashMap;

                                    class Test {
                                        void statuses(List<HashMap<String, String>> statuses) {
                                            HashMap<String, String> status = new HashMap<>();
                                            status.put("state", "ok");
                                            statuses.add(status);
                                        }

                                        void strategies(java.util.Map<String, ConcurrentHashMap<String, Integer>> bySymbol) {
                                            ConcurrentHashMap<String, Integer> strategies = bySymbol.get("a");
                                            if (strategies == null) {
                                                strategies = new ConcurrentHashMap<>();
                                            }
                                            bySymbol.put("a", strategies);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeValueReturnedFromMethodThatMustKeepItsType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    class Test {
                                        protected ArrayList<String> names() {
                                            ArrayList<String> names = new ArrayList<>();
                                            names.add("a");
                                            return names;
                                        }

                                        Object copy() {
                                            ArrayList<String> names = new ArrayList<>();
                                            return names.clone();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeReturnTypeRequiredInAnotherFile() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.EnumMap;
                                    import java.util.concurrent.TimeUnit;

                                    public class Risk {
                                        public EnumMap<TimeUnit, String> createStops() {
                                            return new EnumMap<>(TimeUnit.class);
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.EnumMap;
                                    import java.util.concurrent.TimeUnit;

                                    class Position {
                                        private final Object copy;

                                        Position(EnumMap<TimeUnit, String> stops) {
                                            copy = stops.clone();
                                        }

                                        static Position create(Risk risk) {
                                            return new Position(risk.createStops());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeReturnTypeOfOverrideWhenOverriddenMethodKeepsIt() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashMap;

                                    class Base {
                                        protected HashMap<String, String> values() {
                                            return new HashMap<>();
                                        }
                                    }

                                    class Sub extends Base {
                                        @Override
                                        public HashMap<String, String> values() {
                                            return new HashMap<>();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeReturnTypeBoundToTypeVariableOfOverriddenMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.concurrent.Callable;

                                    class Loader implements Callable<ArrayList<String>> {
                                        @Override
                                        public ArrayList<String> call() {
                                            return new ArrayList<>();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeTypeReadThroughGeneratedAccessor() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok")),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.HashMap;
                                    import lombok.Getter;

                                    class Holder {
                                        @Getter
                                        private HashMap<String, String> values = new HashMap<>();

                                        record Items(ArrayList<String> items) {
                                        }

                                        static void use(Holder holder, Items items) {
                                            keep(holder.getValues(), items.items());
                                        }

                                        static void keep(HashMap<String, String> values, ArrayList<String> items) {
                                            values.clone();
                                            items.clone();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeLinkedListUsedAsQueue() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.LinkedList;

                                    class Test {
                                        String next() {
                                            LinkedList<String> queue = new LinkedList<>();
                                            queue.add("a");
                                            return queue.remove();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeParameterTypesOfAbstractMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashMap;

                                    class Test {
                                        interface RowHandler {
                                            void handle(HashMap<String, Object> row);
                                        }

                                        static void legacy(HashMap<String, Object> row) {
                                            row.clone();
                                        }

                                        RowHandler handler = row -> legacy(row);
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeVariablesSharingTypeWhenOneNeedsIt() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    class Test {
                                        void m() {
                                            ArrayList<String> a = new ArrayList<>(), b = new ArrayList<>();
                                            b.trimToSize();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeReceiverOfMethodReferenceTheInterfaceLacks() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.LinkedList;
                                    import java.util.function.Supplier;

                                    class Test {
                                        Supplier<String> next() {
                                            LinkedList<String> queue = new LinkedList<>();
                                            return queue::remove;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeScalaSource() {
            rewriteRun(
                    //language=scala
                    scala(
                            """
                                    import java.util

                                    class A {
                                      private var logs: util.ArrayList[String] = _
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeValuePassedToGenericMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashMap;
                                    import java.util.Optional;

                                    class Test {
                                        Optional<?> m() {
                                            HashMap<String, String> values = new HashMap<>();
                                            return Optional.of(values);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeVarargsParameter() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    class Test {
                                        Object m(ArrayList<String>... lists) {
                                            ArrayList<String> first = lists[0];
                                            return first.clone();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeArrayDeclaredWithDimensionsAfterName() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    class Test {
                                        Object m() {
                                            ArrayList<String> lists[] = new ArrayList[1];
                                            ArrayList<String> first = lists[0];
                                            return first.clone();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeExplicitlyTypedLambdaParameter() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.function.Consumer;

                                    class Test {
                                        Consumer<ArrayList<String>> c = (ArrayList<String> l) -> l.size();
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeParametersOfOverloadsThatWouldClash() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.LinkedList;
                                    import java.util.List;

                                    class Test {
                                        void m(ArrayList<String> a) {
                                        }

                                        void m(List<String> a) {
                                        }

                                        Test(ArrayList<String> a) {
                                        }

                                        Test(LinkedList<String> a) {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeParameterOfOverloadThatWouldBecomeAmbiguous() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.Deque;
                                    import java.util.LinkedList;

                                    class Test {
                                        void m(ArrayList<String> a) {
                                        }

                                        void m(Deque<String> d) {
                                        }

                                        void call(LinkedList<String> l) {
                                            m(l);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeParameterOfOverloadInSupertype() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Deque;

                                    class Base {
                                        void m(Deque<String> d) {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.LinkedList;

                                    class Test extends Base {
                                        void m(ArrayList<String> a) {
                                        }

                                        void call(LinkedList<String> l) {
                                            m(l);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeParameterOfVarargsOverloadOfAnotherArity() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Deque;
                                    import java.util.LinkedList;

                                    class Test {
                                        void m(LinkedList<String> a, String... rest) {
                                        }

                                        void m(Deque<String> d, Object first, String... rest) {
                                        }

                                        void call(LinkedList<String> l) {
                                            m(l, "x");
                                        }

                                        Test(LinkedList<String> a, String... rest) {
                                        }

                                        Test(Deque<String> d, Object first, String... rest) {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeParametersOfOverloadsJoinedByStaticImports() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package p;

                                    import java.util.LinkedList;

                                    public class A {
                                        public static void m(LinkedList<String> a) {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    package p;

                                    import java.util.Deque;

                                    public class B {
                                        public static void m(Deque<String> d) {
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    package p;

                                    import java.util.LinkedList;

                                    import static p.A.m;
                                    import static p.B.m;

                                    class Test {
                                        void call(LinkedList<String> l) {
                                            m(l);
                                            l.addFirst("a");
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMembersUsedThroughStaticImportOfSubtype() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package a;

                                    import java.util.ArrayList;

                                    public class Base {
                                        public static ArrayList<String> NAMES = new ArrayList<>();

                                        public static ArrayList<String> make(String name) {
                                            return new ArrayList<>();
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    package a;

                                    public class Derived extends Base {
                                        public static int make(int n) {
                                            return n;
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import static a.Derived.NAMES;
                                    import static a.Derived.make;

                                    class Test {
                                        void m() {
                                            make("a").trimToSize();
                                            NAMES.trimToSize();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeStaticMethodHiddenByGenericMethodOfSubtype() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    package a;

                                    import java.util.ArrayList;

                                    public class Base {
                                        public static ArrayList<String> copy(ArrayList<String> source) {
                                            return new ArrayList<>(source);
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    package a;

                                    public class Derived extends Base {
                                        public static <T> T copy(T one) {
                                            return one;
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    import static a.Derived.copy;

                                    class Test {
                                        void m(ArrayList<String> source) {
                                            copy(source).trimToSize();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeMembersUsedThroughReceiverOfUnresolvedType() {
            rewriteRun(
                    spec -> spec.typeValidationOptions(TypeValidation.none()),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.HashMap;

                                    public class Store {
                                        public HashMap<String, String> index = new HashMap<>();

                                        public ArrayList<String> load(String... names) {
                                            return new ArrayList<>();
                                        }

                                        public ArrayList<String> all() {
                                            return new ArrayList<>();
                                        }
                                    }
                                    """
                    ),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.function.Supplier;

                                    class Test {
                                        void m(Missing context) {
                                            context.store().load("a", "b").trimToSize();
                                            context.store().index.clone();
                                            Supplier<ArrayList<String>> all = context.store()::all;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeFieldWithFullyQualifiedLombokAnnotation() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok")),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    @lombok.Getter
                                    class Test {
                                        private ArrayList<String> items = new ArrayList<>();
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeFieldPassedToConstructorByLombok() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok")),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    import lombok.With;

                                    class Test {
                                        @With
                                        private final String theme;
                                        private final ArrayList<String> plugins;

                                        Test(String theme) {
                                            this(theme, new ArrayList<>());
                                        }

                                        Test(String theme, ArrayList<String> plugins) {
                                            this.theme = theme;
                                            this.plugins = plugins;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeFieldWithLombokSetterOrWith() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok")),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    import lombok.AllArgsConstructor;
                                    import lombok.Setter;
                                    import lombok.With;

                                    interface HasItems {
                                        void setItems(ArrayList<String> items);

                                        HasItems withNames(ArrayList<String> names);
                                    }

                                    @AllArgsConstructor
                                    class Test implements HasItems {
                                        @Setter
                                        private ArrayList<String> items;

                                        @With
                                        private ArrayList<String> names;
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeReceiverOfMethodReferenceNeedingImplementationReturnType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.NavigableSet;
                                    import java.util.concurrent.ConcurrentSkipListMap;
                                    import java.util.function.Supplier;

                                    class Test {
                                        Supplier<NavigableSet<String>> m() {
                                            ConcurrentSkipListMap<String, String> map = new ConcurrentSkipListMap<>();
                                            return map::keySet;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeReceiverWhenResultNeedsImplementationReturnType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.NavigableSet;
                                    import java.util.concurrent.ConcurrentSkipListMap;

                                    class Test {
                                        NavigableSet<String> m() {
                                            ConcurrentSkipListMap<String, String> map = new ConcurrentSkipListMap<>();
                                            return map.keySet();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeOverrideOfUnresolvedSupertype() {
            rewriteRun(
                    spec -> spec.typeValidationOptions(TypeValidation.none()),
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    class Test extends Missing {
                                        @Override
                                        public ArrayList<String> names() {
                                            return new ArrayList<>();
                                        }

                                        @Override
                                        public void accept(ArrayList<String> l) {
                                            l.size();
                                        }

                                        public ArrayList<String> items() {
                                            return new ArrayList<>();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeParameterOfOverrideWithGenericSignature() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.HashMap;
                                    import java.util.List;

                                    interface Exporter<T> {
                                        void export(List<T> rows, HashMap<String, Object> options);
                                    }

                                    class CsvExporter implements Exporter<String> {
                                        public void export(List<String> rows, HashMap<String, Object> options) {
                                            options.put("rows", rows.size());
                                        }
                                    }

                                    interface Handler<T> {
                                        void handle(T x);
                                    }

                                    abstract class Base<T> implements Handler<T> {
                                    }

                                    class ListHandler extends Base<ArrayList<String>> {
                                        public void handle(ArrayList<String> x) {
                                            x.size();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeParameterOfInheritedImplementation() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    interface Store {
                                        void save(ArrayList<String> rows);
                                    }

                                    class BaseStore {
                                        public void save(ArrayList<String> rows) {
                                            rows.size();
                                        }
                                    }

                                    class FileStore extends BaseStore implements Store {
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeVariableWhoseAssignmentIsAnArgument() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.Map;

                                    class Test {
                                        void add(Map<String, ArrayList<String>> byKey, String key, String value) {
                                            ArrayList<String> values = byKey.get(key);
                                            if (values == null) {
                                                byKey.put(key, values = new ArrayList<>());
                                            }
                                            values.add(value);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeWhenStarImportsMakeInterfaceNameAmbiguous() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.awt.*;
                                    import java.util.*;

                                    class NamesFrame extends Frame {
                                        private ArrayList<String> names = new ArrayList<>();

                                        void addName(String n) {
                                            names.add(n);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeExplicitRecordAccessorOrCanonicalConstructor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;

                                    record Batch(ArrayList<String> ids) {
                                        Batch(ArrayList<String> ids) {
                                            this.ids = new ArrayList<>(ids);
                                        }

                                        public ArrayList<String> ids() {
                                            return new ArrayList<>(ids);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeLombokVal() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("lombok")),
                    //language=java
                    java(
                            """
                                    import lombok.val;
                                    import java.util.ArrayList;

                                    class Test {
                                        int total() {
                                            val names = new ArrayList<String>();
                                            names.add("a");
                                            return names.size();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotWidenToInterfaceOnlyNamedFullyQualifiedUnderStarImports() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.awt.*;
                                    import java.util.*;

                                    class NamesFrame extends Frame {
                                        private java.util.List<String> labels = new ArrayList<>();
                                        private ArrayList<String> order = new ArrayList<>();
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotChangeTypePatternInSwitch() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.Collection;
                                    import java.util.LinkedList;

                                    class Test {
                                        String describe(Collection<String> c) {
                                            return switch (c) {
                                                case ArrayList<String> a -> "array " + a.size();
                                                case LinkedList<String> l -> "linked " + l.size();
                                                default -> "other";
                                            };
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
