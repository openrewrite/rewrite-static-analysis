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
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.Space;
import org.openrewrite.staticanalysis.kotlin.KotlinFileChecker;

import java.util.Set;

import static java.util.Collections.singleton;

@EqualsAndHashCode(callSuper = false)
@Value
public class RemoveRedundantNullCheckBeforeInstanceof extends Recipe {

    String displayName = "Remove redundant null checks before `instanceof`";

    String description = "Removes redundant null checks before `instanceof` operations since " +
            "`instanceof` returns `false` for `null`. Removing the extra check simplifies the conditional " +
            "and makes the null-safety guarantee of `instanceof` more visible to readers.";

    Set<String> tags = singleton("RSPEC-S4201");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(Preconditions.not(new KotlinFileChecker<>()), new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitBinary(J.Binary binary, ExecutionContext ctx) {
                J.Binary bi = (J.Binary) super.visitBinary(binary, ctx);
                if (bi.getOperator() != J.Binary.Type.And) {
                    return bi;
                }

                Expression left = bi.getLeft();
                Expression right = bi.getRight();

                // expr != null && expr instanceof Type
                if (left instanceof J.Binary && right instanceof J.InstanceOf) {
                    J.Binary nullCheck = (J.Binary) left;
                    J.InstanceOf instanceOf = (J.InstanceOf) right;

                    if (isRedundantNullCheck(nullCheck, instanceOf)) {
                        boolean wouldJoinKeyword = nullCheck.getLeft() instanceof J.Parentheses &&
                                !(instanceOf.getExpression() instanceof J.Parentheses) &&
                                followsKeyword(binary);
                        return instanceOf.withPrefix(wouldJoinKeyword ? Space.SINGLE_SPACE : bi.getPrefix());
                    }
                }

                // ... && expr != null && expr instanceof Type
                if (left instanceof J.Binary && ((J.Binary) left).getOperator() == J.Binary.Type.And &&
                        right instanceof J.InstanceOf) {
                    J.Binary leftBinary = (J.Binary) left;
                    J.InstanceOf instanceOf = (J.InstanceOf) right;

                    Expression rightmostOfLeft = leftBinary.getRight();
                    if (rightmostOfLeft instanceof J.Binary &&
                            isRedundantNullCheck((J.Binary) rightmostOfLeft, instanceOf)) {
                        return bi.withLeft(leftBinary.getLeft()).withRight(instanceOf);
                    }
                }

                return bi;
            }

            /**
             * Whether nothing separates the condition from a keyword, as in {@code return(a) != null && ...}.
             */
            private boolean followsKeyword(J.Binary condition) {
                J child = condition;
                for (Cursor cursor = getCursor().getParentTreeCursor(); child.getPrefix().isEmpty(); cursor = cursor.getParentTreeCursor()) {
                    Object parent = cursor.getValue();
                    if (parent instanceof J.Return || parent instanceof J.Yield) {
                        return true;
                    }
                    if (parent instanceof J.Assert) {
                        return ((J.Assert) parent).getCondition().isScope(child);
                    }
                    if (parent instanceof J.Case) {
                        Expression guard = ((J.Case) parent).getGuard();
                        return guard != null && guard.isScope(child);
                    }
                    if (!(parent instanceof J.Binary && ((J.Binary) parent).getLeft().isScope(child) ||
                            parent instanceof J.Ternary && ((J.Ternary) parent).getCondition().isScope(child))) {
                        return false;
                    }
                    child = (J) parent;
                }
                return false;
            }

            private boolean isRedundantNullCheck(J.Binary nullCheck, J.InstanceOf instanceOf) {
                if (nullCheck.getOperator() == J.Binary.Type.NotEqual &&
                        RepeatableNullCheck.isRepeatable(instanceOf.getExpression(), getCursor())) {
                    if (J.Literal.isLiteralValue(nullCheck.getLeft(), null)) {
                        return SemanticallyEqual.areEqual(nullCheck.getRight(), instanceOf.getExpression());
                    }
                    if (J.Literal.isLiteralValue(nullCheck.getRight(), null)) {
                        return SemanticallyEqual.areEqual(nullCheck.getLeft(), instanceOf.getExpression());
                    }
                }
                return false;
            }
        });
    }
}
