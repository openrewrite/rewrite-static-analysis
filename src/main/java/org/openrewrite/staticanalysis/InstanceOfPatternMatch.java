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

import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.VariableNameUtils;
import org.openrewrite.java.marker.JavaVersion;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.search.UsesJavaVersion;
import org.openrewrite.java.trait.Scope;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.groovy.GroovyFileChecker;
import org.openrewrite.staticanalysis.kotlin.KotlinFileChecker;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.util.Collections.*;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;

import static org.openrewrite.Tree.randomId;
import static org.openrewrite.java.VariableNameUtils.GenerationStrategy.INCREMENT_NUMBER;

@EqualsAndHashCode(callSuper = false)
@Value
public class InstanceOfPatternMatch extends Recipe {

    String displayName = "Change code to use Java 17's `instanceof` pattern matching";

    String description = "Adds pattern variables to `instanceof` expressions wherever " +
               "the same (side effect free) expression is referenced in a " +
               "corresponding type cast expression within the flow scope of the " +
               "`instanceof`. Currently, this recipe supports `if` statements " +
               "and ternary operator expressions. Pattern matching for " +
               "`instanceof` collapses the type check, cast, and variable " +
               "declaration into a single expression, reducing boilerplate and " +
               "eliminating the risk of an incorrect cast.";

    Set<String> tags = singleton("RSPEC-S6201");

    Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        TreeVisitor<?, ExecutionContext> preconditions = Preconditions.and(
                new UsesJavaVersion<>(17),
                Preconditions.not(new KotlinFileChecker<>()),
                Preconditions.not(new GroovyFileChecker<>())
        );

        return Preconditions.check(preconditions, new JavaVisitor<ExecutionContext>() {
            @Override
            public @Nullable J postVisit(J tree, ExecutionContext ctx) {
                J result = super.postVisit(tree, ctx);
                Expression variable = null;
                if (tree instanceof J.Assignment) {
                    variable = ((J.Assignment) tree).getVariable();
                } else if (tree instanceof J.AssignmentOperation) {
                    variable = ((J.AssignmentOperation) tree).getVariable();
                } else if (tree instanceof J.Unary && ((J.Unary) tree).getOperator().isModifying()) {
                    variable = ((J.Unary) tree).getExpression();
                }
                if (variable != null || tree instanceof J.MethodInvocation || tree instanceof J.NewClass) {
                    for (Iterator<Cursor> it = getCursor().getPathAsCursors(); it.hasNext(); ) {
                        InstanceOfPatternReplacements replacements = it.next().getMessage("flowTypeScope");
                        if (replacements != null) {
                            replacements.registerWrite(variable, getCursor());
                        }
                    }
                }
                InstanceOfPatternReplacements original = getCursor().getMessage("flowTypeScope");
                if (original != null && !original.isEmpty()) {
                    Cursor methodCursor = getCursor().dropParentUntil(
                            v -> v instanceof J.MethodDeclaration || v instanceof J.ClassDeclaration || v == Cursor.ROOT_VALUE);
                    Set<String> introducedNames = methodCursor.computeMessageIfAbsent(
                            "introducedPatternVarNames", k -> new HashSet<>());
                    return UseInstanceOfPatternMatching.refactor(result, original, getCursor().getParentOrThrow(), introducedNames);
                }
                return result;
            }

            @Override
            public J.InstanceOf visitInstanceOf(J.InstanceOf instanceOf, ExecutionContext ctx) {
                instanceOf = (J.InstanceOf) super.visitInstanceOf(instanceOf, ctx);
                if (instanceOf.getPattern() != null || !instanceOf.getSideEffects().isEmpty() ||
                    isUnconditionalPatternNotAllowed(instanceOf)) {
                    return instanceOf;
                }

                // The nearest statement holds the casts this check can replace and is rewritten as a whole. A negation
                // is a statement to the tree, as `i++` is, and is passed over.
                Cursor root = getCursor().getParentTreeCursor();
                while (!(root.getValue() instanceof Statement) && !(root.getValue() instanceof SourceFile) ||
                       root.getValue() instanceof J.Unary) {
                    root = root.getParentTreeCursor();
                }
                boolean inIf = root.getValue() instanceof J.If;
                // A check that holds in the statements after its own is rewritten with the block holding them
                Cursor block = root.getParentTreeCursor();
                if (block.getValue() instanceof J.Block) {
                    List<Statement> statements = block.<J.Block>getValue().getStatements();
                    int next = statements.indexOf(root.<Statement>getValue()) + 1;
                    // A later check in that block joins it, so that names are given out in source order
                    if (block.getMessage("flowTypeScope") != null ||
                        next > 0 && next < statements.size() &&
                        isMatchedAt(getCursor(), new Cursor(block, statements.get(next)))) {
                        root = block;
                    }
                }
                if (root.getValue() instanceof Statement) {
                    J rootTree = root.getValue();
                    InstanceOfPatternReplacements replacements = root
                            .computeMessageIfAbsent("flowTypeScope", k -> new InstanceOfPatternReplacements(rootTree));
                    replacements.registerInstanceOf(instanceOf, getCursor(), inIf);
                }
                return instanceOf;
            }

            /**
             * Before Java 21, a type pattern must not be unconditional: when the static type of the
             * expression is already a subtype of the tested type, javac reports
             * "expression type is a subtype of pattern type".
             */
            private boolean isUnconditionalPatternNotAllowed(J.InstanceOf instanceOf) {
                JavaType testedType = ((TypedTree) instanceOf.getClazz()).getType();
                JavaType expressionType = instanceOf.getExpression().getType();
                if (testedType == null || expressionType == null ||
                    !TypeUtils.isAssignableTo(testedType, expressionType)) {
                    return false;
                }
                JavaSourceFile sourceFile = getCursor().firstEnclosing(JavaSourceFile.class);
                return sourceFile == null || sourceFile.getMarkers().findFirst(JavaVersion.class)
                        .map(v -> v.getMajorVersion() < 21)
                        .orElse(true);
            }

            @Override
            public J visitTypeCast(J.TypeCast typeCast, ExecutionContext ctx) {
                J result = super.visitTypeCast(typeCast, ctx);
                if (result instanceof J.TypeCast) {
                    InstanceOfPatternReplacements replacements = getCursor().getNearestMessage("flowTypeScope");
                    if (replacements != null) {
                        replacements.registerTypeCast((J.TypeCast) result, getCursor());
                    }
                }
                return result;
            }
        });
    }

    /**
     * Whether the {@code instanceof} at the cursor is known to have been true wherever the position is reached,
     * which is where a pattern variable it declares is in scope (JLS 6.3.1 and 6.3.2). The value tested may have
     * been assigned since.
     */
    private static boolean isMatchedAt(Cursor instanceOf, Cursor position) {
        boolean whenTrue = true;
        Object child = instanceOf.getValue();
        for (Cursor c = instanceOf.getParentTreeCursor(); ; child = c.getValue(), c = c.getParentTreeCursor()) {
            Object parent = c.getValue();
            if (parent instanceof J.Parentheses || parent instanceof J.ControlParentheses) {
                continue;
            }
            if (parent instanceof J.Unary && ((J.Unary) parent).getOperator() == J.Unary.Type.Not) {
                whenTrue = !whenTrue;
            } else if (parent instanceof J.Binary) {
                J.Binary binary = (J.Binary) parent;
                if (binary.getOperator() != (whenTrue ? J.Binary.Type.And : J.Binary.Type.Or)) {
                    return false;
                }
                if (binary.getLeft() == child && position.isScopeInPath(binary.getRight())) {
                    return true;
                }
            } else if (parent instanceof J.Ternary) {
                J.Ternary ternary = (J.Ternary) parent;
                return ternary.getCondition() == child && position.isScopeInPath(whenTrue ? ternary.getTruePart() : ternary.getFalsePart());
            } else if (parent instanceof J.If) {
                J.If if_ = (J.If) parent;
                if (if_.getIfCondition() != child) {
                    return false;
                }
                J.If.@Nullable Else else_ = if_.getElsePart();
                if (whenTrue ? position.isScopeInPath(if_.getThenPart()) : else_ != null && position.isScopeInPath(else_.getBody())) {
                    return true;
                }
                boolean thenCompletes = Reachability.completesNormally(if_.getThenPart());
                boolean elseCompletes = else_ == null || Reachability.completesNormally(else_.getBody());
                return thenCompletes == whenTrue && elseCompletes != whenTrue && isInLaterStatement(c, position);
            } else if (parent instanceof J.WhileLoop) {
                J.WhileLoop loop = (J.WhileLoop) parent;
                return loop.getCondition() == child &&
                       (whenTrue ? position.isScopeInPath(loop.getBody()) :
                               !breaksTo(c, loop.getBody()) && isInLaterStatement(c, position));
            } else if (parent instanceof J.DoWhileLoop) {
                J.DoWhileLoop loop = (J.DoWhileLoop) parent;
                return loop.getWhileCondition() == child && !whenTrue && !breaksTo(c, loop.getBody()) &&
                       isInLaterStatement(c, position);
            } else if (parent instanceof J.ForLoop.Control) {
                J.ForLoop.Control control = (J.ForLoop.Control) parent;
                return control.getCondition() == child && whenTrue &&
                       (position.isScopeInPath(c.getParentTreeCursor().<J.ForLoop>getValue().getBody()) ||
                        control.getUpdate().stream().anyMatch(position::isScopeInPath));
            } else if (parent instanceof J.Case) {
                J.Case case_ = (J.Case) parent;
                return case_.getGuard() == child && whenTrue &&
                       (case_.getBody() != null && position.isScopeInPath(case_.getBody()) ||
                        case_.getStatements().stream().anyMatch(position::isScopeInPath));
            } else {
                return false;
            }
        }
    }

    private static boolean isInLaterStatement(Cursor statement, Cursor position) {
        Cursor stated = statement;
        while (stated.getParentTreeCursor().getValue() instanceof J.Label) {
            stated = stated.getParentTreeCursor();
        }
        J holder = stated.getParentTreeCursor().getValue();
        List<Statement> statements = holder instanceof J.Block ? ((J.Block) holder).getStatements() :
                holder instanceof J.Case ? ((J.Case) holder).getStatements() : emptyList();
        int index = statements.indexOf(stated.<Statement>getValue());
        Object below = null;
        for (Iterator<Object> path = position.getPath(); index >= 0 && path.hasNext(); ) {
            Object tree = path.next();
            if (tree instanceof J && ((J) tree).getId().equals(holder.getId())) {
                return statements.indexOf(below) > index;
            } else if (tree instanceof J) {
                below = tree;
            }
        }
        return false;
    }

    /**
     * Whether a {@code break} in the loop body targets the loop, unlabeled or by a label on it. JLS 6.3.2 counts one
     * that a {@code finally} discards.
     */
    private static boolean breaksTo(Cursor loop, Statement body) {
        if (Reachability.exits(body, null, J.Break.class, true)) {
            return true;
        }
        for (Cursor c = loop.getParentTreeCursor(); c.getValue() instanceof J.Label; c = c.getParentTreeCursor()) {
            if (Reachability.exits(body, c.<J.Label>getValue().getLabel().getSimpleName(), J.Break.class, true)) {
                return true;
            }
        }
        return false;
    }

    @Data
    private static class ExpressionAndType {
        private final Expression expression;
        private final JavaType type;
    }

    @Data
    private static class VariableAndTypeTree {
        private final J.VariableDeclarations.NamedVariable variable;
        private final TypeTree type;
    }

    @Data
    private static class InstanceOfPatternReplacements {
        private final J root;
        private final Map<ExpressionAndType, J.InstanceOf> instanceOfs = new HashMap<>();
        private final Map<J.InstanceOf, Cursor> cursors = new HashMap<>();
        private final Set<J.InstanceOf> inIfs = new HashSet<>();
        private final Map<J.InstanceOf, Set<Cursor>> contextScopes = new HashMap<>();
        private final Map<J.TypeCast, J.InstanceOf> replacements = new HashMap<>();
        private final Map<J.InstanceOf, List<VariableAndTypeTree>> variablesToDelete = new HashMap<>();

        public void registerInstanceOf(J.InstanceOf instanceOf, Cursor cursor, boolean inIf) {
            Expression expression = instanceOf.getExpression();
            JavaType type = ((TypedTree) instanceOf.getClazz()).getType();
            if (type == null) {
                return;
            }

            Optional<ExpressionAndType> existing = instanceOfs.keySet().stream()
                    .filter(k -> TypeUtils.isAssignableTo(type, k.getType()) &&
                                 SemanticallyEqual.areEqual(k.getExpression(), expression))
                    .findAny();
            if (!existing.isPresent()) {
                instanceOfs.put(new ExpressionAndType(expression, type), instanceOf);
                cursors.put(instanceOf, cursor);
                if (inIf) {
                    inIfs.add(instanceOf);
                }
            }
        }

        /**
         * @param variable What is assigned, or null for a call, which can assign any field or array element.
         */
        public void registerWrite(@Nullable Expression variable, Cursor cursor) {
            for (Map.Entry<ExpressionAndType, J.InstanceOf> entry : new ArrayList<>(instanceOfs.entrySet())) {
                J.InstanceOf instanceOf = entry.getValue();
                if (!isMatchedAt(cursors.get(instanceOf), cursor) ||
                    !(variable == null ? canChangeInCall(entry.getKey().getExpression()) :
                            dependsOn(entry.getKey().getExpression(), variable))) {
                    continue;
                }

                // The RHS is evaluated before the write, so earlier casts can still use the pattern variable.
                instanceOfs.remove(entry.getKey());
                // A later iteration of a loop that does not repeat the check, or a lambda or local class invoked after
                // the write, can reach earlier casts with a different value.
                Cursor check = cursors.get(instanceOf);
                if (clashesWithAnotherDeclaration(instanceOf) ||
                    isBelowRoot(cursor, next -> (next instanceof Loop || next instanceof J.Lambda || next instanceof J.ClassDeclaration) &&
                                                !check.isScopeInPath((Tree) next)) ||
                    contextScopes.getOrDefault(instanceOf, emptySet()).stream()
                            .anyMatch(scope -> runsLater(scope, check))) {
                    discard(instanceOf);
                }
            }
        }

        /**
         * A cast after the write keeps its variable, which may have the name that the pattern variable takes from a variable
         * before the write.
         */
        private boolean clashesWithAnotherDeclaration(J.InstanceOf instanceOf) {
            List<VariableAndTypeTree> deleted = variablesToDelete.get(instanceOf);
            if (deleted == null) {
                return false;
            }
            return new JavaIsoVisitor<AtomicBoolean>() {
                @Override
                public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable variable, AtomicBoolean found) {
                    if (deleted.stream().anyMatch(d -> d.getVariable().getSimpleName().equals(variable.getSimpleName())) &&
                        deleted.stream().noneMatch(d -> d.getVariable().isScope(variable))) {
                        found.set(true);
                    }
                    return super.visitVariable(variable, found);
                }
            }.reduce(root, new AtomicBoolean()).get();
        }

        /**
         * Whether a lambda or a class body holds the cursor and not the check.
         */
        private boolean runsLater(Cursor cursor, Cursor check) {
            return isBelowRoot(cursor, next -> (next instanceof J.Lambda || next instanceof J.ClassDeclaration ||
                                                next instanceof J.NewClass && ((J.NewClass) next).getBody() != null &&
                                                cursor.isScopeInPath(((J.NewClass) next).getBody())) &&
                                               !check.isScopeInPath((Tree) next));
        }

        private boolean isBelowRoot(Cursor cursor, Predicate<Object> predicate) {
            for (Iterator<?> path = cursor.getPath(); path.hasNext(); ) {
                Object next = path.next();
                if (next == root) {
                    return false;
                }
                if (predicate.test(next)) {
                    return true;
                }
            }
            return false;
        }

        private static boolean dependsOn(Expression expression, Expression variable) {
            return new JavaVisitor<AtomicBoolean>() {
                @Override
                public @Nullable J visit(@Nullable Tree tree, AtomicBoolean found) {
                    if (found.get() || tree instanceof Expression && SemanticallyEqual.areEqual((J) tree, variable)) {
                        found.set(true);
                        return (J) tree;
                    }
                    return super.visit(tree, found);
                }
            }.reduce(expression, new AtomicBoolean()).get();
        }

        private static boolean canChangeInCall(Expression expression) {
            return new JavaIsoVisitor<AtomicBoolean>() {
                @Override
                public J.ArrayAccess visitArrayAccess(J.ArrayAccess arrayAccess, AtomicBoolean found) {
                    found.set(true);
                    return arrayAccess;
                }

                @Override
                public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                    JavaType.Variable variable = identifier.getFieldType();
                    if (variable != null && variable.getOwner() instanceof JavaType.FullyQualified &&
                        !variable.hasFlags(Flag.Final) && !"this".equals(identifier.getSimpleName()) &&
                        !"super".equals(identifier.getSimpleName())) {
                        found.set(true);
                    }
                    return identifier;
                }
            }.reduce(expression, new AtomicBoolean()).get();
        }

        private void discard(J.InstanceOf instanceOf) {
            replacements.entrySet().removeIf(e -> e.getValue() == instanceOf);
            variablesToDelete.remove(instanceOf);
            contextScopes.remove(instanceOf);
            cursors.remove(instanceOf);
            instanceOfs.entrySet().removeIf(e -> e.getValue() == instanceOf);
        }

        @SuppressWarnings("SuspiciousMethodCalls")
        public void registerTypeCast(J.TypeCast typeCast, Cursor cursor) {
            Expression expression = typeCast.getExpression();
            JavaType castType = typeCast.getClazz().getTree().getType();

            Optional<ExpressionAndType> match = instanceOfs.keySet().stream()
                    .filter(k -> hasSameRawType(castType, k.getType()) &&
                                 isCheckedCastCompatible(castType) &&
                                 SemanticallyEqual.areEqual(k.getExpression(), expression))
                    .findAny();
            if (match.isPresent()) {
                Cursor parent = cursor.getParentTreeCursor();
                J.InstanceOf instanceOf = instanceOfs.get(match.get());
                // A pattern variable is in scope exactly where the check is known to have been true
                if (isMatchedAt(cursors.get(instanceOf), cursor)) {
                    if (canChangeInCall(expression) && runsLater(cursor, cursors.get(instanceOf)) ||
                        decidesTernaryType(cursor, cursors.get(instanceOf))) {
                        return;
                    }
                    if (isAcceptableTypeCast(typeCast.getType()) && isTheSameAsOtherTypeCasts(typeCast, instanceOf) && isAcceptableParentTypeCast(parent) &&
                            cursor.firstEnclosing(J.Try.Resource.class) == null) {
                        if (parent.getValue() instanceof J.VariableDeclarations.NamedVariable &&
                                shouldDeleteVariableDeclaration(parent, instanceOf)) {
                            variablesToDelete
                                    .computeIfAbsent(instanceOf, i -> new ArrayList<>())
                                    .add(new VariableAndTypeTree(parent.getValue(),
                                            requireNonNull(requireNonNull(parent.firstEnclosing(J.VariableDeclarations.class)).getTypeExpression())));
                        } else {
                            replacements.put(typeCast, instanceOf);
                        }
                        contextScopes.computeIfAbsent(instanceOf, k -> new HashSet<>()).add(cursor);
                    } else {
                        discard(instanceOf);
                    }
                }
            }
        }

        /**
         * Whether the cast is in an operand that makes a ternary unbox and promote its operands, as {@code (Integer) o} does in
         * {@code o instanceof Integer ? (Integer) o : 2.5}. When javac decides that, it doesn't know a pattern variable of
         * the ternary's own condition yet. {@code o instanceof Integer i ? i : 2.5} is then an {@code Integer} where the
         * context takes an object, and is ambiguous as an argument of some overloaded methods.
         */
        private boolean decidesTernaryType(Cursor cast, Cursor check) {
            Cursor cursor = cast;
            while (!check.isScopeInPath(cursor.getValue())) {
                cursor = cursor.getParentTreeCursor();
            }
            if (!(cursor.getValue() instanceof J.Ternary)) {
                return false;
            }
            boolean promotes = false;
            Object child;
            do {
                if (cursor.getValue() instanceof J.Ternary) {
                    J.Ternary ternary = cursor.getValue();
                    JavaType.Primitive truePart = unboxed(ternary.getTruePart());
                    JavaType.Primitive falsePart = unboxed(ternary.getFalsePart());
                    promotes |= truePart != null && falsePart != null &&
                                !TypeUtils.isOfType(ternary.getTruePart().getType(), ternary.getFalsePart().getType());
                }
                child = cursor.getValue();
                cursor = cursor.getParentTreeCursor();
            } while (cursor.getValue() instanceof J.Parentheses ||
                     cursor.getValue() instanceof J.Ternary && cursor.<J.Ternary>getValue().getCondition() != child);
            return promotes && takesObject(cursor, child);
        }

        private JavaType.@Nullable Primitive unboxed(Expression operand) {
            JavaType type = operand.getType();
            JavaType.Primitive primitive = type instanceof JavaType.Primitive ? (JavaType.Primitive) type :
                    type instanceof JavaType.FullyQualified ?
                            JavaType.Primitive.fromClassName(((JavaType.FullyQualified) type).getFullyQualifiedName()) : null;
            return primitive == JavaType.Primitive.String || primitive == JavaType.Primitive.Null ||
                   primitive == JavaType.Primitive.Void || primitive == JavaType.Primitive.None ? null : primitive;
        }

        /**
         * Whether the value of the child goes where its type follows from the context, and that may be an object.
         */
        private boolean takesObject(Cursor parent, Object child) {
            J tree = parent.getValue();
            if (tree instanceof J.VariableDeclarations.NamedVariable) {
                return !(((J.VariableDeclarations.NamedVariable) tree).getType() instanceof JavaType.Primitive);
            }
            if (tree instanceof J.Assignment) {
                return !(((J.Assignment) tree).getVariable().getType() instanceof JavaType.Primitive);
            }
            if (tree instanceof J.Return) {
                Object returnsFrom = parent.dropParentUntil(t -> t instanceof J.Lambda || t instanceof J.MethodDeclaration).getValue();
                return returnsFrom instanceof J.Lambda ||
                       !(((J.MethodDeclaration) returnsFrom).getReturnTypeExpression() instanceof J.Primitive);
            }
            return tree instanceof J.MethodInvocation && ((J.MethodInvocation) tree).getSelect() != child ||
                   tree instanceof J.NewClass || tree instanceof J.NewArray || tree instanceof J.Lambda ||
                   tree instanceof J.Yield || tree instanceof J.Case;
        }

        private boolean hasSameRawType(JavaType firstType, JavaType secondType) {
            JavaType firstRawType = getRawType(firstType);
            JavaType secondRawType = getRawType(secondType);

            return TypeUtils.isAssignableTo(firstRawType, secondRawType) && TypeUtils.isAssignableTo(secondRawType, firstRawType);
        }

        private JavaType getRawType(JavaType type) {
            if(type instanceof JavaType.Parameterized) {
                return ((JavaType.Parameterized) type).getType();
            }

            return type;
        }

        private boolean isCheckedCastCompatible(JavaType castType) {
            if(!(castType instanceof JavaType.Parameterized)) {
                return true;
            }

            JavaType.Parameterized parameterizedCastTargetType = (JavaType.Parameterized) castType;
            return parameterizedCastTargetType.getTypeParameters().stream()
                    .allMatch(typeParameter -> {
                        if (!(typeParameter instanceof JavaType.GenericTypeVariable)) {
                            return false;
                        }

                        JavaType.GenericTypeVariable genericTypeVariable = (JavaType.GenericTypeVariable) typeParameter;
                        return genericTypeVariable.getBounds().isEmpty() && "?".equals(genericTypeVariable.getName());
                    });
        }

        private boolean isAcceptableTypeCast(JavaType type) {
            if (type instanceof JavaType.Parameterized) {
                return requireNonNull(((JavaType.Parameterized) type).getTypeParameters()).stream().allMatch(JavaType.GenericTypeVariable.class::isInstance);
            }
            return true;
        }

        private boolean isAcceptableParentTypeCast(Cursor parent) {
            // if the parent is a variable declaration, that declaration must also have an acceptable generic type
            if (parent.getValue() instanceof J.VariableDeclarations.NamedVariable) {
                return isAcceptableTypeCast(requireNonNull(((J.VariableDeclarations.NamedVariable) parent.getValue()).getType()));
            }
            return true;
        }

        private boolean isTheSameAsOtherTypeCasts(J.TypeCast typeCast, J.InstanceOf instanceOf) {
            return replacements
                    .entrySet()
                    .stream()
                    .filter(e -> e.getValue() == instanceOf)
                    .findFirst()
                    .map(e -> TypeUtils.isOfType(e.getKey().getType(), typeCast.getType()))
                    .orElse(true);
        }

        public boolean isEmpty() {
            return replacements.isEmpty() && variablesToDelete.isEmpty();
        }

        private boolean shouldDeleteVariableDeclaration(Cursor parent, J.InstanceOf instanceOf) {
            J.VariableDeclarations.NamedVariable namedVariable = parent.getValue();
            TypeTree typeExpression = requireNonNull(requireNonNull(parent.firstEnclosing(J.VariableDeclarations.class)).getTypeExpression());
            List<VariableAndTypeTree> existingVariables = variablesToDelete.get(instanceOf);
            if (existingVariables == null || existingVariables.isEmpty()) {
                return true;
            }
            VariableAndTypeTree primaryVariable = existingVariables.get(0);
            JavaType currentType = typeExpression.getType();
            JavaType primaryType = primaryVariable.getType().getType();
            return namedVariable.getSimpleName().equals(primaryVariable.getVariable().getSimpleName()) &&
                   ((currentType != null && primaryType != null && hasSameRawType(currentType, primaryType)) ||
                    SemanticallyEqual.areEqual(typeExpression, primaryVariable.getType()));
        }

        public J.InstanceOf processInstanceOf(J.InstanceOf instanceOf, Cursor cursor, Set<String> usedNames) {
            if (!contextScopes.containsKey(instanceOf)) {
                return instanceOf;
            }
            String name = patternVariableName(instanceOf, cursor, usedNames);
            TypedTree typeCastTypeTree = computeTypeTreeFromTypeCasts(instanceOf);
            TypedTree currentTypeTree = (TypedTree) instanceOf.getClazz();

            // handle primitives, they must not appear in instanceof's
            if (typeCastTypeTree.getType() instanceof JavaType.Primitive ||
                    typeCastTypeTree.getMarkers().findFirst(JavaVarKeyword.class).isPresent()) {
                // we have checked for the correct assignability beforehand
                // so we can just use type from the original instanceof
                typeCastTypeTree = currentTypeTree;
            }

            J.InstanceOf result = instanceOf.withPattern(new J.Identifier(
                    randomId(),
                    Space.build(" ", emptyList()),
                    Markers.EMPTY,
                    emptyList(),
                    name,
                    typeCastTypeTree.getType(),
                    null))
                    .withClazz(typeCastTypeTree.withPrefix(currentTypeTree.getPrefix()).withId(Tree.randomId()));

            // update entry in replacements to share the pattern variable name
            for (Map.Entry<J.TypeCast, J.InstanceOf> entry : replacements.entrySet()) {
                if (entry.getValue() == instanceOf) {
                    entry.setValue(result);
                }
            }
            return result;
        }

        private TypeTree computeTypeTreeFromTypeCasts(J.InstanceOf instanceOf) {
            List<TypeTree> candidateTypes = Stream.concat(
                            replacements.entrySet().stream()
                                    .filter(e -> e.getValue() == instanceOf)
                                    .map(e -> e.getKey().getClazz().getTree()),
                            variablesToDelete.getOrDefault(instanceOf, emptyList()).stream()
                                    .map(VariableAndTypeTree::getType)
                    )
                    .collect(toList());
            return chooseTypeTree(candidateTypes, (TypeTree) instanceOf.getClazz());
        }

        private String patternVariableName(J.InstanceOf instanceOf, Cursor cursor, Set<String> usedNames) {
            JavaType type = ((TypeTree) instanceOf.getClazz()).getType();
            VariableAndTypeTree variableData = getPrimaryVariableToDelete(instanceOf);
            if (variableData != null) {
                // The pattern variable stands in for the deleted declaration, whose references keep its name. Under
                // the assumption that the code compiled previously we don't need to check for duplicates.
                return VariableNameStrategy.exact(variableData.getVariable().getSimpleName()).variableName(type);
            }
            String name;
            if (inIfs.contains(instanceOf)) {
                String baseName = VariableNameStrategy.normal(contextScopes.get(instanceOf)).variableName(type);
                J.If enclosingIf = cursor.firstEnclosing(J.If.class);
                String nameInIfScope = VariableNameUtils.generateVariableName(baseName, new Cursor(cursor, enclosingIf), INCREMENT_NUMBER);

                // Also check against other pattern variables being introduced in the same expression
                while (usedNames.contains(nameInIfScope)) {
                    String numStr = nameInIfScope.substring(baseName.length());
                    nameInIfScope = baseName + (numStr.isEmpty() ? 1 : Integer.parseInt(numStr) + 1);
                }

                String nameInCursorScope = VariableNameUtils.generateVariableName(baseName, cursor, INCREMENT_NUMBER);
                name = nameInIfScope.compareTo(nameInCursorScope) >= 0 ? nameInIfScope : nameInCursorScope;
            } else {
                name = VariableNameUtils.generateVariableName(VariableNameStrategy.short_().variableName(type), cursor, INCREMENT_NUMBER);
            }
            if (root instanceof J.Block) {
                // The pattern variable stays in scope to the end of the block, so it also keeps clear of what the
                // statements after the check declare or read
                Cursor block = cursor;
                while (!(block.getValue() instanceof J.Block && root.getId().equals(block.<J.Block>getValue().getId()))) {
                    block = block.getParentOrThrow();
                }
                name = Scope.at(block).freeName(name, usedNames::contains);
            }
            return name;
        }

        private @Nullable VariableAndTypeTree getPrimaryVariableToDelete(J.InstanceOf instanceOf) {
            List<VariableAndTypeTree> variables = variablesToDelete.get(instanceOf);
            if (variables == null || variables.isEmpty()) {
                return null;
            }
            return variables.get(0);
        }

        private TypeTree chooseTypeTree(List<TypeTree> candidates, TypeTree originalTypeTree) {
            if (candidates.isEmpty()) {
                return originalTypeTree;
            }

            JavaType originalType = originalTypeTree.getType();
            TypeTree firstCandidate = candidates.get(0);
            JavaType firstType = firstCandidate.getType();
            if (originalType == null || firstType == null) {
                return originalTypeTree;
            }

            boolean allSameRawType = candidates.stream()
                    .map(TypeTree::getType)
                    .allMatch(type -> type != null &&
                                      hasSameRawType(type, originalType) &&
                                      hasSameRawType(type, firstType));
            if (!allSameRawType) {
                return originalTypeTree;
            }

            if (candidates.size() == 1) {
                return candidates.get(0);
            }

            List<TypeTree> wildcardCandidates = candidates.stream()
                    .filter(this::isUnboundedWildcardParameterized)
                    .collect(toList());

            if (!wildcardCandidates.isEmpty()) {
                if (wildcardCandidates.stream().allMatch(candidate -> SemanticallyEqual.areEqual(candidate, wildcardCandidates.get(0)))) {
                    return wildcardCandidates.get(0);
                }
                return originalTypeTree;
            }

            if (candidates.stream().allMatch(candidate -> SemanticallyEqual.areEqual(candidate, firstCandidate))) {
                return firstCandidate;
            }

            return originalTypeTree;
        }

        private boolean isUnboundedWildcardParameterized(TypeTree typeTree) {
            JavaType type = typeTree.getType();
            if (!(type instanceof JavaType.Parameterized)) {
                return false;
            }
            return requireNonNull(((JavaType.Parameterized) type).getTypeParameters()).stream()
                    .allMatch(typeParameter -> typeParameter instanceof JavaType.GenericTypeVariable &&
                                               ((JavaType.GenericTypeVariable) typeParameter).getBounds().isEmpty() &&
                                               "?".equals(((JavaType.GenericTypeVariable) typeParameter).getName()));
        }

        /**
         * Whether the boxed pattern variable is unboxed where the cast stands, so that the cast adds nothing. Elsewhere the
         * boxed value itself would be used: {@code (int) a == (int) b} would compare two references,
         * {@code list.remove((int) o)} would call another overload, and {@code (int) (long) o} would not compile.
         */
        private boolean isUnboxedWithoutCast(Cursor cursor) {
            J child = cursor.getValue();
            Cursor parent = cursor.getParentTreeCursor();
            while (parent.getValue() instanceof J.Parentheses) {
                child = parent.getValue();
                parent = parent.getParentTreeCursor();
            }
            J tree = parent.getValue();
            if (tree instanceof J.Binary) {
                J.Binary binary = (J.Binary) tree;
                if (binary.getOperator() != J.Binary.Type.Equal && binary.getOperator() != J.Binary.Type.NotEqual) {
                    return true;
                }
                Expression other = (binary.getLeft().getId().equals(child.getId()) ? binary.getRight() : binary.getLeft()).unwrap();
                return other.getType() instanceof JavaType.Primitive && !(other instanceof J.TypeCast);
            }
            if (tree instanceof J.VariableDeclarations.NamedVariable) {
                J.VariableDeclarations declarations = parent.getParentTreeCursor().getValue();
                return declarations.getTypeExpression() instanceof J.Primitive;
            }
            if (tree instanceof J.Assignment) {
                return ((J.Assignment) tree).getVariable().getType() instanceof JavaType.Primitive;
            }
            return tree instanceof J.Unary || tree instanceof J.AssignmentOperation || tree instanceof J.ArrayDimension ||
                   tree instanceof J.ControlParentheses;
        }

        public @Nullable J processTypeCast(J.TypeCast typeCast, Cursor cursor) {
            J.InstanceOf instanceOf = replacements.get(typeCast);
            if (instanceOf != null && instanceOf.getPattern() != null) {
                J.Identifier pattern = (J.Identifier) instanceOf.getPattern();
                String name = pattern.getSimpleName();
                TypedTree owner = cursor.firstEnclosing(J.MethodDeclaration.class);
                owner = owner != null ? owner : cursor.firstEnclosingOrThrow(J.ClassDeclaration.class);
                // An unboxing cast can be load-bearing. Keep the cast then, and replace only its expression with the pattern variable.
                if (typeCast.getType() instanceof JavaType.Primitive && !isUnboxedWithoutCast(cursor)) {
                    JavaType.Variable innerType = new JavaType.Variable(null, Flag.Default.getBitMask(), name, owner.getType(), pattern.getType(), emptyList());
                    return typeCast.withExpression(new J.Identifier(
                            randomId(),
                            typeCast.getExpression().getPrefix(),
                            Markers.EMPTY,
                            emptyList(),
                            name,
                            pattern.getType(),
                            innerType));
                }
                JavaType.Variable fieldType = new JavaType.Variable(null, Flag.Default.getBitMask(), name, owner.getType(), typeCast.getType(), emptyList());
                return new J.Identifier(
                        randomId(),
                        keywordSafePrefix(typeCast.getPrefix(), cursor),
                        Markers.EMPTY,
                        emptyList(),
                        name,
                        typeCast.getType(),
                        fieldType);
            }
            return null;
        }

        /**
         * A cast like {@code throw(Foo)e} starts with {@code (}, so it needs no whitespace separation
         * from a preceding keyword. Replacing it with an identifier (e.g. {@code exception}) would fuse
         * the tokens into {@code throwexception}, so ensure a separating space when the replaced
         * expression directly follows a keyword (such as {@code throw}, {@code return} or {@code yield}).
         */
        private Space keywordSafePrefix(Space prefix, Cursor cursor) {
            if (prefix.getWhitespace().isEmpty() && prefix.getComments().isEmpty()) {
                Object parent = cursor.getParentTreeCursor().getValue();
                if (parent instanceof J.Return || parent instanceof J.Throw || parent instanceof J.Yield) {
                    return Space.SINGLE_SPACE;
                }
            }
            return prefix;
        }

        public @Nullable J processVariableDeclarations(J.VariableDeclarations multiVariable) {
            return multiVariable.getVariables().stream().anyMatch(v -> variablesToDelete.values().stream()
                    .flatMap(Collection::stream)
                    .anyMatch(vd -> vd.getVariable() == v)) ? null : multiVariable;
        }
    }

    @RequiredArgsConstructor
    private static class UseInstanceOfPatternMatching extends JavaVisitor<Integer> {

        private final InstanceOfPatternReplacements replacements;
        private final Set<String> introducedNames;

        static @Nullable J refactor(@Nullable J tree, InstanceOfPatternReplacements replacements, Cursor cursor, Set<String> introducedNames) {
            return new UseInstanceOfPatternMatching(replacements, introducedNames).visit(tree, 0, cursor);
        }

        @Override
        public J.Block visitBlock(J.Block block, Integer p) {
            J.Block b = (J.Block) super.visitBlock(block, p);
            if (b.getStatements().size() == block.getStatements().size()) {
                return b;
            }
            List<Statement> statements = new ArrayList<>(b.getStatements());
            int next = 0;
            Space pending = null;
            for (Statement original : block.getStatements()) {
                if (next < statements.size() && original.getId().equals(statements.get(next).getId())) {
                    if (pending != null) {
                        Statement statement = statements.get(next);
                        statements.set(next, statement.withPrefix(pending.withComments(
                                ListUtils.concatAll(pending.getComments(), statement.getComments()))));
                        pending = null;
                    }
                    next++;
                } else if (!original.getComments().isEmpty()) {
                    if (pending == null) {
                        pending = original.getPrefix();
                    } else {
                        pending = pending.withComments(ListUtils.concatAll(pending.getComments(), original.getComments()));
                    }
                }
            }
            if (pending != null) {
                Space end = b.getEnd();
                b = b.withEnd(pending.withComments(end.getComments().isEmpty() ?
                        ListUtils.mapLast(pending.getComments(), c -> c.withSuffix(end.getWhitespace())) :
                        ListUtils.concatAll(pending.getComments(), end.getComments())));
            }
            return b.withStatements(statements);
        }

        @Override
        public J visitBinary(J.Binary binary, Integer p) {
            J.Binary b = binary.withLeft((Expression) visitNonNull(binary.getLeft(), p));
            if (b.getLeft() != binary.getLeft()) {
                // The left side changed, so the right side should see any introduced variable names
                Cursor widenedCursor = updateCursor(b);

                // Collect names from the left side if it's an instanceof with a pattern
                Set<String> usedNames = new HashSet<>(introducedNames);
                if (b.getLeft() instanceof J.InstanceOf) {
                    J.InstanceOf leftInstanceOf = (J.InstanceOf) b.getLeft();
                    if (leftInstanceOf.getPattern() != null) {
                        usedNames.add(((J.Identifier) leftInstanceOf.getPattern()).getSimpleName());
                    }
                }

                Expression newRight;
                if (binary.getRight() instanceof J.InstanceOf) {
                    J.InstanceOf rightResult = replacements.processInstanceOf((J.InstanceOf) binary.getRight(), widenedCursor, usedNames);
                    trackIntroducedName((J.InstanceOf) binary.getRight(), rightResult);
                    newRight = rightResult;
                } else if (binary.getRight() instanceof J.Parentheses &&
                        ((J.Parentheses<?>) binary.getRight()).getTree() instanceof J.InstanceOf) {
                    @SuppressWarnings("unchecked") J.Parentheses<J.InstanceOf> originalRight = (J.Parentheses<J.InstanceOf>) binary.getRight();
                    J.InstanceOf rightResult = replacements.processInstanceOf(originalRight.getTree(), widenedCursor, usedNames);
                    trackIntroducedName(originalRight.getTree(), rightResult);
                    newRight = originalRight.withTree(rightResult);
                } else {
                    newRight = (Expression) visitNonNull(binary.getRight(), p, widenedCursor);
                }
                return b.withRight(newRight);
            }
            // The left side didn't change, so the right side doesn't need to see any introduced variable names
            return b.withRight((Expression) visitNonNull(binary.getRight(), p));
        }

        @Override
        public J.InstanceOf visitInstanceOf(J.InstanceOf instanceOf, Integer p) {
            instanceOf = (J.InstanceOf) super.visitInstanceOf(instanceOf, p);
            J.InstanceOf result = replacements.processInstanceOf(instanceOf, getCursor(), new HashSet<>(introducedNames));
            trackIntroducedName(instanceOf, result);
            return result;
        }

        private void trackIntroducedName(J.InstanceOf original, J.InstanceOf result) {
            if (result.getPattern() != null && original.getPattern() == null) {
                introducedNames.add(((J.Identifier) result.getPattern()).getSimpleName());
            }
        }

        @Override
        public <T extends J> J visitParentheses(J.Parentheses<T> parens, Integer p) {
            if (parens.getTree() instanceof J.TypeCast) {
                J replacement = replacements.processTypeCast((J.TypeCast) parens.getTree(), getCursor());
                if (replacement != null) {
                    return replacement.withPrefix(replacements.keywordSafePrefix(parens.getPrefix(), getCursor()));
                }
            }
            return super.visitParentheses(parens, p);
        }

        @Override
        public J visitTypeCast(J.TypeCast typeCast, Integer p) {
            typeCast = (J.TypeCast) super.visitTypeCast(typeCast, p);
            J replacement = replacements.processTypeCast(typeCast, getCursor());
            if (replacement != null) {
                return replacement;
            }
            return typeCast;
        }

        @Override
        @SuppressWarnings("NullableProblems")
        public @Nullable J visitVariableDeclarations(J.VariableDeclarations multiVariable, Integer p) {
            multiVariable = (J.VariableDeclarations) super.visitVariableDeclarations(multiVariable, p);
            return replacements.processVariableDeclarations(multiVariable);
        }
    }

    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private static class VariableNameStrategy {
        public static final Pattern NAME_SPLIT_PATTERN = Pattern.compile("[$._]*(?=\\p{Upper}+[\\p{Lower}\\p{Digit}]*)");
        private final Style style;

        @Nullable
        private final String name;

        private final Set<Cursor> contextScopes;

        enum Style {
            SHORT, NORMAL, EXACT
        }

        static VariableNameStrategy short_() {
            return new VariableNameStrategy(Style.SHORT, null, emptySet());
        }

        static VariableNameStrategy normal(Set<Cursor> contextScopes) {
            return new VariableNameStrategy(Style.NORMAL, null, contextScopes);
        }

        static VariableNameStrategy exact(String name) {
            return new VariableNameStrategy(Style.EXACT, name, emptySet());
        }

        public String variableName(@Nullable JavaType type) {
            // the instanceof operator only accepts classes (without generics) and arrays
            if (style == Style.EXACT) {
                return name;
            }
            if (type instanceof JavaType.FullyQualified) {
                String className = ((JavaType.FullyQualified) type).getClassName();
                className = className.substring(className.lastIndexOf('.') + 1);
                String baseName = null;
                switch (style) {
                    case SHORT:
                        StringBuilder builder = new StringBuilder();
                        for (int i = 0; i < className.length(); i++) {
                            char c = className.charAt(i);
                            if (Character.isUpperCase(c)) {
                                builder.append(Character.toLowerCase(c));
                            }
                        }
                        baseName = builder.length() > 0 ? builder.toString() : "o";
                        break;
                    case NORMAL:
                        Set<String> namesInScope = contextScopes.stream()
                                .flatMap(c -> VariableNameUtils.findNamesInScope(c).stream())
                                .collect(toSet());
                        List<String> nameSegments = Stream.of(NAME_SPLIT_PATTERN.split(className))
                                .filter(s -> !s.isEmpty()).collect(toList());
                        for (int i = nameSegments.size() - 1; i >= 0; i--) {
                            String name = String.join("", nameSegments.subList(i, nameSegments.size()));
                            if (name.length() < 2) {
                                continue;
                            }
                            name = Character.toLowerCase(name.charAt(0)) + name.substring(1);
                            if (!namesInScope.contains(name)) {
                                baseName = name;
                                break;
                            }
                        }
                        if (baseName == null) {
                            baseName = Character.toLowerCase(className.charAt(0)) + className.substring(1);
                        }
                        break;
                    default:
                        baseName = "obj";
                }
                String candidate = baseName;
                OUTER:
                while (true) {
                    for (Cursor scope : contextScopes) {
                        String newCandidate = VariableNameUtils.generateVariableName(candidate, scope, INCREMENT_NUMBER);
                        if (!newCandidate.equals(candidate)) {
                            candidate = newCandidate;
                            continue OUTER;
                        }
                    }
                    break;
                }
                return candidate;
            }
            if (type instanceof JavaType.Primitive) {
                String keyword = ((JavaType.Primitive) type).getKeyword();
                return style == Style.SHORT ? keyword.substring(0, 1) : keyword;
            }
            if (type instanceof JavaType.Array) {
                JavaType elemType = ((JavaType.Array) type).getElemType();
                while (elemType instanceof JavaType.Array) {
                    elemType = ((JavaType.Array) elemType).getElemType();
                }
                return variableName(elemType) + 's';
            }
            return style == Style.SHORT ? "o" : "obj";
        }
    }
}
