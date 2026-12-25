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
import org.openrewrite.SourceFile;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import java.util.List;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.javaVersion;

@SuppressWarnings("ALL")
class RemoveRedundantTypeCastTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RemoveRedundantTypeCast());
    }

    @DocumentExample
    @Test
    void downCastParameterizedTypes() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.List;

                                class Test {
                                    Object o = (List<String>) method();
                                    Object o2 = (List<? extends String>) method();
                                    Object o3 = (List<? super String>) method();

                                    List<String> method() {
                                        return null;
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                class Test {
                                    Object o = method();
                                    Object o2 = method();
                                    Object o3 = method();

                                    List<String> method() {
                                        return null;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1739")
    @Test
    void changeTypeCastInReturn() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.*;

                                class Test {
                                    public <T extends Collection<String>> T test() {
                                        return (T) get();
                                    }
                                    public List<String> get() {
                                        return List.of("a", "b", "c");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1647")
    @Test
    void redundantTypeCast() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    String s = (String) "";
                                    String s2 = (String) method();

                                    String method() {
                                        return null;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    String s = "";
                                    String s2 = method();

                                    String method() {
                                        return null;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeCastOnNullArgumentWhenNotOverloaded() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void accept(Object o) {
                                    }
                                    void method() {
                                        accept((String) null);
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void accept(Object o) {
                                    }
                                    void method() {
                                        accept(null);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void varargsCall() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    void m(String... s) {
                                    }
                                    void foo() {
                                        m("1", (String) "2");
                                    }
                                }
                                """,
                        """
                                class Test {
                                    void m(String... s) {
                                    }
                                    void foo() {
                                        m("1", "2");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1647")
    @Test
    void downCast() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    Object o = (String) "";
                                    Object o2 = (String) method();

                                    String method() {
                                        return null;
                                    }
                                }
                                """,
                        """
                                class Test {
                                    Object o = "";
                                    Object o2 = method();

                                    String method() {
                                        return null;
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1647")
    @Test
    void downCastExtendedObject() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class ExtendTest extends Test {
                                    Test extendTest = (ExtendTest) new ExtendTest();
                                }
                                """,
                        """
                                class ExtendTest extends Test {
                                    Test extendTest = new ExtendTest();
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite/issues/1647")
    @Test
    void downCastExtendedObjectArray() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                }
                                """
                ),
                //language=java
                java(
                        """
                                class ExtendTest extends Test {
                                    Test[][] extendTestArray = (ExtendTest[][]) new ExtendTest[0][0];
                                }
                                """,
                        """
                                class ExtendTest extends Test {
                                    Test[][] extendTestArray = new ExtendTest[0][0];
                                }
                                """
                )
        );
    }

    @Test
    void removeSameTypeCastAssignedToVar() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Example {
                                    void run(Integer i) {
                                        var n = (Integer) i;
                                    }
                                }
                                """,
                        """
                                class Example {
                                    void run(Integer i) {
                                        var n = i;
                                    }
                                }
                                """,
                        spec -> spec.markers(javaVersion(25))
                )
        );
    }

    @Test
    void removeImport() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.util.ArrayList;
                                import java.util.List;

                                class Test {
                                    List method(List list) {
                                        return ((ArrayList) list);
                                    }
                                }
                                """,
                        """
                                import java.util.List;

                                class Test {
                                    List method(List list) {
                                        return list;
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void chainedMethods() {
        // language=java
        rewriteRun(
                java(
                        """
                                class Bar {
                                    String getName() {
                                        return "The bar";
                                    }
                                }
                                class ChildBar extends Bar {}
                                """
                ),
                java(
                        """
                                class Foo {
                                    public void getBarName() {
                                        String.format(((Bar) getBar()).getName());
                                        ((Bar) getBar()).getName();
                                        ((Bar) getChildBar()).getName();
                                        ((((Bar) getBar()))).getName();
                                    }

                                    private Bar getBar() {
                                        return new Bar();
                                    }

                                    private ChildBar getChildBar() {
                                        return new ChildBar();
                                    }
                                }
                                """,
                        """
                                class Foo {
                                    public void getBarName() {
                                        String.format(getBar().getName());
                                        getBar().getName();
                                        getChildBar().getName();
                                        ((getBar())).getName();
                                    }

                                    private Bar getBar() {
                                        return new Bar();
                                    }

                                    private ChildBar getChildBar() {
                                        return new ChildBar();
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeCastInAnonymousClassConstructorArgument() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Test {
                                    Test(String s) {
                                    }

                                    Test create(String s) {
                                        return new Test((String) s) {
                                        };
                                    }
                                }
                                """,
                        """
                                class Test {
                                    Test(String s) {
                                    }

                                    Test create(String s) {
                                        return new Test(s) {
                                        };
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1104")
    @Test
    void removeCastWhenParameterIsUnboundedWildcard() {
        rewriteRun(
                //language=java
                java(
                        """
                                class Reproducer {
                                    interface Container<T> {}
                                    static class SpecificContainer implements Container<String> {}
                                    static class Consumer {
                                        void accept(Container<?> container) {}
                                    }

                                    void run(Consumer consumer, SpecificContainer specific) {
                                        consumer.accept((Container) specific);
                                    }
                                }
                                """,
                        """
                                class Reproducer {
                                    interface Container<T> {}
                                    static class SpecificContainer implements Container<String> {}
                                    static class Consumer {
                                        void accept(Container<?> container) {}
                                    }

                                    void run(Consumer consumer, SpecificContainer specific) {
                                        consumer.accept(specific);
                                    }
                                }
                                """
                )
        );
    }

    @Test
    void removeWideningCastOnSingleVarargsElement() {
        rewriteRun(
                //language=java
                java(
                        """
                                class A {
                                    void foo(CharSequence... values) {}

                                    void run(String s) {
                                        foo((CharSequence) s);
                                    }
                                }
                                """,
                        """
                                class A {
                                    void foo(CharSequence... values) {}

                                    void run(String s) {
                                        foo(s);
                                    }
                                }
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Issue("https://github.com/openrewrite/rewrite/issues/1784")
        @Test
        void objectToObjectArray() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        void method(Object array) {
                                            Object[] o = (Object[]) array;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite/issues/1783")
        @Test
        void parametersDoNotMatch() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Collection;

                                    class Test {
                                        Class<? extends Collection<String>> test = (Class<? extends Collection<String>>) get();

                                        Class<?> get() {
                                            return null;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void primitiveCast() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.io.DataOutputStream;

                                    class Test {
                                        void m(DataOutputStream out) {
                                            out.writeByte((byte) 0xff);
                                            out.writeDouble((double) 42);
                                        }
                                    }
                                    """
                    )
            );
        }


        @Test
        void genericTypeVariableCast() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Iterator;

                                    class GenericNumberIterable<T extends Number> implements Iterable<T> {

                                        private final Iterable<Number> wrappedIterable;

                                        GenericNumberIterable(Iterable<Number> wrap) {
                                            this.wrappedIterable = wrap;
                                        }

                                        @Override
                                        public Iterator<T> iterator() {
                                            final Iterator<Number> iter = wrappedIterable.iterator();

                                            return new Iterator<T>() {
                                                @Override
                                                public boolean hasNext() {
                                                    return iter.hasNext();
                                                }

                                                @Override
                                                @SuppressWarnings("unchecked")
                                                public T next() {
                                                    return (T) iter.next();
                                                }

                                                @Override
                                                public void remove() {
                                                    throw new UnsupportedOperationException();
                                                }
                                            };
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void nonSamParameter() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.*;

                                    class Test {
                                        public boolean foo() {
                                            return Objects.equals("x", (Comparable<String>) (s) -> 1);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void wildcardGenericsInTargetType() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;

                                    class Test {
                                        Object o = null;
                                        List<?> l = (List<?>) o;
                                        List<?> l2 = (List) o;
                                    }
                                    """
                    )
            );
        }

        @Test
        void keepCastWithMethodOverloads() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        void visit(Integer i) {
                                            visit((Number) i);
                                        }
                                        void visit(Number n) {
                                        }
                                        void visitAll(Integer... i) {
                                            visitAll((Number[]) i);
                                        }
                                        void visitAll(Number... n) {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void keepCastOnNullArgumentToOverloadInheritedFromSupertype() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion()
                            //language=java
                            .dependsOn(
                                    """
                                            package org.example;

                                            public enum Platform {
                                                ANY
                                            }
                                            """,
                                    """
                                            package org.example;

                                            public class Capabilities {
                                                public void setCapability(String key, String value) {}
                                            }
                                            """,
                                    """
                                            package org.example;

                                            public class MutableCapabilities extends Capabilities {
                                                public void setCapability(String key, Platform value) {}
                                            }
                                            """
                            )
                    ),
                    //language=java
                    java(
                            """
                                    import org.example.MutableCapabilities;
                                    import org.example.Platform;

                                    class Test {
                                        void method(MutableCapabilities cap) {
                                            cap.setCapability("platform", (Platform) null);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void keepCastOnNullArgumentToOverloadDeclaredOnSubtype() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion()
                            //language=java
                            .dependsOn(
                                    """
                                            package org.example;

                                            public class Handler {
                                                public void handle(String key, Object value) {}
                                            }
                                            """,
                                    """
                                            package org.example;

                                            public class LoggingHandler extends Handler {
                                                public void handle(String key, String value) {}
                                            }
                                            """
                            )
                    ),
                    //language=java
                    java(
                            """
                                    import org.example.LoggingHandler;

                                    class Test {
                                        void method(LoggingHandler handler) {
                                            handler.handle("key", (Object) null);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void keepCastOnNullArgumentToAnonymousClassConstructor() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion()
                            //language=java
                            .dependsOn(
                                    """
                                            package org.example;

                                            public class StringEntity {
                                                public StringEntity(String body, String contentType) {}
                                                public StringEntity(String body, Runnable onClose) {}
                                            }
                                            """
                            )
                    ),
                    //language=java
                    java(
                            """
                                    import org.example.StringEntity;

                                    class Test {
                                        Object entity = new StringEntity("data", (Runnable) null) {
                                        };
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/899")
        @Test
        void keepObjectCastDisambiguatingVarargsFromThrowableOverload() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        void log(String format, Object... args) {}
                                        void log(String format, Throwable t) {}

                                        void run(Object value) {
                                            log("value: {}", (Object) value);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveNullCastWithAmbiguousOverloads() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    interface Provider<T> {
                                    }
                                    interface Property<T> extends Provider<T> {
                                        void set(T value);
                                        void set(Provider<? extends T> provider);
                                    }
                                    class Test {
                                        void foo(Property<Integer> property) {
                                            property.set((Integer) null);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveNullCastInVarargsPosition() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.lang.reflect.Method;

                                    class Test {
                                        void invoke(Method method, Object resolver) throws Exception {
                                            method.invoke(resolver, (String) null);
                                        }
                                        void m(String... s) {
                                        }
                                        void foo() {
                                            m((String) null);
                                        }
                                    }
                                    """
                    )
            );
        }


        @Test
        void lambdaWithComplexTypeInference() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.LinkedHashMap;
                                    import java.util.Map;
                                    import java.util.function.Supplier;
                                    import java.util.stream.Collectors;

                                    class Test {
                                        void method() {
                                            Object o2 = new MapDropdownChoice<String, Integer>(
                                                    (Supplier<Map<String, Integer>>) () -> {
                                                        Map<String, Integer> choices = Map.of("id1", 2);
                                                        return choices.entrySet().stream()
                                                                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                                                                        (e1, e2) -> e1, LinkedHashMap::new));
                                                    });
                                        }
                                    }

                                    class MapDropdownChoice<K, V> {
                                        public MapDropdownChoice(Supplier<? extends Map<K, ? extends V>> choiceMap) {
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/924")
        @Test
        void keepCastForLambdaAssignedToVar() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Function;

                                    class Example {
                                        void run() {
                                            var converter = (Function<Integer, String>) (i -> Integer.toString(i));
                                        }
                                    }
                                    """,
                            spec -> spec.markers(javaVersion(25))
                    )
            );
        }

        @Test
        void keepWideningCastAssignedToVar() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Example {
                                        void run(Integer i) {
                                            var n = (Number) i;
                                            n = 1.5;
                                        }
                                    }
                                    """,
                            spec -> spec.markers(javaVersion(25))
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/924")
        @Test
        void keepCastForMethodReferenceAssignedToVar() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.function.Supplier;

                                    class Example {
                                        static String make() {
                                            return "";
                                        }

                                        void run() {
                                            var supplier = (Supplier<String>) Example::make;
                                        }
                                    }
                                    """,
                            spec -> spec.markers(javaVersion(25))
                    )
            );
        }

        @Test
        void returnPrimitiveIntToWrapperLong() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        Long method() {
                                            return (long) 1;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void castWildcard() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.ArrayList;
                                    import java.util.List;

                                    class Test {
                                        void method() {
                                            List<? extends Number> list = new ArrayList<>();
                                            List<Number> n = (List<Number>) list;
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void retainCastInMarshaller() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion()
                            //language=java
                            .dependsOn(
                                    """
                                            package org.glassfish.jaxb.core.marshaller;
                                            import java.io.IOException;
                                            import java.io.Writer;

                                            public interface CharacterEscapeHandler {
                                                void escape( char[] ch, int start, int length, boolean isAttVal, Writer out ) throws IOException;\s
                                            }
                                            """,
                                    """
                                            package javax.xml.bind;

                                            public interface Marshaller {
                                                void setProperty(String var1, Object var2);
                                            }
                                            """
                            )
                    ),
                    //language=java
                    java(
                            """
                                    import javax.xml.bind.Marshaller;
                                    import org.glassfish.jaxb.core.marshaller.CharacterEscapeHandler;

                                    class Foo {
                                      void bar(Marshaller marshaller) {
                                        marshaller.setProperty("org.glassfish.jaxb.characterEscapeHandler", (CharacterEscapeHandler) (ch, start, length, isAttVal, out) -> {
                                        });
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void dontRemoveNecessaryDowncast() {
            rewriteRun(
                    // language=java
                    java(
                            """
                                    import java.util.Optional;

                                    interface Bar {}
                                    class BarImpl implements Bar {}
                                    class Foo {
                                        private Bar getBar() {
                                            return new BarImpl();
                                        }

                                        private BarImpl getBarImpl() {
                                            return new BarImpl();
                                        }

                                        public Bar baz() {
                                         return Optional.of((Bar) getBarImpl()).orElse(getBar());
                                       }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/871")
        @Test
        void doNotRemoveCastNeededForGenericMethodInferenceInLambda() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.nio.file.Path;
                                    import java.util.List;
                                    import java.util.Optional;

                                    interface SourceFile {
                                        <T extends SourceFile> T withSourcePath(Path path);
                                    }

                                    class Test {
                                        void foo(Optional<? extends SourceFile> opt, Path targetPath, List<SourceFile> generated) {
                                            opt
                                                .map(sourceFile -> (SourceFile) sourceFile.withSourcePath(targetPath))
                                                .ifPresent(generated::add);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/871")
        @Test
        void doNotRemoveCastNeededForGenericMethodInferenceInStreamMap() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("rewrite-core")),
                    //language=java
                    java(
                            """
                                    import org.openrewrite.SourceFile;
                                    import org.openrewrite.text.PlainTextParser;

                                    import java.nio.file.Paths;
                                    import java.util.Collection;

                                    import static java.util.stream.Collectors.toList;

                                    class Test {
                                        Collection<? extends SourceFile> generate() {
                                            return PlainTextParser.builder().build()
                                                    .parse("")
                                                    .map(it -> (SourceFile) it.withSourcePath(Paths.get("RELEASE.md")))
                                                    .collect(toList());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/874")
        @Test
        void doNotRemoveObjectBridgeCastForUncheckedGenericCast() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;

                                    class Main {
                                        void accept(List<String> values) {}

                                        void call(List<Integer> values) {
                                            accept((List<String>) (Object) values);
                                            accept((List<String>) ((Object) values));
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/221")
        @Test
        void doNotRemoveCharacterCastInGenericContext() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Arrays;
                                    import java.util.List;

                                    class Test {
                                        List<Character> foo() {
                                            return Arrays.asList((Character) '{', (Character) '}', (Character) '#');
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/901")
        @Test
        void doNotRemoveRawCastBridgingWildcardCapture() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    interface I<T> {
                                        void method(B<T> param);
                                    }

                                    class B<T> {}

                                    class A<T> {
                                        void test(I<? extends T> i, B<T> b) {
                                            i.method((B) b);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/914")
        @Test
        void doNotRemoveRawSupertypeCastBridgingWildcardCapture() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.Collection;
                                    import java.util.HashSet;
                                    import java.util.Set;

                                    class G<T extends Number> {}

                                    interface I {
                                        Set<? extends G> doSomething();
                                    }

                                    class A {
                                        void test(I i) {
                                            Set<? extends G> s = new HashSet<>();
                                            s.addAll((Collection) i.doSomething());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/952")
        @Test
        void doNotRemoveCastFromRawToWildcard() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.util.List;

                                    class Box<T> {
                                        List<String> items() {
                                            return List.of();
                                        }
                                    }

                                    class Test {
                                        @SuppressWarnings("rawtypes")
                                        void test(Box raw) {
                                            var typed = (Box<?>) raw;
                                            typed.items().forEach(s -> s.trim());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveObjectCastOnGenericMethodCallWithOverloads() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Holder {
                                        <T> T getValue() {
                                            return null;
                                        }
                                    }

                                    class Test {
                                        String render(Holder h) {
                                            StringBuilder sb = new StringBuilder();
                                            sb.append((Object) h.getValue());
                                            return sb.toString();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveObjectCastOnGenericMethodCallWhenDeclaredParameterNamesAreMissing() {
            rewriteRun(
                    spec -> spec
                            .parser(JavaParser.fromJavaVersion().classpath("assertj-core", "rewrite-core"))
                            .beforeRecipe(RemoveRedundantTypeCastTest::dropParameterNamesOfDeclaredMethods),
                    //language=java
                    java(
                            """
                                    import org.openrewrite.Cursor;

                                    import static org.assertj.core.api.Assertions.assertThat;

                                    class Test {
                                        void check(Cursor cursor, Cursor other) {
                                            assertThat((Object) cursor.getParentTreeCursor().getValue()).isInstanceOf(String.class);
                                            assertThat((Object) cursor.getValue()).isSameAs(other.getValue());
                                        }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doNotRemoveCastsWhenDeclaredMethodsAreMissing() {
            rewriteRun(
                    spec -> spec.parser(JavaParser.fromJavaVersion().classpath("rewrite-core")),
                    //language=java
                    java(
                            """
                                    import org.openrewrite.SourceFile;

                                    import java.nio.file.Path;
                                    import java.util.List;
                                    import java.util.stream.Stream;

                                    class Test {
                                        void add(Stream<SourceFile> sources, Path path, List<SourceFile> generated) {
                                            sources
                                                    .map(source -> (SourceFile) source.withSourcePath(path))
                                                    .forEach(generated::add);
                                        }

                                        void append(StringBuilder builder) {
                                            builder.append((String) null);
                                        }
                                    }
                                    """,
                            spec -> spec.mapBeforeRecipe(cu -> (J.CompilationUnit) new JavaIsoVisitor<Integer>() {
                                @Override
                                public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, Integer p) {
                                    J.MethodInvocation m = super.visitMethodInvocation(method, p);
                                    JavaType.Method type = m.getMethodType();
                                    return type == null ? m : m.withMethodType(type.withDeclaringType(
                                            JavaType.ShallowClass.build(type.getDeclaringType().getFullyQualifiedName())));
                                }
                            }.visitNonNull(cu, 0))
                    )
            );
        }

        @Test
        void doNotRemoveCastInOverloadedAnonymousClassConstructorArgument() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Test {
                                        Test(Object o) {
                                        }

                                        Test(String s) {
                                        }

                                        Test create(String s) {
                                            return new Test((Object) s) {
                                            };
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/934")
        @Test
        void doNotRemoveObjectCastOnPrimitiveArrayVarargs() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Example {
                                        void run() {
                                            sink((Object) new int[] {1, 2, 3});
                                        }

                                        static void sink(Object... args) {}
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/934")
        @Test
        void doNotRemoveObjectCastOnReferenceArrayVarargs() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Example {
                                        void run(String[] arr) {
                                            sink((Object) arr);
                                        }

                                        static void sink(Object... args) {}
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1024")
        @Test
        void doNotRemoveCastOnMethodHandleInvoke() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.lang.invoke.MethodHandle;

                                    class Example {
                                        String hello(MethodHandle handle) throws Throwable {
                                            return (String) handle.invoke();
                                        }

                                        void assign(MethodHandle handle) throws Throwable {
                                            String s = (String) handle.invokeExact();
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1024")
        @Test
        void doNotRemoveCastOnVarHandleAccessor() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    import java.lang.invoke.VarHandle;

                                    class Example {
                                        String read(VarHandle handle, Object target) {
                                            return (String) handle.get(target);
                                        }
                                    }
                                    """
                    )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1104")
        @Test
        void keepRawCastToBypassGenericInvarianceInMethodArgument() {
            rewriteRun(
                    //language=java
                    java(
                            """
                                    class Reproducer {
                                        interface Container<T> {}
                                        static class SpecificContainer implements Container<String> {}
                                        static class Consumer {
                                            void accept(Container<Object> container) {}
                                        }

                                        void run(Consumer consumer, SpecificContainer specific) {
                                            consumer.accept((Container) specific);
                                            consumer.accept(((Container) specific));
                                        }
                                    }
                                    """
                    )
            );
        }
    }

    /// Serialized LSTs can leave out the parameter names of methods a type declares, while the
    /// method type at the call site keeps them.
    private static void dropParameterNamesOfDeclaredMethods(List<SourceFile> sourceFiles) {
        for (SourceFile sourceFile : sourceFiles) {
            new JavaIsoVisitor<Integer>() {
                @Override
                public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, Integer p) {
                    if (method.getMethodType() != null) {
                        for (JavaType.Method declared : method.getMethodType().getDeclaringType().getMethods()) {
                            declared.unsafeSet(declared.getName(), declared.getFlagsBitMap(), declared.getDeclaringType(),
                                    declared.getReturnType(), new String[0],
                                    declared.getParameterTypes().toArray(new JavaType[0]),
                                    declared.getThrownExceptions().toArray(new JavaType[0]),
                                    declared.getAnnotations().toArray(new JavaType.FullyQualified[0]),
                                    declared.getDefaultValue(),
                                    declared.getDeclaredFormalTypeNames().toArray(new String[0]));
                        }
                    }
                    return super.visitMethodInvocation(method, p);
                }
            }.visit(sourceFile, 0);
        }
    }
}
