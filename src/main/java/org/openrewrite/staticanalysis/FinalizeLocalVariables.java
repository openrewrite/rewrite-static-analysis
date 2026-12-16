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
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.trait.VariableAccess;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.ruby.RubyFileChecker;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static java.util.Collections.emptyList;

public class FinalizeLocalVariables extends Recipe {

    @Getter
    final String displayName = "Finalize local variables";

    @Getter
    final String description = "Adds the `final` modifier keyword to local variables which are not reassigned.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(Preconditions.not(new RubyFileChecker<>()), new JavaIsoVisitor<ExecutionContext>() {

            @Override
            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                J.VariableDeclarations mv = super.visitVariableDeclarations(multiVariable, ctx);

                if (mv.hasModifier(J.Modifier.Type.Final)) {
                    return mv;
                }

                if (mv.getVariables().stream().anyMatch(nv -> nv.getInitializer() == null)) {
                    return mv;
                }

                // Skip known cases where a `final` modifier looks out of place
                J parentTreeCursor = getCursor().getParentTreeCursor().getValue();
                if (parentTreeCursor instanceof J.ForLoop.Control ||
                        parentTreeCursor instanceof J.Try.Resource) {
                    return mv;
                }

                if (mv.getVariables().stream().anyMatch(v -> v.isField(getCursor()))) {
                    return mv;
                }

                // ignores anonymous class fields, contributed code for issue #181
                Object parentScope = this.getCursorToParentScope(this.getCursor()).getValue();
                if (parentScope instanceof J.NewClass || parentScope instanceof SourceFile) {
                    return mv;
                }

                if (mv.getVariables().stream().allMatch(v -> Scope.bindingOf(getCursor(), v).filter(Scope.Binding::isEffectivelyFinal).isPresent())) {
                    // A new Java constant variable can change string interning, conditional expression types,
                    // and loop reachability. Effectively final alone does not preserve those behaviors.
                    if (getCursor().firstEnclosing(J.CompilationUnit.class) != null &&
                        mv.getVariables().stream().anyMatch(v -> isConstantType(v.getType()) &&
                                mayBeConstant(new Cursor(new Cursor(getCursor(), v), v.getInitializer()), new HashSet<>()) &&
                                Scope.bindingOf(getCursor(), v)
                                        .map(binding -> hasConstantSensitiveUse(binding, new HashSet<>())).orElse(true))) {
                        return mv;
                    }
                    mv = maybeAutoFormat(mv,
                            mv.withModifiers(
                                    ListUtils.concat(mv.getModifiers(), new J.Modifier(Tree.randomId(), Space.EMPTY, Markers.EMPTY, null, J.Modifier.Type.Final, emptyList()))
                            ), ctx);
                }

                return mv;
            }

            private boolean isConstantType(JavaType type) {
                return type instanceof JavaType.Primitive || TypeUtils.isString(type);
            }

            private boolean hasConstantSensitiveUse(Scope.Binding binding, Set<UUID> visited) {
                if (!visited.add(binding.getTree().getId())) {
                    return false;
                }
                for (Cursor reference : (Iterable<Cursor>) binding.references()::iterator) {
                    Cursor child = reference;
                    for (Cursor parent = reference.getParentTreeCursor(); parent != null;
                         child = parent, parent = parent.getParentTreeCursor()) {
                        Object tree = parent.getValue();
                        if (tree instanceof J.Binary && TypeUtils.isString(((J.Binary) tree).getType()) &&
                            mayBeConstant(parent, new HashSet<>())) {
                            return true;
                        }
                        if (tree instanceof J.Ternary && ((J.Ternary) tree).getType() instanceof JavaType.Primitive &&
                            ((J.Ternary) tree).getType() != JavaType.Primitive.Boolean &&
                            !TypeUtils.isString(((J.Ternary) tree).getType())) {
                            return true;
                        }
                        if (tree instanceof J.ControlParentheses &&
                            (parent.getParentTreeCursor().getValue() instanceof J.WhileLoop ||
                             parent.getParentTreeCursor().getValue() instanceof J.DoWhileLoop) &&
                            mayBeConstant(new Cursor(parent, ((J.ControlParentheses<?>) tree).getTree()), new HashSet<>())) {
                            return true;
                        }
                        if (tree instanceof J.ForLoop.Control &&
                            ((J.ForLoop.Control) tree).getCondition() == child.getValue() &&
                            mayBeConstant(child, new HashSet<>())) {
                            return true;
                        }
                        if (tree instanceof J.VariableDeclarations.NamedVariable) {
                            J.VariableDeclarations.NamedVariable alias = (J.VariableDeclarations.NamedVariable) tree;
                            if (isConstantType(alias.getType()) && alias.getInitializer() != null &&
                                mayBeConstant(new Cursor(parent, alias.getInitializer()), new HashSet<>())) {
                                Optional<Scope.Binding> target = Scope.bindingOf(parent, alias);
                                if (target.isPresent() &&
                                    (target.get().getKind() != Scope.Kind.LOCAL &&
                                     ((J.VariableDeclarations) parent.getParentTreeCursor().getValue()).hasModifier(J.Modifier.Type.Final) ||
                                     target.get().isEffectivelyFinal() && hasConstantSensitiveUse(target.get(), visited))) {
                                    return true;
                                }
                            }
                            break;
                        }
                        // Constant expressions cannot flow through calls or across statement boundaries.
                        if (tree instanceof J.MethodInvocation || tree instanceof J.NewClass ||
                            tree instanceof J.Return || tree instanceof J.Block || tree instanceof J.Lambda) {
                            break;
                        }
                    }
                }
                return false;
            }

            private boolean mayBeConstant(Cursor cursor, Set<UUID> visited) {
                Object tree = cursor.getValue();
                if (tree instanceof J.Literal) {
                    return ((J.Literal) tree).getValue() != null;
                } else if (tree instanceof J.Parentheses) {
                    return mayBeConstant(new Cursor(cursor, ((J.Parentheses<?>) tree).getTree()), visited);
                } else if (tree instanceof J.Unary) {
                    return !((J.Unary) tree).getOperator().isModifying() &&
                           mayBeConstant(new Cursor(cursor, ((J.Unary) tree).getExpression()), visited);
                } else if (tree instanceof J.Binary) {
                    J.Binary binary = (J.Binary) tree;
                    return mayBeConstant(new Cursor(cursor, binary.getLeft()), new HashSet<>(visited)) &&
                           mayBeConstant(new Cursor(cursor, binary.getRight()), new HashSet<>(visited));
                } else if (tree instanceof J.Ternary) {
                    J.Ternary ternary = (J.Ternary) tree;
                    return mayBeConstant(new Cursor(cursor, ternary.getCondition()), new HashSet<>(visited)) &&
                           mayBeConstant(new Cursor(cursor, ternary.getTruePart()), new HashSet<>(visited)) &&
                           mayBeConstant(new Cursor(cursor, ternary.getFalsePart()), new HashSet<>(visited));
                } else if (tree instanceof J.TypeCast) {
                    J.TypeCast cast = (J.TypeCast) tree;
                    return isConstantType(cast.getType()) && mayBeConstant(new Cursor(cursor, cast.getExpression()), visited);
                } else if (tree instanceof J.FieldAccess) {
                    JavaType.Variable field = ((J.FieldAccess) tree).getName().getFieldType();
                    return field != null && field.hasFlags(Flag.Final) && isConstantType(field.getType());
                } else if (tree instanceof J.Identifier) {
                    J.Identifier identifier = (J.Identifier) tree;
                    Optional<Scope.Binding> binding = new VariableAccess(cursor).getBinding();
                    if (binding.isPresent()) {
                        if (binding.get().getKind() == Scope.Kind.PARAMETER ||
                            !visited.add(binding.get().getTree().getId())) {
                            return false;
                        }
                        Optional<Cursor> declaration = binding.get().getDeclaration();
                        if (declaration.isPresent() && declaration.get().getValue() instanceof J.VariableDeclarations.NamedVariable) {
                            J.VariableDeclarations.NamedVariable variable = declaration.get().getValue();
                            return isConstantType(variable.getType()) && variable.getInitializer() != null &&
                                   binding.get().isEffectivelyFinal() &&
                                   mayBeConstant(new Cursor(declaration.get(), variable.getInitializer()), visited);
                        }
                    }
                    JavaType.Variable field = identifier.getFieldType();
                    return field != null && field.hasFlags(Flag.Final) && isConstantType(field.getType());
                }
                return false;
            }

            private Cursor getCursorToParentScope(final Cursor cursor) {
                return cursor.dropParentUntil(is -> is instanceof J.NewClass || is instanceof J.ClassDeclaration || is instanceof SourceFile);
            }
        });
    }
}
