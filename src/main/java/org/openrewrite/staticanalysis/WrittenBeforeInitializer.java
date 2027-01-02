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

import org.jspecify.annotations.Nullable;
import org.openrewrite.Cursor;
import org.openrewrite.Tree;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.openrewrite.staticanalysis.csharp.CSharpFileChecker.isCSharpTree;

/**
 * Whether code that runs before the initializer of a field may write that field. The initializer then puts the default value
 * back, and is needed. Such code is an earlier initializer of the class, or the constructor of a superclass that calls a method
 * which this class overrides. Only code of the same source file is followed. A superclass declared elsewhere may call each method
 * that this class overrides.
 */
class WrittenBeforeInitializer {
    private final J.VariableDeclarations.NamedVariable field;
    private final JavaSourceFile source;
    private final Set<UUID> followed = new HashSet<>();

    private WrittenBeforeInitializer(J.VariableDeclarations.NamedVariable field, JavaSourceFile source) {
        this.field = field;
        this.source = source;
    }

    /**
     * @param field  The field.
     * @param cursor The cursor of the class body that declares it.
     */
    static boolean test(J.VariableDeclarations.NamedVariable field, Cursor cursor) {
        JavaSourceFile source = cursor.firstEnclosing(JavaSourceFile.class);
        if (source == null || !(cursor.getValue() instanceof J.Block)) {
            return false;
        }
        WrittenBeforeInitializer test = new WrittenBeforeInitializer(field, source);
        // C# runs the initializers of a class before the constructor of its superclass
        return test.isWrittenByEarlierInitializer(cursor.getValue()) ||
               !isCSharpTree(cursor) && (test.mayWriteWhenCreated(superclass(cursor.getParentTreeCursor().getValue())) ||
                                         test.hasSuperclassDeclaredElsewhere(superclass(cursor.getParentTreeCursor().getValue())) &&
                                         test.isWrittenByOverride(cursor.getValue()));
    }

    private boolean isWrittenByEarlierInitializer(J.Block body) {
        List<J> earlier = new ArrayList<>();
        for (Statement statement : body.getStatements()) {
            if (statement instanceof J.VariableDeclarations) {
                J.VariableDeclarations declarations = (J.VariableDeclarations) statement;
                for (J.VariableDeclarations.NamedVariable variable : declarations.getVariables()) {
                    if (variable.isScope(field)) {
                        boolean isStatic = declarations.hasModifier(J.Modifier.Type.Static);
                        return earlier.stream().anyMatch(e -> isStatic == isStaticInitializer(e, body) && mayWrite(e));
                    }
                    if (variable.getInitializer() != null) {
                        earlier.add(variable);
                    }
                }
            } else if (statement instanceof J.Block) {
                earlier.add(statement);
            }
        }
        return false;
    }

    private static boolean isStaticInitializer(J initializer, J.Block body) {
        if (initializer instanceof J.Block) {
            return ((J.Block) initializer).isStatic();
        }
        return body.getStatements().stream()
                .filter(J.VariableDeclarations.class::isInstance)
                .map(J.VariableDeclarations.class::cast)
                .anyMatch(d -> d.hasModifier(J.Modifier.Type.Static) && d.getVariables().contains(initializer));
    }

    private static @Nullable JavaType superclass(Object declaration) {
        if (declaration instanceof J.ClassDeclaration && ((J.ClassDeclaration) declaration).getExtends() != null) {
            return ((J.ClassDeclaration) declaration).getExtends().getType();
        }
        if (declaration instanceof J.NewClass && ((J.NewClass) declaration).getClazz() != null) {
            return ((J.NewClass) declaration).getClazz().getType();
        }
        return null;
    }

    private boolean hasSuperclassDeclaredElsewhere(@Nullable JavaType superclass) {
        JavaType.FullyQualified type = TypeUtils.asFullyQualified(superclass);
        while (type != null && type.getKind() != JavaType.FullyQualified.Kind.Interface && !TypeUtils.isObject(type)) {
            String name = type.getFullyQualifiedName();
            if (declared(J.ClassDeclaration.class).stream().noneMatch(d -> TypeUtils.isOfClassType(d.getType(), name))) {
                return true;
            }
            type = type.getSupertype();
        }
        return false;
    }

    private boolean isWrittenByOverride(J.Block body) {
        return body.getStatements().stream()
                .filter(J.MethodDeclaration.class::isInstance)
                .map(J.MethodDeclaration.class::cast)
                .anyMatch(m -> TypeUtils.isOverride(m.getMethodType()) && mayWriteBody(m));
    }

    private boolean mayWriteBody(J.MethodDeclaration method) {
        return method.getBody() != null && followed.add(method.getId()) && mayWrite(method.getBody());
    }

    /**
     * Follows the calls of methods and constructors that the source file declares. A name stands for each method that has it,
     * so also for those that override it.
     */
    private boolean mayWrite(J code) {
        AtomicBoolean writes = new AtomicBoolean();
        new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public @Nullable J visit(@Nullable Tree tree, AtomicBoolean found) {
                return found.get() ? (J) tree : super.visit(tree, found);
            }

            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, AtomicBoolean found) {
                return classDecl;
            }

            @Override
            public J.MethodDeclaration visitMethodDeclaration(J.MethodDeclaration method, AtomicBoolean found) {
                return method;
            }

            @Override
            public J.Lambda visitLambda(J.Lambda lambda, AtomicBoolean found) {
                // A lambda that is only stored runs later
                return getCursor().getParentTreeCursor().getValue() instanceof J.MethodInvocation ?
                        super.visitLambda(lambda, found) : lambda;
            }

            @Override
            public J.Assignment visitAssignment(J.Assignment assignment, AtomicBoolean found) {
                return isField(assignment.getVariable(), found) ? assignment : super.visitAssignment(assignment, found);
            }

            @Override
            public J.AssignmentOperation visitAssignmentOperation(J.AssignmentOperation operation, AtomicBoolean found) {
                return isField(operation.getVariable(), found) ? operation : super.visitAssignmentOperation(operation, found);
            }

            @Override
            public J.Unary visitUnary(J.Unary unary, AtomicBoolean found) {
                return unary.getOperator().isModifying() && isField(unary.getExpression(), found) ? unary : super.visitUnary(unary, found);
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean found) {
                J.MethodInvocation m = super.visitMethodInvocation(method, found);
                if (!found.get() && declared(J.MethodDeclaration.class).stream()
                        .anyMatch(d -> d.getSimpleName().equals(m.getSimpleName()) && mayWriteBody(d))) {
                    found.set(true);
                }
                return m;
            }

            @Override
            public J.NewClass visitNewClass(J.NewClass newClass, AtomicBoolean found) {
                J.NewClass n = super.visitNewClass(newClass, found);
                if (!found.get() && mayWriteWhenCreated(n.getType())) {
                    found.set(true);
                }
                return n;
            }

            private boolean isField(Expression written, AtomicBoolean found) {
                Expression e = written.unwrap();
                J.Identifier name = e instanceof J.Identifier ? (J.Identifier) e :
                        e instanceof J.FieldAccess ? ((J.FieldAccess) e).getName() : null;
                if (name != null && name.getSimpleName().equals(field.getSimpleName()) &&
                    (name.getFieldType() == null || field.getVariableType() == null ||
                     TypeUtils.isOfType(name.getFieldType().getOwner(), field.getVariableType().getOwner()))) {
                    found.set(true);
                }
                return found.get();
            }
        }.visit(code, writes);
        return writes.get();
    }

    private boolean mayWriteWhenCreated(@Nullable JavaType type) {
        JavaType.FullyQualified created = TypeUtils.asFullyQualified(type);
        return created != null && declared(J.ClassDeclaration.class).stream()
                .filter(d -> TypeUtils.isOfClassType(d.getType(), created.getFullyQualifiedName()) && followed.add(d.getId()))
                .anyMatch(d -> mayWriteWhenCreated(superclass(d)) || d.getBody().getStatements().stream().anyMatch(this::mayWriteWhenCreated));
    }

    private boolean mayWriteWhenCreated(Statement member) {
        if (member instanceof J.MethodDeclaration) {
            return ((J.MethodDeclaration) member).isConstructor() && mayWriteBody((J.MethodDeclaration) member);
        }
        return member instanceof J.VariableDeclarations && !((J.VariableDeclarations) member).hasModifier(J.Modifier.Type.Static) && mayWrite(member) ||
               member instanceof J.Block && !((J.Block) member).isStatic() && mayWrite(member);
    }

    private <T extends J> List<T> declared(Class<T> kind) {
        List<T> found = new ArrayList<>();
        new JavaIsoVisitor<List<T>>() {
            @Override
            public @Nullable J preVisit(J tree, List<T> all) {
                if (kind.isInstance(tree)) {
                    all.add(kind.cast(tree));
                }
                return tree;
            }
        }.visit(source, found);
        return found;
    }
}
