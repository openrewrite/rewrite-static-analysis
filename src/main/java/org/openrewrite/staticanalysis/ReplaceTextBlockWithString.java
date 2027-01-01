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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.search.UsesJavaVersion;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType.Primitive;
import org.openrewrite.java.tree.Space;
import org.openrewrite.marker.Markers;

import java.time.Duration;
import java.util.Set;

import static java.util.Collections.emptyList;
import static java.util.Collections.singleton;
import static org.openrewrite.java.ParenthesizeVisitor.maybeParenthesize;

@EqualsAndHashCode(callSuper = false)
@Value
public class ReplaceTextBlockWithString extends Recipe {

    String displayName = "Replace text block with regular string";

    String description = "Replace text block with a regular multi-line string. " +
            "Text blocks that fit on a single line without concatenation or escaped newlines gain " +
            "no readability benefit from the triple-quote syntax and are clearer as plain string literals.";

    Set<String> tags = singleton("RSPEC-S5663");

    Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesJavaVersion<>(13), new JavaVisitor<ExecutionContext>() {

            @Override
            public @Nullable J visitLiteral(J.Literal literal, ExecutionContext ctx) {
                if (literal.getType() == Primitive.String &&
                    literal.getValue() != null &&
                    literal.getValueSource() != null &&
                    literal.getValueSource().startsWith("\"\"\"")) {
                    String[] lines = ((String) literal.getValue()).split("\n", -1);
                    boolean lastLineIsEmpty = lines[lines.length - 1].isEmpty();
                    int n = lastLineIsEmpty && lines.length == 1 ? 1 : lines.length - 1;
                    for (int i = 0; i < n; i++) {
                        lines[i] += "\n";
                    }
                    int linesNumber = !lastLineIsEmpty || lines.length == 1 ? lines.length : lines.length - 1;
                    Expression[] literals = new Expression[linesNumber];
                    literals[0] = toLiteral(lines[0]).withPrefix(literal.getPrefix());
                    for (int i = 1; i < linesNumber; i++) {
                        literals[i] = toLiteral(lines[i]).withPrefix(Space.build("\n", emptyList()));
                    }
                    Expression j = ChainStringBuilderAppendCalls.additiveExpression(literals);
                    return j == null ? null : autoFormat(maybeParenthesize(j, getCursor()), ctx);
                }
                return literal;
            }

            private J.Literal toLiteral(String str) {
                return new J.Literal(
                        Tree.randomId(),
                        Space.EMPTY,
                        Markers.EMPTY,
                        str,
                        quote(str),
                        emptyList(),
                        Primitive.String);
            }

            private String quote(String str) {
                return "\"" + str.replace("\\", "\\\\").replace("\"", "\\\"")
                        .replace("\n", "\\n").replace("\r", "\\r") + "\"";
            }
        });
    }

}
