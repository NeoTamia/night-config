# Feature Specification: Replaceable conversion engine and synchronization with upstream night-config

**Feature Branch**: `spec/001-serde-seam-upstream-sync` (from `dev`)

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: breakdown of the NTConfig roadmap (`NTConfig/docs/roadmap.md`, spec D).
(1) Allow plugging in a conversion engine for objects ↔ configuration other than the night-config one
(Gson, Jackson), without losing typed access to values. (2) Port the fixes from the upstream project
(record deserialization, TOML 1.1). (3) Prove with a test that YAML loading cannot build arbitrary
types. (4) Know at any time what has been ported from the upstream project and what has not.

## Role of this spec in the whole

The [`003-serde-engines`](../003-serde-engines/spec.md) spec (Gson and Jackson engines, in the fork)
depends on the extension point defined here (User Story 1). The NTConfig spec
`003-serialization-engines` (integration of these engines into NTConfig) depends on it in turn. The
rest of this spec is independent of NTConfig but conditions its reliability.

## Clarifications

### Session 2026-12-01

- Q: YAML: when a file contains an unknown tag, what behavior is shared by the two read paths? → A:
  Rejection by default (a read error that names the tag and its position) on both paths, with an
  explicit setting of the YAML format that allows ignoring the tag and keeping the raw data (string,
  list, table).
- Q: Is the upstream commit `7d4b04f` (reading of TOML hexadecimal integers ending with E/e),
  published after the analysis, ported in this spec? → A: Yes, with the TOML 1.1 batch and its test.
- Q: Do the read contract and typed access accept generic types (e.g. list of objects)? → A: Yes:
  the read contract accepts a generic type, and typed access gains variants that take a generic type,
  added without breaking the existing signatures.
- Q: Against which reference version does the API compatibility check compare, and is it blocking? →
  A: Against the latest published release of the fork (NeoTamia Maven repository, 3.10.5 today),
  fetched automatically; the check runs on every PR and makes it fail in case of a break.
- Q: What form does the alert of the periodic check take? → A: A single open tracking notification,
  tagged `upstream-sync`, which lists all upstream commits missing from the registry, updated on
  every run and closed automatically when the registry is up to date.

### Session 2026-12-03

- Q: Must reading a record apply the naming strategy, like writing does, even if that changes the
  keys read for records read with a strategy other than identity? → A: Yes, this is the intended
  behavior. It is announced in the changelog of the next night-config version, which will also bring
  comment preservation (spec 002).
- Q: Must `dev` be merged into `main` on purpose to enable the periodic check? → A: No. It will
  start working at the next release, when the workflow reaches `main`.

## Actors

- **Integrator** (NTConfig first of all): plugs its own conversion engine into the fork.
- **Fork user**: loads and saves configurations (records, TOML, YAML).
- **Fork maintainer**: tracks and ports the changes of the upstream night-config project.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Plugging in an alternative conversion engine (Priority: P1)

An integrator provides its own implementation of object → configuration and configuration → object
conversion (for example based on Gson) and gives it to the conversion context attached to
configurations. Typed access to the values of a configuration (reading or writing a value directly as
an object) then uses this engine. The current engine remains the default and existing code keeps
working without modification.

**Why this priority**: Unblocks the Gson and Jackson engines on the NTConfig side. Today, the two
conversion components are concrete non-extensible classes and the context only accepts them.

**Independent Test**: Write, in the tests, a minimal engine that converts a simple object; plug it
into a context; check that typed writing then reading go through this engine and give the original
object. Run the existing test suite without modification: it passes.

**Acceptance Scenarios**:

1. **Given** a custom engine plugged into the conversion context, **When** a value is written and then
   read back in a typed way, **Then** both operations go through the custom engine.
2. **Given** existing code that creates the context with the current components, **When** it is
   recompiled against the new version, **Then** it compiles and behaves identically.
3. **Given** the contract of the extension point, **When** an integrator implements it, **Then** it
   only has to provide the conversion operations (object → configuration, configuration → existing
   object, configuration → new object, configuration → record), without a registration mechanism
   specific to the current engine.
4. **Given** a custom engine that meets an invalid value, **When** it reports the error, **Then** it
   can use the same error types as the current engine (conversion and assertion), so that the caller
   has only one error type to handle.
5. **Given** a custom engine plugged in and a value that is a list of objects, **When** it is read back
   in a typed way by giving the generic type (list of this object type), **Then** the engine receives
   this full generic type and the read returns a list of objects of the right type.

---

### User Story 2 - Safe YAML loading, proven by a test (Priority: P1)

A user loads an untrusted YAML file (provided by a third party, downloaded). Loading can in no case
build an object of an arbitrary class, whatever the type of the target configuration (with or without
comments).

**Why this priority**: Safety. The upstream project hardened its YAML loading; the fork uses another
YAML library and two distinct read paths, including the one used by NTConfig. Safety must be proven by
a test, not assumed.

**Independent Test**: Load a YAML file containing a tag requesting the construction of a given Java
class, through each of the two read paths; check that no instance is created.

**Acceptance Scenarios**:

1. **Given** a YAML file containing an arbitrary class construction tag, **When** it is loaded into a
   configuration without comments, **Then** no instance of the class is created and loading fails with
   a read error that names the tag and its position.
2. **Given** the same file, **When** it is loaded into a configuration with comments, **Then** the
   behavior is identical.
4. **Given** the YAML format configured to ignore unknown tags, **When** the same file is loaded by
   either path, **Then** no instance is created and the value is kept as raw data (string, list or
   table), never as an internal object of the YAML library.
3. **Given** a file with a large number of nested aliases ("alias bomb"), **When** it is loaded,
   **Then** loading fails quickly with an explicit error.

---

### User Story 3 - Record deserialization fixed (Priority: P2)

A user deserializes a configuration into a record. The fixes made by the upstream project (record cases
that failed, unclear error message) apply to the fork.

**Why this priority**: Records are a common declaration mode for NTConfig configurations; the fixes
already exist and touch a single file.

**Independent Test**: Run on the fork the record tests added by the upstream project with these fixes.

**Acceptance Scenarios**:

1. **Given** the record cases fixed by the upstream project, **When** their tests are run on the fork,
   **Then** they pass.
2. **Given** a configuration incompatible with the target record, **When** deserialization fails,
   **Then** the message identifies the record and the component at fault.
3. **Given** an object and a record read with the same naming strategy (for example `snake_case`),
   **When** a configuration written by the fork is read back, **Then** the record components are read
   with the same keys as the fields: `@SerdeKey` first, then the naming strategy.

---

### User Story 4 - TOML 1.1 (Priority: P2)

A user reads and writes TOML files using the TOML 1.1 novelties supported by the upstream project.

**Why this priority**: Conformity fix already available in the upstream project; mechanical port.

**Independent Test**: Run on the fork the TOML 1.1 tests added by the upstream project.

**Acceptance Scenarios**:

1. **Given** the TOML 1.1 test files of the upstream project, **When** they are read and then rewritten
   by the fork, **Then** the corresponding tests pass.
2. **Given** an existing TOML 1.0 file, **When** it is read and then rewritten, **Then** the result is
   unchanged compared to the previous version of the fork.
3. **Given** a hexadecimal integer ending with `E` or `e` (e.g. `0xBEE`), **When** it is read, **Then**
   it is read as an integer, as in the upstream project.

---

### User Story 5 - Sync registry and alert (Priority: P3)

The maintainer consults a registry that lists each change of the upstream project after the fork base
with its status: ported (and where), pending, or declined (with the reason). A periodic check
notifies them when a new change appears in the upstream project.

**Why this priority**: Avoids discovering missed fixes after the fact; changes nothing for users in
the short term.

**Independent Test**: Compare the list of changes of the upstream project since the fork base with the
registry: each one has a status. Trigger the periodic check manually with an unlisted change: the
single notification is created or updated; a second run does not create another one.

**Acceptance Scenarios**:

1. **Given** the registry, **When** the maintainer consults it, **Then** they find the fork base
   and each later change of the upstream project with a status.
2. **Given** a new change in the upstream project not present in the registry, **When** the periodic
   check runs, **Then** a single tracking notification is created or updated to list this change,
   without duplicates on the following runs; once the change is recorded in the registry, the next run
   closes the notification.
3. **Given** a ported change, **When** the maintainer integrates it, **Then** the documented procedure
   (including the adaptation of package names) allows porting it without manual rewriting.

---

### Edge Cases

- Third-party code that extended or referenced the concrete conversion classes: the extension point
  must not break any existing public signature.
- Custom engine that does not handle records: it must be able to report it with an explicit error
  rather than a silent behavior.
- Upstream fix that touches a file already heavily modified in the fork: status "pending" with a
  conflict note rather than a silent partial port.
- Upstream change irrelevant to the fork (e.g. hardening of a YAML library the fork no longer uses):
  status "declined" with the reason and, if relevant, the test that proves the fork is not concerned.
- YAML file with comments containing a legitimate custom tag: rejected by default on both paths;
  readable by enabling the setting that ignores unknown tags (the value is then kept as raw data).

## Requirements *(mandatory)*

### Functional Requirements

**Extension point**

- **FR-001**: The fork MUST define a write contract (object → configuration) and a read contract
  (configuration → existing object, → new object, → record), limited to conversion operations.
- **FR-002**: The current conversion components MUST implement these contracts without a behavior
  change.
- **FR-003**: The conversion context attached to configurations MUST accept any implementation of
  these contracts, while keeping the current ways of building it.
- **FR-004**: Typed access to the values of a configuration MUST go through the context contracts, and
  therefore through the plugged engine.
- **FR-008**: The read contract MUST accept a generic target type (e.g. list or table of objects), not
  only a class. Typed access MUST offer, in addition to the existing variants, read variants that take
  a generic type; they are added without modifying the existing signatures.
- **FR-005**: The conversion and assertion error types MUST be creatable by an external engine.
- **FR-006**: The contracts MUST NOT expose the registration of converters, type adapters or naming
  strategies specific to the current engine.
- **FR-007**: An existing public signature MUST NOT be removed or modified in an incompatible way.
- **FR-009**: API compatibility MUST be checked automatically against the latest published release of
  the fork (fetched without manual file copying), on every PR, and a break MUST make the PR fail.

**YAML safety**

- **FR-010**: A test MUST demonstrate, for each of the two YAML read paths (configuration with and
  without comments), that no arbitrary class is instantiated from a tag.
- **FR-011**: Faced with an unknown tag, both paths MUST, by default, reject the file with a read
  error that names the tag and its position. An explicit setting of the YAML format MUST allow,
  instead, ignoring the tag and keeping the raw data (string, list, table); this mode is also
  identical on both paths. An internal object of the YAML library MUST NOT be stored in a
  configuration.
- **FR-012**: The existing limits (number of aliases, duplicate keys, recursive keys) MUST be covered
  by tests on both paths.

**Porting the fixes**

- **FR-020**: The upstream fixes about record deserialization and the associated error message MUST be
  ported, with their tests.
- **FR-024**: The configuration key of a record component MUST be resolved like that of a field:
  `@SerdeKey` (or `@SerdeConfig`) first, then the naming strategy. This is an intended behavior change
  for records read with a strategy other than identity, and it MUST be announced in the changelog of
  the version that publishes it.
- **FR-021**: The TOML 1.1 support of the upstream project MUST be ported, with its tests.
- **FR-023**: The upstream fix for reading TOML hexadecimal integers ending with `E`/`e` (`7d4b04f`,
  published after the analysis) MUST be ported with the TOML 1.1 batch, with its test.
- **FR-022**: The documentation fixes of the upstream project MUST be ported when they concern files
  existing in the fork.

**Synchronization**

- **FR-030**: The fork MUST contain a sync registry indicating the fork base and, for each later change
  of the upstream project, its status (ported, pending, declined) and a justification for declined
  changes. Merge commits are not listed, their content being that of the commits they merge.
- **FR-031**: A documented procedure MUST allow porting an upstream change by automatically adapting
  package names.
- **FR-032**: An automated periodic check MUST report the upstream changes missing from the registry,
  without creating duplicates: a single open tracking notification (label `upstream-sync`) lists all
  unlisted changes, is updated on every run, and is closed automatically when the registry covers all
  changes.

### Key Entities

- **Write contract / read contract**: conversion operations an engine must provide.
- **Conversion context**: carried by configurations, it holds the active write engine and read engine.
- **Sync registry**: fork base + list of upstream changes with status and justification.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% of the existing fork test suite passes without modification after the introduction
  of the extension point.
- **SC-002**: A minimal conversion engine is plugged in by implementing at most two contracts, without
  depending on any internal class of the current engine.
- **SC-003**: 0 arbitrary class instantiation across all malicious YAML test files, on both read paths.
- **SC-004**: 100% of the record, TOML 1.1 and TOML hexadecimal integer tests ported from the upstream
  project pass.
- **SC-005**: 100% of the upstream changes after the fork base have a status in the registry.
- **SC-006**: A new upstream change is reported to the maintainer within 7 days of its publication.
- **SC-007**: The API compatibility check against the latest published release of the fork passes on the
  PR of this spec, without any exclusion added for the touched classes.

## Assumptions

- The work starts from the `dev` branch of the fork, which is 10 commits ahead of `main` (new types
  supported by the conversion: arbitrary-precision numbers, dates and times, extraction of key
  validation).
- The upstream project is `TheElectronWill/night-config`; the fork base is commit `a3f403b`
  (2025-08-08). At the time of the analysis, 14 later commits existed, 11 of them outside merges
  (records, TOML 1.1, YAML hardening, documentation, build). Two more have arrived since: `7d4b04f`
  (TOML fix for hexadecimal integers, 2026-11-21), which enters the scope, and its merge `a971a95`. As
  of 2026-12-01, there are 16 commits, 12 of them outside merges.
- The YAML hardening of the upstream project targets a YAML library the fork no longer uses; it is
  expected to be "declined" with a test proving the fork is not concerned (US2), rather than ported as
  is.
- The conversion context, the type adapters and the naming strategy are specific to the fork; the
  concrete conversion components come from the upstream project but already diverge, so adding the
  extension point does not noticeably increase the synchronization cost.
- The periodic check runs on the Git hosting of the fork (scheduled task) and notifies through issue
  tracking. GitHub only runs a scheduled task from the default branch (`main`): it will start working
  at the next release, without an early merge of `dev` into `main`. SC-006 is measured from that
  release.
- The record key change (FR-024) is published with the next night-config version, together with comment
  preservation (spec 002).

### Out of scope

- Going back to the upstream project package names (separate decision, even if it would simplify
  synchronizations).
- Changing the fork version numbering scheme to reflect the upstream version (separate decision).
- The Gson and Jackson engines themselves (spec [`003-serde-engines`](../003-serde-engines/spec.md))
  and their integration into NTConfig (NTConfig spec `003-serialization-engines`).
- Any modification of the configuration specification (`ConfigSpec`) of the upstream project.
- Proposing the extension point to the upstream project (desirable but out of this scope).
