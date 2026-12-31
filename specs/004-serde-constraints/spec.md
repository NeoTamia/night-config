# Feature Specification: Declarative constraints on the fields of a model

**Feature Branch**: `spec/004-serde-constraints` (from `dev`)

**Created**: 2026-12-28

**Status**: Draft

**Input**: User description: declarative constraints on the fields of a model, in the serde layer of the fork, so that any user of night-config gets them, and NTConfig (a library built on this fork) can read them to export them into a JSON Schema (through NTSchema; the translation lives in NTConfig, never here) and to build a complete validation report. Today the constraint annotations of the fork (`@SpecIntInRange`, `@SpecStringInArray`, `@SpecNotNull`...) are checked only by the deprecated `ObjectConverter` / `ObjectBinder`; the serde (`ObjectSerializer` / `ObjectDeserializer`), which NTConfig uses, offers only `@SerdeAssert` (`NOT_NULL`, `NOT_EMPTY`, or a custom Java method that no schema can express). Needed at least: numeric bounds, text pattern, minimum and maximum text length, minimum and maximum size of a collection or a map. The programmatic `ConfigSpec` is out of scope.

## Role of this spec in the whole

- **Depends on** spec 003 `003-serde-engines` (implementation in progress, merged into `dev` before this one, see Assumptions; its metadata layer evaluates the read assertions in post-order, like the default engine, by its rule M3): the key access (User Story 3 of spec 003) tells which members of a type are keys and under which name, the error path (FR-012 of spec 003) carries the location of an error, and the metadata layer (User Story 2 of spec 003) is the place where the Gson and Jackson engines apply the annotations of the fork.
- **Unblocks** the NTConfig spec `002-config-validation`, User Story 3 (declarative constraints applied everywhere, FR-030 to FR-032): NTConfig reads the declared constraints through the reading access of this spec, exports them into the schema of its spec `001-editor-schema`, and gets the same verdict as night-config for every value. Three points for the plan of NTConfig 002:
  - **Exclusive bounds**: `FieldConstraints` gives a decimal bound with its exclusivity; the bounds model of NTConfig spec `001-editor-schema` (`NumericBounds`) is inclusive only, so NTConfig carries the exclusivity (`exclusiveMinimum`, `exclusiveMaximum`) or, for an integer type only, converts an exclusive bound into the next inclusive integer.
  - **Reload into the live object**: a read into an existing object that meets a constraint violation, or an inconsistent declaration found during the read, restores the object (FR-017); the other conversion errors (wrong type, failed assertion) can still leave it partly assigned, as today.
  - **Default values on read for null or empty values**: with `@SerdeDefault(whenValue = IS_EMPTY)` (or `IS_NULL`) on read, an empty text in the file is replaced by the default value before the check, so night-config accepts a file that the exported `minLength` refuses; NTConfig either does not export `minLength` for such a field or reports the replacement.

## Clarifications

### Session 2026-12-28

- Q: How are numeric bounds written in an annotation: decimal text, `double` members, or separate typed annotations? → A: Separate typed annotations. A bound written as text would be checked only at the first use of the class, a syntax error in it is too easy to make. Integer bounds and decimal bounds are two families of annotations with typed members, checked by the compiler.
- Q: Which syntax does a text pattern use, given that NTConfig exports it as is into JSON Schema (ECMA-262, Unicode mode) while night-config checks it in Java? → A: A documented portable subset of ECMA-262. night-config accepts only the constructs that it can check with exactly the ECMA-262 meaning, refuses any other construct at the first use of the class with the name of the construct, and searches the pattern anywhere in the text (not anchored), as JSON Schema does. The same pattern gives the same verdict in night-config and in a JSON Schema validator.
- Q: When a conversion meets values that violate their constraints, is the first violation reported, or all of them? → A: All of them. The whole converted value is checked, nested sections included, and a single constraint error lists every violation (path, constraint, value, message). A public check returns the same list without raising an error.
- Q: How does another library read the constraints declared on a field: the annotations by reflection, a described value joined to the key description of spec 003, or a separate described value? → A: A separate public described value, already checked for consistency, read from a field or a record component. It does not join the key description of spec 003: an integrator pairs the two through the field of the key entry.
- Q: When a read into an existing object (the reload path of NTConfig) meets a constraint violation, does the object stay as it was? → A: Yes, for the constraint errors only: the values of its fields before the read are restored before the error is raised. The other conversion errors keep their current behavior, so the models without constraint do not change. (Applied in the plan, research R8b: an inconsistent declaration that the constraint walk finds during the read, through an open type, is an error of the constraints and is restored the same way.)
- Q: How does another library get every failed `@SerdeAssert` of a file, when the conversion still raises at the first failure? → A: Through a collecting mode of the engines themselves: the real conversion goes on after a failed assertion and returns every failure. `@SerdeAssert` itself does not change: outside this mode, the first failure still raises an error, as today.

## Actors

- **Developer of a model** (mod, plugin or application author): declares on the fields of their configuration class the values they accept, once, and expects night-config to refuse the others, whatever the engine and the format.
- **Integrator** (NTConfig first of all): reads the declared constraints of each key to export them into a schema, and wants the same verdict as night-config for a value, to build a complete report.
- **Server administrator**: reads the error message when their file is refused; often their only feedback.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Declare constraints and have them checked by the default engine (Priority: P1)

A developer annotates the fields of their model: a port between 1 and 65535, a ratio strictly greater than 0 and at most 1, a name of 1 to 16 characters that matches a pattern, a mode among a few allowed texts, a list of 1 to 5 servers. When a configuration is read into this model, or the model is written into a configuration, with the default engine, every value that violates its constraint is refused: a single error lists each violation with the path of the key in the configuration, the constraint and the value found. The values that respect their constraints convert exactly as before.

**Why this priority**: this is the value of the feature for any user of night-config, and the base of the other stories: without checking, there is nothing to read nor to export.

**Independent Test**: On a model that combines all the constraint kinds, nested sections, lists of sections and a record, read configurations that respect then violate each constraint (one at a time, then several at once at different depths), in every format of the fork; write objects that respect then violate them; compare the errors obtained (list, paths, constraints, values) with the expected ones.

**Acceptance Scenarios**:

1. **Given** a field bounded between 1 and 65535, **When** a configuration that contains `70000` for it is read, **Then** the read fails with a constraint error whose single violation names the path of the key, the maximum `65535` and the value `70000`.
2. **Given** a decimal field whose lower bound is exclusive, **When** the configuration contains exactly the bound, **Then** the read fails; **And When** it contains a value just above, **Then** the read succeeds.
3. **Given** a text field with a length of 1 to 16, **When** the value contains 16 characters outside the basic multilingual plane (emoji), **Then** the read succeeds: the length counts characters (code points), not UTF-16 units.
4. **Given** a text field with a pattern, **When** the value does not contain a match of the pattern, **Then** the read fails with a violation that names the pattern; **And When** the value contains a match anywhere, **Then** the read succeeds (the pattern is not anchored unless it says so).
5. **Given** a text field with allowed values `survival` and `creative`, **When** the value is `Survival`, **Then** the read fails (comparison is case sensitive) and the violation lists the allowed values.
6. **Given** a list field of size 1 to 5 and a map field of size at most 3, **When** the configuration contains 6 list items and 4 map entries, **Then** the error lists both violations.
7. **Given** a configuration that violates three constraints, at the top level, in a nested section and in the second item of a list of sections, **When** it is read, **Then** a single constraint error lists the three violations, each with its full path (keys and list index), in the order of the keys; **And When** it is read into an existing object, **Then** the object keeps the values it had before the read.
8. **Given** an object whose fields violate their constraints, **When** it is written into a configuration, **Then** the write fails with the same kind of error, and the configuration is left as it was before the write (an existing configuration keeps its entries and comments).
9. **Given** a field with a default value applied because its key is missing, **When** the default value violates the constraint, **Then** the read fails with a violation at the path of the key.
10. **Given** a record whose components carry constraints, **When** a configuration is read into the record or the record is written, **Then** the constraints are checked in both directions.
11. **Given** a field whose value is null, **When** it is read or written, **Then** no constraint of this spec reports it: null is the domain of `@SerdeAssert(NOT_NULL)`.

---

### User Story 2 - Read the declared constraints of a field (Priority: P1)

An integrator who generates a schema asks, for a field or a record component, which constraints are declared on it: numeric bounds (value, inclusive or exclusive), text length, size, pattern, allowed values. The answer is a described value, not the annotations: it is already checked for consistency, and its form does not change when the annotations evolve. The same described value can check a value, so the integrator obtains exactly the verdict of night-config.

**Why this priority**: it is the need of NTConfig (export to the schema and complete report from a single declaration, NTConfig spec `002-config-validation`, FR-031, SC-002). Without it, NTConfig would reimplement the reading and the semantics of each annotation, and the two verdicts could diverge.

**Independent Test**: For every field of the test models, compare the described constraints with the annotations declared; for a corpus of values, compare the verdict of the described value with the verdict of a conversion.

**Acceptance Scenarios**:

1. **Given** a field annotated with an integer lower bound of 1 and an integer upper bound of 65535, **When** its constraints are read, **Then** the answer contains a minimum 1 inclusive and a maximum 65535 inclusive, and nothing else.
2. **Given** a field with an exclusive decimal lower bound of 0 and an inclusive decimal upper bound of 1, **When** its constraints are read, **Then** the answer gives the exact decimal values `0` and `1` and the exclusivity of each.
3. **Given** a field without any constraint, **When** its constraints are read, **Then** the answer is the empty set of constraints, distinct from an error.
4. **Given** a record component, **When** its constraints are read from the component or from the field behind it, **Then** the two answers are equal.
5. **Given** a value and the described constraints of a field, **When** the integrator asks whether the value is accepted, **Then** the answer is the one a conversion of this value would give, for 100% of the values of the test corpus.
6. **Given** a model object, **When** the integrator asks for all its violations without converting it, **Then** they obtain the same list (paths, constraints, values) as the error of a write of this object without failed assertion, when its skip predicates and default providers give the same result each time, or an empty list, and no error is raised (with an engine that decides the inclusion of a key from its value, a key it would not write may still be reported; a violation inside a section converted by an adapter of the developer is reported by the write only).
7. **Given** a key of the key description of spec 003, **When** the integrator reads the constraints of the field of this key entry, **Then** they obtain the constraints of the key, with no further lookup.
8. **Given** a configuration where three fields fail their `@SerdeAssert` (a `NOT_NULL`, a `NOT_EMPTY` and a `CUSTOM` check) and one field violates a constraint, **When** the integrator evaluates the read of this configuration, **Then** they obtain the four failures with their paths, the assertions first then the constraint (the order of a read), and the object read, and no error is raised; **And When** the same model is read normally, **Then** the first failed assertion raises an error, as today.
9. **Given** a `CUSTOM` check that throws an exception, **When** the integrator evaluates a read or a write, **Then** the failure of the `CUSTOM` condition of this field carries the exception as its cause, whether the check is a static method, an instance method or a predicate field, and the other fields are still evaluated.

---

### User Story 3 - Inconsistent declarations refused early (Priority: P2)

A developer makes a mistake in a declaration: a minimum above the maximum, an empty interval, a pattern outside the portable subset or invalid, a negative length, an empty list of allowed values, an allowed value that its own pattern refuses, a text length on a number, two lower bounds on the same field. night-config refuses the class at its first use, before any value of it is converted (or, for a class reached only through an open declared type, when the conversion meets it, the destination being left as it was), with a message that names the field, the annotation and the reason. An integrator can trigger the same check up front for a whole model, before reading any file.

**Why this priority**: an inconsistent declaration would make the schema and the checks unpredictable; NTConfig requires it to fail at the first use of the model (NTConfig spec `002-config-validation`, US3-4, FR-032). Lower than the checking itself, which is needed first.

**Independent Test**: For each kind of inconsistency, a model that contains it: check that reading, writing, reading the constraints and the up-front check of the model all fail with the expected message, and that no field of the destination object has been modified.

**Acceptance Scenarios**:

1. **Given** a field whose integer minimum is above its integer maximum, **When** the class is used for the first time (read, write, reading of its constraints or up-front check), **Then** an error names the field, both annotations and the two values, and no field of the destination is modified.
2. **Given** a pattern that uses a construct outside the portable subset (a lookbehind, a possessive quantifier, an inline flag), **When** the class is used for the first time, **Then** the error names the field, the construct and its position in the pattern.
3. **Given** a length constraint on a numeric field, or a numeric bound on a text field, **When** the class is used for the first time, **Then** the error names the field, the annotation and the declared type.
4. **Given** a model whose nested section contains an inconsistent field, **When** the integrator runs the up-front check on the model, **Then** the error names the nested field, before any file is read.
5. **Given** a decimal bound that is not a finite number (NaN, infinity), **When** the class is used for the first time, **Then** the error names the field and the bound.

---

### User Story 4 - Same constraints with the Gson and Jackson engines (Priority: P2)

A developer who switches from the default engine to the Gson or Jackson engine of spec 003 keeps their constraint annotations and gets the same checks: the same values are refused, with the same violations and paths. The reading access and the up-front check give the same answers whatever the engine, since the constraints belong to the model, not to the engine.

**Why this priority**: NTConfig lets its users choose the engine (NTConfig spec `003-serialization-engines`); without this story, switching engine would silently drop the checks. It comes after the default engine because it reuses its rules and its test suite.

**Independent Test**: Run the constraint suite of User Story 1 with Gson then with Jackson, through the metadata layer of spec 003; compare the errors with those of the default engine.

**Acceptance Scenarios**:

1. **Given** the constraint model of User Story 1 and the Gson engine, **When** each configuration of the suite is read and each object written, **Then** the violations (paths, constraints, values, order) are the same as with the default engine.
2. **Given** the same model and the Jackson engine, **When** the suite runs, **Then** the result is the same as with the default engine.
3. **Given** a field renamed by the engine (Gson or Jackson rename), **When** its constraint is violated, **Then** the path of the violation uses the key the engine writes.
4. **Given** an external engine that implements only the conversion contracts of spec 001, **When** the integrator asks for the violations of an object, **Then** night-config states explicitly that it cannot locate the keys of this engine, instead of guessing them.

---

### Edge Cases

- **Null value**: no constraint of this spec applies to `null`; `@SerdeAssert(NOT_NULL)` refuses it. A primitive field cannot be null.
- **NaN**: a NaN decimal value violates any numeric bound; infinities are compared like any other value (negative infinity is below every finite minimum).
- **Exact comparison**: an integer bound compares exactly with any numeric value, `long` values above 2^53 and arbitrary precision numbers included. A decimal bound is the decimal number that the compiler shows for it (`0.1` is `0.1`, not its binary approximation); a `float` or `double` value is compared by its shortest decimal text, so that a `double` field equal to the bound is on the bound. The verdict of night-config is exact; an editor that validates the file with a JavaScript validator compares doubles, so its verdict may differ beyond the precision of a double (a `long` above 2^53, a decimal of more than 17 significant digits).
- **Bound wider than the type** (an upper bound of 1000 on a `byte` field): accepted; the type limits the value anyway. The described value gives the declared bound; the intersection with the capacity of the type is the business of the integrator (NTConfig spec `002-config-validation`, US3-6). A declaration that no value of the type can satisfy (`@SerdeMin(300)` on a `byte`, `@SerdeDecimalMin(0.5) @SerdeDecimalMax(0.9)` on an `int`) is an inconsistent declaration (User Story 3).
- **Decimal bound on an integer field** (`0.5` as lower bound of an `int`): accepted and compared exactly (1 is the smallest accepted value).
- **Text length**: counted in Unicode code points; an unpaired surrogate counts as one.
- **Long text and costly pattern**: a pattern whose matching exhausts the stack on a long text gives a conversion error naming the field, the pattern and the text length, never a JVM error; the time of a match is not bounded (patterns come from the code).
- **Pattern**: searched anywhere in the text, with the ECMA-262 meaning (Unicode mode): `.` does not match a line terminator, `$` matches only at the very end of the text, `\s` matches the Unicode spaces of ECMA-262, `\d` and `\w` are ASCII. A pattern written for an anchored match writes `^` and `$`.
- **Allowed values**: case sensitive, compared to the whole text; applies to text fields only (an enum already restricts its values, and its names come from the key description of spec 003).
- **Constraint on a field of a declared type that it does not apply to** (`Object`, `Number`, a type variable, `Optional`, an enum, `char`, a date, a type of the developer): refused at the first use of the class (User Story 3), not ignored. A constraint on a type that it applies to is checked on the Java value even when an adapter converts it.
- **Fields skipped by the engine**: a field always skipped in a direction is not checked in this direction (its value is not read from the file nor written). A field skipped on write under a condition is checked only when it is written; on read, its key missing from the file (without a default value for a missing key) is not checked, since the value comes from the condition, not from the file. JSON Schema accepts the absent key the same way. A field that the engine skips on read (`@SerdeSkipDeserializingIf(IS_MISSING)` on an absent key, a read skip predicate that holds) is not checked either: it keeps its value, which does not come from the file. Limit: when every field of a section is skipped on read, night-config cannot tell it from a section built by code of the developer, so it checks that section and reports its violations without a path. With the default engine, the value checked on write is the value the engine writes, after its own skip decision and default value; only the check without conversion (User Story 2, scenario 6) computes them itself, so its verdict equals the write when the skip predicates and default providers give the same result each time. With an engine of spec 003 whose inclusion depends on the value (Jackson `@JsonInclude`), a key it writes is checked after the conversion, and the destination is then restored like with the default engine.
- **Default values** (`@SerdeDefault`): checked after the default value is resolved, in the phase where it applies: on read for a missing, null or empty key, on write for a null or empty field. night-config cannot evaluate a default value without an instance of the model, so it does not check the default values up front; an integrator that builds a default instance checks it with the public check (User Story 2, scenario 6).
- **Evaluation of the assertions**: the evaluation of a read or a write runs the real conversion of the engine in a collecting mode, limited to the call and its thread: a failed assertion keeps its value (assigned on read, written into a scratch configuration on write) and the conversion goes on; each condition of each `@SerdeAssert` is tested once and reported on its own; a `CUSTOM` check that throws is a failure of its condition whose cause is the exception, while a check that cannot be found or called (resolution error) stops the evaluation. Another conversion error (wrong type, missing key without default value, a failed `NOT_NULL` whose null value cannot be assigned to a primitive field) stops the evaluation with an error that carries the failures collected before it. A conversion started on the same thread by code of the developer that the engine runs (a default value provider, an adapter, a skip predicate) during the evaluation has its assertion failures collected too (known limit); its constraints behave as outside an evaluation. An inconsistent declaration met during the evaluation stops it like another error, with the failures collected before it. A failure whose object cannot be located gets no path and names the class of its field. An engine that applies the assertions neither itself (default engine) nor through the metadata layer of spec 003 reports no assertion failure; its constraint violations are then computed by the evaluator after the conversion.
- **Assertions and constraints on the same field**: the assertions (`@SerdeAssert`) keep their current behavior, first failure raised during the conversion; the constraints are checked during the conversion, field by field, in both directions, and on read they are raised once the conversion is over. On read, a failed assertion is therefore raised before the constraint violations; on write, a field's constraints are checked before its assertions, and at the first failed assertion the write stops with the constraint violations found before it if there are any, otherwise with the assertion error.
- **Read into an existing object**: a read that ends with a constraint error, or with an inconsistent declaration found during the conversion (a class reached only through an open type), leaves the destination with the values it had before the read. Any other conversion error keeps its current behavior (the destination may be partly assigned). The restore covers the nested objects and containers that an engine updates in place (Jackson `@JsonMerge`).
- **Sections in lists, arrays and map values**: checked at any depth, the path carrying the list index or the map key.
- **Section converted by an adapter of the developer** (a `TypeAdapter` that converts a wrapper through the context): its fields are checked, but night-config cannot give their path in the file, so the violation has no path and its message names the field and its class.
- **Map field**: the size counts its entries; a constraint on a map applies to the map, not to its values.
- **Arrays**: the size of an array field counts its elements, like a list.
- **Deprecated `@Spec*` annotations**: unchanged, still checked only by `ObjectConverter` and `ObjectBinder`; neither read nor checked by the serde. The documentation gives the replacement of each one.
- **`ConfigSpec`**: unchanged and unrelated.
- **Kotlin**: a constraint written on a property of a Kotlin class (constructor parameter or body) lands on its backing field without an explicit use-site target, since the annotations apply to fields and record components only; `@field:` stays possible. A `@JvmRecord` class may carry it only on the field: the constraints of a record component are always read from its field. Unsigned Kotlin types (`UInt`, `ULong`) are backed by signed primitives and are not supported: a bound on them compares the signed value.
- **Inheritance**: the constraints of a field declared in a superclass apply to the subclasses, like the key of the field.
- **Concurrency**: the described constraints of a field are immutable and may be shared between threads; the first use of a class from several threads at once gives the same answer to each.

## Requirements *(mandatory)*

### Functional Requirements

**Declaration**

- **FR-001**: `core` MUST offer annotations to declare, on a field or a record component of a model: an integer lower bound, an integer upper bound, a decimal lower bound and a decimal upper bound (each decimal bound inclusive by default, exclusive on request), a minimum and maximum text length, a minimum and maximum size of a collection, a map, a configuration or an array, a text pattern, and a list of allowed texts.
- **FR-002**: The numeric bounds MUST be written with typed members, checked by the compiler, in two families: integer bounds (exact for every integer value) and decimal bounds. No bound is written as text.
- **FR-003**: The annotations MUST be readable at run time and MUST target fields and record components only (no parameter, method nor type use), so that Kotlin places them on the backing field of a property written without a use-site target.
- **FR-004**: Each annotation MUST apply only to the declared types it makes sense for: numeric bounds to the primitive numeric types, their wrappers and the arbitrary precision numbers; length, pattern and allowed values to text; size to collections, maps, configurations and arrays.

**Checking**

- **FR-010**: The default engine MUST check the constraints of every field it reads, after the value is converted and the default value resolved, and of every field it writes, on the value that it writes (after its skip decision and its default value), leaving the destination as it was when a violation is found, at any depth (nested sections, sections in lists, arrays and map values, records).
- **FR-011**: A conversion that meets one or more violations MUST fail with a single constraint error, a kind of conversion error of the fork, that lists every violation of the converted value in the order of the keys (depth first), the violations that cannot be located (inside a section converted by code of the developer, empty path) coming last in the order of the conversion. Each violation MUST carry the path of the key (configuration keys and list indexes, usable without parsing a message), the field, the violated constraint, the value found and a readable message that states what was expected. On write, a failed assertion stops the conversion: the error then lists the violations found before it.
- **FR-012**: The constraints apply in both directions, always; there is no phase setting. A field always skipped by the engine in a direction is not checked in this direction; a field skipped on write under a condition is checked only when written, and not on read when its key is missing; a field that the engine skips on read (a read skip annotation of the fork whose condition holds) is not checked on read. Exception: a section whose fields the engine all skips on read cannot be told from a section built by code of the developer, so its fields are checked and their violations reported without a path (the object's values, not the file's; contract C3, E7).
- **FR-017**: A read into an existing object that ends with a constraint error, or with an inconsistent declaration found during the read (a class reached only through an open type, FR-041), MUST leave the object with the values it had before the read, nested objects and containers updated in place included; any other conversion error keeps its current behavior.
- **FR-013**: A null value MUST never be reported by a constraint of this spec.
- **FR-014**: The comparisons MUST follow the edge cases: exact numeric comparison, NaN refused, length in code points, pattern searched anywhere with the ECMA-262 meaning, allowed values case sensitive.
- **FR-015**: Models without any constraint annotation MUST convert exactly as before: same results, same errors, no new error kind, with one stated exception: the error of a static `@SerdeDefault` provider or `CUSTOM` check that throws now carries its exception as its cause (FR-061), with the same message and type. Outside an evaluation, the only cost added to a conversion of such a model is one thread-local read per converted field.
- **FR-016**: The declarations of a class MUST be read and checked once, then reused; a conversion whose type reaches no constraint MUST NOT walk the converted value a second time. Inside an evaluation, the walk that locates the assertion failures (FR-035) is not subject to this rule: it descends wherever a constraint or an assertion can be.

**Patterns**

- **FR-020**: A pattern MUST be written in a documented portable subset of the ECMA-262 syntax (Unicode mode) that night-config checks with exactly the ECMA-262 meaning. The subset MUST be listed construct by construct in the documentation.
- **FR-021**: A pattern that is not valid, or that uses a construct outside the subset, MUST be refused at the first use of the class, with the name of the field, the construct and its position in the pattern.
- **FR-022**: The same pattern and the same text MUST give the same verdict in night-config and in an ECMA-262 engine, for 100% of a test corpus that covers every construct of the subset and the known differences between the two dialects.

**Reading**

- **FR-030**: `core` MUST offer a public, stable access that returns, for a field or a record component, the described constraints declared on it: for each bound its exact value and whether it is exclusive, the length and size ranges, the pattern as written, the allowed values in declaration order. A field without constraint gives an empty description.
- **FR-031**: The described constraints MUST be checked for consistency before they are returned (FR-040), MUST be immutable, and MUST be able to check a value with the same verdict as a conversion.
- **FR-032**: `core` MUST offer a public check that returns every violation of a model object, without raising it, for an engine that describes its keys (key access of spec 003): the list that a write of the object without failed assertion would raise (default values of the write applied), when its skip predicates and default providers give the same result each time (the check computes them itself, the write lets the engine do it). For an engine that decides the inclusion of a key from its value (Jackson `@JsonInclude`), the check cannot know that decision: it checks such a key as if written, so it may report a violation that the write would not, never miss one; the evaluator of FR-035 gives the exact verdict. A violation inside a section that an adapter of the developer converts is reported by the write (not located) but not by this check, which cannot see past the adapter.
- **FR-033**: For an engine that does not describe its keys, this check MUST answer explicitly that it is not available, instead of guessing the keys.
- **FR-035**: `core` MUST offer a public evaluator, obtained for the engines of a conversion context, that evaluates the read of a configuration value into a type, or the write of an object, without raising for a failed constraint or a failed assertion, and returns: one failure per failed condition of each `@SerdeAssert` (conditions `NOT_NULL`, `NOT_EMPTY`, `CUSTOM`, in the phase of the direction or `BOTH`, `@SerdeConfig.asserts` included), each constraint violation once, each with its path (an instance reached by several paths reported at each of them), the result of the read, in the order of the conversion (on read the assertions then the constraints, on write the constraints then the assertions). It MUST use the collecting mode of the engine (the real conversion goes on after a failure), with the default engine and with the engines that apply the assertions through the metadata layer of spec 003, and answer explicitly "not available" for a context without key description. When the evaluation stops on another error, the error MUST carry the failures collected before it.
- **FR-036**: A `CUSTOM` check that throws MUST be reported as a failure of its condition whose cause is the exception of the check, whether the check is a static method, an instance method or a predicate field, and the evaluation MUST go on with the other conditions and fields; each check MUST be called at most once per value. A check that cannot be found or called MUST stop the evaluation as it stops a normal conversion. Outside the evaluation, the behavior of `@SerdeAssert` MUST NOT change (first failure raised, as today), except that the error of a static check keeps the exception of the check as its cause. A `CUSTOM` check that could not be called (a null value for a primitive parameter, an inaccessible method) is not a failure of the check: for a null value with a primitive parameter the condition is skipped, and `NOT_NULL` reports the value; otherwise the evaluation stops. The same kept cause applies to a static `@SerdeDefault` provider.
- **FR-034**: The reading access MUST NOT change the key description of spec 003; an integrator pairs a key entry with its constraints through the field of the entry.

**Inconsistent declarations**

- **FR-040**: An inconsistent declaration MUST be refused with an error that names the field, the annotation or annotations, and the reason: a minimum above the maximum or an empty interval, an interval that no value of the declared type can satisfy (its intersection with the capacity of the type, and with the integers for an integer type, is empty), two lower bounds or two upper bounds on the same field, a decimal bound that is not finite, a negative length or size, a maximum below the minimum, an invalid pattern or a pattern outside the subset, an empty list of allowed values or a repeated allowed value, an allowed value refused by the other text constraints of the same field, an annotation on a type it does not apply to (FR-004).
- **FR-041**: The refusal MUST occur at the first use of the class by a conversion, before any value of it is converted when the class is reachable from the declared types of the converted type, and at any reading of its constraints. A class reachable only through an open declared type (`Object`, an interface, an abstract class) is checked when the conversion meets it. `core` MUST also offer an up-front check of a whole model (the sections it reaches included), for a given engine, without any value.

**Engines**

- **FR-050**: The Gson and Jackson engines of spec 003 MUST check the constraints with the same rules, the same errors and the same violations as the default engine, through the metadata layer of spec 003, and MUST leave the destination as it was on a violation, read (FR-017) and write (FR-010) alike, including a key whose inclusion the engine decides from its value. The behavior of the default engine MUST NOT depend on these modules.
- **FR-051**: The paths of the violations MUST use the keys that the engine in use writes (an alternate name accepted on read is reported under the written key).

**Compatibility, upstream and documentation**

- **FR-060**: The deprecated `@Spec*` annotations, `ObjectConverter`, `ObjectBinder` and `ConfigSpec` MUST NOT change. The user documentation MUST give, for each `@Spec*` annotation, its replacement in the serde, or state that there is none (`@SpecValidator`, `@SpecClassInArray`, `@SpecStringInRange`).
- **FR-061**: No existing public signature may be removed or changed (compatibility check of the fork). The upstream files of the project are modified only where the default engine must call the check (an added statement, or a conversion call routed through the check, at each public entry point) and at the single place where each of `SerializerContext` and `DeserializerContext` tests the assertions of a field (the check of the value written, FR-010, and the collecting mode, FR-035). `AnnotationProcessor` keeps the exception of an invoked method as the cause of its error, at the two places that drop it today (FR-036). This also gives its cause to the error of a static `@SerdeDefault` provider. `SerializerContext` likewise keeps the exception of a default provider as the cause of its error on write.
- **FR-062**: The annotations MUST depend on nothing specific to NTConfig, NTSchema or JSON Schema, so that they can be proposed to the upstream project.
- **FR-063**: The user documentation (README of the fork) MUST describe each annotation, the types it applies to, the comparison rules, the pattern subset, the error, the reading access and the replacements of the `@Spec*` annotations.

### Key Entities

- **Constraint annotation**: declaration on a field or a record component of the values it accepts; one of: integer minimum, integer maximum, decimal minimum, decimal maximum, length, size, pattern, allowed values.
- **Described constraint**: immutable value read from the annotations: kind, exact value or range, exclusivity, pattern text, allowed values; can tell whether a value is accepted.
- **Field constraints**: the set of described constraints of one field or record component, empty when none is declared; checked for consistency.
- **Violation**: one value that violates one constraint: path of the key (empty when the value is in an object that night-config cannot locate, such as a section converted inside an adapter of the developer; its message then names the field and its class), field, constraint, value found, message.
- **Constraint error**: the error raised by a conversion that met at least one violation; carries all of them.
- **Assertion failure**: one condition of one `@SerdeAssert` that refused the value of a field during an evaluation: path (empty when the object is not located), field, annotation, condition, direction, value (possibly null), cause when a `CUSTOM` check threw, message.
- **Evaluation**: the result of an evaluated read or write: the object read, the assertion failures and the constraint violations; the partial evaluation is carried by the error when the evaluation stops on another error.
- **Portable pattern subset**: the constructs of ECMA-262 (Unicode mode) that night-config accepts and checks with the ECMA-262 meaning.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: For 100% of the cases of the constraint suite (every constraint kind, on both sides of each bound, at every depth, in every format of the fork), the default engine accepts the valid values and reports exactly the expected violations, with their paths.
- **SC-002**: For 100% of the fields of the test models, the described constraints match the declared annotations, and for 100% of the values of the corpus the verdict of the described constraint equals the verdict of a conversion.
- **SC-003**: For 100% of the patterns of the corpus, night-config and an ECMA-262 engine give the same verdict on every text of the corpus; 100% of the constructs outside the subset are refused with their name and position.
- **SC-004**: 100% of the kinds of inconsistent declaration listed by FR-040 are refused at the first use, with a message that names the field, and leave the destination unmodified.
- **SC-005**: With Gson and with Jackson, 100% of the cases of the constraint suite give the same violations as the default engine.
- **SC-006**: 100% of the existing test suite of the fork passes unmodified, and the API compatibility check reports no break.
- **SC-007**: A developer who knows the deprecated `@Spec*` annotations or Bean Validation declares the constraints of a model of 10 fields in less than 10 minutes from the documentation.
- **SC-008**: For 100% of the evaluation cases (every assertion condition, both phases, a throwing `CUSTOM` check, nested sections and lists, with the default engine, Gson and Jackson), the evaluation reports every failure with its path, and a normal conversion of the same value still raises its first error as today: the first failed assertion, except on write when constraint violations were found before it, which raises those violations instead (field by field, a field's constraints before its assertions, FR-011); a write with no failed assertion raises every violation.

## Assumptions

- **Order with spec 003**: the implementation of this spec starts once the implementation of spec 003 (Gson and Jackson engines, key access, error path, metadata layer) is merged into `dev`. This spec relies on its key access to know which members are keys and their names, on its error path for the location of the constraint error, and on its metadata layer for the two engines. If NTConfig needs the constraints of the default engine sooner, the first phases may be stacked on the branch of spec 003 instead; the plan says how.
- The constraint annotations live in the package of the serde annotations of the fork (`re.neotamia.nightconfig.core.serde.annotations`), in new files; the described values, the check and the error are added to `core` in new files, except the minimal calls in the default engine, the field hook of `SerializerContext` and `DeserializerContext` (in place of their assertion test), and the kept causes in `AnnotationProcessor` and `SerializerContext` (constitution, principle I). The spec 003 files touched (metadata layer, one call in each engine module) are fork files.
- The pattern subset is part of the ECMA-262 syntax: every pattern accepted here is valid in JSON Schema and keeps its meaning in NTSchema spec `002-json-schema-coverage` (every ECMA-262 construct it can express). The subset is meant to stay within the narrower whitelist of NTSchema spec `001-schema-model-validation` (`\u{...}` is refused for that reason); NTConfig, which uses both, confirms it with the corpus of this spec. A consumer compiles the pattern with the flag `u`.
- NTConfig, not this spec, translates the described constraints into JSON Schema keywords (`minimum`, `exclusiveMinimum`, `maxLength`, `pattern`, `minItems`, `maxProperties`, `enum`...) and builds the validation report.
- The constraints apply to the Java value of the field; for the types they apply to (numbers, text, collections, maps, configurations, arrays), it is the value of the configuration.

### Out of scope

- Constraints on the elements of a collection or the values of a map (`List<@Max(10) Integer>`), and conditional constraints between fields.
- Groups, payloads, custom messages and custom constraint kinds (Bean Validation features).
- A `constraints` member in `@SerdeConfig`.
- Any change to `ConfigSpec`, to the deprecated `@Spec*` annotations and to the behavior of `@SerdeAssert` outside an evaluation (FR-036).
- Translating the constraints into JSON Schema, and validating a configuration without a model (NTConfig and NTSchema).
- Patterns outside the portable subset (named groups, backreferences, lookbehind, Unicode property classes, inline flags).
- Proposing the annotations to the upstream project within this spec (FR-062 keeps it possible).
