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
import org.openrewrite.*;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.J;

import java.time.Duration;
import java.util.Set;

import static java.util.Collections.singleton;

@EqualsAndHashCode(callSuper = false)
@Value
public class ReplaceWeekYearWithYear extends Recipe {
    private static final MethodMatcher SIMPLE_DATE_FORMAT_CONSTRUCTOR_MATCHER = new MethodMatcher("java.text.SimpleDateFormat <constructor>(..)");
    private static final MethodMatcher OF_PATTERN_MATCHER = new MethodMatcher("java.time.format.DateTimeFormatter ofPattern(..)");

    String displayName = "Week Year (YYYY) should not be used for date formatting";

    String description = "For most dates Week Year (YYYY) and Year (yyyy) yield the same results. " +
            "However, on the last week of December and the first week of January, Week Year could " +
            "produce unexpected results. This is a common source of off-by-one-year bugs that " +
            "typically only manifest around New Year's Eve, making them difficult to catch " +
            "during development and testing.";

    Set<String> tags = singleton("RSPEC-S3986");

    Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(
                Preconditions.or(
                        new UsesMethod<>(SIMPLE_DATE_FORMAT_CONSTRUCTOR_MATCHER),
                        new UsesMethod<>(OF_PATTERN_MATCHER)
                ),
                new JavaIsoVisitor<ExecutionContext>() {
                    @Override
                    public J.MethodInvocation visitMethodInvocation(J.MethodInvocation mi, ExecutionContext ctx) {
                        if (OF_PATTERN_MATCHER.matches(mi)) {
                            getCursor().putMessage("KEY", mi);
                        }
                        return super.visitMethodInvocation(mi, ctx);
                    }

                    @Override
                    public J.NewClass visitNewClass(J.NewClass nc, ExecutionContext ctx) {
                        if (SIMPLE_DATE_FORMAT_CONSTRUCTOR_MATCHER.matches(nc)) {
                            getCursor().putMessage("KEY", nc);
                        }
                        return super.visitNewClass(nc, ctx);
                    }

                    @Override
                    public J.Literal visitLiteral(J.Literal li, ExecutionContext ctx) {
                        String source = li.getValueSource();
                        if (li.getValue() instanceof String && source != null && (source.startsWith("\"") || source.startsWith("'"))) {
                            Cursor c = getCursor().dropParentWhile(is -> is instanceof J.Parentheses || !(is instanceof Tree));
                            if (c.getMessage("KEY") != null) {
                                String value = (String) li.getValue();
                                String newValue = replaceY(value, 0);
                                if (!newValue.equals(value)) {
                                    String newSource = replaceY(source, source.startsWith("\"\"\"") || source.startsWith("'''") ? 3 : 1);
                                    if (!newSource.equals(source)) {
                                        return li.withValueSource(newSource).withValue(newValue);
                                    }
                                }
                            }
                        }
                        return li;
                    }

                    private String replaceY(String input, int delimiterLength) {
                        StringBuilder output = new StringBuilder(input.substring(0, delimiterLength));
                        boolean insideQuotes = false;

                        int end = input.length() - delimiterLength;
                        for (int i = delimiterLength; i < end; i++) {
                            char currentChar = input.charAt(i);
                            if (currentChar == '\\' && delimiterLength > 0 && i + 1 < end) {
                                char escaped = input.charAt(++i);
                                if ("btnfrs\"'\\\n\r".indexOf(escaped) < 0) {
                                    return input;
                                }
                                if (escaped == '\'') {
                                    insideQuotes = !insideQuotes;
                                }
                                output.append(currentChar).append(escaped);
                            } else if (currentChar == '\'') {
                                insideQuotes = !insideQuotes;
                                output.append(currentChar);
                            } else if (currentChar == 'Y' && !insideQuotes) {
                                output.append('y');
                            } else if (currentChar == 'w' && !insideQuotes) {
                                return input;
                            } else {
                                output.append(currentChar);
                            }
                        }

                        return output.append(input, end, input.length()).toString();
                    }
                }
        );
    }

}
