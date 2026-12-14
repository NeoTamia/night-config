# Feature Specification: Gson and Jackson conversion engines

**Feature Branch**: `spec/003-serde-engines` (from `dev`)

**Created**: 2026-12-13

**Status**: Draft

**Input**: User description: breakdown of the NTConfig roadmap (`NTConfig/docs/roadmap.md`, spec F). The NTConfig spec `003-serialization-engines` is split: the Gson and Jackson engines themselves come into the fork, in separate modules, plugged into the extension point of spec 001; NTConfig keeps only their integration. In the Minecraft ecosystem, Gson is almost always present: a developer must be able to convert their objects into configuration (and back) with Gson, then Jackson, and their vocabulary (annotations, adapters), in every format of the fork, without losing comments, default values, assertions and the naming strategy of the fork.

## Role of this spec in the whole

- **Depends on** spec 001 `001-serde-seam-upstream-sync`, User Story 1 (shipped in `dev`): write and read contracts, conversion context that accepts an external engine, generic typed access, error types creatable by an external engine. Rules S1 to S3 and D1 to D3 of [contracts/serde-engine-api.md](../001-serde-seam-upstream-sync/contracts/serde-engine-api.md) apply to both engines of this spec.
- **Unblocks** the NTConfig spec `003-serialization-engines` (engine choice in NTConfig, schema, validation report, unknown key detection, migrations). NTConfig does not itself read the metadata annotations: today, the default engine applies them during conversion. With Gson or Jackson, the metadata layer of this spec (User Story 2) does it. NTConfig also relies on key access (User Story 3) everywhere it today reads `@SerdeKey`, `@SerdeSkip` and the naming strategy directly.

## Actors

- **Minecraft mod/plugin developer**: has Gson available (provided by the game or the server), knows its annotations and its adapters, and wants to reuse them for their configuration files.
- **Developer using Jackson**: same with Jackson (annotations, modules).
- **Integrator** (NTConfig first of all): plugs in one of these engines, applies its naming strategy, and needs to know which keys the engine writes and reads.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Convert with Gson (Priority: P1)

A developer adds the Gson module of the fork, builds a conversion context from their already configured Gson instance and attaches it to their configurations. Writing an object into a configuration, reading a configuration into an object (new, existing or record) and typed access to values go through Gson. Their Gson annotations and adapters are respected in both directions, and the result is the same as with the default engine for the common types, in every format of the fork, keys in the same order.

**Why this priority**: strong adoption value in the Minecraft ecosystem: a single serialization vocabulary instead of two. It is the first engine requested by NTConfig.

**Independent Test**: Run an equivalence suite on a set of models (scalars, enums, nested sections, records, lists, dictionaries): write each object with the default engine then with Gson, in every format; compare the resulting configurations (same keys in the same order, same values, same types); read each of them back with the engine that wrote it and compare with the original object.

**Acceptance Scenarios**:

1. **Given** a conversion context built with Gson, **When** an object of the common types is written into a configuration of any format of the fork, **Then** the configuration is identical to the one the default engine produces (same keys, in field declaration order, same values, same types), and contains no Gson-specific object.
2. **Given** the same configuration, **When** it is read back with Gson into a new object, into an existing object or into a record, **Then** the object obtained is equal to the original object.
3. **Given** an existing object whose fields already have a value, **When** a configuration that contains only part of its keys is read into this object with Gson, **Then** the fields whose key is present are replaced and the others keep their value.
4. **Given** a field that carries a Gson rename, **When** the object is written then read back, **Then** the written key is the name defined by Gson, and the read uses this name.
5. **Given** a Gson type adapter registered on the Gson instance, **When** an object of the type in question is written then read back, **Then** the adapter is used in both directions.
6. **Given** a configuration to which the Gson context is attached, **When** a value is read or written in a typed way, with a class or with a generic type (list of objects), **Then** the conversion goes through Gson.
7. **Given** a value Gson cannot convert (type without a usable constructor, value of a wrong type), **When** the read fails, **Then** the error is a conversion error of the fork, which names the field path and keeps the Gson error as cause.
8. **Given** a project that depends on the fork without the Gson module, **When** its dependencies are resolved, **Then** Gson does not appear in them; **And given** a project that depends on the Gson module, **Then** Gson is neither embedded nor imposed: the version of the environment is the one used.

---

### User Story 2 - Metadata and naming strategy of the fork with all engines (Priority: P1)

A developer who annotates their classes with the metadata annotations of the fork (comment, default value, assertion) and who uses a naming strategy of the fork switches from their default engine to Gson without changing anything else. The comments written, the default values applied, the assertions checked and the keys produced are the same as before. An integrator can apply a naming strategy of the fork to their Gson or Jackson instance; the rename annotations of the engine keep the last word.

**Why this priority**: without it, switching to Gson would silently lose comments, default values and assertions, and would change the keys of existing files. This is what NTConfig needs to stay identical whatever the engine.

**Independent Test**: On a model that combines `@SerdeComment` (several lines), `@SerdeDefault` (supplier in the class and in another class, conditions on the value, phase), `@SerdeAssert` and the same members of `@SerdeConfig`, with the kebab-case naming strategy: write and read back with the default engine then with Gson; compare the comments, the values obtained, the assertion errors and the keys.

**Acceptance Scenarios**:

1. **Given** a field that carries several `@SerdeComment`, **When** the object is written with Gson into a commented configuration, **Then** the comment written is the same as with the default engine, lines joined the same way.
2. **Given** a field that carries a `@SerdeDefault` with supplier, conditions on the value (missing, null, empty) and phase, **When** the object is written or read back with Gson under each of these conditions, **Then** the default value is applied exactly as with the default engine.
3. **Given** a field that carries a `@SerdeAssert`, **When** a value that does not respect it is written or read back with Gson, **Then** an assertion error of the fork is raised, as with the default engine.
4. **Given** a Gson instance to which the kebab-case naming strategy of the fork is applied, **When** an object with a `maxHP` field is written, **Then** the key is `max-hp`, as with the default engine (and not `max-h-p`, which the naming policy built into Gson would give).
5. **Given** the same instance and a field that carries a Gson rename, **When** the object is written, **Then** the Gson rename wins over the naming strategy.
6. **Given** a file written by the default engine with a naming strategy of the fork, **When** the same model is read back then rewritten with Gson and the same strategy applied, **Then** all the keys are recognized and the values are kept.

---

### User Story 3 - Know the keys the engine writes and reads (Priority: P2)

An integrator who generates a schema, detects unknown keys or reads a version key asks the plugged-in engine, for a given class: the key written for each field (property, for Jackson) or record component, the alternate names accepted on read, what is skipped on write, on read or in both directions, whether a type is written as a section or as an opaque value (because an adapter or a serializer handles it), and the written name of each constant of an enum. The same question is asked the same way to the default engine, to Gson and to Jackson.

**Why this priority**: needed by NTConfig so that the schema, the unknown key detection, the version key and the migrations follow the keys actually written (NTConfig spec `003-serialization-engines`). An integrator does not see the adapters registered on a Gson instance; without this access, they would have to reimplement the rules of each engine. It also serves as a base for the metadata layer (User Story 2).

**Independent Test**: For a model that combines renames, alternate names, naming strategy, fields skipped in one direction or in both, types handled by an adapter and enums with custom names, compare the answers of key access with what each engine actually writes and reads.

**Acceptance Scenarios**:

1. **Given** a class whose field carries a Gson rename and a Gson instance configured with a naming strategy, **When** the integrator asks for the keys of the class, **Then** they obtain, for each field, the key Gson writes, and for each skipped field, the direction in which it is skipped.
2. **Given** a type handled by a Gson adapter registered on the instance, **When** the integrator asks how this type is written, **Then** the answer is "opaque value", and not a section whose keys would have to be checked.
3. **Given** an enum whose constant carries a custom serialized name, **When** the integrator asks for its names, **Then** they obtain the written names, not the Java names.
4. **Given** the default engine with a naming strategy, `@SerdeKey`, `@SerdeSkip` and a type adapter of the fork, **When** the integrator asks the same questions, **Then** they obtain the answers of the default engine, through the same access.
5. **Given** a record, **When** the integrator asks for its keys, **Then** they obtain the key of each component.
6. **Given** an external engine that does not offer this access, **When** the integrator asks the question, **Then** they obtain an explicit "not available" answer, distinct from a class without key.

---

### User Story 4 - Convert with Jackson (Priority: P3)

Same path as User Stories 1 to 3, with Jackson: the developer builds the conversion context from their configured Jackson instance (modules, naming strategy), and their Jackson annotations and modules are respected in both directions.

**Why this priority**: less common in the Minecraft ecosystem; comes after Gson and reuses the same equivalence suite, the same metadata layer and the same key access.

**Independent Test**: The equivalence suite of User Story 1, the checks of User Stories 2 and 3, with Jackson.

**Acceptance Scenarios**:

1. **Given** a conversion context built with Jackson, **When** an object of the common types is written then read back in every format of the fork, **Then** the result is the same as with the default engine, keys in declaration order, without any Jackson-specific object in the configuration.
2. **Given** a property that carries a Jackson rename, **When** the object is written then read back, **Then** the written key is the name defined by Jackson, in the file as in key access.
3. **Given** a Jackson module registered on the Jackson instance, **When** an object of a type it handles is written then read back, **Then** the module is used in both directions.
4. **Given** a class that uses an "unwrapped" property (`@JsonUnwrapped`) or dynamic properties (any-getter, any-setter), **When** it is converted or its keys are requested, **Then** an explicit error states that this case is not supported.
5. **Given** a project that depends on the fork without the Jackson module, **When** its dependencies are resolved, **Then** Jackson does not appear in them.

---

### Edge Cases

- **Numbers**: Gson reads a number without a precise type, and an untyped target (arbitrary object, dictionary of arbitrary values) receives a decimal by default. An integer of the configuration MUST stay an integer, in both directions and for any target, without drifting into a decimal on rewrite. An integer too large for a decimal loses no precision.
- **Null values**: Gson omits null fields by default; Jackson follows its own setting. These settings MUST NOT change the written keys: a null field produces the same thing as with the default engine (rule S3 of spec 001). With a format that does not accept `null` (TOML), the default engine fails; the Gson and Jackson engines do too, with the field path.
- **Enums**: a constant with a custom serialized name is written and read under this name; an unknown name on read gives an error at the field path, which lists the accepted names, rather than a silent null value.
- **Type the engine cannot construct** (interface, abstract class, class without a usable constructor and without adapter): conversion error of the fork at the field path, never a partial object nor a null value (rule D1).
- **Types the default engine handles and Gson does not** (dates and times, for example, which TOML and YAML read natively): the configuration value is neither lost nor silently turned into text; without an adapter, the error names the path and the type. With Gson, such a value read from the configuration always gives this error, even with an adapter: the Gson tree can carry only a string, a number or a boolean. Jackson passes it as is to its deserializers. These types are out of the equivalence suite.
- **Default engine annotations that change a key or the presence of a field** (`@SerdeKey`, `@SerdeSkip`, `@SerdeSkipSerializingIf`, `@SerdeSkipDeserializingIf`, and `@SerdeConfig` when its `key` member or one of its `skip…` members is set) on a class converted by Gson or Jackson: explicit error that names the equivalent of the chosen engine, rather than a file with different keys. A `@SerdeConfig` that carries only comments, default values or assertions is not concerned: it is applied like the metadata annotations.
- **Metadata annotations** (`@SerdeComment`, `@SerdeDefault`, `@SerdeAssert`, and the matching members of `@SerdeConfig`): applied identically with the three engines, by the metadata layer (User Story 2).
- **Naming strategy and engine rename**: when a naming strategy of the fork is applied to the engine instance, an explicit rename of the engine (`@SerializedName`, `@JsonProperty` with a name) wins. The naming policies built into the engine may differ from those of the fork (`maxHP` gives `max-h-p` with the Gson one, `max-hp` with the fork one): only the bridge guarantees the same keys as the default engine.
- **Missing key** on read: without a declared default value, the default engine fails; Gson and Jackson keep the construction value of the field, according to their setting. With `@SerdeDefault`, the metadata layer applies the default value like the default engine. Without it, the behavior of the chosen engine is kept and documented; the equivalence suite covers complete configurations. A record read by the default engine receives neither default value nor assertion; the metadata layer does the same.
- **Read into an existing object**: Gson cannot fill an already built object. The module MUST do it anyway (FR-018): it is the only loading path of NTConfig.
- **Key order**: the key order of the file is the insertion order in the configuration, decided by the engine. It MUST be the declaration order, as with the default engine. The default engine never sorts: it follows the declaration order, and configurations keep the insertion order (setting `nightconfig.preserveInsertionOrder`, active by default). The modules follow the same rule: if the supplied instance sorts properties alphabetically, whatever the default setting of the engine version, the module neutralises this sort (FR-004). An order explicitly requested by an engine annotation stays respected.
- **Engine output options** (indentation, HTML escaping): no effect, since the text of the file is written by the format of the fork, not by the engine.
- **Dictionary with non-textual keys**: converted as by the default engine, or explicit error at the field path if the engine cannot write these keys as text.
- **Combined engines**: writing with the default engine and reading with Gson (or the reverse) stays possible (rule C3 of spec 001); key access returns those of the engine queried.
- **Gson version**: the module is guaranteed only within the documented version range, tested at both of its bounds; outside this range, nothing is promised.
- **Jackson 2.x**: a Jackson 2.x instance or module cannot be passed to the Jackson module, which targets Jackson 3.x (different packages); the documentation says so.
- **Polymorphism**: a polymorphic adapter registered by the developer on their Gson instance works like any adapter, but the case is neither guaranteed nor tested (out of scope).

## Requirements *(mandatory)*

### Functional Requirements

**Modules and dependencies**

- **FR-001**: The fork MUST provide a Gson conversion engine and a Jackson conversion engine, distinct from each other and from the existing modules (`core`, formats, test modules). Each MUST implement the write and read contracts of spec 001, in both directions (object → configuration, configuration → new object, existing object, record).
- **FR-002**: Gson and Jackson MUST NOT become dependencies, transitive or not, of `core`, of the format modules, nor of a project that does not depend on the matching module.
- **FR-003**: The Gson module MUST NOT embed Gson nor impose it as a runtime dependency: it uses the version provided by the environment (Minecraft, server), within a documented supported range. A project outside such an environment adds Gson itself.
- **FR-004**: Each module MUST allow building, from an engine instance already configured by the developer, a conversion context ready to be attached to a configuration. The module MUST NOT change the supplied settings, except what FR-011 to FR-017 require (nulls, numbers, enums, key order, object construction) and, on the request of the caller, the application of a naming strategy of the fork (FR-042).
- **FR-005**: Typed access to the values (read and write, with a class or a generic type) of a configuration to which this context is attached MUST go through the chosen engine.

**Conversion**

- **FR-010**: The annotations and adapters of the chosen engine MUST be respected on write and on read: rename, alternate names on read, field exclusion, naming strategy, type adapters and adapter factories for Gson, serializers, deserializers and modules for Jackson.
- **FR-011**: A configuration written by one of these engines MUST NOT contain any engine-specific object: a section becomes a configuration created by the received supplier, a list a list, a scalar a type accepted by the format (rule S1).
- **FR-012**: Every conversion error MUST be raised as a conversion error of the fork (or assertion error), with the native error of the engine in question (rules S2 and D1). It MUST name the path of the field in question, in configuration keys and with list indexes, and this path MUST be usable by an integrator without parsing the text of the message.
- **FR-013**: A null value MUST produce the same entry as with the default engine, whatever the null omission setting of the engine (rule S3).
- **FR-014**: A number MUST keep its nature in both directions: an integer stays an integer (including towards an untyped target), a decimal stays a decimal, without loss of precision.
- **FR-015**: Enum constants MUST be written and read under their custom serialized name when the engine defines one; an unknown name on read MUST give an error at the field path.
- **FR-016**: The keys of a section MUST be written in the declaration order of the fields, properties or components, as with the default engine, unless an order is explicitly requested by an engine annotation.
- **FR-017**: A type the engine cannot construct MUST give a conversion error that names the field path and the type, never a null value nor a partially built object. Records MUST be supported in both directions by both engines.
- **FR-018**: Read into an existing object MUST be supported by both engines: the fields whose key is present are replaced, the others keep their value.
- **FR-019**: On a class converted by Gson or Jackson, an annotation of the default engine that changes a key or the presence of a field (`@SerdeKey`, `@SerdeSkip` and its conditional variants, `@SerdeConfig` only when its `key` member or a `skip…` member is set) MUST cause an explicit error that names the equivalent of the chosen engine, or states that there is none (skip a field according to its value, or on read only).

**Key access**

- **FR-020**: The fork MUST offer an access that, for a given class and a configured engine, returns for each field (property, for Jackson) or record component: the written key, the alternate names accepted on read, and whether it is skipped on write, on read or in both directions, always or only according to its value (a field skipped under condition stays a declared key).
- **FR-021**: The same access MUST indicate whether a given type is written as a section (whose keys are described) or as an opaque value (handled by an adapter, a serializer or a module), including for the adapters registered on the engine instance. It MUST also return, for an enum, the written name of each constant.
- **FR-022**: This access MUST be available the same way for the default engine, Gson and Jackson. It is added without modifying any existing signature (compatibility check of spec 001).
- **FR-023**: The answers of the access MUST match exactly what the engine writes and reads; a test MUST verify it for each engine.
- **FR-024**: The constructs whose keys are not described field by field (`@JsonUnwrapped`, any-getter and any-setter of Jackson) MUST give an explicit error, on conversion as on key access.
- **FR-025**: Queried about an external engine that does not offer this access, the fork MUST return an explicit "not available" answer, distinct from a class without key.

**Delivery and verification**

- **FR-030**: The Gson module MUST be shipped before the Jackson module; the Jackson module may follow in a later version.
- **FR-031**: An equivalence suite MUST compare, for the common types (scalars, enums, nested sections, records, lists, dictionaries), the written configuration (keys, key order, values, types) and the object read back by each alternative engine with those of the default engine, in every format of the fork.
- **FR-032**: The Gson module MUST be tested at both bounds of its supported version range.
- **FR-033**: The user documentation (README of the fork) MUST describe, for each engine: how to build and attach the context, apply a naming strategy of the fork, the supported version range, the equivalence between the annotations of the default engine and those of the engine, and the known gaps with the default engine (missing keys without default value, types out of equivalence, unsupported constructs).

**Metadata and naming of the fork**

- **FR-040**: `core` MUST offer a public metadata layer independent of the engine, which applies the metadata annotations of the fork from key access (FR-020): comments (including the joining of several comments on one field), default values (supplier in the class or in another class, conditions on the value, write or read phase), assertions.
- **FR-041**: The Gson and Jackson modules MUST apply this layer, so that `@SerdeComment`, `@SerdeDefault`, `@SerdeAssert` and the matching members of `@SerdeConfig` are applied identically with the three engines: same comments, same default values under the same conditions, same assertion errors. The behavior of the default engine MUST NOT change.
- **FR-042**: Each module MUST allow applying a naming strategy of the fork to the engine instance, so that the keys produced are those of the default engine with the same strategy. An explicit rename of the engine MUST win over this strategy.

### Key Entities

- **Conversion engine**: implementation of the write and read contracts of spec 001 (default, Gson, Jackson), carried by the conversion context attached to configurations.
- **Engine instance**: Gson or Jackson object configured by the developer (annotations taken into account, adapters, modules, naming strategy); it is authoritative for the conversion.
- **Key description of a type**: section or opaque value; for a section, for each field, property or component, the written key, the alternate names and the direction in which it is skipped; for an enum, the written name of each constant. "Not available" for an engine that cannot provide it.
- **Metadata layer**: engine-independent application of the comments, default values and assertions of the fork, on the keys described by key access.
- **Naming bridge**: application of a naming strategy of the fork to the instance of an engine.
- **Error path**: sequence of configuration keys and list indexes that leads to the value in question.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100 % of the cases of the equivalence suite pass with Gson in every format of the fork, key order included; then 100 % with Jackson.
- **SC-002**: A project that depends on `core` and on a format module, without an engine module, has exactly the same dependencies as before this feature.
- **SC-003**: On all the tested error cases (non-constructible type, unknown constant, value of a wrong type, annotation of the default engine that changes a key, unsupported construct), 100 % raise an error of the fork that carries the field path; no Gson or Jackson exception surfaces alone.
- **SC-004**: For 100 % of the fields, properties, components, adapted types and constants of the test models, the answers of key access match what each of the three engines writes and reads.
- **SC-005**: On the test metadata model, 100 % of the comments, default values and assertion errors are identical with the three engines, and a file written by the default engine is read back then rewritten by Gson with the same naming strategy without any unrecognized key.
- **SC-006**: 100 % of the existing test suite of the fork passes unmodified, and the API compatibility check reports no break.
- **SC-007**: A developer who knows Gson plugs the Gson engine onto an existing configuration in less than 10 minutes from the documentation.

## Assumptions

- The extension point of spec 001 (User Story 1) is shipped in `dev` and does not change. This spec adds to `core` the key access and the metadata layer, in fork-specific files (constitution, principle I), except minimal additions in three upstream files: `SerdeException` and `SerdeAssertException` for the error path (FR-012), `ObjectSerializer` so that the key access of the default engine finds the serializer of a type (FR-022); the default engine keeps its own handling of the annotations.
- The modules follow the convention of the existing modules: one module per engine, published under the module name (for example `serde-gson` and `serde-jackson`, group `re.neotamia.night-config`). The final name is fixed in the plan.
- Gson is provided by the runtime environment. The supported range goes from **Gson 2.10.1 to 2.15.0** (recorded on 2026-12-13 in the Mojang version manifests):
  - the lower bound is fixed by Java, not by Gson: the fork requires Java 21, and Minecraft moves to Java 21 only in 1.20.5. Versions 1.20 to 1.20.4 (Java 17, Gson 2.10 and 2.10.1) can therefore not load the fork;
  - Minecraft embeds Gson 2.10.1 from 1.20.5 to 1.21.3, 2.11.0 from 1.21.4 to 1.21.10, 2.13.2 from 1.21.11 to 26.1.2 (Java 25), 2.14.0 in 26.2 and 26.3, and 2.15.0 in 26.4;
  - Gson supports records since 2.10, so over the whole range;
  - the upper bound follows the new Minecraft versions; the plan says how to raise it.
- Jackson is not provided by Minecraft: the Jackson module normally depends on Jackson, which is transitive only for the projects that choose this module.
- Jackson major version: 3.x only, the current version, compatible with the Java version of the fork. A Jackson 2.x instance or module cannot be used. The Jackson annotations remain those of 2.x, so the annotated classes of users remain valid. The choice may be reviewed in clarification or at plan level if a consumer needs 2.x.
- The formats of the fork (JSON, TOML, YAML, HOCON) remain the only ones to read and write the text: Gson and Jackson only serve to convert between objects and configurations.

### Out of scope

- Using Gson or Jackson as the parser or writer of the JSON format (the format remains that of the fork).
- Kotlinx.serialization, Moshi or other engines.
- Polymorphism (discriminated types).
- The "unwrapped" and dynamic properties of Jackson (`@JsonUnwrapped`, any-getter, any-setter): refused with an explicit error (FR-024).
- Support for Jackson 2.x (see Assumptions).
- The features of NTConfig: engine choice in its API, declarative constraints, schema, validation report, unknown key detection, migrations (NTConfig spec `003-serialization-engines`).
- Proposing these modules to the upstream project.
