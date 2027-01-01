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
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.trait.VariableAccess;
import org.openrewrite.java.tree.*;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@EqualsAndHashCode(callSuper = false)
@Value
public class NoFinalizedLocalVariables extends Recipe {

    @Option(displayName = "Exclude method parameters",
            description = "If true, do not remove final from method parameters.",
            required = false)
    @Nullable
    Boolean excludeMethodParameters;

    String displayName = "Don't use final on local variables";

    String description = "Remove the `final` modifier keyword from local variables regardless of whether they are used within a local class or an anonymous class.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                J.VariableDeclarations mv = super.visitVariableDeclarations(multiVariable, ctx);

                if (!mv.hasModifier(J.Modifier.Type.Final)) {
                    return mv;
                }

                Tree parent = getCursor().getParentTreeCursor().getValue();
                if (parent instanceof J.MethodDeclaration || parent instanceof J.Lambda || parent instanceof J.Lambda.Parameters) {
                    if (Boolean.TRUE.equals(excludeMethodParameters)) {
                        return mv;
                    }
                    return removeFinal(mv);
                }

                Iterator<Object> cursorPath = getCursor().getPath();
                while (cursorPath.hasNext()) {
                    Object next = cursorPath.next();
                    if (next instanceof J.Block) {
                        while (cursorPath.hasNext()) {
                            next = cursorPath.next();
                            if (next instanceof J.ClassDeclaration || next instanceof J.NewClass) {
                                // this variable is a field
                                return mv;
                            }
                            if (next instanceof J.MethodDeclaration || next instanceof J.Lambda) {
                                return removeFinal(mv);
                            }
                        }
                        break;
                    }
                }

                return mv;
            }

            private J.VariableDeclarations removeFinal(J.VariableDeclarations mv) {
                if (mv.getVariables().stream().anyMatch(variable -> Scope.bindingOf(getCursor(), variable)
                        .map(binding -> needsConstant(binding, new HashSet<>())).orElse(false))) {
                    return mv;
                }
                J.VariableDeclarations v = mv.withModifiers(ListUtils.filter(mv.getModifiers(),
                        m -> m.getType() != J.Modifier.Type.Final));
                if (v.getModifiers().isEmpty() && v.getTypeExpression() != null) {
                    v = v.withTypeExpression(v.getTypeExpression().withPrefix(v.getTypeExpression().getPrefix()
                            .withWhitespace(v.getLeadingAnnotations().isEmpty() ? "" : " ")));
                }
                return v;
            }

            private boolean needsConstant(Scope.Binding binding, Set<UUID> visited) {
                if (!visited.add(binding.getTree().getId())) {
                    return false;
                }
                for (Cursor reference : (Iterable<Cursor>) binding.references()::iterator) {
                    boolean constantString = false;
                    Cursor child = reference;
                    for (Cursor parent = reference.getParentTreeCursor(); parent != null;
                         child = parent, parent = parent.getParentTreeCursor()) {
                        Object tree = parent.getValue();
                        if (tree instanceof J.Case) {
                            Tree label = child.getValue();
                            if (((J.Case) tree).getCaseLabels().stream().anyMatch(value -> value.isScope(label))) {
                                return true;
                            }
                            break;
                        }
                        if (isLoopCondition(parent, child.getValue()) && isConstant(child, new HashSet<>())) {
                            return true;
                        }
                        if (child.getValue() instanceof Expression && isNarrowed(parent, child.getValue()) &&
                            isConstant(child, new HashSet<>())) {
                            return true;
                        }
                        if (tree instanceof J.Binary && TypeUtils.isString(((J.Binary) tree).getType())) {
                            // An outer, nonconstant concatenation still creates a fresh String on both sides.
                            constantString = isConstant(parent, new HashSet<>());
                        }
                        if (tree instanceof J.VariableDeclarations.NamedVariable) {
                            if (constantString) {
                                return true;
                            }
                            J.VariableDeclarations.NamedVariable alias = (J.VariableDeclarations.NamedVariable) tree;
                            if (((J.VariableDeclarations) parent.getParentTreeCursor().getValue()).hasModifier(J.Modifier.Type.Final) &&
                                alias.getInitializer() != null && isConstant(new Cursor(parent, alias.getInitializer()), new HashSet<>())) {
                                Optional<Scope.Binding> target = Scope.bindingOf(parent, alias);
                                if (target.isPresent() && needsConstant(target.get(), visited)) {
                                    return true;
                                }
                            }
                            break;
                        }
                        if (tree instanceof J.MethodInvocation || tree instanceof J.NewClass || tree instanceof J.Return ||
                            tree instanceof J.Assignment || tree instanceof J.Block || tree instanceof J.Lambda) {
                            break;
                        }
                    }
                    if (constantString) {
                        return true;
                    }
                }
                return false;
            }

            /**
             * Java narrows an {@code int} to a {@code byte}, {@code short} or {@code char} without a cast only when it
             * is a constant: in {@code byte b = i}, and in {@code condition ? i : 'x'}, which is a {@code char} then.
             */
            private boolean isNarrowed(Cursor parent, Expression child) {
                Object tree = parent.getValue();
                JavaType target = null;
                if (tree instanceof J.VariableDeclarations.NamedVariable) {
                    target = ((J.VariableDeclarations.NamedVariable) tree).getType();
                } else if (tree instanceof J.Assignment) {
                    target = ((J.Assignment) tree).getVariable().getType();
                } else if (tree instanceof J.Ternary && ((J.Ternary) tree).getCondition() != child) {
                    target = ((J.Ternary) tree).getType();
                } else if (tree instanceof J.NewArray) {
                    JavaType array = ((J.NewArray) tree).getType();
                    target = array instanceof JavaType.Array ? ((JavaType.Array) array).getElemType() : null;
                } else if (tree instanceof J.Return) {
                    Object method = parent.dropParentUntil(is -> is instanceof J.MethodDeclaration ||
                            is instanceof J.Lambda || is == Cursor.ROOT_VALUE).getValue();
                    if (method instanceof J.MethodDeclaration && ((J.MethodDeclaration) method).getReturnTypeExpression() != null) {
                        target = ((J.MethodDeclaration) method).getReturnTypeExpression().getType();
                    }
                }
                JavaType.FullyQualified boxed = TypeUtils.asFullyQualified(target);
                JavaType.Primitive narrow = boxed == null ? TypeUtils.asPrimitive(target) :
                        JavaType.Primitive.fromClassName(boxed.getFullyQualifiedName());
                return (narrow == JavaType.Primitive.Byte || narrow == JavaType.Primitive.Short ||
                        narrow == JavaType.Primitive.Char) && child.getType() != narrow;
            }

            /**
             * Java knows that {@code while (t) { }} does not complete only when {@code t} is a constant. Otherwise it asks
             * for a {@code return} after the loop.
             */
            private boolean isLoopCondition(Cursor parent, Tree child) {
                Object tree = parent.getValue();
                return tree instanceof J.WhileLoop && ((J.WhileLoop) tree).getCondition() == child ||
                       tree instanceof J.DoWhileLoop && ((J.DoWhileLoop) tree).getWhileCondition() == child ||
                       tree instanceof J.ForLoop.Control && ((J.ForLoop.Control) tree).getCondition() == child;
            }

            private boolean isConstant(Cursor cursor, Set<UUID> visited) {
                Object tree = cursor.getValue();
                if (tree instanceof J.Literal) {
                    return ((J.Literal) tree).getValue() != null;
                } else if (tree instanceof J.ControlParentheses) {
                    return isConstant(new Cursor(cursor, ((J.ControlParentheses<?>) tree).getTree()), visited);
                } else if (tree instanceof J.Parentheses) {
                    return isConstant(new Cursor(cursor, ((J.Parentheses<?>) tree).getTree()), visited);
                } else if (tree instanceof J.Unary) {
                    J.Unary unary = (J.Unary) tree;
                    return !unary.getOperator().isModifying() && isConstant(new Cursor(cursor, unary.getExpression()), visited);
                } else if (tree instanceof J.Binary) {
                    J.Binary binary = (J.Binary) tree;
                    return isConstant(new Cursor(cursor, binary.getLeft()), new HashSet<>(visited)) &&
                           isConstant(new Cursor(cursor, binary.getRight()), new HashSet<>(visited));
                } else if (tree instanceof J.Ternary) {
                    J.Ternary ternary = (J.Ternary) tree;
                    return isConstant(new Cursor(cursor, ternary.getCondition()), new HashSet<>(visited)) &&
                           isConstant(new Cursor(cursor, ternary.getTruePart()), new HashSet<>(visited)) &&
                           isConstant(new Cursor(cursor, ternary.getFalsePart()), new HashSet<>(visited));
                } else if (tree instanceof J.TypeCast) {
                    J.TypeCast cast = (J.TypeCast) tree;
                    return (cast.getType() instanceof JavaType.Primitive || TypeUtils.isString(cast.getType())) &&
                           isConstant(new Cursor(cursor, cast.getExpression()), visited);
                } else if (tree instanceof J.FieldAccess) {
                    return isConstant(new Cursor(cursor, ((J.FieldAccess) tree).getName()), visited);
                } else if (tree instanceof J.Identifier) {
                    Optional<Scope.Binding> binding = new VariableAccess(cursor).getBinding();
                    if (!binding.isPresent() || binding.get().getKind() == Scope.Kind.PARAMETER ||
                        !visited.add(binding.get().getTree().getId())) {
                        return false;
                    }
                    Optional<Cursor> declaration = binding.get().getDeclaration();
                    if (declaration.isPresent() && declaration.get().getValue() instanceof J.VariableDeclarations.NamedVariable) {
                        J.VariableDeclarations.NamedVariable variable = declaration.get().getValue();
                        return (variable.getType() instanceof JavaType.Primitive || TypeUtils.isString(variable.getType())) &&
                               ((J.VariableDeclarations) declaration.get().getParentTreeCursor().getValue()).hasModifier(J.Modifier.Type.Final) &&
                               variable.getInitializer() != null &&
                               isConstant(new Cursor(declaration.get(), variable.getInitializer()), visited);
                    }
                }
                return false;
            }
        };
    }
}
