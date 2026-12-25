/*
 * Copyright 2025 the original author or authors.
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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.tree.J;
import org.openrewrite.staticanalysis.javascript.JavascriptFileChecker;

import java.time.Duration;
import java.util.Set;

import static java.util.Collections.singleton;

import static org.openrewrite.java.tree.J.Modifier.Type.*;

public class AbstractClassPublicConstructor extends Recipe {
    @Getter
    final String displayName = "Constructors of an `abstract` class should not be declared `public`";

    @Getter
    final String description = "Constructors of `abstract` classes can only be called in constructors of their subclasses. " +
            "For package-private and private classes, the visibility of `public` constructors is reduced to `protected`. " +
            "Public and protected API classes retain their constructor visibility for compatibility.";

    @Getter
    final Set<String> tags = singleton("RSPEC-S5993");

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J preVisit(J tree, ExecutionContext ctx) {
                // Inferred JS method return types also have no explicit return-type expression.
                if (JavascriptFileChecker.isJavaScript(tree)) {
                    stopAfterPreVisit();
                }
                return tree;
            }

            @Override
            public J.ClassDeclaration visitClassDeclaration(J.ClassDeclaration classDecl, ExecutionContext ctx) {
                J.ClassDeclaration cd = super.visitClassDeclaration(classDecl, ctx);
                if (cd.hasModifier(Abstract) && !PublicApi.isExternallyVisible(cd)) {
                    return cd.withBody(cd.getBody().withStatements(ListUtils.map(cd.getBody().getStatements(), st -> {
                        if (st instanceof J.MethodDeclaration && ((J.MethodDeclaration) st).isConstructor() &&
                                (((J.MethodDeclaration) st).getMethodType() != null ?
                                        ((J.MethodDeclaration) st).getMethodType().isConstructor() :
                                        ((J.MethodDeclaration) st).getSimpleName().equals(cd.getSimpleName()))) {
                            return ((J.MethodDeclaration) st).withModifiers(ListUtils.map(((J.MethodDeclaration) st).getModifiers(),
                                    mod -> mod.getType() == Public ? mod.withType(Protected) : mod));
                        }
                        return st;
                    })));
                }
                return cd;
            }
        };
    }
}
