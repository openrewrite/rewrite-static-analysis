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
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;
import org.openrewrite.staticanalysis.javascript.JavascriptFileChecker;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static java.util.Collections.*;

public class ExplicitLambdaArgumentTypes extends Recipe {
    @Getter
    final String displayName = "Use explicit types on lambda arguments";

    @Getter
    final String description = "Adds explicit types on lambda arguments, which are otherwise optional. This can make the code clearer and easier to read. " +
            "This does not add explicit types on arguments when the lambda has one or two parameters and does not have a block body, as things are considered more readable in those cases. " +
            "For example, `(a, b) -> a.length() - b.length()` will not have explicit types added.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S2211");

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(Preconditions.not(new JavascriptFileChecker<>()), new JavaIsoVisitor<ExecutionContext>() {

            @Override
            public J.Lambda visitLambda(J.Lambda lambda, ExecutionContext ctx) {

                J.Lambda l = super.visitLambda(lambda, ctx);
                if (l.getParameters().getParameters().size() <= 2 && !(l.getBody() instanceof J.Block)) {
                    return l;
                }

                J.Lambda after = l.withParameters(
                        l.getParameters().withParameters(
                                ListUtils.map(l.getParameters().getParameters(), parameter -> {
                                    if (parameter instanceof J.VariableDeclarations) {
                                        return maybeAddTypeExpression((J.VariableDeclarations) parameter);
                                    }
                                    return parameter;
                                })
                        )
                );

                if (after != l) {
                    after = after.withParameters(after.getParameters().withParenthesized(true));
                }
                return after;
            }

            private J.VariableDeclarations maybeAddTypeExpression(J.VariableDeclarations multiVariable) {
                if (multiVariable.getTypeExpression() == null) {
                    J.VariableDeclarations.NamedVariable nv = multiVariable.getVariables().get(0);
                    TypeTree typeExpression = buildTypeTree(nv.getType(), Space.EMPTY, newRecursionGuard());
                    if (typeExpression != null) {
                        // "? extends Foo" is not a valid type definition on its own. Unwrap wildcard and replace with its bound
                        if (typeExpression instanceof J.Wildcard) {
                            J.Wildcard wildcard = (J.Wildcard) typeExpression;
                            if (wildcard.getBoundedType() == null) {
                                return multiVariable;
                            }
                            typeExpression = buildTypeTree(wildcard.getBoundedType().getType(), Space.EMPTY, newRecursionGuard());
                        }
                        multiVariable = multiVariable.withTypeExpression(typeExpression);
                        multiVariable = multiVariable.withVariables(ListUtils.map(multiVariable.getVariables(), (index, variable) -> {
                            if (index == 0) {
                                return variable.withPrefix(variable.getPrefix().withWhitespace(" "));
                            }
                            return variable;
                        }));
                    }
                }
                return multiVariable;
            }

            private Set<JavaType> newRecursionGuard() {
                return newSetFromMap(new IdentityHashMap<>());
            }

            private @Nullable TypeTree buildTypeTree(@Nullable JavaType type, Space space, Set<JavaType> recursionGuard) {
                if (type == null || type instanceof JavaType.Unknown) {
                    return null;
                }
                if (!recursionGuard.add(type)) {
                    return null;
                }
                try {
                    return buildTypeTree0(type, space, recursionGuard);
                } finally {
                    recursionGuard.remove(type);
                }
            }

            private @Nullable TypeTree buildTypeTree0(JavaType type, Space space, Set<JavaType> recursionGuard) {
                if (type instanceof JavaType.Primitive) {
                    return new J.Primitive(
                            Tree.randomId(),
                            space,
                            Markers.EMPTY,
                            (JavaType.Primitive) type
                    );
                }
                if (type instanceof JavaType.FullyQualified) {

                    JavaType.FullyQualified fq = (JavaType.FullyQualified) type;

                    J.Identifier identifier = new J.Identifier(Tree.randomId(),
                            space,
                            Markers.EMPTY,
                            emptyList(),
                            fq.getClassName(),
                            type instanceof JavaType.Parameterized ? ((JavaType.Parameterized) type).getType() : type,
                            null
                    );

                    if (type instanceof JavaType.Parameterized && !fq.getTypeParameters().isEmpty()) {
                        JContainer<Expression> typeParameters = buildTypeParameters(fq.getTypeParameters(), recursionGuard);
                        if (typeParameters == null) {
                            return null;
                        }
                        JavaType.FullyQualified importedType = fq;
                        while (importedType.getOwningClass() != null) {
                            importedType = importedType.getOwningClass();
                        }
                        maybeAddImport(importedType);
                        return new J.ParameterizedType(
                                Tree.randomId(),
                                space,
                                Markers.EMPTY,
                                buildTypeName((JavaType.FullyQualified) identifier.getType(), space),
                                typeParameters,
                                new JavaType.Parameterized(null, fq, fq.getTypeParameters())
                        );

                    }
                    maybeAddImport(fq);
                    return identifier;
                }
                if (type instanceof JavaType.Array) {
                    JavaType.Array arrayType = (JavaType.Array) type;
                    JavaType elemType = arrayType.getElemType();
                    while (elemType instanceof JavaType.Array) {
                        elemType = ((JavaType.Array) elemType).getElemType();
                    }

                    TypeTree result = buildTypeTree(elemType, space, recursionGuard);
                    if (result == null) {
                        return null;
                    }

                    JavaType currentType = type;
                    while (currentType instanceof JavaType.Array) {
                        result = new J.ArrayType(
                                Tree.randomId(),
                                Space.EMPTY,
                                Markers.EMPTY,
                                result,
                                null,
                                new JLeftPadded<>(Space.EMPTY, Space.EMPTY, Markers.EMPTY),
                                currentType
                        );
                        currentType = ((JavaType.Array) currentType).getElemType();
                    }
                    return result;
                }
                if (type instanceof JavaType.Variable) {
                    return buildTypeTree(((JavaType.Variable) type).getType(), space, recursionGuard);
                }
                if (type instanceof JavaType.GenericTypeVariable) {
                    JavaType.GenericTypeVariable genericType = (JavaType.GenericTypeVariable) type;

                    if (!"?".equals(genericType.getName())) {
                        return new J.Identifier(Tree.randomId(),
                                space,
                                Markers.EMPTY,
                                emptyList(),
                                genericType.getName(),
                                type,
                                null
                        );
                    }
                    JLeftPadded<J.Wildcard.Bound> bound = null;
                    NameTree boundedType = null;
                    if (genericType.getVariance() == JavaType.GenericTypeVariable.Variance.COVARIANT) {
                        bound = new JLeftPadded<>(Space.format(" "), J.Wildcard.Bound.Extends, Markers.EMPTY);
                    } else if (genericType.getVariance() == JavaType.GenericTypeVariable.Variance.CONTRAVARIANT) {
                        bound = new JLeftPadded<>(Space.format(" "), J.Wildcard.Bound.Super, Markers.EMPTY);
                    }

                    if (!genericType.getBounds().isEmpty()) {
                        boundedType = buildTypeTree(genericType.getBounds().get(0), Space.format(" "), recursionGuard);
                        if (boundedType == null) {
                            return null;
                        }
                    }

                    return new J.Wildcard(
                            Tree.randomId(),
                            space,
                            Markers.EMPTY,
                            bound,
                            boundedType
                    );
                }
                return null;
            }

            private TypeTree buildTypeName(JavaType.FullyQualified type, Space space) {
                JavaType.FullyQualified owner = type.getOwningClass();
                if (owner == null) {
                    return new J.Identifier(Tree.randomId(), space, Markers.EMPTY, emptyList(),
                            type.getClassName(), type, null);
                }
                String className = type.getClassName();
                String simpleName = className.substring(className.lastIndexOf('.') + 1);
                return new J.FieldAccess(Tree.randomId(), space, Markers.EMPTY,
                        (Expression) buildTypeName(owner, Space.EMPTY),
                        JLeftPadded.build(new J.Identifier(Tree.randomId(), Space.EMPTY, Markers.EMPTY,
                                emptyList(), simpleName, type, null)), type);
            }

            private @Nullable JContainer<Expression> buildTypeParameters(List<JavaType> typeParameters, Set<JavaType> recursionGuard) {
                List<JRightPadded<Expression>> typeExpressions = new ArrayList<>();

                for (JavaType type : typeParameters) {
                    Expression typeParameterExpression = (Expression) buildTypeTree(type, Space.EMPTY, recursionGuard);
                    if (typeParameterExpression == null) {
                        return null;
                    }
                    typeExpressions.add(new JRightPadded<>(
                            typeParameterExpression,
                            Space.EMPTY,
                            Markers.EMPTY
                    ));
                }
                return JContainer.build(Space.EMPTY, typeExpressions, Markers.EMPTY);
            }
        });
    }

}
