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
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.csharp.tree.Cs;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JRightPadded;
import org.openrewrite.java.tree.Statement;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

import static org.assertj.core.api.Assertions.assertThat;

class CSharpSourcesTest {
    @Test
    void keepLocalVariables() {
        assertUnchanged(new RemoveUnusedLocalVariables(null, null, null),
          """
            class Example {
                void test() {
                    int unused = 1;
                }
            }
            """);
    }

    @Test
    void doNotAnnotateNullableMethods() {
        assertUnchanged(new AnnotateNullableMethods(null),
          """
            class Example {
                public String test() {
                    return null;
                }
            }
            """);
    }

    private static void assertUnchanged(Recipe recipe, String java) {
        InMemoryExecutionContext ctx = new InMemoryExecutionContext();
        J.CompilationUnit cu = (J.CompilationUnit) JavaParser.fromJavaVersion().build()
          .parse(ctx, java).findFirst().orElseThrow();
        assertThat(recipe.getVisitor().visit(cu, ctx)).isNotSameAs(cu);

        Cs.CompilationUnit cs = new Cs.CompilationUnit(cu.getId(), cu.getPrefix(), cu.getMarkers(), cu.getSourcePath(),
          cu.getFileAttributes(), cu.getCharset().name(), cu.isCharsetBomMarked(), cu.getChecksum(),
          emptyList(), emptyList(), emptyList(), singletonList(JRightPadded.build((Statement) cu.getClasses().getFirst())), cu.getEof());
        assertThat(recipe.getVisitor().visit(cs, ctx)).isSameAs(cs);
    }
}
