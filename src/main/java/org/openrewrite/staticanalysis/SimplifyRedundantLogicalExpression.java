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

import lombok.Getter;
import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

import static java.util.Collections.singleton;

import static org.openrewrite.java.ParenthesizeVisitor.maybeParenthesize;
import static org.openrewrite.staticanalysis.SideEffects.mayHaveSideEffects;

@Getter
public class SimplifyRedundantLogicalExpression extends Recipe {

    final String displayName = "Identical expressions used with logical operators should be simplified";

    final String description = "When the same expression appears on both sides of `&&`, `||`, `&`, or `|`, " +
            "the result is always equal to that expression. For example, `x && x` is always " +
            "just `x`. This is typically a copy-paste error where one side should have been different.";

    final Set<String> tags = singleton("RSPEC-S1764");

    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaVisitor<ExecutionContext>() {

            @Override
            public J visitBinary(J.Binary binary, ExecutionContext ctx) {
                J.Binary b = (J.Binary) super.visitBinary(binary, ctx);

                switch (b.getOperator()) {
                    case And:
                    case Or:
                    case BitAnd:
                    case BitOr:
                        if (SemanticallyEqual.areEqual(b.getLeft(), b.getRight()) &&
                                !mayHaveSideEffects(b.getLeft()) && !isConverted(b.getLeft().getType(), b.getType()) &&
                                patternVariables(b.getLeft()).containsAll(patternVariables(b.getRight()))) {
                            return maybeParenthesize(b.getLeft().unwrap().withPrefix(b.getPrefix()), getCursor());
                        }
                        break;
                    default:
                        break;
                }
                return b;
            }

            // `o instanceof String s && o instanceof String t` declares `t`, which later code may read
            private Set<String> patternVariables(Expression expression) {
                return new JavaIsoVisitor<Set<String>>() {
                    @Override
                    public J.InstanceOf visitInstanceOf(J.InstanceOf instanceOf, Set<String> names) {
                        if (instanceOf.getPattern() instanceof J.Identifier) {
                            names.add(((J.Identifier) instanceOf.getPattern()).getSimpleName());
                        }
                        return super.visitInstanceOf(instanceOf, names);
                    }

                    @Override
                    public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, Set<String> names) {
                        names.add(variable.getSimpleName());
                        return super.visitVariable(variable, names);
                    }
                }.reduce(expression, new HashSet<>());
            }

            // `c & c` is an int even for a char, and `i & i` unboxes an Integer, so dropping the operation would change the type
            private boolean isConverted(@Nullable JavaType operand, @Nullable JavaType result) {
                return result instanceof JavaType.Primitive && operand != result &&
                        (operand instanceof JavaType.Primitive || TypeUtils.asFullyQualified(operand) != null);
            }
        };
    }
}
