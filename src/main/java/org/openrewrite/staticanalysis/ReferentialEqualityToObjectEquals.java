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
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JContainer;
import org.openrewrite.java.tree.JLeftPadded;
import org.openrewrite.java.tree.JRightPadded;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.java.JavaFileChecker;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.emptyList;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;

public class ReferentialEqualityToObjectEquals extends Recipe {
    @Getter
    final String displayName = "Replace referential equality operators with Object equals method invocations when the operands both override `Object.equals(Object obj)`";

    @Getter
    final String description = "Using `==` or `!=` compares object references, not the equality of two objects. " +
            "This modifies code where both sides of a binary operation (`==` or `!=`) override `Object.equals(Object obj)` " +
            "except when the comparison is within an overridden `Object.equals(Object obj)` method declaration itself. " +
            "Comparisons that show a deliberate identity check are left alone: a comparison with a `private static final` " +
            "collection or map that is created empty, returned, and otherwise only compared, such as a `new HashMap<>()` sentinel, " +
            "an assertion that two references are not the same instance right after asserting that they are equal, " +
            "and, in two nested loops over the same collection, `a != b` guarding work on both elements or `a == b` guarding `continue` or `break`. " +
            "The resulting transformation must be carefully reviewed since any modifications change the program's semantics. " +
            "When a class defines its own notion of equality through `equals`, using reference comparison is almost always a bug " +
            "that causes logically identical objects to be treated as different.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S1698");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new JavaFileChecker<>(), new ReferentialEqualityToObjectEqualityVisitor());
    }

    private static class ReferentialEqualityToObjectEqualityVisitor extends JavaVisitor<ExecutionContext> {
        private static final JavaType TYPE_OBJECT = JavaType.buildType("java.lang.Object");
        private static final MethodMatcher MAP_KEYS = new MethodMatcher("java.util.Map keySet()", true);
        private static final MethodMatcher MAP_VALUES = new MethodMatcher("java.util.Map values()", true);

        private static J.MethodInvocation asEqualsMethodInvocation(J.Binary binary, JavaType.@Nullable FullyQualified selectType) {
            // A cast, concatenation or switch binds looser than a call, so wrap it as the receiver
            Expression select = binary.getLeft().withPrefix(Space.EMPTY);
            if (select instanceof J.TypeCast || select instanceof J.Binary || select instanceof J.SwitchExpression) {
                select = new J.Parentheses<>(Tree.randomId(), Space.EMPTY, Markers.EMPTY, JRightPadded.build(select));
            }
            return new J.MethodInvocation(
                    Tree.randomId(),
                    binary.getPrefix(),
                    Markers.EMPTY,
                    new JRightPadded<>(select, Space.EMPTY, Markers.EMPTY),
                    null,
                    new J.Identifier(Tree.randomId(), Space.EMPTY, Markers.EMPTY, emptyList(), "equals", null, null),
                    JContainer.build(singletonList(new JRightPadded<>(binary.getRight().withPrefix(Space.EMPTY), Space.EMPTY, Markers.EMPTY))),
                    new JavaType.Method(
                            null,
                            Flag.Public.getBitMask(),
                            selectType,
                            "equals",
                            JavaType.Primitive.Boolean,
                            singletonList("o"),
                            singletonList(TYPE_OBJECT),
                            null, null, null, null
                    )
            );
        }

        private static J.Unary asNegatedUnary(J.MethodInvocation mi) {
            return new J.Unary(
                    Tree.randomId(),
                    Space.EMPTY,
                    Markers.EMPTY,
                    new JLeftPadded<>(Space.EMPTY, J.Unary.Type.Not, Markers.EMPTY),
                    mi,
                    JavaType.Primitive.Boolean
            );
        }

        @Override
        public J visitBinary(J.Binary binary, ExecutionContext ctx) {
            if (!isExcludedBinary(binary)) {
                JavaType.FullyQualified leftType = TypeUtils.asFullyQualified(binary.getLeft().getType());
                Optional<JavaType.Method> leftEqualsMethod = TypeUtils.findDeclaredMethod(leftType, "equals", singletonList(TYPE_OBJECT));
                JavaType.FullyQualified rightType = TypeUtils.asFullyQualified(binary.getRight().getType());
                Optional<JavaType.Method> rightEqualsMethod = TypeUtils.findDeclaredMethod(rightType, "equals", singletonList(TYPE_OBJECT));

                if (leftEqualsMethod.isPresent() && rightEqualsMethod.isPresent()) {
                    JavaType.Method leftEqualsOverride = TypeUtils.findOverriddenMethod(leftEqualsMethod.get()).orElse(null);
                    JavaType.Method rightEqualsOverride = TypeUtils.findOverriddenMethod(rightEqualsMethod.get()).orElse(null);
                    if (leftEqualsOverride != null && rightEqualsOverride != null && !TypeUtils.isOfClassType(leftEqualsMethod.get().getDeclaringType(), "java.lang.Enum") &&
                            !isIdentityCheck(binary)) {
                        J after = null;
                        if (binary.getOperator() == J.Binary.Type.Equal) {
                            after = asEqualsMethodInvocation(binary, leftType);
                        } else if (binary.getOperator() == J.Binary.Type.NotEqual) {
                            J.MethodInvocation mi = asEqualsMethodInvocation(binary, leftType);
                            after = asNegatedUnary(mi.withPrefix(Space.EMPTY)).withPrefix(binary.getPrefix());
                        }
                        if (after != null) {
                            return after;
                        }
                    }
                }
            }
            return super.visitBinary(binary, ctx);
        }

        private boolean isExcludedBinary(J.Binary binary) {
            return isInEqualsOverrideMethod() || isPrimitiveNull(binary.getRight()) || hasThisIdentifier(binary) || isBoxedTypeComparison(binary) ||
                    TypeUtils.isOfClassType(binary.getLeft().getType(), "java.lang.Enum") || TypeUtils.isOfClassType(binary.getRight().getType(), "java.lang.Enum");
        }

        private boolean isInEqualsOverrideMethod() {
            J.MethodDeclaration md = getCursor().firstEnclosing(J.MethodDeclaration.class);
            if (md != null && "equals".equals(md.getSimpleName())) {
                return TypeUtils.isOverride(md.getMethodType());
            }
            return false;
        }

        private boolean isIdentityCheck(J.Binary binary) {
            return isSentinel(binary.getLeft()) || isSentinel(binary.getRight()) ||
                    isAssertedNotSame(binary) || isElementsOfSameCollection(binary);
        }

        // A private empty `new` collection or map, returned and only compared, is a sentinel
        private boolean isSentinel(Expression expression) {
            Expression e = expression.unwrap();
            JavaType.Variable field = e instanceof J.Identifier ? ((J.Identifier) e).getFieldType() :
                    e instanceof J.FieldAccess ? ((J.FieldAccess) e).getName().getFieldType() : null;
            if (field == null || !field.hasFlags(Flag.Private, Flag.Static, Flag.Final) ||
                    !TypeUtils.isAssignableTo("java.util.Collection", field.getType()) && !TypeUtils.isAssignableTo("java.util.Map", field.getType())) {
                return false;
            }
            J.CompilationUnit cu = getCursor().firstEnclosingOrThrow(J.CompilationUnit.class);
            AtomicBoolean createdEmpty = new AtomicBoolean();
            AtomicBoolean usedOtherwise = new AtomicBoolean();
            List<JavaType.Method> getters = new ArrayList<>();
            new JavaIsoVisitor<Integer>() {
                @Override
                public J.Identifier visitIdentifier(J.Identifier identifier, Integer p) {
                    JavaType.Variable target = identifier.getFieldType();
                    if (target == null || !target.getName().equals(field.getName()) || !TypeUtils.isOfType(target.getOwner(), field.getOwner())) {
                        return identifier;
                    }
                    Cursor reference = getCursor().getParentTreeCursor();
                    if (reference.getValue() instanceof J.VariableDeclarations.NamedVariable &&
                            ((J.VariableDeclarations.NamedVariable) reference.getValue()).getName() == identifier) {
                        Expression init = Expression.unwrap(((J.VariableDeclarations.NamedVariable) reference.getValue()).getInitializer());
                        JavaType.FullyQualified created = init instanceof J.NewClass ? TypeUtils.asFullyQualified(init.getType()) : null;
                        // A class of the project may fill itself in its constructor
                        createdEmpty.set(created != null && created.getFullyQualifiedName().startsWith("java.util.") &&
                                ((J.NewClass) init).getBody() == null &&
                                ((J.NewClass) init).getArguments().stream().allMatch(J.Empty.class::isInstance));
                        return identifier;
                    }
                    if (reference.getValue() instanceof J.FieldAccess && ((J.FieldAccess) reference.getValue()).getName() == identifier) {
                        reference = reference.getParentTreeCursor();
                    }
                    while (reference.getValue() instanceof J.Parentheses) {
                        reference = reference.getParentTreeCursor();
                    }
                    Object use = reference.getValue();
                    Object returnsFrom = use instanceof J.Return ?
                            reference.dropParentUntil(v -> v instanceof J.MethodDeclaration || v instanceof J.Lambda || v instanceof J.CompilationUnit).getValue() : null;
                    if (returnsFrom instanceof J.MethodDeclaration && ((J.MethodDeclaration) returnsFrom).getMethodType() != null) {
                        getters.add(((J.MethodDeclaration) returnsFrom).getMethodType());
                    } else if (!(use instanceof J.Binary &&
                            (((J.Binary) use).getOperator() == J.Binary.Type.Equal || ((J.Binary) use).getOperator() == J.Binary.Type.NotEqual))) {
                        usedOtherwise.set(true);
                    }
                    return identifier;
                }
            }.visit(cu, 0);
            if (!createdEmpty.get() || usedOtherwise.get() || getters.isEmpty()) {
                return false;
            }
            // `defaults().add("a")` fills the constant through the method that returns it
            return !new JavaIsoVisitor<AtomicBoolean>() {
                @Override
                public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean called) {
                    Expression select = Expression.unwrap(method.getSelect());
                    JavaType.Method getter = select instanceof J.MethodInvocation ? ((J.MethodInvocation) select).getMethodType() : null;
                    if (getter != null && getters.stream().anyMatch(g -> g.getName().equals(getter.getName()) &&
                            TypeUtils.isOfType(g.getDeclaringType(), getter.getDeclaringType()) &&
                            g.getParameterTypes().size() == getter.getParameterTypes().size())) {
                        called.set(true);
                    }
                    return super.visitMethodInvocation(method, called);
                }
            }.reduce(cu, new AtomicBoolean()).get();
        }

        // Nested loops over one collection use identity to tell an element from itself
        private boolean isElementsOfSameCollection(J.Binary binary) {
            Expression left = iterableOfLoopVariable(binary.getLeft());
            Expression right = iterableOfLoopVariable(binary.getRight());
            return left != null && right != null && left != right && SemanticallyEqual.areEqual(left, right) &&
                    isSameLiveCollection(left) && passesOverSelf(binary);
        }

        // Two calls such as `load()` may return two different collections
        private static boolean isSameLiveCollection(Expression iterable) {
            Expression e = iterable.unwrap();
            if (e instanceof J.MethodInvocation && (MAP_KEYS.matches(e) || MAP_VALUES.matches(e))) {
                e = Expression.unwrap(((J.MethodInvocation) e).getSelect());
            }
            return e instanceof J.Identifier || e instanceof J.FieldAccess;
        }

        // `if (a != b) { use(a, b); }` and `if (a == b) continue;` pass over the element itself
        private boolean passesOverSelf(J.Binary binary) {
            Cursor condition = getCursor().getParentTreeCursor();
            while (condition.getValue() instanceof J.Parentheses || condition.getValue() instanceof J.ControlParentheses ||
                    binary.getOperator() == J.Binary.Type.NotEqual && condition.getValue() instanceof J.Binary &&
                            ((J.Binary) condition.getValue()).getOperator() == J.Binary.Type.And) {
                condition = condition.getParentTreeCursor();
            }
            if (!(condition.getValue() instanceof J.If) || ((J.If) condition.getValue()).getElsePart() != null) {
                return false;
            }
            Statement then = ((J.If) condition.getValue()).getThenPart();
            if (binary.getOperator() == J.Binary.Type.Equal) {
                Statement only = then instanceof J.Block && ((J.Block) then).getStatements().size() == 1 ?
                        ((J.Block) then).getStatements().get(0) : then;
                return only instanceof J.Continue || only instanceof J.Break;
            }
            String leftName = ((J.Identifier) binary.getLeft().unwrap()).getSimpleName();
            String rightName = ((J.Identifier) binary.getRight().unwrap()).getSimpleName();
            // [0] uses the left element, [1] uses the right element, [2] jumps out
            boolean[] body = new JavaIsoVisitor<boolean[]>() {
                @Override
                public J.Identifier visitIdentifier(J.Identifier identifier, boolean[] found) {
                    found[0] |= identifier.getSimpleName().equals(leftName);
                    found[1] |= identifier.getSimpleName().equals(rightName);
                    return identifier;
                }

                @Override
                public J.Return visitReturn(J.Return aReturn, boolean[] found) {
                    found[2] |= !isNested(false);
                    return super.visitReturn(aReturn, found);
                }

                @Override
                public J.Throw visitThrow(J.Throw thrown, boolean[] found) {
                    found[2] |= !isNested(false);
                    return super.visitThrow(thrown, found);
                }

                @Override
                public J.Break visitBreak(J.Break breakStatement, boolean[] found) {
                    found[2] |= breakStatement.getLabel() != null || !isNested(true);
                    return super.visitBreak(breakStatement, found);
                }

                @Override
                public J.Continue visitContinue(J.Continue continueStatement, boolean[] found) {
                    found[2] |= continueStatement.getLabel() != null || !isNested(true);
                    return super.visitContinue(continueStatement, found);
                }

                // A jump in a lambda or class, or a break in an inner loop or switch, stays there
                private boolean isNested(boolean loopOrSwitch) {
                    return getCursor().getPathAsStream().anyMatch(v -> v instanceof J.Lambda || v instanceof J.NewClass ||
                            v instanceof J.ClassDeclaration || loopOrSwitch && (v instanceof J.ForLoop || v instanceof J.ForEachLoop ||
                            v instanceof J.WhileLoop || v instanceof J.DoWhileLoop || v instanceof J.Switch || v instanceof J.SwitchExpression));
                }
            }.reduce(then, new boolean[3]);
            return body[0] && body[1] && !body[2];
        }

        private @Nullable Expression iterableOfLoopVariable(Expression expression) {
            Expression e = expression.unwrap();
            // A field of an anonymous class may hide the loop variable
            if (e instanceof J.Identifier && (((J.Identifier) e).getFieldType() == null ||
                    !(((J.Identifier) e).getFieldType().getOwner() instanceof JavaType.FullyQualified))) {
                for (Cursor c = getCursor(); c != null; c = c.getParent()) {
                    if (c.getValue() instanceof J.ForEachLoop) {
                        J.ForEachLoop.Control control = ((J.ForEachLoop) c.getValue()).getControl();
                        if (control.getVariable() instanceof J.VariableDeclarations &&
                                ((J.VariableDeclarations) control.getVariable()).getVariables().get(0).getSimpleName().equals(((J.Identifier) e).getSimpleName())) {
                            return control.getIterable();
                        }
                    }
                }
            }
            return null;
        }

        // `assertFalse(a == b)` right after `assertEquals(a, b)` checks equal objects are distinct
        private boolean isAssertedNotSame(J.Binary binary) {
            Cursor statementCursor = getCursor().dropParentWhile(p -> !(p instanceof Tree) || p instanceof J.Parentheses);
            Object statement = statementCursor.getValue();
            boolean notSame = false;
            if (statement instanceof J.Assert) {
                notSame = ((J.Assert) statement).getCondition().unwrap() == binary && binary.getOperator() == J.Binary.Type.NotEqual;
            } else if (statement instanceof J.MethodInvocation) {
                JavaType.Method method = ((J.MethodInvocation) statement).getMethodType();
                String name = ((J.MethodInvocation) statement).getSimpleName();
                notSame = (method == null || method.getReturnType() == JavaType.Primitive.Void) &&
                        ("assertFalse".equals(name) && binary.getOperator() == J.Binary.Type.Equal ||
                                "assertTrue".equals(name) && binary.getOperator() == J.Binary.Type.NotEqual);
            }
            Object block = notSame ? statementCursor.getParentTreeCursor().getValue() : null;
            if (!(block instanceof J.Block)) {
                return false;
            }
            List<Statement> statements = ((J.Block) block).getStatements();
            int index = statements.indexOf((Statement) statement);
            if (index < 1 || !(statements.get(index - 1) instanceof J.MethodInvocation)) {
                return false;
            }
            J.MethodInvocation previous = (J.MethodInvocation) statements.get(index - 1);
            if (!"assertEquals".equals(previous.getSimpleName())) {
                return false;
            }
            List<Expression> args = previous.getArguments();
            for (int i = 0; i < args.size(); i++) {
                for (int j = 0; j < args.size(); j++) {
                    if (i != j && SemanticallyEqual.areEqual(args.get(i), binary.getLeft()) && SemanticallyEqual.areEqual(args.get(j), binary.getRight())) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean isPrimitiveNull(Expression expression) {
            return expression.getType() == JavaType.Primitive.Null;
        }

        private boolean hasThisIdentifier(J.Binary binary) {
            return (binary.getRight() instanceof J.Identifier && "this".equals(((J.Identifier) binary.getRight()).getSimpleName())) ||
                    (binary.getLeft() instanceof J.Identifier && "this".equals(((J.Identifier) binary.getLeft()).getSimpleName()));
        }

        private boolean isBoxedTypeComparison(J.Binary binary) {
            if (binary.getLeft() != null && binary.getLeft().getType() != null &&
                    binary.getRight() != null && binary.getRight().getType() != null) {
                return  isBoxed(binary.getRight().getType()) &&
                        isBoxed(binary.getLeft().getType());
            }
            return false;
        }
        private boolean isBoxed(JavaType type) {
            return type instanceof JavaType.Primitive ||
                    TypeUtils.isOfClassType(type, "java.lang.Byte") ||
                    TypeUtils.isOfClassType(type, "java.lang.Character") ||
                    TypeUtils.isOfClassType(type, "java.lang.Short") ||
                    TypeUtils.isOfClassType(type, "java.lang.Integer") ||
                    TypeUtils.isOfClassType(type, "java.lang.Long") ||
                    TypeUtils.isOfClassType(type, "java.lang.Float") ||
                    TypeUtils.isOfClassType(type, "java.lang.Double") ||
                    TypeUtils.isOfClassType(type, "java.lang.Boolean");
        }

    }

}
