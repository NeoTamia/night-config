# Data model: Declarative constraints on the fields of a model

**Spec**: [spec.md](spec.md) · **Contracts**: [contracts/](contracts/) · **Decisions**: [research.md](research.md)

This feature stores no data. The entities are annotations, immutable API values and package-private
helpers. The canonical constraints of the fields are here; the tasks cite them as `Entity.field`.
All the types are in `core`, package `re.neotamia.nightconfig.core.serde` (the annotations in
`re.neotamia.nightconfig.core.serde.annotations`), in new files.

## 1. Constraint annotations

| Annotation | Member | Type | Default | Constraint |
|---|---|---|---|---|
| `SerdeMin` | `value` | `long` | none | applicable types: numeric (R2) |
| `SerdeMax` | `value` | `long` | none | idem |
| `SerdeDecimalMin` | `value` | `double` | none | finite (R13) |
| `SerdeDecimalMin` | `exclusive` | `boolean` | `false` | |
| `SerdeDecimalMax` | `value`, `exclusive` | `double`, `boolean` | none, `false` | idem |
| `SerdeLength` | `min`, `max` | `int`, `int` | `0`, `Integer.MAX_VALUE` | `0 <= min <= max`; text types |
| `SerdeSize` | `min`, `max` | `int`, `int` | `0`, `Integer.MAX_VALUE` | `0 <= min <= max`; collections, maps, configurations (`UnmodifiableConfig`), arrays |
| `SerdePattern` | `value` | `String` | none | portable subset ([contracts/pattern-subset.md](contracts/pattern-subset.md)); text types |
| `SerdeAllowedValues` | `value` | `String[]` | none | non-empty, no repeat, each accepted by the `SerdeLength` and `SerdePattern` of the field; text types |

Common to all: `@Documented`, `@Retention(RUNTIME)`, `@Target({FIELD, RECORD_COMPONENT})`, not
`@Repeatable`. At most one lower bound (`SerdeMin` or `SerdeDecimalMin`) and one upper bound
(`SerdeMax` or `SerdeDecimalMax`) per field.

**Applicable types** (`ConstraintReader.applicable`), on the erasure of the declared type:

| Family | Types |
|---|---|
| numeric | `byte`, `short`, `int`, `long`, `float`, `double`, `Byte`, `Short`, `Integer`, `Long`, `Float`, `Double`, `BigInteger`, `BigDecimal` |
| text | `String`, any type assignable to `CharSequence` |
| sized | any type assignable to `Collection`, `Map` or `UnmodifiableConfig`; any array type |

A declared type that is a type variable or a wildcard is never applicable.

## 2. `FieldConstraints`

Immutable set of the described constraints of one member.

| Field | Type | Constraint |
|---|---|---|
| `minimum` | `Optional<Minimum>` | from `SerdeMin` (exclusive `false`) or `SerdeDecimalMin` |
| `maximum` | `Optional<Maximum>` | from `SerdeMax` or `SerdeDecimalMax` |
| `length` | `Optional<Length>` | from `SerdeLength` |
| `size` | `Optional<Size>` | from `SerdeSize` |
| `pattern` | `Optional<Pattern>` | from `SerdePattern` |
| `allowedValues` | `Optional<AllowedValues>` | from `SerdeAllowedValues` |
| `all()` | `List<Constraint>` | unmodifiable, in the order `minimum`, `maximum`, `length`, `size`, `pattern`, `allowedValues`; empty iff `isEmpty()` |

- `FieldConstraints.NONE`: the empty set; `SerdeConstraints.of` returns this instance for a member
  without constraint.
- `violatedBy(value)`: the constraints of `all()` that do not accept `value`, in order; empty for
  `null`.
- Equality: by value (two members with the same declarations give equal sets).
- Cached by `ConstraintReader` in a `ClassValue<Map<Field, FieldConstraints>>` keyed by the declaring
  class (no class loader kept alive, R11); `of(RecordComponent)` reads the private field behind the
  component; a refused declaration is not cached (R13).

### 2.1 `Constraint` (sealed interface, nested in `FieldConstraints`)

| Type | Kind | Fields | `accepts(value)` (non-null value; `null` is always accepted) |
|---|---|---|---|
| `Minimum` | record | `BigDecimal value`, `boolean exclusive` | `n > value`, or `n >= value` if not exclusive; `n` = R3 conversion; NaN refused; `+Inf` accepted; `-Inf` refused |
| `Maximum` | record | `BigDecimal value`, `boolean exclusive` | symmetric |
| `Length` | record | `int min`, `int max` | `min <= codePoints(text) <= max` (R4) |
| `Size` | record | `int min`, `int max` | `min <= count <= max`; count = `Collection.size()`, `Map.size()`, `Array.getLength()`, `UnmodifiableConfig.size()` |
| `Pattern` | final class | `String source` | `PortablePattern.find(source, text)` (R5) |
| `AllowedValues` | record | `List<String> values` | `values.contains(text.toString())` |

- `Minimum.value` and `Maximum.value`: `BigDecimal.valueOf(long)` for the integer family,
  `BigDecimal.valueOf(double)` for the decimal family (R3); never null; normalized by the canonical
  constructor with `stripTrailingZeros()` then `setScale(0)` if the scale is negative (`1000`, not
  `1E+3`; a bound beyond `1E+1000`, out of the range of every number type, stays in scientific notation
  rather than being expanded), so that `@SerdeDecimalMax(1)` and `@SerdeMax(1)` give equal
  values (`1`, not `1.0`) and `BigDecimal.equals` agrees with `compareTo`.
- `Length.UNBOUNDED` and `Size.UNBOUNDED` = `Integer.MAX_VALUE`: a `max` equal to it means no maximum
  (the integrator then exports no `maxLength`).
- `Pattern.source`: the text of `SerdePattern.value`, as written; `equals` and `hashCode` on it. The
  compiled Java pattern is held by `Pattern` (private field) and never exposed.
- `AllowedValues.values`: unmodifiable copy, declaration order, no repeat.
- `accepts` of a value of a type the constraint does not apply to: `IllegalArgumentException` (cannot
  happen through the serde, since the declared type was checked; it protects the direct callers).

## 3. `ConstraintViolation` (record)

| Field | Type | Constraint |
|---|---|---|
| `path` | `List<Object>` | unmodifiable; elements `String` (key) or `Integer` (index); non-empty for a located violation, empty for a violation that is not located, in the cases of contract E7 |
| `field` | `Field` | the field that carries the constraint (the private field of a record component) |
| `constraint` | `FieldConstraints.Constraint` | one of `SerdeConstraints.of(field).all()` |
| `value` | `Object` | the Java value checked, never null (FR-013) |
| `message` | `String` | format of [contracts/constraints-api.md](contracts/constraints-api.md) § 6 |

## 4. `SerdeConstraintException`

| Field | Type | Constraint |
|---|---|---|
| `violations` | `List<ConstraintViolation>` | unmodifiable; the located ones in walk order (R9), then the not located ones in the order of the conversion (R21); non-empty when the exception is thrown; `transient`, so `getViolations()` returns an empty list after a Java deserialization |
| `getConfigPath()` | `List<Object>` | the path of the first located violation (empty if none is located, R21), given to the constructor of `SerdeException` with path (spec 003) and stored there, so it is kept after a Java deserialization |
| `getMessage()` | `String` | count line + one line per violation (§ 6 of the contract) |

Extends `SerdeException`; `final`; `serialVersionUID` declared.

## 5. `ConstraintValidator`

| Field | Type | Constraint |
|---|---|---|
| `describer` | `ConfigKeyDescriber` | non-null; the one given to `SerdeConstraints.validator` |

- `validate(value)`: walk of R11 in the write direction, `SERIALIZING` defaults resolved and write
  skips applied (R8): the verdict of a write; returns the violations, never raises `SerdeConstraintException`; raises `SerdeException` for an
  inconsistent declaration (R13) or an error of `describe` (K5 of spec 003).
- `checkDeclarations(type)`: reads the `FieldConstraints` of every field of every section reachable
  from `type` (declared types of fields, type arguments of collections and maps, component types);
  raises the first `SerdeException` of R13.
- Stateless besides the describer: safe under concurrent access if the describer is.

## 5b. Evaluation (R19)

| Entity.field | Type | Constraint |
|---|---|---|
| `FieldViolation` | sealed interface | permits `ConstraintViolation` and `AssertionFailure`; `path`, `field`, `value`, `message` |
| `AssertionFailure.path` | `List<Object>` | unmodifiable, `String` or `Integer`; empty when the instance is not located (E7), never otherwise; the path of the k-th test of its (instance, field), E7 |
| `AssertionFailure.field` | `Field` | the field whose `@SerdeAssert` failed |
| `AssertionFailure.assertion` | `SerdeAssert` | the annotation, standalone or one of `@SerdeConfig.asserts` |
| `AssertionFailure.condition` | `SerdeAssert.AssertThat` | one of `assertion.value()`; one failure per failed condition (E5) |
| `AssertionFailure.phase` | `SerdePhase` | `SERIALIZING` or `DESERIALIZING`, never `BOTH` |
| `AssertionFailure.value` | `Object` | may be null (`NOT_NULL`) |
| `AssertionFailure.cause` | `Throwable` | non-null only for a `CUSTOM` condition whose check threw (E6) |
| `AssertionFailure.message` | `String` | format of contract constraints-api § 10 |
| `ModelEvaluation.result` | `Object` | the value read; null for a write |
| `ModelEvaluation.assertionFailures` | `List<AssertionFailure>` | unmodifiable, conversion order |
| `ModelEvaluation.constraintViolations` | `List<ConstraintViolation>` | unmodifiable, walk order |
| `ModelEvaluation.phase` | `SerdePhase` | `SERIALIZING` or `DESERIALIZING` |
| `ModelEvaluation.all` | `List<FieldViolation>` | read: assertions then constraints; write: constraints then assertions |
| `SerdeEvaluationException.partialEvaluation` | `ModelEvaluation` | transient; the failures collected before the error, `result` null (E10); `getPartialEvaluation()` returns an empty evaluation after a deserialization of the exception |
| `SerdeEvaluator.context` | `SerdeContext` | non-null; its describer is present (else no evaluator) |

`ConstraintViolation` implements `FieldViolation` (its `value` stays non-null).

## 6. Package-private helpers

| Type | Role |
|---|---|
| `ConstraintReader` | annotations to `FieldConstraints`, consistency rules of R13, cache |
| `PortablePattern` | parse, refuse (construct and 0-based position in UTF-16 units of the pattern), translate to Java, `find` |
| `ConstraintWalker` | walk of R11: direction, resolver of the value written, set of ancestors, path |
| `EvaluationScope` | collecting mode (R19, E1): per-thread stack of scopes (`ThreadLocal`), opened and closed in `finally` by the evaluator, suspended while it runs the checks; evaluates each condition once (E5); records the assertion failures (instance, field, condition, value, cause) and the constraint violations; flag "constraints checked" and a count of the entries of `ConstraintCheck` and of the metadata layer per frame, only the outermost recording (E4); the tests are counted by the frame of `ConstraintCheck` it sits on (E7); inactive outside an evaluation |
| `ConstraintLocator` | locating walk of R21 and E7 (Phase 4): `IdentityHashMap` from instance to paths, set of ancestors, follows only the fields tested by the hook plus the record components, k-th test to k-th path; the evaluation adds `mayReachCheck` (`ClassValue<Boolean>`, constraints or assertions, E7) |
| `ConstraintCheck` | calls of the default engine (R12): `write` and `read` (frames on a per-thread stack shared with the evaluation scope; on write, the frame keeps the `SerdeConstraintException` its hook raised, snapshots the destination config and restores it when that exception is found in the cause chain of the error, R20), `beforeRead`, `afterRead`; snapshot and restore of a read destination, recursive over its section objects and the containers updated in place (R8b); the field hook `checkField(Field, Object, Object, AssertionTest)` of both contexts, with the nested interface `ConstraintCheck.AssertionTest` (`boolean test(Field, Object, Object)`): counts the tests per (instance, field) in its frame, the only home of that counter (E7), and records the constraint violations of the value (R21), then runs the test; `mayReachConstraint` and the "graph checked" cache (two `ClassValue<Boolean>`, R11) |

### 6.1 `ConstraintWalker` state per walk

| Field | Type | Constraint |
|---|---|---|
| `direction` | `WRITE` or `READ` | selects `KeyEntry.writeSkip` or `readSkip` |
| `resolver` | `(Object instance, KeyEntry entry, Object fieldValue, List<Object> path) -> Object` | write: value written (default value or field value); read: the field value |
| `source` | `Object` | read only: the raw source of the conversion, followed by the name actually present at each level (the key, else the first alternate name present, M8), separately from `path`, which keeps the written keys (presence of a key, R8) |
| `described` | `Map<Class<?>, TypeKeys>` | memo of `describe` for one walk |
| `path` | `ArrayList<Object>` | current path, push and pop |
| `ancestors` | identity set | the values on the current path (cycles only, E11) |
| `violations` | `ArrayList<ConstraintViolation>` | in order |

## 7. Relations

```text
KeyEntry (spec 003) --field()--> Field --SerdeConstraints.of--> FieldConstraints --all()--> Constraint
ConfigKeyDescriber (spec 003) --SerdeConstraints.validator--> ConstraintValidator --validate--> ConstraintViolation*
default engine / SerdeMetadata --ConstraintCheck / walker--> SerdeConstraintException(ConstraintViolation+)
SerdeContext --SerdeConstraints.evaluator--> SerdeEvaluator --evaluateRead / evaluateWrite (EvaluationScope)--> ModelEvaluation(AssertionFailure*, ConstraintViolation*)
```
