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
negative) and
copy the list; `Pattern` has no public constructor: it is built
only from a valid declaration. `equals`, `hashCode` and `toString` by value (the records' own;
`Pattern.toString()` is `Pattern[source=...]`).

## 3. `ConstraintValidator`

```java
public final class ConstraintValidator {

    /**
     * Every violation that a write of value would raise (R8): sections reachable from it (R11), in
     * walk order, the SERIALIZING default values resolved, the keys skipped on write not checked.
     * Empty if none.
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

    /** @return the violations, unmodifiable, in walk order */
    public @NotNull List<ConstraintViolation> getViolations();
}
```

`getConfigPath()` (inherited, spec 003) returns the path of the first violation; `getCause()` is null.
The list of violations is a `transient` field: `ConstraintViolation` holds a `Field` and the value
checked, which are not serializable; a deserialized exception keeps its message and its path, and
`getViolations()` returns an empty list.

## 6. Messages

Display path: keys joined by `.`, indexes in brackets, e.g. `servers[1].port`. A key that contains
`.`, `[` or `]` is written between double quotes.

Message of a violation: `<display path>: <reason>, found <value>`, where `<value>` is the number as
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
  - servers: must have at most 5 elements, found 6 elements
```

A pattern whose matching exhausts the stack (contract pattern-subset § 4) is not a violation: the
check raises a `SerdeException` whose path is the path of the entry and whose message is
`<display path>: the pattern "<p>" exhausted the stack on a text of <n> characters`.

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
  conversion; after it, the walk in the read direction on the result; violations →
  `SerdeConstraintException`.
- C2. **Write** (`ObjectSerializer.serialize`, `serializeFields`): `checkDeclarations(class of the
  source)`, then the walk in the write direction, the value of an entry being its `SERIALIZING`
  default value when `@SerdeDefault` applies; violations → `SerdeConstraintException` before anything
  is written.
- C3. **Skip**: an entry skipped `ALWAYS` in the direction is not checked; a `CONDITIONAL` write skip
  is not checked on write when its predicate holds for the resolved value, nor on read when its key is
  absent from the source and no default applies to a missing key (R8).
- C4. **Fast path**: no declaration check and no walk when the root reaches no constraint and no open
  type; the walk never descends into a class that cannot reach a constraint nor into a JDK module, and
  stops without error at a field it cannot make accessible (R11).
- C5. **Assertions**: unchanged; on read, a `SerdeAssertException` raised by the conversion comes before
  the walk.
- C6. **Equality of the verdicts**: for every object, `ConstraintValidator.validate(object)` gives the
  same violations as the exception of a write of the object (`serializeFields`), or none when the write
  succeeds.
- C7. **Restore**: a read into an existing object that ends with a `SerdeConstraintException` (or a
  `SerdeException` of a declaration found by the walk) restores the values of the non-static fields of
  the destination before raising it (R8b).

## 9. Checking through the metadata layer (spec 003)

- M10. `SerdeMetadata.planWrite(source)`: after the defaults of the `SERIALIZING` phase and **before**
  its assertions (same order as the default engine, whose constraints come before the assertions on
  write), `checkDeclarations` then the walk in the write direction, the value of an entry being
  `plan.replacement(path)` when `plan.replaces(path)`; violations → `SerdeConstraintException`, before
  any conversion.
- M11. `SerdeMetadata.planRead` and `planReadInto`: `checkDeclarations(target)` first; `planReadInto`
  also takes the snapshot of the destination (R8b).
- M12. `ReadPlan.complete(result)`: after the defaults and the assertions, the walk in the read direction
  with the source kept by the plan (R8, C3); violations → the destination of `planReadInto` restored,
  then `SerdeConstraintException`.
- M13. **Equivalence**: for the same configuration or object, an engine that follows the protocol of the
  metadata layer gives the same violations as the default engine (same paths, constraints, values, order),
  the keys being those of its describer.

## 10. Evaluation of the reads and writes (assertions and constraints)

Decisions: [research.md](../research.md) R19. Requirements: FR-035, FR-036, SC-008.

```java
/** A failed constraint or a failed assertion, at a path. */
public sealed interface FieldViolation permits ConstraintViolation, AssertionFailure {
    @NotNull List<Object> path();
    @NotNull Field field();
    /** The value checked; null only for an AssertionFailure (NOT_NULL). */
    @Nullable Object value();
    @NotNull String message();
}

/** The @SerdeAssert annotations of a field that refused its value during an evaluation. */
public record AssertionFailure(
        @NotNull List<Object> path,
        @NotNull Field field,
        @NotNull List<SerdeAssert> assertions,   // non-empty, declaration order, @SerdeConfig.asserts included
        @NotNull SerdePhase phase,               // SERIALIZING (write) or DESERIALIZING (read)
        @Nullable Object value,
        @Nullable Throwable cause,               // the exception of a CUSTOM check that threw
        @NotNull String message) implements FieldViolation {
    // canonical constructor: copies path and assertions, checks the path elements,
    // phase is never BOTH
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

public final class SerdeEvaluator {
    /**
     * Reads source into a value of type with the deserializer of the context, in the collecting
     * mode: a failed assertion keeps its value and the read goes on. Then checks the constraints of
     * the read. Raises neither SerdeAssertException nor SerdeConstraintException.
     * @throws SerdeException for any other conversion error, or an inconsistent declaration (§ 7)
     */
    public @NotNull ModelEvaluation evaluateRead(@Nullable Object source, @NotNull Type type);

    /**
     * Checks the constraints of a write of value (as validate), then writes it with the serializer
     * of the context into a scratch Config.inMemory() in the collecting mode.
     * @throws SerdeException for any other conversion error, or an inconsistent declaration (§ 7)
     */
    public @NotNull ModelEvaluation evaluateWrite(@Nullable Object value);
}
```

Rules:

- E1. **Collecting mode**: only inside an evaluation, on its thread; a conversion outside it (another
  call, another thread, the typed access of a configuration) behaves as without this spec for the
  assertions: the first failure raises.
- E2. **Default engine**: `SerializerContext` and `DeserializerContext` test the assertions of a field
  through `EvaluationScope.checkAssertions`; outside a scope, the result and the exceptions are those of
  `assertField`, unchanged.
- E3. **Metadata layer** (spec 003, rule M3): inside a scope, a failed assertion is recorded with its
  path and the conversion goes on; outside, it raises as today.
- E4. **Constraints inside a scope**: recorded instead of raised (C1, C2, M10, M12); no destination is
  restored (the read builds a new value).
- E5. **Failed annotations**: each `@SerdeAssert` of the field (and each of `@SerdeConfig.asserts`) of the
  phase or `BOTH` is tested alone; `assertions` lists those that refused the value.
- E6. **`CUSTOM` that throws**: `cause` is the exception of the predicate (unwrapped from the
  `SerdeException` of an `InvocationTargetException`); the field keeps its value.
- E7. **Paths**: given by the metadata layer; for the default engine, path of the section instance (walk
  of R11 on the result or the source) followed by the key of the field; `[key]` when the instance is not
  reached by the walk.
- E8. **Order**: `assertionFailures` and `constraintViolations` in the order of the conversion (keys,
  depth first); `all()` as stated above.
- E9. **Records**: on read, no assertion is applied to a record (gap E3 of spec 003), as in a normal read.
- E10. **Other errors**: a conversion error that is not an assertion, and an inconsistent declaration,
  raise and stop the evaluation.

Message of an `AssertionFailure`: `<display path>: fails @SerdeAssert(<conditions>), found <value>`
(`null` written as `null`, text as in § 6), or for E6 `<display path>: the custom check <name> of
@SerdeAssert(CUSTOM) threw <exception class>: <message>`.

## 11. Verification

- `FieldConstraintsTest`, `ConstraintReaderTest` (reading and § 7), `PortablePatternTest` (subset and
  corpus), `ConstraintValidatorTest` (walk, paths, order), `DefaultEngineConstraintTest` (C1 to C6, every
  entry point), `SerdeConstraintExceptionTest` (§ 5, § 6).
- `SerdeEvaluatorTest` (E1 to E10 with the default engine), and the evaluation cases of the shared suite
  (`AbstractConstraintEquivalenceTest`) for Gson and Jackson (SC-008).
- Shared suite `AbstractConstraintEquivalenceTest` (`test-serde`), run by `serde-gson` and
  `serde-jackson`: each case runs the default engine and the tested engine, and compares both with the
  expected violations of the case (M13, SC-005). `core` does not depend on `test-serde`; its own
  `DefaultEngineConstraintTest` covers the default engine.
