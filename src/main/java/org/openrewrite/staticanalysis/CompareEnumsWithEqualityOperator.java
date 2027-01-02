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
import org.openrewrite.*;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.util.Set;

import static java.util.Collections.singleton;
import static org.openrewrite.java.ParenthesizeVisitor.maybeParenthesize;

public class CompareEnumsWithEqualityOperator extends Recipe {

    @Getter
    final String displayName = "Enum values should be compared with `==`";

    @Getter
    final String description = "Replaces `a.equals(b)` with `a == b` when `a` is an enum, and " +
            "`!a.equals(b)` with `a != b`. Using `==` for enum comparison is null-safe and idiomatic since " +
            "each enum constant is guaranteed to be a singleton. Comparisons whose operands cannot be " +
            "compared with `==` are left unchanged.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S4551");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        MethodMatcher enumEquals = new MethodMatcher("java.lang.Enum equals(java.lang.Object)");
        return Preconditions.check(new UsesMethod<>(enumEquals), new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);
                if (enumEquals.matches(m) && m.getSelect() != null && !isSuperReceiver(m.getSelect()) &&
                    !StatementRemoval.needsStatementExpression(getCursor())) {
                    JavaType receiverType = m.getSelect().getType();
                    JavaType argumentType = m.getArguments().get(0).getType();
                    if (argumentType != JavaType.Primitive.Null &&
                        !TypeUtils.isAssignableTo(receiverType, argumentType) &&
                        !TypeUtils.isAssignableTo(argumentType, receiverType)) {
                        return m;
                    }
                    Cursor parent = getCursor().getParentTreeCursor();
                    while (parent.getValue() instanceof J.Parentheses) {
                        parent = parent.getParentTreeCursor();
                    }
                    boolean isNot = parent.getValue() instanceof J.Unary && ((J.Unary) parent.getValue()).getOperator() == J.Unary.Type.Not;
                    boolean needsParentheses = false;
                    if (isNot) {
                        parent.putMessage("REMOVE_UNARY_NOT", parent.getValue());
                    } else if (parent.getValue() instanceof J.Binary) {
                        // Check if the method invocation is part of a binary expression with equality/inequality operators
                        // In such cases, we need parentheses to avoid chained equality operators
                        J.Binary binary = parent.getValue();
                        J.Binary.Type op = binary.getOperator();
                        // Only add parentheses when the parent binary uses equality/inequality operators
                        needsParentheses = op == J.Binary.Type.Equal || op == J.Binary.Type.NotEqual;
                    }

                    String code = "#{any()} " + (isNot ? "!=" : "==") + " #{any()}";
                    return JavaTemplate.apply(
                            needsParentheses ? "(" + code + ")" : code,
                            updateCursor(m),
                            m.getCoordinates().replace(),
                            m.getSelect(),
                            m.getArguments().get(0));
                }
                return m;
            }

            @Override
            public J visitUnary(J.Unary unary, ExecutionContext ctx) {
                J j = super.visitUnary(unary, ctx);
                J.Unary asUnary = (J.Unary) j;
                if (asUnary.equals(getCursor().pollMessage("REMOVE_UNARY_NOT"))) {
                    return maybeParenthesize(asUnary.getExpression().unwrap().withPrefix(asUnary.getPrefix()), getCursor());
                }
                return j;
            }
        });
    }

    private static boolean isSuperReceiver(Expression receiver) {
        return receiver instanceof J.Identifier && "super".equals(((J.Identifier) receiver).getSimpleName()) ||
               receiver instanceof J.FieldAccess && "super".equals(((J.FieldAccess) receiver).getSimpleName());
    }
}
