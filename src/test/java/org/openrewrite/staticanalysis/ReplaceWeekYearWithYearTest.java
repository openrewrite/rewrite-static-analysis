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

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.Issue;
import org.openrewrite.DocumentExample;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

@SuppressWarnings("SuspiciousDateFormat")
class ReplaceWeekYearWithYearTest implements RewriteTest {
    @Override
    public void defaults(RecipeSpec spec) {
        spec
                .recipe(new ReplaceWeekYearWithYear());
    }

    @DocumentExample
    @Issue("https://github.com/openrewrite/rewrite-static-analysis/issues/58")
    @Test
    void changeSimpleDateFormat() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.text.SimpleDateFormat;
                                import java.util.Date;

                                class Test {
                                  public void formatDate() throws java.text.ParseException {
                                    Date date = new SimpleDateFormat("yyyy/MM/dd").parse("2015/12/31");
                                    String result = new SimpleDateFormat("YYYY/MM/dd").format(date);
                                  }
                                }
                                """,
                        """
                                import java.text.SimpleDateFormat;
                                import java.util.Date;

                                class Test {
                                  public void formatDate() throws java.text.ParseException {
                                    Date date = new SimpleDateFormat("yyyy/MM/dd").parse("2015/12/31");
                                    String result = new SimpleDateFormat("yyyy/MM/dd").format(date);
                                  }
                                }
                                """
                )
        );
    }

    @Test
    void worksWithOfPatternFormatter() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.time.LocalDate;
                                import java.time.format.DateTimeFormatter;

                                class Test {
                                  public String formatDate() {
                                    return DateTimeFormatter.ofPattern("YYYY/MM/dd").format(LocalDate.of(2015, 6, 15));
                                  }
                                }
                                """,
                        """
                                import java.time.LocalDate;
                                import java.time.format.DateTimeFormatter;

                                class Test {
                                  public String formatDate() {
                                    return DateTimeFormatter.ofPattern("yyyy/MM/dd").format(LocalDate.of(2015, 6, 15));
                                  }
                                }
                                """
                )
        );
    }

    @Test
    void worksWithYYUses() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.time.LocalDate;
                                import java.time.format.DateTimeFormatter;

                                class Test {
                                  public String formatDate() {
                                    return DateTimeFormatter.ofPattern("YY/MM/dd").format(LocalDate.of(2015, 6, 15));
                                  }
                                }
                                """,
                        """
                                import java.time.LocalDate;
                                import java.time.format.DateTimeFormatter;

                                class Test {
                                  public String formatDate() {
                                    return DateTimeFormatter.ofPattern("yy/MM/dd").format(LocalDate.of(2015, 6, 15));
                                  }
                                }
                                """
                )
        );
    }

    @Test
    void standaloneNewClassCall() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.text.SimpleDateFormat;
                                import java.util.Date;

                                class Test {
                                  public void formatDate() throws java.text.ParseException {
                                    SimpleDateFormat format = new SimpleDateFormat("YYYY-MM-dd");
                                    Date date = format.parse("2015/12/31");
                                  }
                                }
                                """,
                        """
                                import java.text.SimpleDateFormat;
                                import java.util.Date;

                                class Test {
                                  public void formatDate() throws java.text.ParseException {
                                    SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd");
                                    Date date = format.parse("2015/12/31");
                                  }
                                }
                                """
                )
        );
    }

    @Test
    void patternUsesSingleQuotes() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.text.SimpleDateFormat;
                                import java.util.Date;

                                class Test {
                                  public void formatDate() throws java.text.ParseException {
                                    SimpleDateFormat format = new SimpleDateFormat("'Your date is:' YYYY-MM-dd");
                                    Date date = format.parse("2015/12/31");
                                  }
                                }
                                """,
                        """
                                import java.text.SimpleDateFormat;
                                import java.util.Date;

                                class Test {
                                  public void formatDate() throws java.text.ParseException {
                                    SimpleDateFormat format = new SimpleDateFormat("'Your date is:' yyyy-MM-dd");
                                    Date date = format.parse("2015/12/31");
                                  }
                                }
                                """
                )
        );
    }

    @Test
    void patternUsesMultipleSingleQuotes() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.text.SimpleDateFormat;
                                import java.util.Date;

                                class Test {
                                  public void formatDate() throws java.text.ParseException {
                                    SimpleDateFormat format = new SimpleDateFormat("'Your date is:' YYYY-MM-dd, 'yy'");
                                    Date date = format.parse("2015/12/31");
                                  }
                                }
                                """,
                        """
                                import java.text.SimpleDateFormat;
                                import java.util.Date;

                                class Test {
                                  public void formatDate() throws java.text.ParseException {
                                    SimpleDateFormat format = new SimpleDateFormat("'Your date is:' yyyy-MM-dd, 'yy'");
                                    Date date = format.parse("2015/12/31");
                                  }
                                }
                                """
                )
        );
    }

    @Test
    void preserveEscapedQuotes() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.text.SimpleDateFormat;

                                class Test {
                                  SimpleDateFormat format = new SimpleDateFormat("YYYY-MM-dd\\"");
                                  SimpleDateFormat quoted = new SimpleDateFormat("YYYY \\'Y\\'");
                                }
                                """,
                        """
                                import java.text.SimpleDateFormat;

                                class Test {
                                  SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd\\"");
                                  SimpleDateFormat quoted = new SimpleDateFormat("yyyy \\'Y\\'");
                                }
                                """
                )
        );
    }

    @Test
    void preserveEscapedBackslash() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.text.SimpleDateFormat;

                                class Test {
                                  SimpleDateFormat format = new SimpleDateFormat("YYYY\\\\MM");
                                }
                                """,
                        """
                                import java.text.SimpleDateFormat;

                                class Test {
                                  SimpleDateFormat format = new SimpleDateFormat("yyyy\\\\MM");
                                }
                                """
                )
        );
    }

    @Test
    void preserveTextBlock() {
        //language=java
        rewriteRun(
                java(
                        """
                                import java.time.format.DateTimeFormatter;

                                class Test {
                                  DateTimeFormatter formatter = DateTimeFormatter.ofPattern(\"""
                                      YYYY-MM-dd
                                      \""");
                                }
                                """,
                        """
                                import java.time.format.DateTimeFormatter;

                                class Test {
                                  DateTimeFormatter formatter = DateTimeFormatter.ofPattern(\"""
                                      yyyy-MM-dd
                                      \""");
                                }
                                """
                )
        );
    }

    @Test
    void preserveGroovySingleQuotedString() {
        rewriteRun(
                //language=groovy
                groovy(
                        """
                                import java.text.SimpleDateFormat
                                def format = new SimpleDateFormat('YYYY-MM-dd')
                                """,
                        """
                                import java.text.SimpleDateFormat
                                def format = new SimpleDateFormat('yyyy-MM-dd')
                                """
                )
        );
    }

    @Test
    void kotlinRawStringEndingWithBackslash() {
        rewriteRun(
                //language=kotlin
                kotlin(
                        """
                                import java.time.format.DateTimeFormatter
                                val formatter = DateTimeFormatter.ofPattern(\"""YYYY\\\""")
                                """,
                        """
                                import java.time.format.DateTimeFormatter
                                val formatter = DateTimeFormatter.ofPattern(\"""yyyy\\\""")
                                """
                )
        );
    }

    @Nested
    class NoChange {

        @Test
        void onlyRunsWhenFormatAndDateTypesAreUsed() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    class Test {
                                      public static void main(String[] args) {
                                        String pattern = "YYYY/MM/dd";
                                        System.out.println(pattern);
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotChangeYInSingleQuotes() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    import java.text.SimpleDateFormat;
                                    import java.util.Date;

                                    class Test {
                                      public void formatDate() throws java.text.ParseException {
                                        SimpleDateFormat format = new SimpleDateFormat("'Y' dd-MM");
                                        Date date = format.parse("2015/12/31");
                                      }
                                    }
                                    """
                    )
            );
        }

        @Test
        void doesNotChangeYWhenUsedWithWeekOfYear() {
            //language=java
            rewriteRun(
                    java(
                            """
                                    import java.time.format.DateTimeFormatter;

                                    class Test {
                                      public void formatDate() {
                                        DateTimeFormatter result = DateTimeFormatter.ofPattern("YYYY-ww");
                                      }
                                    }
                                    """
                    )
            );
        }
    }
}
