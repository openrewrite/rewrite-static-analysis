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
import org.openrewrite.java.search.UsesField;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static java.util.Collections.singleton;

public class NoEmptyCollectionWithRawType extends Recipe {

    @Getter
    final String displayName = "Use `Collections#emptyList()`, `emptyMap()`, and `emptySet()`";

    @Getter
    final String description = "Replaces `Collections#EMPTY_...` with methods that return " +
            "generic types. The raw-typed constant fields bypass generics " +
            "checks, which can hide type mismatches that only surface as " +
            "`ClassCastException` at runtime.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1596");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesField<>("java.util.Collections", "EMPTY_*"), new JavaVisitor<ExecutionContext>() {
            final Map<String, String> updateFields = new HashMap<>();

            {
                updateFields.put("EMPTY_LIST", "emptyList");
                updateFields.put("EMPTY_MAP", "emptyMap");
                updateFields.put("EMPTY_SET", "emptySet");
            }

            @Override
            public J visitImport(J.Import anImport, ExecutionContext ctx) {
                // Imports are updated only for converted uses; a cast may still need the constant.
                return anImport;
            }

            @Override
            public J visitFieldAccess(J.FieldAccess fieldAccess, ExecutionContext ctx) {
                J.Identifier name = fieldAccess.getName();
                JavaType.Variable varType = name.getFieldType();
                if (varType != null && updateFields.containsKey(varType.getName()) &&
                    TypeUtils.isOfClassType(varType.getOwner(), "java.util.Collections")) {
                    if (needsRawType()) {
                        return fieldAccess;
                    }
                    return JavaTemplate.builder("java.util.Collections." + updateFields.get(varType.getName()) + "()")
                            .contextSensitive() // context sensitive due to generics
                            .build()
                            .<J.MethodInvocation>apply(getCursor(), fieldAccess.getCoordinates().replace())
                            .withSelect(fieldAccess.getTarget());
                }
                return super.visitFieldAccess(fieldAccess, ctx);
            }

            @Override
            public J visitIdentifier(J.Identifier identifier, ExecutionContext ctx) {
                JavaType.Variable varType = identifier.getFieldType();
                if (varType != null && updateFields.containsKey(varType.getName()) &&
                    TypeUtils.isOfClassType(varType.getOwner(), "java.util.Collections")) {
                    if (needsRawType()) {
                        return identifier;
                    }
                    maybeRemoveImport("java.util.Collections." + varType.getName());
                    maybeAddImport("java.util.Collections", updateFields.get(varType.getName()));
                    return JavaTemplate.builder(updateFields.get(varType.getName()) + "()")
                            .contextSensitive() // context sensitive due to generics
                            .staticImports("java.util.Collections." + updateFields.get(varType.getName()))
                            .build()
                            .apply(getCursor(), identifier.getCoordinates().replace());
                }
                return identifier;
            }

            /**
             * As the operand of a cast and as the receiver of a call, {@code emptyList()} is a {@code List<Object>}. What
             * comes from it does not convert to other types, as what comes from a raw {@code List} does.
             */
            private boolean needsRawType() {
                Cursor child = getCursor();
                Cursor parent = child.getParentTreeCursor();
                while (parent.getValue() instanceof J.Parentheses || parent.getValue() instanceof J.ControlParentheses) {
                    child = parent;
                    parent = parent.getParentTreeCursor();
                }
                return parent.getValue() instanceof J.TypeCast ||
                       parent.getValue() instanceof J.MethodInvocation &&
                       ((J.MethodInvocation) parent.getValue()).getSelect() == child.getValue();
            }
        });
    }
}
