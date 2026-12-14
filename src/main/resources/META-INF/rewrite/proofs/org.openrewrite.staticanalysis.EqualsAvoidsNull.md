# Edits that Facts 1 and 2 account for cannot be told apart by callers

Law `5231cb6c1abb…` · forms edition 2 · relation: no caller can tell the programs apart · provenance: wanted by `org.openrewrite.staticanalysis.EqualsAvoidsNull`; evidence made against rewrite-static-analysis 2.84.0; re-issues conclusion `1fe82e4a9699…`

Where two programs differ only by edits that Facts 1 and 2 account for, no caller that starts after JVM startup can tell them apart.

- Law 1 · `Forms.CallerRecipeSafe` · proved by `Forms.caller_recipe_safe _`
  - Fact 1. `a.equals(b)` on two strings acts like `b.equals(a)`. · proved for JDK 17.0.20.1+1-LTS and JDK 25.0.2+10-69 (body `ce2d8d7768ce…`)
    - Fact 1a. `StringLatin1.equals(a, b)` acts like `StringLatin1.equals(b, a)`. · proved for JDK 17.0.20.1+1-LTS and JDK 25.0.2+10-69 (body `3283554b197f…`)
  - Fact 2. `s.equals(null)` on a string `s` returns `false` and changes nothing. · proved for JDK 17.0.20.1+1-LTS and JDK 25.0.2+10-69 (body `ce2d8d7768ce…`)

## The Change

- Fact 1. `s.equals("lit")` → `"lit".equals(s)`

  `a.equals(b)` on two strings acts like `b.equals(a)`.

- Fact 2. `s.equals(null)` → `s == null`

  `s.equals(null)` on a string `s` returns `false` and changes nothing.

## Except

- Runs in which the original method ends with a `NullPointerException` ([B](#b)).
- Runs that start in a class initializer or in the JDK's start-up code.

## Assumes

- [A](#a) `java-observation:class-initialization-insensitive:v1`

## Evidence

`EqualsAvoidsNullTest.removeUnnecessaryNullCheck`, proved at JDK 17.0.20.1+1-LTS and JDK 25.0.2+10-69.

Before:

```java
public class A {
    void check(String s, String t) {
        if (s != null && s.equals("test")) {}
        if (null != s && s.equals("test")) {}
        if (t != null && "test".equals(t)) {}
        if (null != t && "test".equals(t)) {}
    }
}
```

After:

```java
public class A {
    void check(String s, String t) {
        if ("test".equals(s)) {}
        if ("test".equals(s)) {}
        if ("test".equals(t)) {}
        if ("test".equals(t)) {}
    }
}
```

`EqualsAvoidsNullTest.selectedComparisonsStillTransform`, proved at JDK 17.0.20.1+1-LTS.

Before:

```java
class Test {
    static final String CONSTANT = "literal";

    boolean test(String value) {
        return value.equals(CONSTANT) || value.equals("literal") || value.equals(null);
    }
}
```

After:

```java
class Test {
    static final String CONSTANT = "literal";

    boolean test(String value) {
        return CONSTANT.equals(value) || "literal".equals(value) || value == null;
    }
}
```

## Law 1

Where two programs differ only by edits that Facts 1 and 2 account for, no caller that starts after JVM startup can tell them apart.

Requires Fact 1 and Fact 2. Checked by lemmacheck conclusion and kernel, on the axioms propext, Classical.choice and Quot.sound.

<details><summary>Lean: Forms.CallerRecipeSafe</summary>

```lean
Forms.CallerRecipeSafe (Forms.Requires [Targets.SwapEqualsStep, Targets.EqualsNullStep])
```

Proof: `Forms.caller_recipe_safe _`

</details>

## Fact 1

`a.equals(b)` on two strings acts like `b.equals(a)`.

Offered by the statement `claim_equals` about `java/lang/String.equals(Ljava/lang/Object;)Z`, proved for JDK 17.0.20.1+1-LTS and JDK 25.0.2+10-69 (body `ce2d8d7768ce…`). Requires Fact 1a. Checked by kernel, lemmacheck hidden, Lean paranoid, lean4lean, nanoda, con-leche, con-ron and Lean default.

<details><summary>Lean: claim_equals, statement 3d7deb0351cd…</summary>

```lean
∀ (W : Observe.Hidden.World),
  (∀ {d₁ : Jvm.Def},
      Observe.Hidden.ExactL W d₁.method Jvm.InvokeKind.virtual
        { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" } "java/lang/String"
        { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }) →
    W.P.body { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" } =
        Option.some JDK17.«java/lang/String».«equals(Ljava/lang/Object;)Z» →
      (∀ (c : Jvm.ClassName), ¬W.V.loose c) →
        Observe.Hidden.ClsOnly W "java/lang/String" →
          (∀ {d₂ : Jvm.Def},
              Observe.Hidden.ExactR W d₂.method Jvm.InvokeKind.virtual
                { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }
                "java/lang/String"
                { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }) →
            W.Q.body { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" } =
                Option.some JDK17.«java/lang/String».«equals(Ljava/lang/Object;)Z» →
              Observe.Hidden.NamesL W
                  { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }
                  (Jvm.JType.obj "java/lang/String") →
                Observe.Hidden.StaticL W
                    { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }
                    { owner := "java/lang/String", name := "COMPACT_STRINGS", type := Jvm.JType.bool } Bool.false
                    { owner := "java/lang/String", name := "COMPACT_STRINGS", type := Jvm.JType.bool } →
                  W.V.ready₁ "java/lang/String" →
                    W.V.fld { owner := "java/lang/String", name := "COMPACT_STRINGS", type := Jvm.JType.bool }
                        { owner := "java/lang/String", name := "COMPACT_STRINGS", type := Jvm.JType.bool } →
                      Observe.Hidden.FieldL W
                          { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }
                          { owner := "java/lang/String", name := "value", type := Jvm.JType.byte.arr } Bool.false
                          { owner := "java/lang/String", name := "value", type := Jvm.JType.byte.arr } →
                        W.V.fld { owner := "java/lang/String", name := "value", type := Jvm.JType.byte.arr }
                            { owner := "java/lang/String", name := "value", type := Jvm.JType.byte.arr } →
                          Observe.Hidden.NamesR W
                              { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }
                              (Jvm.JType.obj "java/lang/String") →
                            Observe.Hidden.StaticR W
                                { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }
                                { owner := "java/lang/String", name := "COMPACT_STRINGS", type := Jvm.JType.bool }
                                Bool.false
                                { owner := "java/lang/String", name := "COMPACT_STRINGS", type := Jvm.JType.bool } →
                              W.V.ready₂ "java/lang/String" →
                                Observe.Hidden.FieldRK W
                                    { owner := "java/lang/String", name := "equals",
                                      descriptor := "(Ljava/lang/Object;)Z" }
                                    { owner := "java/lang/String", name := "value", type := Jvm.JType.byte.arr }
                                    { owner := "java/lang/String", name := "equals",
                                      descriptor := "(Ljava/lang/Object;)Z" }
                                    { owner := "java/lang/String", name := "value", type := Jvm.JType.byte.arr }
                                    Bool.false
                                    { owner := "java/lang/String", name := "value", type := Jvm.JType.byte.arr } →
                                  Observe.Hidden.EntersL W
                                      { owner := "java/lang/String", name := "equals",
                                        descriptor := "(Ljava/lang/Object;)Z" }
                                      (Jvm.InvokeKind.static Bool.false)
                                      { owner := "java/lang/StringLatin1", name := "equals", descriptor := "([B[B)Z" }
                                      { owner := "java/lang/StringLatin1", name := "equals", descriptor := "([B[B)Z" } →
                                    Observe.Hidden.EntersR W
                                        { owner := "java/lang/String", name := "equals",
                                          descriptor := "(Ljava/lang/Object;)Z" }
                                        (Jvm.InvokeKind.static Bool.false)
                                        { owner := "java/lang/StringLatin1", name := "equals", descriptor := "([B[B)Z" }
                                        { owner := "java/lang/StringLatin1", name := "equals",
                                          descriptor := "([B[B)Z" } →
                                      Forms.Permuted [1, 0]
                                          { owner := "java/lang/StringLatin1", name := "equals",
                                            descriptor := "([B[B)Z" }
                                          { owner := "java/lang/StringLatin1", name := "equals",
                                            descriptor := "([B[B)Z" }
                                          W →
                                        Observe.Hidden.FieldL W
                                            { owner := "java/lang/String", name := "equals",
                                              descriptor := "(Ljava/lang/Object;)Z" }
                                            { owner := "java/lang/String", name := "coder", type := Jvm.JType.byte }
                                            Bool.false
                                            { owner := "java/lang/String", name := "coder", type := Jvm.JType.byte } →
                                          W.V.fld
                                              { owner := "java/lang/String", name := "coder", type := Jvm.JType.byte }
                                              { owner := "java/lang/String", name := "coder", type := Jvm.JType.byte } →
                                            Observe.Hidden.FieldRK W
                                                { owner := "java/lang/String", name := "equals",
                                                  descriptor := "(Ljava/lang/Object;)Z" }
                                                { owner := "java/lang/String", name := "value",
                                                  type := Jvm.JType.byte.arr }
                                                { owner := "java/lang/String", name := "equals",
                                                  descriptor := "(Ljava/lang/Object;)Z" }
                                                { owner := "java/lang/String", name := "coder", type := Jvm.JType.byte }
                                                Bool.false
                                                { owner := "java/lang/String", name := "coder",
                                                  type := Jvm.JType.byte } →
                                              Observe.Hidden.FieldRK W
                                                  { owner := "java/lang/String", name := "equals",
                                                    descriptor := "(Ljava/lang/Object;)Z" }
                                                  { owner := "java/lang/String", name := "coder",
                                                    type := Jvm.JType.byte }
                                                  { owner := "java/lang/String", name := "equals",
                                                    descriptor := "(Ljava/lang/Object;)Z" }
                                                  { owner := "java/lang/String", name := "coder",
                                                    type := Jvm.JType.byte }
                                                  Bool.false
                                                  { owner := "java/lang/String", name := "coder",
                                                    type := Jvm.JType.byte } →
                                                Forms.ReplacesCall Jvm.InvokeKind.virtual
                                                  { owner := "java/lang/String", name := "equals",
                                                    descriptor := "(Ljava/lang/Object;)Z" }
                                                  [Forms.Arg.pos 0, Forms.Arg.pos 1] Jvm.InvokeKind.virtual
                                                  { owner := "java/lang/String", name := "equals",
                                                    descriptor := "(Ljava/lang/Object;)Z" }
                                                  [Forms.Arg.pos 1, Forms.Arg.pos 0] [Forms.Pair.addr, Forms.Pair.addr]
                                                  0
                                                  [Forms.typeIs 0 "java/lang/String", Forms.typeIs 1 "java/lang/String"]
                                                  Bool.false Forms.Res.vals W
```

</details>

## Fact 2

`s.equals(null)` on a string `s` returns `false` and changes nothing.

Offered by the statement `claim_equalsNull` about `java/lang/String.equals(Ljava/lang/Object;)Z`, proved for JDK 17.0.20.1+1-LTS and JDK 25.0.2+10-69 (body `ce2d8d7768ce…`). Checked by kernel, lemmacheck hidden, Lean paranoid, lean4lean, nanoda, con-leche, con-ron and Lean default.

<details><summary>Lean: claim_equalsNull, statement 6d7de4b229f1…</summary>

```lean
∀ (W : Observe.Hidden.World),
  (∀ {d₁ : Jvm.Def},
      Observe.Hidden.ExactL W d₁.method Jvm.InvokeKind.virtual
        { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" } "java/lang/String"
        { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" }) →
    W.P.body { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" } =
        Option.some JDK17.«java/lang/String».«equals(Ljava/lang/Object;)Z» →
      Forms.ActsAsValue Jvm.InvokeKind.virtual
        { owner := "java/lang/String", name := "equals", descriptor := "(Ljava/lang/Object;)Z" } [Forms.Bind.addr]
        [Forms.Arg.pos 0, Forms.Arg.null] [Forms.typeIs 0 "java/lang/String"]
        (Forms.Result.value (Option.some (Jvm.Value.int 0#32))) W
```

</details>

## Fact 1a

`StringLatin1.equals(a, b)` acts like `StringLatin1.equals(b, a)`.

Offered by the statement `permutes_0` about `java/lang/StringLatin1.equals([B[B)Z`, proved for JDK 17.0.20.1+1-LTS and JDK 25.0.2+10-69 (body `3283554b197f…`). Checked by kernel, lemmacheck hidden, Lean paranoid, lean4lean, nanoda, con-leche, con-ron and Lean default.

<details><summary>Lean: permutes_0, statement c0e56355f481…</summary>

```lean
∀ (W : Observe.Hidden.World),
  Observe.Hidden.Inv.Stable W.V W.I →
    W.J "java/lang/StringLatin1" "java/lang/StringLatin1" →
      W.P.body { owner := "java/lang/StringLatin1", name := "equals", descriptor := "([B[B)Z" } =
          Option.some JDK17.«java/lang/StringLatin1».«equals([B[B)Z» →
        W.Q.body { owner := "java/lang/StringLatin1", name := "equals", descriptor := "([B[B)Z" } =
            Option.some JDK17.«java/lang/StringLatin1».«equals([B[B)Z» →
          Forms.Permuted [1, 0] { owner := "java/lang/StringLatin1", name := "equals", descriptor := "([B[B)Z" }
            { owner := "java/lang/StringLatin1", name := "equals", descriptor := "([B[B)Z" } W
```

</details>

## Assumptions

### A

`java-observation:class-initialization-insensitive:v1`. Which classes have already been initialized is not observed: the classes a compared run touches have begun their initialization in both programs when the run starts, and no class's initialization state is compared.

### B

`java-observation:original-npe-inputs-excluded:v1`. A run in which the original method ends with a `NullPointerException` that escapes it is not compared. A `NullPointerException` the method catches, and one that only the rewritten method throws, stay compared.
