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
import org.openrewrite.Issue;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class RedundantFileCreationTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new RedundantFileCreation());
    }

    @DocumentExample
    @SuppressWarnings({"resource", "RedundantFileCreation"})
    @Test
    void redundantFileCreation() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.*;
                                class Test {
                                    void test() throws IOException {
                                        new FileInputStream(new File("test"));
                                    }
                                }
                                """,
                        """
                                import java.io.FileInputStream;
                                import java.io.IOException;
                                class Test {
                                    void test() throws IOException {
                                        new FileInputStream("test");
                                    }
                                }
                                """
                )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/1116")
    @SuppressWarnings("resource")
    @Test
    void doNotChangeFileFromUriOrAnonymousSubclass() {
        rewriteRun(
                //language=java
                java(
                        """
                                import java.io.*;
                                import java.net.URI;
                                class Test {
                                    void test(URI uri) throws IOException {
                                        new FileInputStream(new File(uri));
                                        new FileInputStream(new File("test") {});
                                    }
                                }
                                """
                )
        );
    }
}
