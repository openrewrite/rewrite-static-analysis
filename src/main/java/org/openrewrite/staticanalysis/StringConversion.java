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

import org.openrewrite.Cursor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Removing a String conversion can introduce a constant expression. Constant concatenations are interned,
 * constant variables can be inlined at other uses, and constant loop conditions can make code unreachable.
 */
final class StringConversion {
    private static final MethodMatcher TO_STRING = new MethodMatcher("java.lang.String toString()");
    private static final MethodMatcher VALUE_OF = new MethodMatcher("java.lang.String valueOf(..)");

    private StringConversion() {
    }

    static boolean createsConstantExpression(Cursor cursor, Expression replacement) {
        if (!potentiallyConstant(cursor, replacement) || isDiscardedLocalAssignment(cursor)) {
            return false;
        }
        Object child = cursor.getValue();
        for (Cursor parent = cursor.getParentTreeCursor(); !parent.isRoot(); parent = parent.getParentTreeCursor()) {
            Object value = parent.getValue();
            if (value instanceof J.Parentheses || value instanceof J.ControlParentheses) {
                child = value;
                continue;
            }
            if (value instanceof J.Binary) {
                J.Binary binary = (J.Binary) value;
                Expression other = binary.getLeft() == child ? binary.getRight() : binary.getLeft();
                if (!potentiallyConstant(cursor, other)) {
                    return false;
                }
                if (binary.getOperator() == J.Binary.Type.Addition && TypeUtils.isString(binary.getType())) {
                    return true;
                }
            } else if (value instanceof J.Unary) {
                if (((J.Unary) value).getOperator().isModifying()) {
                    return false;
                }
            } else if (value instanceof J.TypeCast) {
                if (!constantType(((J.TypeCast) value).getType())) {
                    return false;
                }
            } else if (value instanceof J.Ternary) {
                J.Ternary ternary = (J.Ternary) value;
                if (ternary.getCondition() != child && !potentiallyConstant(cursor, ternary.getCondition()) ||
                        ternary.getTruePart() != child && !potentiallyConstant(cursor, ternary.getTruePart()) ||
                        ternary.getFalsePart() != child && !potentiallyConstant(cursor, ternary.getFalsePart())) {
                    return false;
                }
            } else if (value instanceof J.VariableDeclarations.NamedVariable) {
                J.VariableDeclarations.NamedVariable variable = (J.VariableDeclarations.NamedVariable) value;
                return variable.getVariableType() != null && variable.getVariableType().hasFlags(Flag.Final) &&
                        constantType(variable.getType());
            } else {
                return value instanceof J.WhileLoop || value instanceof J.DoWhileLoop || value instanceof J.ForLoop.Control;
            }
            child = value;
        }
        return false;
    }

    private static boolean isDiscardedLocalAssignment(Cursor cursor) {
        Cursor assignmentCursor = cursor;
        while (!assignmentCursor.isRoot() && !(assignmentCursor.getValue() instanceof J.Assignment)) {
            assignmentCursor = assignmentCursor.getParentTreeCursor();
        }
        if (assignmentCursor.isRoot() || !(assignmentCursor.getValue() instanceof J.Assignment)) {
            return false;
        }
        J.Assignment assignment = assignmentCursor.getValue();
        if (!(assignment.getVariable() instanceof J.Identifier) || !potentiallyConstant(cursor, assignment.getAssignment())) {
            return false;
        }
        J.Identifier variable = (J.Identifier) assignment.getVariable();
        JavaType.Variable type = variable.getFieldType();
        if (type == null || !(type.getOwner() instanceof JavaType.Method)) {
            return false;
        }
        Cursor parent = assignmentCursor.getParentTreeCursor();
        if (!(parent.getValue() instanceof J.Block)) {
            return false;
        }
        List<Statement> statements = ((J.Block) parent.getValue()).getStatements();
        int index = statements.indexOf(assignment);
        if (index < 0 || index + 1 >= statements.size() || !(statements.get(index + 1) instanceof J.Assignment)) {
            return false;
        }
        J.Assignment next = (J.Assignment) statements.get(index + 1);
        if (!(next.getVariable() instanceof J.Identifier) ||
                !type.equals(((J.Identifier) next.getVariable()).getFieldType())) {
            return false;
        }
        // A declaration in this block keeps the discarded value out of an enclosing catch or finally.
        boolean declaredHere = false;
        for (int i = 0; i < index && !declaredHere; i++) {
            if (statements.get(i) instanceof J.VariableDeclarations) {
                for (J.VariableDeclarations.NamedVariable declared : ((J.VariableDeclarations) statements.get(i)).getVariables()) {
                    declaredHere |= type.equals(declared.getVariableType());
                }
            }
        }
        if (!declaredHere) {
            return false;
        }
        AtomicBoolean read = new AtomicBoolean();
        new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                if (type.equals(identifier.getFieldType())) {
                    found.set(true);
                }
                return identifier;
            }
        }.visit(next.getAssignment(), read);
        return !read.get();
    }

    private static boolean constantType(JavaType type) {
        return TypeUtils.isString(type) || type instanceof JavaType.Primitive &&
                type != JavaType.Primitive.Null && type != JavaType.Primitive.Void && type != JavaType.Primitive.None;
    }

    // A final parameter has no initializer and cannot be a Java constant variable.
    private static boolean isParameter(Cursor cursor, JavaType.Variable variable) {
        for (Cursor scope = cursor; !scope.isRoot(); scope = scope.getParentTreeCursor()) {
            Object tree = scope.getValue();
            List<? extends J> parameters;
            if (tree instanceof J.MethodDeclaration) {
                parameters = ((J.MethodDeclaration) tree).getParameters();
            } else if (tree instanceof J.Lambda) {
                parameters = ((J.Lambda) tree).getParameters().getParameters();
            } else {
                continue;
            }
            for (J parameter : parameters) {
                if (parameter instanceof J.VariableDeclarations) {
                    for (J.VariableDeclarations.NamedVariable named : ((J.VariableDeclarations) parameter).getVariables()) {
                        if (variable.equals(named.getVariableType())) {
                            return true;
                        }
                    }
                } else if (parameter instanceof J.Identifier &&
                        variable.equals(((J.Identifier) parameter).getFieldType())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean potentiallyConstant(Cursor cursor, Expression expression) {
        Expression e = expression.unwrap();
        if (!constantType(e.getType())) {
            return false;
        }
        if (e instanceof J.Literal) {
            return ((J.Literal) e).getValue() != null;
        }
        if (e instanceof J.Identifier) {
            JavaType.Variable variable = ((J.Identifier) e).getFieldType();
            return variable == null || variable.hasFlags(Flag.Final) && !isParameter(cursor, variable);
        }
        if (e instanceof J.FieldAccess) {
            JavaType.Variable variable = ((J.FieldAccess) e).getName().getFieldType();
            return variable == null || variable.hasFlags(Flag.Final);
        }
        // Sibling conversions may be removed during the same visitor pass. Keep a call when
        // removing both could create a constant, even if the parent cursor still has both calls.
        if (e instanceof J.MethodInvocation) {
            J.MethodInvocation method = (J.MethodInvocation) e;
            if (TO_STRING.matches(method) && method.getSelect() != null) {
                return potentiallyConstant(cursor, method.getSelect());
            }
            return VALUE_OF.matches(method) && method.getArguments().size() == 1 &&
                    potentiallyConstant(cursor, method.getArguments().get(0));
        }
        if (e instanceof J.Binary) {
            return potentiallyConstant(cursor, ((J.Binary) e).getLeft()) && potentiallyConstant(cursor, ((J.Binary) e).getRight());
        }
        if (e instanceof J.Unary) {
            return !((J.Unary) e).getOperator().isModifying() && potentiallyConstant(cursor, ((J.Unary) e).getExpression());
        }
        if (e instanceof J.TypeCast) {
            return potentiallyConstant(cursor, ((J.TypeCast) e).getExpression());
        }
        if (e instanceof J.Ternary) {
            J.Ternary ternary = (J.Ternary) e;
            return potentiallyConstant(cursor, ternary.getCondition()) && potentiallyConstant(cursor, ternary.getTruePart()) &&
                    potentiallyConstant(cursor, ternary.getFalsePart());
        }
        return false;
    }
}
