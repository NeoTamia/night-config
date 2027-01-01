---

description: "Task list: Declarative constraints on the fields of a model"
---

# Tasks: Declarative constraints on the fields of a model

**Input**: documents of `specs/004-serde-constraints/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Tests**: mandatory. The constitution (principle V, non-negotiable) imposes a failing test before
each new behavior; FR-022 and SC-003 require a corpus of ECMA-262 verdicts, SC-005 a shared suite
run by the three engines.

**Organization**: two foundational phases (portable patterns, then declarations), then one phase per
user story in dependency order: US1 (checked by the default engine), US2 (reading and check without
conversion, with the up-front check of US3), US4 (Gson and Jackson), then the documentation. The rules
of US3 (inconsistent declarations) are foundational: they are part of the reading of a declaration
(Phase 3); its up-front check comes with the public check (Phase 5).

## Conventions (read before any task)

- **Prerequisite**: spec 003 is merged into `dev` (research R14). T001 checks it; if it fails, stop.
- **Branches and pull requests**: one branch and one pull request per phase, stacked with `gh stack`
  from `dev` (research R18). Phase 1 changes no file: its tasks run on the branch of Phase 2, which
  opens the stack. Each later phase starts with its `gh stack add` task. Never push nor submit: `gh
  stack submit` is a decision of the user, after the review. Merge order (R18): the pull requests of
  Phases 3 and 4 are merged together, so that `dev` never holds unchecked annotations, and no release is
  cut between the merges of Phase 4 and Phase 6.
- **JDK**: any JDK that runs the Gradle wrapper; the modules compile with the toolchain 21. Add
  `--console=plain` for readable logs.
- **Red / green**: "Expected red" gives a command that MUST fail with the stated symptom before the
  implementation; a compilation error due to a missing symbol counts as red. "Done when" gives the
  command that MUST succeed at the end of the task.
- **Do not modify** the existing tests (SC-006), those of spec 003 included.
- **Upstream files**: only the changes of T024 in `ObjectSerializer.java`, `ObjectDeserializer.java`
  (research R12), `SerializerContext.java` and `DeserializerContext.java` (the field hook, one line each,
  R20, R21), and of T031 in `SerializerContext.java` (the cause of a provider, one line) and
  `AnnotationProcessor.java` (the cause of an invoked method, two lines; research R19), without
  reformatting nor touching other lines (constitution I). Do not modify
  `AbstractObjectDeserializer.java`, the `conversion/Spec*.java`
  annotations, `ObjectConverter`, `ObjectBinder` nor `ConfigSpec` (FR-060).
- **Style**: new files in 4 spaces, like the fork files of `core.serde` (`ConfigSerializer.java`,
  `SerdeContext.java`); lines of 100 characters at most; code, Javadoc and messages in English, without
  the character U+2014. `org.jetbrains.annotations.NotNull` / `Nullable` and Javadoc on every added
  public API; `final` on the classes that are not made to be extended.
- **Source sets**: a test class that does not compile blocks all the `--tests` of its module; the code
  tasks of one source set chain in the order of the numbers. `[P]` marks only documents, scripts or
  another module.
- **References**: "contract X § n" refers to `contracts/X.md`; "data-model `Entity.field`" refers to
  [data-model.md](data-model.md), canonical source of the constraints; "R n" refers to
  [research.md](research.md).
- **Commits**: conventional (`feat(core): ...`, `test(core): ...`, `docs: ...`), at the "Commit" point
  of each phase, never on a red state: at each commit point, `./gradlew build -x test` succeeds in
  addition to the "Done when" command.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: parallelisable (different files, other module or document, no dependency on a task not
  finished).
- **[USn]**: user story of `spec.md`.

---

## Phase 1: Setup

**Purpose**: check the prerequisite, take the baseline, open the stack. No file changes.

- [x] T001 Check that spec 003 is in `dev` (R14), at the root of the repository, on an up-to-date `dev`:
  **Done when**:
  `for f in ConfigKeyDescriber TypeKeys KeyEntry SerdeMetadata WritePlan ReadPlan; do test -f core/src/main/java/re/neotamia/nightconfig/core/serde/$f.java || echo "missing $f"; done; for m in serde-gson serde-jackson test-serde; do test -d $m || echo "missing $m"; done; grep -q getConfigPath core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeException.java || echo "missing getConfigPath"`
  prints nothing, and
  `grep -n 'post-order' specs/003-serde-engines/contracts/metadata-layer-api.md` finds the read rule of M3
  (R14). Otherwise stop: the implementation waits for spec 003 (or, with the agreement of the
  user, Phases 2 to 5 are stacked on `feat/003-serde-engines`, R14).
- [x] T002 Establish the baseline: `./gradlew test-everything japicmp --continue`.
  **Done when**: the command has run and its result is recorded: green, or the list of failing tests
  written in `build/baseline-failures.txt` (`./gradlew test-everything japicmp --continue 2>&1 | grep
  -E 'FAILED|BUILD' > build/baseline-failures.txt`). A failure here is not caused by this spec; later
  tasks compare against this list.
- [x] T003 Open the stack with the branch of Phase 2: `gh stack init --base dev feature/004-portable-patterns`.
  **Done when**: `gh stack view` lists `feature/004-portable-patterns` on top of `dev`.
  Early path (only with the agreement of the user, when T001 fails because spec 003 is not merged yet and
  its branch has finished its Phase 4, R14): `gh stack init --base feat/003-serde-engines
  feature/004-portable-patterns`. **Done when**: `gh stack view` lists `feature/004-portable-patterns` on top of
  `feat/003-serde-engines`, and the check of T001 restricted to `ConfigKeyDescriber`, `TypeKeys`,
  `KeyEntry` and `getConfigPath` prints nothing on that branch. Phase 6 then waits until the metadata layer
  and the two engine modules are on the base (rerun T001 in full).

---

## Phase 2: Foundational - Portable patterns (blocks Phase 3)

**Branch**: `feature/004-portable-patterns` · **Goal**: `PortablePattern` accepts the subset, refuses the
rest with the name and the position of the construct, and gives the ECMA-262 verdict (FR-020 to
FR-022, SC-003).

**Independent Test**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.PortablePatternTest'`.

- [x] T004 Create `scripts/pattern-corpus/input.tsv` and `core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-refused.tsv`
  (contract pattern-subset § 5): in `input.tsv`, at least a match and a non-match for each row P1 to P16
  of § 1; both sides of each row of § 2 (`.` and `\u0085`, `abc$` and `"abc\n"`, `\s` and `\u00A0`,
  `\u2003`, `\uFEFF`, `\v` and `\u000B` against `\n`); supplementary characters with `.`,
  a class, a negated class and `{2}`; `\d` against `\u0663`, `\w` and `\b` against `é`; `a\b`,
  `\b\u0301` and `x\B` against `a\u0301` and `x\u0301` (combining marks, P12); `[{}]` and `[a-b-c]`
  (P8, P9); anchoring (`^`,
  `$`, a match in the middle of the text). In `core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-refused.tsv`, one line or more per row of § 3 (including `^*a`, `a$+`, `\b+a`, `\B?a` and `\B{2}` for the quantified
  assertions), with the
  name and the 0-based position.
  **Done when**:
  `awk -F'\t' '!/^#/ && NF!=2' scripts/pattern-corpus/input.tsv | wc -l` and
  `awk -F'\t' '!/^#/ && NF!=3' core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-refused.tsv | wc -l` both print `0`, and
  `grep -vc '^#' scripts/pattern-corpus/input.tsv` prints at least `60`.
- [x] T005 Create `scripts/pattern-corpus/generate.mjs` (contract pattern-subset § 5; Node.js 20+, no
  dependency): reads `input.tsv`, decodes the escapes (`\t`, `\n`, `\r`, `\\`, `\uXXXX`), computes
  `new RegExp(pattern, 'u').test(text)`, writes
  `core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-corpus.tsv` with the same
  escapes; with `--check`, compares instead of writing and exits with `1` on a difference. An input
  pattern that is not valid ECMA-262 stops the script with its line number. Generate the corpus.
  **Done when**: `node scripts/pattern-corpus/generate.mjs --check` exits `0`.
  Depends on T004.
- [x] T006 Write `core/src/test/java/re/neotamia/nightconfig/core/serde/PortablePatternTest.java`
  (contract pattern-subset § 1 to § 5):
  - parameterised on `pattern-corpus.tsv` (read from the classpath, escapes decoded):
    `PortablePattern.compile(pattern).find(text)` equals the committed verdict (SC-003);
  - parameterised on `core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-refused.tsv`
    (read from the classpath):
    `compile` raises `PortablePattern.RefusedException` whose `construct()` and `position()` are those
    of the line;
  - the translation of each row of § 2 (`javaPattern()`, package-private) is the one of the table;
  - `compile` returns an equal object for the same source, and `find` is safe from several threads;
  - `^(?:a|b)*$` on a 100,000-character text, run on a thread created with a stack of 256 KiB
    (`new Thread(null, task, "small-stack", 256 * 1024)`, so the result does not depend on `-Xss`): `find`
    raises `SerdeException` (message with the pattern and the length), never `StackOverflowError`; `^[ab]*$` on 1,000,000 characters
    matches (contract pattern-subset § 4, constitution IV).
  **Expected red**: `./gradlew :core:compileTestJava` fails (`PortablePattern` absent).
  Depends on T005.
- [x] T007 Create `core/src/main/java/re/neotamia/nightconfig/core/serde/PortablePattern.java`
  (package-private, final; R5; data-model § 6): recursive descent parser of the subset (§ 1), refusals
  of § 3 as `RefusedException` (nested, extends `IllegalArgumentException`, `construct()`, `position()`
  in UTF-16 units), translation of § 2 into a `java.util.regex.Pattern` compiled once without flag,
  `find(CharSequence)` by `Matcher.find()`, which turns a `StackOverflowError` into a `SerdeException`
  (contract pattern-subset § 4), `source()`, `javaPattern()`.
  **Done when**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.PortablePatternTest'`.
  Depends on T006.

**Commit** (`feat(core): add the portable pattern subset of the serde constraints`, with the corpus
and the scripts): `./gradlew :core:check` succeeds.

---

## Phase 3: Foundational - Declarations (blocks all the user stories)

**Branch**: `feature/004-constraint-declarations` · **Goal**: the eight annotations, the described value
`FieldConstraints` and its reading through `SerdeConstraints.of`, with every consistency rule of R13
(US2-1 to US2-4, US3-1, US3-2, US3-3, US3-5).

**Independent Test**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.*Constraint*'`.

- [x] T008 Stack the branch: `gh stack add feature/004-constraint-declarations`.
  **Done when**: `gh stack view` lists it on top of `feature/004-portable-patterns`.
- [x] T009 Write `core/src/test/java/re/neotamia/nightconfig/core/serde/annotations/ConstraintAnnotationsTest.java`
  (contract constraint-annotations § 1 to § 4, data-model § 1): for each of the eight annotations,
  `@Retention(RUNTIME)`, `@Documented`, `@Target` equal to `{FIELD, RECORD_COMPONENT}`, not `@Repeatable`,
  the members and their defaults (`exclusive` false, `min` 0, `max` `Integer.MAX_VALUE`); on a record
  `record R(@SerdeMax(3) int a)`, the annotation is present on the component and on the private field
  (A6).
  **Expected red**: `./gradlew :core:compileTestJava` fails (annotations absent).
- [x] T010 Create in `core/src/main/java/re/neotamia/nightconfig/core/serde/annotations/` the files
  `SerdeMin.java`, `SerdeMax.java`, `SerdeDecimalMin.java`, `SerdeDecimalMax.java`, `SerdeLength.java`,
  `SerdeSize.java`, `SerdePattern.java`, `SerdeAllowedValues.java` (contract constraint-annotations;
  R1, R2, R6, R7, R15; data-model `SerdeMin.value`, `SerdeMax.value`, `SerdeDecimalMin.value`,
  `SerdeDecimalMin.exclusive`, `SerdeDecimalMax.value`, `SerdeLength.min`, `SerdeLength.max`,
  `SerdeSize.min`, `SerdeSize.max`, `SerdePattern.value`, `SerdeAllowedValues.value`): Javadoc with the applicable types, the comparison rule, null not reported, both
  directions, an example, and for `SerdePattern` a link to the subset; imports of
  `java.lang.annotation` only (A7).
  **Done when**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.annotations.ConstraintAnnotationsTest'`,
  and `grep -h '^import' core/src/main/java/re/neotamia/nightconfig/core/serde/annotations/Serde{Min,Max,DecimalMin,DecimalMax,Length,Size,Pattern,AllowedValues}.java | grep -v '^import java.lang.annotation'`
  prints nothing (FR-062).
  Depends on T009.
- [x] T011 Write `core/src/test/java/re/neotamia/nightconfig/core/serde/FieldConstraintsTest.java`
  (data-model `FieldConstraints.all`, `FieldConstraints.violatedBy`, § 2.1; R3, R4):
  - invariants of the canonical constructors (null value, `min < 0`, `max < min`, empty or repeated
    values) and unmodifiable copies; `new Minimum(new BigDecimal("1.0"), false)` equals
    `new Minimum(BigDecimal.ONE, false)` (trailing zeros stripped), and `new BigDecimal("1000")` keeps
    `toString()` `1000` (no `1E+3`);
  - `Minimum` and `Maximum`: inclusive and exclusive; `int`, `long` above 2^53
    (`9007199254740993L` against a bound `9007199254740992`), `BigInteger` above 2^63, `BigDecimal`
    `0.1` against `BigDecimal.valueOf(0.1)` (on the bound), `float` `0.1f`, `double` NaN refused, `+Inf`
    and `-Inf`;
  - `Length`: 16 emoji accepted by `max = 16`, 17 refused; an unpaired surrogate counts one;
    `StringBuilder` accepted;
  - `Size`: `List`, `Set`, `Map`, `int[]`, `String[]`, `UnmodifiableConfig` (`Config.inMemory()`);
  - `AllowedValues`: case sensitive;
  - `null` accepted by every constraint; a value of another type gives `IllegalArgumentException`;
  - `all()` order, `violatedBy` order, `isEmpty()`, `NONE`, `equals` by value.
  **Expected red**: `./gradlew :core:compileTestJava` fails (`FieldConstraints` absent).
  Depends on T010.
- [x] T012 Create `core/src/main/java/re/neotamia/nightconfig/core/serde/FieldConstraints.java` (public
  final; contract constraints-api § 2; data-model `FieldConstraints.minimum`, `FieldConstraints.maximum`,
  `FieldConstraints.length`, `FieldConstraints.size`, `FieldConstraints.pattern`,
  `FieldConstraints.allowedValues`, `FieldConstraints.all`, `Minimum.value`, `Maximum.value`,
  `Length.UNBOUNDED`, `Size.UNBOUNDED`, `Pattern.source`, `AllowedValues.values`): nested sealed `Constraint`, records
  `Minimum`, `Maximum`, `Length`, `Size`, `AllowedValues`, final class `Pattern` (package-private
  constructor from a `PortablePattern`), `NONE`, accessors, `all()`, `isEmpty()`, `violatedBy`. The
  numeric conversion of R3 is a private static method shared by `Minimum` and `Maximum`.
  **Done when**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.FieldConstraintsTest'`.
  Depends on T011.
- [x] T013 Write `core/src/test/java/re/neotamia/nightconfig/core/serde/ConstraintReaderTest.java`
  (contract constraints-api § 1 and § 7; data-model § 1; R13; US2-1 to US2-4, US3-1, US3-2, US3-3, US3-5):
  - reading: `@SerdeMin(1) @SerdeMax(65535)` gives `Minimum(1, false)`, `Maximum(65535, false)` and
    nothing else; `@SerdeDecimalMin(value = 0, exclusive = true) @SerdeDecimalMax(1)` gives
    `Minimum(0, true)`, `Maximum(1, false)`; no annotation gives `FieldConstraints.NONE`;
    `of(RecordComponent)` returns the same instance as `of(private field)` (it reads the field, so a
    Kotlin `@JvmRecord` with the annotation on the field only is covered); a field of a superclass; the same instance on a
    second call (cache);
  - one test per row of § 7, with the exact message (`Invalid constraint on field <Class>.<field>: ...`),
    including each family of R2 refused on a wrong type (`Object`, `Number`, `Optional<String>`, an enum,
    `char`, a type variable, `LocalDate`), the intervals outside the type (`@SerdeMin(300)` on a `byte`,
    `@SerdeDecimalMin(0.5) @SerdeDecimalMax(0.9)` on an `int`) while `@SerdeMax(1000)` on a `byte` and
    `@SerdeDecimalMin(1e100)` on a `float` (positive infinity) stay accepted, the pattern refusal with construct and position, an allowed
    value refused by `@SerdeLength` and by `@SerdePattern`;
  - `FieldConstraints.Pattern` of a `@SerdePattern` field: `source()` as written, `accepts` searches
    anywhere (`"b"` accepts `"abc"`, `"^b"` refuses it), equal for the same source;
  - a refused field fails again on a second call (no cached refusal);
  - first use of one class from 8 threads at once: equal answers.
  **Expected red**: `./gradlew :core:compileTestJava` fails (`SerdeConstraints` absent).
  Depends on T012.
- [x] T014 Create `core/src/main/java/re/neotamia/nightconfig/core/serde/ConstraintReader.java`
  (package-private; R13; data-model § 1 (applicable types, one bound per side), `FieldConstraints.NONE`
  and the cache of § 2, a `ClassValue<Map<Field, FieldConstraints>>`, R11) and
  `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeConstraints.java` (public final, private
  constructor; contract constraints-api § 1, the two `of` methods only; `validator` comes in T028).
  **Done when**:
  `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.ConstraintReaderTest' --tests 're.neotamia.nightconfig.core.serde.FieldConstraintsTest'`.
  Depends on T013.
- [x] T015 Check the phase: `./gradlew :core:check japicmp`.
  **Done when**: the command succeeds (Javadoc of the public API complete, no API break).

**Commit** (`feat(core): add the constraint annotations and their described value`).

---

## Phase 4: User Story 1 - Declare constraints and have them checked by the default engine (Priority: P1) 🎯 MVP

**Branch**: `feature/004-default-engine-check` · **Goal**: every conversion of the default engine checks
the constraints in both directions and raises one `SerdeConstraintException` with every violation
(FR-010 to FR-016).

**Independent Test**: `./gradlew :core:test` (the new tests and the whole existing suite, FR-015).

- [x] T016 [US1] Stack the branch: `gh stack add feature/004-default-engine-check`.
  **Done when**: `gh stack view` lists it on top of `feature/004-constraint-declarations`.
- [x] T017 [US1] Write `core/src/test/java/re/neotamia/nightconfig/core/serde/SerdeConstraintExceptionTest.java`
  (contract constraints-api § 4 to § 6; data-model `ConstraintViolation.path`, `ConstraintViolation.value`,
  `ConstraintViolation.message`, `SerdeConstraintException.violations`,
  `SerdeConstraintException.getConfigPath`):
  - `ConstraintViolation`: path copied, element neither `String` nor `Integer` refused, null value refused;
  - message of each row of the table of § 6 (inclusive and exclusive, every form of `Length` and `Size`,
    `entries` for a map), display path with an index and with a key that contains `.`, a text cut after
    100 code points;
  - `SerdeConstraintException`: empty list refused, order kept, `getConfigPath()` equal to the path of
    the first violation, message `1 constraint violation:` and `<n> constraint violations:` with one line
    per violation, `instanceof SerdeException`, no cause; serialized then deserialized, the message and
    the path are kept and `getViolations()` is empty (transient).
  **Expected red**: `./gradlew :core:compileTestJava` fails (`ConstraintViolation` absent).
- [x] T018 [US1] Create `core/src/main/java/re/neotamia/nightconfig/core/serde/ConstraintViolation.java`
  (public record; contract constraints-api § 4 and § 6: a package-private static factory that builds the
  message) and `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeConstraintException.java`
  (public final, extends `SerdeException` through its constructor with path; contract § 5).
  **Done when**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.SerdeConstraintExceptionTest'`.
  Depends on T017.
- [x] T019 [US1] Create the test models
  `core/src/test/java/re/neotamia/nightconfig/core/serde/constraints/ConstraintModels.java` (public
  classes in a separate package, used through the public API only): `ServerConfig` (example of contract
  constraint-annotations § 5, plus a nested section `Limits limits` with `@SerdeMax(100) int players`, a
  `List<Backup> backups` of sections with `@SerdeMin(1) @SerdeMax(65535) int port`, a
  `@SerdeSize(max = 3) Map<String, Integer> weights`, a `@SerdeSize(min = 1) String[] tags`); `Point`
  (record with constrained components); `WithDefault` (`@SerdeDefault` that gives a value refused by its
  `@SerdeMax`, phase `DESERIALIZING`, and an `IS_EMPTY` default in phase `SERIALIZING` that replaces an
  empty text refused by `@SerdeLength(min = 1)`); `WithSkip` (constrained fields with `@SerdeSkip`
  always, `@SerdeSkip` on read only, `@SerdeSkipSerializingIf(IS_EMPTY)`); `Derived extends Base`
  (constraint on a field of `Base`); `Plain` (no constraint); `Holder` (`Object value` that holds a
  `ServerConfig`); `BadRange` (`@SerdeMin(10) @SerdeMax(1)`); `WithDuration` (`@SerdeMin(1) int port`
  and a `Duration timeout` converted by a `TypeAdapter<Duration, String>` registered on the engines);
  `WithJdkFields` (fields `File`, `URL`, `Optional<String>`, `AtomicInteger`, `Config`, no constraint);
  for the declaration checks, one model per kind of inconsistent declaration of R13 (`BadRange`,
  `BadPattern`, `BadType`, `BadDecimal`, `BadLength`, `BadAllowed`, `BadInterval`),
  `ServerConfigWithBadNested` (an inconsistent field in a section reached through a `List`, a `Map`
  value and an array) and `HolderOfBad` (a field of an interface type `Shape`, filled on read by a
  `ValueDeserializer` registered for `Shape` that returns a `BadShape`, whose field is `BadRange`'s).
  **Done when**: `./gradlew :core:compileTestJava`.
- [x] T020 [US1] Write `core/src/test/java/re/neotamia/nightconfig/core/serde/DefaultEngineConstraintTest.java`
  (contract constraints-api § 8, C1 to C6; US1-1 to US1-11; US3-1; FR-012, FR-013, FR-015), with
  `Config.inMemory()` configurations:
  - read: one violation of each kind (US1-1 to US1-6), every violation at once at three depths with the
    paths `["port"]`, `["limits", "players"]`, `["backups", 1, "port"]` in this order (US1-7); the map
    (`["weights"]`) and the array (`["tags"]`); the default value refused (US1-9); the record `Point`
    (US1-10); null values not reported (US1-11); the field of `Base` (inheritance);
  - write: same object refused, destination left empty (US1-8); `serializeFields` into an existing
    `CommentedConfig` with entries and comments: after the error, the same entries, values and comments
    (R20); the `SERIALIZING` default checked in place of the empty text (R8); a default provider that
    returns `1` then `70000` on successive calls, under `@SerdeMax(100)`, is called once and its written
    value is the one checked; a custom skip predicate that answers "write" on its first call and "skip" after is
    evaluated once, the field is written and its written value is checked; one that answers "skip" first
    and "write" after is evaluated once, the field is not written and nothing is checked; a nested
    section whose field fails an assertion after a constraint violation of an earlier field (the
    `SerdeConstraintException` of the hook wrapped by the enclosing `SerializerContext`): the caller gets
    `SerdeConstraintException`, not the wrapper, and an existing destination keeps its entries (R20); a section given by a `@SerdeDefault` provider is located (R20);
  - skip (C3): the field skipped always is never reported in this direction; on write,
    `@SerdeSkipSerializingIf(IS_EMPTY) @SerdeSize(min = 1) List<String> tags = List.of()` is not
    reported (nothing written), while `tags = List.of("a")` under `@SerdeSize(min = 2)` is written and
    reported; on read, the `tags` key
    absent from the configuration is not reported (implied value), present with `[]` it is;
  - restore (C7, FR-017, R8b): a read into an existing `ServerConfig` with three violations leaves every
    field (`port`, `limits`, `backups`) at its value before the read; a read with a type error (not a
    constraint) keeps the current behavior;
  - order on write (C5, R20): a constraint violation in a field before a failed `@SerdeAssert(NOT_NULL)`
    raises `SerdeConstraintException` with the violations found before the assertion; a failed assertion
    before any violation raises `SerdeAssertException`; with no failed assertion, every violation;
  - every entry point of R12: `serialize`, both `serializeFields`, both `deserializeFields`,
    `deserializeToRecord`, `deserialize` with a `Class` and with a `ParameterizedType`
    (`List<Backup>`), `deserializeToCollection`, `deserializeToMap`, and the typed access of a
    configuration through `new SerdeContext(ObjectSerializer.standard(), ObjectDeserializer.standard())`;
  - not located (R21): a `Box<Backup>` field converted by a `TypeAdapter` whose serializer returns
    `ctx.serializeValue(value.getValue())` (and whose deserializer reads it back through the context), with
    `port = 0`: the write and the read raise `SerdeConstraintException` whose violation has an empty path
    and the message `port of <Backup class> (not located): must be at least 1, found 0`, `getConfigPath()`
    empty; with another violation at the located key `port`, the not located one comes last (R21); no `box.value.port`
    path is ever reported;
  - read skips (C3): in a section that also has a converted field, `@SerdeSkipDeserializingIf(IS_MISSING)
    @SerdeMin(1) int port = 0` with the key absent, and a field whose read skip predicate holds, are not
    reported; on write, a section whose fields are all skipped is not checked and its predicates are
    called once; the read limit of C3: a section whose fields are all skipped on read is checked by the
    walk and its `port = 0` is reported not located (pinned, contract E7); an instance shared by a field skipped on
    write and a written field gets one failure, at the path of the written field (R21);
  - `Holder` (open type), on write: the `ServerConfig` it holds is checked (C4); on read an `Object`
    field receives a `Config`, which holds no model;
  - `WithDuration`: read and write succeed with a valid `port` (no `InaccessibleObjectException` from
    the fields of `Duration`), and `port = 0` gives one violation;
  - every model of an inconsistent declaration (`BadRange`, `BadPattern`, `BadType`, `BadDecimal`,
    `BadLength`, `BadAllowed`, `BadInterval`): read into an existing object raises the error of R13 and
    leaves all its fields at their initial values (US3-1, SC-004);
  - declaration error during the conversion (R8b): a `ValueDeserializer` for `Shape` that calls
    `ctx.deserializeFields` on a `BadShape`, read into an existing destination whose earlier fields the
    read assigned: the error of R13 is raised unwrapped and every field of the destination is as before;
  - `HolderOfBad` (FR-041, open type): the read raises the error of R13 when the walk meets the
    `BadShape`, and the destination is restored (R8b); the write raises it when the field hook meets the `BadShape` (open type, R13), with the destination
    restored, so nothing is left written;
  - restore of nested state (C7): with a `ValueDeserializer` registered for `Limits` that updates the
    existing `Limits` instance in place and a list updated in place, a read with a violation of the
    top-level key `port` (located) leaves the nested fields and the list content as before; with
    `limits.players = 101` instead, the walk checks the `Limits` that the engine did not convert itself and
    reports the violation not located (R21);
  - instance built by code of the developer (R21): a `ValueDeserializer` for `Limits` that returns
    `new Limits()` with `players = 101` is checked by the walk (not located), as before R21; a destination with an `Arrays.asList` field and a
    `List.of` field, unchanged by the read, and a constraint error on another field: the error is
    `SerdeConstraintException` (no `UnsupportedOperationException`) and both lists are as before; an
    `Arrays.asList` field changed element-wise by the read is restored element-wise;
  - assertions (C5): a `@SerdeAssert(NOT_NULL)` failure on read is raised as `SerdeAssertException`,
    before the constraints;
  - `Plain` and the models without constraint of the existing tests: same results as before (FR-015).
  **Expected red**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.DefaultEngineConstraintTest'`
  fails: no `SerdeConstraintException` is raised (assertion failures, the code compiles).
  Depends on T018 and T019.
- [x] T021 [US1] Write `core/src/test/java/re/neotamia/nightconfig/core/serde/ConstraintCheckTest.java`
  (FR-016; R11, fast path and caches; data-model § 6): `ConstraintCheck.mayReachConstraint` is false
  for `Plain`, for `WithJdkFields` (closed leaves) and for `Duration`; true for `ServerConfig`, for a
  class whose only constraint is in a `List<Backup>` element, for `Holder` (open type), for a class with
  a field of a type variable; a cycle between two classes terminates; for the roots `List<Backup>` (a
  `ParameterizedType` on read) and `new Backup[0]`, `List.of(backup)` (runtime roots on write) the
  answer is true; the declaration check of `ServerConfig` reads its fields once (a second check reads
  nothing: `ConstraintReader` counts its readings in a package-private counter for the test); a class
  defined by a throwaway `ClassLoader` is collected after its loader is dropped (weak reference cleared
  after `System.gc()` in a bounded loop), so neither cache keeps it alive.
  **Expected red**: `./gradlew :core:compileTestJava` fails (`ConstraintCheck` absent).
  Depends on T020.
- [x] T022 [US1] Create `core/src/main/java/re/neotamia/nightconfig/core/serde/ConstraintWalker.java`
  (package-private, final; R11; data-model § 6.1 `ConstraintWalker.direction`,
  `ConstraintWalker.resolver`, `ConstraintWalker.path`, `ConstraintWalker.ancestors`,
  `ConstraintWalker.violations`, `ConstraintWalker.source`, `ConstraintWalker.described`): walk with a
  `ConfigKeyDescriber`, depth first in the order of `TypeKeys.Section.entries()`, skips of R8 (write skip
  predicates on the raw value, before the default; a skipped entry is not descended), value of
  a record component read from its private field, descent only into a class that may reach a
  constraint and never into a JDK module, `trySetAccessible()` failure stops the descent, descent into
  collections, arrays and map values (path element `String.valueOf(key)`), `describe` memoized for the
  walk, set of ancestors against cycles (a shared instance is checked at each of its paths, E11), violations built by the factory of T018, `SerdeException` of `describe` surfaced
  with the path of the section (like rule M9 of spec 003). Create also
  `core/src/main/java/re/neotamia/nightconfig/core/serde/ConstraintLocator.java` (package-private, final;
  R21, contract E7; data-model § 6): after a conversion, the walk on the result (read) or the source
  (write) that maps the hook tests (counted by the frame of `ConstraintCheck`, T023) to paths, checks
  the record components and, on read only, the instances that the engine did not convert (no field
  tested), and reports not located what it finds in or below them (contract E7), an `IdentityHashMap` from instance to its paths in walk
  order with a set of ancestors, the k-th test of an (instance, field) to the k-th path, following only
  the fields the hook tested plus the record components (a skipped field is not followed), the edge of a
  default value recorded by the hook followed in place of the field value, the absent-key rule of C3 on
  read, and an empty path for a test whose instance it does not reach (R21).
  **Done when**: `./gradlew :core:compileJava`.
  Depends on T021.
- [x] T023 [US1] Create `core/src/main/java/re/neotamia/nightconfig/core/serde/ConstraintCheck.java`
  (package-private, final; R11 fast path and caches, R12, R13; contract constraints-api § 8):
  `mayReachConstraint` and the "graph checked" cache (two `ClassValue<Boolean>`, closure computed with
  an explicit visited set), `write(ObjectSerializer, source, destination, conversion)` (declarations of
  the class of the source, a write frame on the per-thread stack, a shallow snapshot of the destination
  config with its comments, the conversion, then on violations the destination restored and
  `SerdeConstraintException`; R20), the nested interface `AssertionTest` (`boolean test(Field, Object,
  Object)`) and the field hook `checkField(Field, Object, Object, AssertionTest)` of both contexts (in a
  frame of `write` or `read`: counts the test of the (instance, field), records
  `SerdeConstraints.of(field).violatedBy(value)` and, on write, the default-value edge, then runs the
  assertion test and, on write, if it fails while violations are pending, raises
  `SerdeConstraintException`; without a frame runs the test unchanged; R21), `beforeRead(ObjectDeserializer, ...)` (declarations through the
  describer `ConfigKeyDescriber.of(deserializer)`), `afterRead(ObjectDeserializer, ...)` (the
  locating walk of T022 on the result, with the raw source of the read, which also checks the record
  components; R8, R21), `read(deserializer, type, source,
  Supplier<T>)` and `readInto(deserializer, destination, source, Runnable)` for a read into an existing
  object (the three in order), the snapshot and restore of a destination (R8b) and the write
  skip predicates read through `AnnotationProcessor` (R8, read-only use). The declaration
  check of a type walks the declared types (data-model `ConstraintValidator.checkDeclarations`) and is
  shared with T028.
  **Done when**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.ConstraintCheckTest'`.
  Depends on T022.
- [x] T024 [US1] Modify the upstream files exactly as the table of R12, and nothing else:
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectSerializer.java`: the conversion call of
    `serialize(Object, Supplier)` and of `serializeFields(Object, Config)` routed through
    `ConstraintCheck.write` (R12, R20);
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/SerializerContext.java`: the condition of
    `if (!assertField(field, source, value))` becomes
    `if (!ConstraintCheck.checkField(field, source, value, this::assertField))` (a method reference:
    `value` is reassigned before the test, a lambda would not compile), the `throw` line unchanged (R20);
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/DeserializerContext.java`: the condition of
    `if (!assertField(field, destination, deserialized))` becomes
    `if (!ConstraintCheck.checkField(field, destination, deserialized, this::assertField))`, the `throw`
    line unchanged (R21);
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectDeserializer.java`:
    `super.deserializeFields(source, destination)` routed through `ConstraintCheck.readInto`; the `return` of
    `deserializeToCollection`,
    `deserializeToMap`, `deserializeToRecord` and `deserialize` routed through `ConstraintCheck.read`.
  Keep the indentation of each file (tabs in `ObjectDeserializer`, spaces in `ObjectSerializer`).
  **Done when**: `./gradlew :core:test` (the test of T020 and the whole existing suite pass),
  `git diff --numstat dev -- core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectSerializer.java core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectDeserializer.java core/src/main/java/re/neotamia/nightconfig/core/serde/SerializerContext.java core/src/main/java/re/neotamia/nightconfig/core/serde/DeserializerContext.java | awk '{s+=$1+$2} END{exit s>18}'`
  exits `0` (the count is 18 on the branch of Phase 4; it reads 20 on the later branches, where the
  `, e` cause that T031 adds in `SerializerContext` is counted by the budget of Phase 5), and
  `git diff --quiet dev -- core/src/main/java/re/neotamia/nightconfig/core/serde/AbstractObjectDeserializer.java`
  exits `0`.
  Depends on T023.
- [x] T025 [US1] Check the phase: `./gradlew :core:check japicmp`.
  **Done when**: the command succeeds.

**Commit** (`feat(core): check the serde constraints in the default engine`).

---

## Phase 5: User Story 2 - Read the declared constraints and check without converting (Priority: P1)

**Branch**: `feature/004-constraint-validator` · **Goal**: the public check `ConstraintValidator` (US2-5 to
US2-7) and the up-front check of a whole model (US3-4); `SerdeConstraints.validator` (FR-032, FR-033);
the evaluator of the assertions and constraints of a read or a write (US2-8, US2-9, FR-035, FR-036).

**Independent Test**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.ConstraintValidatorTest' --tests 're.neotamia.nightconfig.core.serde.SerdeEvaluatorTest'`.

- [x] T026 [US2] Stack the branch: `gh stack add feature/004-constraint-validator`.
  **Done when**: `gh stack view` lists it on top of `feature/004-default-engine-check`.
- [x] T027 [US2] Write `core/src/test/java/re/neotamia/nightconfig/core/serde/ConstraintValidatorTest.java`
  (contract constraints-api § 1 and § 3, C6; data-model `ConstraintValidator.describer`; US2-5 to US2-7,
  US3-4, US4-4):
  - `validate` of a valid `ServerConfig` gives `[]`; of an invalid one, the same violations (paths,
    constraints, values, order) as the `SerdeConstraintException` of `serializeFields` of the same
    object (C6); never raises it; `WithDefault` (an empty text replaced by its `SERIALIZING` default)
    and `WithSkip` give the write verdict; `@SerdeSkipSerializingIf(IS_NULL)` with
    `@SerdeDefault(whenValue = IS_NULL)` on a null field reports nothing (skip decided on the raw value,
    R8); a cycle (`a.next = a`) terminates; the `Box<Backup>` model of T020 with `port = 0`: the write
    reports one violation (not located), `validate` reports none, as C6 states; one `Backup` instance put at two indexes of `backups` is reported at both paths (E11);
  - for 100% of a corpus of values per constraint kind, `FieldConstraints.violatedBy` agrees with the
    read of a configuration that holds the value (US2-5, SC-002);
  - `checkDeclarations(ServerConfigWithBadNested.class)` (an inconsistent field in a section reached
    through a `List<...>`, a `Map<String, ...>` and an array) raises the error of R13 that names the
    nested field (US3-4); a valid model passes;
  - `SerdeConstraints.validator(new SerdeContext(ObjectSerializer.standard(), ObjectDeserializer.standard()))`
    is present; with a context of a test engine that implements only `ConfigSerializer` and
    `ConfigDeserializer`, it is empty (FR-033, US4-4);
  - pairing with the key description: for each `KeyEntry` of `describe(ServerConfig.class)`,
    `SerdeConstraints.of(entry.field())` gives the constraints of the key (US2-7).
  **Expected red**: `./gradlew :core:compileTestJava` fails (`ConstraintValidator` absent).
- [x] T028 [US2] Create `core/src/main/java/re/neotamia/nightconfig/core/serde/ConstraintValidator.java`
  (public final; contract constraints-api § 3; data-model § 5): `validate` (walker of T022, verdict of a
  write: `SERIALIZING` defaults and write skips, R8), `checkDeclarations` (shared code of T023); add to
  `SerdeConstraints.java` the methods `validator(ConfigKeyDescriber)` and `validator(SerdeContext)`
  (through `SerdeContext.keyDescriber()` of spec 003).
  **Done when**: `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.ConstraintValidatorTest'`
  and `./gradlew :core:check japicmp`.
  Depends on T027.
- [x] T029 [US2] Write `core/src/test/java/re/neotamia/nightconfig/core/serde/SerdeEvaluatorTest.java`
  (contract constraints-api § 10, E1 to E11; data-model § 5b `AssertionFailure.path`,
  `AssertionFailure.assertion`, `AssertionFailure.condition`, `AssertionFailure.phase`,
  `AssertionFailure.value`, `AssertionFailure.cause`, `ModelEvaluation.result`, `ModelEvaluation.all`,
  `SerdeEvaluationException.partialEvaluation`; FR-035, FR-036; US2-8, US2-9), with the default engine
  (`new SerdeContext(ObjectSerializer.standard(), ObjectDeserializer.standard())`) and the models of
  quickstart § 2b added to `ConstraintModels` (`Server`; a nested section and a `List` of sections with
  failing assertions; a nested section that carries assertions only, no constraint; a model with
  assertions only; a `@SerdeConfig(asserts = ...)` field; `@SerdeAssert({NOT_NULL, CUSTOM})`; a `CUSTOM`
  next to a failing `NOT_EMPTY`; an assertion of phase `SERIALIZING` only; `CUSTOM` checks that throw as a
  static method of `customClass`, as an instance method and as a `Predicate` field; a check whose name is
  not found; a parent field with a `CUSTOM` check that holds a nested section with a failing field; one
  instance shared by two keys on write; one `Inner` shared at a field of a superclass, two fields, a
  `List` element and a `Map` value, whose field fails `NOT_EMPTY` and `CUSTOM` (10 failures over 5 paths),
  and a stateful check that passes at its first path and fails at its second; a record with a nested
  class; a `@SerdeDefault` provider that returns null for an `int` field with `NOT_NULL`;
  `@SerdeAssert({NOT_NULL, CUSTOM}, customCheck = "isEven") @SerdeDefault(provider = "nothing") int slots`
  with a provider that returns null; an adapter that calls `ObjectDeserializer.deserialize` on a nested
  value; a field with a custom `@SerdeSkipSerializingIf` predicate; `HolderOfBad` of T019):
  - `evaluateRead`: an instance built by a deserializer of the developer gets failures with an empty path
    and a message that names the field and its declaring class (E7); one failure per failed condition of the `DESERIALIZING` and `BOTH` phases, with its
    annotation, its condition, its value (`null` for `NOT_NULL`) and its path (`["owner"]`,
    `["limits", "players"]`, `["backups", 1, "name"]`); the section with assertions only and the model
    with assertions only get their real paths (E7, not subject to the fast path); then the constraint
    violations, each once (E4); `all()` in this order; `result()` holds the values of the file; the
    `SERIALIZING`-only assertion is not evaluated; the components of the record are not asserted, its
    nested class is (E9);
  - order (E8): on read, the failure of the nested field comes before the `CUSTOM` failure of the parent
    field (post-order); on write the reverse (pre-order); constraint violations pre-order in both, the not
    located ones last;
  - `evaluateWrite`: the constraint violations of the write, then the failures of the `SERIALIZING` and
    `BOTH` phases; the shared instance gets one failure per path, at its two paths, and its constraint
    violations are reported at both paths too (E11); the shared `Inner` gets its two failures at each of
    its five paths, none "not located", and the stateful check fails at its second path only (E7, test
    counting); a section given by a `@SerdeDefault` provider on write is
    located at its real path (E7, R20); `result()` is null; `evaluateWrite(null)` is empty;
  - `{NOT_NULL, CUSTOM}` on null: one failure, condition `NOT_NULL`; the `slots` case: one `NOT_NULL`
    failure, `isEven` called 0 times, no `CUSTOM` failure (E5); the rule of E6 for the cause of a
    check (the target of an `InvocationTargetException` for a method, else a "not called" error; the
    exception of a `Predicate` field as is) by a unit test of `EvaluationScope.causeOf` (a check made
    inaccessible cannot be produced on the classpath); `CUSTOM` that throws next to a
    failing `NOT_EMPTY`: two failures (E5); each check is called once per value (a counting check);
  - the three throwing shapes: each failure's `cause()` is the exception thrown by the check, the fields
    after it still evaluated (E6, FR-036); outside an evaluation, the static check's error has the
    exception of the check in its cause chain; outside an evaluation too, a write whose `@SerdeDefault` provider throws raises a `SerdeException`
    whose cause is the exception of the provider (FR-015, FR-061; the line of T031 in `SerializerContext`);
  - the check not found raises `SerdeEvaluationException` whose cause is the resolution `SerdeException`
    (E10, S6 of the review);
  - E1: a normal `deserializeFields` of the same configuration still raises `SerdeAssertException`; after
    an evaluation that ended with `SerdeEvaluationException`, a normal conversion on the same thread still
    raises (scope closed in `finally`); an evaluation started from a `CUSTOM` check (nested) gives its own
    result and the outer evaluation goes on; a normal conversion inside a check raises; a conversion on
    another thread during an evaluation raises;
  - E10: a wrong type (`slots = "x"`) raises `SerdeEvaluationException` whose partial evaluation holds the
    assertion failures and the constraint violations that the hooks recorded before it, all with an empty
    path, and not the record components; on write, a stopped evaluation holds
    the constraint violations of the fields converted before the error, not those after it; the assertion failures of a stopped read have the empty path and a message
    that names the class (E7); `HolderOfBad` read stops with `SerdeEvaluationException` whose cause is the
    inconsistent declaration; after Java serialization, `getPartialEvaluation()` is empty;
  - E4: the adapter's nested `deserialize` neither records nor marks: with a test engine that checks no
    constraint itself, the outer violations are still computed by the fallback walk; a nested constraint
    violation stops the evaluation; the `@SerdeDefault` null for an `int` stops at the assignment with the
    `NOT_NULL` failure in the partial evaluation;
  - `SerdeConstraints.evaluator` is empty for a context of a test engine without describer; with a test
    engine that has a describer and checks no constraint itself, the evaluator computes the constraint
    violations after the conversion (E4).
  **Expected red**: `./gradlew :core:compileTestJava` fails (`SerdeEvaluator` absent).
  Depends on T028.
- [x] T030 [US2] Create in `core/src/main/java/re/neotamia/nightconfig/core/serde/`: `FieldViolation.java`
  (public sealed interface; `ConstraintViolation` now implements it), `AssertionFailure.java` and
  `ModelEvaluation.java` (public records, canonical constructors of data-model § 5b),
  `SerdeEvaluationException.java` (public final, transient partial evaluation), `EvaluationScope.java`
  (package-private; per-thread stack shared with the frames of `ConstraintCheck`, `finally`, suspension
  while the checks run, the recording of the assertion failures by `checkField` in a scope, each condition resolved and tested once on a one-condition view of the annotation,
  `CUSTOM` skipped for null with a primitive parameter, only `InvocationTargetException` as "the check
  threw", cause unwrapped through the shapes, flag "constraints checked" and a count of entries per
  frame; E1, E2, E4 to E6; data-model § 6), `mayReachCheck` in `ConstraintLocator.java` (the reachability
  of E7 for constraints or assertions; the test counter is the one of the frame of `ConstraintCheck`
  (T023) and the paths those of `ConstraintLocator` (T022)), `SerdeEvaluator.java` (public final; R19; order E8; E4 fallback walk; E10 wrapping),
  `SerdeConstraints.evaluator(SerdeContext)`; in `ConstraintCheck.java`, record the violations in an
  active scope instead of raising, mark the scope, without restore (E4).
  **Done when**: `./gradlew :core:compileTestJava` succeeds, and
  `./gradlew :core:test --tests 're.neotamia.nightconfig.core.serde.SerdeEvaluatorTest'` still fails on
  the cases of the kept causes (a static `CUSTOM` check, a write default provider), which need T031.
  Depends on T029.
- [x] T031 [US2] Modify the upstream files of R19 and nothing else (the field hooks are in place since
  T024):
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/SerializerContext.java`: `e` passed as the
    cause of `new SerdeException("Error in default value provider for field " + field)`;
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/AnnotationProcessor.java`: `e` passed as the
    cause of the two `new SerdeException(String.format("Could not invoke the %s `%s`", label, e))`
    (`supplierFromMethod`, `predicateFromMethod`).
  Keep the indentation of each file.
  **Done when**: `./gradlew :core:test` (T029 green, the existing suite and the tests of Phase 4
  unchanged),
  `git diff --numstat dev -- core/src/main/java/re/neotamia/nightconfig/core/serde/SerializerContext.java core/src/main/java/re/neotamia/nightconfig/core/serde/DeserializerContext.java core/src/main/java/re/neotamia/nightconfig/core/serde/AnnotationProcessor.java | awk '{s+=$1+$2} END{exit s>10}'`
  exits `0`, then `./gradlew :core:check japicmp`.
  Depends on T030.

**Commit** (`feat(core): check the serde constraints of an object without converting it`; then a second
commit `feat(core): evaluate every serde assertion of a read or a write` for T029 to T031).

---

## Phase 6: User Story 4 - Same constraints with the Gson and Jackson engines (Priority: P2)

**Branch**: `feature/004-engine-constraints` · **Goal**: the metadata layer of spec 003 checks the
constraints (contract constraints-api § 9, M10 to M13): Gson and Jackson give the same violations as the
default engine, in every format (FR-050, FR-051, SC-001 for the formats, SC-005).

**Independent Test**: `./gradlew :test-serde:test :serde-gson:check :serde-jackson:test`.

- [x] T032 [US4] Stack the branch: `gh stack add feature/004-engine-constraints`.
  **Done when**: `gh stack view` lists it on top of `feature/004-constraint-validator`.
- [x] T033 [US4] Create `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/model/ConstraintModel.java`
  (public fields or records, so that Jackson sees them, gap E5 of spec 003: the same kinds as
  `ServerConfig` of T019, a nested section, a list of sections, a record) and
  `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/AbstractConstraintEquivalenceTest.java`:
  abstract methods `engineSerializer()`, `engineDeserializer()` and `renamedField()` (a model whose
  constrained field is renamed by the engine, with its expected key); parameterised on `Formats.all()`
  and on a list of cases (configuration or object, expected violations as `path`, constraint and value):
  read and write by the default engine and by the tested engine; both raise
  `SerdeConstraintException` with the expected violations, in order, or both succeed; the two mixed
  cases of T020 (a violation before a failed assertion, and the reverse) give the same error with both
  engines (M10); a read into an existing object restores it with both engines (M12); the
  evaluation cases (`SerdeConstraints.evaluator` of a context of each engine): `evaluateRead` and
  `evaluateWrite` give the same assertion failures and constraint violations, in the same order, as with
  the default engine, a `CUSTOM` that throws included, the parent-plus-child case of T029 in the order of
  E8, and a shared instance on write whose field fails two conditions at each of its paths (E7) (E3,
  SC-008); a normal read of the parent-plus-child case raises the nested failure first with each engine
  (rule M3 of spec 003, R14); Jackson `@JsonInclude(NON_NULL)` on `@SerdeLength(min = 1) String s = ""`
  is reported (the empty text is written) and `serializeFields` into an existing `CommentedConfig` leaves
  its entries and comments as before, `NON_EMPTY` is not reported (M10); that empty `NON_NULL` field
  followed by a field whose assertion fails gives `SerdeConstraintException` (the written candidate comes
  first), and followed by a field that violates a constraint gives both violations, in field order (M10);
  `validate` with the Jackson describer reports the `NON_EMPTY` candidate (C6, over-report only);
  a failed assertion before an empty `NON_NULL` candidate gives `SerdeAssertException` before any
  conversion, even if a later field has an adapter that fails (M10); with both engines, a write with a
  violation into an existing configuration leaves it as before (FR-050); a read into an existing object with a
  Jackson `@JsonMerge` nested object and a `@JsonMerge` list that ends with a violation leaves the nested
  object's fields and the list content as before (C7); with Gson, a parent section read under its
  `@SerializedName(alternate = ...)` name whose conditional child key is present gets the child checked,
  and the violation path uses the written keys (R8, M8); the renamed field
  is reported under the key of the engine (US4-3, FR-051). Add
  `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/DefaultEngineConstraintEquivalenceTest.java`,
  which runs the suite with the default engine as the tested engine (`@SerdeKey` for the rename).
  **Done when**: `./gradlew :test-serde:test`.
  Depends on T031.
- [x] T034 [P] [US4] Write `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonConstraintEquivalenceTest.java`,
  which extends the suite with `GsonSerdeEngine.of(new Gson())`, rename by `@SerializedName`.
  **Expected red**: `./gradlew :serde-gson:test --tests '*GsonConstraintEquivalenceTest'` fails: Gson
  raises no `SerdeConstraintException`.
  Depends on T033.
- [x] T035 [P] [US4] Write `serde-jackson/src/test/java/re/neotamia/nightconfig/serde/jackson/JacksonConstraintEquivalenceTest.java`,
  which extends the suite with the Jackson engine of spec 003, rename by `@JsonProperty`.
  **Expected red**: `./gradlew :serde-jackson:test --tests '*JacksonConstraintEquivalenceTest'` fails:
  Jackson raises no `SerdeConstraintException`.
  Depends on T033.
- [x] T036 [US4] Modify the fork files of spec 003 (contract constraints-api § 9):
  `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeMetadata.java` (M10: in `planWrite`, after
  the defaults and before the assertions, `checkDeclarations` of the class of the source and the walk in
  the write direction with the resolver `replaces`/`replacement`; M11: `checkDeclarations(target)` first
  in `planRead` and `planReadInto`, and the snapshot of the destination in `planReadInto`) and
  `core/src/main/java/re/neotamia/nightconfig/core/serde/ReadPlan.java` (M12: walk in the read direction
  at the end of `complete`, with the source kept by the plan; restore of the destination on a
  violation); in an active `EvaluationScope`, the assertions of M3 and the constraint violations are
  recorded with their path instead of raised, the scope is marked "constraints checked", and no
  destination is restored (E3, E4); only the outermost entry of a scope frame records and marks (E4).
  The normal mode is not changed: the post-order of the read assertions is rule M3 of spec 003 (R14),
  checked again by the parent-plus-child case of T033. Add the overload
  `SerdeMetadata.planWrite(source, destination)` (snapshot of the destination, R20) and, in
  `core/src/main/java/re/neotamia/nightconfig/core/serde/WritePlan.java`, the candidates of the
  conditional keys kept in field order (the error raised before the conversion when a failed assertion
  precedes every candidate), the choice of the error over the whole list once the written keys
  are known and the restore in `applyComments`; a conversion error wins and nothing is restored (M10); in
  `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/GsonSerdeEngine.java` and
  `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JacksonSerdeEngine.java`, one call:
  `serializeFields(source, destination)` calls `planWrite(source, destination)`.
  **Done when**: `./gradlew :core:test :test-serde:test :serde-gson:check :serde-jackson:test` (the tests
  of the metadata layer of spec 003 unchanged and green).
  Depends on T034 and T035.

**Commit** (`feat(core): check the serde constraints through the metadata layer`, with the tests of the
three modules).

---

## Phase 7: Polish & Cross-Cutting Concerns

**Branch**: `feature/004-constraints-docs` · **Goal**: documentation (FR-060, FR-063, SC-007) and final
verification.

- [x] T037 Stack the branch: `gh stack add feature/004-constraints-docs`.
  **Done when**: `gh stack view` lists it on top of `feature/004-engine-constraints`.
  Early path: the branch was stacked on `feature/004-constraint-validator` while Phase 6 waited; it is now on top of `feature/004-engine-constraints`.
- [x] T038 [P] In `README.md`, add a section "Constraints" next to the serde annotations (FR-063): a table
  of the eight annotations (members, applicable types, meaning), the comparison rules (null, exact
  numbers, NaN, code points, search anywhere, case), the tables of § 1 and § 3 of
  [contracts/pattern-subset.md](contracts/pattern-subset.md), the error and its message, the reading
  access and the check (the snippets of [quickstart.md](quickstart.md) § 2), the Kotlin and record notes
  (R15), the limit of the describer of a deserializer alone (R11), the cost of a match and the patterns to
  avoid (contract pattern-subset § 4), the exactness against the editors (R3), the path of a `Set` and
  of a map key (R11), the check of a write on the value actually written, each `@SerdeDefault` provider called once (R20), the restored read
  into an existing object (R8b, nested objects and containers updated in place included), the requirement
  that custom skip predicates and write default providers be deterministic for `validate` to predict a write, a real write needing none (C6, R20), the
  conditional keys of Jackson checked after the conversion with the destination restored (M10), the evaluator of the assertions and constraints (quickstart § 2b, R19), the unsupported Kotlin unsigned types (R15), and the replacement table of the
  `@Spec*` annotations (R16, FR-060). The subsection "Constraints with Gson and Jackson" gives the check through the metadata layer, the conditional
  keys of Jackson and the divergences of M13.
  **Done when**:
  `for a in SerdeMin SerdeMax SerdeDecimalMin SerdeDecimalMax SerdeLength SerdeSize SerdePattern SerdeAllowedValues SpecIntInRange SpecStringInArray SpecValidator; do grep -q "@$a" README.md || echo "missing $a"; done`
  prints nothing.
- [x] T039 Complete verification: `./gradlew test-everything japicmp --continue`.
  **Done when**: the command succeeds (SC-006).
- [x] T040 Go through [quickstart.md](quickstart.md), sections 1 to 6, and fix any gap in the
  documentation or the tests.
  **Done when**: each command of the quickstart succeeds with the stated result.
- [x] T041 Check the history and the characters of the stack:
  **Done when**:
  `git log --format=%s dev..HEAD | grep -vE '^(feat|fix|docs|test|refactor|style|build|chore)(\([a-z0-9-]+\))?!?: '`
  prints nothing, and
  `git grep -nP '\x{2014}' -- core/src scripts/pattern-corpus README.md specs/004-serde-constraints`
  prints nothing,
  `git diff --quiet dev -- core/src/main/java/re/neotamia/nightconfig/core/conversion core/src/main/java/re/neotamia/nightconfig/core/ConfigSpec.java core/src/main/java/re/neotamia/nightconfig/core/ConcurrentConfigSpec.java core/src/main/java/re/neotamia/nightconfig/core/serde/AbstractObjectDeserializer.java`
  exits `0` (FR-060, constitution I),
  `git diff --numstat dev -- core/src/main/java/re/neotamia/nightconfig/core/serde/AnnotationProcessor.java | awk '{s+=$1+$2} END{exit s>4}'`
  exits `0` (two changed lines, R19), and
  `git diff --stat dev -- core/src/main/java/re/neotamia/nightconfig/core/serde/KeyEntry.java core/src/main/java/re/neotamia/nightconfig/core/serde/TypeKeys.java core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigKeyDescriber.java`
  prints nothing (FR-034).
  Early path: after Phase 6, these checks pass against `feature/003-serde-engines-7` (the base of the stack) in place of `dev`; against `dev`
  they show the commits and the changes of spec 003. Re-run them against `dev` once spec 003 is merged there.

**Commit** (`docs: document the serde constraints`).

---

## Follow-ups (reviews of Phases 4 to 6)

- The numstat checks of T024 and T031 diff against `dev`: on the early path they hold against the base of the stack only, until spec 003 is in `dev`.
- A subtype instance met by the walk under a `Base` key and also written by an adapter (`class M { ViewBase a; SubBox h; }`, the adapter writing
  `h.sub == a`): each occurrence under a view that does not admit a field accounts for one test left over; a test beyond them (the write of the
  adapter) is reported not located, with or without the `Base` key.
- The absent-key rule of C3 also holds for an instance that a nested entry point read from its section: the walk follows the source of the section
  into the instance it checks itself.
- Documented asymmetry: a field of an instance that a nested entry point of an evaluation converted, and that this entry point skipped, has its
  constraints checked by the walk (not located) but its assertions are never evaluated (the nested entry point evaluates the assertions of the
  fields it converts, the walk does not evaluate them again).
- The candidates of M10 on a `serialize` root that is not a configuration (a list of sections): the engines call `WritePlan.applyComments(Object)`
  with the written value, whatever its type, and the candidates are decided on the sections of the written list.

## Dependencies & Execution Order

### Phases

- **Phase 1** (Setup): depends on spec 003 in `dev`; no file changes.
- **Phase 2** (patterns): depends on Phase 1. Blocks Phase 3 (`FieldConstraints.Pattern`).
- **Phase 3** (declarations): depends on Phase 2. Blocks every user story.
- **Phase 4** (US1, default engine): depends on Phase 3.
- **Phase 5** (US2 check and evaluation, US3 up front): depends on Phase 4 (walker, shared declaration
  check, `ConstraintCheck`).
- **Phase 6** (US4, engines): depends on Phase 5 and on the modules of spec 003.
- **Phase 7** (documentation): depends on Phase 6.

The stack follows this order; each pull request can be merged as soon as the one below it is.

### Critical path

T001 → T005 → T007 → T010 → T012 → T014 → T018 → T020 → T023 → T024 → T028 → T031 → T033 → T036 → T039.

### Within each phase

Test first, red as stated, then the code until green; the shared suite (T033) before the engine tests
(T034, T035), which are red until T036.

### Parallel Opportunities

- T034 (Gson) and T035 (Jackson): other modules, in parallel.
- T038 (README) in parallel with T039.

## Parallel Example: Phase 6

```text
Task: "T034 Write GsonConstraintEquivalenceTest (serde-gson)"
Task: "T035 Write JacksonConstraintEquivalenceTest (serde-jackson)"
```

## Implementation Strategy

### MVP First (User Story 1)

Phases 1 to 4: the default engine checks every constraint and reports every violation. This is the
value for any user of night-config, and the base of the reading and of the engines.

### Delivery useful to NTConfig

Phases 1 to 5: NTConfig reads the constraints (`SerdeConstraints.of`), checks a model up front
(`checkDeclarations`), validates its default instance (`validate`), and gets the same verdict as
night-config. Phase 6 is needed before NTConfig offers the Gson or Jackson engine with constraints.

### Incremental Delivery

One pull request per phase, in the order of the stack; each one leaves `dev` green.

## Notes

- `[P]` = different files or modules, no dependency on an unfinished task.
- The pattern corpus is regenerated by hand (`node scripts/pattern-corpus/generate.mjs`); the build never
  runs Node.js.
- Stop at any commit point to review the phase; never push nor submit without the user.
