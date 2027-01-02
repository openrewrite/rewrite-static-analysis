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
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.staticanalysis.groovy.GroovyFileChecker;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.util.Set;

import static java.util.Collections.singleton;

public class AvoidBoxedBooleanExpressions extends Recipe {
    @Getter
    final String displayName = "Avoid boxed boolean expressions";

    @Getter
    final String description = "Under certain conditions the `java.lang.Boolean` type is used as an " +
            "expression, and it may throw a `NullPointerException` if the value is null. " +
            "Using `Boolean.TRUE.equals(...)` guards against unboxing a `null` reference " +
            "in `if` and ternary conditions. " +
            "A negated condition `!b` becomes `!Boolean.TRUE.equals(b)`, so `null` counts as `false` in both `b` and `!b`. " +
            "Only Java and Groovy sources are changed.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S5411");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        // Java and Groovy only: in Scala `Boolean` is `scala.Boolean`, which has no `TRUE`
        TreeVisitor<?, ExecutionContext> javaOrGroovy = Preconditions.or(new JavaFileChecker<>(), new GroovyFileChecker<>());
        return Preconditions.check(Preconditions.and(javaOrGroovy, new UsesType<>("java.lang.Boolean", true)), new JavaVisitor<ExecutionContext>() {
            @Override
            public Expression visitExpression(Expression expression, ExecutionContext ctx) {
                Expression e = (Expression) super.visitExpression(expression, ctx);
                if (TypeUtils.isOfClassType(e.getType(), "java.lang.Boolean")) {
                    if (isControlExpression(expression) && !isLombokNonNullParameter(e)) {
                        return JavaTemplate.apply("Boolean.TRUE.equals(#{any(java.lang.Boolean)})",
                                updateCursor(e), e.getCoordinates().replace(), e);
                    }
                }
                return e;
            }

            @Override
            public J visitUnary(J.Unary unary, ExecutionContext ctx) {
                J.Unary un = (J.Unary) super.visitUnary(unary, ctx);
                if (J.Unary.Type.Not == un.getOperator() && TypeUtils.isOfClassType(un.getExpression().getType(), "java.lang.Boolean") &&
                        isControlExpression(unary) && !isLombokNonNullParameter(un.getExpression())) {
                    // Not `Boolean.FALSE.equals(..)`: that would treat null as true, so `if (!allowed) deny()` would let null through
                    return JavaTemplate.apply("!Boolean.TRUE.equals(#{any(java.lang.Boolean)})",
                            updateCursor(un), un.getCoordinates().replace(), un.getExpression());
                }
                return un;
            }

            private boolean isControlExpression(Expression expression) {
                Cursor parentCursor = getCursor().getParentTreeCursor();
                if (parentCursor.getValue() instanceof J.ControlParentheses &&
                        parentCursor.getParentTreeCursor().getValue() instanceof J.If) {
                    return true;
                }
                if (parentCursor.getValue() instanceof J.Ternary) {
                    return ((J.Ternary) parentCursor.getValue()).getCondition() == expression;
                }
                return false;
            }

            private boolean isLombokNonNullParameter(Expression expression) {
                if (!(expression instanceof J.Identifier)) {
                    return false;
                }
                J.MethodDeclaration method = getCursor().firstEnclosing(J.MethodDeclaration.class);
                if (method == null) {
                    return false;
                }
                String name = ((J.Identifier) expression).getSimpleName();
                for (J parameter : method.getParameters()) {
                    if (parameter instanceof J.VariableDeclarations) {
                        J.VariableDeclarations declarations = (J.VariableDeclarations) parameter;
                        if (declarations.getVariables().stream().anyMatch(variable -> name.equals(variable.getName().getSimpleName())) &&
                            declarations.getLeadingAnnotations().stream().anyMatch(annotation ->
                                    TypeUtils.isOfClassType(annotation.getType(), "lombok.NonNull"))) {
                            return true;
                        }
                    }
                }
                return false;
            }
        });
    }
}
