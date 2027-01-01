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
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.Statement;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static java.util.Collections.singleton;

import static org.openrewrite.staticanalysis.SideEffects.mayHaveSideEffects;
import static org.openrewrite.staticanalysis.SideEffects.mayThrow;

@Getter
public class RemoveUnconditionalValueOverwrite extends Recipe {

    final String displayName = "Map values should not be replaced unconditionally";

    final String description = "When `map.put(key, value)` is called twice in a row with the same key, or the same array element " +
            "or Python `dict` entry is assigned twice in a row, the first write is dead code because its value " +
            "is immediately overwritten. Remove the first write to make the intent clear.";

    final Set<String> tags = singleton("RSPEC-S4143");

    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(5);

    private static final MethodMatcher MAP_PUT = new MethodMatcher("java.util.Map put(..)", true);
    private static final MethodMatcher JS_MAP_SET = new MethodMatcher("Map set(..)", true);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {

            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block b = super.visitBlock(block, ctx);
                List<Statement> statements = b.getStatements();

                return b.withStatements(ListUtils.map(statements, (i, stmt) -> {
                    if (i >= statements.size() - 1) {
                        return stmt;
                    }

                    Expression key = extractMapPutKey(stmt);
                    Expression receiver = extractMapPutReceiver(stmt);
                    if (key == null || receiver == null) {
                        return stmt;
                    }

                    Statement next = statements.get(i + 1);
                    Expression nextKey = extractMapPutKey(next);
                    Expression nextReceiver = extractMapPutReceiver(next);
                    if (nextKey == null || nextReceiver == null) {
                        return stmt;
                    }

                    if (SemanticallyEqual.areEqual(key, nextKey) &&
                        SemanticallyEqual.areEqual(receiver, nextReceiver) &&
                        !discardsSideEffects(stmt) &&
                        !mayDependOnFirstWrite(next)) {
                        return null;
                    }
                    return stmt;
                }));
            }

            /**
             * The overwritten call is dead, but the expressions it evaluates on the way are not: dropping the
             * statement also drops the receiver, the key and the value it would have computed.
             */
            private boolean discardsSideEffects(Statement stmt) {
                if (stmt instanceof J.Assignment) {
                    J.Assignment assignment = (J.Assignment) stmt;
                    return mayHaveSideEffects(assignment.getVariable()) ||
                           mayHaveSideEffects(assignment.getAssignment());
                }
                J.MethodInvocation method = (J.MethodInvocation) stmt;
                if (mayHaveSideEffects(method.getSelect())) {
                    return true;
                }
                for (Expression argument : method.getArguments()) {
                    if (mayHaveSideEffects(argument)) {
                        return true;
                    }
                }
                return false;
            }

            /**
             * The second value is evaluated after the first write. It may read what was written, as in
             * {@code a[i] = a[i] + 1}, and if it throws, the first value stays.
             */
            private boolean mayDependOnFirstWrite(Statement next) {
                Expression value = next instanceof J.Assignment ? ((J.Assignment) next).getAssignment() :
                        ((J.MethodInvocation) next).getArguments().get(1);
                return mayHaveSideEffects(value) || mayThrow(value);
            }

            private Expression extractMapPutKey(Statement stmt) {
                // Python dict subscript assignment: `d[key] = value`
                if (stmt instanceof J.Assignment && ((J.Assignment) stmt).getVariable() instanceof J.ArrayAccess) {
                    return ((J.ArrayAccess) ((J.Assignment) stmt).getVariable()).getDimension().getIndex();
                }
                if (!(stmt instanceof J.MethodInvocation)) {
                    return null;
                }
                J.MethodInvocation method = (J.MethodInvocation) stmt;
                if ((MAP_PUT.matches(method) || JS_MAP_SET.matches(method)) &&
                    method.getArguments().size() >= 2) {
                    return method.getArguments().get(0);
                }
                return null;
            }

            private Expression extractMapPutReceiver(Statement stmt) {
                // Python dict subscript assignment: `d[key] = value`
                if (stmt instanceof J.Assignment && ((J.Assignment) stmt).getVariable() instanceof J.ArrayAccess) {
                    return ((J.ArrayAccess) ((J.Assignment) stmt).getVariable()).getIndexed();
                }
                if (!(stmt instanceof J.MethodInvocation)) {
                    return null;
                }
                J.MethodInvocation method = (J.MethodInvocation) stmt;
                if ((MAP_PUT.matches(method) || JS_MAP_SET.matches(method)) &&
                    method.getSelect() != null) {
                    return method.getSelect();
                }
                return null;
            }
        };
    }
}
