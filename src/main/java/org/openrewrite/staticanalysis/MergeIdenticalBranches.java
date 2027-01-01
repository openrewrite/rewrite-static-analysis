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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JRightPadded;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.ruby.RubyFileChecker;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.disjoint;
import static java.util.Collections.singleton;
import static org.openrewrite.Tree.randomId;

@Getter
public class MergeIdenticalBranches extends Recipe {

    final String displayName = "Branches with identical implementations should be merged";

    final String description = "When two consecutive branches of an `if`/`else if` chain execute the same code, " +
            "they can be merged by combining their conditions with `||`. " +
            "This removes duplication and makes the intent clearer.";

    final Set<String> tags = singleton("RSPEC-S1871");

    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(10);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(Preconditions.not(new RubyFileChecker<>()), new JavaIsoVisitor<ExecutionContext>() {

            @Override
            public J.If visitIf(J.If if_, ExecutionContext ctx) {
                J.If if__ = super.visitIf(if_, ctx);

                // Only process the outermost if
                if (getCursor().getParentTreeCursor().getValue() instanceof J.If.Else) {
                    return if__;
                }

                return mergeConsecutiveIdentical(if__);
            }

            private J.If mergeConsecutiveIdentical(J.If outerIf) {
                if (outerIf.getElsePart() == null) {
                    return outerIf;
                }

                Statement elseBody = outerIf.getElsePart().getBody();

                if (elseBody instanceof J.If) {
                    J.If elseIf = (J.If) elseBody;

                    if (SemanticallyEqual.areEqual(outerIf.getThenPart(), elseIf.getThenPart()) &&
                        !patternVariablesPreventMerge(outerIf, elseIf)) {
                        Expression combined = JavaElementFactory.newLogicalExpression(
                                J.Binary.Type.Or,
                                asOperand(outerIf.getIfCondition().getTree()),
                                asOperand(elseIf.getIfCondition().getTree()).withPrefix(Space.SINGLE_SPACE)
                        );

                        J.If merged = outerIf
                                .withIfCondition(outerIf.getIfCondition().withTree(combined))
                                .withElsePart(elseIf.getElsePart());

                        return mergeConsecutiveIdentical(merged);
                    }

                    J.If rebuiltElseIf = mergeConsecutiveIdentical(elseIf);
                    if (rebuiltElseIf != elseIf) {
                        return outerIf.withElsePart(outerIf.getElsePart().withBody(rebuiltElseIf));
                    }
                }

                return outerIf;
            }

            // `||` binds tighter than a conditional expression and an assignment
            private Expression asOperand(Expression condition) {
                if (condition instanceof J.Ternary || condition instanceof J.Assignment || condition instanceof J.AssignmentOperation) {
                    return new J.Parentheses<>(randomId(), condition.getPrefix(), Markers.EMPTY,
                            JRightPadded.build(condition.withPrefix(Space.EMPTY)));
                }
                return condition;
            }

            /**
             * In `a || b` a pattern variable of `a` or `b` is not in scope where the whole is true, so the branch may not
             * use one, and `a` and `b` may not both declare the same one.
             */
            private boolean patternVariablesPreventMerge(J.If first, J.If second) {
                Set<String> ofFirst = patternVariables(first.getIfCondition());
                Set<String> ofSecond = patternVariables(second.getIfCondition());
                if (ofFirst.isEmpty() && ofSecond.isEmpty()) {
                    return false;
                }
                return !disjoint(ofFirst, ofSecond) ||
                       usesAny(first.getThenPart(), ofFirst) || usesAny(second.getThenPart(), ofSecond);
            }

            private Set<String> patternVariables(J condition) {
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
                }.reduce(condition, new HashSet<>());
            }

            private boolean usesAny(J tree, Set<String> names) {
                return new JavaIsoVisitor<AtomicBoolean>() {
                    @Override
                    public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                        if (names.contains(identifier.getSimpleName())) {
                            found.set(true);
                        }
                        return identifier;
                    }
                }.reduce(tree, new AtomicBoolean()).get();
            }
        });
    }
}
