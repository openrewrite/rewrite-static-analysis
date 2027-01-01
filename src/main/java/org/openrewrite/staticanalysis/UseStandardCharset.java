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
import org.openrewrite.TreeVisitor;
import org.openrewrite.groovy.tree.G;
import org.openrewrite.internal.ReflectionUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.singleton;

public class UseStandardCharset extends Recipe {
    private static final boolean GROOVY_AVAILABLE = ReflectionUtils.isClassAvailable("org.openrewrite.groovy.tree.G");
    private static final MethodMatcher CHARSET_FOR_NAME = new MethodMatcher("java.nio.charset.Charset forName(java.lang.String)");

    @Getter
    final String displayName = "Use `StandardCharsets` constants";

    @Getter
    final String description = "Replaces `Charset.forName(java.lang.String)` with the " +
            "equivalent `StandardCharsets` constant. Using the predefined constants " +
            "is compile-time safe and avoids looking up by name the charsets that " +
            "are guaranteed to exist on every JVM.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S4719");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(CHARSET_FOR_NAME), new JavaVisitor<ExecutionContext>() {
            @Override
            public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);
                if (CHARSET_FOR_NAME.matches(m) && !StatementRemoval.needsStatementExpression(getCursor()) &&
                    canDiscardSelect(m.getSelect(), getCursor())) {
                    Expression charsetName = m.getArguments().get(0);
                    if (!(charsetName instanceof J.Literal)) {
                        return m;
                    }
                    String maybeReplace = (String) ((J.Literal) charsetName).getValue();
                    String constantName = maybeReplace == null ? null : constantName(maybeReplace);
                    if (constantName != null) {
                        maybeAddImport("java.nio.charset.StandardCharsets");
                        return JavaTemplate.builder("StandardCharsets." + constantName)
                                .imports("java.nio.charset.StandardCharsets")
                                .build()
                                .apply(updateCursor(m), m.getCoordinates().replace());
                    }
                }
                return m;
            }
        });
    }

    private static boolean canDiscardSelect(@Nullable Expression select, Cursor cursor) {
        if (select == null) {
            return true;
        }
        Expression value = select.unwrap();
        // Groovy value qualifiers can call property getters or throw when the receiver is null.
        if (GROOVY_AVAILABLE && cursor.firstEnclosing(G.CompilationUnit.class) != null && !isGroovyTypeOrThis(value) &&
            !isStandardCharsetConstant(value) && !isGroovyNonNullLocal(value, cursor)) {
            return false;
        }
        if (cursor.firstEnclosing(J.CompilationUnit.class) != null) {
            while (value instanceof J.TypeCast && value.getType() != null &&
                   TypeUtils.isOfType(value.getType(), ((J.TypeCast) value).getExpression().getType())) {
                value = ((J.TypeCast) value).getExpression().unwrap();
            }
        }
        if (SideEffects.mayHaveSideEffects(value) || SideEffects.mayThrow(value)) {
            return false;
        }
        String initializedOwner = currentClassName(cursor);
        AtomicBoolean observableRead = new AtomicBoolean();
        new JavaIsoVisitor<AtomicBoolean>() {
            @Override
            public J.Identifier visitIdentifier(J.Identifier identifier, AtomicBoolean found) {
                JavaType.Variable field = identifier.getFieldType();
                if (field != null) {
                    JavaType.FullyQualified owner = TypeUtils.asFullyQualified(field.getOwner());
                    if (field.hasFlags(Flag.Volatile) || field.hasFlags(Flag.Static) &&
                        (owner == null || !owner.getFullyQualifiedName().equals(initializedOwner) &&
                         !"java.nio.charset.StandardCharsets".equals(owner.getFullyQualifiedName()))) {
                        found.set(true);
                    }
                }
                return super.visitIdentifier(identifier, found);
            }
        }.visit(value, observableRead);
        return !observableRead.get();
    }

    private static boolean isGroovyTypeOrThis(Expression select) {
        if (select instanceof J.Identifier) {
            J.Identifier identifier = (J.Identifier) select;
            return identifier.getFieldType() == null;
        }
        return select instanceof J.FieldAccess && ((J.FieldAccess) select).getName().getFieldType() == null;
    }

    private static boolean isGroovyNonNullLocal(Expression select, Cursor cursor) {
        if (!(select instanceof J.Identifier)) {
            return false;
        }
        J.Identifier identifier = (J.Identifier) select;
        JavaType.Variable variable = identifier.getFieldType();
        J.MethodDeclaration method = cursor.firstEnclosing(J.MethodDeclaration.class);
        if (variable == null || !(variable.getOwner() instanceof JavaType.Method) ||
            method == null || method.getBody() == null ||
            !VariableReferences.findLhsReferences(method.getBody(), identifier).isEmpty()) {
            return false;
        }
        List<Expression> initializers = new ArrayList<>();
        new JavaIsoVisitor<List<Expression>>() {
            @Override
            public J.VariableDeclarations.NamedVariable visitVariable(J.VariableDeclarations.NamedVariable named,
                                                                      List<Expression> found) {
                if (SemanticallyEqual.areEqual(named.getName(), identifier) && named.getInitializer() != null) {
                    found.add(named.getInitializer().unwrap());
                }
                return super.visitVariable(named, found);
            }
        }.visit(method.getBody(), initializers);
        if (initializers.size() != 1) {
            return false;
        }
        Expression initializer = initializers.get(0);
        if (!TypeUtils.isAssignableTo("java.nio.charset.Charset", initializer.getType())) {
            return false;
        }
        if (initializer instanceof J.NewClass || initializer instanceof J.Identifier &&
            "this".equals(((J.Identifier) initializer).getSimpleName())) {
            return true;
        }
        return isStandardCharsetConstant(initializer);
    }

    private static boolean isStandardCharsetConstant(Expression value) {
        JavaType.Variable field = value instanceof J.FieldAccess ?
                ((J.FieldAccess) value).getName().getFieldType() :
                value instanceof J.Identifier ? ((J.Identifier) value).getFieldType() : null;
        JavaType.FullyQualified owner = field == null ? null : TypeUtils.asFullyQualified(field.getOwner());
        return owner != null && "java.nio.charset.StandardCharsets".equals(owner.getFullyQualifiedName()) &&
               field.hasFlags(Flag.Static) && field.hasFlags(Flag.Final);
    }

    private static @Nullable String currentClassName(Cursor cursor) {
        Object child = null;
        for (Cursor current = cursor; current != null; current = current.getParent()) {
            Object tree = current.getValue();
            JavaType.FullyQualified type;
            if (tree instanceof J.ClassDeclaration) {
                type = ((J.ClassDeclaration) tree).getType();
            } else if (tree instanceof J.NewClass && ((J.NewClass) tree).getBody() != null &&
                       ((J.NewClass) tree).getBody() == child) {
                type = TypeUtils.asFullyQualified(((J.NewClass) tree).getType());
            } else {
                if (tree instanceof J) {
                    child = tree;
                }
                continue;
            }
            return type == null ? null : type.getFullyQualifiedName();
        }
        return null;
    }

    /**
     * The name of the {@link StandardCharsets} constant for a charset name or alias, or null if there is none.
     */
    static @Nullable String constantName(String charsetName) {
        Charset charset;
        try {
            charset = Charset.forName(charsetName);
        } catch (IllegalCharsetNameException | UnsupportedCharsetException ex) {
            // unsupported by this JVM, so it can't be one of the `StandardCharsets`
            return null;
        }
        if (charset == StandardCharsets.ISO_8859_1) {
            return "ISO_8859_1";
        } else if (charset == StandardCharsets.US_ASCII) {
            return "US_ASCII";
        } else if (charset == StandardCharsets.UTF_8) {
            return "UTF_8";
        } else if (charset == StandardCharsets.UTF_16) {
            return "UTF_16";
        } else if (charset == StandardCharsets.UTF_16BE) {
            return "UTF_16BE";
        } else if (charset == StandardCharsets.UTF_16LE) {
            return "UTF_16LE";
        }
        return null;
    }
}
