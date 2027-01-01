---

description: "Task list: Gson and Jackson conversion engines"
---

# Tasks: Gson and Jackson conversion engines

**Input**: documents of `specs/003-serde-engines/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Tests**: mandatory. The constitution (principle V, non-negotiable) imposes a failing test before
each new behavior; FR-023, FR-031 and FR-032 require conformance suites,
equivalence and a test at both bounds of Gson.

**Organization**: the foundations (build, empty modules, error path, shared test
tooling) first, then one phase per user story **in dependency order**: US1 (Gson), US3
(key access), US2 (metadata and naming), US4 (Jackson). US3 (P2) comes before US2 (P1) because
the metadata layer relies on key access (spec, US3: "It also serves as a base for
the metadata layer"); see gap E8. The Gson module is shippable at the end of Phase 5
(FR-030), the Jackson module at the end of Phase 6.

## Conventions (read before any task)

- **Branch**: the implementation starts from `dev` once the PR of the spec (#48) is merged, on a
  branch `feat/003-serde-engines`. Never push; the PR is a separate decision.
- **JDK**: any JDK that runs Gradle 9.9.1 (the JDK 27 of the machine is fine); the modules
  compile with the toolchain 21 (Foojay). Add `--console=plain` for readable logs.
- **Red / green**: "Expected red" gives a command that MUST fail with the stated symptom
  before the implementation. "Done when" gives the command that MUST succeed at the end of the task.
  A compilation error due to a missing symbol counts as red.
- **Do not modify** the existing tests (SC-006). Never weaken an expectation of a shared
  suite to make an engine pass: a real gap goes into the list of documented gaps
  (research R17, README) with the agreement of the review, and the model concerned leaves the suite.
- **Upstream files**: only the additions of T011 (`SerdeException.java`,
  `SerdeAssertException.java`) and of T030 (`ObjectSerializer.java`: a package-private method),
  without reformatting or touching the existing lines (constitution I, E7). Do not modify
  `AnnotationProcessor.java`, `SerializerContext.java`, `DeserializerContext.java`,
  `ObjectDeserializer.java` nor `AbstractObjectDeserializer.java`: the default engine does not change
  (FR-041).
- **Style**: new files in 4 spaces, like the fork files of `core.serde`
  (`ConfigSerializer.java`, `SerdeContext.java`); lines of 100 characters at most; code, Javadoc
  and error messages in English. Annotations `org.jetbrains.annotations.NotNull` / `Nullable` and
  Javadoc on every added public API. `final` on the classes that are not made to be
  extended.
- **Gson**: the code of `serde-gson/src/main` must use only the API of Gson **2.10.1** (it is
  compiled against it). `FieldNamingStrategy.alternateNames` (2.13.1+) is called only by
  reflection.
- **JPMS (Gson)**: no symbolic reference to `com.google.gson.internal.*` in `serde-gson`,
  main code and tests included (import, class name, `instanceof`, return type used as
  `Gson.excluder()`). The Gson module does not export this package: under NeoForge and Forge, which load
  Gson as a named module, the reference raises `IllegalAccessError` (research R18, contract
  engine-modules G10). An object of an internal class is manipulated only through a public type
  (`Number`, `TypeAdapter`, `Class` obtained by `getClass()`). Checked by T026.
- **Test filters**: `--tests` applies only to the task that precedes it. To filter the upper
  bound of Gson too, write `:serde-gson:test --tests X :serde-gson:gsonUpperBound --tests X`.
  `./gradlew :serde-gson:check` runs both bounds without filter.
- **Source sets**: a test class that does not compile blocks all the `--tests` of its module.
  The code tasks of a same source set are therefore never `[P]`: they chain in the order
  of the numbers. `[P]` marks only documents or another module.
- **References**: "contract X § n" refers to `contracts/X.md`; "data-model `Entity.field`"
  refers to [data-model.md](data-model.md), canonical source of the constraints; "R n" refers to
  [research.md](research.md); "En" refers to the list of gaps below.
- **Commits**: conventional, at the "Commit" point indicated, never on a red state: at each
  commit point, `./gradlew build -x test` succeeds in addition to the "Done when" command (a module
  that has only a `package-info.java` makes `javadoc` fail; a module without any Java file does
  not).

## Format: `[ID] [P?] [Story] Description`

- **[P]**: parallelisable (different files, other module or document, no dependency on a
  task not finished).
- **[USn]**: user story of `spec.md`.

## Gaps found between the documents

Found while preparing the plan and this list, by confronting the spec with the code of `dev` and the sources
of Gson and Jackson. All are settled; E1 and E4 were settled by the user. E3 is postponed
(plan, "Open questions"). E4 has a prerequisite: a fix of the default engine, shipped by its
own PR before this implementation (T001). The corrections of the spec (E1, E2, E3, E7, E9) are done
(T004).

- **E1: Classes without constructor with Gson (FR-004 against FR-017). Settled by the user.**
  FR-004 allowed only the changes required by FR-011 to FR-016. But Gson constructs by default
  a class without a no-argument constructor by `Unsafe`, without running a constructor, whereas
  FR-017 and the edge case "class without a usable constructor and without adapter" require
  an error, never a partially built object (rule D1). Two options. (a) **Forbid
  `Unsafe`** (`disableJdkUnsafe()` on the derived instance): FR-017 and D1 held, but a class that
  has only a constructor with arguments (common among the users of Gson) is refused by the
  Gson engine, on read and for key access, as long as the user does not register an
  `InstanceCreator`; records are not concerned. (b) **Keep the setting of Gson**: these
  classes read as with Gson alone, but a field missing from the configuration receives `0` or
  `null` instead of the value of its initializer, without error, which contradicts FR-017 (to modify
  then). **Decision of the user: (a).** The Gson engine disables construction by
  `Unsafe` (`disableJdkUnsafe()`, T020); FR-004 is fixed accordingly in the spec (T004).
  Documented consequence (T041): a class without a usable no-argument constructor requires an
  `InstanceCreator` registered on the supplied `Gson`. Tested by T023 and T032.
- **E2: Native dates (TOML, YAML) with Gson.** The edge case says "without an adapter, the error names
  the path and the type", which suggests that a Gson adapter would be enough. A `JsonElement` can
  carry only a string, a number or a boolean: a `LocalDate` of the configuration cannot
  reach an adapter without being turned into text, which the same edge case forbids.
  Decision: on read, every configuration value without a JSON representation raises a
  `SerdeException` that names the path and the type, with or without adapter; on write, a
  Gson adapter writes what it produces (a string). Jackson does not have this limit (`POJONode`,
  R15). Documented (T041). Tested by T023 and T043.
- **E3: Records on read.** US2 asks for metadata applied "identically" with the
  three engines. The default engine applies neither `@SerdeDefault` nor `@SerdeAssert` when reading a
  record (`ConfigToPojoDeserializer.deserializeToRecord` resolves only the key), but applies them
  when writing it. Decision: the layer does the same (contract metadata-layer M5); the fix of the
  default engine is an open question of the plan. Tested by T035.
- **E4: `@SerdeConfig` without `key` ignores the naming strategy. Settled by the user.**
  On `dev`, `AnnotationProcessor.resolveSerdeConfigKey` returns the raw Java name when `key` is
  empty: a `maxHP` field that carries `@SerdeConfig(comments = …)` is written `maxHP` even in kebab-case,
  whereas the naming bridge would apply `max-hp`, which would break US2-6. Options: copy this
  default into the bridges and key access, or fix the default engine. **Decision of the
  user: fix the default engine.** A field that carries `@SerdeConfig` with an empty `key`
  follows the naming strategy like any other field (`AnnotationProcessor.resolveSerdeConfigKey`,
  `AbstractDeSerializerContext.configKey`). The fix is shipped by its own PR of night-config
  (branch `fix/serde-config-key-naming`), **before** this implementation: it is a prerequisite
  checked by T001. Consequence, carried by this fix and its changelog, not by this spec: the
  key of these fields changes in the files already written with a strategy other than identity.
  Here: no special case for `@SerdeConfig` without `key`, neither in the bridges (contract
  engine-modules G9 and J6), nor in key access (key-access K4). Tested by T028 and T037 with the
  fixed rule.
- **E5: Visibility of Jackson.** US4-1 wants the same result as the default engine, which reads all
  the fields, private included; Jackson does not see a private field without accessor, and FR-004
  forbids changing its visibility. Decision: setting of the user kept; the models of the equivalence
  suite have public fields or are records; the gap is documented (T051) and proven
  by a test (T043).
- **E6: Explicit `@JsonInclude` against FR-013.** FR-013: a null field produces the same entry
  "whatever the null omission setting of the engine". Decision: the global setting is forced
  (`ALWAYS`); a `@JsonInclude` annotation on a class or a property is an annotation of the
  engine, respected (FR-010), and key access reports it `writeSkip = CONDITIONAL`. Tested by
  T043 and T047.
- **E7: Upstream files.** The assumptions of the spec plan to add to `core` the key access
  and the metadata layer "in fork-specific files". FR-012 also requires a structured
  path on the errors, assertion errors included, which is possible only by adding a
  field to `SerdeException` and a constructor to `SerdeAssertException` (`final`), two upstream
  files. Likewise, `DefaultKeyDescriber` cannot know whether a type is a section without a
  serializer lookup by class: the providers of `ObjectSerializer` are private and
  `findValueSerializer` takes a value. Decision: minimal additions, without touching an existing
  line (contract key-access § 6 and K4: `findValueSerializerForClass`, package-private), justified
  in "Complexity Tracking" of the plan; assumption of the spec fixed (T004). Done by T010-T011 and
  T030.
- **E8: Order of the stories.** US2 (P1) relies on US3 (P2). Decision: phases US1, US3, US2, US4.
  The priorities of the spec do not change.
- **E9: Null value towards TOML (rule S3).** Rule S3 of spec 001 says that `Config.set`
  transforms a `null`. In fact, with a format that does not accept `null` (TOML), the default engine
  fails (R6). FR-013 asks for "the same thing as with the default engine". Decision: the engines
  raise a `SerdeException` at the path (`supportsType` check, R4). T004 added it to the edge cases
  of the spec. Tested by T017.
- **E10: Decimal towards integer.** FR-014 forbids any loss of precision. Gson (tree reader)
  truncates `3.5` towards an `int`; Jackson too (`ACCEPT_FLOAT_AS_INT`). Decision: Gson applies the
  rule of the default engine (`3.0` accepted, `3.5` refused, R5); Jackson disables
  `ACCEPT_FLOAT_AS_INT` and also refuses `3.0`, which the default engine accepts (documented gap,
  T051). Tested by T017 and T043.
- **E11: Example of the README.** The section "Using another serialization engine" (spec 001) shows
  `new GsonSerializer(gson)` and `new GsonDeserializer(gson)`, which will not exist. Decision: T041
  rewrites it with `GsonSerdeEngine`.
- **E12: Scalars out of equivalence.** FR-031 cites the "scalars" without listing them. `char` cannot
  give the same type: the default engine writes a `Character`, Gson and Jackson a
  string. Conversely, `BigInteger` and `BigDecimal`, which the
  default engine writes as text, can be: the engines do the same (R4), which also avoids
  an S1 error in JSON, TOML and HOCON, whose formats do not accept these classes.
  Decision: `char` out of the equivalence suite, like dates, documented as a known gap
  (FR-033, T041 and T051) and covered by T017 and T043; `BigInteger` and `BigDecimal` in the suite
  (T014).
- **E13: Dictionary with non-textual keys.** The default engine raises a `SerdeException` for
  a `Map<Integer, String>`; Gson and Jackson write the key by `String.valueOf` and read it back,
  without error. The edge case of the spec allows a conversion into text ("or explicit error… if
  the engine cannot write these keys as text"). Decision: behavior of the engines kept,
  gap documented (T041, T051), tested by T017 and T043 (written as text keys, read back).
- **E14: Untyped targets and sections (FR-011, rule S1).** The `Object` adapter of Gson is one of
  its built-in factories, added before the factories a module can register, so no
  `TypeAdapterFactory` can replace it: a `Map<String, Object>`, an `Object` field, or a list of them,
  holding a section, read as a dictionary of Gson's own package
  (`com.google.gson.internal.LinkedTreeMap`), which the fork must not hand to a user and which the
  named module of Gson does not export (R18). Decision: the graph read by Gson is converted after
  the read, guided by the declared types (`UntypedValues`): a value declared `Object` becomes
  `Config.inMemory()` (or a `List` of them), the values of a declared dictionary, collection or array
  are converted in place. A target whose type says nothing about its values holds values of
  `Object`: a wildcard (`List<?>`, `Map<String, ?>`), a dictionary or a collection declared raw, and
  a type variable, resolved against the declaration it is read with (`Box<T>` read as
  `Box<Object>`), and the type arguments of a superclass or of a generic array are resolved too. A
  field that carries `@JsonAdapter`, and a class whose annotation names a `TypeAdapter`, a
  `JsonSerializer` or a `JsonDeserializer`, are left to their adapter, since the value it builds is
  not the dictionary of Gson; a field or a class whose annotation names a `TypeAdapterFactory` is
  converted like any other, since such a factory may return null or the adapter of Gson and leave
  the fields to Gson. Four limits remain, documented in T041 (the same four as the README and the
  Javadoc of `UntypedValues`): a target declared as a `Map` keeps the
  map class Gson chose (its values are configurations); at Gson 2.15.0, where an untyped dictionary
  is a `java.util.LinkedHashMap` (the class of the dictionaries of the developers) rather than the
  internal `LinkedTreeMap` of 2.10.1, every dictionary of that class already in an untyped place
  before the conversion is converted, a value an `InstanceCreator` set included, wherever it sits;
  a value the JVM refuses to assign, a component of a record or a static final for example, cannot be
  replaced, although the containers it holds are converted in place, so the elements of a list or
  the values of a dictionary of a record are configurations (a final field of a normal class is
  replaced, since Gson sets it); a graph deeper than 512 levels is a `SerdeException`.
  A field of a fresh instance that points at the
  instance itself is omitted by Gson for its value and not by an exclusion, so the description
  reports `writeSkip = CONDITIONAL` for it, which `KeyEntry.Skip` expresses (the twelfth review of
  the PR, comment 5091409299). A configuration is a section and not an object of its class: the
  derived instance writes and reads held configurations through the JSON tree. A configuration
  declared as `Config`, `UnmodifiableConfig` or `CommentedConfig` uses the corresponding in-memory
  implementation. A custom configuration adapter takes precedence, and comments are lost through
  the tree. Explicitly registered adapters own the values they build, including set elements.
  A type adapter factory can wrap Gson's reflective adapter, so a factory registration alone
  leaves the fields eligible for conversion. The key of a dictionary is the one Gson read, through
  the adapter of the declared type of its keys, so a dictionary keyed by an enum, renamed with
  `@SerializedName` or not, or by a number the configuration writes `1` for `1.0`, finds its
  values. The
  conversion never writes into a container it did not create: a list of the read is edited in
  place, element by element, with a `ListIterator`, and a value of a dictionary replaces the one of
  its entry, so a `CopyOnWriteArrayList`, an access ordered `LinkedHashMap` or a list of the
  developer keeps its class, its instance and its order, inside a shared static dictionary included;
  a collection that is not a list cannot be walked in place, so it is rebuilt in its own kind when
  one of its elements changed, and a collection the read did not create is left alone. A container
  whose element type holds no untyped value is not walked at all, and a string, a number, a boolean,
  a character or a constant is returned before the walk records it, so the elements of a primitive
  array are neither boxed nor recorded (the round twenty-one review). A sorted set declared
  `SortedSet`, `NavigableSet` or `TreeSet`, whose element type is untyped, is read with an order of
  value (`UntypedSortedSets`): two numbers compare by the value of their literal, since the exact
  number policy of the engine gives an `Integer` and a `Double` for `[1, 2.5]` where a plain Gson
  gives two `Double`s, and `[1, 1.0]` is the one element Gson keeps (the eighteenth review). A
  subclass of those declarations, and a set an adapter of the developer reads, keep the order of
  Gson: the factory steps aside as soon as the delegate is not Gson's own collection adapter, or is
  of another declaration (the nineteenth review, comments 5092373573 and 5092373553). Its elements
  are never sections, which no order compares, so a section is refused with a `SerdeException` that
  says to declare the type of the elements, or to use a set that does not sort. Because a set
  orders or drops its elements, the conversion of an element is not given the member it was read
  from, so every field of an element is followed, unlike the rest of the read (comments 5092373579
  and 5092561437: a `HashSet` and a `LinkedHashSet` drop a duplicate, so the position of an element
  says nothing of its member). A sorted
  set of a declared element type is left to Gson, and when its elements are not comparable the
  engine turns the `ClassCastException` of Gson into a `SerdeException` that says a sorted set needs
  comparable elements or a comparator. A collection an adapter built that cannot be built again is
  a `SerdeException` naming it, and not a collection of another kind (comment 5092373583). The
  comparator of a `TreeSet` already held is not reused, since Gson builds the set of the read. A class that implements `Iterable` without
  being a `Collection` is an object like another, and the conversion follows its fields, which
  Gson builds; the conversion used to take it for a collection and leave its fields alone. `deserialize` and `deserializeFields` both
  follow only the fields their configuration carries at each level, taken from the description of
  the type rather than from the candidates of `GsonFields`, so that a member Gson skips on read
  (transient, static,
  excluded by `@Expose`, an exclusion strategy or a version), a field that another field shadows
  through the same key, and an alternate name of the naming strategy are read as Gson reads them,
  and so that the value a constructor built for a key the file does not carry keeps its value at
  both bounds. `deserializeFields` also keeps the containers reachable from those fields before the
  read, and a static field Gson binds (an instance whose exclusions keep the statics, on read or on
  write) is converted like an instance field. A graph
  deeper than 512 levels is a `SerdeException` rather than a `StackOverflowError`. A configuration
  obtained this way is in memory:
  the format of the file is not reachable from an adapter, which Gson builds once for the whole
  instance. Tested by T017 (`anUntypedSectionIsAConfigurationAndNotAnEngineClass`,
  `anUntypedValueOfADictionaryIsAConfigurationToo`, `anUntypedListOfSectionsIsAListOfConfigurations`,
  `anUntypedArrayIsConvertedToo`, `anUntypedValueOfAPrivateFieldIsAConfigurationToo`,
  `aWildcardDictionaryHoldsConfigurations`, `aWildcardListHoldsConfigurations`,
  `aRawDictionaryHoldsConfigurations`, `aRawCollectionHoldsConfigurations`,
  `aTypeVariableIsResolvedAgainstTheDeclaration`, `aTypeArgumentOfASuperclassIsResolved`,
  `aGenericArrayIsConvertedToo`, `aDictionaryOfADeveloperAdapterIsLeftAsItIs`,
  `anUntypedValueOfAClassWithAnAdapterIsLeftAsItIs`,
  `anUntypedValueOfAClassWhoseFactoryLeavesTheFieldsToGsonIsAConfiguration`,
  `anUntypedValueOfAFieldWhoseFactoryLeavesItToGsonIsAConfiguration`,
  `anUntypedFieldOfAnExistingInstanceIsAConfigurationToo`,
  `theUntypedValuesTheReadDidNotTouchAreLeftAsTheyAre`,
  `theCollectionsTheReadDidNotTouchAreLeftAsTheyAre`,
  `aReadNeverWritesIntoTheDictionaryOfTheDeveloper`,
  `aReadNeverWritesIntoTheCollectionsOfADeveloperDictionary`,
  `aReadDoesNotWalkTheTransientGraphOfTheDestination`,
  `aDeepGraphBehindATransientFieldIsNotWalked`, `aValueNestedTooDeepIsAnError`, and
  `theDictionaryOfAConstructorIsLeftAsItIs`).
- **E15: `NaN` and infinity.** The default engine writes `NaN` to TOML (its `supportsType` accepts a
  `double`); Gson refuses a special floating point value unless the instance is built with
  `serializeSpecialFloatingPointValues()`, which FR-004 forbids adding (it would change what the
  `Gson` of the user writes). Decision: the behaviour of Gson is kept and the gap is documented
  (T041), proven by T017: `theNumbersThatJsonCannotCarryAreAnError` gets a `SerdeException` at
  `["value"]`, with the exception of Gson as cause.
- **E16: Decimal towards `float`.** E10 settles the decimals towards the integral types. Towards a
  `float` field, Gson accepts `0.1` and stores the rounded `float`, whereas the default engine
  refuses a lossy conversion. Decision: the behaviour of Gson is kept and the gap is documented
  (T041), proven by T017: `aDecimalTowardsAFloatIsAcceptedByGson` reads `0.1f`.
- **E17: Local and anonymous classes.** Gson writes a local class silently: `toJsonTree` returns a
  `null` tree, and the fields of the class are lost. Rule D1 forbids a silent loss. Decision: the
  engine refuses a local, anonymous or synthetic class with a `SerdeException` that names the class,
  before Gson is called (`GsonSerdeEngine.toTree`, T020), proven by T017:
  `aLocalOrAnonymousClassIsAnExplicitError`, on `serialize` and on `serializeFields`. The refusal
  covers the value the engine is given, not the members of a named class: a field of type `Object`
  that holds an anonymous class is written as `null` by Gson, whose exclusions answer before any
  factory of the module, and the loss is documented here, in the README and in the Javadoc of
  `UnnamedClasses`, with `aNestedAnonymousClassIsLostAndTheLimitIsDocumented` pinning it (T041).

---

## Phase 1: Setup

**Purpose**: a reproducible environment, a known test baseline, the source documents
reconciled.

- [X] T001 Check the environment, at the root of the repository.
  1. `git log -1 --format=%s` on `dev`: PR #48 is merged (`ls specs/003-serde-engines/tasks.md`).
  2. `git switch -c feat/003-serde-engines dev`.
  3. `./gradlew --version` starts (Gradle 9.9.1).
  4. The extension point of spec 001 is there:
     `grep -q 'public interface ConfigSerializer' core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigSerializer.java`.
  5. `git submodule update --init`.
  6. Prerequisite E4: the PR of night-config of the branch `fix/serde-config-key-naming` (a field
     `@SerdeConfig` with an empty `key` follows the naming strategy) is merged into `dev`:
     `gh pr list --repo NeoTamia/night-config --head fix/serde-config-key-naming --state merged`
     shows a PR. Otherwise, stop and report it: T028, T037 and the metadata suite
     assume the fixed rule.

  **Done when**: the six steps succeed.
- [X] T002 Establish the baseline: `./gradlew test-everything japicmp --continue`.
  **Done when**: the command has run to the end. Note in the log of the task the exact
  list of failing tests, if any (no fix here). From then on, each "green" checkpoint
  reads "no new failure compared with T002".
  **Log**: `BUILD SUCCESSFUL`, no failing test (baseline is fully green).
- [X] T003 Take the snapshot of the dependencies (SC-002), before any build change:
  `mkdir -p build/sc002 && ./gradlew -q :core:dependencies :json:dependencies :toml:dependencies :yaml:dependencies :hocon:dependencies --configuration runtimeClasspath > build/sc002/before.txt`.
  Do not run `./gradlew clean` before T052 (otherwise redo this snapshot on `dev`).
  **Done when**: `test -s build/sc002/before.txt && ! grep -Eq 'gson|jackson' build/sc002/before.txt`.
  **Log**: 526 lines, no occurrence of `gson` nor of `jackson`.
- [X] T004 Record in `specs/003-serde-engines/spec.md` the gaps that contradict it (E1:
  FR-004 refers to FR-011 to FR-017; E2: native dates with Gson; E3: records read without
  metadata; E7: additions in three upstream files; E9: `null` towards TOML).
  **Done** in the branch of the spec (PR #48), commit
  `docs(specs): record the engine plan decisions in the spec`. Nothing to do at implementation.

**Checkpoint**: environment ready, baseline known.

---

## Phase 2: Foundational (blocks all the user stories)

**Purpose**: the build of the new modules, the structured error path, the shared test
tooling. Nothing visible for a user.

### Build (research R1 to R3)

- [X] T005 [P] In `gradle/libs.versions.toml`, add:
  - `[versions]`: `gson = "2.10.1"`, `gsonUpperBound = "2.15.0"`, `jackson = "3.3.0"`, each with
    a one-line comment (lower bound compiled, upper bound tested, see README; Jackson 3.x);
  - `[libraries]`: `gson = { module = "com.google.code.gson:gson", version.ref = "gson" }`,
    `gsonUpperBound = { module = "com.google.code.gson:gson", version.ref = "gsonUpperBound" }`,
    `jacksonDatabind = { module = "tools.jackson.core:jackson-databind", version.ref = "jackson" }`,
    `junitJupiterApi = { module = "org.junit.jupiter:junit-jupiter-api", version.ref = "junit5" }`,
    `junitJupiterParams = { module = "org.junit.jupiter:junit-jupiter-params", version.ref = "junit5" }`.

  **Done when**: `./gradlew -q help` succeeds.
- [X] T006 [P] In `.github/renovate.json5`, add
  `packageRules: [{ matchPackageNames: ['com.google.code.gson:gson'], enabled: false }]`, with a
  comment: the bounds of Gson follow Minecraft, not the latest version (R3).
  **Done when**: `grep -q "com.google.code.gson:gson" .github/renovate.json5`.
- [X] T007 [P] In `buildSrc/src/main/kotlin/night-config-lib.gradle.kts`, block `tasks.jar`,
  compute `val moduleName = "re.neotamia.nightconfig." + project.name.replace('-', '.')` and
  use it for `Automatic-Module-Name` and `Bundle-SymbolicName` (R2). `Bundle-Name` does not change.
  **Done when**: `./gradlew -q :core:jar` then
  `unzip -p "$(ls core/build/libs/core-*.jar | grep -Ev -- '-(sources|javadoc)\.jar$' | head -1)" META-INF/MANIFEST.MF | tr -d '\r' | grep -qx 'Automatic-Module-Name: re.neotamia.nightconfig.core'`
  (the manifest of the existing modules does not change).
  **Commit (T005 to T007)**: `build: prepare versions and module names for the serde engines`.
- [X] T008 Create the unpublished module `test-serde` (R17, data-model § 8):
  - `settings.gradle.kts`: `include("test-serde")`, next to `test-shared`;
  - `test-serde/build.gradle.kts`, on the model of `test-multiple/build.gradle.kts`: plugins
    `java-library` (without `night-config-lib`), toolchain 21, suite `test` with
    `useJUnitJupiter(junitVersion)`; dependencies `api(project(":core"))`, `api(project(":json"))`,
    `api(project(":toml"))`, `api(project(":yaml"))`, `api(project(":hocon"))`,
    `api(libs.junitJupiterApi)`, `api(libs.junitJupiterParams)`.

  **Done when**: `./gradlew :test-serde:build`.
- [X] T009 Create the module `serde-gson` (contract engine-modules § 1; data-model § 8; R2, R3):
  - `settings.gradle.kts`: `include("serde-gson")`;
  - `build.gradle.kts` (root): add `"serde-gson"` to the list `jacocoAggregation`;
  - `serde-gson/build.gradle.kts`: plugins `night-config-lib` and `me.champeau.mrjar` 0.1.1,
    `multiRelease { targetVersions(21) }` (like `json/build.gradle.kts`); dependencies
    `api(project(":core"))`, `compileOnly(libs.gson)`, `compileOnly(libs.jetbrainsAnnotations)`,
    `testImplementation(libs.gson)`, `testImplementation(project(":test-serde"))`,
    `testCompileOnly(libs.jetbrainsAnnotations)`;
  - JVM test suite `gsonUpperBound`: `testing.suites.register<JvmTestSuite>("gsonUpperBound")`,
    `useJUnitJupiter(junitVersion)` (version read as in the convention),
    `sources { java { setSrcDirs(listOf("src/test/java")) } }`, dependencies `implementation(project())`,
    `implementation(libs.gsonUpperBound)`, `implementation(project(":test-serde"))`,
    `compileOnly(libs.jetbrainsAnnotations)`; then
    `tasks.named("check") { dependsOn(testing.suites.named("gsonUpperBound")) }`. No
    `finalizedBy` on `test`: it ignores `--tests` (R3). If the plugin `mrjar` prevents the suite from
    being configured, replace it by a `Test` task `gsonUpperBound` with a resolvable configuration
    that contains Gson 2.15.0 (R3, fallback);
  - `.github/workflows/test.yml`: `test-command: "./gradlew test gsonUpperBound testCodeCoverageReport japicmp --continue"`
    (the CI runs `test`, not `check`);
  - **no Java file** in `serde-gson/src/main`: `package-info.java` arrives with the first public
    class (T020); alone, it makes `javadoc` fail ("No public or protected classes found
    to document").

  **Done when**:
  1. `./gradlew :serde-gson:build` succeeds (`compileJava` and `javadoc` in NO-SOURCE);
  2. same check as in T007 on the jar of `serde-gson/build/libs/`:
     `Automatic-Module-Name: re.neotamia.nightconfig.serde.gson`;
  3. `./gradlew -q :serde-gson:dependencies --configuration runtimeClasspath | grep -c com.google.code.gson`
     shows `0`;
  4. `./gradlew :serde-gson:generatePomFileForMavenPublication :serde-gson:generateMetadataFileForMavenPublication`
     (names checked by `./gradlew :serde-gson:tasks --all | grep -i generate`), then
     `! grep -rq com.google.code.gson serde-gson/build/publications/` (FR-003; look for the group,
     the name `serde-gson` already contains `gson`);
  5. `./gradlew :serde-gson:tasks --all | grep -q gsonUpperBound`, and
     `./gradlew :serde-gson:check --dry-run | grep -q ':serde-gson:gsonUpperBound'`;
  6. `grep -q 'gsonUpperBound' .github/workflows/test.yml`.

  **Commit (T008 and T009)**: `build(serde-gson): add the Gson engine module and the serde test kit`.

### Error path (contract key-access § 6, R11)

- [X] T010 Write `core/src/test/java/re/neotamia/nightconfig/core/serde/SerdeExceptionPathTest.java`
  (data-model `SerdeException.configPath`):
  - `new SerdeException("m", cause, List.of("a", 1, "b")).getConfigPath()` is `["a", 1, "b"]`,
    and the returned list is not modifiable (`UnsupportedOperationException`);
  - the list passed is copied (modifying it afterwards changes nothing);
  - an element neither `String` nor `Integer` → `IllegalArgumentException` (P2);
  - `new SerdeException("m")` and `new SerdeException("m", cause)`: `getConfigPath()` empty (P1);
  - `new SerdeAssertException("m", List.of("x"))` (package-private constructor: the test is in the
    package `re.neotamia.nightconfig.core.serde`): `getConfigPath()` is `["x"]`, `getMessage()`
    is `"m"`; the existing constructors give an empty path.

  **Expected red**: `./gradlew :core:compileTestJava` fails on the three-argument constructor
  and on `getConfigPath`.
- [X] T011 In `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeException.java`, add
  a private final field `configPath`, the public constructor
  `SerdeException(String message, Throwable cause, List<?> configPath)` and
  `public @NotNull List<Object> getConfigPath()`, with Javadoc (P1, P2). The existing constructors
  set an empty list (data-model `SerdeException.configPath`). In
  `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeAssertException.java`,
  add the package-private constructor `SerdeAssertException(String message, List<?> configPath)`.
  Nothing else changes (constitution I, E7).
  **Done when**: `./gradlew :core:test japicmp` (japicmp without break). Depends on T010.
  **Commit (T010 and T011)**: `feat(core): let serde errors carry the config path`.

### Shared test tooling (R17)

- [X] T012 Write `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/ConfigAssertionsTest.java`:
  - `assertSameConfig(expected, actual)` succeeds on two equal configurations (nested
    sections, lists of sections); fails, with a message that gives the path of the difference,
    on: keys in another order, different value, same value of another class (`1` in
    `Integer` against `1L`), sub-section against dictionary;
  - `assertNoClassesFrom(config, String... packagePrefixes)` fails if a value, at any
    depth (sections, lists), is of a class whose name starts with one of the
    prefixes; the test proves it with a local class and the prefix of its own package (no
    dependency on Gson nor on Jackson);
  - `Formats.all()` returns the four formats of R17, and `Formats.commented()` those that accept
    comments (`supportsComments()`).

  **Expected red**: `./gradlew :test-serde:test` fails at compilation (`ConfigAssertions`,
  `Formats` absent).
- [X] T013 Create `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/Formats.java` and
  `ConfigAssertions.java` (public static methods, short Javadoc) for T012. The comparison
  walks `UnmodifiableConfig.entrySet()` in order, descends into the `UnmodifiableConfig` and the
  `List`, compares the classes of the scalars.
  **Done when**: `./gradlew :test-serde:test`. Depends on T012.
- [X] T014 Create the equivalence models in
  `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/model/` (R17), all with public
  fields or as records, with a no-argument constructor, `equals` and `hashCode`:
  `Scalars` (`boolean`, `int`, `long`, `float`, `double`, `String`, the same in wrappers,
  `BigInteger` and `BigDecimal`),
  `Mode` (enum), `Nested` (a section `Scalars` and a `Mode`), `Base` / `Derived` (inheritance:
  fields in both classes), `Point` (record), `Collections` (`List<String>`, `List<Point>`,
  `List<Nested>`, `Map<String, Integer>`, `Map<String, Nested>`, `Map<String, Object>` whose
  values are an `Integer`, a `Long` outside the range of an `int`, a `Double` and a `String`),
  `Holder` (a field of each previous model). Plus `Models.all()`, which returns a filled
  instance of each model with values distinct from those of the constructor, and `Models.blank(Class)`,
  an instance with the values of the constructor.
  **Done when**: `./gradlew :test-serde:build`. Depends on T013.
  **Commit (T012 to T014)**: `test(serde): add shared models and config assertions for engine tests`.

**Checkpoint**: `./gradlew test-everything japicmp --continue` without new failure (T002). US1 can
start; the `core` chain of US3 (T028 to T030) too, in parallel, in another worktree.

---

## Phase 3: User Story 1 - Convert with Gson (Priority: P1) 🎯 MVP

**Goal**: `GsonSerdeEngine` writes and reads all the models like the default engine, in every
format, at both bounds of Gson, with errors of the fork that carry their path.

**Independent Test**: `./gradlew :serde-gson:check` (bounds 2.10.1 and 2.15.0).

- [X] T015 [US1] Create
  `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/AbstractEngineEquivalenceTest.java`
  (FR-031, SC-001): abstract JUnit class, abstract methods `ConfigSerializer engineSerializer()`
  and `ConfigDeserializer engineDeserializer()`. Reference: `ObjectSerializer.standard()` and
  `ObjectDeserializer.standard()`. Parameterised tests on `Formats.all()` × `Models.all()`:
  - (a) `serializeFields(model, format.createConfig())` by the engine and by the reference:
    `assertSameConfig`, then `assertNoClassesFrom(config, "com.google.gson.", "tools.jackson.")`
    (US1-1, FR-011, FR-016);
  - (b) same thing with `serialize(model, format::createConfig)`;
  - (c) the configuration written by the engine, read back by `deserialize(config, type)`, is equal to
    the model (US1-2);
  - (d) read back by `deserializeFields(config, Models.blank(type))`: equal to the model (US1-2,
    FR-018);
  - (e) for `Point`: `deserializeToRecord(config, Point.class)` equal (FR-017);
  - (f) typed access: configuration of the format with `new SerdeContext(engine, engine)` attached;
    `setTyped("m", model)` then `getTyped("m", type)` equal, and for a `List<Point>`,
    `getTyped("l", listPointType)` equal, with a local `ParameterizedType` (US1-6, FR-005);
  - (g) round trip through the text: the configuration written by the engine is written by the format
    (`format.createWriter().writeToString(config)`), read back by `format.createParser().parse(text)`,
    then read by the engine: equal to the model. This case catches the type drifts at read back
    (`Float` read back as `Double`, `Integer` as `Long`) that cases (c) and (d), in memory, do
    not see.

  Add `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/DefaultEngineEquivalenceTest.java`,
  which extends it with the default engine: check of the mechanics of the suite.
  **Done when**: `./gradlew :test-serde:test` (the subclass of the default engine passes).
  Depends on T014.
- [X] T016 [US1] Write
  `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonEquivalenceTest.java`, which extends
  the suite with `GsonSerdeEngine.of(new Gson())`.
  **Expected red**: `./gradlew :serde-gson:compileTestJava` fails (`GsonSerdeEngine` absent).
  Depends on T015.
- [X] T017 [US1] Write
  `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonConversionTest.java` (contract
  engine-modules G1 to G3, G5; data-model `Instance.nulls`, `Instance.numbers`):
  - rename `@SerializedName("display-name")`: key written and read back under this name (US1-4);
  - adapter `TypeAdapter<Color>` registered on the `Gson` (writes `"#RRGGBB"`): used on
    write and on read (US1-5);
  - factory `TypeAdapterFactory` registered on the `Gson` (for example, all the classes that
    implement an interface `Named` are written by their name): used in both directions (FR-010);
  - `Map<Integer, String>`: written with text keys (`"1"`, `"2"`), read back equal (E13; the default
    engine raises a `SerdeException`, documented gap);
  - numbers (G3, FR-014): fields `int`, `long`, `short`, `byte`, `float`, `double` written in
    `Integer`, `Long`, `Short`, `Byte`, `Float`, `Double`; a `Map<String, Object>` read back keeps
    `Integer`, `Long`, `BigInteger` and `Double` as they are in the configuration; `3.0` towards an
    `int` gives `3`, `3.5` towards an `int` raises `SerdeException` (E10); `BigInteger` and `BigDecimal`
    written as `String` like the default engine, and read back (R4); a `char` field written as `String`
    (E12);
  - nulls (FR-013, E9): with a `Gson` without `serializeNulls`, a null field gives, in JSON, the same
    entry as the default engine; in TOML, a `SerdeException` like the default engine;
  - order (FR-016): `Derived` writes the fields of `Derived` then those of `Base`, like the default
    engine;
  - output options (`setPrettyPrinting()`, `disableHtmlEscaping()`) without effect on the
    configuration;
  - the supplied instance is not modified (G1): after use, `gson.toJson(objectWithNullField)`
    still does not write the null field;
  - `serialize("x", supplier)` returns `"x"`; `serialize(List.of(point), supplier)` returns an
    `ArrayList` of `Config` created by `supplier` (S1).

  **Expected red**: `./gradlew :serde-gson:compileTestJava` fails (`GsonSerdeEngine` absent).
- [X] T018 [US1] Create `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/JsonTreeConverter.java`
  (package-private; R4, contract engine-modules G2):
  - `Object toConfigValue(JsonElement, Supplier<? extends Config> sectionFactory, List<Object> path)`
    for the root, and the writing of the members of a `JsonObject` into an existing `Config` (with
    `config.createSubConfig()` for the nested sections);
  - `JsonElement toTree(Object configValue, List<Object> path)`;
  - check `configFormat().supportsType(...)` of each scalar and of `null`: otherwise
    `SerdeException` with the path and the class (E9); value without a JSON representation → same (E2);
  - normalization of the numbers (R4, R5): a `Number` of a class other than the eight standard
    classes goes through `new BigDecimal(n.toString())`; no reference to a class of
    `com.google.gson.internal` (conventions, JPMS).

  Plan from now on two hooks with no effect for the moment, used by T040:
  on write, before each member, a call "replace the value at this path?"; on read,
  "omit the entry at this path?".
  **Done when**: `./gradlew :serde-gson:compileJava`.
- [X] T019 [US1] Create `ExactNumberStrategy.java` (`ToNumberStrategy`) and `IntegralNumbers.java`
  (`TypeAdapterFactory`) in `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/`
  (package-private; R5; data-model `Instance.numbers`). `IntegralNumbers` applies only if
  the delegate adapter is identical (`==`) to that of `new Gson().getAdapter(type)`; the lossless
  check is taken over from the rule of `RiskyNumberDeserializer` (without depending on this
  package-private class).
  **Done when**: `./gradlew :serde-gson:compileJava`. Depends on T018.
- [X] T020 [US1] Create `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/GsonSerdeEngine.java`
  (contract engine-modules § 2; data-model `GsonSerdeEngine.gson`, `GsonSerdeEngine.metadata`
  (created here, used in T040)):
  - `of(Gson)`, `builder(Gson)` with `build()` (the option `namingStrategy` arrives in T038),
    `serdeContext()`;
  - derived instance by `gson.newBuilder()`: `serializeNulls()`, `setObjectToNumberStrategy` and
    `setNumberToNumberStrategy(new ExactNumberStrategy())`, `registerTypeAdapterFactory(IntegralNumbers)`,
    `disableJdkUnsafe()` (E1) (data-model `Instance.nulls`, `Instance.numbers`,
    `Instance.construction`, `Instance.rest`);
  - `serialize`, `serializeFields`, `deserialize`, `deserializeToRecord` by
    `toJsonTree(source, source.getClass())`, `fromJson(tree, type)` and `JsonTreeConverter`;
    `deserializeFields` temporarily raises `UnsupportedOperationException` (replaced in T022);
  - any exception other than `SerdeException` → `SerdeException` with the exception as cause, empty
    path for the moment (completed in T025).

  Class Javadoc: construction, context, Gson range, list of the imposed settings. Also create
  `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/package-info.java` (Javadoc of the package:
  Gson engine, Gson provided by the environment, range 2.10.1 to 2.15.0), now that there is a
  public class to document.
  **Done when**: `./gradlew :serde-gson:test --tests '*GsonConversionTest*'` succeeds (lower bound;
  both bounds are checked in T026). Depends on T016, T017 and T019.
- [X] T021 [US1] Write
  `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonExistingObjectTest.java` (G4,
  FR-018):
  - object with fields `a = 1`, `b = 2`, configuration `{a = 10}`: after `deserializeFields`, `a = 10`
    and `b = 2` (US1-3);
  - class `Node { int value; Node child; }`, configuration with a `child`: the destination is
    filled, `child` is a new object distinct from the destination;
  - destination of a type handled by a Gson adapter → `SerdeException`;
  - cases (d) of `GsonEquivalenceTest`.

  **Expected red**: `./gradlew :serde-gson:test --tests '*GsonExistingObjectTest*'` fails
  (`UnsupportedOperationException`).
- [X] T022 [US1] Create `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/ExistingInstanceReader.java`
  (package-private, R8) and plug `GsonSerdeEngine.deserializeFields` onto it: Gson instance per
  call with a one-shot `InstanceCreator`; no-argument constructor afterwards; user adapter for
  the type of the destination → `SerdeException`.
  **Done when**: `./gradlew :serde-gson:test --tests '*GsonExistingObjectTest*' --tests '*GsonEquivalenceTest*'`
  succeeds (lower bound; both bounds in T026). Depends on T021.
- [X] T023 [US1] Write `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonErrorTest.java`
  (G6, FR-012, FR-015, FR-017, SC-003). For each case: the exception is a `SerdeException`, its
  cause is an exception of `com.google.gson` (or that of the adapter), and `getConfigPath()` is
  the expected path:
  - field of an interface type, then abstract class, then class without a no-argument constructor
    (E1): path `["inner"]`, message that names the type (US1-7);
  - `"abc"` towards an `int` in a section: `["section", "port"]` (US1-7);
  - error in a list: `["servers", 1, "port"]`;
  - unknown constant (including a constant renamed by `@SerializedName`): field path, and the
    message lists the accepted names (FR-015);
  - `LocalDate` value in a TOML configuration read into a `LocalDate` field: path and
    `java.time.LocalDate` in the message (E2);
  - write of a field whose adapter raises an `IllegalStateException`: field path.

  **Expected red**: `./gradlew :serde-gson:test --tests '*GsonErrorTest*'` fails (empty paths,
  unknown constant read as `null`, class without constructor constructed).
- [X] T024 [US1] Create `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/StrictEnums.java`
  (package-private `TypeAdapterFactory`, R9) and register it in the derived instance
  (data-model `Instance.enums`). The accepted names are those `toJsonTree(constant)` writes.
  **Done when**: `./gradlew :serde-gson:compileJava`.
- [X] T025 [US1] Create in `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/`:
  - `GsonFields.java`: the candidate fields of a class (non-synthetic, subclass first),
    their key by `@SerializedName` or `gson.fieldNamingStrategy().translateName`, their alternate
    names and their resolved generic type; reused by T033;
  - `GsonFieldProbe.java`: the probe of research R12, with a copy of the derived instance:
    - write: fresh instance (`fromJson(new JsonObject(), type)`) written with a factory that
      replaces the field adapters by an adapter that writes `null` when it can; the
      keys of the object obtained, in order, are the keys written;
    - read: for **each** candidate key, a call `gson.fromJson(reader, type)` on the
      text `{"<key>": null}` (written by a `JsonWriter`), where `reader` is a subclass of
      `JsonReader` whose `skipValue()` notes `getPath()` then calls `super.skipValue()`; an
      exception raised afterwards is ignored; the key is skipped on read if `$.<key>` was noted;
    - non-instantiable class, or constructor that refuses the default values →
      `SerdeException` that names the class and the limit, with the original exception as cause;
    reused by T033. No call to `Gson.excluder()` (conventions, JPMS);
  - `GsonErrorLocator.java`: diagnostic pass of R11, on write (object) and on read (tree),
    which returns the deepest path where the failure is reproduced, or an empty path.

  In `GsonSerdeEngine`, build the `SerdeException` with this path
  (`SerdeException(String, Throwable, List<?>)`); the message cites the path.
  **Done when**: `./gradlew :serde-gson:test --tests '*GsonErrorTest*'` succeeds (lower bound; both
  bounds in T026). Depends on T023
  and T024.
- [X] T026 [US1] Make the whole module pass at both bounds: `./gradlew :serde-gson:check` (which
  runs `test` and `gsonUpperBound`). Fix the code of the module, never the expectations of the shared
  suite (conventions).
  **Done when**:
  1. the command succeeds, and the reports `serde-gson/build/reports/tests/test/` and
     `serde-gson/build/reports/tests/gsonUpperBound/` count the same number of tests (FR-032);
  2. `! grep -rnE 'com\.google\.gson\.internal' serde-gson/src` finds nothing (JPMS, R18, G10);
  3. `./gradlew build -x test` succeeds (javadoc of the module included).
- [X] T027 [US1] Check the dependencies (US1-8, FR-002, FR-003) and the non-regression.
  1. `./gradlew -q :json:dependencies --configuration runtimeClasspath | grep -c gson` shows `0`.
  2. Redo checks 3 and 4 of T009.
  3. `./gradlew test-everything japicmp --continue`: no new failure (T002).

  **Done when**: the three steps succeed.
  **Commit (T015 to T027)**: `feat(serde-gson): convert objects with Gson`.

**Checkpoint**: US1 works alone: a developer converts with Gson, without the comments nor the
default values of the fork (they arrive in Phase 5).

---

## Phase 4: User Story 3 - Know the keys the engine writes and reads (Priority: P2)

**Goal**: a key access of the same shape for the default engine and Gson, confronted with what
each engine writes and reads.

**Independent Test**: `./gradlew :core:test --tests '*DefaultKeyDescriberTest*'`, then
`./gradlew :test-serde:test :serde-gson:check`.

- [X] T028 [P] [US3] Write `core/src/test/java/re/neotamia/nightconfig/core/serde/DefaultKeyDescriberTest.java`
  (contract key-access K1, K2, K4, K6, K7; data-model `TypeKeys`, `KeyEntry.key`,
  `KeyEntry.writeSkip`, `KeyEntry.readSkip`, `KeyEntry.kind`). Describer obtained by
  `ConfigKeyDescriber.of(ObjectSerializer.builder().withNamingStrategy(NamingStrategy.KEBAB_CASE).build())`:
  - class with `maxHP`, `@SerdeKey("custom")`, `@SerdeConfig(key = "configured")`,
    `@SerdeConfig(comments = "c")` on `userName` (key `user-name`: the strategy applies, rule
    fixed by the prerequisite E4), `transient` field, static field: keys `max-hp`, `custom`,
    `configured`, `user-name`, in declaration order; no static nor `transient` field
    (K4);
  - inheritance: entries of the subclass then of the superclass (K1);
  - `@SerdeSkip` → `ALWAYS` / `ALWAYS`; `@SerdeSkip(IS_NULL)` → `CONDITIONAL` / `CONDITIONAL`;
    `@SerdeSkipSerializingIf(ALWAYS)` → `ALWAYS` / `NEVER`;
    `@SerdeSkipDeserializingIf(IS_MISSING)` → `NEVER` / `CONDITIONAL` (K2);
  - record: one `RECORD_COMPONENT` entry per component, key by the strategy (US3-5);
  - type handled by a `TypeAdapter` registered on the serializer → `Value(ADAPTER)` (US3-4);
    enum → `EnumConstants` with `name()`; `List<String>` → `Value(COLLECTION)`;
    `Map<String, Integer>` → `Value(MAP)`; `String` → `Value(SCALAR)`;
  - exactness (K3): for each described class, the keys written by
    `ObjectSerializer.serializeFields` (on an instance with non-null fields) are exactly the
    entries `writeSkip != ALWAYS`, in the same order;
  - `SerdeContext.builder().build().keyDescriber()` is present; a `SerdeContext` built with
    a test engine that implements only `ConfigSerializer` and `ConfigDeserializer` returns
    `Optional.empty()`, whereas a class without field gives an empty `Section` (US3-6, K6);
  - mixed context: `new SerdeContext(ObjectSerializer.standard(), externalTestEngine)` returns the
    describer of the default engine (write side); `new SerdeContext(externalTestEngine,
    ObjectDeserializer.standard())` returns that of the default engine built from the deserializer
    (contract key-access § 4);
  - no cache (K7): after `serializer.setNamingStrategy(NamingStrategy.SNAKE_CASE)`, the same
    describer and a new call of `keyDescriber()` return `max_hp`; after
    `context.registerTypeAdapter(adapter)`, the type of the adapter becomes `Value(ADAPTER)`.

  **Expected red**: `./gradlew :core:compileTestJava` fails (`ConfigKeyDescriber`, `TypeKeys`,
  `KeyEntry`, `keyDescriber` absent). Depends on T011.
- [X] T029 [US3] Create in `core/src/main/java/re/neotamia/nightconfig/core/serde/` the public
  types of contract key-access § 1 to § 3: `ConfigKeyDescriber.java` (the static method `of` returns
  `Optional.empty()` for the moment), `TypeKeys.java` (sealed interface and its three records, with
  defensive copy and refusal of `null`; data-model `TypeKeys.Section`, `TypeKeys.EnumConstants`,
  `TypeKeys.Value`), `KeyEntry.java` (record and its two enums; data-model
  `KeyEntry.javaName`, `KeyEntry.kind`, `KeyEntry.key`, `KeyEntry.alternateKeys`,
  `KeyEntry.valueType`, `KeyEntry.writeSkip`, `KeyEntry.readSkip`, `KeyEntry.field`). Complete Javadoc,
  taken over from the contract.
  **Done when**: `./gradlew :core:compileJava`. Depends on T028.
- [X] T030 [US3] Create `core/src/main/java/re/neotamia/nightconfig/core/serde/DefaultKeyDescriber.java`
  (package-private, contract K4 and K7), complete `ConfigKeyDescriber.of` (K6), and add
  `keyDescriber()` to `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeContext.java`
  (contract § 4, Javadoc). The describer reads `ObjectSerializer.namingStrategy` and
  `applyTransientModifier` (same package) and keeps nothing in cache (K7). To know whether a type is
  a section, add to `core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectSerializer.java`
  the package-private method
  `@Nullable ValueSerializer<?, ?> findValueSerializerForClass(Class<?> valueClass, SerializerContext ctx)`,
  with Javadoc: same search order as `findValueSerializer` (general providers, then
  class serializers, then default provider), `null` if nothing fits; no existing line
  changes (E7, plan "Complexity Tracking"). The context is
  `new SerializerContext(serializer, InMemoryFormat::defaultInstance, Config::inMemory)`. From an
  `ObjectDeserializer` alone, it uses `findValueDeserializer` (`protected`, same package) with an
  empty `Config` as witness value.
  **Done when**: `./gradlew :core:test japicmp`. Depends on T029.
  **Commit (T028 to T030)**: `feat(core): describe the keys an engine writes and reads`.
  **Log**: `:core:test` passes (656 tests, 17 of them in `DefaultKeyDescriberTest`, no failure) and
  `japicmp` reports no break. The describer of a deserializer alone classifies the shape of a type from its
  class (an enum, a collection, a dictionary, an array, a scalar, otherwise a section), because a
  deserializer is looked up with a value rather than with a class (deviation below). The exactness
  case writes into a `LinkedHashMap`-backed configuration: the rule of K1 is the write order, and
  the dictionary of the suite must not depend on `nightconfig.preserveInsertionOrder`.
- [X] T031 [US3] Create
  `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/AbstractKeyConformanceTest.java`
  (K3, FR-023, SC-004): abstract methods `ConfigSerializer engineSerializer()`,
  `ConfigDeserializer engineDeserializer()`, `ConfigKeyDescriber describer()`,
  `List<Object> extraSamples()` (instances specific to the engine: renames, alternate names,
  exclusions, adapters). For each model of `Models.all()` and each sample:
  - the keys written are the entries `writeSkip != ALWAYS`, in order;
  - for each alternate name: a configuration that has only this name is read back, and the value
    arrives in the field;
  - an entry `readSkip = ALWAYS`: its value in the configuration does not arrive in the field;
  - a field `Value(ADAPTER)` is written as a single value (not a `Config`);
  - for an `EnumConstants`, each written name is the one the engine writes for this constant.

  Add `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/DefaultEngineKeyConformanceTest.java`
  (default engine, `ConfigKeyDescriber.of`): it must pass from the start; a failure reveals a defect
  of T030 or of the suite.
  **Done when**: `./gradlew :test-serde:test`. Depends on T030.
- [X] T032 [US3] Write in `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/`:
  - `GsonKeyConformanceTest.java`, which extends the suite with a `GsonSerdeEngine` and Gson
    samples;
  - `GsonKeyAccessTest.java` (US3-1 to US3-3, US3-5; research R12): `@SerializedName` and
    `FieldNamingPolicy.UPPER_CAMEL_CASE` on the supplied `Gson` → keys of Gson; `transient` →
    `ALWAYS` / `ALWAYS`; with `excludeFieldsWithoutExposeAnnotation()`, `@Expose(serialize = false)`
    → `ALWAYS` / `NEVER`; `@SerializedName(value = "a", alternate = {"b", "c"})` → `["b", "c"]`;
    type of an adapter registered on the `Gson` → `Value(ADAPTER)` (US3-2); enum with
    `@SerializedName` → written names, not the Java names (US3-3); record (US3-5); a class Gson
    cannot describe (`java.time.LocalDate` without adapter) → `SerdeException`;
  - exclusions observed by the probe (R12), without `Gson.excluder()`: an `ExclusionStrategy` of
    the user that discards a field by its name → `ALWAYS` / `ALWAYS`; `@Since(2.0)` with
    `setVersion(1.0)` → `ALWAYS` / `ALWAYS`; `excludeFieldsWithModifiers(Modifier.STATIC)`: a
    `transient` field becomes a key (`NEVER` / `NEVER`); a class that has only a constructor with
    arguments, without `InstanceCreator` → `SerdeException` that names the limit of the probe (E1); with
    an `InstanceCreator` registered → described; a record whose canonical constructor calls
    `Objects.requireNonNull` on a `String` component → `SerdeException` that names the limit of the
    probe (R12, limit b);
  - read probe without false `readSkip = ALWAYS` (R12): an `Object` field and a
    `JsonElement` field → `readSkip = NEVER` (their built-in adapters come before any factory of
    the user); a field annotated `@JsonAdapter` → `NEVER` (its adapter does not go through the
    factories); a record `record R(int a, String b, int c)` → `NEVER` for the three components
    (a `null` towards a primitive component raises an exception in mid-read); each case
    confirmed by the conformance (a configuration that carries the key is indeed read into the field);
  - mixed context: `new SerdeContext(ObjectSerializer.standard(), gsonEngine)` returns the
    describer of the default engine, `new SerdeContext(gsonEngine, ObjectDeserializer.standard())`
    that of Gson (contract key-access § 4);
  - one case for `FieldNamingStrategy.alternateNames`: a test strategy that declares a public method
    `alternateNames(Field)` **without** `@Override` (the file compiles against 2.10.1 and
    2.15.0); `assumeTrue` that `FieldNamingStrategy` has this method (upper bound only); its
    names appear in `alternateKeys`.

  **Expected red**: `./gradlew :serde-gson:compileTestJava` fails (`GsonSerdeEngine` is not a
  `ConfigKeyDescriber`). Depends on T031.
  **Coverage**: `GsonFieldProbe` had no test before T032 (0 lines of 55, the probe is only reached by
  key access); T032 covers it entirely, the write pass, the read pass and the two limits of R12
  included.
- [X] T033 [US3] Create `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/GsonKeyDescriber.java`
  (package-private, research R12; contract key-access K1 to K3, K5, K7; data-model `GsonSerdeEngine.keys`):
  fields and keys by `GsonFields`, exclusions and write order by `GsonFieldProbe` (T025),
  classification by comparison of adapter class with `new Gson()`, names of the constants by
  `toJsonTree`, `alternateNames` by reflection. Make `GsonSerdeEngine` implement `ConfigKeyDescriber`
  (delegation, concurrent cache).
  **Done when**: `./gradlew :serde-gson:check` succeeds (two bounds), and the `grep` of T026 (JPMS)
  finds nothing. Depends on T032.
  **Commit (T031 to T033)**: `feat(serde-gson): describe the keys Gson writes and reads`.
  **Log**: `:test-serde:test` counts 224 tests, and `:serde-gson:check` 308 tests at each bound
  (`test` and `gsonUpperBound`), no failure. The skip counts differ by one on purpose: the
  `FieldNamingStrategy.alternateNames` case is skipped at 2.10.1 (23 skips) and runs at 2.15.0 (22),
  which is what the task asks. `GsonFieldProbe` is covered by these tests: 38 of its 46 lines of the
  lower bound, the other eight being the guards of the probe (a write that throws, an instance the
  probe cannot build, an adapter that refuses to read) and its unreachable
  `UnsupportedOperationException`.

**Checkpoint**: US3 shippable for the default engine and Gson (SC-004 partial; Jackson in
Phase 6).

---

## Phase 5: User Story 2 - Metadata and naming strategy of the fork with all engines (Priority: P1)

**Goal**: `@SerdeComment`, `@SerdeDefault` and `@SerdeAssert` applied identically with Gson;
naming strategy of the fork applicable to Gson; key annotations of the default engine refused
with their equivalent.

**Independent Test**: `./gradlew :core:test --tests '*metadata.SerdeMetadataTest*'` then
`./gradlew :serde-gson:check`.

- [X] T034 [US2] In `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/`:
  - `model/MetadataModel.java` (and its classes): public fields that combine several
    `@SerdeComment`; `@SerdeDefault` with supplier in the class (instance method) and in
    another class (static method), conditions `IS_MISSING`, `IS_NULL`, `IS_EMPTY`, phases
    `SERIALIZING`, `DESERIALIZING`, `BOTH`; `@SerdeAssert(NOT_NULL)`, `NOT_EMPTY` and `CUSTOM`;
    `@SerdeConfig(comments, defaults, asserts)` without `key`; a `maxHP` field; a commented nested
    section; a `List` of commented sections; an `int` field with a `@SerdeDefault(IS_EMPTY)`
    for an empty string (value that the default engine does not convert);
  - `AbstractMetadataEquivalenceTest.java` (SC-005, contract metadata-layer M1 to M4, M7): abstract
    methods `SerdeContext engineContext(NamingStrategy)` and `boolean reportsPaths()` (does the
    tested engine fill `getConfigPath()`? `false` for the default engine, P1); reference:
    default engine with the same strategy (`SerdeContext.builder().withNamingStrategy(...)`).
    Cases, on `Formats.commented()` and in kebab-case: identical comments (US2-1); default
    values identical under each condition and each phase, on write and on read, new
    object and existing object (US2-2); same keys (`max-hp`) (US2-4); assertions (US2-3), for a
    top-level field **and** for a field of a nested section, on write and on
    read: with both engines, the cause chain contains a `SerdeAssertException`, and the
    first of each chain has the same message (the default engine wraps it in a
    `SerdeException` for a nested section, the layer does not: M3, M7); if `reportsPaths()`, the
    `getConfigPath()` of the exception raised by the tested engine is the path of the entry.
  - `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/DefaultEngineMetadataEquivalenceTest.java`:
    the suite with the default engine and `reportsPaths() == false` (check of the mechanics).

  **Done when**: `./gradlew :test-serde:test`. Depends on T031.
  **Log**: `:test-serde:test --rerun-tasks` exit 0, 331 tests (24 skipped, those of the existing
  suites), of which 75 in `DefaultEngineMetadataEquivalenceTest` (3 commented formats: TOML, YAML,
  HOCON).
- [X] T035 [P] [US2] Write, in `core`:
  - `core/src/test/java/re/neotamia/nightconfig/core/serde/metadata/NaiveEngine.java`: test engine
    of the package `re.neotamia.nightconfig.core.serde.metadata` (public API only), which writes
    and reads the public fields by reflection, under the keys of `ConfigKeyDescriber.of(serializer)`,
    without reading any annotation, and follows the protocol of contract metadata-layer § 4;
  - `core/src/test/java/re/neotamia/nightconfig/core/serde/metadata/SerdeMetadataTest.java`: on a
    local model equivalent to `MetadataModel` (a test of `core` does not depend on `test-serde`),
    `NaiveEngine` + `SerdeMetadata` gives the same comments and default values as
    `ObjectSerializer.standard()` / `ObjectDeserializer.standard()`, and assertion errors
    equivalent in the sense of M7 (same message for the first `SerdeAssertException` of the cause
    chain, top-level field and nested field), the layer raising a `SerdeAssertException`
    with its path (M1 to M4, M7); a model where the field that holds a nested section and a field
    of that section both fail their `@SerdeAssert` on read: the first error is the nested field's,
    with the default engine and with the engine under test (M3, M7);
    `@SerdeConfig` replaces the `@SerdeComment` (M1); `IS_EMPTY` on an empty string towards an `int`
    never converts the string (M2); record written with comments and default values, record
    read without (E3, M5); alternate name present in place of the key (M8, with a test describer
    that declares an alternate name); a `SerdeException` of `describe` is surfaced with the path of
    the section in front (M9).

  **Expected red**: `./gradlew :core:compileTestJava` fails (`SerdeMetadata`, `WritePlan`,
  `ReadPlan` absent). Depends on T030 (no T034: other module).
  **Log**: red observed, `:core:compileTestJava` fails with `cannot find symbol` on
  `SerdeMetadata`, `WritePlan` and `ReadPlan` (28 errors).
- [X] T036 [US2] Create in `core/src/main/java/re/neotamia/nightconfig/core/serde/`:
  `SerdeMetadata.java`, `WritePlan.java`, `ReadPlan.java` (public, contract metadata-layer § 1 to § 3)
  and `MetadataWalker.java` (package-private: walk M6). Reuse the package-private methods
  of `AnnotationProcessor` (`getSerdeComment`, `resolveSerdeConfigComment`,
  `createSerdePhaseEnumMapEnumMap`, `resolveConfigDefaultProvider`, `resolveAssertPredicate`,
  `resolveSerdeConfigAssertPredicate`) and `Util.isEmpty`, without modifying them (data-model
  `SerdeMetadata.describer`, `WritePlan.replacements`, `WritePlan.comments`, `ReadPlan.omitted`, `ReadPlan.asserted`).
  Assertions: `SerdeAssertException(message, path)` (T011).
  **Done when**: `./gradlew :core:test japicmp`. Depends on T035.
  **Log**: `:core:test japicmp --rerun-tasks` exit 0, 688 tests, 19 in `SerdeMetadataTest`. One red
  on the way: the default engine reads a null value (`NULL_OBJECT`) as `null` before it checks the
  assertion, then takes it for a missing key, so its message ends with
  ` (implied by its missing key, skipped on save)` (`DeserializerContext.deserializeFields`). M3
  asks for the same message, so the layer adds the same suffix for a null value without default.
  Sets: the metadata of sections read into a collection that is neither a list nor an array cannot
  be paired with the entries of the configuration; `complete` raises a `SerdeException` at the path
  rather than apply it to the wrong element (only when a section of that collection has metadata).
  **Commit (T034 to T036)**: `feat(core): apply serde metadata annotations with any engine`.
- [X] T037 [US2] Write in `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/`:
  - `GsonMetadataTest.java`: extends `AbstractMetadataEquivalenceTest` with
    `GsonSerdeEngine.builder(new Gson()).namingStrategy(s).build().serdeContext()`;
  - `GsonNamingBridgeTest.java` (FR-042): `maxHP` → `max-hp` with the bridge, and `max-h-p` with
    `FieldNamingPolicy.LOWER_CASE_WITH_DASHES` (US2-4); `@SerializedName` wins over the bridge
    (US2-5); `@SerdeConfig(comments = …)` on `userName` gives `user-name`, like the fixed default
    engine (E4); `GsonNamingBridge.of(s)` set by the user on their `GsonBuilder` gives the same
    keys as the option of the builder; US2-6 and SC-005: a TOML file written by the default
    engine in kebab-case (`TomlFormat.instance().createWriter().writeToString(...)`) is read back by
    `TomlFormat.instance().createParser()`, read by Gson with the bridge, rewritten by Gson: same keys
    in the same order, same values, no unrecognized key;
  - `GsonForbiddenAnnotationsTest.java` (FR-019, contract engine-modules § 4, SC-003): for each
    row of the table, Gson column, a class whose field carries the annotation: `describe` and
    `serializeFields` raise a `SerdeException` whose message contains the equivalent
    (`@SerializedName`, `transient`, `@Expose(serialize = false)`, `@Expose(deserialize = false)`,
    `no equivalent`) and whose `getConfigPath()` is the path of the field in question (nested section
    included); `@SerdeConfig` that carries only `comments`, `defaults` or `asserts`: accepted.

  **Expected red**: `./gradlew :serde-gson:compileTestJava` fails (`namingStrategy`,
  `GsonNamingBridge` absent). Depends on T034 and T036.
  **Log**: red observed, `cannot find symbol` on `namingStrategy(NamingStrategy)` and
  `GsonNamingBridge`. Added, on the decision of the review: `GsonMetadataLimitsTest` pins the known
  gaps (metadata of a class the probe cannot describe not applied; a `Set` of sections with
  metadata refused on read at its path; comments of a list of sections at the root not placed),
  and `SerdeMetadataTest` pins the last two in `core`.
- [X] T038 [US2] Create `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/GsonNamingBridge.java`
  (public, contract G9, data-model `GsonNamingBridge.strategy`) and add
  `Builder.namingStrategy(NamingStrategy)` to `GsonSerdeEngine` (data-model `Instance.naming`).
  **Done when**: `./gradlew :serde-gson:test --tests '*GsonNamingBridgeTest*'` succeeds (lower
  bound; both bounds in T040), except the US2-6 case if it depends on T040. Depends on T037.
  **Log**: 6 of 7 green; `aSerdeConfigWithoutKeyFollowsTheStrategyLikeTheDefaultEngine` needs the
  comments of T040 (and its model had to be public for the default engine to read it).
- [X] T039 [US2] In `GsonKeyDescriber.java`, raise the errors of FR-019 (contract engine-modules
  § 4, Gson column; key-access K5: path `[key of the field]`).
  **Done when**: `./gradlew :serde-gson:test --tests '*GsonForbiddenAnnotationsTest*'` succeeds
  for the `describe` cases (lower bound; both bounds in T040). Depends on T038.
  **Carried from the second review**: an error of the probe carries an empty `getConfigPath()` even
  when one member is to blame (`GsonKeyAccessTest.BrokenHolder`: a field adapter that refuses to
  write). The probe has the candidate key when it fails on read, and could give the path; this task
  adds the paths of the annotations, so it adds that one too, with a test.
  **Log**: the 12 `describe` cases and the probe path green (13 of 38); the conversion cases wait
  for T040. The probe writes the fresh instance again through a `JsonWriter` that notes the key of
  the member of the root being written, so `BrokenHolder` fails at `[broken]`
  (`aFieldThatRefusesTheProbeIsNamedInThePath`). The FR-019 refusal is a subclass of
  `SerdeException` (`DefaultEngineAnnotations.Refusal`), so that the engine tells it apart (T040).
- [X] T040 [US2] Integrate the layer in `GsonSerdeEngine` (contract metadata-layer § 4, G7;
  data-model `GsonSerdeEngine.metadata`): `planWrite`, replacement in place in
  `JsonTreeConverter` (the replacement is converted by `serialize` of the engine with the declared type of the
  field), `applyComments`; `planRead` / `planReadInto`, omissions during the building of the tree,
  `complete`. The paths of the layer and those of the converter are the same (keys of
  `KeyEntry.key`).
  **Done when**: `./gradlew :serde-gson:check` succeeds (two bounds), the `grep` of T026 (JPMS) finds
  nothing, then `./gradlew test-everything japicmp --continue` without new failure. Depends on
  T039.
  **Commit (T037 to T040)**: `feat(serde-gson): apply the fork's metadata and naming strategy with Gson`.
  **Log**: a first integration made 10 existing tests red (`GsonErrorTest` l. 313, 326, 339, 398,
  508, 742, 1021, 1032; `GsonConversionTest` l. 690, 1882): the layer surfaced every refusal of
  the describer (M9), so a class the probe cannot instantiate no longer converted with the error
  and path of Gson. Decision of the review (option A): the engine gives the layer a describer that
  lets the FR-019 refusals through and answers the other refusals as an opaque value, kept in the
  `unreadable` set so a type is probed once; contract M9 and G7 amended, with the known gap. The
  replacement of a default value is converted from the tree Gson writes for the declared type of
  the field (`Decisions.replacementTree`, beside the existing `replacementFor`, which an existing
  test uses). `:serde-gson:check --rerun-tasks` exit 0: `test` 931 tests (46 skipped),
  `gsonUpperBound` 931 tests (42 skipped); the JPMS grep finds nothing.
- [X] T041 [P] [US2] Document the Gson module (FR-033, SC-007):
  - `README.md`: new section "Gson engine" after "SerdeContext: Type-Aware Config
    Operations": dependency `re.neotamia.night-config:serde-gson` and Gson provided by
    the environment (addition of Gson outside Minecraft); table of the Gson versions and of the Minecraft
    versions (range 2.10.1 to 2.15.0, spec); build and attach the context
    (`GsonSerdeEngine.of`, `builder(...).namingStrategy(...)`, `serdeContext()`,
    `config.setSerdeContext`); `GsonNamingBridge`; table of the annotation equivalences (contract
    engine-modules § 4); imposed settings (R10); known gaps: key missing without default value,
    `char` written as a string (E12), dictionary with non-textual keys written with text keys instead
    of the error of the default engine (E13), native dates (E2), numeric string accepted for
    a number, records read without metadata (E3), classes without a usable no-argument constructor
    refused without `InstanceCreator` (E1), polymorphism out of
    scope; limits of key access (R12): `describe` must create a fresh instance, therefore
    a class without a usable constructor, or whose constructor refuses the default values
    (record with `requireNonNull` in its canonical constructor), cannot be described, nor
    enter a schema generated by NTConfig, as long as an `InstanceCreator` does not return a
    valid instance; Gson can be a named module (NeoForge, Forge): the module requires no
    `--add-exports` (R18);
  - `README.md`, sub-section "Using another serialization engine": replace the example
    `GsonSerializer` / `GsonDeserializer` by `GsonSerdeEngine` (E11);
  - `README.md`, "Modules and Dependencies": lines `serde-gson` (then `serde-jackson` in T051);
  - `CONTRIBUTING.md`: section "Raising the supported Gson version", procedure of R3.

  **Done when**: `grep -q GsonSerdeEngine README.md && ! grep -q 'new GsonSerializer' README.md && grep -q 'gsonUpperBound' CONTRIBUTING.md`.
  **Commit**: `docs(serde-gson): document the Gson engine`. Depends on T040.
  **Log**: the `Done when` command exits 0. Also documented, next to the limits of R12, on the
  decision of the review of T040: the metadata of a class the probe cannot describe is not
  applied, a `Set` of sections with metadata is refused on read, the comments of a list of
  sections at the root of a write are not placed (pinned by `GsonMetadataLimitsTest`); and the
  gaps E15 (`NaN`) and E16 (decimal towards `float`). The Gson details already in "Using another
  serialization engine" (written in Phase 3) stay where they are.
  **Review of Phase 5 (blocking)**: below a class the probe cannot describe, the opaque value
  hid every annotation of the fork, FR-019 included (`record Strict(String name, Forbidden f)`
  with `@SerdeKey` in `Forbidden` was written under the wrong key). Red observed first: 4 cases of
  `GsonMetadataLimitsTest` accepted in silence. Fix: `DefaultEngineAnnotations.refuseBelow` walks
  the declared field types of such a class, without instance, and refuses an FR-019 annotation
  with its equivalent and a metadata annotation with a message that says Gson cannot apply it, at
  the path of the field; a class without annotation of the fork converts as before (the 10
  existing tests stay green). Nits: a `Refusal` is never kept in `unreadable` (`readFields`); the
  write walk skips primitive arrays and builds no path for a scalar element; every element of
  `@SerdeConfig(skip...)` is inspected (the blank key test is already the one of
  `resolveSerdeConfigKey`); `planReadInto` Javadoc; contract M2 (validation at plan time), M9, G7
  and README corrected. `:core:test japicmp :test-serde:test :serde-gson:check --rerun-tasks`
  exit 0: core 690, test-serde 331, serde-gson 934 at each bound.
  **Second review of Phase 5 (blocking)**: the walk of the declared types refused fields Gson does
  not bind (`transient`, `static`, `@Expose`, exclusion strategies) or whose value an adapter owns
  (`@JsonAdapter`, `registerTypeAdapter`), and missed the runtime class of a value on write
  (`Object o = new Forbidden()`). Red observed first: 9 cases of `GsonMetadataLimitsTest`. Fix:
  `UndescribedSections` gives the layer the section of the fields Gson binds, observed in each
  direction without instance (a recording exclusion strategy added last; `GsonFields.isKey` when
  the adapter cannot be built); a bound field with an annotation of the fork is refused (the
  reason of the describer in the message), a field with `@JsonAdapter` is not walked, and the
  layer walks the other fields like those of any section, so the runtime class of each value goes
  through the describer, with its real path, list indexes included, and the sections below get
  their metadata (the earlier "section below refused" test now asserts the assertion applied at
  `[items, 1, v]`). The section is kept per type once clean; the static walk (depth 16, type
  variables) is gone. Classes of `java.`, `javax.`, `jdk.`, `sun.`, `com.sun.`, `com.google.gson.`
  and `kotlin.` are not walked. `:core:test japicmp :test-serde:test :serde-gson:check
  --rerun-tasks` exit 0: core 690, test-serde 331, serde-gson 942 at each bound.
  **Third review of Phase 5 (READY)**: README narrowed (FR-019 is refused by `describe` on any
  field, bound or not; the metadata annotations only on the bound ones), a test pins that a
  `@SerdeComment` on a `@JsonAdapter` field of an undescribable class is refused, and the README
  says that an abstract declared type with an annotated field, read without an adapter, gives the
  refusal of the metadata instead of the error of Gson. **Follow-ups (not fixed)**:
  `registerTypeAdapter(Base.class, ...)` with a `Base` field holding an annotated subclass is
  refused, although Gson writes it with the adapter of `Base`; a describable parent with a
  `@JsonAdapter` field whose type carries `@SerdeKey` is refused although the adapter owns the
  value; `addDeserializationExclusionStrategy` with `shouldSkipClass(Forbidden)` leaves the
  FR-019 refusal silent on write.

**Checkpoint**: the Gson module is complete (US1, US3, US2): shippable alone (FR-030). This is the
unblocking of NTConfig `003-serialization-engines`.

---

## Phase 6: User Story 4 - Convert with Jackson (Priority: P3)

**Goal**: `JacksonSerdeEngine` passes the same suites as Gson; key order of the default
engine despite the sort of Jackson 3; non-describable constructs refused.

**Independent Test**: `./gradlew :serde-jackson:test`.

- [X] T042 [US4] Create the module `serde-jackson` like T009 (contract engine-modules § 1):
  `include("serde-jackson")`, `"serde-jackson"` in `jacocoAggregation`,
  `serde-jackson/build.gradle.kts` (plugins `night-config-lib`, `mrjar`; `api(project(":core"))`,
  `api(libs.jacksonDatabind)`, `compileOnly(libs.jetbrainsAnnotations)`,
  `testImplementation(project(":test-serde"))`; no upper bound suite). **No Java file**
  in `serde-jackson/src/main`: `package-info.java` arrives with `JacksonSerdeEngine` (T046),
  so that `javadoc` does not break the build at the commit point.
  **Done when**: `./gradlew :serde-jackson:build` (`compileJava` and `javadoc` in NO-SOURCE); the manifest carries
  `re.neotamia.nightconfig.serde.jackson`; `./gradlew -q :serde-jackson:dependencies --configuration runtimeClasspath | grep -q 'tools.jackson.core:jackson-databind:3.3.0'`;
  `./gradlew -q :json:dependencies --configuration runtimeClasspath | grep -c jackson` shows `0`
  (US4-5).
  **Log**: `:serde-jackson:build` exit 0 (`compileJava` and `javadoc` NO-SOURCE), manifest
  `Automatic-Module-Name: re.neotamia.nightconfig.serde.jackson`, the `grep` of databind 3.3.0 exits
  0, the count for `json` is `0`.
  **Commit**: `build(serde-jackson): add the Jackson engine module`.
- [X] T043 [US4] Write in `serde-jackson/src/test/java/re/neotamia/nightconfig/serde/jackson/`:
  - `JacksonEquivalenceTest.java` (shared suite, `JacksonSerdeEngine.of(JsonMapper.builder().build())`,
    US4-1);
  - `JacksonConversionTest.java` (contract J1 to J4, J7): `@JsonProperty("display-name")` (US4-2);
    `SimpleModule` with serializer and deserializer of `Color` (US4-3); partial existing object
    (FR-018); numbers like T017, but `3.0` and `3.5` towards an `int` refused (E10); a
    `byte` field and a `short` field (and their wrappers) written in `Byte` and `Short`, like the default
    engine, then read back equal: `Byte` thanks to the module `ExactNumbers` (without it, Jackson would give an
    `Integer`), `Short` without help (`ShortNode`); the writing of a `Byte` terminates (no
    `StackOverflowError`, R15);
    `Map<Integer, String>` written with text keys and read back (E13); mapper built
    with a global inclusion `NON_NULL`: a null field gives the same entry as the default
    engine, whereas a property `@JsonInclude(NON_NULL)` is omitted (E6); order: `Derived` in
    the order of the default engine despite `SORT_PROPERTIES_ALPHABETICALLY` active by default, and
    `@JsonPropertyOrder({"b", "a"})` respected (J3, R7); `LocalDate` value of a TOML configuration
    read into a `LocalDate` field, and into a `Map<String, Object>` where it stays a `LocalDate`
    (E2, R15); private field without accessor ignored by Jackson (E5); the supplied instance is not
    modified (J1);
  - `JacksonErrorTest.java` (J5, SC-003): same cases as T023 when they apply, paths taken from
    `JacksonException.getPath()`, cause of `tools.jackson`.

  **Expected red**: `./gradlew :serde-jackson:compileTestJava` fails (`JacksonSerdeEngine`
  absent). Depends on T042 and T026.
  **Log**: red observed, `cannot find symbol: class JacksonSerdeEngine` (11 errors). T023 cases
  applied: interface, abstract class, class without a no-argument constructor at `["inner"]`;
  `"abc"` towards an `int` at `["section", "port"]`; `["servers", 1, "port"]`; an unknown constant
  lists the accepted names; the `LocalDate` case of T023 is an error with Gson only (E2), so
  Jackson gets a text that is not a date at `["date"]`; a serializer that fails on write.
- [X] T044 [US4] Create `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JsonNodeConverter.java`
  (package-private, R15, J2), with the same two hooks as T018.
  **Done when**: `./gradlew :serde-jackson:compileJava`.
  **Log**: compiles. The hooks are `replacementTree` (a tree, converted at the path of the member)
  and `omits`, the shape the Gson converter took in T040.
- [X] T045 [US4] Create `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/DeclarationOrder.java`
  (package-private): `ValueSerializerModifier.orderProperties` of R7 and a `SimpleModule` that
  registers it (data-model `Instance.order`). The order function is reused by T048. Also create
  `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/ExactNumbers.java`
  (package-private): a `SimpleModule` whose serializer of `byte` and `Byte` **only**
  calls `gen.writeTree(new POJONode(value))`, so that the tree keeps the type (R15; data-model
  `Instance.numbers`). Do not use `writePOJO`: in `TreeBuildingGenerator`, it calls back the
  serializer (endless recursion). Nothing for `Short`, which Jackson already keeps.
  **Done when**: `./gradlew :serde-jackson:compileJava`. Depends on T044.
  **Log**: compiles.
- [X] T046 [US4] Create `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JacksonSerdeEngine.java`
  (contract § 3; data-model `JacksonSerdeEngine.mapper`, `Instance.nulls`, `Instance.numbers`,
  `Instance.rest`): `of`, `builder` (without `namingStrategy`, added in T050),
  `serdeContext()`; derived instance by `mapper.rebuild()` (J1); conversions by `valueToTree`,
  `readerFor(type).readValue(JsonNode)`, `readerForUpdating(destination)`; errors (J5) with the
  path of `JacksonException.getPath()`. Also create
  `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/package-info.java` (Jackson 3.x
  only, annotations `com.fasterxml.jackson.annotation`).
  **Done when**: `./gradlew :serde-jackson:test --tests '*JacksonEquivalenceTest*' --tests '*JacksonConversionTest*' --tests '*JacksonErrorTest*'`.
  Depends on T043 and T045.
  **Log**: exit 0, 201 tests (16 skipped, those of the shared suite). Deviation: a third module of
  the engine, `ConfigValues`, is needed by the shared case `readsThenWritesTheUntypedValuesOfTheFile`
  (rule S1, as E14 for Gson): a deserializer for `Object` and the configuration interfaces that
  gives configuration values (a section is an in-memory configuration, a `POJONode` its value, a
  number as it is), and a serializer of `UnmodifiableConfig` that writes the section through the
  tree. Two reds of my own tests on the way (a package-private model the default engine cannot
  read; a format check wrongly applied to an untyped read).
- [X] T047 [US4] Write in `serde-jackson/src/test/java/re/neotamia/nightconfig/serde/jackson/`:
  `JacksonKeyConformanceTest.java` (shared suite) and `JacksonKeyAccessTest.java` (US3 with Jackson,
  US4-2): `@JsonProperty` and `PropertyNamingStrategies.SNAKE_CASE` on the mapper → keys of Jackson
  (`kind = PROPERTY`); `@JsonAlias` → `alternateKeys`; `@JsonIgnore` → `ALWAYS` / `ALWAYS`;
  `access = WRITE_ONLY` / `READ_ONLY`; `@JsonInclude(NON_NULL)` → `writeSkip = CONDITIONAL` (E6);
  type of a serializer of a module → `Value(ADAPTER)`; enum `@JsonProperty` → written names;
  record; `@JsonUnwrapped`, any-getter, any-setter → `SerdeException` of `describe` (FR-024).
  **Expected red**: `./gradlew :serde-jackson:compileTestJava` fails (`JacksonSerdeEngine` is not
  a `ConfigKeyDescriber`). Depends on T046.
  **Log**: red observed, `JacksonSerdeEngine cannot be converted to ConfigKeyDescriber`.
- [X] T048 [US4] Create `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JacksonKeyDescriber.java`
  (package-private, R12; contract key-access K1 to K3, K5, K7; data-model `JacksonSerdeEngine.keys`)
  and make `JacksonSerdeEngine` implement `ConfigKeyDescriber`. Order of the entries: that of `DeclarationOrder` (K1).
  **Done when**: `./gradlew :serde-jackson:test --tests '*JacksonKey*'`. Depends on T047.
  **Log**: exit 0, 103 tests (8 skipped). The describer reads the serializer the mapper chooses
  (`_serializationContext().findValueSerializer`, public in Jackson 3) and the introspections for
  serialization and deserialization; a serializer is the developer's (`ADAPTER`) unless it is one
  of Jackson or of the modules of the engine. Two reds on the way: the test serializer lives in
  the package of the engine (the test of ownership names the modules of the engine), and
  `READ_ONLY` needs the mutator check.
- [X] T049 [US4] Write in `serde-jackson/src/test/java/re/neotamia/nightconfig/serde/jackson/`:
  `JacksonMetadataTest.java` (shared metadata suite), `JacksonNamingBridgeTest.java`
  (like T037, with `@JsonProperty` winning and properties taken from public fields),
  `JacksonForbiddenAnnotationsTest.java` (table § 4, Jackson column; and `@JsonUnwrapped`,
  any-getter, any-setter refused **on conversion** with the path, FR-024, US4-4).
  **Expected red**: `./gradlew :serde-jackson:compileTestJava` fails (`namingStrategy`,
  `JacksonNamingBridge` absent). Depends on T048.
  **Log**: red observed, `cannot find symbol` on `namingStrategy(NamingStrategy)` and
  `JacksonNamingBridge`. Unlike `FieldNamingPolicy.LOWER_CASE_WITH_DASHES`,
  `PropertyNamingStrategies.KEBAB_CASE` also names `maxHP` `max-hp`: the test of the difference
  uses `userID2Name` (`user-id2-name` against `user-i-d2-name`).
- [X] T050 [US4] Create `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JacksonNamingBridge.java`
  (public, J6, data-model `JacksonNamingBridge.strategy`), add `Builder.namingStrategy`, raise
  the errors of FR-019 (Jackson column) in `JacksonKeyDescriber`, and integrate the metadata layer
  in `JacksonSerdeEngine` (protocol § 4, like T040; data-model
  `JacksonSerdeEngine.metadata`, `Instance.naming`).
  **Done when**: `./gradlew :serde-jackson:test`, then `./gradlew test-everything japicmp --continue`
  without new failure. Depends on T049.
  **Log**: `:serde-jackson:test --rerun-tasks` exit 0, 426 tests (24 skipped); `test-everything
  japicmp --continue --rerun-tasks` exit 0, no failure (core 690, hocon 17, json 28, toml 205,
  yaml 296, test-serde 331, test-multiple 3174, serde-gson 942 at each bound, serde-jackson 426).
  The FR-019 refusals use a Jackson copy of `DefaultEngineAnnotations` (the Jackson column of
  § 4). Unlike Gson, the describer of Jackson needs no instance, so the layer surfaces every
  refusal of `describe` (M9) without a fallback.
  **Commit (T043 to T050)**: `feat(serde-jackson): convert objects with Jackson`.
- [X] T051 [P] [US4] Document the Jackson module in `README.md` (FR-033): section "Jackson
  engine" on the model of T041: Jackson 3.x only (packages `tools.jackson`), annotations
  `com.fasterxml.jackson.annotation` unchanged, a Jackson 2.x instance does not compile; context,
  `JacksonNamingBridge`; table of the equivalences (Jackson column); imposed settings; known
  gaps: visibility (E5), `3.0` towards an integer refused (E10), explicit `@JsonInclude` (E6),
  refused constructs (FR-024); line `serde-jackson` in "Modules and Dependencies".
  **Done when**: `grep -q JacksonSerdeEngine README.md && grep -q 'serde-jackson' README.md`.
  **Log**: the `Done when` command exits 0. Also documented: the module `ConfigValues` (untyped
  values and held configurations, which takes precedence over a deserializer of `Object` of the
  developer), `char` as a string, keys of a dictionary as text, records read without metadata,
  and the limits of the metadata layer shared with Gson.
  **Commit**: `docs(serde-jackson): document the Jackson engine`. Depends on T050.
  **Review of Phase 6 (blocking and should fix)**: red observed first, the 10 cases of
  `JacksonReviewFixesTest` failing: the accessor of a record was stripped of `get`, `set` or `is`
  (`settings()` became `tings`, so `Rec` was written `name, port, settings, isolated, getter`);
  a `byte[]` could not be written (`BinaryNode`); `200` was read into a `byte` as `-56`; an enum
  was written by `toString()`; `@JsonIgnoreProperties("hidden")` was described as read; a read
  into an existing record changed nothing in silence; a `Byte` of an untyped target became an
  `Integer`; an ignored field and a `@JsonProperty` of the same key gave two entries; the two
  objects of a cycle overflowed the stack. Fixes: the name of the method is tried as a field name
  before a prefix is stripped; a `BinaryNode` is a list of `Byte`; `ExactNumbers` reads a `byte`
  in its range; `*_ENUMS_USING_TO_STRING` disabled (R10, J1, README); class ignorals applied on
  both sides; `deserializeFields` refuses a record; a `Byte` of the configuration is an int node
  that gives the `Byte` back, and `ConfigValues` reads untyped values token by token (so the number
  of the configuration stays as it is); a key keeps one entry; a `StackOverflowError` becomes a
  `SerdeException`, and a path is cut at 64 keys, a message of Jackson at 1000 characters. Also:
  J1 and R10 list `ConfigValues` and its precedence; the contexts of the mapper behind
  `MapperContexts`; a `jacksonUpperBound` suite against Jackson 3.3.1, the latest 3.x release
  (pinned in the catalog; `check` depends on it); the FR-019 message names
  `@JsonInclude(value = CUSTOM, valueFilter = ...)`; the description keeps the order of the
  serializer (a modifier of the developer included) and inserts the keys it does not write at the
  place of their field; `JacksonNamingBridge` refuses Java serialization; the unreachable enum
  lambda of `ConfigValues` removed; README gaps (`char`, `float`, the serializers of `byte`).
  `:serde-jackson:check :test-serde:test japicmp --rerun-tasks` exit 0: serde-jackson 436 at each
  bound, test-serde 331.
  **Second review of Phase 6 (blocking)**: red observed first: in a fresh JVM, a cycle as the
  first failure gave `NoClassDefFoundError` (Jackson initializes `TokenStreamLocation` in its
  deepest frame, without any stack left), and so did every later error of Jackson in that JVM;
  `[1, 200]` was read into a `byte[]` as `[1, -56]`; `"200"` and `"12"` were read into a `byte`;
  `"AQI="` was read as base64; a chain 20,000 deep overflowed the stack in `planWrite`. Fixes:
  `TokenStreamLocation` is initialized when the engine class is; `WriteGuard` refuses a cycle and a
  graph deeper than 512 levels before Jackson writes a value (the `StackOverflowError` catch of
  `toTree`, unreachable, removed); `MetadataWalker` refuses a walk deeper than 512 levels with a
  `SerdeException`, its path cut at 64; `ExactNumbers` reads a `byte[]` from a list of numbers in
  the range of a byte, and no text into a `byte` or a `byte[]`. `JacksonCycleTest` runs alone, in
  a fresh JVM, at both bounds (`coldCycle`, `coldCycleUpperBound`; `check` depends on them, the
  other suites exclude it). README and J2 updated (the numbers of a field declared as a
  configuration stay numbers, a raw `byte[]` reaches an untyped target as a list of `Byte`).
  **Third review of Phase 6 (blocking)**: the guard refused before Jackson the cycles Jackson
  breaks itself (`@JsonIdentityInfo`, `@JsonIdentityReference(alwaysAsId = true)`,
  `@JsonIgnoreProperties` or `@JsonIncludeProperties` of the back reference, `@JsonSerialize` of
  the back field). Red observed first: the 5 cases of `JacksonCyclesJacksonBreaksTest`. Fix: the
  engine hands every value to Jackson; only when Jackson fails on a recursion (a
  `StackOverflowError` it caught, or `StreamConstraintsException`) does `WriteGuard` walk the value
  to name the cycle or the depth with a bounded path; the early initialization of
  `TokenStreamLocation` keeps the JVM healthy (`coldCycle` at both bounds). The limit of 512 of
  `MetadataWalker` stays, stated in the contract (rule M6): the length of the path, the same rule
  for sections and lists; the message of a read says "configuration" and gives the path.
  **Follow-up (not fixed, pre-existing)**: with Gson, a cycle of two objects is still a raw
  `StackOverflowError`.
  **Fourth review of Phase 6 (READY, before the push)**: red observed first: a mixed graph (an
  `@JsonIdentityInfo` cycle in `a`, an unbroken cycle in `bad`) named `a.other.other`, and the
  `SerdeException` of the guard had no cause. Jackson keeps only the deepest references of its
  path (the root key `bad` is dropped), so the guard names the first cycle whose loop appears in
  that path (`[next, next]`), else the first one; the failure of Jackson is the cause. Two cases of
  `JacksonCyclesJacksonBreaksTest` write a cycle in the normal suite after a harmless error of
  Jackson, so the guard is covered there. The layout of rule M6 of the contract is fixed.

**Checkpoint**: US4 shippable (SC-001 and SC-004 complete).

---

## Phase 7: Polish & Cross-Cutting Concerns

- [X] T052 Check SC-002: redo the command of T003 towards `build/sc002/after.txt`, then
  `diff build/sc002/before.txt build/sc002/after.txt`.
  **Done when**: `diff` returns nothing. Depends on Phases 3 to 6.
  **Log**: the worktree of the implementation had no `build/sc002/before.txt` (fresh checkout), so
  the snapshot of T003 was taken again on `dev` at the base of the branch (`350d64f1`, detached
  checkout, nothing committed), then `after.txt` on `feature/003-serde-engines-7`: 525 lines each,
  no `gson` nor `jackson`, `diff` empty (exit 0). The 526 lines of T003 came from a shell warning
  captured with the output (`libncursesw.so.6: no version information available`, found by the
  review); the dependency content is the same.
- [X] T053 Complete verification: `./gradlew test-everything japicmp --continue`.
  **Done when**: no new failure compared with T002; japicmp without break nor exclusion
  added (`git diff dev -- build.gradle.kts | grep -c compatibilityChangeExcludes` shows `0`).
  **Log**: `test-everything japicmp --continue --rerun-tasks` exit 0, no failure, after the fixes
  of the three reviews of Phase 6: core 693, hocon 17, json 28, toml 205, yaml 296, test-serde
  331, test-multiple 3174, serde-gson 943 (`test`) and 943 (`gsonUpperBound`), serde-jackson 443
  (`test`) and 443 (`jacksonUpperBound`), plus `JacksonCycleTest` alone in a fresh JVM, 2 tests in
  `coldCycle` and 2 in `coldCycleUpperBound`. The count shows `0`.
  The skipped tests are assumptions, not failures. In the shared suites, a model the case does
  not apply to: the enum model `Mode` is not a section (the key conformance), a record has final
  components (no read into an existing object), a scalar model has no field to write or to fill
  (the equivalence): 24 in test-serde (16 `DefaultEngineEquivalenceTest`, 8
  `DefaultEngineKeyConformanceTest`) and 24 in serde-jackson (16 `JacksonEquivalenceTest`, 8
  `JacksonKeyConformanceTest`), the same at both bounds of Jackson. serde-gson skips 42 of them at
  both bounds (the shared suites and its own conformance variants, with a version and with an
  exclusion strategy), plus 4 at the lower bound only: the alternate names of a naming strategy,
  `FieldNamingStrategy.alternateNames`, appear in Gson 2.13.1 (3 of `GsonKeyAccessTest`, 1 of
  `GsonExistingObjectTest`): 46 at 2.10.1, 42 at 2.15.0.
- [X] T054 Go through [quickstart.md](quickstart.md), sections 1 to 7.
  **Done when**: each section gives the expected result; note any gap in the PR. Depends on
  T053.
  **Log**: 1 see T053; 2 see T052, `serde-gson` runtime classpath without
  `com.google.code.gson` (count 0), its POM and `.module` cite no Gson (they declare `core`), the
  POM of `serde-jackson` cites `jackson-databind` 3.3.0; 3 `:serde-gson:check` green with the same
  count at both bounds (943), the JPMS `grep` finds nothing; 4 `DefaultKeyDescriberTest` 30 tests,
  `*KeyAccess*` and `*KeyConformance*` 364 tests at each bound; 5 `SerdeMetadataTest` 21 tests and
  `:serde-gson:check`; 6 `:serde-jackson:test` 443 tests (24 skipped, see T053), 443 again in
  `jacksonUpperBound`, and 2 in each of `coldCycle` and `coldCycleUpperBound`; 7 the README has the sections "Gson
  engine" and "Jackson engine" (context, bridge, equivalences, imposed settings, known gaps) and
  CONTRIBUTING "Raising the supported Gson version". The optional manual try of section 3 was not
  run separately: `GsonNamingBridgeTest` and `GsonMetadataTest` cover it. No gap to note.
- [X] T055 Check the history of the branch:
  `git log --format=%s dev..HEAD | grep -vE '^(feat|fix|docs|test|build|ci|chore|refactor|perf|revert|style|deps)(\([a-z0-9-]+\))?!?: '`
  must show nothing.
  **Done when**: the command shows nothing. Depends on T054.
  **Log**: nothing shown (141 commits in `dev..HEAD`, the commit of this log included, after the
  fixes of the reviews of Phases 5 and 6).

---

## Dependencies & Execution Order

### Phases

| Phase | Depends on | Blocks |
|---|---|---|
| 1 Setup (T001 to T004) | none | everything |
| 2 Foundational (T005 to T014) | 1 | 3 to 7 |
| 3 US1 (T015 to T027) | 2 | T032 (US3 Gson), 5, 6 |
| 4 US3 (T028 to T033) | 2 (T028 to T030: only T011); T032 also waits for T026 | 5, 6 |
| 5 US2 (T034 to T041) | 4 (T034: T031; T035: T030) | 6, 7 |
| 6 US4 (T042 to T051) | 5 (shared suites and layer); T042 can start after Phase 2 | 7 |
| 7 Polish (T052 to T055) | 3 to 6 | none |

### Critical path

T001 → T002 → T003 → T005 → T008 → T009 → T012 → T013 → T014 → T015 → T016 → T017 → T018 → T019
→ T020 → T021 → T022 → T023 → T024 → T025 → T026 → T027 → T031 → T032 → T033 → T034 → T037 → T038
→ T039 → T040 → T043 → T044 → T045 → T046 → T047 → T048 → T049 → T050 → T052 → T053 → T054 → T055
(42 tasks). T010-T011 and T028 to T030 (`core`) run in parallel with the build chain and with US1;
T035-T036 in parallel with T034.

### Within each story

Red test, then types and implementation, then both bounds (Gson) and `test-everything japicmp`,
then commit, then documentation.

### Parallel Opportunities

- Phase 2: T005, T006, T007 in parallel (different files); T010-T011 (`core`) in parallel with
  T008-T009 and T012 to T014 (other modules).
- After T011: the `core` chain of US3 (T028 → T029 → T030) in parallel with Phase 3, in another
  worktree; it touches neither `serde-gson` nor `test-serde`.
- Phase 5: T035-T036 (`core`) in parallel with T034 (`test-serde`); T041 (documentation) in
  parallel with the start of Phase 6.
- Phase 6: T042 (build) can be prepared from the end of Phase 2; T051 in parallel with
  Phase 7.
- Never in parallel: two code tasks of the same source set (conventions).

## Parallel Example: User Story 1 and the base of User Story 3

```text
Agent A (worktree 1, serde-gson): T015 → T016 → T017 → T018 → T019 → T020 → … → T027
Agent B (worktree 2, core)      : T028 → T029 → T030   (separate commit, merged before T031)
```

## Parallel Example: User Story 2

```text
Agent A (test-serde): T034
Agent B (core)      : T035 → T036
then sequential (serde-gson): T037 → T038 → T039 → T040; T041 (docs) afterwards, in parallel with T042
```

## Implementation Strategy

### MVP First (User Story 1 only)

1. Phases 1 and 2.
2. Phase 3 (US1): Gson conversion in all the formats, at both bounds. We stop on
   `./gradlew test-everything japicmp`: the conversion is demonstrable, without the metadata of the fork.

### Delivery useful to NTConfig

US1, then US3, then US2 (Phases 3 to 5): the complete Gson module, documented, shippable alone (FR-030).
NTConfig `003-serialization-engines` can start.

### Incremental Delivery

1. MVP (US1), then US3, then US2: release with `serde-gson`.
2. US4: later release with `serde-jackson` (FR-030 allows it).
3. Each phase ends on a green and committed state, which can be reviewed alone.

## Notes

- Review: at each checkpoint, reread the diff of the phase against the contract cited, and check
  in the log of the task that each "Expected red" was observed.
- After the first release that publishes the modules, add them to japicmp (plan, "Open
  questions").
- Nothing is pushed. The PR towards `dev` is a separate decision.

### Deviations recorded during the implementation of T001 to T027

Each line is a point where the implementation departs from the letter of the task list, with the
reason. None of them weakens an expectation on an engine.

- **T012 / T013, `Formats.Format` is a nested type** of `Formats`: the task names the methods of
  `Formats`, not the type of the objects they return. The suites refer to it as
  `Formats.Format`.
- **T014, no empty string in the models**: the HOCON **writer** of the fork writes an empty
  `String` without quotes, and its own parser refuses the result (``text: `` is not a valid
  HOCON value). Two blank values (`Scalars.text`, `Base.baseName`) therefore hold a non-empty
  text, so that the text round trip of T015 (g) does not fail for a reason that has nothing to do
  with the engines. Worth a separate issue on the HOCON writer.
- **T015, three cases are skipped by assumption for the shapes they do not apply to**, instead of
  being weakened: a scalar model (the enum `Mode`, written as a single value) has no field to
  write nor to fill, so (a), (d) and (g) do not apply to it; a record has final components, so (d)
  (`deserializeFields` into a blank instance) does not apply to `Point`. The suite states it in
  its Javadoc; all the other cases run for all the models and all the formats, and the report
  counts the same number of tests at both bounds of Gson.
- **T015, `deserializeFields` of a record is not tested** by the suite: the default engine cannot
  fill a record either (its components are final), so the case is out of the mechanics check.
- **T023, the native date case has no cause**: the `SerdeException` is raised by
  `JsonTreeConverter`, before Gson is called, so `getCause()` is `null` for this one case (the
  edge case E2). The other six cases carry a Gson exception as cause.
- **T028, the describer of a deserializer alone reads the shape from the class**: the contract (R12)
  names `findValueDeserializer` with an empty `Config` as witness value, which answers for a value
  and not for a described type. A describer built from an `ObjectDeserializer` therefore classifies
  the shape of the type from its class (enum, collection, dictionary, array, scalar, otherwise a
  section), and the keys, the order and the skips are the same as with a serializer. Only
  `SerdeContext.keyDescriber()` reaches that case, when the serializer of the context gives no
  description (contract key-access § 4).
- **T025, `GsonFields.Candidate` also exposes `javaName()`**: T033 needs the Java name of a field
  to fill `KeyEntry.javaName`.

- **T031, the suite writes into a `LinkedHashMap`-backed configuration** (K1: the order is the write
  order, and the suite must not depend on `nightconfig.preserveInsertionOrder`, which decides the
  dictionary of `Config.inMemory()`), and `Models.blank` makes the no-argument constructor
  accessible, because a model of an engine module may be package-private.
- **T032, a class of the JDK reacts differently at the two bounds**: Gson 2.10.1 fails while building
  the adapter of `java.time.LocalDate`, and 2.15.0 blocks the reflection and writes it as a single
  value. The case therefore pins both outcomes (an error that names the class, or an opaque value),
  and the error of a type Gson cannot instantiate is pinned apart, with an interface. The error of the
  probe itself (a field adapter that refuses to write) is pinned too.
- **T033, "section" is decided without naming an internal class of Gson**: a type is a section when a
  default `Gson` writes it with the reflective adapter, which a probe class of the module identifies
  (R18 still holds), a record always is one, and the strict-enum wrapper of the engine is unwrapped
  before the comparison. The `alternateNames` of a `FieldNamingStrategy` are called by reflection,
  absent from the lower bound. The cache is a `ConcurrentHashMap` on the engine (K7).

### Expected reds observed, T010 to T025

Red first, then code, in the same commit: this log records what failed and how. A task without a test
of its own (a foundation task) says so; its red is the one of the test that consumes it.

- **T010**: `./gradlew :core:compileTestJava` failed with two errors: the constructor
  `SerdeException(String, Throwable, List)` and the method `getConfigPath()` did not exist.
- **T011**: no test of its own. Green: `:core:test` and `japicmp`; the red it fixes is the one of
  T010.
- **T012**: `./gradlew :test-serde:test` failed at compilation: `ConfigAssertions` and `Formats` did
  not exist.
- **T013**: no test of its own; the green of `:test-serde:test` is the proof.
- **T014**: no test of its own: the models are consumed by T015. Green: `:test-serde:build`.
- **T015**: no test of its own either, but the mechanics of the suite are proven by
  `DefaultEngineEquivalenceTest`, which passed on the first run against the default engine.
- **T016**: `./gradlew :serde-gson:compileTestJava` failed: `GsonSerdeEngine` did not exist.
- **T017**: same compile failure, same missing class.
- **T018 / T019**: no test (foundation); the red they fix is the one of T017, and their green is
  `:serde-gson:compileJava`.
- **T020**: `:serde-gson:test --tests '*GsonConversionTest*'` passed; the red it fixes is the compile
  failure of T017.
- **T021**: `:serde-gson:test --tests '*GsonExistingObjectTest*'` failed on every case with
  `UnsupportedOperationException`, raised by the `deserializeFields` of T020.
- **T022**: green of `*GsonExistingObjectTest*` and `*GsonEquivalenceTest*`.
- **T023**: three reds, as the task expected: `getConfigPath()` was empty (`[]` instead of
  `["section", "port"]`, `["servers", 1, "port"]` and `["inner"]`), an unknown constant was read as
  `null` instead of raising an error, and a class without a usable no-argument constructor was built
  by `Unsafe` with `0` in its fields instead of an error.
- **T024**: no test of its own: the unknown constant case of T023 stayed red until `StrictEnums`
  existed.
- **T025**: the two other reds of T023 (the paths) stayed red until `GsonErrorLocator` existed; the
  paths then came out as written in the task.

### Reds observed while fixing the review of T001 to T027

Each of these failed before the corresponding fix, in a `fix(serde-gson)` or `test(...)` commit:

- `theNumbersOfAJsonElementFieldKeepTheirType`: `"5"` and `"1.5"` instead of `5` and `1.5` (the
  numbers of a `JsonElement` field went through `BigDecimal`, hence the "big number as text" rule).
- `theJavaNameOfARenamedConstantIsRefused`: `"LOW"` read as `LOW`, no error, while the message listed
  `low, HIGH` (Gson also matches the `toString()` of a constant).
- `anAdaptedFieldDoesNotStealThePath` and `aTransientFieldDoesNotStealThePath`: path `[color]` and
  `[cache]`, because the descent re-read every member with its declared type.
- `anErrorInAMapCarriesTheKey` and `anErrorInAnArrayCarriesTheIndex`: path `[servers]`, the descent
  stopping at the dictionary and at the array.
- `aNestedInstanceComesFromTheInstanceCreatorOfTheDeveloper`: `SerdeException` "no usable
  no-argument constructor" for the nested `NodeWithConstructor`, whose `InstanceCreator` was
  bypassed.
- `aForeignDictionaryInsideAListFails`: nothing thrown, the class of a container was never checked.
- `anUntypedSectionIsAConfigurationAndNotAnEngineClass`: the value was Gson's `LinkedTreeMap`, not a
  configuration.

### Deviations recorded while fixing the review of T001 to T027

- **`UntypedValues` (E14)**: Gson's `Object` adapter cannot be overridden (verified in the sources of
  Gson 2.10.1: its `JSON_ELEMENT_FACTORY` and `ObjectTypeAdapter` are registered before the factories
  of a module), so the untyped values are converted after the read, guided by the declared types. The
  two remaining limits are in E14 and go to the README with T041. Arrays are converted like lists:
  the review did not list it, the same rule covers it.
- **Gaps E14 to E17 added** to the list, since FR-033 and R17 require such gaps to be listed with a
  pinned test and a line in the README (T041).
- **`CONTRIBUTING.md` now carries the section "Raising the supported Gson version"**, which T041
  asks for, because `.github/renovate.json5` already points to it and the pointer was dangling. T041
  keeps the section and only adds the README part.
- **Tests of the feature extended, none weakened**: causes of the errors pinned one by one (the enum
  case now asserts `JsonSyntaxException` and the name it refused, the adapter case its
  `IllegalStateException`), paths asserted (`[text]`, `[level]`), the write side of the locator
  covered (map, list, array), the number strategy covered directly, and the messages of a record
  destination and of a destination written as a single value asserted. `GsonFieldProbe` stays at 0
  lines covered by design: T032 covers it.
- **HOCON empty string**: the models keep their workaround (T014), and
  `anEmptyStringSurvivesEveryFormatThatAcceptsIt` proves JSON, TOML and YAML only, with the reason in
  a comment. The issue is filed, see "Left open".

### Reds observed while fixing the second review (T001 to T033)

Each case failed before its fix, in the `fix(...)` commit named beside it:

- `theNumbersOfAJsonElementFieldKeepTheirType` (the E14 correction of the second review): `a` and
  `b` written `"5"` and `"1.5"`, because a number of a `JsonElement` field went through
  `BigDecimal`, hence the "big number as text" rule.
- `aFieldExcludedOnReadDoesNotStealThePath` (`[ignored]` instead of `[section, port]`),
  `aFieldSkippedByAnExclusionStrategyDoesNotStealThePath` (`[excluded]`),
  `aFieldOutOfTheVersionDoesNotStealThePath` (`[legacy]`), `aFieldExcludedOnWriteDoesNotStealThePath`
  (`[ignored]` instead of `[written]`) and `aTransientFieldGsonReadsIsAKey` (no path at all: `[]`):
  the locator recomputed the exclusions of Gson instead of asking the description.
- `aWildcardDictionaryHoldsConfigurations`, `aWildcardListHoldsConfigurations`,
  `aRawDictionaryHoldsConfigurations`, `aRawCollectionHoldsConfigurations` and
  `aTypeVariableIsResolvedAgainstTheDeclaration`: `com.google.gson.internal.LinkedTreeMap` reached
  the user, the declared type carrying no type argument to guide the conversion.
- `aLocalOrAnonymousClassIsAnExplicitError` (the blocking item): `SerializationException`
  "Gson cannot convert a local, anonymous or synthetic class" for `Level.HIGH` of an enum whose
  constant has a body, since such a constant is an anonymous subclass.
- `GsonKeyConformanceTest` `Exposed (8) reads a key it does not skip` and
  `Exposed (8) writes each key in the shape it describes`: the sample compared two `Colour` without
  `equals`, and the shape check read the described *type* of a field whose `@JsonAdapter` makes the
  key a single value.
- `anIntegralNumberIsAScalarAndNotAnAdapter`: `int` described `Value(ADAPTER)`, since the wrapper of
  `IntegralNumbers` was not unwrapped as the one of `StrictEnums` was.
- `theNamingStrategyAddsNothingToTheAlternateNamesOfSerializedName`: `[b, c, other]` listed for a
  `@SerializedName` field, a name Gson does not accept at 2.15.0.
- `aStaticFieldGsonWritesIsAKey`: `[userName, cache]` where Gson writes `[userName, counter]`.
- `theNumberStrategyKeepsThePrecisionOfANonStandardDecimal`: `1.2345678901234567E19` for
  `12345678901234567890.5`.

### Deviations recorded while fixing the second review

- **A deserializer-only describer does not report an adapter of the developer**: the review asked
  that an adapter registered on the deserializer never give `ADAPTER`. A deserializer is looked up
  with a *value*, not with a class, so the describer of an `ObjectDeserializer` alone cannot tell
  whether a value would find an adapter without one; reporting `ADAPTER` for every value of a type
  would be wrong the other way. The shape of such a type is therefore read from its class, and
  `ADAPTER` stays out of that branch (see the deviation of T028). A hook in
  `ObjectDeserializer.findValueDeserializer` would be needed to do better, which the contract does
  not allow at this stage.
- **The deserializer-only describer answers no `ADAPTER`, and the Javadoc of `ConfigKeyDescriber.of`
  says why**: a deserializer is looked up with a value, so the branch reads the shape from the
  class. The Javadoc adds that an adapter of `registerTypeAdapter` lives among the general
  providers and could be found with a dummy class, while a `registerDeserializerForClass` cannot be
  found that way, which is why the whole branch stays on the class.
- **`Object.class`, `JsonElement` and `JsonObject` are dynamic types**: the default engine answers
  `Section` without entry for `Object` (rule K6: it chooses a serializer from the class it is
  given), and the Gson describer answers `Value(SCALAR)` for all three. Gson does not write an
  untyped value as a single value: it writes it by its runtime class, as a section when the value is
  an object or a dictionary. `SCALAR` therefore reads as "not described key by key", which is the
  honest answer for a type whose keys do not exist before the value does, and it is documented in
  the contract (key access, § 2), in the Javadoc of `GsonKeyDescriber` and of
  `DefaultKeyDescriber`, and pinned by `anUntypedTargetIsAnEmptySection` on the default side and by
  `aBuiltInAdapterOfTheGsonDoesNotMakeAKeyUnreadable` on the Gson side.
- **The shape check of the conformance skips the fields with a field-level adapter**:
  `hasShapeOfItsType(KeyEntry)` is a hook of the suite, which the Gson module overrides for
  `@JsonAdapter`: the adapter of the annotation applies to the field alone, so the *type* of the
  field is described as the engine writes it elsewhere. The key stays checked by the other concerns.
- **The conformance of a configuration that renames every field leaves the models out**:
  `models()` is a hook of the suite; the naming strategy of the sample gives every field of the suite
  an alias, which `assertAlternateKeys` cannot confront field by field (Gson reads the first field
  that accepts the name). That conformance runs on its own samples only.
- **The error locator takes its keys from the description**, and falls back on
  `GsonFields.isKey` when the describer refuses the class: the description already observes every
  exclusion of Gson through the probe, and a field carrying `@JsonAdapter` stays opaque, since the
  descent would read the declared type with another adapter than the field.
- **Only the dictionary of Gson is converted (E14)**: `UntypedValues` compares the class of a value
  with the class a default `Gson` gives `{}`, so a map an adapter of the developer produced is left
  as it is. A type variable the declaration does not bind falls back on its bound when that bound is
  a class, on `Object` otherwise, which keeps a self-referential bound (`T extends Comparable<T>`)
  from looping.

### Reds observed while fixing the third review (T001 to T033)

- `theNumbersOfAJsonElementFieldKeepTheirType` (extended with `0.1`, `0.5`, `3.14`): the three
  values came back as `String`, because the exact binary value of a decimal with a fraction never
  compares equal to `new BigDecimal(double)`.
- `aStaticFieldKeepsItsValueAfterTheDescription` and `aStaticFieldKeepsItsValueAfterAReadError`:
  the static field held `null` after `describe` and after an error, because the probe read
  `{"key": null}` into a class whose statics Gson binds.
- `aTypeArgumentOfASuperclassIsResolved`, `aGenericArrayIsConvertedToo`: `LinkedTreeMap` reached a
  field of `class InnerBox extends Box<Inner>` and of a `List<?>[]`.
- `aDictionaryOfADeveloperAdapterIsLeftAsItIs`: `java.util.Map` came back as `SimpleConfig` at Gson
  2.15.0 only (it passed at 2.10.1, which is why the case is pinned at both bounds).
- `theBodyOfAnEnumConstantIsDescribedAsItsEnum` (core and serde-gson) and
  `theBodyOfAnEnumConstantIsReadAsItsEnum`: `NullPointerException` in the default describer and in
  the strict enum adapter of the engine, `Value(SCALAR)` in the Gson describer, for
  `WithBody.HIGH.getClass()`.
- `theAlternateNamesOfAStrategyOfAnotherPackageAreAcceptedKeys`: `[]` instead of `[alias]` with the
  lookup of the alias method on the class of a strategy of another package, which is not public.
  The test was run against the old lookup to check that it fails.

### Deviations recorded while fixing the third review

- **The read probe never writes (third review, replaced by the fifth)**: it read `{"key": null}`
  with a copy of the derived instance whose field adapters refused every value, so that a key Gson
  reads failed before `field.set` and a key it skips was skipped before any adapter ran. The first
  version saved and restored the static fields of the class, which lost concurrent writes and left a
  static null during the description. The throwing adapters below were themselves replaced in the
  fifth review: Gson registers the adapters of `Object` and of `JsonElement` before any factory of a
  module, so those two types went through and the field was assigned.
- **A static field with a field-level `@JsonAdapter` is not probed on read (third review, removed by
  the fifth)**: Gson wraps the adapter of the annotation with `nullSafe()`, which returned `null`
  without entering the adapter, so the null of the probe was written into the static; such a key was
  therefore described as read without being probed. The reader of the fifth review refuses the
  value before `nullSafe()` decides, so the key is probed like any other and the static keeps its
  value (`aStaticFieldGsonSkipsOnReadIsDescribedAsSkipped`).
- **A dictionary of an adapter registered on the whole instance, and the default of a constructor,
  are converted at 2.15.0**: no property of the value tells Gson's own dictionary from another
  `java.util.LinkedHashMap` at that bound. The field-level and the class-level `@JsonAdapter` cases
  are fixed, and the two remaining cases are documented in E14, the README and the Javadoc of
  `UntypedValues`, with `theDictionaryOfAConstructorFollowsTheUntypedDictionaryOfTheBound` pinning
  the difference between the bounds.
- **The exclusion strategy of the conformance excludes the dictionary of its own sample**: skipping
  every dictionary lost the dictionaries of the suite, whose samples then could not read back, which
  is a property of the strategy and not a defect of the engine. The sample dictating the exclusion is
  what the suite checks.

### Reds observed while fixing the fourth review (T001 to T033)

- `aStaticFieldIsNotNullWhileTheDescriptionRuns`: the static field was null 26 times while the class
  was described, because the probe read `{"key": null}` into it.
- `aStaticCounterIncrementedDuringTheDescriptionKeepsItsValue`: 82,073 of 200,000 increments
  survived, the restore of the probe rolling the others back.
- `aStaticFieldWithAFieldAdapterKeepsItsValue`: the static came back `null`, since Gson writes the
  null of the probe into it without entering the adapter of the annotation.
- `everyThreadFindsTheSamePath`: the path of `InterfaceHolder` was empty instead of `[inner]` from
  several threads, the locator's plain `HashMap` of descriptions being filled concurrently.
- `anUntypedValueOfAClassWithAnAdapterIsLeftAsItIs`: `java.util.Map` came back as `SimpleConfig` at
  Gson 2.15.0 only, a class-level `@JsonAdapter` not being checked.
- `theNumberStrategyKeepsTheDoubleOfAFractionOrAnExponent`: `1.5e300` came back as a 301 digit
  integer, `1e10` as a `Long`, and `-0.0` lost its sign, the integer branch taking every literal of
  a non-positive scale.

### Deviations recorded while fixing the fourth review

- **The locator describes through the engine**: its own cache was a plain `HashMap` and a failure
  caused by a race was kept for good. It now calls the description of the engine, whose
  `ConcurrentHashMap` is safe for several threads and caches nothing when the description fails. The
  second description of a class, one per error, disappears with it.
- **A literal with a fraction or an exponent is a `double` when the round trip is exact**: the scale
  of the decimal no longer decides, so `1.5e300`, `1e10` and `-0.0` keep the value a JSON text
  carries; an integral literal stays an `Integer`, a `Long` or a `BigInteger` (E10).

### Reds observed while fixing the fifth review (T001 to T033)

- `noConfigurationWritesIntoTheStaticFieldsOfTheClass` (the blocking item), in the six
  configurations that keep the statics bound: `the description wrote into the static fields [any:
  original became null, tree: "original" became null] with the plain exclusions`. Gson registers the
  adapters of `Object` and of `JsonElement` before any factory of a module, so the throwing adapters
  of the probe never saw those two types: reading `{"key": null}` returned `null` and Gson assigned
  the field.
- `aStaticFieldGsonSkipsOnReadIsDescribedAsSkipped`: expected `ALWAYS`, was `NEVER`, for a static
  field carrying `@Expose(deserialize = false)` and a `@JsonAdapter`, which was kept out of the read
  probe.
- `anUntypedValueOfAClassWhoseFactoryLeavesTheFieldsToGsonIsAConfiguration`:
  `Unexpected type, expected: <UnmodifiableConfig> but was: <com.google.gson.internal.LinkedTreeMap>`
  for a class whose `@JsonAdapter` names a `TypeAdapterFactory` that hands the work to Gson.
- `anUntypedFieldOfAnExistingInstanceIsAConfigurationToo`: the same `LinkedTreeMap` for a section
  read into an `Object` field of an existing instance, `deserializeFields` never calling
  `UntypedValues`.

### Deviations recorded while fixing the fifth review

- **The probe refuses the value in its reader, not in an adapter**: `PathNotingReader` throws from
  `peek`, from every `next*` and from `beginObject`/`beginArray` once the path names a member, and
  `skipValue` marks its own consumption so that a skipped key is still noted. Every adapter goes
  through one of those calls before it returns a value, so the refusal covers the types Gson binds
  before any factory of a module (`Object`, `JsonElement`) and the adapters of `@JsonAdapter`, which
  no module can wrap. `ThrowingFieldReads`, `RootRead` and `ReadRefusal` are gone, and the read
  probe uses the derived instance itself instead of a copy. A limit remains and is named in the
  Javadoc: an adapter that returns a value without asking the reader for one would still have the
  field assigned, and such an adapter cannot read Gson's own input either.
- **`GsonFields.isKey` keeps describing an opaque field, but the locator no longer depends on the
  probe being restricted**: `probeable` was removed with the throwing adapters, so a static field
  that carries `@JsonAdapter` is probed like any other.
- **`UntypedValues.adapted` stops only on an adapter, a serializer or a deserializer**: a
  `TypeAdapterFactory` of the developer may return `null` or the adapter of Gson, and Gson then
  reads the fields reflectively, so the values are Gson's and are converted.
- **`deserializeFields` converts the untyped values of the destination**: a section read into an
  `Object` field of an existing instance stayed a dictionary of Gson. The conversion runs on the
  destination after the read, with the same limit as elsewhere: a `java.util.LinkedHashMap` already
  in an untyped place before the call is converted too at Gson 2.15.0 (E14).

### Reds observed while fixing the sixth review (T001 to T033)

- `anAdapterThatCatchesTheRefusalDoesNotMakeTheKeyUnreadable`: `port` and `motd` described
  `readSkip = ALWAYS`, because the refusal was an `IllegalStateException`, the class Gson throws for
  a value of the wrong type: the lenient adapter of the developer caught it, skipped the value and
  returned a fallback, which made the key look skipped and let Gson assign the static field.
- `anAdapterThatSkipsTheValueCannotWriteTheField`: the static field held `SKIPPED` after the
  description, since a `nullSafe = false` adapter that skips the value and returns one of its own
  had its value assigned.
- `anUntypedValueOfAFieldWhoseFactoryLeavesItToGsonIsAConfiguration`:
  `com.google.gson.internal.LinkedTreeMap` reached the user for a field whose `@JsonAdapter` names a
  `TypeAdapterFactory` that returns null, `convertFields` skipping every annotated field.
- `theUntypedValuesTheReadDidNotTouchAreLeftAsTheyAre` (2.15.0 only): the transient dictionary of the
  destination, and the one reachable from its transient `OwnedMap`, came back as `SimpleConfig`,
  `deserializeFields` walking the whole graph.
- The conformance of the fallback adapters could not even run: `AbstractKeyConformanceTest
  .fieldValue` passed the sample to `Field.canAccess` for a static field, which Java refuses
  (`non-null object for static int ...`). The kit now reads a static field from the class.

### Deviations recorded while fixing the sixth review

- **The refusal of the probe is an `Error`**: `ProbeRefusal` extends `Error` and carries no stack, so
  a `catch (Exception)`, a `catch (RuntimeException)` or a `catch (IllegalStateException)` in an
  adapter of the developer cannot turn it into a fallback. The paths of the refused values are kept,
  and a `skipValue` of a refused path neither counts as a skip of Gson nor consumes the value.
  `skipValue` at any other member path notes the skip and then throws, so an adapter cannot consume
  the value it was denied and hand one of its own to Gson. Both bounds checked.
- **The documented limit is now the adapter that never touches the reader only**: an adapter that
  builds its value without asking for one (`NoRead`) is assigned by Gson and its key described as
  read; an adapter that skips the value is refused, so its field is not written. The Javadoc of
  `GsonFieldProbe` and the README say so, and `anAdapterThatNeverReadsIsTheDocumentedLimit` pins it.
- **A field-level `@JsonAdapter` uses the predicate of `adapted()`**: `convertFields` skips a field
  only when its annotation names an adapter, a serializer or a deserializer, not a factory.
- **`deserializeFields` leaves the dictionaries that existed before the read alone**: the engine
  takes `UntypedValues.untypedMapsReachable(destination)` before the read and passes it to the
  conversion, which returns such a dictionary as it is. This covers every exclusion of Gson
  (transient, `@Expose`, strategies, versions) without recomputing them, and the read still converts
  what it created.
- **The conformance of the fallback adapters runs on its own samples**: the adapters of the
  configuration read every text and every number of the suite, so `models()` is empty there and the
  configuration carries `FallbackFields` (static keys, for the guard) and `FallbackSettings` (the
  same keys without statics, to check the values the adapters read).

### Reds observed while fixing the seventh review (T001 to T033)

- `theCollectionsTheReadDidNotTouchAreLeftAsTheyAre`: the `TreeSet` of the destination came back as
  an `ArrayList`, its `CopyOnWriteArrayList` as an `ArrayList`, and the `LinkedList` inside its
  `List<Object>` as an `ArrayList`, because `toConfigurationValue` rebuilt every collection.
- `aReadNeverWritesIntoTheDictionaryOfTheDeveloper` (2.10.1 and 2.15.0) and
  `aReadNeverWritesIntoTheCollectionsOfADeveloperDictionary` (through `deserialize`): the
  `TreeSet` stored in a shared static dictionary became an `ArrayList`; at 2.15.0 the
  `java.util.LinkedHashMap` of the same dictionary became a `SimpleConfig`, which
  `aReadNeverWritesIntoTheDictionaryOfTheDeveloper` shows by running the conversion without the
  filter of the fields of the read (`{k=1}` came back `SimpleConfig:{k=1}`).
- `aReadDoesNotWalkTheTransientGraphOfTheDestination`: the snapshot iterated the list behind a
  transient field once, and it holds two million objects in the probe.
- `aDeepGraphBehindATransientFieldIsNotWalked`: `StackOverflowError` from the snapshot.
- `aValueNestedTooDeepIsAnError`: nothing thrown, the conversion recursed without a limit. The
  `SerdeException` of the limit was itself swallowed by the `catch (RuntimeException)` that keeps a
  field the fork cannot replace, which is why those blocks rethrow a `SerdeException` first.
- `theUntypedValuesTheReadDidNotTouchAreLeftAsTheyAre` failed again at 2.15.0 while the conversion
  still followed every field, which is what the filter of the read fields fixes.

### Deviations recorded while fixing the seventh review

- **Only the list Gson builds is rebuilt, and only when an element changed**: `toConfigurationValue`
  returns the instance it was given when nothing changed, and never converts a collection of another
  class, so a set, a queue or a list of the developer keeps its class. `convertMapValues` and
  `convertElements` no longer write into a container found in the snapshot of the read.
- **A read into an existing instance follows only the fields its configuration carries**:
  `GsonSerdeEngine.readFields` maps the members of the tree to the candidate fields with
  `GsonFields.find`, and both the snapshot and the conversion use that set. The snapshot therefore
  walks a bounded graph, which also keeps a deep or huge transient reference out of the read, and a
  field the configuration does not carry keeps its value without even being read.
- **The depth limit is 512 levels**: `UntypedValues.checkDepth` raises a `SerdeException` instead of
  letting the recursive conversion lose the stack, and the four `catch (RuntimeException)` blocks of
  the conversion rethrow a `SerdeException` first. The snapshot stops at the same depth, since the
  conversion refuses before it converts anything deeper.
- **The fields of a class are cached**: a `ClassValue` holds the fields a conversion looks at per
  class, so a read of a file no longer calls `getDeclaredFields` for every value it meets.
- **The limit of the description names the adapter that catches `Throwable`**:
  `anAdapterThatCatchesEveryThrowableIsTheOtherDocumentedLimit` pins it next to the adapter that
  never reads, in the Javadoc of `GsonFieldProbe` and in the README.

### Reds observed while fixing the eighth review (T001 to T033)

- `aKeyOfATransientFieldGoesToTheFieldGsonBinds`, `aKeyOfAStaticFieldGoesToTheFieldGsonBinds`: the
  dictionary of Gson stayed in `payload`, because `GsonFields.find` answered the first candidate
  whose key matched, which was the transient or static field of the same key.
- `aKeyOfAnAlternateNameOfTheNamingStrategyIsConverted` (2.15.0): `extras` kept the dictionary of
  Gson, because `find` only knew the key of the strategy, not its alternate names.
- `aDeepChainOfTypedValuesThatTheReadDoesNotCarryIsNotAnError` and
  `aDeepChainBehindATransientFieldIsNotAnError`: `SerdeException: The untyped values of the read are
  nested more than 512 levels deep`, from a chain of typed `Chain` values the read never fills,
  because `deserialize` followed every field.
- `aReadNeverWritesIntoTheDictionariesOfADeveloperDictionary` (2.15.0): the read turned the
  `java.util.LinkedHashMap` of the shared static dictionary into a `SimpleConfig`, for the same
  reason.
- `theDictionaryOfAConstructorIsLeftAsItIs` (2.15.0): the default of the constructor was converted
  although the configuration carried no key for it.
- `aStaticFieldThatGsonBindsIsConvertedToo`: the static field kept the dictionary of Gson, because the
  fields of the conversion skipped every static field.
- `theGsonOfAReadIsBuiltOncePerClass`: three instances of Gson built for three reads of two classes.

### Deviations recorded while fixing the eighth review

- **The fields of a read come from the description**: `GsonFields.readEntries` answers every entry of
  `describe(type)` that binds a key on read, alternate names included, and `GsonSerdeEngine.readFields`
  collects their java names. Two fields may share a key, and the description of a class describes
  keys, so every entry of a key is returned: the read fills the field Gson binds, and the other one
  keeps its value, which the snapshot of the read also protects. A class the describer refuses, and a
  class it writes as a single value (a `TypeAdapterFactory` that leaves the fields to Gson), have no
  members to name: the conversion then follows every field it can convert, as before.
- **`deserialize` follows only the fields its configuration carries too**: it passes the same set of
  fields as `deserializeFields`, so a value the constructor built for a key the file does not mention
  is left as it is at both bounds, and a typed graph the read does not fill is never walked. This
  replaces the previous behaviour, where the untyped values of a constructor were converted at
  2.15.0 (the test `theDictionaryOfAConstructorFollowsTheUntypedDictionaryOfTheBound` became
  `theDictionaryOfAConstructorIsLeftAsItIs`).
- **The depth limit still counts the levels the read follows**, typed or not: `deserialize` now
  follows only the keys of the tree, which is what the two reds above needed, and the limit keeps
  protecting the recursive conversion from a graph the read really fills
  (`aValueNestedTooDeepIsAnError` still passes). Counting only the untyped levels, as the review
  suggested, would have removed that protection without a replacement.
- **A static field is walked when the read names it**: `UntypedValues.FIELDS` no longer skips the
  static fields, and `convertFields` visits one only when the set of the read names it, so the
  default Gson (which skips them) is unaffected and an instance whose exclusions keep the statics
  gets them converted. `containersOfTheRead` takes a nullable set for the same reason.
- **`ExistingInstanceReader` keeps one Gson per class**: the reader is built once per engine and
  caches `gson.newBuilder().registerTypeAdapter(...).create()` per destination class, with the
  destination of the running read carried by a `ThreadLocal` that the creator consumes. Measured on
  a two-field class: `deserializeFields` went from 34.3 ms per call to 9.1 ms, the instance of Gson
  being 30 of the 34 ms. `theGsonOfAReadIsBuiltOncePerClass` pins the cache structurally.

### Reds observed while fixing the ninth review (T001 to T033)

- `theGraphOfANestedSectionIsNotWalked` and `theGraphOfANestedSectionIsNotWalkedByAReadIntoAnExistingObject`
  (both bounds): `SerdeException: ... nested more than 512 levels deep`, from the deep chain of the
  inner object of a section, because every nested `convert` received no restriction and followed
  every field of the object Gson built.
- `theDefaultsOfANestedSectionAreLeftAsTheyAre` (2.15.0): the `java.util.LinkedHashMap` of the
  dictionary a constructor of an inner object set became a `SimpleConfig` in place.
- `theFieldOfASharedKeyThatGsonDoesNotReadIsNotConverted` (2.15.0): the transient field of a shared
  key was converted, since `readEntries` returned both fields of the key.
- `aTypeTheDescriberRefusesIsNotProbedOnEveryRead`: two constructions of the record for the second
  read (one real, one from the probe), the refusal of the description never being kept.

### Deviations recorded while fixing the ninth review

- **The restriction of a read follows the tree, level by level**: `UntypedValues` carries the member
  of the tree a value comes from (`UntypedValues.Members`), and asks the engine for the fields that
  member fills at every level, for an object, for the value of a dictionary and for the element of a
  collection or of an array. `GsonSerdeEngine.readFields` answers a map of java name to member, so
  that the recursion knows both which field to follow and which member it comes from. A member the
  tree does not have, or a description that cannot decide, keeps the previous behaviour (follow every
  field the conversion can convert).
- **A refused description is kept**: `GsonSerdeEngine.unreadable` remembers the types the describer
  refuses, so a read falls back on following every field without probing the class again. `describe`
  itself still raises its `SerdeException` on each call, as rule K5 asks, and does not cache a
  refusal.
- **Of two fields of one key, the conversion keeps the field Gson binds**: `GsonFields.readEntries`
  prefers the entries whose field `isKey` accepts (neither static, nor transient, nor adapted by
  `@JsonAdapter`), and returns every entry only when none is (a static field the instance binds, a
  field a factory of its own takes), which the round-8 tests of the collision, of the bound static and
  of the field of a factory still pin.
- **The cost of the first read is documented**: a description builds one fresh instance for the write
  probe and one per key for the read probe, so a plain read runs the constructor of the class as many
  times on its first call, and once after that. `GsonFieldProbe` and the README say it.

### Reds observed while fixing the tenth review (T001 to T033)

- `aDictionaryKeyedByAnEnumDoesNotWalkTheGraphOfItsValues`,
  `aDictionaryKeyedByAnEnumThatOverridesToStringFindsItsValues`,
  `aDictionaryKeyedByANumberFindsItsValues` (both bounds): the child of a dictionary was looked up
  with `String.valueOf(key)`, so a key written `hi` for `HIGH`, `LOW` for an enum that overrides
  `toString()`, or `1` for `1.0` missed, and the conversion fell back on every field of the value,
  which walked a chain of 600 typed nodes.
- `aDictionaryKeyedByAnEnumLeavesTheDefaultsOfItsValues` (2.15.0): the same fallback converted the
  `java.util.LinkedHashMap` a constructor of a value set.
- `aRecordHoldsConfigurationsInItsContainers` and `aRecordInsideAContainerHoldsConfigurationsToo`
  (both bounds): the list and the dictionary of a record kept the dictionary of Gson, since `FIELDS`
  skipped the final fields of the components.
- `theStrategyDecidesWhichFieldOfASharedKeyIsRead` (both bounds): `isKey` picked the field a strategy
  excludes, so the transient field Gson binds kept the dictionary of Gson.
- `theVersionDecidesWhichFieldOfASharedKeyIsRead` (2.15.0): the description of the class was refused,
  because `GsonKeyDescriber` compared adapters with a plain `new Gson()`, whose version keeps both
  `@Since` and `@Until` fields of the same key and then refuses the duplicate. The read fell back on
  every field and converted the unread default of `newData`.

### Deviations recorded while fixing the tenth review

- **A key of a dictionary is read with the adapter of the declared key type**:
  `UntypedValues.childrenOf` pairs the members of the tree with the keys of the dictionary through
  `Members.readKey`, which reads each name with `gson.getAdapter(keyType).fromJsonTree(...)`: an
  enum is written under its `@SerializedName`, a number under any text the file gave it. A string key
  keeps the direct lookup, and the text of the key stays the fallback of a name Gson cannot read.
- **A final field is walked, never replaced**: `UntypedValues.FIELDS` keeps the final fields, and
  `convertFields` sets a field only when it is not final. The containers a record component holds are
  the ones Gson filled, and `setElement`/`setEntry` convert them in place, so a record gives
  configurations like any other class.
- **The fields a read binds are observed, not recomputed**: `GsonFields.boundFields` appends a
  recording deserialization strategy to a copy of the derived instance, builds the adapter of the
  class and keeps the names it is asked about, which are exactly the fields every other exclusion
  keeps. `GsonSerdeEngine` caches the answer per class. `isKey` stays as the fallback of the error
  location, for a class the describer refuses.
- **The describer no longer asks a version-less Gson about the type**: `isBuiltIn` and `isReflective`
  compare the class of the derived adapter with the class of the reflective adapter of a plain Gson,
  observed on `PlainProbe`, so a class whose `@Since` and `@Until` fields share a key under the
  version of the environment is described key by key instead of being refused.

### Reds observed while fixing the eleventh review (T001 to T033)

- `anEnumValueOfTheConfigurationIsReadUnderItsWrittenName`: `SerdeException: ... Unknown constant
  "LOW" for the enum ...; accepted names: low, HIGH`, since `JsonTreeConverter` wrote the java name
  of the constant of a configuration value and `StrictEnums` refuses a name Gson does not write.
- `aStaticFieldGsonReadsButNeverWritesIsDescribed`: `AssertionError: no entry for the key data in
  [name]`, the description dropping a static field Gson reads but never writes.

### Deviations recorded while fixing the eleventh review

- **A constant of a configuration is written by Gson**: `JsonTreeConverter` takes an
  `JsonTreeConverter.Enums`, and `GsonSerdeEngine` answers with
  `gson.toJsonTree(constant, constant.getDeclaringClass())`, so a `@SerializedName` applies in both
  directions and an enum constant with a body is written as the enum writes it. The converter is
  built in the constructor of the engine, after its derived instance.
- **A static field is a key of the description as soon as Gson keeps it on one side**: the read of
  every candidate is observed before the static fields are filtered, so a static field an exclusion
  keeps on read, and whose write is excluded, is described (write `ALWAYS`, read `NEVER`) and its
  read value is converted. The probe of a read refuses every member value, so a static is still
  never written by a description (rule K7).

### Reds observed while fixing the twelfth review (coverage and the finding of NTReview)

- `aNumberOfTheDeveloperIsASectionBecauseGsonWritesItsFields`: `AssertionError: expected
  TypeKeys.Section but was Value[Amount, SCALAR]`, since `isScalar` answered true for every
  `Number`, while a `Number` of the developer without an adapter is written by Gson as an object
  of its fields (`{"text": "5"}`). Dropping `Number.class` from `isScalar` makes the case a
  `Section`, and the built-in numbers stay scalars through `!isReflective(actual)`.

### A bug found while raising the coverage

- **`isScalar` treated a `Number` of the developer as a scalar** (comment 5090973601 of
  NTReview): `describe(Amount.class)` answered `Value(SCALAR)` where Gson writes the fields of
  `Amount`. The built-in numbers (`Integer`, `Long`, `Double`, `BigInteger`, `BigDecimal`,
  `AtomicInteger`, `AtomicLong`, `LazilyParsedNumber`) stay `SCALAR` through
  `!isReflective(actual)`, and a `Number` with an adapter of the developer stays `ADAPTER`
  (`Number` is not a scalar by itself any more, so the adapter branch answers first).

### Coverage of the PR

Local JaCoCo, lower bound (`:serde-gson:jacocoTestReport`, `:core:jacocoTestReport`, minus the
default excluded classes). Lines and branches, covered / total. The Codecov figure of the PR
aggregates the `test` suite only, so the code that is reachable only with Gson 2.13.1 or later
(the alternate names of a naming strategy) is counted as uncovered here, although the
`gsonUpperBound` suite runs it.

| File | Lines before | Lines after | Branches before | Branches after |
|---|---|---|---|---|
| `UntypedValues` | 225/254 (88.6%) | 233/254 (91.7%) | 190/240 (79.2%) | 199/240 (82.9%) |
| `GsonErrorLocator` | 125/152 (82.2%) | 135/152 (88.8%) | 77/104 (74.0%) | 85/104 (81.7%) |
| `GsonKeyDescriber` | 81/106 (76.4%) | 82/105 (78.1%) | 77/100 (77.0%) | 77/98 (78.6%) |
| `GsonFieldProbe` | 72/99 (72.7%) | 72/99 (72.7%) | 17/24 (70.8%) | 17/24 (70.8%) |
| `GsonFields` | 47/52 (90.4%) | 48/52 (92.3%) | 32/42 (76.2%) | 34/42 (81.0%) |
| `IntegralNumbers` | 48/53 (90.6%) | 53/53 (100%) | 38/44 (86.4%) | 41/44 (93.2%) |
| `JsonTreeConverter` | 111/114 (97.4%) | 113/114 (99.1%) | 57/64 (89.1%) | 61/64 (95.3%) |
| `StrictEnums` | 44/47 (93.6%) | 45/47 (95.7%) | 17/22 (77.3%) | 18/22 (81.8%) |
| `ExactNumberStrategy` | 28/32 (87.5%) | 28/32 (87.5%) | 36/40 (90.0%) | 36/40 (90.0%) |
| `core` `DefaultKeyDescriber` | 119/133 (89.5%) | 120/133 (90.2%) | 118/152 (77.6%) | 120/152 (78.9%) |

The tests added for these numbers are behaviour tests: they read and write real configurations
(`GsonConversionTest`, `GsonErrorTest`, `GsonKeyAccessTest`, `core` `DefaultKeyDescriberTest`),
assert the value or the path they get, and name no private member.

**What stays uncovered, and why.**

- **Upper bound only** (`GsonKeyDescriber` 158 to 186): the alternate names of a
  `FieldNamingStrategy` are looked up reflectively and Gson only answers `alternateNames` from
  2.13.1. The merge runs in the `gsonUpperBound` suite
  (`theAlternateNamesOfTheNamingStrategyAreAcceptedKeys`), which the aggregated report of the
  lower bound does not include.
- **A defensive guard of the locator** (`GsonErrorLocator` 75, 76, 89, 90): the outer `catch` of
  the two entry points, which answers an empty path when the root itself cannot be described.
  Every failure a real input produces happens inside the descent, which reports the path; the
  catch only protects the caller from a `RuntimeException` of a third-party adapter that would
  escape before the descent. Kept as a guard.
- **A container that fails on its own** (`GsonErrorLocator` 115, 133, 166, 187, 211): the return
  of the path of the container itself, when none of its members failed. It needs an adapter that
  refuses the container after writing its members (a `Map` refusing a key, an iterator that
  throws at its end). No such input was built: the two attempts (a null key, a key with a
  refusing adapter) both write without error, so the case is left listed rather than guessed.
- **Locator fallbacks on a type it cannot bind** (`GsonErrorLocator` 251, 269, 314, 315, 345,
  346, 355): the answers for a member whose key has no bindable field, a value whose type is not
  a section, and the reflective lookups that fail. Each one needs a description that broke
  between the tree and the locator, which the probe prevents.
- **The probe of a read only ever writes `null`** (`GsonFieldProbe` 221, 229, 230, 244 to 282):
  the refusal of `nextNull`, `nextString`, `nextInt` and the other reads, and of
  `skipValue` at a member. The probe text of a key is `{"key": null}`, so Gson reaches the
  refusal of `nextNull` only when the field has no adapter that consumes the value first; the
  adapters that do are the documented limit (`anAdapterThatNeverTouchesTheReaderWritesTheStatic`).
  The remaining methods are the other half of the same guard and cannot be reached separately.
- **`NullValue.read`** (`GsonFieldProbe` 184): an abstract method of the `TypeAdapter` the write
  probe uses, which the probe never calls. It throws, it cannot be removed.
- **The description of an unresolvable type** (`GsonKeyDescriber` 319, 320, 321, `GsonFields`
  128, `ExactNumberStrategy` 106, 107): a `TypeToken` that refuses a wildcard or a type variable,
  a `find` without a candidate, and a decimal that `BigDecimal` cannot hold. Reached only through
  a type the public API cannot express.
- **Reflection that cannot fail** (`UntypedValues` 194, 232, 630, `GsonFields` 67, 186, 188):
  the `catch` of a field lookup on a class that was just read, and the `catch` of the bindings
  of a description. Kept as guards around reflection.
- **Unresolved generic positions** (`UntypedValues` 258, 259, 265, 368, 372, 387, 398, 399):
  the fallbacks to `Object` for a raw map, a raw collection and a type variable without a bound.
  A test would need a raw or wildcard type that a read reaches; E14 lists the ones that are
  known to be unresolvable.
- **The end of a conversion that changed something** (`UntypedValues` 430, 449, 453, 466, 469,
  490, 566, 586, 588, 503 to 505, 576 to 578, 594 to 596): the branch that keeps the original
  container or returns the value untouched, and the `SerdeException` that a nested conversion
  raises. They need a container whose members are partly converted and an error inside a
  conversion; both are covered by behaviour at the level above (`theContainersOfTheFieldsAReadFillsAreWalked`), not branch by branch.
- **`StrictEnums` 108, 137, 150, 151**: a written name that is not a primitive, and the lookup of
  a constant that a renamed enum does not declare. The first needs an enum adapter that writes
  an object, the second a constant Gson writes that the enum does not have.
- **`JsonTreeConverter` 278, 293**: the message of a value without a type, and the name of the
  root. Both are strings of an error path that the tests reach by their message
  (`aValueWithoutJsonRepresentationNamesThePathAndTheType`), not by the branch.
- **`core` `DefaultKeyDescriber` 129, 135, 139, 182 to 184, 321, 341 to 350**: the branches of
  the built-in shapes and of the record component lookup, and the resolution of a generic
  array, a wildcard and a type variable. They belong to the key access of the default engine,
  which T033 and T034 exercise from the configuration side; the classes they need (a record
  without a field for a component, a `GenericArrayType`) cannot be built from a test.

### Deviations recorded while fixing the code review of PR #58

The 22 threads of CodeRabbit, plus the count of E14 found by NTReview.

**Fixed, each with a test whose red was observed first.**

- The bound rule of CONTRIBUTING (`gson` at or below `gsonUpperBound`), comment 5091409234.
- `Base.equals` requires the same runtime class (5091409390).
- The conformance kit: a serialized key is read as one literal key, proven by a `Dotted` sample
  whose old lookup read a nested path (5091409354); the alias read and the primary-key read start
  from a distinct value (5091409364); a constant the sample does not write is skipped by the
  written-name assertion (5091409373); a description that disagrees with the serialized top-level
  shape fails instead of aborting the section checks, proven with a describer that lies about
  `Nested` (5091409380).
- `DefaultKeyDescriber` refuses a class its serializer cannot write instead of answering `ADAPTER`
  (5091409242), `KeyEntry` accepts the empty key of `@SerdeKey("")` (5091409249), and
  `ExistingInstanceReader` puts the pending destination of the enclosing read back, proven with an
  adapter that starts a nested `deserializeFields` before it delegates (5091409252).
- A quoted integral value takes the same range check as a numeric one, and any other text keeps
  the message of the built-in adapter through a replayed reader (5091409323).
- The JSON tree refuses a configuration deeper than 512 levels instead of overflowing the stack
  (5091409325), the key and value types of a dictionary come from its `Map` supertype
  (5091409332), a collection that is not a list is rebuilt when an element changed (5091409335),
  and the locator reads a static field with a null receiver (5091409293).
- E14 now says three limits, which is what it lists (5091456718).

**Fixed in the fourteenth review, with the red of each.**

- The error locator takes its knowledge from the engine instead of recomputing it: the entries a
  read binds a key as (the field Gson binds first, comment 5091409280), the name Gson writes for a
  key of a dictionary (`engine.writtenKey`, comment 5091409261), the key read by the adapter of its
  declared type before the value is descended (comment 5091409274), and the member type resolved
  against the declared type of the object (comment 5091409266). Four tests, all red before the
  change: `aKeyOfADictionaryIsNamedAsGsonWritesIt`, `thePathOfAGenericMemberKeepsTheBindingsOfTheType`,
  `aKeyThatCannotBeReadIsTheMemberAtFault`, `ofTwoFieldsOfTheSameKeyThePathNamesTheBoundOne`.
- `GsonFields.candidates` takes a `Type` and resolves the type of each field against it (comment
  5091409303, T025): `theTypeOfAFieldIsResolvedAgainstTheDescribedType`, red on the unresolved
  version.
- `GsonFields.boundFields` answers `Set<Field>`, and `readFields`, `convertFields` and
  `containersOfTheRead` follow it, so a field a subclass shadows stays distinct (comment
  5091409317). The conversion is proven by
  `theKeyOfAFieldOfASubclassDoesNotFillTheFieldOfItsSuperclassOfTheSameName`; a name-based lookup
  does not reproduce the defect at the lower bound, so the red of that point is the contract
  change itself rather than a failing conversion.
- The name a dictionary entry takes follows the mode of the instance of Gson, observed on a one
  entry dictionary whose key writes another text than its own: a simple key is written with its
  text (`String.valueOf`, the name of an enum constant), and `enableComplexMapKeySerialization()`
  writes the form of the adapter (comments 5091600239). `writtenKey` and `readKey` both follow it,
  which the tests of the two modes pin at both bounds.
- Two keys of one field, the primary one and an alternate one, leave the conversion with the member
  Gson kept, which is the last one of the tree (`put` instead of `putIfAbsent`, comment
  5091602184). The member only drives the untyped conversion of the section, so the two orders of
  `aFieldFilledByItsPrimaryKeyAndItsAlternateKeyKeepsTheLastValueRead` do not tell the two choices
  apart; `theMemberGsonKeptDecidesTheFieldsTheConversionFollows` does: the primary key fills only
  `name` and the alternate one the untyped `extra`, which stays a dictionary of Gson with
  `putIfAbsent` (red at both bounds) and is a configuration with `put`.
- The value a quoted integral is replayed through is written by Gson (`JsonPrimitive`), so a
  control character of a configuration no longer makes the replayed text invalid JSON (comment
  5091574202). The test `aControlCharacterOfAQuotedValueGivesTheErrorOfTheAdapterNotAParseError`
  passes with both versions, since both end in the `JsonSyntaxException` of the adapter: the change
  is a correctness hardening of the replay, and the reply says so.
- A destination whose description fails keeps its containers, and the red is at the upper bound:
  `theContainersOfAClassTheDescriberRefusesAreKept` fails on Gson 2.15.0 with the previous
  `Set.of()`, where an untyped dictionary is a `java.util.LinkedHashMap` and the conversion took
  the developer's map for one of Gson (comment 5091409309). The earlier evidence of this section
  was wrong: the probe builds its instance with `gson.fromJson`, so a constructor that refuses the
  default values does make the description fail, and `readInto` reads the destination anyway.

### The coverage of the PR, round seventeen

Merged JaCoCo of the lower and the upper bound, after the removal of the dead code this round found
and the tests of `GsonProbeReadingTest` and `GsonUntypedConversionTest`.

| File | Lines before | Lines after | Branches before | Branches after |
|---|---|---|---|---|
| `GsonSerdeEngine` | 138/143 (96.5%) | 147/148 (99.3%) | 40/48 (83.3%) | 45/54 (83.3%) |
| core `DefaultKeyDescriber` | 132/136 (97.1%) | 132/136 (97.1%) | 133/154 (86.4%) | 133/154 (86.4%) |
| `GsonFields` | 57/59 (96.6%) | 57/59 (96.6%) | 38/44 (86.4%) | 38/44 (86.4%) |
| `IntegralNumbers` | 61/63 (96.8%) | 61/63 (96.8%) | 44/48 (91.7%) | 44/48 (91.7%) |
| `StrictEnums` | 45/47 (95.7%) | 45/47 (95.7%) | 18/22 (81.8%) | 18/22 (81.8%) |
| `UntypedValues` | 277/308 (89.9%) | 278/292 (95.2%) | 230/292 (78.8%) | 237/282 (84.0%) |
| `GsonKeyDescriber` | 104/111 (93.7%) | 104/111 (93.7%) | 90/100 (90.0%) | 90/100 (90.0%) |
| `GsonErrorLocator` | 139/153 (90.8%) | 139/153 (90.8%) | 86/102 (84.3%) | 86/102 (84.3%) |
| `ExactNumberStrategy` | 28/32 (87.5%) | 28/32 (87.5%) | 36/40 (90.0%) | 36/40 (90.0%) |
| `GsonFieldProbe` | 88/120 (73.3%) | 82/105 (78.1%) | 30/40 (75.0%) | 30/38 (78.9%) |

The tests are the reads of the probe (`GsonProbeReadingTest`: one adapter per token, an adapter that
swallows the refusal and skips the value it was denied, the statics of a description, a field that
holds its own instance, an instance Gson cannot build) and the containers of the conversion
(`GsonUntypedConversionTest`: a set of scalars, a set and a dictionary the read does not touch, a
list of another kind, a set and a collection an adapter built, an immutable list, a raw box, a graph
an adapter nested too deeply), plus the refusal of an unknown type and the mode probe of an engine
whose dictionary adapter cannot write (`GsonDescriptionCoverageTest`) and a dictionary key whose
adapter cannot write (`GsonConversionTest`).

### The coverage of the PR, round eighteen

`UntypedSortedSets` (the order of an untyped sorted set) is at 41/43 lines and 27/32 branches on the
merged report at the time of the round. Two lines were uncovered then: the fallback of
`compareNumbers` for a number with no decimal form, a `NaN` or an infinity, which the round nineteen
covers (see below). The branch misses are the null checks a set of one element does not ask for.

**What stays uncovered, and why.**

- `GsonFieldProbe` 280 to 318: the refusal of a value a member adapter reads without peeking the
  token. The refusal is the last statement of the line and it always throws, so JaCoCo reports the
  line as missed even though it runs, which the six reads of `GsonProbeReadingTest` show (each of
  them is described as read, and no static is written); the `super` call after it is unreachable,
  and it is what the compiler needs. 149 and 152 are the same artifact on the loop and on the read
  of a key. 122 and 128 are the skip of a static field and the catch of an unreadable field, which no
  description reaches. 220 is the read of the write-only adapter of the write probe. 265 and 266 are
  the skip of the root of the probe, which the probe never asks for.
- `UntypedValues` 198 and 236: a field the fork cannot read, which `FIELDS` already leaves out.
  437: a declaration that is neither a class nor a parameterized type, which no field declares.
  460 and 476: a value an adapter shares between two fields, whose second walk the visited set stops.
  497 and 605: the kept branch of the dictionary and of the collection walks, which a read that fills
  the field replaces with its own container. 510: the catch of an immutable dictionary, which the
  conversion reaches only through an adapter, and only when the value of a key changed. 571: the
  kept branch of a list. 597: the catch of `Array.set`, which an array of the conversion never
  refuses. 687 and 688: the end of the walk of
  the supertypes, which a type that reaches the viewed one does not take. 717: the catch of a field
  the fork cannot replace.
- `GsonKeyDescriber` 197, 199 and 200: a naming strategy whose `alternateNames` throws or returns a
  value that is not a list, which Gson itself would fail on before the description. 220: an enum
  written as an object by an adapter, which makes the type a value of its adapter before the names
  are read. 249 and 252: the catch of a type the plain Gson cannot adapt while the derived adapter
  is not the reflective one, which no type of the suite combines. 333: the fallback of `rawType` for
  a type `TypeToken` refuses, which `describe` refuses before.
- `GsonErrorLocator` 79, 80, 93 and 94: the outer guards of the two entries, which a diagnosis
  reaches only if the locator itself fails. 141, 174, 183 and 225: the end of a container whose
  members all convert, which a diagnosis reaches only when the failure is the container itself.
  265: the return of `writes` for a field that is neither of the description nor a key. 329 and 330:
  the catch of a field value the locator cannot read. 360, 361 and 370: the fallback of `rawOf` and
  the type of a value without a declaration.
- `GsonSerdeEngine` 448: the array branch of the mode probe, which the key of the probe (an enum
  written as a string) never produced at either bound; the round nineteen deletes it, since a branch
  no input reaches is dead code.
- `GsonFields` 75: the synthetic field of an inner class, which a candidate skips. 189: the catch of
  the recording strategy, which no field of a described class reaches.
- `ExactNumberStrategy` 39 and 40: a token that parses as a number but is not a numeric primitive,
  which the parser cannot give. 106 and 107: the fallback of `approximate` for a literal
  `Double.parseDouble` refuses, which a decimal accepts always.
- `IntegralNumbers` 110 and 116: the two delegations to the built-in adapter, which the
  description of every integral type answers first (the keys are probed before any value is read).
- `JsonTreeConverter` 311: the root as the text of a path, which the format only names in a message
  of a refusal at the root.
- `StrictEnums` 150 and 151: the catch of `serializedName` for a constant whose field the enum does
  not declare, which Java does not make.
- core `DefaultKeyDescriber` 188 to 190: a record without a field for one of its components, which
  Java does not make. 348: the class of a generic array taken from the type itself, which the
  resolution of a field answers first.

### The coverage of the PR, round nineteen

The round adds the step-aside of the sorted-set factory (comment 5092373573), the refusal of a
container that cannot be built again (5092373583), the self-bound and the bounded type variable
(5092373558), the adapter-first key of a dictionary (5092373569) and the skips of the conformance
kit (5092373587). On the merged report of the two bounds, `UntypedSortedSets` is at 48/48 lines and
29/34 branches, `GsonSerdeEngine` at 144/145 and 45/50, and `UntypedValues` at 267/280 and 238/280.

- `UntypedSortedSets`: the fallback of `compareNumbers` for a number with no decimal form is covered
  by `aSpecialNumberOfASortedSetIsOrderedWithoutADecimalForm`, which reads `[NaN, 1]`: the tree of
  the conversion writes a `NaN` as a `JsonPrimitive`, and the set of the read orders it after the
  numbers. The branch misses left are the null checks a set of one element does not ask for.
- `GsonSerdeEngine`: the array branch of `writesAdapterKeys` is deleted, since the probe key writes a
  single value at both bounds and the dictionary is an object either way; its catch is covered by
  `aFactoryThatRefusesTheDictionaryLeavesTheSimpleMode`. The fallback of `writtenKey` for a key its
  adapter writes as a structure is covered by `aKeyItsAdapterWritesAsAStructureIsNamedByItsText`, and
  the text fallback of `readKey` by the integer key `abc` of
  `aKeyOfADictionaryIsPairedByTheNameOfItsMode`.
- `UntypedValues`: the bounded variable of `boundOf` is covered by
  `aFreeVariableWhoseBoundNamesItIsKeptAsTheVariable`, which describes
  `Bounded<T extends Comparable<T>>`; the self-bound case keeps its own test.

### The coverage of the PR, round sixteen

Merged JaCoCo of the lower and the upper bound (`./gradlew :serde-gson:test
:serde-gson:gsonUpperBound testCodeCoverageReport`, `build/reports/jacoco/aggregate/jacoco.xml`).

| File | Lines before | Lines after | Branches before | Branches after |
|---|---|---|---|---|
| `GsonFields` | 53/59 (89.8%) | 57/59 (96.6%) | 35/44 (79.5%) | 38/44 (86.4%) |
| `GsonKeyDescriber` | 101/110 (91.8%) | 103/110 (93.6%) | 88/100 (88.0%) | 89/100 (89.0%) |
| `GsonSerdeEngine` | 135/143 (94.4%) | 138/143 (96.5%) | 40/48 (83.3%) | 40/48 (83.3%) |
| `GsonErrorLocator` | 137/153 (89.5%) | 138/153 (90.2%) | 84/102 (82.4%) | 85/102 (83.3%) |
| core `DefaultKeyDescriber` | 123/136 (90.4%) | 132/136 (97.1%) | 122/154 (79.2%) | 133/154 (86.4%) |
| `UntypedValues` | 273/308 (88.6%) | 273/308 (88.6%) | 230/292 (78.8%) | 230/292 (78.8%) |
| `GsonFieldProbe` | 88/120 (73.3%) | 88/120 (73.3%) | 30/40 (75.0%) | 30/40 (75.0%) |

The tests are `GsonDescriptionCoverageTest` (the parts of the key access the conformance cannot
reach: an unknown type, a class Gson refuses, an adapted field, a description of a value, the mode
probe of an instance whose map adapter refuses, a read that fails inside a field, a set of sections,
a sorted set of sections) and two of `DefaultKeyDescriberTest` (the shapes of a deserializer alone,
and the class of a generic array, a wildcard and a type variable).

**What stays uncovered, and why.**

- `GsonFieldProbe` 109, 111, 114, 128, 129, 152, 155, 157, 169, 174, 175, 192, 193, and 231 to 329:
  the refusal of the reads of the probe (`nextBoolean`, `nextDouble`, `nextLong`, `nextInt`,
  `beginArray`, `skipValue` at a member) is only reached when an adapter of a *member* asks for the
  value, and the probe reads a member with a reader whose field adapters refuse first: an adapter
  registered for the type of a field does not see the read of that field, which my test of the six
  reads confirms by leaving every one of those lines uncovered.
- `UntypedValues` 618 to 631, 648 to 654: the branch that rebuilds a collection which is not a
  list. A `Set<Object>` read from a configuration converts its elements through the same path as a
  list, which the test of a set and the one of a sorted set show: the rebuild is not taken, and the
  fallbacks of `collectionLike` (a `TreeSet`, a `LinkedHashSet`, a list) answer for collection
  classes Gson never builds.
- `UntypedValues` 266, 268, 275, 278, 668, 672, 675, 691, 694, 700, 701: the resolution of a
  `Map` or of a `Collection` seen from a subclass whose supertype carries no type argument, which
  needs a raw supertype behind a parameterized class.
- `UntypedValues` 351, 378, 382, 397, 408, 409: the depth refusal of a conversion and the bounds of
  a type variable, which the guards of `JsonTreeConverter` answer first.
- `UntypedValues` 440, 463, 476, 479, 500, 513 to 515, 576, 586 to 588, 596, 598, 604 to 606, 614,
  645, 728 to 730: the branches that keep a value or a container the read did not create, and the
  catches of the reflective lookups, which need a container that changes under a read.
- `GsonKeyDescriber` 195 to 198: the alternate names of a naming strategy, which Gson answers from
  2.13.1 and which the lower bound never reaches. 218: an enum written as an object, which the
  description refuses as an opaque value before the name is used. 247, 250: the `isBuiltIn` catch,
  which the probe of the keys answers first (a class Gson refuses fails on the probe). 331: the
  `TypeToken` fallback of `rawType`, which an unknown type fails before.
- `GsonErrorLocator` 79, 80, 93, 94: the outer guards of the two entries. 123, 141, 174, 183, 225,
  265: the end of a container whose members all convert. 329, 330: a member whose field carries
  `@JsonAdapter`. 360, 361, 370: the type of a value without a declaration.
- `GsonFields` 75: the synthetic field of an inner class, which the candidates skip. 189: the
  lookup of a field of a class by the name its exclusion strategy gives it.
- `GsonSerdeEngine` 355, 356, 358: the name of a key whose adapter cannot write it. 448 to 450: the
  probe of the mode over an instance whose maps cannot be written, which the test of the refusing
  map adapter exercises at construction time but whose catch the reader of the probe does not
  reach.
- core `DefaultKeyDescriber` 188 to 190: a record without a field for one of its components, which
  Java does not make. 327: the widest skip of two fields of one key, which the default engine
  refuses before. 347, 348: the class of a generic array taken from the type itself, which the
  resolution of a field answers first.

---

### The code review of PR #58, round twenty

Two replies of the nineteenth review asked for more. Both were red at the bounds before the fix:

- **A cycle of type variables** (thread 5092373558): describing `Pair<B, A>`, where `Pair<A, B>`
  declares its own variables swapped, overflowed the stack in `UntypedValues.resolve`, which
  followed `A` to `B` and then `B` to `A` for ever. `resolve` now keeps the variables it is
  following and stops on a repeat by keeping the variable; `GsonFields` resolves through the same
  method, so it inherits the guard. The test is `aCycleOfVariablesIsNotFollowedForEver`.
- **The serializer of the body of an enum constant** (thread 5092373539): with
  `ObjectSerializer.blankBuilder()` and a serializer registered for `WithBody.HIGH.getClass()`,
  serialization wrote the constant with that serializer while `describe` looked the enum class up
  and refused the type. The describer now looks the serializer of a value up with the requested
  class, the body of the constant included, and keeps the declaring enum for everything else, so
  `EnumConstants` still lists the constants of the enum and the entries of a section still come
  from its class. The standard builders are unchanged, since the enum provider answers for the body
  class too. The test is
  `aSerializerRegisteredForTheBodyOfAnEnumConstantIsTheOneTheDescriptionFinds`.
- **The positional pairing of a set** (thread 5092373579, reply 5092561437): only a sorted set was
  converted without the member of its elements. A `HashSet` or a `LinkedHashSet` drops a duplicate,
  so every element after it was paired with the member of the duplicate and kept the dictionary of
  Gson in its untyped fields. Every set now converts its elements without a member, which the test
  `theElementsOfASetThatDroppedADuplicateAreConvertedToo` pins at both bounds, with a
  `LinkedHashSet` and a `HashSet`.

### The independent review of PR #58, round twenty-one

Eight problems, each proved with a probe of the reviewer at both bounds. Every one has a test that
was red before its fix, at both Gson bounds, and each fix is its own commit:

- **A configuration was written as the internals of `SimpleConfig`** (`GsonSerdeEngine`): Gson
  wrote `configFormat`, `mapCreator`, `map` and `serdeContext` instead of the entries, so a model
  with an `Object` field, a dictionary, a list or a `Config` field could not be read and written
  back, and a `Config` field could not even be read ("Interfaces can't be instantiated"). The
  derived instance registers a hierarchy adapter for `UnmodifiableConfig`, which writes the tree of
  the configuration and reads a section into one. The kit gains the model `Untyped` and the case
  `readsThenWritesTheUntypedValuesOfTheFile`, in the four formats. Red:
  `aConfigurationHeldByAnObjectIsWrittenAsASection`, `aConfigurationFieldIsReadFromTheSectionOfTheFile`,
  `aConfigurationReadFromAFileIsWrittenBackAsTheSectionItCameFrom`, and the four kit cases.
- **A value an adapter builds was walked field by field** (`GsonSerdeEngine`): a chain of 600 nodes
  behind a `JsonDeserializer` reached the depth limit, and the dictionary the adapter set itself was
  replaced by a configuration at 2.15.0. A description of `Value(ADAPTER)` now means that no field is
  followed. Red: `aValueAnAdapterBuildsIsLeftAsItIs`.
- **A `LinkedList` was read by index, twice per element** (`UntypedValues`): 100,000 strings took
  5.5 s against 2 ms for a plain Gson. The list is walked with a `ListIterator` and an element is
  replaced with `set`; a container whose element type holds no untyped value is not walked at all,
  and the element type of a collection declared as a class now comes from the supertype it extends.
  Red: `aListOfUntypedValuesIsWalkedWithItsIterator` (the list refuses `get`),
  `aListOfScalarsIsNotWalkedAtAll` (it counts the reads and the walks).
- **A final field of a normal class kept the dictionary of Gson** (`UntypedValues`): Gson sets such
  a field by reflection, and every Kotlin `val x: Any?` is one. The conversion now tries the
  assignment and keeps the value of Gson only when the JVM refuses it. Red:
  `aFinalFieldOfANormalClassIsReplacedByTheConfiguration`.
- **An access ordered dictionary lost its values and its order** (`UntypedValues`): the conversion
  put each value back by key while it iterated the entries, and a put moves the entry of an access
  ordered `LinkedHashMap`. The value replaces the one of its entry. Red:
  `aDictionaryAnInstanceCreatorBuildsKeepsItsValuesAndItsOrder`.
- **A `Number` whose text is not a decimal escaped as a raw `NumberFormatException`**
  (`JsonTreeConverter`): it is now a `SerdeException` that names the value, its class and the path.
  Red: `aNumberOfTheDeveloperThatIsNotADecimalIsAnErrorAtItsPath`.
- **A write error stopped above a field whose runtime class is a subclass** (`GsonErrorLocator`):
  Gson writes such a field with the adapter of the runtime class, so the path of a `Circle` held by
  a `Shape` field is `mid.shape.radius` and not `mid`. The locator descends with the runtime class
  of a declared type that is not final. Red:
  `aWriteErrorOfASubclassNamesThePathThroughItsDeclaredType`.
- **The elements of a primitive array were boxed and recorded** (`UntypedValues`): a leaf is now
  returned before the walk records it, and a container of leaves is not walked. The test
  `theLeavesOfAValueAreNeitherWalkedNorRecorded` is a behaviour test, as the review allowed.

The kit sample `Untyped` is not part of `Models.all()`: the key conformance suite describes the
`section` field of the default engine as a single value while the conversion writes a section, a
deviation of the default engine that this round does not change (it is out of scope of the Gson
engine and is left for a round of core).

## Left open

### The HOCON writer and the empty string (filed as https://github.com/NeoTamia/night-config/issues/56)

`HoconWriter.canBeUnquoted("")` answers `true`, so the writer emits an empty value for an empty
`String` and the parser of the fork then refuses the text the writer produced. The defect is in the
HOCON writer, not in a conversion engine: it concerns every user of
`HoconFormat.instance().createWriter()`.

- **Title**: `fix(hocon): quote an empty string, the parser refuses the text the writer produces`
- **Body**: `HoconWriter.canBeUnquoted("")` returns `true`. A configuration holding `text = ""` is
  therefore written with an empty value, and `HoconFormat.instance().createParser().parse(...)` on
  that text fails: the empty value of the writer is not a value for its own parser. Expected: an
  empty `String` is written `""`, and the text round trips. Test: a writer/parser round trip on an
  empty string, in the `hocon` module.
- **Until then**: the models of `test-serde` hold no empty string (T014), and the Gson suite proves
  the empty string for JSON, TOML and YAML only
  (`GsonConversionTest.anEmptyStringSurvivesEveryFormatThatAcceptsIt`).



### The independent review of PR #58, round twenty-two

- N1: a snapshot iterator can refuse replacement even when its list is mutable. The conversion
  falls back to indexed replacement for `CopyOnWriteArrayList` and keeps the linear iterator walk
  for linked lists.
- N2 and N3: explicit registrations own their read results, including the elements of sets.
  Registered and annotated factories that delegate still allow untyped-field conversion. Round
  twenty-three replaces the original builder-registration probe with the shared-instance rule.
- N4: the configuration adapter steps aside for developer adapters. When the runtime adapter
  would shadow an exact configuration interface writer, it uses the most specific applicable
  interface writer it can identify. If Gson cannot create a reflective delegate for an
  implementation such as `StampedConfig`, the section adapter can still use the config API. In a closed named
  module, Gson tree adapters hide the distinction between an exact interface writer and a
  deserializer-only registration. Hierarchy and concrete registrations take precedence directly.
- N5 and N7: the declared configuration interface determines whether the result supports
  comments. An incompatible concrete type or a non-section input yields a conversion error with
  the section's path. Comments are unavailable in the JSON tree and are lost on either direction
  through it.
- N6: the write-error locator uses the runtime class when Gson would select it. A declared
  custom writer continues to take precedence over a subtype's reflective writer.
- The scalar-leaf test now inspects the walk's identity set. Removing the leaf guard turns that
  test red at both bounds. The primitive-array test additionally checks its values.


### The independent review of PR #58, round twenty-three

- F1: a general factory that wraps the delegate for each Gson no longer takes over configuration
  sections. A targeted configuration adapter can take over reading, writing, or both.
- F2: a serializer-only registration leaves the model read eligible for untyped conversion. For
  configuration types, the engine handles whichever direction the tree adapter leaves open.
  Gson has no public accessor for tree adapter directions. Round twenty-four updates the fallback
  used when Gson runs in a closed named module.
- F3: a `TypeAdapter` registered for a type hierarchy owns its results, including the values in
  typed lists and sets. The engine identifies Gson's hierarchy wrapper using a public registration
  probe.
- F4: shared adapter instances own their results. This covers exact `TypeAdapter` registrations
  and factories that return one shared adapter. A factory that creates a fresh adapter for each
  Gson leaves the read walk enabled, even when that adapter constructs its own values. The engine
  no longer inspects Gson's private builder registration list.


### The independent review of PR #58, round twenty-four

- G1: when a tree adapter delegates to an earlier registration, compare that same point in the
  supplied and derived Gson chains. This preserves a `TypeAdapter` registered before a serializer
  or deserializer for the same type.
- G2: when tree adapter direction inspection is unavailable, delegate both directions to Gson.
  Combined registrations handle both directions. For a configuration interface, a serializer by
  itself can leave Gson unable to instantiate it on read, and a deserializer by itself can leave
  Gson writing an empty object. Tests exercise the fallback with access disabled.
- G3: if a later wrapping factory hides an earlier configuration registration, the engine cannot
  detect the hidden adapter and uses its section conversion.
- G4: the configuration interfaces now return named view implementations. Gson 2.10.1 excludes
  anonymous runtime classes before the section adapter can handle them. The replacements forward
  the same live values, comments, layout, and serde context. Both kinds of view already serialized
  as sections at 2.15.0.

### Gson merged coverage, round twenty-six

JaCoCo aggregates the Gson 2.10.1 and 2.15.0 suites via
`./gradlew :serde-gson:test :serde-gson:gsonUpperBound testCodeCoverageReport`. These counts are
per-source-file coverage, including nested classes, rather than Codecov patch coverage.

| Source | Covered lines before | Covered lines after | Covered branches before | Covered branches after |
|---|---:|---:|---:|---:|
| `GsonRegisteredAdapters` | 52/70 | 62/70 | 28/34 | 29/32 |
| `UntypedValues` | 309/328 | 317/327 | 269/316 | 274/316 |
| `GsonErrorLocator` | 148/162 | 155/162 | 96/114 | 102/114 |
| `GsonFieldProbe` | 82/105 | 86/105 | 30/38 | 31/38 |
| `GsonSerdeEngine` | 219/225 | 222/224 | 76/86 | 78/86 |

The new assertions cover missing and inaccessible tree adapter metadata, a failure constructing a
delegate, a shared adapter for a type plain Gson cannot reflect on, and diverging factory chains.
The conversion tests cover refusal to replace record components, read-only dictionary entries and
array elements, reused typed containers, and repeated or cyclic references. The locator tests
check container-level failures, bounded descent, and runtime adapter precedence. The field probe
tests distinguish root skips and failures from observed member skips.

The production cleanup removes three unused paths. Only the engine implements
`UntypedValues.Members`, so its default `isOpaque` body was unused. The members bridge to
`readKey` had no callers after map pairing moved to `readKeyAsGson`. The locator still calls the
engine method directly. A positive tree delegation count is possible only when the delegate
accessor was already available, so the duplicate null check in `isShared` was unreachable.

Remaining fully uncovered executable lines in this revision:

| Source | Lines and reason |
|---|---|
| `GsonRegisteredAdapters` | 30, 34 are required probe adapter methods. Only the adapter class is used. 139-140 would require the supplied delegate to fail after the derived chain succeeded. 148-149 and 157-158 handle missing members or lookup exceptions. The supported versions expose these members, and the tests inject denied access at use time. |
| `UntypedValues` | 207, 245 and 792 guard against field access or traversal failures in developer objects. 501 and 853 are fallbacks for unresolved declarations. 601-602 handles a key adapter that accepted a key during reading but failed when replayed. 674 guards an incompatible result or a reused non-list collection. 760-761 is the hierarchy-search fallback when no usable superclass or interface path remains. |
| `GsonErrorLocator` | 94-95 protects the original error when read diagnostics themselves fail. 266 is the fallback when the field is absent from the write description despite being a candidate. 330-331 guards field reads refused by the JVM. 377-378 covers an unsupported `Type` rejected by Gson. |
| `GsonFieldProbe` | 122 is the unobserved skip for inaccessible fields. 128 follows an accessibility check and is defensive. 220 belongs to the write-only null adapter. 280-282, 286-287, 292-293, 298-299, 304-305, 310-311 and 316-318 are scalar and array reader overrides. Tests exercise member refusals, but JaCoCo cannot credit lines that throw before the next probe, and the superclass reads never run after a member refusal. |
| `GsonSerdeEngine` | 305 applies when a factory builds an object from a scalar and the input supplied no members. 420 is the diagnostic key-adapter exception handler. |

Partial branches remain in the XML report, including guards for malformed generic declarations,
collection runtime types that disagree with their declarations, inaccessible fields, and lookup
failures. The regression tests assert the result or reported error rather than invoking a private
branch solely to increase coverage.
