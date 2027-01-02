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
import org.openrewrite.DocumentExample;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

class SimplifyDurationCreationUnitsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new SimplifyDurationCreationUnits());
    }

    @Test
    void preserveOverflowingIntProduct() {
        rewriteRun(
          java(
            """
              import java.time.Duration;

              class Test {
                  Duration duration = Duration.ofMillis(1000 * 1000 * 1000 * 1000);
              }
              """
          )
        );
    }

    @Test
    void preserveIntOverflowBeforeLongWidening() {
        rewriteRun(
          java(
            """
              import java.time.Duration;

              class Test {
                  Duration duration = Duration.ofMillis(50000 * 50000 * 1000L);
              }
              """
          )
        );
    }

    @Test
    void preserveParenthesizedIntOverflow() {
        rewriteRun(
          java(
            """
              import java.time.Duration;

              class Test {
                  Duration outer = Duration.ofMillis((1000 * 1000 * 1000 * 1000));
                  Duration inner = Duration.ofMillis((50000 * 50000) * 1000L);
              }
              """
          )
        );
    }

    @Test
    void keepLongLiteralSuffixWhenTheResultExceedsInt() {
        rewriteRun(
          java(
            """
              import java.time.Duration;

              class Test {
                  Duration duration = Duration.ofMillis(2500000000000L);
              }
              """,
            """
              import java.time.Duration;

              class Test {
                  Duration duration = Duration.ofSeconds(2500000000L);
              }
              """
          )
        );
    }

    @Test
    void preserveOverflowingUnitConversion() {
        rewriteRun(
          java(
            """
              import java.time.Duration;

              class Test {
                  Duration duration = Duration.ofSeconds(2305843009213694012L);
              }
              """
          )
        );
    }

    @Test
    void preserveThrowingDurationCreation() {
        rewriteRun(
          java(
            """
              import java.time.Duration;

              class Test {
                  Duration duration = Duration.ofMinutes(2305843009213694012L);
              }
              """
          )
        );
    }

    @Test
    void keepCorrectRewriteOfWrappedZero() {
        rewriteRun(
          java(
            """
              import java.time.Duration;

              class Test {
                  Duration duration = Duration.ofHours(524288 * 524288 * 524288);
              }
              """,
            """
              import java.time.Duration;

              class Test {
                  Duration duration = Duration.ofDays(0);
              }
              """
          )
        );
    }

    @DocumentExample
    @Test
    void simplifyLiteralMillisToSeconds() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMillis(5000);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofSeconds(5);
              }
              """
          )
        );
    }

    @Test
    void simplifyLiteralMillisToMinutes() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMillis(300000);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMinutes(5);
              }
              """
          )
        );
    }

    @Test
    void simplifyLiteralMillisToHours() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMillis(18000000);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofHours(5);
              }
              """
          )
        );
    }

    @Test
    void simplifyLiteralMillisToDays() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMillis(432000000);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofDays(5);
              }
              """
          )
        );
    }

    @Test
    void simplifyLiteralMillisProduct() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMillis(5 * 1000);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofSeconds(5);
              }
              """
          )
        );
    }

    @Test
    void simplifyLiteralMillisProductWithWeirdFactors() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMillis(5 * 5000);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofSeconds(25);
              }
              """
          )
        );
    }

    @Test
    void simplifyLiteralSeconds() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofSeconds(300);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMinutes(5);
              }
              """
          )
        );
    }

    @Test
    void simplifyLiteralMinutes() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofMinutes(120);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofHours(2);
              }
              """
          )
        );
    }

    @Test
    void simplifyLiteralHours() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofHours(48);
              }
              """,
              """
              import java.time.Duration;

              public class Test {
                  static Duration duration = Duration.ofDays(2);
              }
              """
          )
        );
    }

    @Test
    void simplifyConversionOfVariable() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              class Test {
                  void test(int amount, long longAmount) {
                      Duration a = Duration.ofMillis(amount * 1000);
                      Duration b = Duration.ofMillis(1000L * longAmount);
                      Duration c = Duration.ofMillis(amount * 60 * 1000);
                      Duration d = Duration.ofMillis(60 * amount * 1000L);
                      Duration e = Duration.ofMillis(amount * (60 * 60 * 1000));
                      Duration f = Duration.ofSeconds(amount * 60);
                      Duration g = Duration.ofHours(amount * 24);
                  }
              }
              """,
              """
              import java.time.Duration;

              class Test {
                  void test(int amount, long longAmount) {
                      Duration a = Duration.ofSeconds(amount);
                      Duration b = Duration.ofSeconds(longAmount);
                      Duration c = Duration.ofMinutes(amount);
                      Duration d = Duration.ofMinutes(amount);
                      Duration e = Duration.ofHours(amount);
                      Duration f = Duration.ofMinutes(amount);
                      Duration g = Duration.ofDays(amount);
                  }
              }
              """
          )
        );
    }

    @Test
    void simplifyConversionOfExpression() {
        rewriteRun(
          //language=java
          java(
              """
              import java.time.Duration;

              class Test {
                  void test(int a, int b) {
                      Duration sum = Duration.ofMillis((a + b) * 1000);
                      Duration product = Duration.ofMillis(a * b * 1000L);
                      Duration call = Duration.ofMillis(Math.max(a, b) * 1000);
                  }
              }
              """,
              """
              import java.time.Duration;

              class Test {
                  void test(int a, int b) {
                      Duration sum = Duration.ofSeconds(a + b);
                      Duration product = Duration.ofSeconds(a * b);
                      Duration call = Duration.ofSeconds(Math.max(a, b));
                  }
              }
              """
          )
        );
    }

    @Test
    void replaceStaticImport() {
        rewriteRun(
          //language=java
          java(
              """
              import static java.time.Duration.ofMillis;

              class Test {
                  void test(int seconds) {
                      Object variable = ofMillis(seconds * 1000);
                      Object constant = ofMillis(60000);
                  }
              }
              """,
              """
              import static java.time.Duration.ofMinutes;
              import static java.time.Duration.ofSeconds;

              class Test {
                  void test(int seconds) {
                      Object variable = ofSeconds(seconds);
                      Object constant = ofMinutes(1);
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doesNotChangeLiteralDays() {
            rewriteRun(
              //language=java
              java(
                  """
                  import java.time.Duration;

                  public class Test {
                      static Duration duration = Duration.ofDays(14);
                  }
                  """
              )
            );
        }

        @Test
        void doNotChangeSubSecondMillis() {
            rewriteRun(
              //language=java
              java(
                  """
                  import java.time.Duration;

                  public class Test {
                      static Duration duration = Duration.ofMillis(5500);
                  }
                  """
              )
            );
        }

        /// This is not a necessary constraint but should be considered carefully
        /// before removing: when an operation other than multiplication is present
        /// in one of these method invocations, what does it mean to the user?
        ///
        /// It's possible that simplifying units could obfuscate meaning.
        /// It may be better to distribute the multiplicative factor change, rather
        /// than simplify the expression; e.g. preferring
        ///
        ///     `Duration.ofMillis(1000 + 1000)`  --> `Duration.ofSeconds(1 + 1)`
        ///
        /// rather than
        ///
        ///     `Duration.ofMillis(1000 + 1000)`  --> `Duration.ofSeconds(2)`
        @Test
        void doesNotChangeNonMultiplicationArithmetic() {
            rewriteRun(
              //language=java
              java(
                """
                import java.time.Duration;

                public class Test {
                    static Duration durationPlus = Duration.ofMillis(1000 + 1000);
                    static Duration durationMinus = Duration.ofMillis(2000 - 1000);
                    static Duration durationDivide = Duration.ofMillis(5000 / 5);
                }
                """
              )
            );
        }

        @Test
        void doesNotChangeFactorThatIsNotAWholeUnit() {
            rewriteRun(
              //language=java
              java(
                  """
                  import java.time.Duration;

                  class Test {
                      Duration backoff(int attempt) {
                          return Duration.ofMillis(attempt * 500);
                      }
                      Duration weeks(int weeks) {
                          return Duration.ofDays(weeks * 7);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doesNotNarrowLongProductToInt() {
            rewriteRun(
              //language=java
              java(
                  """
                  import java.time.Duration;

                  class Test {
                      Duration total(int count, int seconds) {
                          return Duration.ofMillis(1000L * count * seconds);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doesNotChangeConversionAppliedToPartOfTheAmount() {
            rewriteRun(
              //language=java
              java(
                  """
                  import java.time.Duration;

                  class Test {
                      Duration plus(int seconds, int millis) {
                          return Duration.ofMillis(seconds * 1000 + millis);
                      }
                      Duration half(int seconds) {
                          return Duration.ofMillis(seconds * 1000 / 2);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doesNotChangeKotlinIntThatWouldNotWiden() {
            rewriteRun(
              //language=kotlin
              kotlin(
                  """
                  import java.time.Duration

                  fun timeout(seconds: Int): Duration = Duration.ofMillis(seconds * 1000L)
                  """
              )
            );
        }

        // A zero amount is divisible by every unit, so it must not be converted
        @Test
        void doesNotChangeZeroConstant() {
            rewriteRun(
              //language=java
              java(
                  """
                  import java.time.Duration;

                  public class Test {
                      static Duration duration1 = Duration.ofMillis(0);
                      static Duration duration2 = Duration.ofSeconds(0);
                      static Duration duration3 = Duration.ofDays(0);
                  }
                  """
              )
            );
        }
    }
}
