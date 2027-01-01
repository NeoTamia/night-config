# Research: Declarative constraints on the fields of a model

**Spec**: [spec.md](spec.md) · **Date**: 2026-12-28

Each section gives the decision, its rationale and the alternatives considered. The decisions
marked **(user)** were taken by the user in the session of 2026-12-28 (spec, Clarifications); the
others are taken here, with their rationale, because they have a clear default.

Sources read: `core/src/main/java/re/neotamia/nightconfig/core/serde/` on `dev` (`350d64f1`), the
deprecated `core/.../conversion/Spec*.java`, the documents of spec 003 (`specs/003-serde-engines/`)
and its implementation in progress (branch `feat/003-serde-engines`, `1375cb11`: `ConfigKeyDescriber`,
`TypeKeys`, `KeyEntry`, `SerdeException.getConfigPath()`), the NTConfig spec
`002-config-validation` and the NTSchema specs `001-schema-model-validation` and
`002-json-schema-coverage` (pattern dialect).

---

## R1. Annotation set and names (user)

**Decision**: eight annotations, in new files of `re.neotamia.nightconfig.core.serde.annotations`:

| Annotation | Members | Meaning |
|---|---|---|
| `@SerdeMin` | `long value` | integer lower bound, inclusive |
| `@SerdeMax` | `long value` | integer upper bound, inclusive |
| `@SerdeDecimalMin` | `double value`, `boolean exclusive() default false` | decimal lower bound |
| `@SerdeDecimalMax` | `double value`, `boolean exclusive() default false` | decimal upper bound |
| `@SerdeLength` | `int min() default 0`, `int max() default Integer.MAX_VALUE` | text length, code points |
| `@SerdeSize` | `int min() default 0`, `int max() default Integer.MAX_VALUE` | elements of a collection, an array or a map |
| `@SerdePattern` | `String value` | portable pattern (R5), searched anywhere |
| `@SerdeAllowedValues` | `String[] value` | allowed texts, case sensitive |

All are `@Documented`, `@Retention(RUNTIME)`, `@Target({FIELD, RECORD_COMPONENT})`, not
repeatable.

**Rationale**: the user refused bounds written as text: a typo in `"6553S"` is seen only at the
first use of the class, while a typed member is checked by the compiler. Two families follow:
`long` is exact for every integer value (a `double` is not above 2^53), and `double` covers the
decimal bounds (`0.5`, `1e-3`). The split is the one of Bean Validation (`@Min`/`@Max` on `long`,
`@DecimalMin`/`@DecimalMax`), known to the Java developers and mapped to JSON Schema by every
schema generator. The difference with Bean Validation (a `double` rather than a `String` for the
decimal bounds) follows the same refusal of text. In Kotlin, `@SerdeMin(1)` compiles (an integer
literal takes the expected type `Long`) and `@SerdeDecimalMax(1.0)` needs a decimal literal, which
is the natural writing of a decimal bound.

`exclusive` exists only on the decimal bounds: on an integer, an exclusive bound `n` is the
inclusive bound `n + 1`, and JSON Schema (`minimum` against `exclusiveMinimum`) gives the same set
for an integer type. `@SerdeLength` and `@SerdeSize` group the two ends, since a length or a size
is an interval of non-negative integers with no exclusivity and no precision issue.

`@SerdeAllowedValues` and not `@SerdeOneOf`: `oneOf` is a JSON Schema keyword with another meaning
(exactly one sub-schema), which would mislead the integrator that translates it (`enum`).

**Alternatives considered**: one `@SerdeRange(min = "1", max = "65535")` with decimal text (refused
by the user); `double` members only (inexact for large `long` values, `@SerdeRange(min = 1.0)` in
Kotlin for an integer field); members in `@SerdeConfig` (out of scope, R15).

## R2. Types each annotation applies to

**Decision**: checked on the declared type of the field (its erasure; a type variable or a wildcard
is never applicable):

- numeric bounds: `byte`, `short`, `int`, `long`, `float`, `double`, their wrappers, `BigInteger`,
  `BigDecimal`;
- `@SerdeLength`, `@SerdePattern`, `@SerdeAllowedValues`: `String` and any type assignable to
  `CharSequence`;
- `@SerdeSize`: any type assignable to `Collection`, `Map` or `UnmodifiableConfig` (a section kept as a
  configuration), and arrays.

Any other declared type (`Object`, `Number`, `Optional`, an enum, `char`, a date, a type of the
user) is refused at the first use (R13), with the field, the annotation and the type.

**Rationale**: a constraint is exported into a schema: it must apply to a value whose shape in the
file is known (a number, a text, a list, a section). `Number` and `Object` hide this shape; an enum
already restricts its values (`TypeKeys.EnumConstants` of spec 003 gives its written names); `char`
is written as a `Character` by the default engine and as a string by Gson and Jackson (gap E12 of
spec 003). A silent "not applicable" would let a developer believe that their field is checked.

**Alternatives considered**: ignore an inapplicable annotation (silent, refused above); check by the
runtime class of the value (the schema could not be exported from the declaration).

## R3. Numeric comparison

**Decision**: every comparison is done between `BigDecimal` values:

- bound of `@SerdeMin`/`@SerdeMax`: `BigDecimal.valueOf(long)`, exact;
- bound of `@SerdeDecimalMin`/`@SerdeDecimalMax`: `BigDecimal.valueOf(double)`, the shortest
  decimal text of the double (`Double.toString`, shortest since JDK 19), so `0.1` is `0.1`;
- value: `byte`/`short`/`int`/`long` and wrappers by `BigDecimal.valueOf(long)`, `BigInteger` by
  `new BigDecimal(BigInteger)`, `BigDecimal` as is, `float` by `new BigDecimal(Float.toString(f))`,
  `double` by `BigDecimal.valueOf(d)`;
- NaN violates every bound; positive infinity violates every maximum and satisfies every minimum,
  negative infinity the reverse;
- a decimal bound that is NaN or infinite is an inconsistent declaration (R13).

The described value (R10) gives the bound as a `BigDecimal` without trailing zeros
(`stripTrailingZeros()`, then `setScale(0)` when the scale is negative, so that `1000` stays `1000` and
not `1E+3`; `@SerdeDecimalMax(1)` gives `1`, like `@SerdeMax(1)`): the integrator writes it into JSON
Schema without loss (`minimum: 0.1`).

**Exactness against the editors**: the verdict of night-config is exact. The JavaScript validators
that an editor uses (ajv, the JSON language service of VS Code) compare doubles: a `long`
`9007199254740993` against `@SerdeMax(9007199254740992)` is refused by night-config and accepted by such
an editor, and so is a `BigDecimal` beyond 17 significant digits. The README states it; NTConfig keeps
the verdict of night-config as the authority.

**Rationale**: an exact comparison is the only one that gives the same verdict as a JSON Schema
validator on the decimal text of the file, and the same verdict on a `long` field and on a
`BigInteger` field. The shortest decimal text is what the developer wrote (`@SerdeDecimalMin(0.1)`)
and what a format writes for a `double` (`Double.toString`); with `new BigDecimal(0.1)` (exact
binary value), a `BigDecimal` field equal to `0.1` would be below the minimum `0.1`.

**Alternatives considered**: compare in `double` (inexact above 2^53, and `0.1f` against `0.1`
depends on the widening); compare in the type of the field (four code paths, bounds wider than the
type overflow).

## R4. Text length

**Decision**: `String.codePointCount(0, length())` (for a `CharSequence`,
`Character.codePointCount(seq, 0, seq.length())`); an unpaired surrogate counts one.

**Rationale**: JSON Schema counts the characters as defined by RFC 8259, that is code points; the
editors that validate the file against the exported schema count the same way. `String.length()`
would accept a name of 16 emoji as 32 characters long, and refuse it where the editor accepts it.

**Alternatives considered**: UTF-16 units (two verdicts, refused); grapheme clusters (no JSON
Schema validator counts them).

## R5. Pattern dialect: portable subset with the ECMA-262 meaning (user)

**Decision**: a pattern is written in the portable subset of [contracts/pattern-subset.md](contracts/pattern-subset.md):
constructs of ECMA-262 (Unicode mode, no flag) that night-config can check with exactly the
ECMA-262 meaning. A package-private class `PortablePattern` parses the pattern, refuses any
construct outside the subset with its name and its position, and translates the accepted pattern
into a `java.util.regex.Pattern` that has the ECMA-262 meaning:

- `.` becomes `[^\n\r\u2028\u2029]` (Java's `.` also excludes `\u0085`);
- `$` becomes `\z` (Java's `$` also matches before a final line terminator);
- `\s` and `\S` become the explicit class of the ECMA-262 white spaces and line terminators (Java's
  `\s` is ASCII);
- `\v` becomes `\x0B` (Java's `\v` is a class of vertical spaces);
- `\b` and `\B` become lookarounds over `[A-Za-z0-9_]` (`(?:(?<=W)(?!W)|(?<!W)(?=W))` and its
  negation): since JDK 19 Java's `\b` is ASCII, but it still counts a non-spacing mark after a word
  character as a word character (`a\b` does not match `"a\u0301"` in Java, it does in ECMA-262);
- the rest is copied: `\d`, `\w` and their negations are ASCII in both dialects.

`\u{...}` is refused (`code point escape`): an engine without the flag `u` reads it as `u{...}`, the
whitelist of NTSchema 001 refuses it, and the character itself means the same. The escapes that Java
accepts and ECMA-262 `u` refuses (`\-` outside a class, `\,`, `\:`...) and the quantifier bounds above
`2147483647` are refused with a name (contract pattern-subset § 3).

**Cost**: the subset does not bound backtracking. A repeated group over 2,000 characters exhausts the
stack of `java.util.regex`; `find` catches `StackOverflowError` and raises a `SerdeException`
(contract pattern-subset § 4), so that a long value in a file never escapes as an `Error` past every
`catch (Exception)`. The time of a match stays unbounded: the README gives the patterns to avoid.

The check is a search (`Matcher.find()`), not a whole match: JSON Schema's `pattern` is not
anchored. The described pattern (R10) gives the text as written: the integrator exports it as is.

The verdict is proven against an ECMA-262 engine by a corpus committed in the tests
(`core/src/test/resources/.../pattern-corpus.tsv`: pattern, text, expected verdict), generated by a
Node.js script (`scripts/pattern-corpus/generate.mjs`, run by hand when the corpus changes) from an
input list. The tests of the fork read the committed verdicts: no JavaScript engine is needed to
build or to test.

**Rationale**: the user chose one verdict everywhere. The subset is part of the ECMA-262 syntax, and of
what NTSchema spec `002-json-schema-coverage` accepts: every pattern accepted here is accepted by any
JSON Schema validator and by NTSchema 002, with the same meaning. It is close to the whitelist of
NTSchema spec `001-schema-model-validation` (constructs common to ECMA-262 and Java); NTConfig, which
depends on both, runs the corpus of this spec against NTSchema to confirm it. Refusing at the first use (R13)
keeps an unsupported construct from reaching a file. The translation covers the few constructs that
both dialects accept with different meanings; without it, the subset would have to drop `.`, `$` and
`\s`, which are in most real patterns.

A committed corpus rather than a JavaScript engine in the tests: GraalJS is a heavy polyglot
dependency, Nashorn implements ECMAScript 5.1 without the Unicode mode. The generator is a few lines
of Node.js, and the committed file makes the verdict reviewable.

**Alternatives considered**: Java syntax checked by `java.util.regex` (two verdicts, refused by the
user); a pluggable pattern checker (a public extension point, a verdict that depends on what is
plugged in, refused by the user); the whole ECMA-262 syntax (named groups, backreferences,
lookbehind, `\p{...}`: a full translator, the job of NTSchema spec 002, out of scope).

## R6. Allowed values for text: included

**Decision**: `@SerdeAllowedValues`, for text fields only, case sensitive, whole text. The list keeps
the declaration order and refuses repeats and an empty list (R13).

**Rationale**: the deprecated `@SpecStringInArray` has it, so the replacement table (R16) would
otherwise have a hole; a "mode" or "difficulty" text is common in configurations that cannot use an
enum (values defined by another mod, case of the file imposed); JSON Schema has `enum`, which the
editors complete. The cost is low: one comparison. Case insensitivity (`@SpecStringInArray` has
`ignoreCase`) is left out: JSON Schema `enum` cannot express it, and a pattern `(?i)` is outside the
subset; two verdicts would follow.

**Alternatives considered**: left out (hole in the replacement table); with an `ignoreCase` member
(not exportable).

## R7. Exclusive bounds: on the decimal bounds

**Decision**: `exclusive` member on `@SerdeDecimalMin` and `@SerdeDecimalMax` (R1). An interval whose
two ends are equal with one of them exclusive is empty and refused (R13).

**Rationale**: a ratio "strictly positive" (`(0, 1]`) cannot be written otherwise with a decimal
bound; JSON Schema has `exclusiveMinimum` and `exclusiveMaximum`, draft-07 and 2020-12. On an integer,
it is redundant (R1).

## R8. Directions, null, skipped fields, default values

**Decision**:

- The constraints are checked in both directions, always; no `phase` member. On read, on the value
  obtained, after the default value is resolved and the field assigned; on write, before anything is
  written, on the value that will be written (the default value when `@SerdeDefault` replaces a null
  or empty value in the `SERIALIZING` phase).
- `null` is never reported (spec, FR-013).
- A key that the engine always skips in a direction (`KeyEntry.writeSkip` or `readSkip` equal to
  `ALWAYS`) is not checked in this direction.
- A key skipped on write under a condition (`writeSkip` equal to `CONDITIONAL`) is checked only when
  it is written:
  - on write, the default engine evaluates the skip predicates of the field
    (`AnnotationProcessor.resolveSkipSerializingIfPredicate`, `resolveSkipPredicate` and the
    `SerdeConfig` variants, package-private, read-only use) on the raw value of the field, before any
    default value, as `SerializerContext` does (`skipField` before `findDefaultValueSupplier`); when the
    field is skipped, it is neither checked nor descended into, and the walk gives it no path. With
    `@SerdeSkipSerializingIf(IS_NULL)` and `@SerdeDefault(whenValue = IS_NULL)` on a null field, the
    engine writes nothing, so nothing is checked. Through the metadata layer, whose describer gives only `CONDITIONAL`,
    the decision of the engine is not inferred: the walk before the conversion leaves the conditional
    entries aside, and after the conversion it checks each conditional entry whose key the engine wrote
    into the configuration, with the value written (the field value or `plan.replacement(path)`). Each
    inclusion rule of the engine is thus kept as it is: with Jackson `@JsonInclude(NON_NULL)`, an empty
    text is written and checked; with `NON_EMPTY` it is not written and not checked; `NON_DEFAULT` and
    custom filters likewise. A violation of such an entry is raised after the conversion, and the
    destination is restored first: the engines call `SerdeMetadata.planWrite(source, destination)` (an
    overload added by this spec, one call in each engine module), which takes the same shallow snapshot as
    `ConstraintCheck.write` (R20); `WritePlan.applyComments(written)`, the call that the protocol already
    makes after the conversion, runs this check and restores the destination before raising. So that the
    error follows the order of the default engine, a conditional entry that violates a constraint is a
    candidate kept in field order: when one precedes the first failed assertion (or there is no failed
    assertion), `planWrite` raises nothing before the conversion and `applyComments` chooses the error
    over the whole list once the written keys are known; a failed assertion that no candidate precedes
    is raised before the conversion (contract M10, divergence in M13). `serialize` has no destination to restore: its result is discarded. `validate`, which has only
    the key description, cannot know the inclusion decision of such an engine: it checks a conditional
    entry as if written (C6, over-report only);
  - on read, the presence of a key is looked up in the source by the name actually present at each level:
    the key of the entry, else the first of its alternate names that is present (rule M8 of spec 003),
    for the entry and for every section above it; the path reported for a violation stays made of the
    written keys (FR-051). An entry whose key (and every alternate name) is absent from the source, whose
    `writeSkip` is `CONDITIONAL` and which has no `@SerdeDefault` applicable to a missing key, is not
    checked: its value is the one implied by the skip (`SkippedOnSave`) or the one the object already
    had, not a value of the file.
- The default values are checked when they are applied, never up front.
- `ConstraintValidator.validate(object)` gives the verdict of a write of the object: it resolves the
  `SERIALIZING` defaults (rules M2 of the metadata layer, which are those of the default engine) and
  applies the write skips above. The verdict of a read is the one of the read itself.

**Rationale**: a constraint describes the valid values of a key of the file: it is exported into the
schema of the file, so what night-config writes must validate against it, and what it reads too. A
phase would allow a schema that the written file does not respect. Null follows Bean Validation and
JSON Schema (the constraint keywords ignore the values of another type), and leaves nullability to
`@SerdeAssert(NOT_NULL)`, which already exists. A key that is not written is absent from the file,
and JSON Schema accepts an absent key: checking `@SerdeSkipSerializingIf(IS_EMPTY) @SerdeSize(min = 1)
List<String> tags = List.of()` would refuse a write that writes nothing, and a read of the absent key
that gives back the implied empty list, where the schema exported by NTConfig accepts the file (two
verdicts, against SC-002 of NTConfig 002). `validate` takes the write verdict because its main use is
the default instance of a model (NTConfig 002, US3-5), whose defaults are written into the file. A default value is supplied by a field or a method
that may need an instance of the model (`@SerdeDefault.provider`); night-config does not create an
instance on its own, so an up-front check is left to the integrator, who builds a default instance
and passes it to `ConstraintValidator.validate` (User Story 2, scenario 6), which gives the verdict
of writing it.

**Alternatives considered**: a `phase` member like `@SerdeAssert` (refused above); check only on
read (a program could write a file that its own schema refuses); check the conditional keys always
(false positives above); a `validate(Object, Direction)` (the read verdict needs the raw source, which
an object alone does not have).

## R8b. Read into an existing object: restored on a constraint error (user)

**Decision**: when a read into an existing object (`deserializeFields(source, destination)`,
`ReadPlan.complete` after `planReadInto`) ends with a `SerdeConstraintException`, or with a
`SerdeException` of an inconsistent declaration found by the walk or by the field hook during the
conversion (R13, open types; a `ValueDeserializer` of the developer that calls `deserializeFields` on an
instance of a class with an inconsistent declaration), the destination is restored. The read frame keeps
the declaration error that its hook raised, and `ConstraintCheck.read`, which wraps the conversion,
finds it in the cause chain (`DeserializerContext` wraps the errors of a nested value), restores the
destination and raises it unwrapped, as `ConstraintCheck.write` does (R20): `ConstraintCheck` (and `SerdeMetadata.planReadInto`) takes a snapshot of the values of the
non-static fields of the destination and of every section object reachable from it (through the
describer, with a set of ancestors), and the content of every collection, map and array reachable from
these fields, before the conversion; on error it writes back the field values of each snapshotted
object and, for a collection, a map or an array that is still the same instance after the read, its
content, by the least intrusive operation: nothing when its content is unchanged (same size and the
same elements by identity, in order; for a map, the same keys mapped to the same values by identity);
element-wise `set` (`List`) or `put` (`Map`, same key set) when only elements changed, which a
fixed-size list such as `Arrays.asList` accepts; `clear` then `addAll` or `putAll` only when the size
or the key set changed; element copy for an array. An unmodifiable container (`List.of`, an
unmodifiable view) cannot have been changed in place, so its content is always equal to the snapshot
and it is never touched; a container that a read changed in a way that its own operations refuse
(cannot happen through the default engine, Gson or Jackson, which only change mutable containers)
would surface as the original constraint error with the `UnsupportedOperationException` as a
suppressed exception, after the other containers are restored. This covers an engine that updates a
nested object or a container in place, as Jackson does with `@JsonMerge`, as well as the default
engine and Gson, which assign new values. Any other conversion error keeps its current behavior (the destination
may be partly assigned). Nothing is copied when the root cannot reach a constraint (fast path).

**Rationale**: the user chose atomicity for the constraints: the reload of NTConfig
(`loadAndUpdate`) reads into the live object, and a refused file must not leave `port = 70000` in it.
Limiting it to the constraint errors keeps the behavior of the models without constraint unchanged
(FR-015). A final field the engine assigned by reflection is restored the same way.

**Alternatives considered**: atomic for every conversion error (changes the existing behavior, refused
by the user); not atomic (the live object keeps the refused values, refused by the user).

## R9. Reporting: every violation in one error (user)

**Decision**:

- `SerdeConstraintException`, new public final class of `core.serde`, extends `SerdeException`;
  public constructor `(List<ConstraintViolation>)`, non-empty; `getViolations()` returns them in
  order; `getConfigPath()` (spec 003) returns the path of the first violation.
- `ConstraintViolation`, public record: `path` (keys and list indexes, like
  `SerdeException.getConfigPath()`), `field`, `constraint` (the described constraint, R10), `value`
  (Java value found), `message`.
- Order: depth first, in the order of the entries of the key description, a field's own constraints
  before the constraints of its nested values; for one field, in the order of
  `FieldConstraints.all()`.
- Message of a violation: `<display path>: <reason>, found <value>` (formats in
  [contracts/constraints-api.md](contracts/constraints-api.md) § 6). Message of the exception: the
  count, then one line per violation.
- The default engine raises it on read at the end of the walk of the converted value, on write at the
  end of the conversion, or at the first failed assertion with the violations found before it (R20). The check that returns
  the list without raising it is `ConstraintValidator.validate`.

**Rationale**: the user chose the complete report: an administrator fixes every error in one pass,
and NTConfig builds its report from the list (path, expected, found) without parsing a message. A
subclass of `SerdeException` is caught by every existing `catch` of conversion errors. It cannot
extend `SerdeAssertException`, which is `final` (upstream file), and a constraint is not an
assertion: an integrator that distinguishes the two by type keeps doing so.

**Alternatives considered**: first violation only (refused by the user); violations of one object
only (incomplete).

## R10. Reading access: a separate described value (user)

**Decision**: public types of `core.serde` (signatures in
[contracts/constraints-api.md](contracts/constraints-api.md)):

- `SerdeConstraints.of(Field)` and `SerdeConstraints.of(RecordComponent)`: the `FieldConstraints` of
  a member, checked for consistency (R13), cached per field;
- `FieldConstraints`: immutable; typed accessors (`minimum()`, `maximum()`, `length()`, `size()`,
  `pattern()`, `allowedValues()`, each an `Optional`), `all()` in a fixed order, `isEmpty()`,
  `violatedBy(Object)`;
- `FieldConstraints.Constraint`, sealed, implemented by the records `Minimum`, `Maximum`, `Length`,
  `Size`, `Pattern` and `AllowedValues`, each with `accepts(Object)`;
- `ConstraintValidator`, obtained by `SerdeConstraints.validator(ConfigKeyDescriber)` or
  `SerdeConstraints.validator(SerdeContext)` (an empty `Optional` when the context has no
  describer, FR-033): `validate(Object)` and `checkDeclarations(Type)`.

The constraints do not join `KeyEntry` of spec 003: the integrator calls
`SerdeConstraints.of(entry.field())`.

The two families of numeric bounds give the same `Minimum` or `Maximum` (a `BigDecimal` and the
exclusivity): the integrator does not need to know which annotation was used, and the export is the
same (`minimum`, `exclusiveMinimum`).

**Rationale**: the user chose a described value: it is checked once, its shape does not follow the
annotations (a future `@SerdeConfig` member, R15, would give the same value), and it carries the
verdict (`accepts`), so NTConfig never reimplements it (SC-002). Not joining `KeyEntry` keeps spec
003 unchanged and keeps the constraints independent of the engine: they belong to the field, and a
`KeyEntry` always has the field behind a member that can carry an annotation (a Jackson property
without a field cannot carry one, since the annotations target fields and record components).
Nested records with `Optional` accessors follow the style of `TypeKeys` (spec 003).

The described record component and the field behind it give equal answers: the annotations target
both, so Java copies them on both (JLS 8.10.3). Kotlin has no record component target: a
`@JvmRecord data class` may carry the annotation only on the field. `of(RecordComponent)` is therefore
defined as `of(the private field of the component)`, which is also what the walk reads through
`KeyEntry.field()`.

**Alternatives considered**: a `constraints` component in `KeyEntry` (couples the two specs, changes
a record of spec 003, refused by the user); the annotations by reflection only (each consumer
reimplements the reading and the semantics, refused by the user).

## R11. Walk of the converted value

**Decision**: a package-private `ConstraintWalker` walks a value with a `ConfigKeyDescriber`
(spec 003), like the metadata layer (rule M6 of spec 003):

- for a non-null value whose runtime class is described as a `TypeKeys.Section`, for each entry in
  order: skip it if the entry is skipped `ALWAYS` in the current direction, has no field, or is skipped
  under a condition that holds for this value (R8); read the value of the field (for a record, the
  private field behind the component, as the default engine does, never the accessor); check the
  `FieldConstraints` of the field; then descend into the value;
- **descent**, only where a constraint can be: into a value only if `mayReachConstraint` (below) holds
  for its runtime class, and never into a class of a named JDK module (`java.*`, `jdk.*`, `sun.*`,
  `com.sun.*`); into lists, collections and arrays (path element: the index in iteration order,
  `Integer`; for a `Set` this is its iteration order, the position in the file when the engine built
  it from a list in order, such as `LinkedHashSet`) and into the values of maps (path element:
  `String.valueOf(key)`); a configuration value (`UnmodifiableConfig`) is a closed leaf, not descended
  into, by the walk of the default engine as by `validate`; a `TypeKeys.Value` (scalar, adapter) or `EnumConstants` stops
  the descent. If a field cannot be made accessible (`trySetAccessible()` returns false), the descent
  stops for that value, without error: the converter could not have filled it either;
- the path of a violation is made of the `KeyEntry.key` of each section, the index or the map key;
- **write**: the value checked for an entry is given by a resolver
  `(Object instance, KeyEntry entry, Object fieldValue, List<Object> path) -> Object`: the value of the
  field, or its default value (R8). This resolver serves `ConstraintValidator.validate` only, which
  predicts a write without converting: with the default engine it resolves the default with
  `ObjectSerializer.findDefaultValueSupplier` (package-private, existing), so its verdict equals the
  write only if the default providers and skip predicates are deterministic (C6). A real write of the
  default engine does not use it: the value is checked at the field hook of `SerializerContext`, on the
  value the engine writes, and each provider is called once (R20). The metadata layer resolves it with
  `WritePlan.replacement(path)` (spec 003), which calls no provider again. The walk descends into the
  resolved value;
- **read of the default engine**: the values are checked at the field hook of `DeserializerContext`,
  on the value the engine assigns, and this walk only locates them and adds the record components, which
  the hook never sees (R21);
- **read**: the walk also receives the raw source of the conversion (the configuration or the value
  read) and follows it in parallel with the path, by the name actually present at each level (the key,
  else the first alternate name present, M8), so that it knows whether the key of an entry was present
  (R8); the reported path keeps the written keys;
- **write of the default engine**: the walk before the conversion is not used to check the values
  written; they are checked during the conversion, at the field hook of `SerializerContext` (R20), which
  sees the value the engine writes, after its own skip decision and its own default value. Only
  `ConstraintValidator.validate`, which predicts a write without converting, resolves the skips and the
  defaults itself: its verdict equals the write only if the skip predicates and the default providers
  are deterministic (documented, C6);
- `describe` is memoized per class within one walk (a describer of the default engine reads a mutable
  engine, so no global cache), and `ConfigKeyDescriber.of(engine)` is called once per walk;
- a cycle in the object graph is not followed (set of the ancestors of the current value), which the
  converters do not produce but a model object passed to `validate` may contain; an instance shared by
  several keys is checked and reported at each of them (contract constraints-api E11).

**Fast path and caches (FR-016)**:

- `mayReachConstraint(Class)`: true if a non-static field of the class or of its superclasses carries
  a constraint annotation, or has an open declared type, or a declared type (type arguments and
  component types included) whose class answers true. Open: `Object`, an interface or an abstract
  class other than the known containers (`Collection`, `List`, `Set`, `Map`, `Iterable` and their JDK
  implementations, whose type arguments are followed), a type variable, a wildcard. Closed leaves,
  never descended: the scalar classes and the standard classes of the default engine
  (`isScalarClass`, `isStandardProviderClass` of spec 003), enums, every other class of a named JDK
  module (`File`, `URL`, `Optional`, `Duration`...), and `UnmodifiableConfig` (its values are raw
  configuration values, not models). The closure is computed once per class with an explicit visited
  set (not by recursive `ClassValue.get`, which would recurse on a cycle) and stored in a
  `ClassValue<Boolean>`.
- The root of a walk is the runtime class of the value on write (a collection, a map or an array root
  is followed into its elements) and, on read, the raw class of the target type (a `ParameterizedType`
  is followed into its type arguments). When the root cannot reach a constraint, neither the
  declarations nor the walk run.
- The declaration check of a root type (R13) is cached per class in a `ClassValue<Boolean>` "graph
  checked": it reads every non-static field of every class of the closure, whatever the describer,
  so it does not depend on the engine.
- The `FieldConstraints` of the fields are cached in a `ClassValue<Map<Field, FieldConstraints>>` keyed
  by the declaring class, so that the cache never keeps a class loader alive (mods and plugins
  reloaded).

**Rationale**: the key description is the only source that knows which members are keys, under which
key and in which direction they are skipped, for the three engines; a second walk would diverge.
Checking the Java value after conversion (on read) is the only place where the default value is
resolved and where the value has its final type. The paths use the written key: the alternate names
of an engine are accepted on read, but the walk sees the Java object, not the file; the written key is
the one that the schema exports.

The describer of a deserializer alone (`ConfigKeyDescriber.of(ObjectDeserializer)`) reads the shape of
a type from its class (spec 003, K7): a type handled by a deserializer registered by the developer
(`Duration` with an adapter) is then described as a section. Without the descent rule above, the walk
would read the private fields of `Duration`, `Optional` or `AtomicInteger` and fail with
`InaccessibleObjectException` on every read of a model that has one constraint; with it, such a type
is a closed leaf (JDK module) or a class that reaches no constraint. A class of the developer built by
an adapter or a deserializer of the developer and carrying constraint annotations on its own fields is
still walked and checked, and its violations are not located (R21, contract E7).

**Alternatives considered**: check inside the loops of `SerializerContext` and `DeserializerContext`
with a path stack (upstream files modified in several places, R12); the write does use the single hook
of `SerializerContext` that the evaluation needs (R20), and locates its violations with this walk; check the raw values of the configuration before conversion (no default values, no
final type, sizes of a `Config` against a `Map`).

## R12. Calls in the default engine

**Decision**: package-private `ConstraintCheck`, called at the public entry points of the default
engine. Each conversion call is routed through `ConstraintCheck.write` or `ConstraintCheck.read`
(`ConstraintCheck.read(this, type, source, () -> conversion)`, the conversion expression unchanged inside
the lambda), so that the check runs before and after the conversion and sees an error thrown during it
(R8b, R20):

| File (upstream) | Entry point | Change |
|---|---|---|
| `ObjectSerializer` | `serialize(Object, Supplier)` | `return ctx.serializeValue(value)` routed as `return ConstraintCheck.write(this, value, null, () -> ctx.serializeValue(value))` (R20) |
| `ObjectSerializer` | `serializeFields(Object, Config)` (the other `serializeFields` delegates to it) | `ctx.serializeFields(source, destination)` routed as `ConstraintCheck.write(this, source, destination, () -> ctx.serializeFields(source, destination))` (R20) |
| `ObjectDeserializer` | `deserializeFields(UnmodifiableConfig, Object)` (the `Supplier` variant reaches it: `super.deserializeFields(source, supplier)` calls `deserializeFields(source, dest)`, dispatched to this override) | `super.deserializeFields(source, destination)` routed as `ConstraintCheck.readInto(this, destination, source, () -> super.deserializeFields(source, destination))` (a name of its own: a `read` overload with an `Object` destination and an `UnmodifiableConfig` source is ambiguous at `deserializeToRecord`), so that an error thrown during the conversion passes through it (R8b) |
| `ObjectDeserializer` | `deserializeToCollection`, `deserializeToMap` | `return super.deserializeTo...(...)` routed as `ConstraintCheck.read(this, type, configValue, () -> super.deserializeTo...(...))`, the type built with `TypeConstraint.ManuallyParameterized` as the super method does |
| `ObjectDeserializer` | `deserializeToRecord`, `deserialize` | `return` routed through `ConstraintCheck.read` |

`write` checks the declarations of the class of the source, opens a write frame, runs the conversion,
whose field hook checks the constraints (R20), and raises `SerdeConstraintException` after restoring
the destination; `beforeRead` checks the
declarations of the target type (R13) and, for a destination, takes its snapshot (R8b); `afterRead`
validates the result against the source (R8) and restores the destination on a constraint error. The nested conversions go
through the contexts, never through these entry points: each conversion is walked once.
`SerdeContext.serialize` and `deserialize` (spec 001) call these entry points: the typed access of a
configuration is checked too.

**Rationale**: constitution I: one added statement, or one routed `return`, per entry point is the
smallest change that gives the behavior; the walk itself lives in new files. A check spread inside the contexts would modify the
loops of two upstream files and would need a path stack there.

**Alternatives considered**: a wrapper engine around `ObjectSerializer` (the default engine of a
`SerdeContext` is the `ObjectSerializer` itself, every user would have to change their code); a
builder option to enable the check (the annotations are new: no existing model changes behavior, and
a constraint that is silently not checked is a trap).

## R13. Inconsistent declarations

**Decision**: `ConstraintReader` (package-private) builds the `FieldConstraints` of a field and refuses,
with a `SerdeException` whose message names the declaring class, the field, the annotation(s) and the
reason:

- an annotation on a type it does not apply to (R2);
- `@SerdeMin` and `@SerdeDecimalMin` together, or `@SerdeMax` and `@SerdeDecimalMax` together;
- a decimal bound NaN or infinite;
- a minimum above the maximum, or equal with one end exclusive;
- an interval that no value of the declared type can satisfy: the interval intersected with the
  capacity of the type (`byte`: -128 to 127; `float` and `double`: their finite range plus the
  infinities that the bounds accept (R3: positive infinity satisfies every minimum and violates every
  maximum, negative infinity the reverse), so `@SerdeDecimalMin(1e100)` on a `float` is accepted, positive
  infinity being its only value; no limit for `BigInteger` and `BigDecimal`) is empty, or, for an integer type, contains no integer
  (`@SerdeMin(300)` on a `byte`; `@SerdeDecimalMin(0.5) @SerdeDecimalMax(0.9)` on an `int`). A bound
  wider than the type stays accepted when the intersection is not empty;
- `@SerdeLength` or `@SerdeSize` with `min < 0`, `max < 0` or `max < min`;
- a pattern that is invalid or outside the subset (construct and position, R5);
- `@SerdeAllowedValues` empty, with a repeated value, or with a value refused by the `@SerdeLength` or
  `@SerdePattern` of the same field.

When: the first time a field's constraints are read: by `SerdeConstraints.of`, by
`ConstraintValidator.checkDeclarations` (all the fields of the sections reachable from a type, through
the describer, declared types of lists, arrays and map values included), by the walk, and by the
default engine before converting (R12: `checkDeclarations` of the target type on read, of the class of
the source on write). A class reachable only through an open declared type (`Object`, an interface, an
abstract class) cannot be found from the declarations. On read, its declarations are read either when
the walk meets its instance after the conversion (an instance that the engine did not convert, which the
walk checks itself, R21), or during the conversion, by the field hook, when code of the developer converts
it through the context (a `ValueDeserializer` that calls `deserializeFields` on a `BadShape`); in both
cases the read into an existing object restores the destination before the error, `ConstraintCheck.read`
finding the declaration error in the cause chain when `DeserializerContext` wrapped it (R8b, contract C7).
On write, its declarations are read when the field hook meets the field (R20), the destination being
restored before the error (FR-041). A refused field is not cached: every use fails the same way. A declaration bound
wider than the type (`@SerdeMax(1000)` on a `byte`) is accepted (spec, edge cases).

**Rationale**: NTConfig requires a failure at the first use of the model, before any file read
(NTConfig spec 002, US3-4): `checkDeclarations` gives it to NTConfig, and the default engine applies it
before touching the destination (spec, US3-1). A `SerdeException` is enough: the error is a programming
error, not a value error, and it is caught by the existing `catch`. Checking allowed values against the
other text constraints of the field catches the declarations that would refuse every value they
allow.

**Alternatives considered**: a dedicated exception type (nothing to carry beyond the message); a check
at class loading (no hook in the JVM); a cache of the refusals (an error must not depend on the order of
the calls).

## R14. Engines and order with spec 003

**Decision**:

- The implementation starts once spec 003 is merged into `dev`: `ConfigKeyDescriber`, `TypeKeys`,
  `KeyEntry`, `SerdeException.getConfigPath()`, the metadata layer (`SerdeMetadata`, `WritePlan`,
  `ReadPlan`) and the modules `serde-gson`, `serde-jackson`, `test-serde`. T001 checks it. If NTConfig
  needs the default engine part sooner, phases 2 to 5 can be stacked on `feat/003-serde-engines`
  after its Phase 4 (key access) instead of `dev`; the engines phase still waits for its Phase 6.
- **Rule of spec 003 this spec relies on**: rule M3 of the metadata layer of spec 003 (contract
  `metadata-layer-api.md`) evaluates the read assertions in post-order, a nested section before the
  field that holds it, like the default engine, and its tasks test a model where both fail. The
  parent-plus-child case of the shared suite (T033) checks it again with Gson and Jackson, in a normal
  read as in an evaluation. T001 checks that the rule is in the merged spec 003.
- The Gson and Jackson engines check the constraints through the metadata layer of spec 003, with one
  call changed in each module (`planWrite(source, destination)` in `serializeFields`, R8): `SerdeMetadata.planWrite` checks the declarations and validates the source
  with the resolver `WritePlan.replacement` (after its defaults, before its assertions, M10); `ReadPlan.complete` validates the
  result after its defaults and assertions; `SerdeMetadata.planRead` and `planReadInto` check the
  declarations of the target first. The files changed, `SerdeMetadata`, `WritePlan`, `ReadPlan` and the
  `serializeFields` of `GsonSerdeEngine` and `JacksonSerdeEngine`, are fork files of spec 003; no
  upstream line.
- A shared suite `AbstractConstraintEquivalenceTest` in `test-serde`, run by `serde-gson` and
  `serde-jackson`; each case runs the default engine too and compares both with its expected
  violations, like the equivalence suites of spec 003.

**Rationale**: the engines already follow the protocol of the metadata layer (contract metadata-layer
§ 4 of spec 003) to apply `@SerdeDefault` and `@SerdeAssert`; the constraints are checked at the same
points, after the same defaults, so the three engines give the same violations with no engine-specific
code (FR-050). The dependency on spec 003 is real: without the key description, night-config cannot
know the keys a Gson instance writes.

**Alternatives considered**: a describer of the default engine written again in this spec (duplicate of
spec 003); a check inside each engine module (three implementations of the same rules).

## R15. Records, Kotlin, inheritance and the other serde annotations

**Decision**:

- **Records**: checked in both directions (constraints of the components). The default engine applies
  neither `@SerdeDefault` nor `@SerdeAssert` when it reads a record (gap E3 of spec 003); the
  constraints have no such limit: they need no instance nor supplier, and the walk reads the
  component on the record built.
- **Kotlin**: `@Target({FIELD, RECORD_COMPONENT})` and no `PARAMETER`, `METHOD` nor `TYPE_USE`. On a
  Kotlin property (constructor or body) without use-site target, Kotlin applies an annotation to the
  first applicable target among parameter, property and field; a Java annotation cannot target a
  Kotlin property, and these annotations do not target parameters: they land on the backing field,
  which the serde reads. `@field:` stays allowed. A `@JvmRecord data class` gives record components, whose
  annotations Kotlin may put on the field only; the constraints are read from the field (R10). Unsigned
  types (`UInt`, `ULong`) are value classes backed by `int` and `long`: a bound compares the signed
  value, so they are documented as unsupported.
  The build of the fork has no Kotlin; the behavior is documented in the README, and NTConfig, whose
  API is in Kotlin, tests it.
- **Inheritance**: the fields of the superclasses are keys of the description (spec 003); their
  constraints apply.
- **`@SerdeSkip` and its variants**: through `KeyEntry.writeSkip` and `readSkip` (R8).
- **`@SerdeDefault`**: value checked after its resolution (R8).
- **`@SerdeAssert`**: unchanged, evaluated during the conversion (spec, edge cases); its failures can all
  be collected through the evaluator (R19).
- **`@SerdeConfig`**: no new member (out of scope). Grouping the constraints there would need six
  array members of six annotation types; the standalone annotations are enough.
- **`@SerdeKey` and the naming strategy**: give `KeyEntry.key`, hence the path.

**Rationale**: the annotations follow the existing `@SerdeAssert` (target `FIELD`) and add the record
components, which the readers of a record use. Kotlin's defaulting rule (and its 2.2 variant
`param-property`, which also falls back to the field) puts them where the serde reads them, without
asking anything of the developer.

## R16. Deprecated `@Spec*` annotations and upstream

**Decision**: the `@Spec*` annotations, `ObjectConverter`, `ObjectBinder` and `AnnotationUtils` are not
changed (upstream files, deprecated path). The README gives the replacement table:

| Deprecated | Replacement in the serde |
|---|---|
| `@SpecIntInRange(min, max)`, `@SpecLongInRange` | `@SerdeMin(min)` and `@SerdeMax(max)` |
| `@SpecDoubleInRange`, `@SpecFloatInRange` | `@SerdeDecimalMin` and `@SerdeDecimalMax` |
| `@SpecStringInArray(value)` | `@SerdeAllowedValues(value)` (no `ignoreCase`) |
| `@SpecStringInRange(min, max)` | none (lexicographic order, not exportable) |
| `@SpecEnum` | an enum field |
| `@SpecNotNull` | `@SerdeAssert(NOT_NULL)` |
| `@SpecClassInArray`, `@SpecValidator` | none (`@SerdeAssert(CUSTOM)`, not exportable) |

Upstream: the annotations, `FieldConstraints` and `PortablePattern` depend on nothing specific to the
fork; the walk depends on the key description of spec 003, which is fork-specific. The registry
`UPSTREAM-SYNC.md` lists the upstream commits ported into the fork; it is not concerned. Proposing the
feature upstream is out of scope (spec); FR-062 keeps the annotations upstreamable.

**Rationale**: mapping the `@Spec*` annotations onto the new checks would change a deprecated path that
NTConfig does not use and that comes from upstream (constitution I); the table is enough for a
developer who migrates.

## R17. Impact on the API of `core` (japicmp)

**Decision**: additions only: 8 annotations, `SerdeConstraints`, `FieldConstraints` (and its nested
types), `ConstraintValidator`, `ConstraintViolation`, `SerdeConstraintException`, and for R19
`SerdeEvaluator`, `ModelEvaluation`, `AssertionFailure`, `FieldViolation`, `SerdeEvaluationException`.
The upstream files
`ObjectSerializer` and `ObjectDeserializer` receive the calls of R12 (`AbstractObjectDeserializer` is
not touched), `SerializerContext` and `DeserializerContext` the routed condition of R19 (and `SerializerContext` the
kept cause of a write provider), `AnnotationProcessor` the
kept cause of R19, no
signature change. The metadata layer of spec 003 (fork files) receives calls, no
signature change. japicmp stays green without new exclusion.

## R18. Branches and stacked pull requests

**Decision**: one branch and one pull request per phase of [tasks.md](tasks.md), stacked with
`gh stack` from `dev`:

```text
gh stack init --base dev feature/004-portable-patterns   # Phases 1 (no file change) and 2
gh stack add feature/004-constraint-declarations         # Phase 3
gh stack add feature/004-default-engine-check            # Phase 4 (User Story 1)
gh stack add feature/004-constraint-validator            # Phase 5 (User Story 2, up-front check of US3)
gh stack add feature/004-engine-constraints              # Phase 6 (User Story 4)
gh stack add feature/004-constraints-docs                # Phase 7
```

`gh stack submit` creates the pull requests; pushing is a decision of the user, not a task. Each branch
builds and passes its tests on its own (`./gradlew build`).

**Merge order**: Phase 2 (package-private only) can be merged alone. Phases 3 and 4 are merged into
`dev` together (`gh stack merge` up to `feature/004-default-engine-check`): merged alone, Phase 3 would
put in `dev`, and in any release cut from it, annotations that the engine does not check yet, which
a developer would trust. Phases 5, 6 and 7 can then be merged one by one; until Phase 6 is merged, the
README section (Phase 7) is not, so the documentation never promises the checks of Gson and Jackson
before they exist. No release is cut between the merge of Phase 4 and the merge of Phase 6: in that
window the Gson and Jackson engines already in `dev` ignore the constraint annotations without an
error, the trap that User Story 4 names; release-please PRs stay unmerged until Phase 6 is in `dev`.

**Rationale**: small pull requests that a reviewer reads in one sitting; the dependency order of the
phases is the stack order.

## R19. Evaluation of the assertions: collecting mode of the engines (user)

**Decision**: signatures and rules E1 to E11 in [contracts/constraints-api.md](contracts/constraints-api.md) § 10.

- **Public API**: `SerdeConstraints.evaluator(SerdeContext)` gives an `Optional<SerdeEvaluator>`, empty
  without key description. `evaluateRead(source, type)` and `evaluateWrite(value)` return a
  `ModelEvaluation` (the object read, the `AssertionFailure`s, the `ConstraintViolation`s, `all()` in the
  order of the direction). Another error stops the evaluation with a `SerdeEvaluationException` that
  carries the cause and the partial evaluation.
- **Collecting mode, per call**: the evaluator runs the real conversion of the engines of the context in
  an `EvaluationScope` (`ThreadLocal`, a stack, closed in `finally`, suspended while it runs the checks,
  E1). Not a builder option: a conversion that does not raise must return its failures somewhere, which
  only the evaluator does, and an engine instance that stopped raising would accept invalid values in
  every other use (typed access included).
- **Change of the two contexts** (and the kept cause of the write provider, below): the condition of `if (!assertField(field, source, value))` becomes
  `if (!ConstraintCheck.checkField(field, source, value, this::assertField))` in `SerializerContext`
  and `DeserializerContext`, both in Phase 4 (they also check the constraints of a write and of a read,
  R20, R21), one line each, the `throw` line unchanged. A method reference, not a lambda:
  `value` is reassigned before the test in `SerializerContext` (the default value), so a lambda that
  captures it does not compile (checked by the review against the real sources). The functional
  interface is `ConstraintCheck.AssertionTest` (`boolean test(Field, Object, Object)`).
- **Change of `AnnotationProcessor`**: `supplierFromMethod` and `predicateFromMethod` raise
  `new SerdeException(String.format("Could not invoke the %s `%s`", label, e))` without the cause, so
  the exception of a static `CUSTOM` check (or of a static default provider) is lost. The fix passes `e`
  as the cause at these two places (two tokens, an upstream bug, decided by the integrator of this spec).
  Without it, FR-036 cannot hold for static checks.
- **Conditions evaluated once** (E5): inside a scope, the scope does not call the combined test of the
  engine; it resolves each annotation (to raise the resolution errors as a normal conversion does), then
  resolves and tests each condition alone, once, through `AnnotationProcessor.resolveAssertPredicate` on
  a one-condition view of the annotation (an implementation of the `SerdeAssert` interface that returns
  this condition and, for `CUSTOM` only, the `customClass` and `customCheck` of the annotation). One
  `AssertionFailure` per failed condition: `@SerdeAssert({NOT_NULL, CUSTOM})` says which condition
  failed, and a throwing `CUSTOM` next to a failing `NOT_EMPTY` gives two failures.
- **Only the check's own exceptions are failures** (E6): a check not found, a bad signature or a parameter
  without `CUSTOM` is a resolution error, which raises (E10). For a method check, only an
  `InvocationTargetException` means that the check ran and threw; an `IllegalArgumentException`, an
  `IllegalAccessException` or a `NullPointerException` from `Method.invoke` (a null value unboxed into a
  primitive parameter) means that it was not called, which raises too. A `CUSTOM` condition with a
  primitive parameter is skipped for a null value: the normal path stops at the first false condition
  (`combineAnd`) and never calls it after a failed `NOT_NULL`, and testing it would turn "not called" into
  a false failure (probe of the review: `@SerdeAssert({NOT_NULL, CUSTOM})` on an `int` whose default is
  null).
- **Paths** (E7): the metadata layer knows them. For the default engine, the locating walk of R21 (Phase
  4), with the reachability of the evaluation (constraints or assertions, `mayReachCheck`) and not subject
  to the fast path: a model with assertions only, or a nested section with assertions only, gets its real
  paths; the rules of what is followed, of the k-th test and of what is not located are those of contract
  E7.
  The path of a failure is chosen by counting the tests of an (instance, field), not its failures: with
  one failure per condition, a field can fail twice at one path (`NOT_EMPTY` and `CUSTOM`), and a
  stateful check can pass at one path and fail at another; the review measured both (a shared instance at
  a superclass field, two fields, a list and a map value).
- **Constraints, once** (E4): produced during the conversion and recorded in the scope by the outermost
  entry of the scope frame only; the evaluator walks for constraints itself only when the conversion did
  not. A nested entry (an adapter that calls `ObjectDeserializer.deserialize`) would otherwise record
  violations with paths relative to its own root, mark the scope and switch off the fallback walk, and
  skip the restore of its own destination; it behaves as outside a scope instead. No new upstream line:
  the count lives in `ConstraintCheck` and in the metadata layer.
- **Shared instances** (E11): the constraint walk (R11) uses a set of ancestors rather than an identity
  set of the objects already walked, so an instance written at two keys is reported at both, like its
  assertion failures. The validator (`validate`) follows the same rule.
- **Order** (E8): measured on the default engine: on read the assertions are post-order (a nested section
  is converted, and its fields asserted, before the field that holds it), on write pre-order; the
  constraint walk is pre-order in both directions. The metadata layer of spec 003 evaluates the read
  assertions in post-order, by its rule M3 (R14).
- **Other errors** (E10): wrapped in `SerdeEvaluationException` with the partial evaluation, so that what
  was collected is not lost; an inconsistent declaration found after the read (through an open type)
  too. A stopped read holds the assertion failures and the constraint violations recorded by the field
  hooks before the error, all not located (no result to walk; the record components and the instances
  the engine did not convert are not checked); a stopped write holds the constraint violations and the assertion failures collected before the error
  (with the default engine, those of the fields converted before it, R20).
  After a serialization of the exception, the transient partial evaluation is empty. A failed `NOT_NULL` whose null value cannot be assigned to a primitive stops
  the evaluation at the assignment, with its failure in the partial evaluation: the contexts are not
  changed beyond one line to skip the assignment. The raw `NullPointerException` of a null read into an
  `int` (`ObjectDeserializerBuilder`) is a known gap of the default engine, reported as a cause.
- **Records** (E9): as in a normal read, the components of a record are not asserted on read.
- **Cost**: outside an evaluation, one `ThreadLocal` read per converted field (FR-015 unchanged in
  results). The walk of a shared instance costs one visit per path, linear in the size of the written
  tree, as the write of the engine (E11).
- **`AnnotationProcessor`**: the kept cause also applies to `supplierFromMethod`, so the error of a static
  `@SerdeDefault` provider that throws now carries its exception as its cause too (visible outside an
  evaluation; FR-015, FR-036, FR-061). On write, `SerializerContext` catches the exception of a provider
  and raises `new SerdeException("Error in default value provider for field " + field)` without it (its
  read counterpart in `DeserializerContext` passes `e`): the same fix adds `e` there, one more changed line
  in `SerializerContext` (two in all with the routed assertion test).
- **Separate record**: an `AssertionFailure` is not a `ConstraintViolation`: its value may be `null`, it
  carries a cause and a condition of a `@SerdeAssert`, and an assertion has no schema; adding it to the
  sealed `FieldConstraints.Constraint` would make the exporters of NTConfig handle a kind without schema.
  Both implement `FieldViolation`, so a report takes them in one list.

**Rationale**: the user chose the exact semantics of the engine (the `CUSTOM` checks see the fields that
the engine has assigned, as in a normal read). The scope keeps the change of the two contexts to one
line each and the engine instances unchanged for every other caller.

**Alternatives considered**: a reading by the evaluator from the raw configuration (no upstream change,
but `CUSTOM` checks see another object; not chosen by the user); an evaluator on an object only (no read
verdict when an assertion fails; not chosen by the user); a public builder option (failures with nowhere
to go); a context parameter instead of a `ThreadLocal` (new constructors in both contexts); suppressed
exceptions for the partial results (a failure is a record, not an exception); skipping the assignment of
an unassignable failed value (a second change in `DeserializerContext`).

## R20. Write check of the default engine at the field hook

**Decision**: the default engine checks the constraints of a write during the conversion, at the hook
that the evaluation already needs in `SerializerContext` (R19):
`if (!ConstraintCheck.checkField(field, source, value, this::assertField))`.

- **What the hook sees**: `SerializerContext.serializeFields` reads the field, decides the skip
  (`skipField`, line 89), resolves the default (lines 101 to 106), tests the assertions (line 111), then
  writes (line 121). The hook replaces the test of line 111, so it sees exactly the value that is
  written, for exactly the fields that are written: the skip decision and the default value are those of
  the conversion. A skip predicate or a default provider is called once, by the engine, and needs no
  determinism (review of PR 57, threads 5090034447 and 5090034495).
- **What the hook does**, outside an evaluation: in the write frame opened by `ConstraintCheck.write` (a
  per-thread stack shared with the evaluation scope, so that a nested public entry has its own frame,
  E4), it records the violations of `SerdeConstraints.of(field).violatedBy(value)`, then runs the
  assertion test. If the assertion fails while the frame holds violations, the hook raises
  `SerdeConstraintException` with them (the constraints of the fields converted before, and of this
  field, come first, as before); otherwise it returns the result of the test, unchanged. Inside an
  evaluation it records both (R19).
- **Nothing left written**: `ConstraintCheck.write` takes a shallow snapshot of the destination before the
  conversion (its entries, and its comments for a `CommentedConfig`; the nested configurations are
  replaced by the engine, not modified), and on a constraint error it clears the destination and puts
  the snapshot back before raising. The error may come wrapped: when the hook raises
  `SerdeConstraintException` for a field of a nested section, the `SerializerContext` of the enclosing
  section catches it and raises `new SerdeException("Error during serialization of field ...", ex)`
  (lines 118 to 126). So the frame keeps the `SerdeConstraintException` it raised, and `write` catches any
  exception, looks for that instance in its cause chain, and when it finds it restores the destination
  and raises that `SerdeConstraintException` itself, not the wrapper. An exception without it keeps its
  current behavior. `serializeFields(source, destination)` into an existing
  configuration thus leaves it as it was; `serialize` and `serializeFields(source, supplier)` return
  nothing on an error. A conversion error that is not a constraint keeps its current behavior. The
  snapshot is taken only when the root may reach a constraint (fast path).
- **Paths**: the violations are located like the assertion failures (E7: the k-th test of an (instance,
  field) at the k-th path of the walk on the source), by the locating walk of R21, which prunes the
  fields the hook never tested; a violation the walk cannot reach is not located (R21). The hook also records, when the value differs from
  the field value (a default was applied), the edge from the default value to its (instance, field), so
  that the walk descends into the value written; a section given by a `@SerdeDefault` provider is
  located.
- **Order on write**: field by field in the order of the conversion (pre-order); for one field, its
  constraints before its assertions. Without a failed assertion, every violation of the written value is
  raised at the end; at the first failed assertion, the write stops and raises the violations found
  before it if there are any, else the assertion error, as today. The metadata layer follows the same
  rule in `planWrite` (M10).
- **Upstream cost**: unchanged in count. The hook line of `SerializerContext` was already planned
  (R19); in `ObjectSerializer`, the two statements added at the entry points become two routed calls.
- **What stays before the conversion**: `checkDeclarations` and the fast path. The walk before the
  conversion is gone from the write of the default engine; `ConstraintValidator.validate` keeps it.

**Rationale**: the value checked must be the value written. With the hook, it is by construction,
without carrying decisions between two passes and without a new upstream line. The guarantee "nothing
written on a violation" becomes "nothing left written": the destination is restored before the error.

**Alternatives considered**: a determinism requirement on the code of the developer (rejected by the
review of PR 57: a requirement that the engine cannot check); carrying the decisions of the walk into the
conversion (new lines in `SerializerContext` and `ObjectSerializer`); converting into a scratch
configuration and copying it into the destination (a copy of every entry on every write, and the
comments of nested sections to copy too).

## R21. Checks at the field hooks of the default engine, a walk that only locates

**Decision**: with the default engine, the constraints are checked where the engine converts each
field, in both directions, and the walk of R11 only gives the paths:

- **Hooks**: `ConstraintCheck.checkField(field, instance, value, this::assertField)` replaces the
  assertion test of `SerializerContext` (line 111) and of `DeserializerContext` (line 103), both in Phase
  4 (the line of `DeserializerContext` was planned for Phase 5; the count of upstream lines does not
  change). In a frame opened by an entry point (`ConstraintCheck.write`, `ConstraintCheck.read`), the
  hook records the test of the (instance, field) (the counter of E7) and checks the value against
  `SerdeConstraints.of(field)`, in the order of the direction: on write, the constraints first, then the
  assertion test (R20); on read, the assertion test first, and the constraints only if it passes, so that
  a failed assertion is always the first error on read (C5), even when a constraint check would raise
  (a pattern that exhausts the stack, contract pattern-subset § 4). `AssertionTest`
  (`boolean test(Field, Object, Object)`) is a nested interface of `ConstraintCheck`.
- **What is checked**: exactly the fields the engine converts, with the value it writes or assigns: a
  field it skips (on write, or on read with `@SerdeSkipDeserializingIf(IS_MISSING)` or a skip predicate
  that holds) is never tested, so never checked (contract C3); a skip predicate and a default provider
  are called once, by the engine. The walk checks two things itself: the components of a record, which
  are not converted through the field hook (`ConfigToPojoDeserializer` builds the record with its
  constructor), and the described entries of an instance that the engine did not convert, recognized
  by having no field tested by the hook (a `Limits` built by a `ValueDeserializer` of the developer, the
  `BadShape` of an open type): the walk reads its declarations (R13) and checks its entries, as before
  R21, and follows them. This self-check runs on read only: on write, a section written by code of the
  developer sits behind the `Value(ADAPTER)` of the describer, so the walk does not reach it, and an
  instance of the engine whose fields are all skipped is not checked (no skip predicate called twice,
  R20). On read, an instance of the engine whose every field it skipped looks the same and is checked too
  (documented limit, contract C3 and E7; a skipped field in an instance with at least one tested field
  stays unfollowed).
- **Locating walk**: after the conversion (read) or at its end (write), the walk of R11 runs on the result
  or the source and maps each (instance, field) test to its path (the k-th test to the k-th path, E7). It
  follows only the fields that the hook tested, plus the record components: a field the engine skipped
  is not followed, so an instance shared by a skipped field and a written one gets only the path of the
  written one. On read, the absent-key rule of R8 is applied here (a conditional write skip whose key is
  absent from the source, without default for a missing key, is dropped).
- **Not located**: a violation whose instance the walk does not reach, or that the walk finds in or below
  an instance that the engine did not convert (whose keys in the file are unknown), is reported with an
  empty path,
  for a `ConstraintViolation` as for an `AssertionFailure`; its message names the field and its declaring
  class (`port of com.example.Backup (not located)`), and `getConfigPath()` of the exception is then the
  path of the first located violation, or empty if none is located. This covers a section converted by
  an adapter of the developer through the context (`TypeAdapter` that returns
  `ctx.serializeValue(value.getValue())` for a `Box<Backup>`: the describer answers `Value(ADAPTER)` for
  `Box`, so the walk stops there), on write as on read (on read the describer of a deserializer alone
  describes `Box` by its class, but no field of `Box` was tested by the hook: `Box` is an instance that the
  engine did not convert, so what the walk finds in or below it, the `Backup` included, is not located, and
  no key that is not in the file, such as `box.value.port`, is invented).
- **Order**: the located violations in the order of the walk (pre-order, keys depth first), then the not
  located ones in the order of the hook.
- **Metadata layer**: unchanged (its walk checks and locates at once, with the keys of its describer).

**Rationale**: the value checked is the value converted, in both directions, and a field the engine
skips is not checked, without evaluating its skip a second time. The walk does not invent a path: what
it cannot locate is reported without one. It misses nothing that it reaches: a field the engine converts
is checked at the hook, and a record component or an instance built by code of the developer is
checked by the walk. What neither reaches (a section converted inside an adapter on write, behind the
`Value(ADAPTER)` of the describer, with no field converted by the engine) is still checked at the hook
when the adapter converts it through the context.

**Alternatives considered**: evaluating the read skip predicates again in the walk (a second call, the
determinism that the review of PR 57 refused on write); the path of the nearest located ancestor (the
hook does not know when a nested conversion ends, which would need more upstream lines); not checking
what the walk cannot locate (a silent miss).

