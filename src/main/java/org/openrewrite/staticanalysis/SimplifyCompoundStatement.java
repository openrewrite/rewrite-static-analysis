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
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.cleanup.SimplifyBooleanExpressionVisitor;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JLeftPadded;
import org.openrewrite.java.tree.JavaType;

public class SimplifyCompoundStatement extends Recipe {
    @Getter
    final String displayName = "Simplify compound statement";

    @Getter
    final String description = "Fixes or removes useless compound statements. For example, removing `b &= true`, and replacing `b &= false` with `b = false`.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaVisitor<ExecutionContext>() {
            @Override
            public @Nullable J visitAssignmentOperation(J.AssignmentOperation assignOp, ExecutionContext ctx) {
                J.AssignmentOperation.Type operator = assignOp.getOperator();
                // `b &= true` and `b &= false` both throw where a Java `Boolean` is null
                boolean unboxes = getCursor().firstEnclosing(SourceFile.class) instanceof J.CompilationUnit &&
                        assignOp.getVariable().getType() != JavaType.Primitive.Boolean;
                if (!unboxes && (operator == J.AssignmentOperation.Type.BitAnd || operator == J.AssignmentOperation.Type.BitOr)) {
                    // `b &= true` and `b |= false` leave `b` unchanged
                    boolean identity = operator == J.AssignmentOperation.Type.BitAnd;
                    Cursor parent = getCursor().getParentOrThrow();
                    Expression simplified = (Expression) new SimplifyBooleanExpressionVisitor()
                            .visitNonNull(assignOp.getAssignment(), ctx, parent);
                    simplified = (Expression) new SimplifyBooleanExpressionVisitor()
                            .visitNonNull(simplified, ctx, parent);
                    if (J.Literal.isLiteralValue(simplified, identity)) {
                        if (!StatementRemoval.isTargetRemovable(getCursor(), assignOp.getVariable())) {
                            return super.visitAssignmentOperation(assignOp, ctx);
                        }
                        return StatementRemoval.remove(getCursor(), assignOp);
                    }
                    if (J.Literal.isLiteralValue(simplified, !identity)) {
                        return maybeAutoFormat(
                                assignOp,
                                new J.Assignment(
                                        Tree.randomId(),
                                        assignOp.getPrefix(),
                                        assignOp.getMarkers(),
                                        assignOp.getVariable(),
                                        JLeftPadded.build(simplified),
                                        assignOp.getType()
                                ),
                                ctx
                        );
                    }
                }
                return super.visitAssignmentOperation(assignOp, ctx);
            }
        };
    }
}
