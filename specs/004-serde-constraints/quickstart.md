# Quickstart: Declarative constraints on the fields of a model

**Spec**: [spec.md](spec.md) · **Contracts**: [contracts/](contracts/)

Validation guide of the feature, once implemented. Each section gives what to run and what to see;
the signatures are in [contracts/constraints-api.md](contracts/constraints-api.md) and
[contracts/constraint-annotations.md](contracts/constraint-annotations.md).

## 0. Prerequisites

- Spec 003 merged into `dev` (`ConfigKeyDescriber`, `SerdeMetadata`, `serde-gson`, `serde-jackson`).
- Any JDK that runs the Gradle wrapper; the modules compile with the toolchain 21.
- Node.js 20 or later only to regenerate the pattern corpus (§ 4).

## 1. Declare and check with the default engine (User Story 1)

Model: the example of [contracts/constraint-annotations.md](contracts/constraint-annotations.md) § 5,
with a nested section `limits` (`@SerdeMax(100) int players`) and a list `backups` of sections.

1. Read a TOML file where `port = 70000`, `limits.players = 101`, `backups[1].port = 0`, through
   `ObjectDeserializer.standard().deserializeFields(config, ServerConfig::new)`.
   Expected: `SerdeConstraintException`, message:

   ```text
   3 constraint violations:
     - port: must be at most 65535, found 70000
     - limits.players: must be at most 100, found 101
     - backups[1].port: must be at least 1, found 0
   ```

   `getViolations().get(2).path()` is `["backups", 1, "port"]`.
2. Fix the file and read it again. Expected: the object, with the same values as before this feature.
3. Set `ratio = 0` in the object and write it with `ObjectSerializer.standard().serializeFields(...)`.
   Expected: `ratio: must be greater than 0, found 0.0`, and the destination configuration is empty.
4. Set `ratio` back to `0.5`, and add to the model a field with a length only,
   `@SerdeLength(max = 16) String title` (unlike `name`, it has no ASCII pattern). With every other value
   valid, `title = "😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀"` (16 emoji) is accepted and 17 emoji are refused
   (`title: must have at most 16 characters, found "😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀" (17 characters)`: a text is cut
   only after 100 code points).

Run: `./gradlew :core:test --tests '*DefaultEngineConstraintTest'`.

## 2. Read the constraints of a field (User Story 2)

```java
FieldConstraints port = SerdeConstraints.of(ServerConfig.class.getDeclaredField("port"));
port.minimum();   // Optional[Minimum[value=1, exclusive=false]]
port.maximum();   // Optional[Maximum[value=65535, exclusive=false]]
port.all();       // [Minimum[value=1, exclusive=false], Maximum[value=65535, exclusive=false]]
port.violatedBy(70000);  // [Maximum[value=65535, exclusive=false]]
```

With the key description of spec 003:

```java
ConfigKeyDescriber describer = ConfigKeyDescriber.of(ObjectSerializer.standard()).orElseThrow();
TypeKeys.Section section = (TypeKeys.Section) describer.describe(ServerConfig.class);
for (KeyEntry entry : section.entries()) {
    FieldConstraints constraints = SerdeConstraints.of(entry.field());
    // export entry.key() with constraints.all() into the schema
}
List<ConstraintViolation> violations =
        SerdeConstraints.validator(describer).validate(new ServerConfig());   // [] for valid defaults
```

Run: `./gradlew :core:test --tests '*FieldConstraintsTest' --tests '*ConstraintValidatorTest'`.

### 2b. Every failed assertion of a file (FR-035)

A model with `@SerdeAssert(NOT_NULL) String owner`, `@SerdeAssert(NOT_EMPTY) String motd`,
`@SerdeAssert(value = CUSTOM, customCheck = "isEven") int slots` and `@SerdeMax(65535) int port`, and a
file where `owner` is null, `motd = ""`, `slots = 3`, `port = 70000`:

```java
SerdeEvaluator evaluator = SerdeConstraints.evaluator(context).orElseThrow();
ModelEvaluation read = evaluator.evaluateRead(config, Server.class);
read.assertionFailures();    // owner (NOT_NULL), motd (NOT_EMPTY), slots (CUSTOM): one per condition
read.constraintViolations(); // port: one ConstraintViolation
read.all();                  // the three assertion failures, then the constraint (order of a read)
read.result();               // the Server read, with the values of the file
```

`ObjectDeserializer.standard().deserializeFields(config, Server::new)` on the same file still raises a
`SerdeAssertException` for `owner`, as before. An `isEven` that throws gives a failure of `slots` whose
`cause()` is the exception.

If the read stops on another error (a text for `slots`), `evaluateRead` raises a
`SerdeEvaluationException` whose `getPartialEvaluation()` holds the failures found before it.

Run: `./gradlew :core:test --tests '*SerdeEvaluatorTest'`.

## 3. Inconsistent declarations (User Story 3)

A model with `@SerdeMin(10) @SerdeMax(1) int count`:
`SerdeConstraints.validator(describer).checkDeclarations(BadConfig.class)` raises
`SerdeException: Invalid constraint on field com.example.BadConfig.count: @SerdeMin(10) is above @SerdeMax(1)`;
a read into a `BadConfig` raises the same error and leaves the destination untouched.

`@SerdePattern("(?<=a)b")`: `Invalid constraint on field com.example.BadPattern.name: @SerdePattern("(?<=a)b"): lookbehind at position 0 is not in the
portable subset`.

Run: `./gradlew :core:test --tests '*ConstraintReaderTest'`.

## 4. Pattern subset and corpus

- `./gradlew :core:test --tests '*PortablePatternTest'`: every case of the committed corpus gives the
  ECMA-262 verdict; every refused construct is refused with its name.
- After a change of `scripts/pattern-corpus/input.tsv`: `node scripts/pattern-corpus/generate.mjs`,
  then review the diff of `core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-corpus.tsv`.

## 5. Gson and Jackson (User Story 4)

`./gradlew :serde-gson:check :serde-jackson:test --tests '*ConstraintEquivalenceTest'`: the shared
suite gives the same violations with each engine as with the default engine.

## 6. Whole verification

`./gradlew test-everything japicmp --continue`: every test green, no API break.
