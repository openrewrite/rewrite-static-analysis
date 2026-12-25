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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings({
        "ConstantConditions", "StatementWithEmptyBody", "NewObjectEquality", "StringEquality",
        "EqualsWhichDoesntCheckParameterClass"
})
class ReferentialEqualityToObjectEqualsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new ReferentialEqualityToObjectEquals());
    }

    @DocumentExample
    @Test
    void bothSidesOverrideEquals() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    void doSomething() {
                                        A a1 = new A();
                                        A a2 = new A();
                                        if (a1 == a2) {}
                                    }
                                    class A {
                                        @Override
                                        public boolean equals(Object anObject) {return true;}
                                    }
                                }
                                """,
                        """
                                class T {
                                    void doSomething() {
                                        A a1 = new A();
                                        A a2 = new A();
                                        if (a1.equals(a2)) {}
                                    }
                                    class A {
                                        @Override
                                        public boolean equals(Object anObject) {return true;}
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void notEquals() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    void doSomething() {
                                        A a1 = new A();
                                        A a2 = new A();
                                        if (a1 != a2) {}
                                    }
                                    class A {
                                        @Override
                                        public boolean equals(Object anObject) {return true;}
                                    }
                                }
                                """,
                        """
                                class T {
                                    void doSomething() {
                                        A a1 = new A();
                                        A a2 = new A();
                                        if (!a1.equals(a2)) {}
                                    }
                                    class A {
                                        @Override
                                        public boolean equals(Object anObject) {return true;}
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void comparedWithConstantOfAnotherClass() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.math.BigDecimal;

                                class T {
                                    boolean isZero(BigDecimal amount) {
                                        return amount == BigDecimal.ZERO;
                                    }
                                }
                                """,
                        """
                                import java.math.BigDecimal;

                                class T {
                                    boolean isZero(BigDecimal amount) {
                                        return amount.equals(BigDecimal.ZERO);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void valueComparedWithConstant() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.math.BigDecimal;
                                import java.time.LocalDate;
                                import java.util.Arrays;
                                import java.util.List;
                                import java.util.UUID;

                                class T {
                                    private static final String NAME = "name";
                                    private static final BigDecimal LIMIT = new BigDecimal("100");
                                    private static final LocalDate EPOCH = LocalDate.of(1970, 1, 1);
                                    private static final UUID NIL = new UUID(0, 0);
                                    private static final List<String> HEADER = Arrays.asList("id", "name");

                                    boolean matches(String s, BigDecimal amount, LocalDate date, UUID id, List<String> header) {
                                        return s == NAME || amount == LIMIT || EPOCH != date || id == NIL || header == HEADER;
                                    }
                                }
                                """,
                        """
                                import java.math.BigDecimal;
                                import java.time.LocalDate;
                                import java.util.Arrays;
                                import java.util.List;
                                import java.util.UUID;

                                class T {
                                    private static final String NAME = "name";
                                    private static final BigDecimal LIMIT = new BigDecimal("100");
                                    private static final LocalDate EPOCH = LocalDate.of(1970, 1, 1);
                                    private static final UUID NIL = new UUID(0, 0);
                                    private static final List<String> HEADER = Arrays.asList("id", "name");

                                    boolean matches(String s, BigDecimal amount, LocalDate date, UUID id, List<String> header) {
                                        return s.equals(NAME) || amount.equals(LIMIT) || !EPOCH.equals(date) || id.equals(NIL) || header.equals(HEADER);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void assertionOfSameInstance() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    void test(String out, String to) {
                                        assertTrue(out == to);
                                        assertFalse(out != to);
                                        assert out == to;
                                    }
                                    static void assertFalse(boolean condition) {}
                                    static void assertTrue(boolean condition) {}
                                }
                                """,
                        """
                                class T {
                                    void test(String out, String to) {
                                        assertTrue(out.equals(to));
                                        assertFalse(!out.equals(to));
                                        assert out.equals(to);
                                    }
                                    static void assertFalse(boolean condition) {}
                                    static void assertTrue(boolean condition) {}
                                }
                                """
                )
        );
    }

    @Test
    void notEqualsKeepsSpaceAfterOperator() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    boolean differ(int offset, String a, String b) {
                                        return offset != 0 && a != b;
                                    }
                                }
                                """,
                        """
                                class T {
                                    boolean differ(int offset, String a, String b) {
                                        return offset != 0 && !a.equals(b);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void parenthesizesCastOrConcatenationOnTheLeft() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    boolean same(Object o, String a, String b) {
                                        return (String) o == a || a + b == o.toString() || (String) o != a;
                                    }
                                }
                                """,
                        """
                                class T {
                                    boolean same(Object o, String a, String b) {
                                        return ((String) o).equals(a) || (a + b).equals(o.toString()) || !((String) o).equals(a);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void methodNamedLikeAnAssertionThatReturnsAValue() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    boolean check(String a, String b) {
                                        return assertTrue(a != b);
                                    }
                                    boolean assertTrue(boolean condition) {
                                        return condition;
                                    }
                                }
                                """,
                        """
                                class T {
                                    boolean check(String a, String b) {
                                        return assertTrue(!a.equals(b));
                                    }
                                    boolean assertTrue(boolean condition) {
                                        return condition;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void parenthesizesSwitchExpressionOnTheLeft() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    boolean same(int k, String a, String b) {
                                        return switch (k) { default -> a; } == b;
                                    }
                                }
                                """,
                        """
                                class T {
                                    boolean same(int k, String a, String b) {
                                        return (switch (k) { default -> a; }).equals(b);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void assertionOfDifferentValues() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    void test(String first, String second) {
                                        assertFalse(first == second);
                                    }
                                    static void assertFalse(boolean condition) {}
                                }
                                """,
                        """
                                class T {
                                    void test(String first, String second) {
                                        assertFalse(first.equals(second));
                                    }
                                    static void assertFalse(boolean condition) {}
                                }
                                """
                )
        );
    }

    @Test
    void comparedWithConstantFilledLater() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class T {
                                    static final Set<String> ALL = new HashSet<>();
                                    static {
                                        ALL.add("read");
                                    }

                                    boolean hasAll(Set<String> granted) {
                                        return granted == ALL;
                                    }
                                }
                                """,
                        """
                                import java.util.HashSet;
                                import java.util.Set;

                                class T {
                                    static final Set<String> ALL = new HashSet<>();
                                    static {
                                        ALL.add("read");
                                    }

                                    boolean hasAll(Set<String> granted) {
                                        return granted.equals(ALL);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void comparedWithEmptyConstantUsedOtherwise() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.Collections;
                                import java.util.List;

                                class T {
                                    private static final List<String> ROLES = new ArrayList<>();
                                    static {
                                        Collections.addAll(ROLES, "user", "admin");
                                    }

                                    boolean hasAll(List<String> roles) {
                                        return roles == ROLES;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.Collections;
                                import java.util.List;

                                class T {
                                    private static final List<String> ROLES = new ArrayList<>();
                                    static {
                                        Collections.addAll(ROLES, "user", "admin");
                                    }

                                    boolean hasAll(List<String> roles) {
                                        return roles.equals(ROLES);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void notSameAssertionWithoutEqualityRightBefore() {
        rewriteRun(
                //language=java
                java(
                        """
                                class T {
                                    void test(String out, String to) {
                                        assertEquals(out, to);
                                        to = out.trim();
                                        assertFalse(out == to);
                                    }
                                    static void assertEquals(Object expected, Object actual) {}
                                    static void assertFalse(boolean condition) {}
                                }
                                """,
                        """
                                class T {
                                    void test(String out, String to) {
                                        assertEquals(out, to);
                                        to = out.trim();
                                        assertFalse(out.equals(to));
                                    }
                                    static void assertEquals(Object expected, Object actual) {}
                                    static void assertFalse(boolean condition) {}
                                }
                                """
                )
        );
    }

    @Test
    void comparedWithEmptyConstantThatNeverEscapes() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class T {
                                    private static final List<String> EMPTY = new ArrayList<>();

                                    boolean isEmpty(List<String> names) {
                                        return names == EMPTY;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class T {
                                    private static final List<String> EMPTY = new ArrayList<>();

                                    boolean isEmpty(List<String> names) {
                                        return names.equals(EMPTY);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void comparedWithEmptyConstantFilledThroughAnAlias() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class T {
                                    private static final List<String> DEFAULTS = new ArrayList<>();
                                    static {
                                        List<String> defaults = DEFAULTS;
                                        defaults.add("a");
                                    }

                                    List<String> defaults() {
                                        return DEFAULTS;
                                    }

                                    boolean isDefault(List<String> names) {
                                        return names == DEFAULTS;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class T {
                                    private static final List<String> DEFAULTS = new ArrayList<>();
                                    static {
                                        List<String> defaults = DEFAULTS;
                                        defaults.add("a");
                                    }

                                    List<String> defaults() {
                                        return DEFAULTS;
                                    }

                                    boolean isDefault(List<String> names) {
                                        return names.equals(DEFAULTS);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void elementsOfDifferentCollections() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                class T {
                                    void compare(List<String> names, List<String> others) {
                                        for (String name : names) {
                                            for (String other : others) {
                                                if (name != other) {}
                                            }
                                        }
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                class T {
                                    void compare(List<String> names, List<String> others) {
                                        for (String name : names) {
                                            for (String other : others) {
                                                if (!name.equals(other)) {}
                                            }
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void comparedWithEmptyConstantFilledThroughItsGetter() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class T {
                                    private static final List<String> DEFAULTS = new ArrayList<>();
                                    static {
                                        defaults().add("a");
                                    }

                                    static List<String> defaults() {
                                        return DEFAULTS;
                                    }

                                    boolean isDefault(List<String> names) {
                                        return names == DEFAULTS;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class T {
                                    private static final List<String> DEFAULTS = new ArrayList<>();
                                    static {
                                        defaults().add("a");
                                    }

                                    static List<String> defaults() {
                                        return DEFAULTS;
                                    }

                                    boolean isDefault(List<String> names) {
                                        return names.equals(DEFAULTS);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void comparedWithConstantFilledByItsConstructor() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class T {
                                    static class Defaults extends ArrayList<String> {
                                        Defaults() {
                                            add("user");
                                        }
                                    }

                                    private static final List<String> ROLES = new Defaults();

                                    List<String> roles() {
                                        return ROLES;
                                    }

                                    boolean isDefault(List<String> roles) {
                                        return roles == ROLES;
                                    }
                                }
                                """,
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class T {
                                    static class Defaults extends ArrayList<String> {
                                        Defaults() {
                                            add("user");
                                        }
                                    }

                                    private static final List<String> ROLES = new Defaults();

                                    List<String> roles() {
                                        return ROLES;
                                    }

                                    boolean isDefault(List<String> roles) {
                                        return roles.equals(ROLES);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void fieldsNamedLikeLoopVariables() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                class T {
                                    void compare(List<String> names, String z) {
                                        for (String a : names) {
                                            for (String b : names) {
                                                Object o = new Object() {
                                                    String a = z;
                                                    String b = z + z;
                                                    boolean same() {
                                                        return a == b;
                                                    }
                                                };
                                            }
                                        }
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                class T {
                                    void compare(List<String> names, String z) {
                                        for (String a : names) {
                                            for (String b : names) {
                                                Object o = new Object() {
                                                    String a = z;
                                                    String b = z + z;
                                                    boolean same() {
                                                        return a.equals(b);
                                                    }
                                                };
                                            }
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void elementsOfSameCollectionComparedByValue() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                abstract class T {
                                    abstract List<String> load();

                                    boolean allSame(List<String> names) {
                                        boolean same = true;
                                        for (String a : names) {
                                            for (String b : names) {
                                                if (a != b) {
                                                    same = false;
                                                }
                                            }
                                        }
                                        return same;
                                    }

                                    boolean noneDiffer(List<String> names) {
                                        for (String a : names) {
                                            for (String b : names) {
                                                if (a != b) {
                                                    System.err.println(a + " differs from " + b);
                                                    return false;
                                                }
                                            }
                                        }
                                        return true;
                                    }

                                    int matches(List<String> words) {
                                        int n = 0;
                                        for (String a : words) {
                                            for (String b : words) {
                                                if (a != b) continue;
                                                n++;
                                            }
                                        }
                                        for (String a : words) {
                                            for (String b : words) {
                                                if (a == b) {
                                                    n++;
                                                }
                                            }
                                        }
                                        return n;
                                    }

                                    void loadedTwice() {
                                        for (String a : load()) {
                                            for (String b : load()) {
                                                if (a != b) {
                                                    System.out.println(a + b);
                                                }
                                            }
                                        }
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                abstract class T {
                                    abstract List<String> load();

                                    boolean allSame(List<String> names) {
                                        boolean same = true;
                                        for (String a : names) {
                                            for (String b : names) {
                                                if (!a.equals(b)) {
                                                    same = false;
                                                }
                                            }
                                        }
                                        return same;
                                    }

                                    boolean noneDiffer(List<String> names) {
                                        for (String a : names) {
                                            for (String b : names) {
                                                if (!a.equals(b)) {
                                                    System.err.println(a + " differs from " + b);
                                                    return false;
                                                }
                                            }
                                        }
                                        return true;
                                    }

                                    int matches(List<String> words) {
                                        int n = 0;
                                        for (String a : words) {
                                            for (String b : words) {
                                                if (!a.equals(b)) continue;
                                                n++;
                                            }
                                        }
                                        for (String a : words) {
                                            for (String b : words) {
                                                if (a.equals(b)) {
                                                    n++;
                                                }
                                            }
                                        }
                                        return n;
                                    }

                                    void loadedTwice() {
                                        for (String a : load()) {
                                            for (String b : load()) {
                                                if (!a.equals(b)) {
                                                    System.out.println(a + b);
                                                }
                                            }
                                        }
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doesNotModifyBoxedTypes() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class C {
                                        char c = 'c';
                                        boolean isC(Integer value){
                                            return value == c || value == 99;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifyEnumComparison() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class B {
                                      private void method() {
                                        if(Foo.FOO == Foo.BAR) {}
                                      }
                                      enum Foo {FOO, BAR}
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifyClassComparisons() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class A {
                                        void check() {
                                            B b = new B();
                                            if(b == this) {}
                                        }

                                        class B {
                                            @Override
                                            public boolean equals(Object anObject) {return true;}
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void typeDoesNotOverrideEquals() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class T {
                                        void doSomething() {
                                            A a1 = new A();
                                            B b1 = new B();
                                            if (a1 == b1) {}
                                        }
                                        class A {}
                                        class B {}
                                    }
                                    """
                    )
            );
        }

        @Test
        void onlyOneSideOverridesEquals() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class T {
                                        void doSomething() {
                                            A a1 = new A();
                                            B b1 = new B();
                                            if (a1 == b1) {}
                                        }
                                        class A {
                                            @Override
                                            public boolean equals(Object anObject) {return true;}
                                        }
                                        class B {}
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotModifyWithinEqualsMethod() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class T {
                                        String s1;
                                        String s2;
                                        @Override
                                        public boolean equals(Object obj) {
                                            if (s1 != s2) {}
                                            if (s1 == s2) {}
                                            return super.equals(obj);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifyComparisonWithConstant() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashMap;
                                    import java.util.Map;

                                    class T {
                                        private static final Map<String, Object> DONE = new HashMap<>();

                                        Map<String, Object> skip() {
                                            return DONE;
                                        }

                                        boolean isDone(Map<String, Object> next) {
                                            return next == DONE || T.DONE != next;
                                        }

                                        class Inner {
                                            boolean isDone(Map<String, Object> next) {
                                                return next == DONE;
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifyComparisonWithConstantOfGenericClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.List;

                                    class T<K> {
                                        private static final List<String> NONE = new ArrayList<>();

                                        List<String> none() {
                                            return NONE;
                                        }

                                        boolean isNone(List<String> next) {
                                            return next == NONE;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifyKotlin() {
            rewriteRun(
                    //language=kotlin
                    kotlin(
                            """
                                    import java.math.BigDecimal

                                    fun same(a: BigDecimal, b: BigDecimal): Boolean {
                                        return a == b
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifyGroovy() {
            rewriteRun(
                    //language=groovy
                    groovy(
                            """
                                    boolean same(BigDecimal a, BigDecimal b) {
                                        return a == b
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifyAssertionOfDifferentInstances() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class T {
                                        void test(String out, String to) {
                                            assertEquals(out, to);
                                            assertFalse(out == to);
                                            assertEquals(to, out);
                                            assertTrue((out != to));
                                            assertEquals(out, to);
                                            assert out != to;
                                        }
                                        static void assertEquals(Object expected, Object actual) {}
                                        static void assertFalse(boolean condition) {}
                                        static void assertTrue(boolean condition) {}
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifySentinelOfNestedClass() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.HashMap;
                                    import java.util.Map;

                                    class T {
                                        static class Holder {
                                            private static final Map<String, String> NONE = new HashMap<>();

                                            Map<String, String> none() {
                                                return NONE;
                                            }

                                            boolean isNone(Map<String, String> m) {
                                                return m == NONE;
                                            }
                                        }

                                        boolean isNone(Map<String, String> m) {
                                            return m == Holder.NONE;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotModifyElementsOfSameCollection() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Map;

                                    class T {
                                        void compare(Map<String, String> buckets) {
                                            for (String bucket : buckets.values()) {
                                                for (String otherBucket : buckets.values()) {
                                                    if (bucket != otherBucket) {
                                                        System.out.println(bucket + " vs " + otherBucket);
                                                    }
                                                }
                                            }
                                            for (String key : buckets.keySet()) {
                                                for (String otherKey : buckets.keySet()) {
                                                    if (key == otherKey) {
                                                        continue;
                                                    }
                                                    System.out.println(key + otherKey);
                                                }
                                            }
                                        }
                                    }
                                    """
                    )
            );
        }
    }
}
