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

import lombok.Getter;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;

import java.util.Set;

import static java.util.Collections.singleton;

public class EmptyBlock extends Recipe {

    @Getter
    final String displayName = "Remove empty blocks";

    @Getter
    final String description = "Remove empty blocks that effectively do nothing. " +
            "Empty blocks are ambiguous -- they may indicate incomplete implementation " +
            "or accidentally deleted code -- and removing them makes the intent of the " +
            "surrounding code explicit. " +
            "A block with a comment between its braces is kept, unless a Checkstyle `EmptyBlock` check " +
            "with the `statement` option (its default) is configured.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S108");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new EmptyBlockVisitor<>();
    }
}
