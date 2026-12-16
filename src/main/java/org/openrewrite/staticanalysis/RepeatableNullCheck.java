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

import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;

/**
 * A repeated null-check operand must keep the same value without invoking user code or reading a volatile.
 * Keep other expression shapes until their repeated evaluation can be established from the syntax.
 */
final class RepeatableNullCheck {
    private RepeatableNullCheck() {
    }

    static boolean isRepeatable(Expression expression) {
        Expression e = expression.unwrap();
        if (e instanceof J.Literal) {
            return true;
        }
        if (e instanceof J.Identifier) {
            J.Identifier identifier = (J.Identifier) e;
            JavaType.Variable variable = identifier.getFieldType();
            return variable != null ? !variable.hasFlags(Flag.Volatile) :
                    "this".equals(identifier.getSimpleName()) || "super".equals(identifier.getSimpleName());
        }
        if (e instanceof J.FieldAccess) {
            J.FieldAccess field = (J.FieldAccess) e;
            JavaType.Variable variable = field.getName().getFieldType();
            if (variable == null || variable.hasFlags(Flag.Volatile)) {
                return false;
            }
            Expression target = field.getTarget();
            // A type name used to qualify a static field is not a variable read.
            if (variable.hasFlags(Flag.Static) && target instanceof J.Identifier &&
                    ((J.Identifier) target).getFieldType() == null) {
                return true;
            }
            return isRepeatable(target);
        }
        return false;
    }
}
