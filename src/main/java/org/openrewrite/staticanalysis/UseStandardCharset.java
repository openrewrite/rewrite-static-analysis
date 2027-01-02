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
import org.openrewrite.ScanningRecipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.groovy.tree.G;
import org.openrewrite.internal.ReflectionUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.JavaVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.marker.JavaSourceSet;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.util.Collections.singleton;

public class UseStandardCharset extends ScanningRecipe<UseStandardCharset.MemberTypes> {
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
    public MemberTypes getInitialValue(ExecutionContext ctx) {
        return new MemberTypes();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(MemberTypes types) {
        // Import lookup does not list member types declared in another source file.
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                J.ClassDeclaration d = super.visitClassDeclaration(classDecl, ctx);
                J.CompilationUnit cu = getCursor().firstEnclosing(J.CompilationUnit.class);
                if (cu != null && d.getType() != null) {
                    for (org.openrewrite.java.tree.Statement statement : d.getBody().getStatements()) {
                        if (statement instanceof J.ClassDeclaration) {
                            J.ClassDeclaration member = (J.ClassDeclaration) statement;
                            if ("StandardCharsets".equals(member.getSimpleName()) && member.getType() != null) {
                                types.bySourceSet.computeIfAbsent(sourceSet(cu), ignored -> new ConcurrentHashMap<>())
                                        .put(d.getType().getFullyQualifiedName(), member.getType());
                            }
                        }
                    }
                }
                return d;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(MemberTypes types) {
        return Preconditions.check(new UsesMethod<>(CHARSET_FOR_NAME), new JavaVisitor<ExecutionContext>() {
            private Map<UUID, String> qualifiedConstants = new HashMap<>();

            @Override
            public J visitCompilationUnit(J.CompilationUnit cu, ExecutionContext ctx) {
                qualifiedConstants = new HashMap<>();
                J result = super.visitCompilationUnit(cu, ctx);
                if (!qualifiedConstants.isEmpty()) {
                    // Finish import processing before checking which references still need qualification.
                    Map<UUID, String> constants = qualifiedConstants;
                    doAfterVisit(new JavaIsoVisitor<ExecutionContext>() {
                        @Override
                        public J.FieldAccess visitFieldAccess(J.FieldAccess fieldAccess, ExecutionContext context) {
                            J.FieldAccess f = super.visitFieldAccess(fieldAccess, context);
                            String name = constants.get(f.getId());
                            if (name != null && f.getTarget() instanceof J.Identifier &&
                                "StandardCharsets".equals(((J.Identifier) f.getTarget()).getSimpleName())) {
                                return JavaTemplate.builder("java.nio.charset.StandardCharsets." + name)
                                        .build().apply(updateCursor(f), f.getCoordinates().replace());
                            }
                            return f;
                        }
                    });
                }
                return result;
            }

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
                        J replacement = JavaTemplate.builder("StandardCharsets." + constantName)
                                .imports("java.nio.charset.StandardCharsets")
                                .build()
                                .apply(updateCursor(m), m.getCoordinates().replace());
                        if (memberTypeHidesStandardCharsets(types, getCursor())) {
                            qualifiedConstants.put(replacement.getId(), constantName);
                        }
                        return replacement;
                    }
                }
                return m;
            }
        });
    }

    public static class MemberTypes {
        private final Map<UUID, Map<String, JavaType.FullyQualified>> bySourceSet = new ConcurrentHashMap<>();
    }

    private static UUID sourceSet(J.CompilationUnit cu) {
        return cu.getMarkers().findFirst(JavaSourceSet.class).map(JavaSourceSet::getId).orElse(new UUID(0, 0));
    }

    private static boolean memberTypeHidesStandardCharsets(MemberTypes types, Cursor cursor) {
        J.CompilationUnit cu = cursor.firstEnclosing(J.CompilationUnit.class);
        J.ClassDeclaration enclosing = cursor.firstEnclosing(J.ClassDeclaration.class);
        if (cu == null || enclosing == null || enclosing.getType() == null) {
            return false;
        }
        Map<String, JavaType.FullyQualified> members = types.bySourceSet.get(sourceSet(cu));
        if (members == null) {
            return false;
        }
        String sitePackage = enclosing.getType().getPackageName();
        for (Cursor current = cursor; current != null; current = current.getParent()) {
            Object value = current.getValue();
            JavaType.FullyQualified type = value instanceof J.ClassDeclaration ? ((J.ClassDeclaration) value).getType() :
                    value instanceof J.NewClass && ((J.NewClass) value).getBody() != null ?
                            TypeUtils.asFullyQualified(((J.NewClass) value).getType()) : null;
            JavaType.FullyQualified member = type == null ? null : memberType(type, members, new HashSet<>());
            if (member != null && !member.hasFlags(Flag.Private) &&
                (member.hasFlags(Flag.Public) || member.hasFlags(Flag.Protected) || member.getPackageName().equals(sitePackage))) {
                return true;
            }
        }
        return false;
    }

    private static JavaType.@Nullable FullyQualified memberType(JavaType.FullyQualified type,
                                                               Map<String, JavaType.FullyQualified> members,
                                                               Set<String> visiting) {
        if (!visiting.add(type.getFullyQualifiedName())) {
            return null;
        }
        try {
            JavaType.FullyQualified own = members.get(type.getFullyQualifiedName());
            if (own != null) {
                return own;
            }
            List<JavaType.FullyQualified> parents = new ArrayList<>(type.getInterfaces());
            if (type.getSupertype() != null) {
                parents.add(type.getSupertype());
            }
            for (JavaType.FullyQualified parent : parents) {
                JavaType.FullyQualified inherited = memberType(parent, members, visiting);
                if (inherited != null && !inherited.hasFlags(Flag.Private) &&
                    (inherited.hasFlags(Flag.Public) || inherited.hasFlags(Flag.Protected) ||
                     inherited.getPackageName().equals(type.getPackageName()))) {
                    return inherited;
                }
            }
            return null;
        } finally {
            visiting.remove(type.getFullyQualifiedName());
        }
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
