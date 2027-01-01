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
package org.openrewrite.staticanalysis.csharp;

import org.junit.jupiter.api.Test;
import org.openrewrite.staticanalysis.CombineSemanticallyEqualCatchBlocks;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.staticanalysis.csharp.JavaToCsharp.toCsRecipe;

class CombineSemanticallyEqualCatchBlocksCsharpTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(toCsRecipe(new CombineSemanticallyEqualCatchBlocks()));
    }

    @Test
    void doNotCombineIntoJavaMultiCatch() {
        rewriteRun(
          // Converting the source to C# counts as a change
          spec -> spec.expectedCyclesThatMakeChanges(1),
          //language=java
          java(
            """
              class A {
                  int foo(String value) {
                      try {
                          return Integer.parseInt(value);
                      } catch (IllegalStateException e) {
                          return 0;
                      } catch (IllegalArgumentException e) {
                          return 0;
                      }
                  }
              }
              """
          )
        );
    }
}
