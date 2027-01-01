# Contract: reading, checking and error of the constraints

**Module**: `core` · **Package**: `re.neotamia.nightconfig.core.serde`
**Consumers**: NTConfig (export to the schema, validation report), any integrator; the default engine
and the metadata layer of spec 003 (internal calls)
**Requirements**: FR-010 to FR-016, FR-030 to FR-034, FR-040, FR-041, FR-050, FR-051 · **Decisions**:
[research.md](../research.md) R3, R8 to R14

This document is authoritative for the public signatures. All the types are in new files; JetBrains
nullability annotations and Javadoc on every public member. Paths: `List<Object>` of keys (`String`)
and list indexes (`Integer`), like `SerdeException.getConfigPath()` of spec 003.

---

## 1. `SerdeConstraints`

```java
public final class SerdeConstraints {

    /**
     * The constraints declared on a field. FieldConstraints.NONE if none.
     * @throws SerdeException if the declaration is inconsistent (§ 7)
     */
    public static @NotNull FieldConstraints of(@NotNull Field field);

    /** Same, for a record component; equal to of(the private field of the component). */
    public static @NotNull FieldConstraints of(@NotNull RecordComponent component);

    /** A validator that finds the keys with this describer. */
    public static @NotNull ConstraintValidator validator(@NotNull ConfigKeyDescriber describer);

    /**
     * A validator for the engine of a context: context.keyDescriber() (spec 003) mapped to a
     * validator; empty if the context has no describer (FR-033).
     */
    public static @NotNull Optional<ConstraintValidator> validator(@NotNull SerdeContext context);

    /**
     * An evaluator of the reads and writes of the engines of a context (§ 10); empty if the context
     * has no describer, like validator(SerdeContext).
     */
    public static @NotNull Optional<SerdeEvaluator> evaluator(@NotNull SerdeContext context);
}
```

## 2. `FieldConstraints`

```java
public final class FieldConstraints {
    public static final @NotNull FieldConstraints NONE;

    public @NotNull Optional<Minimum> minimum();
    public @NotNull Optional<Maximum> maximum();
    public @NotNull Optional<Length> length();
    public @NotNull Optional<Size> size();
    public @NotNull Optional<Pattern> pattern();
    public @NotNull Optional<AllowedValues> allowedValues();

    /** In the order minimum, maximum, length, size, pattern, allowedValues; unmodifiable. */
    public @NotNull List<Constraint> all();
    public boolean isEmpty();

    /** The constraints of all() that refuse value, in order; empty for null. */
    public @NotNull List<Constraint> violatedBy(@Nullable Object value);

    public sealed interface Constraint
            permits Minimum, Maximum, Length, Size, Pattern, AllowedValues {
        /**
         * True if value respects the constraint; always true for null.
         * @throws IllegalArgumentException if value is of a type the constraint does not apply to
         */
        boolean accepts(@Nullable Object value);
    }

    public record Minimum(@NotNull BigDecimal value, boolean exclusive) implements Constraint { }
    public record Maximum(@NotNull BigDecimal value, boolean exclusive) implements Constraint { }

    public record Length(int min, int max) implements Constraint {
        public static final int UNBOUNDED = Integer.MAX_VALUE;
    }
    public record Size(int min, int max) implements Constraint {
        public static final int UNBOUNDED = Integer.MAX_VALUE;
    }

    /** A portable pattern; equal by source. */
    public static final class Pattern implements Constraint {
        public @NotNull String source();
    }

    public record AllowedValues(@NotNull List<String> values) implements Constraint { }
}
```

The canonical constructors of the records check their invariants (non-null value, `0 <= min <= max`,
non-empty values without repeat), strip the trailing zeros of the bounds (`stripTrailingZeros()`, then `setScale(0)` when the scale is
negative, down to `-1000`: a bound beyond `1E+1000` stays in scientific notation) and
copy the list; `Pattern` has no public constructor: it is built
only from a valid declaration. `equals`, `hashCode` and `toString` by value (the records' own;
`Pattern.toString()` is `Pattern[source=...]`).

## 3. `ConstraintValidator`

```java
public final class ConstraintValidator {

    /**
     * The violations that a write of value would raise (R8, C6): sections reachable from it (R11),
     * in walk order, the SERIALIZING default values resolved and the skip annotations of the fork
     * evaluated, a key they skip not checked. A key whose inclusion the engine decides from its value
     * (CONDITIONAL from Jackson @JsonInclude) is checked as if written, so it may be reported where the
     * write would not raise it (over-report, never a miss; C6). Empty if none.
     * @throws SerdeException if a declaration is inconsistent (§ 7), or if describe fails
     */
    public @NotNull List<ConstraintViolation> validate(@Nullable Object value);

    /**
     * Reads the constraints of every field of every section reachable from type (declared types),
     * without any value.
     * @throws SerdeException for the first inconsistent declaration (§ 7)
     */
    public void checkDeclarations(@NotNull Type type);
}
```

## 4. `ConstraintViolation`

```java
public record ConstraintViolation(
        @NotNull List<Object> path,
        @NotNull Field field,
        @NotNull FieldConstraints.Constraint constraint,
        @NotNull Object value,
        @NotNull String message) implements FieldViolation {
    // canonical constructor: copies path, checks its elements (String or Integer)
}
```

## 5. `SerdeConstraintException`

```java
public final class SerdeConstraintException extends SerdeException {

    /**
     * @param violations the violations, non-empty, in order; copied
     * @throws IllegalArgumentException if violations is empty
     */
    public SerdeConstraintException(@NotNull List<ConstraintViolation> violations);

    /** @return the violations, unmodifiable: the located ones in walk order, then the not located ones:
     *          first those the walk finds in or below an instance that the engine did not convert
     *          (walk order), then the tests of the field hook that the walk does not reach (conversion
     *          order) (R21) */
    public @NotNull List<ConstraintViolation> getViolations();
}
```

`getConfigPath()` (inherited, spec 003) returns the path of the first located violation, empty when none
is located (R21); `getCause()` is null.
The list of violations is a `transient` field: `ConstraintViolation` holds a `Field` and the value
checked, which are not serializable; a deserialized exception keeps its message and its path, and
`getViolations()` returns an empty list.

## 6. Messages

Display path: keys joined by `.`, indexes in brackets, e.g. `servers[1].port`. A key that contains
`.`, `[` or `]` is written between double quotes.

Message of a violation: `<display path>: <reason>, found <value>`; when the violation is not located
(R21), `<display path>` is `<field> of <declaring class> (not located)`. `<value>` is the number as
`toString`, a text between double quotes (cut after 100 code points with `...`), or for a sized value
its count (`6 elements`, `4 entries`).

| Constraint | Reason |
|---|---|
| `Minimum` inclusive / exclusive | `must be at least <v>` / `must be greater than <v>` |
| `Maximum` inclusive / exclusive | `must be at most <v>` / `must be less than <v>` |
| `Length` | `must have between <min> and <max> characters`; `at least <min>` when `max` is `UNBOUNDED`; `at most <max>` when `min` is 0; `exactly <n>` when equal |
| `Size` | same forms with `elements` (`entries` for a map or a configuration) |
| `Pattern` | `must match the pattern <source>` |
| `AllowedValues` | `must be one of "a", "b"` |

`<v>` is `BigDecimal.toPlainString()`. For a length, the found part is `"<text>" (<n> characters)`.

Message of `SerdeConstraintException`: `1 constraint violation:` or `<n> constraint violations:`,
then, for each violation, a new line, two spaces, `- ` and its message.

Example:

```text
2 constraint violations:
  - port: must be at most 65535, found 70000
  - servers: must have between 1 and 5 elements, found 6 elements
```

A pattern whose matching exhausts the stack (contract pattern-subset § 4) is not a violation: the
check raises a `SerdeException` whose path is the path of the entry and whose message is
`<display path>: the pattern "<p>" exhausted the stack on a text of <n> characters`. At the field hook
of the default engine, which does not know the path, the display path is the one of a violation that is
not located (`<field> of <declaring class> (not located)`) and the path is empty; the error is raised
unwrapped and the destination restored, like an inconsistent declaration found by the hook.

## 7. Inconsistent declarations

`SerdeException` with the message `Invalid constraint on field <Class>.<field>: <reason>`, where
`<Class>` is the binary name of the declaring class (`Class.getName()`, e.g.
`com.example.BadConfig` or `com.example.Outer$Inner`) and `<reason>` names the annotations as declared
(`@SerdeMin(10)`, not the bare value). `<reason>` is one of:

| Case | Reason |
|---|---|
| type outside the family | `@<Annotation> does not apply to the type <type>` |
| two bounds on one side | `@SerdeMin and @SerdeDecimalMin cannot be combined` (idem for the maximum) |
| decimal bound not finite | `@SerdeDecimalMin(<v>) is not a finite number` |
| empty interval | `@SerdeMin(10) is above @SerdeMax(1)` / `@SerdeDecimalMin(value = 1.0, exclusive = true) and @SerdeDecimalMax(1.0) give an empty interval` |
| interval outside the type | `@SerdeMin(300) and the type byte give an empty interval` / `@SerdeDecimalMin(0.5) and @SerdeDecimalMax(0.9) contain no value of the integer type int` |
| negative or inverted length or size | `@SerdeLength(min = <a>, max = <b>) is not a valid range` |
| pattern | `@SerdePattern("<p>"): <construct> at position <i> is not in the portable subset` or `@SerdePattern("<p>"): invalid pattern at position <i>: <detail>` |
| allowed values | `@SerdeAllowedValues is empty` / `@SerdeAllowedValues repeats "<v>"` / `@SerdeAllowedValues contains "<v>", which @SerdeLength refuses` (or `@SerdePattern`) |

## 8. Checking by the default engine

Rules (research R8, R11, R12):

- C1. **Read** (`ObjectDeserializer` entry points): `checkDeclarations(target type)` before the
  conversion; during it, the field hook of `DeserializerContext` checks the value the engine assigns to
  each field it converts (R21); after it, the walk in the read direction on the result locates these
  violations, checks the record components (which the hook does not see) and applies the absent-key rule
  of C3; violations → `SerdeConstraintException`.
- C2. **Write** (`ObjectSerializer.serialize`, `serializeFields`): `checkDeclarations(class of the
  source)`, then the conversion, whose field hook (`ConstraintCheck.checkField`, R20) checks the value
  that is written, after the skip decision and the default value of the engine; violations →
  `SerdeConstraintException`, after the destination is restored to its state before the write (entries
  and comments), so nothing is left written.
- C3. **Skip**: an entry skipped `ALWAYS` in the direction is not checked; a `CONDITIONAL` write skip
  is not checked on write, nor descended into, when its predicate holds for the raw value of the field
  (before any default value; with the default engine this is the decision of the conversion itself, R20),
  nor on read when its key is
  absent from the source and no default applies to a missing key (R8); this absent-key rule needs the path
  in the source, so it does not apply to a violation that is not located (E7), which is kept. Limit, on read only: an instance whose fields the engine all skipped on read (skip predicates that hold, or absent keys that keep the value) has no tested field either, so the walk takes it for one the engine did not convert and checks it (E7). On read, an entry that the engine
  skips (`@SerdeSkipDeserializingIf(IS_MISSING)` on an absent key, a read skip predicate that holds) is not
  checked either: with the default engine only the fields that the hook tests are checked, and the
  locating walk does not follow the others (R21); with Gson and Jackson, the skip annotations of the fork
  are refused (spec 003, FR-019), so a read skip is `ALWAYS` or `NEVER`.
- C4. **Fast path**: no declaration check and no walk when the root reaches no constraint and no open
  type; the walk never descends into a class that cannot reach a constraint nor into a JDK module, and
  stops without error at a field it cannot make accessible (R11). The walk follows the static
  description: under a declared concrete class, an instance whose runtime class is a subtype is walked
  with the description of the declared class (its view), in both directions and by `validate` alike, so
  the constraints of the declared class are checked and located at their paths (`Base base = new
  Derived()` with `base.x = 0` is refused on write as on read), while the fields that only the subtype
  declares are never checked: a test of the field hook on such a field is never reported, whether or not
  another field of the model declares the subtype. An inconsistent declaration of the subtype is still
  refused by the field hook, which reads the declarations of every field it converts. A constraint
  reachable only behind a value that an adapter writes under a type the description does not follow (an
  `Optional<Inner>` converted by an adapter) is never checked either: a test of an instance that the walk
  never meets is reported not located only when the declared types of the root reach its class.
- C5. **Assertions**: on read, a `SerdeAssertException` raised by the conversion comes before the walk.
  On write, field by field: a field's constraints before its assertions; at the first failed assertion
  the write stops and raises the violations found before it if any, else the `SerdeAssertException`
  (R20).
- C6. **Equality of the verdicts**: for every object whose skip predicates and default providers are
  deterministic (`validate` resolves them itself, the write lets the engine do it),
  `ConstraintValidator.validate(object)` gives the same violations as the exception of a write of the
  object (`serializeFields`) without failed assertion, or none when the write
  succeeds, except the violations inside a section that an adapter of the developer converts (a
  `TypeAdapter` that calls `ctx.serializeValue`): the write sees them at its hook and reports them not
  located, while `validate` stops at the `Value(ADAPTER)` of the describer and does not see them. This holds for the default engine, whose conditional skips are annotations of the fork that
  `validate` evaluates itself (R8). For an engine whose key description reports an inclusion decided by
  the engine (`CONDITIONAL` from Jackson `@JsonInclude`), `validate` cannot know the decision: it checks
  such an entry as if it were written, so it may report a violation that the write would not (an empty
  text under `NON_EMPTY`), never miss one. The exact verdict of such an engine is
  `SerdeEvaluator.evaluateWrite`, which runs the real conversion (§ 10).
- C7. **Restore**: a read into an existing object that ends with a `SerdeConstraintException` (or a
  `SerdeException` of a declaration found by the walk) restores, before raising it, the values of the
  non-static fields of the destination and of the section objects reachable from it, and the content of
  the collections, maps and arrays that were updated in place, by the least intrusive operation: an
  unchanged container is not touched, a changed same-size `List` is restored element by element (so a
  fixed-size `Arrays.asList` works), `clear` then `addAll` only when the size changed (R8b; Jackson
  `@JsonMerge`). On write, the destination configuration is restored to its snapshot, the constraint
  error being found in the cause chain when a nested `SerializerContext` wrapped it (R20). On read
  likewise, an inconsistent declaration that the field hook finds during the conversion restores the
  destination: `ConstraintCheck.readInto` (the entry of a read into an existing object) wraps the conversion and finds the error in the cause chain (R8b).

## 9. Checking through the metadata layer (spec 003)

- M10. `SerdeMetadata.planWrite(source)`: `checkDeclarations` first (skipped, with the whole check, when the source reaches no constraint,
  outside an evaluation: the fast path of C4), then, after the defaults of the `SERIALIZING` phase, constraints and assertions in one walk in the
  write direction, in the order of
  the default engine (R20): field by field, a field's constraints before its assertions; at the first
  failed assertion, the violations found before it are raised if any, else the assertion error; without
  a failed assertion, every violation at the end. The walk takes as the value of an entry
  `plan.replacement(path)` when `plan.replaces(path)`. An entry whose `writeSkip` is `CONDITIONAL` and
  whose value violates a constraint is a candidate: whether it counts depends on the inclusion decision
  of the engine, known only after the conversion (Jackson `NON_NULL` writes an empty text, `NON_EMPTY`
  does not). The walk keeps the failures (violations, candidates, failed assertions) in field order,
  without raising:
  - without any candidate, the error is chosen at once by the rule above and raised before any
    conversion, as before;
  - with a failed assertion that no candidate precedes, the error is chosen at once and raised before
    any conversion, as the default engine stops at that assertion (the candidates after it do not
    matter);
  - with a candidate before the first failed assertion, or a candidate and no failed assertion,
    `planWrite` raises nothing and lets the conversion run; then
    `WritePlan.applyComments(written)` keeps each candidate whose key the engine wrote, drops the others (a key counts as written when the
    conversion wrote it, known from the members for which the engine asks `plan.replaces(path)`, never from what the destination held before; a
    failure under a conditional entry is a candidate too, kept only when every conditional key on its path was written, C3; the failed assertions
    stay those of rule M3 of spec 003, raised whatever the engine writes; the snapshot of the destination is taken only when a candidate makes the
    error wait),
    chooses the error by the same rule over the whole list in field order (a later failed assertion is
    preceded by the candidate violations that were written; a later violation is listed too), restores
    the destination given to the overload `planWrite(source, destination)` (which the engines call in
    `serializeFields`) to its snapshot (entries and comments), and raises. If the conversion itself
    raises another error, that error wins and nothing is restored: the protocol of spec 003 gives the plan
    no call on a failed conversion. The default engine behaves the same way only when its conversion meets
    such an error before any failed assertion; when a candidate precedes the first failed assertion, the
    default engine stops at that assertion (or the written candidate) before converting the later field,
    so the two differ (third divergence, M13). `serialize` discards its result
    (R8, R20). `serialize` calls `WritePlan.applyComments(Object)` with its result whatever its type, so the candidates of a root that is not a
    configuration (a list of sections) are decided on the sections of the written list.
- M11. `SerdeMetadata.planRead` and `planReadInto`: `checkDeclarations(target)` first; `planReadInto`
  also takes the snapshot of the destination (R8b).
- M12. `ReadPlan.complete(result)`: after the defaults and the assertions, the walk in the read direction
  with the source kept by the plan (R8, C3); violations → the destination of `planReadInto` restored,
  then `SerdeConstraintException`.
- M13. **Equivalence**: for the same configuration or object, an engine that follows the protocol of the
  metadata layer gives the same violations as the default engine (same paths, constraints, values, order),
  the keys being those of its describer. One divergence on write: with a violation in an earlier field
  and an error that is not a constraint nor an assertion in a later field (an adapter that fails), the
  default engine raises the later error (it checks field by field during the conversion), while Gson and
  Jackson without a candidate raise `SerdeConstraintException` from `planWrite`, before converting.
  Second divergence: for a section built by code of the developer (an adapter or a deserializer of the
  developer), the default engine reports its violations with an empty path (E7), while the metadata layer
  keeps the paths it knows; these cases stay out of the shared suite (SC-005). Third divergence: when a
  candidate precedes the first failed assertion (M10), the error of Gson and Jackson waits for the
  conversion, so an error of a later field (an adapter that fails) wins over that assertion, where the
  default engine raises the assertion (or the written candidate) before converting the later field.
  Fourth divergence: the default engine does not assert a key it skips, nor the fields of a section it skips (`@SerdeSkipSerializingIf` on the key,
  a `CUSTOM` skip of a section: the write gives `{}` without error), while the metadata layer raises the assertions of every entry whatever the
  engine writes (rule M3 of spec 003, inherited): a key Jackson leaves out under `@JsonInclude` is not checked for its constraints, nor below it,
  but its assertions are raised, in a write as in an evaluation.
  What the destination holds, with `serialize` nothing is ever left (its result is discarded); with
  `serializeFields` into an existing configuration:
  - first divergence: Gson and Jackson leave it untouched (they raise before converting); the default
    engine may leave the earlier fields written, since a conversion error that is not a constraint keeps
    today's behavior;
  - third divergence: Gson and Jackson build the tree of the whole value before they write into the destination, so the error of the failing
    field is raised before anything is written and the destination is left untouched (no restore is needed); the default engine restores the
    destination when it raises the written candidate (`SerdeConstraintException`, R20), and leaves the
    earlier fields written when it raises the assertion (`SerdeAssertException` keeps today's behavior).

## 10. Evaluation of the reads and writes (assertions and constraints)

Decisions: [research.md](../research.md) R19. Requirements: FR-035, FR-036, SC-008.

```java
/** A failed constraint or a failed assertion. */
public sealed interface FieldViolation permits ConstraintViolation, AssertionFailure {
    /** Keys and indexes; empty only when the instance is not located (E7, R21). */
    @NotNull List<Object> path();
    @NotNull Field field();
    /** The value checked; null only for an AssertionFailure (NOT_NULL). */
    @Nullable Object value();
    @NotNull String message();
}

/** One condition of one @SerdeAssert that refused the value of a field during an evaluation. */
public record AssertionFailure(
        @NotNull List<Object> path,
        @NotNull Field field,
        @NotNull SerdeAssert assertion,          // the annotation (standalone or of @SerdeConfig.asserts)
        @NotNull SerdeAssert.AssertThat condition, // the condition of this annotation that failed
        @NotNull SerdePhase phase,               // SERIALIZING (write) or DESERIALIZING (read)
        @Nullable Object value,
        @Nullable Throwable cause,               // the exception thrown by a CUSTOM check (E6)
        @NotNull String message) implements FieldViolation {
    // canonical constructor: copies path, checks its elements, phase is never BOTH,
    // cause only for CUSTOM, condition is one of assertion.value()
}

/** The result of an evaluated read or write. */
public record ModelEvaluation(
        @Nullable Object result,                       // the value read; null for a write
        @NotNull List<AssertionFailure> assertionFailures,
        @NotNull List<ConstraintViolation> constraintViolations,
        @NotNull SerdePhase phase) {                   // SERIALIZING or DESERIALIZING
    /** Read: assertion failures then constraint violations; write: the reverse. Unmodifiable. */
    public @NotNull List<FieldViolation> all();
    public boolean isEmpty();
}

/** Raised when an evaluation stops on another error (E10); carries what was collected before it. */
public final class SerdeEvaluationException extends SerdeException {
    /**
     * @return the failures collected before the error (result() null); an empty evaluation after the
     *         exception was serialized and deserialized (the field is transient)
     */
    public @NotNull ModelEvaluation getPartialEvaluation();
    // getCause(): the original error (SerdeException, or a RuntimeException of the engine);
    // getConfigPath(): the path of the cause when it has one; the partial evaluation is transient
}

public final class SerdeEvaluator {
    /**
     * Reads source into a value of type with the deserializer of the context, in the collecting
     * mode (E1): a failed assertion keeps its value and the read goes on.
     * @throws SerdeEvaluationException if the read stops on another error (E10)
     */
    public @NotNull ModelEvaluation evaluateRead(@NotNull Object source, @NotNull Type type);

    /**
     * Writes value with the serializer of the context into a scratch Config.inMemory(), in the
     * collecting mode. A null value gives an empty evaluation without conversion.
     * @throws SerdeEvaluationException if the write stops on another error (E10)
     */
    public @NotNull ModelEvaluation evaluateWrite(@Nullable Object value);
}
```

Neither method raises `SerdeAssertException` nor `SerdeConstraintException`. An inconsistent
declaration (§ 7) found before the conversion (reachable from the declared types) raises its
`SerdeException` as for a normal conversion, nothing being collected yet; one found during or after the
conversion (a class reached only through an open type, met by the walk) stops the evaluation like any
other error (E10): `SerdeEvaluationException` with the partial evaluation.

Rules:

- E1. **Scope**: a package-private `EvaluationScope`, held in a `ThreadLocal`, is active for the duration
  of one call, on its thread:
  - opened before the conversion and closed in a `finally` block, so that an error (E10) never leaves it
    active on a pooled thread;
  - a stack: an evaluation started while another is active on the thread (from a `CUSTOM` check, a
    default value provider or an adapter) pushes its own scope and restores the previous one when it
    ends;
  - suspended while it runs the `CUSTOM` checks (E5): a normal conversion started by a check raises as
    usual. The other code of the developer that the engine runs during the evaluated conversion is not
    suspended: default value providers, adapters and serializers, the skip predicates (`@SerdeSkip*` with
    a custom predicate) and the value implied by `SkippedOnSave`. A conversion that such code starts
    through a public entry point has its assertion failures collected into the evaluation (documented
    limit, with the path rule E7), while its constraints behave as outside a scope (E4);
  - a conversion on another thread is outside the scope and raises as usual; if the evaluated engine
    itself converts on another thread, the evaluation gets the error of that thread and stops (E10);
  - virtual threads need nothing special: the scope belongs to the virtual thread that runs the call.
- E2. **Default engine**: `SerializerContext` and `DeserializerContext` test the assertions of a field
  through `ConstraintCheck.checkField(field, instance, value, this::assertField)`, whose last
  parameter is a `ConstraintCheck.AssertionTest` (`boolean test(Field, Object, Object)`). Outside a scope, in a frame of
  `ConstraintCheck.write` or `ConstraintCheck.read`, it records the test, checks the constraints of the
  value and runs `test.test(field, instance, value)` (same result, same exceptions): on write the
  constraints first, and when the assertion fails after violations were recorded it raises those (R20);
  on read the assertion test first, and the constraints only when it passes, so a failed assertion stays
  the first error on read even if a constraint check would raise (R21); without a frame, it only runs the
  test. Inside, it evaluates the
  assertions itself (E5), records the failures and returns `true`, so that the value is assigned (read)
  or written (write) and the conversion goes on. One `ThreadLocal` read per converted field outside an
  evaluation.
- E3. **Metadata layer** (spec 003, rule M3): inside a scope, a failed condition is recorded with its path
  and the conversion goes on; outside, it raises as today. On read, its assertions are evaluated in
  post-order (E8), as rule M3 of spec 003 requires (post-order on read, like the default engine; research
  R14). This spec changes nothing in the normal mode of the layer.
- E4. **Constraints**: the constraint violations are produced during the conversion, by `ConstraintCheck`
  (default engine, C1, C2) and by the metadata layer (M10, M12). Only the outermost entry of a scope
  frame does so: `ConstraintCheck` and the metadata layer count their entries per frame, and the
  outermost one records its violations in the scope instead of raising, marks the scope as
  "constraints checked", and restores no destination (the read builds a new value). A nested entry (a
  public entry point called by an adapter during the evaluated conversion) behaves as outside a scope:
  it raises `SerdeConstraintException` (which stops the evaluation, E10), restores its own destination,
  and neither records nor marks: it converts with the frame of the evaluation hidden (a barrier on the
  stack of the frames, also pushed when an evaluation opens and while it runs a check), so that a nested
  conversion on the fast path never records into the evaluation frame; the instances such a nested entry
  converts are noted in the scope, and the locating walk does not check them a second time. Outside a
  scope too, the frame of an outer entry point takes a
  `SerdeConstraintException` of a nested entry point, found in the cause chain of its conversion, as its
  own failure: it restores its own destination and raises that exception unwrapped, as it does for the
  errors of its own field hook.
  When the conversion leaves the scope unmarked (an engine with a describer that checks no constraint
  itself), the evaluator runs the walk of R11 after it: `validate` on write, the read walk with the
  source on read. A constraint violation is never reported twice.
- E5. **Evaluation of the conditions** (inside a scope): for each of `@SerdeConfig.asserts`, then each
  standalone `@SerdeAssert` of the field (the order of `assertField`), of the phase of the direction or
  `BOTH`, in declaration order: the whole
  annotation is resolved first with `AnnotationProcessor.resolveAssertPredicate` (resolution errors:
  a check not found, a bad signature, parameters without `CUSTOM`; they raise, E10); then each of its
  conditions is resolved alone and tested **once** on the value. Each refused condition gives one
  `AssertionFailure`; a check is never called twice. A `CUSTOM` condition whose check is a method with a
  primitive parameter is skipped for a `null` value: the check cannot be called on it (the normal path,
  which stops at the first false condition, does not call it either), and `NOT_NULL`, if declared,
  reports the value.
- E6. **`CUSTOM` check that throws**: only an exception thrown by the code of the check is a failure of
  the condition. For a method check, that is an `InvocationTargetException` in the chain thrown by the
  test, whose target is the `cause`; an `IllegalArgumentException`, an `IllegalAccessException` or a
  `NullPointerException` raised by `Method.invoke` itself (the check was not called) is a "not called"
  error, which raises like a resolution error (E10). For a `Predicate` field, any exception thrown by
  `test` is the `cause`, as is (a `SerdeException` that the check throws itself is not unwrapped). For a
  method, the `cause` is found by descending the chain to an `InvocationTargetException` (to its target).
  The shapes below are the chains seen through `assertField`, outside a scope; inside a scope the scope
  calls the resolved predicate itself, so the chain has one `SerdeException` less, and a `Predicate` field
  gives the raw exception:
  - a static method of `customClass`: `SerdeException` → `InvocationTargetException` → exception of the
    check. This needs the cause that `AnnotationProcessor` drops today (`new SerdeException(String
    .format(...))` without `e` in `supplierFromMethod` and `predicateFromMethod`): the upstream fix adds
    `e` as the cause at these two places (R19);
  - an instance method: `SerdeException` → `SerdeException` → `InvocationTargetException` → exception
    of the check;
  - a `Predicate` field: `SerdeException` → exception of the check.
  The field keeps its value; the other conditions and fields are still evaluated. An `Error` thrown by a
  check (an `AssertionError`, a `StackOverflowError`) is not a failure: it aborts the evaluation raw,
  without `SerdeEvaluationException` nor partial result, the scope and the frames being closed in
  `finally`.
- E7. **Paths**: given by the metadata layer for its engines. For the default engine, one locating walk
  (`ConstraintLocator`, R21, Phase 4) serves the constraint violations and the assertion failures alike:
  - **tests**: the frame of `ConstraintCheck` (write, read, or an evaluation scope on top of it) counts
    the tests of each (instance, field), that is every `checkField` call, whether a condition fails or
    not; this frame is the only home of the counter;
  - **walk**: after the conversion, on the result (read) or the source (write), with the describer, an
    `IdentityHashMap` from each instance to the list of its paths in walk order and a set of ancestors
    against cycles (a shared instance gets each of its paths); in an evaluation, it descends into a class
    that can reach a constraint or an assertion (`mayReachCheck`, a `ClassValue<Boolean>` counting
    `@SerdeAssert` and `@SerdeConfig.asserts`), and it is not subject to the fast path of C4;
  - **what it follows**: in an instance that the hook tested, only the fields it tested (a field the
    engine skipped is not followed, so a shared instance under it gets no extra path), plus the record
    components; a section given by a `@SerdeDefault` provider on write is followed through the edge the
    hook recorded (R20);
  - **mapping**: the k-th test of an (instance, field) gets the k-th path of the instance followed by the
    key of the field, and every failure of that test (one per failed condition) takes this path; a check
    that passes at one path and fails at another is located correctly; pre-order or post-order does not
    change the count, since two occurrences of one instance are in disjoint subtrees and a read builds a
    new instance for each occurrence;
  - **asymmetry**: a field of an instance that a nested entry point of an evaluation converted, and that this entry point skipped, has its
    constraints checked by the walk (not located), while its assertions are not evaluated: the note of the scope on that instance stops the
    assertions only (E4);
  - **self-check, on read only**: the walk checks the described entries of an instance that the engine
    did not convert itself (no field of it tested by the hook: built by a deserializer of the developer, the
    `BadShape` of an open type), as it checks the record components. On write it never does: a section
    that code of the developer writes sits behind the `Value(ADAPTER)` of the describer, so the walk does
    not reach it, and an instance of the engine without tested field (all its fields skipped) is not
    checked, so no skip predicate is called twice (R20). Limit on read: an instance whose fields the engine all skipped on read (skip predicates that hold, or absent keys that keep the value) has no tested field either, so the walk takes it for one the engine did not convert and checks it (C3);
  - **not located** (empty path, the message names the field and its declaring class): a test whose
    instance the walk does not reach; everything the walk meets in or below an instance that the engine
    did not convert itself on read, since the keys of the file are not known there (R21); and the
    failures of a read that stopped on another error (E10), since there is no result to walk. The
    metadata layer keeps the paths it knows in all these cases.
- E8. **Order**: `constraintViolations` in pre-order (a field before the fields of its value), in both
  directions, the ones the walk finds itself (record components, instances checked on read) in walk
  order with the others, and the not located ones last: first those the walk finds in or below an
  instance that the engine did not convert (walk order), then the tests of the field hook that the walk
  does not reach (order of the conversion) (R21). `assertionFailures` in the order of the conversion: on write, pre-order (a field is
  asserted before its value is written); on read, post-order (the fields of a nested section before the
  field that holds it, which is asserted once its value is read). Within a field, the order of E5.
  `all()` as stated above.
- E9. **Records**: on read, the components of a record are not asserted (gap E3 of spec 003), as in a
  normal read; a class nested inside a record is asserted, and on write the components are asserted.
- E10. **Other errors**: a conversion error that is not an assertion or a constraint (wrong type, missing
  key without default value, adapter error, a value that cannot be assigned, a `RuntimeException` of the
  engine), and a resolution error of E5, stop the evaluation: the evaluator raises a
  `SerdeEvaluationException` whose cause is the error and whose partial evaluation holds what was
  collected before it. In the collecting mode, a failed assertion whose value cannot be assigned (a
  `@SerdeDefault` provider that returns null for an `int` field with `NOT_NULL`) is recorded, then the
  assignment fails (`Could not assign`): the evaluation stops there with this failure in the partial
  evaluation. What a partial evaluation holds depends on where the evaluation stopped: on read, the
  assertion failures and the constraint violations that the field hooks recorded so far (R21), all not
  located (E7); the record components and the instances that the engine did not convert are not checked,
  since their walk needs the result; on write, the constraint violations and the assertion failures collected
  before the error (with the default engine, those of the fields converted before it, R20). Known gap, outside the evaluation too: a `null` value read into an `int` field raises a raw
  `NullPointerException` from the standard deserializers (`ObjectDeserializerBuilder`); the evaluator
  reports it as the cause of a `SerdeEvaluationException`.
- E11. **Shared instances**: an instance reached by several paths is checked, and reported, at each path,
  for the constraints (R11) as for the assertions (E7); only a cycle stops a walk. The cost of a walk is
  linear in the number of paths (the size of the written tree), like the write of the engine, which also
  writes a shared instance once per path; a graph with heavy sharing makes both large.

Message of an `AssertionFailure`: `<display path>: fails <condition> of @SerdeAssert, found <value>`
(`null` written as `null`, text as in § 6), or for E6 `<display path>: the custom check <name> of
@SerdeAssert threw <exception class>: <message>`; with an empty path, `<display path>` is
`<field> of <declaring class> (not located)`.

## 11. Verification

- `FieldConstraintsTest`, `ConstraintReaderTest` (reading and § 7), `PortablePatternTest` (subset and
  corpus), `ConstraintValidatorTest` (walk, paths, order), `DefaultEngineConstraintTest` (C1 to C6, every
  entry point), `SerdeConstraintExceptionTest` (§ 5, § 6).
- `SerdeEvaluatorTest` (E1 to E11 with the default engine), and the evaluation cases of the shared suite
  (`AbstractConstraintEquivalenceTest`) for Gson and Jackson (SC-008).
- Shared suite `AbstractConstraintEquivalenceTest` (`test-serde`), run by `serde-gson` and
  `serde-jackson`: each case runs the default engine and the tested engine, and compares both with the
  expected violations of the case (M13, SC-005). `core` does not depend on `test-serde`; its own
  `DefaultEngineConstraintTest` covers the default engine.
