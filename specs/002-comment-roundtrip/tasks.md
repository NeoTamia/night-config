# Tasks: Keeping YAML and TOML comments on round trip

**Input**: design documents of `/specs/002-comment-roundtrip/`

**Prerequisites**: [plan.md](plan.md) (mandatory), [spec.md](spec.md) (mandatory, user
stories), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/),
[quickstart.md](quickstart.md), `.specify/memory/constitution.md`

**Tests**: mandatory. The constitution (principle V) and the plan (§ "Implementation order",
step 1) impose tests first, and SC-001 to SC-005 bear on the corpus. Each test task
is written and fails before the implementation task it covers.

**Organization**: the tasks are grouped by user story, in the priority order of
[spec.md](spec.md), so that each story stays implementable and testable alone.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: user story of [spec.md](spec.md) (US1 to US5). The Setup, Foundational
  and Polish phases carry none.
- Each description gives the exact file path, at the repository root.

## Path Conventions

Multi-module Gradle repository (`settings.gradle.kts`): `core/`, `yaml/`, `toml/`, `hocon/`, `json/`,
`test-shared/`, `test-multiple/`. One source set per module, package
`re.neotamia.nightconfig.<module>`. The shared reference corpus goes into
`test-shared/src/main/resources/comments/` ([contracts/format-rules.md](contracts/format-rules.md) § 1);
`yaml`, `toml`, `core` and `test-multiple` already have `testImplementation(project(":test-shared"))`.

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: green base and corpus scaffolding, common to all the formats.

- [X] T001 Check the working base before any modification: JDK 21 active, `./gradlew test-everything` and `./gradlew japicmp` green on the current branch, `japicmp` task present in `build.gradle.kts` (prerequisite of [quickstart.md](quickstart.md) and of SC-004)
  - _Note: the base is not green before modification, and it is not due to this spec: `TomlWriterTest.writeCategoryAndValueComments` fails (header spacing, upstream PR #20 / US1), `:test-multiple:test` has 12 `StandardTomlTests` failures (`invalid/…`) and `japicmp` cannot run without the fix of spec 001. Measured before any modification; see T048._
  - _Verified on `feat/002-comment-roundtrip-formats` (from `origin/dev`, spec 001 and PR #20 merged): JDK 21 (Corretto 21.0.11), `./gradlew test-everything japicmp --continue` BUILD SUCCESSFUL. Counts: `core` 382 tests, `yaml` 109 (15 ignored), `toml` 82 (18 ignored), `json` 25, `hocon` 11, `test-multiple` 1797, 0 failure; `japicmp` passes. The base is therefore green here._
- [X] T002 Create the corpus scaffolding: directory `test-shared/src/main/resources/comments/` and loader `test-shared/src/main/java/re/neotamia/sharedtests/CommentCorpus.java` returning, for a case name and an extension, the input text and the expected text (convention `X.<ext>` / `X.expected.<ext>` of [contracts/format-rules.md](contracts/format-rules.md) § 1); no JUnit dependency in this module

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: layout types and plumbing of `core`, without which no story starts.

**⚠️ CRITICAL**: no user story starts before the end of this phase.

- [X] T003 [P] Create the `CommentPosition` enumeration (`BEFORE`, `INLINE`, `AFTER`) in `core/src/main/java/re/neotamia/nightconfig/core/CommentPosition.java`
- [X] T004 [P] Create the `CommentTarget` enumeration (`KEY`, `VALUE`) in `core/src/main/java/re/neotamia/nightconfig/core/CommentTarget.java`
- [X] T005 Create `UnmodifiableListComments` with its nested record `ListFingerprint` (`of(List<?>)`, `matches(List<?>)`) in `core/src/main/java/re/neotamia/nightconfig/core/UnmodifiableListComments.java`, implementing the fields constrained by `data-model.md` § 3 `UnmodifiableListComments.above` (multi-line), `data-model.md` § 3 `UnmodifiableListComments.inline` (one line) and `data-model.md` § 3 `UnmodifiableListComments.fingerprint` (noted on read, copied as is, never recomputed by the library)
- [X] T006 Create `ListComments` in `core/src/main/java/re/neotamia/nightconfig/core/ListComments.java` (`setAbove`, `setInline`, `setFingerprint`, `clear`; `null` or empty removes and returns the previous value, contract [comment-layout-api](contracts/comment-layout-api.md) § 3)
- [X] T007 Create `UnmodifiableCommentLayout` in `core/src/main/java/re/neotamia/nightconfig/core/UnmodifiableCommentLayout.java`, respecting `data-model.md` § 1 (the header and the comment before the key are **not** in the layout: they stay `getHeaderComment` and `commentMap`), `data-model.md` § 2 `CommentLayout.footer` (read by `getFooterComment`) and `data-model.md` § 2 `CommentLayout.blankLinesBeforeFooter`
- [X] T008 Create `CommentLayout` in `core/src/main/java/re/neotamia/nightconfig/core/CommentLayout.java`, implementing the fields constrained by `data-model.md` § 2 `CommentLayout.inlineKey` (a single line), `data-model.md` § 2 `CommentLayout.afterKey` (multi-line), `data-model.md` § 2 `CommentLayout.beforeValue` (multi-line, target of the fold of the item comments), `data-model.md` § 2 `CommentLayout.inlineValue` (a single line), `data-model.md` § 2 `CommentLayout.afterValue` (multi-line), `data-model.md` § 2 `CommentLayout.listComments` (direct key → `ListComments`), `data-model.md` § 2 `CommentLayout.blankLinesBefore` (≥ 0, 0 is not stored), as well as `removeEntry`, `removeListComments` and `clear`
- [X] T009 [P] Write `CommentLayoutTest` (red) in `core/src/test/java/re/neotamia/nightconfig/core/CommentLayoutTest.java`: L3 (a multi-line `INLINE` is refused by `IllegalArgumentException`, `BEFORE` and `AFTER` accept it), the six positions are independent two by two, `blankLinesBefore` at 0 is not stored and `isEmpty` reflects it; the pair `(KEY, BEFORE)` is refused by `IllegalArgumentException` ([contracts/comment-layout-api.md](contracts/comment-layout-api.md) § 3)
- [X] T010 Implement `SimpleCommentLayout` in `core/src/main/java/re/neotamia/nightconfig/core/SimpleCommentLayout.java` (concurrent maps when the configuration is, `data-model.md` § 2); refuse `(KEY, BEFORE)`, which stays the comment of `getComment` of the configuration ([contracts/comment-layout-api.md](contracts/comment-layout-api.md) § 3)
- [X] T011 [P] Add the default method `getCommentLayout()` to `core/src/main/java/re/neotamia/nightconfig/core/UnmodifiableCommentedConfig.java` (returns `null`) and the covariant override in `core/src/main/java/re/neotamia/nightconfig/core/CommentedConfig.java`, including the delegated `unmodifiable()` view ([comment-layout-api](contracts/comment-layout-api.md) § 2)
- [X] T012 Carry the layout in `core/src/main/java/re/neotamia/nightconfig/core/AbstractCommentedConfig.java`: `remove(path)` and `clear()` remove the layout of the removed entries, `clearComments()` empties it recursively, `set` keeps it (L2 and lifecycle of `data-model.md` § 2; `core/src/main/java/re/neotamia/nightconfig/core/SimpleCommentedConfig.java` inherits it)
- [X] T013 Write the delegation test (red) in `core/src/test/java/re/neotamia/nightconfig/core/CommentLayoutDelegationTest.java`: each implementation and wrapper of `core` returns a layout that reflects the writes made by another view on the same configuration, and an unmodifiable view returns an unmodifiable view ([comment-layout-api](contracts/comment-layout-api.md) § 6)
- [X] T014 [P] Delegate `getCommentLayout()` in `core/src/main/java/re/neotamia/nightconfig/core/concurrent/StampedConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/concurrent/SynchronizedConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/conversion/AbstractConvertedCommentedConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/conversion/ConvertedCommentedConfig.java` and `core/src/main/java/re/neotamia/nightconfig/core/conversion/ConvertedCommentedFileConfig.java`
- [X] T015 [P] Delegate `getCommentLayout()` in `core/src/main/java/re/neotamia/nightconfig/core/file/AsyncFileConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/file/AutoreloadFileConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/file/AutosaveCommentedFileConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/file/CheckedCommentedFileConfig.java` and `core/src/main/java/re/neotamia/nightconfig/core/file/SyncFileConfig.java`
- [X] T016 [P] Delegate `getCommentLayout()` in `core/src/main/java/re/neotamia/nightconfig/core/utils/CommentedConfigWrapper.java`, `core/src/main/java/re/neotamia/nightconfig/core/utils/ConcurrentCommentedConfigWrapper.java`, `core/src/main/java/re/neotamia/nightconfig/core/utils/FakeCommentedConfig.java` and `core/src/main/java/re/neotamia/nightconfig/core/utils/FakeUnmodifiableCommentedConfig.java`

**Checkpoint**: the layout types exist, all the views delegate them, the delegation
test passes. The stories can start.

---

## Phase 3: User Story 1 - Comments above and at end of line kept (Priority: P1) 🎯 MVP

**Goal**: each comment above a key and at end of line (of the key as of the value)
comes back to its place, with the same text, in YAML and in TOML; the twin positions of TOML are
written one after the other and read back merged.

**Independent Test**: `./gradlew :yaml:test --tests '*CommentRoundTripTest*'` and
`./gradlew :toml:test --tests '*CommentRoundTripTest*'` on the cases `above-inline`,
`key-value-positions`, `multiline-values` and `inline-collections`: write of the read identical
to the expected file, second write identical to the first, each position read back separately by
the API.

### Tests for User Story 1 ⚠️

> **NOTE: write these tests first, check them red before any implementation**

- [X] T017 [P] [US1] Add the YAML entries and expected files of the corpus for `above-inline`, `key-value-positions`, `multiline-values` and `inline-collections` in `test-shared/src/main/resources/comments/` (`above-inline.yaml`, `above-inline.expected.yaml`, likewise for the three others); `above-inline` starts with a block stuck to the first key, without a blank line (Q4, it is not a header); multi-line, `#` and inner spaces included ([contracts/format-rules.md](contracts/format-rules.md) § 1)
  - _Note: the four cases are enabled and green in `CommentRoundTripTest` YAML (`écrire(lire(X)) == X.expected` and stability). `multiline-values.yaml` has lost the blank line placed just after the `folded:` block: the engine counts it in the scalar block, so it cannot come back, and R4/Q3 does not see it._
- [X] T018 [P] [US1] Add the TOML entries and expected files of the four same cases in `test-shared/src/main/resources/comments/` (`*.toml`, `*.expected.toml`), the expected file of `key-value-positions` showing the merge of the twin positions ([contracts/format-rules.md](contracts/format-rules.md) § 1 and § 4)
  - _Note: the four TOML cases are enabled and green in `CommentRoundTripTest` (`écrire(lire(X)) == X.expected` and stability); `key-value-positions.expected.toml` shows the twin positions written one after the other then read back merged._
- [X] T019 [US1] Write `CommentRoundTripTest` YAML (red) in `yaml/src/test/java/re/neotamia/nightconfig/yaml/CommentRoundTripTest.java`: `écrire(lire(X)) == X.expected` character by character, `écrire(lire(X.expected)) == X.expected` (FR-013), presence of each position checked by the layout API, header counted once only (SC-001 to SC-003)
  - _Note: `@Disabled` removed, the nine tests are green. The assertion on the comment of `first` of the `above-inline` case expects the two lines of the block stuck to the key ("before the first key\non two lines"): the expected file writes both of them, a single line was an error of the test._
- [X] T020 [US1] Write `CommentRoundTripTest` TOML (red) in `toml/src/test/java/re/neotamia/nightconfig/toml/CommentRoundTripTest.java` with the same assertions, plus that of the merged read back of the twin positions
  - _Note: `@Disabled` removed, the nine cases and `lists-changed` are green._
- [X] T021 [P] [US1] Add the TOML regression tests in `toml/src/test/java/re/neotamia/nightconfig/toml/TomlParserTest.java` and `toml/src/test/java/re/neotamia/nightconfig/toml/TomlWriterTest.java`: the end of line comment is no longer merged with the one above, the stray space `#  above a` disappears (FR-012), control characters stay refused by `TomlParser.setComment` (`data-model.md` § 5)
  - _Note: the four tests are enabled and green: `testTheEndOfLineCommentIsNotMergedWithTheOneAbove` passes with the end of line of T026 and the write of T027, the three others already passed._
- [X] T022 [P] [US1] Add the YAML regression test of the lost end of line comment in `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlWriterCommentsTest.java`
  - _Note: `@Disabled` removed, green: `a: 1 # inline a` comes back from the "at end of line of the value" position._

### Implementation for User Story 1

- [X] T023 [US1] Create `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlCommentEvents.java`: translation of each position of the layout into `CommentEvent(BLOCK)` or `CommentEvent(IN_LINE)`, with fold into block above when an `IN_LINE` cannot be written in its place (research R5)
  - _Note: `YamlCommentEvents` writes a `CommentEvent(BLOCK)` per line, a `CommentEvent(IN_LINE)` for one line, and folds a multi-line `IN_LINE` into block lines._
- [X] T024 [US1] Assign the positions on YAML read in `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` (research R4): `data-model.md` § 2 `CommentLayout.inlineKey` from `inLineComments` of the node of the key, `data-model.md` § 2 `CommentLayout.afterKey` from `endComments` of the key, `data-model.md` § 2 `CommentLayout.beforeValue` from `blockComments` of the value, `data-model.md` § 2 `CommentLayout.inlineValue` from `inLineComments` of the value, `data-model.md` § 2 `CommentLayout.afterValue` from `endComments` of the value; no merged position (FR-001, FR-010) and text kept after `#` and one optional space (FR-012, the current `trim()` trimming disappears)
  - _Note: done in `YamlParser`; the value positions are not read for an entry whose value is a section (FR-005), and the end of line comment of a collection stays read on the node of the value (`inline-collections` case)._
- [X] T025 [US1] Write the six positions in `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlWriter.java` via `YamlCommentEvents` (FR-011); write nothing at the `(VALUE, *)` positions when the value is a section (FR-005)
  - _Note: `YamlWriter` produces the events itself (`Emitter`), with the fold above the key described in § 3; the text is kept after `#` and one optional space, and the end of line spaces are removed._
- [X] T026 [US1] Assign the positions on TOML read in `toml/src/main/java/re/neotamia/nightconfig/toml/TableParser.java` and `toml/src/main/java/re/neotamia/nightconfig/toml/TomlParser.java` (research R6): the comment that follows the value on the same line goes to end of line of the value and not into the comments above, `[table] # …` goes to end of line of the key, the text is kept after `#` and one optional space (FR-012)
  - _Note: done; the end of line of a simple entry goes to end of line of the value, the one of a `[table] # …` to end of line of the key, the text is kept after `#` and one optional space._
- [X] T027 [US1] Write the end of line positions and the twin positions in `toml/src/main/java/re/neotamia/nightconfig/toml/TableWriter.java` and `toml/src/main/java/re/neotamia/nightconfig/toml/TomlWriter.java`: key then value on the same line, in this order, without loss of text (L5 and `data-model.md` § 6)
  - _Note: done; the twin positions are written key then value on the same line, and the comment of a value that becomes a `[table]` moves to the line of the header._

**Checkpoint**: US1 is functional and testable alone; it is the MVP.

---

## Phase 4: User Story 2 - File header distinct from the first comment (Priority: P1)

**Goal**: a block of comments at the head followed by a blank line is the header, written once only,
and is no longer assigned to the first entry; without a blank line, it belongs to the first key.

**Independent Test**: `./gradlew :yaml:test --tests '*YamlHeaderCommentTest*'` and
`./gradlew :toml:test --tests '*TomlHeaderCommentTest*'`, plus the `header` case of the corpus: the header
appears exactly once and the comment of the first key stays its own.

### Tests for User Story 2 ⚠️

- [X] T028 [P] [US2] Add the YAML entries and expected files of the `header` case in `test-shared/src/main/resources/comments/` (`header.yaml`, `header.expected.yaml`: header, blank line, commented key; the block stuck without a blank line is in `above-inline`, T017, [contracts/format-rules.md](contracts/format-rules.md) § 1)
  - _Note: the two files exist and the case passes in `CommentRoundTripTest` YAML (header written once, comment of the first key separated)._
- [X] T029 [P] [US2] Add the TOML entries and expected files of the `header` case in `test-shared/src/main/resources/comments/` (`header.toml`, `header.expected.toml`)
  - _Note: the two files exist and the case passes in `CommentRoundTripTest` TOML._
- [X] T030 [US2] Extend `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlHeaderCommentTest.java` (red): header and comment of the first key distinct on read, header written once only followed by a blank line, block without a blank line = comment of the first key and no header
  - _Note: upstream PR #20 had already written and implemented them; the three tests are enabled (the `@Disabled` is removed) and green: header and comment of the first key distinct, header written once followed by a blank line, block without a blank line assigned to the first key. Nothing to reimplement._
- [X] T031 [US2] Extend `toml/src/test/java/re/neotamia/nightconfig/toml/TomlHeaderCommentTest.java` (red) with the same three cases
  - _Note: upstream PR #20 had already written and implemented them; the three tests are enabled (the `@Disabled` is removed) and green, with the same three cases as in YAML._

### Implementation for User Story 2

- [X] T032 [US2] Apply the header rule in YAML in `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` (the `BLOCK` lines before the first `BLANK_LINE` of the first key, which are therefore no longer also the comment of that key) and write it once only in `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlWriter.java`, followed by a `CommentEvent(BLANK_LINE)` (`data-model.md` § 1 line "Header", FR-003, Q4)
  - _Note: already done by upstream PR #20 (`parseFileHeader` removes the block and the blank line from the comment of the first key, the writer writes the header once then a blank line); `YamlHeaderCommentTest` is enabled and green (T030). The event production of T025 will have to keep this behavior._
- [X] T033 [US2] Fix the TOML header: in `toml/src/main/java/re/neotamia/nightconfig/toml/TomlParser.java`, `parseHeaderComment` no longer assigns the block to the first entry, and `toml/src/main/java/re/neotamia/nightconfig/toml/TomlWriter.java` writes it once followed by a blank line (FR-003, Q4)
  - _Note: already done by upstream PR #20; `TomlHeaderCommentTest` is enabled and green (T031). The writer writes the header once then a blank line, and `parseFileHeader` no longer assigns it to the first entry._

**Checkpoint**: US1 and US2 work independently, each testable alone.

---

## Phase 5: User Story 3 - End of section and end of file comments (Priority: P2)

**Goal**: the comments after the last entry of a section and at the end of the file survive the
rewrite, in their place, including when all the entries of the section have been removed; the
number of blank lines before each entry and each footer is kept; in TOML, the blank line
rule tells a table footer apart from the next header.

**Independent Test**: `./gradlew :yaml:test --tests '*CommentRoundTripTest*'` and
`./gradlew :toml:test --tests '*CommentRoundTripTest*'` on the cases `footers`, `blank-lines` and
`toml-merge`; plus the test of the section emptied programmatically whose footer is still written.

### Tests for User Story 3 ⚠️

- [X] T034 [P] [US3] Add the YAML entries and expected files of the `footers` case in `test-shared/src/main/resources/comments/` (`footers.yaml`, `footers.expected.yaml`): footers of nested sections on two levels, footer of the root, section whose footer follows sub-sections
  - _Note: enabled and green in `CommentRoundTripTest` YAML (footers of nested sections on two levels, footer of the root)._
- [X] T035 [P] [US3] Add the YAML entries and expected files of the `blank-lines` case in `test-shared/src/main/resources/comments/` (`blank-lines.yaml`, `blank-lines.expected.yaml`, Q3)
  - _Note: enabled and green in `CommentRoundTripTest` YAML, including `getBlankLinesBefore` and `getBlankLinesBeforeFooter`._
- [X] T036 [P] [US3] Add the TOML entries and expected files of the `footers` and `blank-lines` cases in `test-shared/src/main/resources/comments/` (`footers.toml`, `footers.expected.toml`, `blank-lines.toml`, `blank-lines.expected.toml`)
  - _Note: the two cases are green: the footer of a table that has sub-tables follows its last simple entry, then a blank line separates it from the first sub-table header, and the footer of the root comes after all the tables in column 0._
- [X] T037 [P] [US3] Add the TOML entries and expected files of the `toml-merge` case in `test-shared/src/main/resources/comments/` (`toml-merge.toml`, `toml-merge.expected.toml`): `key = value # …`, `[table] # …`, comments after an entry separated or not from the next header by a blank line (`data-model.md` § 6)
  - _Note: the case is green: the twin positions of the end of line and of the lines after the entry, and the sharing table footer / root footer at the end of the file._
- [X] T038 [US3] Extend the footer and blank line tests (red) in `yaml/src/test/java/re/neotamia/nightconfig/yaml/CommentRoundTripTest.java` and `toml/src/test/java/re/neotamia/nightconfig/toml/CommentRoundTripTest.java`, and add to `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlParserTest.java` the case of a section whose entries have all been removed programmatically and whose footer is still written (US3 scenario 3)
  - _Note: extended and green on both sides; the YAML case of the section emptied programmatically is in `YamlParserTest.testTheFooterOfAnEmptiedSectionIsKeptButNotWritten`._

### Implementation for User Story 3

- [X] T039 [US3] Assign the footer and the blank lines on YAML read in `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java`: `BLOCK` lines of column greater than the key that carries them (section deduced from the indentation), `endComments` of the root distributed in the same way, counting of the leading `BLANK_LINE` (research R4) — `data-model.md` § 2 `CommentLayout.footer`, `data-model.md` § 2 `CommentLayout.blankLinesBeforeFooter`, `data-model.md` § 2 `CommentLayout.blankLinesBefore`
  - _Note: done; a comment line whose column is the one of the keys of a section is the footer of that section, the `endComments` of the root are distributed in the same way, and the leading `BLANK_LINE` are counted._
- [X] T040 [US3] Write the footer and the blank lines in YAML in `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlWriter.java`: `CommentEvent(BLOCK)` just before the `MappingEndEvent` of the section, at each level, and as many `CommentEvent(BLANK_LINE)` as stored (research R5, FR-002, FR-015)
  - _Note: done; the footer is written just before the `MappingEndEvent` of its section, and an empty section has no line of its own._
- [X] T041 [US3] Assign the footer on TOML read in `toml/src/main/java/re/neotamia/nightconfig/toml/TomlParser.java` and `toml/src/main/java/re/neotamia/nightconfig/toml/TableParser.java`: the part separated from the next table header by a blank line is the footer of the table that ends, the stuck part is the comment above that table, the rest at the end of the file is the footer of the root (research R6)
  - _Note: done; the sharing between the footer of the table that ends and the comment above the next header follows the blank line, and at the end of the file the indented lines or those stuck to the last entry are the footer of the last table, a line in column 0 after a blank line opening the footer of the root (see the clarification of `contracts/format-rules.md` § 4)._
- [X] T042 [US3] Write the footer and the blank lines in TOML in `toml/src/main/java/re/neotamia/nightconfig/toml/TableWriter.java` and `toml/src/main/java/re/neotamia/nightconfig/toml/TomlWriter.java`: after the entries (key then value), mandatory blank line before the next table header, footer of the root after all the tables (research R7)
  - _Note: done; mandatory blank line before the next header, footer of a table at its indentation, footer of the root after all the tables in column 0 with at least one blank line before it when a table precedes it._
- [X] T043 [P] [US3] Add to `toml/src/test/java/re/neotamia/nightconfig/toml/TomlWriterTest.java` the regression test of the mandatory blank line between a table footer and the next header, and of the stability on the second write (FR-013)
  - _Note: `testABlankLineSeparatesTheFooterOfATableFromTheNextHeader` is enabled and green (mandatory blank line, stability on the second write)._

**Checkpoint**: US1, US2 and US3 work independently.

---

## Phase 6: User Story 4 - Programmatic access for the integrator (Priority: P2)

**Goal**: NTConfig can copy all the comments (six positions, footer, header, end of file,
comments per item and fingerprint) from one tree to another, and move those of an entry with
it; an existing third-party implementation still compiles.

**Independent Test**: `./gradlew :core:test --tests '*ConfigCommentsTest*' --tests '*ThirdPartyCommentedConfigTest*'`
and `./gradlew :test-multiple:test --tests '*CommentCopyTest*'`; `./gradlew japicmp` without a new
exclusion.

### Tests for User Story 4 ⚠️

- [X] T044 [P] [US4] Write `ConfigCommentsTest` (red) in `core/src/test/java/re/neotamia/nightconfig/core/ConfigCommentsTest.java`: `copyAll` copies header, before the key, six positions, blank lines, footers and comments per item with their fingerprint (C1, L9), creates no entry and replaces no value (C2), falls back on before the key and the header when the layout is missing (C3); `move` moves all the positions; the shortcuts by path descend into the sub-sections; `getComment` / `setComment` with `(KEY, BEFORE)` read and write the comment of `getComment` / `setComment` of the configuration
- [X] T045 [P] [US4] Write `ThirdPartyCommentedConfigTest` (red) in `core/src/test/java/re/neotamia/nightconfig/core/ThirdPartyCommentedConfigTest.java`: a minimal third-party implementation of `CommentedConfig` without `getCommentLayout` compiles and returns `null`, and `ConfigComments.copyAll` towards it copies the comments before the key ([comment-layout-api](contracts/comment-layout-api.md) § 6)

### Implementation for User Story 4

- [X] T046 [US4] Implement `core/src/main/java/re/neotamia/nightconfig/core/ConfigComments.java`: `copyAll`, `move`, `getComment` / `setComment` by path (`List<String>` and `"a.b.c"`), recursive, with the `(CommentTarget, CommentPosition)` overloads of the contract § 4 (FR-021, FR-022, R2); `(KEY, BEFORE)` is translated into `getComment` / `setComment` of the configuration ([contracts/comment-layout-api.md](contracts/comment-layout-api.md) § 3)
- [X] T047 [US4] Write `test-multiple/src/test/java/CommentCopyTest.java`: read a file of the corpus, rebuild an empty configuration of the same shape, `ConfigComments.copyAll`, rewrite, compare to the expected file, never re-reading the file text (SC-005, [quickstart.md](quickstart.md) § 2)
  - _Note: the test reads each case of the corpus, rebuilds a configuration of the same shape without any comment, copies with `ConfigComments.copyAll` and compares the text written to the expected file; the cases set programmatically (`list-positions`, `section-positions`) are excluded, their layout not being the one of the read file (it is covered by `ConfigCommentsTest`, T044)._
- [X] T048 [US4] Run `./gradlew japicmp` and add no exclusion in `build.gradle.kts`: additions only (default methods, new types) and the `METHOD_NEW_DEFAULT` case already excluded (FR-023, [comment-layout-api](contracts/comment-layout-api.md) § 5)
  - _Note: `./gradlew japicmp` passes without an added exclusion: the spec adds only types and default methods._

**Checkpoint**: the integrator has the copy and move operations, the compatibility is
checked.

---

## Phase 7: User Story 5 - Comments of list items (Priority: P3)

**Goal**: in YAML, each item of an unchanged list keeps its comment above and at end of
line, by index, in the layout of the engine; if the list has changed, the comments are folded
above the key of the entry, without loss of text; in TOML, they are always folded and the lists
stay in line.

**Independent Test**: `./gradlew :yaml:test --tests '*CommentRoundTripTest*'` and
`./gradlew :toml:test --tests '*CommentRoundTripTest*'` on the cases `lists`, `lists-changed`,
`list-positions` and `section-positions`, plus `core` on `ListCommentsTest`: comments by index
found back when the list has not changed, fold without loss of text otherwise, second write identical.

### Tests for User Story 5 ⚠️

- [X] T049 [P] [US5] Add the YAML entries and expected files of the `lists` case in `test-shared/src/main/resources/comments/` (`lists.yaml`, `lists.expected.yaml`): the expected file keeps the comments **per item** in the layout of the engine (`- # …`, value on the next line, [contracts/format-rules.md](contracts/format-rules.md) § 1)
  - _Note: enabled and green; the expected file keeps the comments per item in the layout of the engine (`- # …`, value on the next line)._
- [X] T050 [P] [US5] Add the TOML entries and expected files of the `lists` case in `test-shared/src/main/resources/comments/` (`lists.toml`, `lists.expected.toml`): comments folded above the line of the key, list in line (`x = [1, 2]`)
  - _Note: the case is green: the item comments are folded above the line of the key and the list stays in line._
- [X] T051 [P] [US5] Add the YAML entries and expected files of the `lists-changed` case in `test-shared/src/main/resources/comments/` (`lists-changed.yaml`, `lists-changed.expected.yaml`): all the item comments folded above the **line of the key** of the entry, in file order, those at end of line as block lines (FR-014)
  - _Note: enabled and green; the item comments are folded above the line of the key as soon as the fingerprint no longer matches, those at end of line as block lines._
- [X] T052 [P] [US5] Add the TOML entries and expected files of the `lists-changed` case in `test-shared/src/main/resources/comments/` (`lists-changed.toml`, `lists-changed.expected.toml`), identical to the one of `lists` by decision Q2
  - _Note: the TOML expected file of `lists-changed` is identical to the one of `lists`, and the two cases are green._
- [X] T052a [P] [US5] Add the YAML entry and expected file of the `list-positions` case in `test-shared/src/main/resources/comments/` (`list-positions.yaml`, `list-positions.expected.yaml`): an entry whose value is a block sequence, carrying "after the key" and "before the value", which the writer folds **above the line of the key**, after the comment before the key; no YAML file carries these two positions, so the test sets them programmatically on the read configuration, as `lists-changed` modifies the list ([contracts/format-rules.md](contracts/format-rules.md) § 1 and § 3)
  - _Note: enabled and green, positions set programmatically then stable on the second write._
- [X] T052b [P] [US5] Add the YAML entry and expected file of the `section-positions` case in `test-shared/src/main/resources/comments/` (`section-positions.yaml`, `section-positions.expected.yaml`): an entry whose value is a **section**, whose "after the key" is set programmatically and folded **above the line of the key**, after the comment before the key; the comment written by hand between `section:` and its first key stays the one of that key ([contracts/format-rules.md](contracts/format-rules.md) § 1 and § 3, same fold as T052a)
  - _Note: enabled and green; the comment written by hand above the first key of the section stays its own._
- [X] T053 [US5] Write `ListCommentsTest` (red) in `core/src/test/java/re/neotamia/nightconfig/core/ListCommentsTest.java`: `ListFingerprint.of` / `matches` on a list of the same size and the same content, on a replaced item and on a different size; `setAbove` / `setInline` by index; an index beyond the size of the fingerprint is never written per item (L7)
  - _Note: `ListCommentsTest` is green; the write per item (L7/L8) is checked by the YAML since T055._

### Implementation for User Story 5

- [X] T054 [US5] Read the YAML item comments in `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java`: `blockComments` and `inLineComments` of the node of each item stored by index in `data-model.md` § 3 `UnmodifiableListComments.above` and `data-model.md` § 3 `UnmodifiableListComments.inline`, with `data-model.md` § 3 `UnmodifiableListComments.fingerprint` taken on the read list (R4, L6, L7)
  - _Note: done; `blockComments` and `inLineComments` of the node of each item are stored by index, with `ListFingerprint.of` on the read list, and a list of sections receives none (L6)._
- [X] T055 [US5] Write the YAML item comments in `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlWriter.java` and `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlCommentEvents.java`: `CommentEvent(BLOCK)` before the item and `CommentEvent(IN_LINE)` after it as long as the fingerprint matches; otherwise fold into `CommentEvent(BLOCK)` above the **line of the key**, by ascending index, `above` then `inline` as block lines (L8, FR-014, research R3). In the same pass, when the value is written as a block sequence, "after the key" and "before the value" are folded above the line of the key, just after the comment before the key, in this order: before the key, "after the key", "before the value", then the folded item comments — the engine would attach the line to item 0. The same fold applies to the "after the key" of an entry whose value is a **section**: above the line of the key, after the comment before the key, since the engine reads back the line placed between `section:` and its first key as the comment before the key of that one ([contracts/format-rules.md](contracts/format-rules.md) § 3, research R5)
  - _Note: done; per item (`- # …`, value on the next line) as long as the fingerprint matches, fold above the key otherwise, plus the fold of "after the key"/"before the value" of a block sequence and of "after the key" of a section._
- [X] T056 [US5] Fold the TOML item comments in `toml/src/main/java/re/neotamia/nightconfig/toml/ArrayParser.java` (read of the text, folded into "before the value", no read by index) and leave the form of the lists unchanged in `toml/src/main/java/re/neotamia/nightconfig/toml/ArrayWriter.java` (`x = [1, 2]`, R7, FR-014)
  - _Note: done; `ArrayParser` puts the text of the item comments back above the key (before the value) and `ArrayWriter` has not changed form._

**Checkpoint**: all the stories are functional and testable independently.

---

## Phase 8: Polish & Cross-Cutting Concerns

**Purpose**: user documentation, non-regression of the other formats, final verification.

- [X] T057 [P] Document the YAML / TOML limits and differences in the section "CommentedConfig: Configuration with Comments" of `README.md` (FR-031): comments per item in YAML only, layout of the engine (`- # …`, value on the next line), fold above the key when the list has changed, "after the key" and "before the value" of an entry with a sequence value folded above the key, TOML fold with lists in line, twin positions of `data-model.md` § 6; no new document
  - _Note: section "Where Each Format Can Keep a Comment" added to `README.md`: the table of the places of each format, the folds (list items, "after the key" and "before the value" of a sequence or of a section, TOML twin positions), and the in-line collections not kept._
- [X] T058 [P] Add the non-regression test of the formats without comments and HOCON (FR-024) in `json/src/test/java/re/neotamia/nightconfig/json/JsonConfigTest.java` and `hocon/src/test/java/re/neotamia/nightconfig/hocon/HoconParserTest.java`: behavior unchanged, layout ignored on write (research R9)
  - _Note: `JsonConfigTest.testTheCommentLayoutIsIgnoredByBothWriters` (both writers return the same text with and without layout, and `supportsComments()` is false) and `HoconParserTest.theLayoutIsNotWritten` (the header and the comment above the key stay, positions, blank lines and footers are not written)._
- [X] T059 Check the divergence from upstream (FR-030, constitution I): `git diff --name-only` contains no upstream file absent from the list of [plan.md](plan.md) "Source Code", and each modified upstream file is justified; otherwise fix the plan, not the code
  - _Note: `git diff --name-only origin/dev...HEAD` shows only files of the plan, once the plan is completed: `YamlFormat.java` (upstream, `createWriter()` passes the `DumpSettings`), the re-enabled tests of both formats, `roundtrip-v1.0.expected.toml`, `yaml/test-comments-output.yml`, and the JSON and HOCON non-regression tests. No upstream file outside this list._
- [X] T060 Check the style and the public API: `Coding Style.md` respected (UTF-8, LF, tabs, 100 characters), JetBrains nullability annotations and Javadoc on each added public type and method (constitution, "Technical constraints")
  - _Note: the added lines are brought back to 100 characters (Javadoc and code), UTF-8, LF, tabs for TOML, 4-space indentation of the YAML fork, no trailing space. The upstream lines longer than 100 characters stay as is (constitution I): 8 in `YamlParser`, 3 in `YamlWriter`. `YamlCommentEvents` is package-private and documented; no new public API in this batch._
- [X] T061 Run the validation of [quickstart.md](quickstart.md): the four groups of commands, including the manual check of the `/tmp/c.yml` file, and record the results
  - _Note: the four groups pass. § 1: `:yaml:test --tests '*CommentRoundTripTest*'` and `:toml:test --tests '*CommentRoundTripTest*'` green. § 2: `:core:test --tests '*CommentLayoutTest*' --tests '*ConfigCommentsTest*'` and `:test-multiple:test --tests '*CommentCopyTest*'` green. § 3: `./gradlew test-everything japicmp` — BUILD SUCCESSFUL. § 4: the `/tmp/c.yml` file of the quickstart, read back then rewritten with `YamlFormat.defaultInstance()`, returns exactly its text (header, blank line, end of line, section, indented comment and footer of the root)._
- [X] T062 Run the full gate `./gradlew test-everything japicmp` and make it pass: 100 % of the existing suite green, no break reported (SC-004)
  - _Note: `./gradlew test-everything japicmp` — BUILD SUCCESSFUL. core 382, hocon 12, json 26, test-multiple 1799, toml 82, yaml 109: 2410 tests, 0 failure, 0 ignored; `japicmp` without break and without a new exclusion. The `config-night.*` rewritten by the suite have been restored (`git checkout -- test-multiple`)._

---

## Phase 9: Review of PR #26

**Purpose**: fix the regressions and the losses raised by the review, each with its test first.

- [X] T063 [P] YAML: read an end of line comment continued on the next line (first line at end of line, the rest folded, `data-model.md` § 4, rule 4 bis) and never write two ends of line one under the other — `YamlEndOfLineCommentTest`
- [X] T064 [P] YAML: write the end of line of an empty collection and the one of a key that is not a simple key above the key, instead of failing — `YamlEndOfLineCommentTest`
- [X] T065 YAML: keep the blank lines between the section items of a list (corpus `list-of-sections.*`) and the comments of the items of a list that contains a section (corpus `mixed-list.*`, `mixed-list-empty.*`), FR-014, FR-015
- [X] T066 YAML: write a configuration without comments with the `Dump` of the engine, like `origin/dev`, and the values of a commented configuration (large numbers, arrays, sets, `NaN`, infinities) through the representative of the engine; read `.nan`, `.inf` and the large integers back (FR-024) — `YamlWriterValueTest`
- [X] T067 [P] TOML: keep the empty `#` line at the head of a block, the blank lines on both sides of a comment and before an `[[array]]` (FR-012, FR-015) — `TomlCommentTextTest`, `TomlBlankLinesTest`
- [X] T068 [P] TOML: write all the positions of an entry written as a table, keep the header of a table of sub-tables that has an end of line, fold the item comments read in YAML (`data-model.md` § 3, § 6) — `TomlTableCommentTest`, `YamlToTomlCommentTest`
- [X] T069 TOML: read a file back into a `StampedConfig` in `REPLACE` without doubling the comments of the tables — `TomlCommentReloadTest`

---

## Phase 10: Second review of PR #26

**Purpose**: the first write is the fixed point (FR-013), on what a fuzzing review found (about 600 000 documents, 21 `DumpSettings` variants); each fix has its test first.

- [X] T070 YAML: give the lines placed under a scalar block (`|`, `>`) back to what follows, and write above the key, or the item, the end of line of a value written as a block (`data-model.md` § 4, rule 4 ter) — `YamlBlockScalarCommentTest`
- [X] T071 YAML: write "after the value" under the blank lines of the next entry or of the footer, or above the next item; same for a TOML comment that closes an entry — `YamlEndOfLineCommentTest`, `TomlToYamlCommentTest`
- [X] T072 YAML: write no blank line under a scalar block — `YamlBlockScalarCommentTest`
- [X] T073 YAML and TOML: keep the blank lines under the blank line of the header as those of the first entry; TOML: count the one of the header before a table — `YamlHeaderCommentTest`, `TomlHeaderCommentTest`, `TomlBlankLinesTest`
- [X] T074 TOML: count the blank lines of an `[[array]]` up to its first item — `TomlBlankLinesTest`
- [X] T075 TOML: fold the comments of the items of an `[[array]]` in linear time, with a single utility for the four folds — `TomlParsingTimeTest` (100 000 items under 10 s; 10 000 and 40 000 items: 17 and 51 ms, against 15 and 38 ms on `origin/dev` and 183 and 3 588 ms before)
- [X] T076 YAML: write each value of a commented configuration in a way that the reader reads it back (`data-model.md` § 7); a `Dump` without comments stays the one of `origin/dev` — `YamlWriterValueTest`
- [X] T077 YAML: write a `canonical` document as a node graph — `YamlDumpSettingsTest`
- [X] T078 YAML and TOML: drop a footer made only of empty `#` with its blank lines; keep an empty `#` at the head of the footer of a YAML section — `YamlRootFooterTest`, `TomlBlankLinesTest`
- [X] T079 YAML: write the footer of an empty section after `{}`, keep "before" and "after the value" of a section; TOML: fold the comments of the sections of an in-line value — `YamlParserTest`, `TomlToYamlCommentTest`, `YamlToTomlCommentTest`
- [X] T080 YAML: read the footer of a section of an item back above a scalar item, write the footer of an item followed by another above it, and nothing above an empty item — `YamlNestedListCommentTest`
- [X] T081 YAML: write no blank line between two comments that the engine aligns (indentation of more than two columns) — `YamlDumpSettingsTest`
- [X] T082 TOML: cut at its last blank line the block above an entry, and write "after the value" of the last simple entry under the blank lines of the footer — `TomlBlankLinesTest`, `YamlToTomlCommentTest`
- [X] T082 bis YAML: with end of lines in CR alone, write no blank line before a list item, which the engine does not read back; drop the footer made only of `#` of a document of comments — `YamlLineEndingTest`, `TomlToYamlCommentTest`
- [X] T083 Quality: `writeEntry` split (folds, value), the representative and the constructor created once per write, `comment()` replaced by the direct call, the place of a section in a list in a `record`. The `\u0000` sentinel of the stream stays: replacing it by a counter of pending blank lines would require knowing where the emitter writes the `- ` of the next item, which the stream alone does not say
  - _Note: remaining limits in `data-model.md` § 8 (rare TOML forms, defect of SnakeYAML Engine on some hand-written comments)._

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: no dependency, starts immediately.
- **Foundational (Phase 2)**: depends on Setup; **blocks** all the stories.
- **User Stories (Phase 3 to 7)**: depend on Foundational.
- **Polish (Phase 8)**: depends on the retained stories.

### User Story Dependencies

- **US1 (P1)**: after Foundational, no dependency on another story. **MVP.**
- **US2 (P1)**: after Foundational, but it modifies `YamlParser`, `YamlWriter`, `TomlParser` and
  `TomlWriter`, which US1 also touches: play it **after US1**, same priority.
- **US3 (P2)**: after US1 and US2 (same write files; the blank line rule of the TOML footer
  reuses the one of the header set in US2).
- **US4 (P2)**: after Foundational and after the corpus of US1 (which `CommentCopyTest` uses); does
  not depend on any other story. Can run in parallel with US3.
- **US5 (P3)**: after US1 (YAML read and write) and US3 (fold into `beforeValue`); the
  `ListComments` / `ListFingerprint` types come from Foundational.

### Within Each User Story

- The tests are written and fail before the implementation (constitution V).
- The corpus (input and expected file) precedes the test that uses it.
- The types of `core` precede the readers and the writers.
- The read precedes the write, which consumes the storage filled on read.
- Each story ends with its checkpoint, tested alone.

### Parallel Opportunities

- Setup: T001 must finish before T002 (the base must be green before adding the corpus).
- Foundational: T003, T004, T009 and T011 can run in parallel; T014, T015 and T016 (wrappers of
  three different directories) too, once T013 is written.
- Corpus: all the corpus file tasks of one same phase are independent of each other and
  between formats.
- Regression tests of a given format ([P] T021, T022, T043) can run in parallel two by two.
- Polish: T057, T058 independent.

---

## Parallel Example: User Story 1

```bash
# The two corpora of US1 (different files, no code):
Task: "Add the YAML entries and expected files of the corpus above-inline, key-value-positions, multiline-values, inline-collections"
Task: "Add the TOML entries and expected files of the four same cases"

# Then the regression tests of both formats, in parallel:
Task: "TOML regression tests (merge of the end of line comment, stray space) in TomlParserTest.java and TomlWriterTest.java"
Task: "YAML regression test of the lost end of line comment in YamlWriterCommentsTest.java"

# Then the writers, when the read is in place:
Task: "Write the six positions in YamlWriter.java via YamlCommentEvents"
Task: "Write the twin positions in TableWriter.java and TomlWriter.java"
```

## Parallel Example: Foundational

```bash
# The base types, new and independent files:
Task: "Create the CommentPosition enumeration in CommentPosition.java"
Task: "Create the CommentTarget enumeration in CommentTarget.java"

# The wrappers, one directory per task:
Task: "Delegate getCommentLayout() in concurrent/ and conversion/"
Task: "Delegate getCommentLayout() in file/"
Task: "Delegate getCommentLayout() in utils/"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1: Setup (green base, corpus scaffolding).
2. Phase 2: Foundational — **blocks everything else**.
3. Phase 3: US1, comments above and at end of line, in YAML and in TOML.
4. **STOP and VALIDATE**: `./gradlew :yaml:test --tests '*CommentRoundTripTest*'` and
   `./gradlew :toml:test --tests '*CommentRoundTripTest*'`, then `./gradlew :core:test`.
5. It is the largest gain: the end of line comments, lost in YAML and moved in TOML,
   come back to their place.

### Incremental Delivery

1. Setup + Foundational → base ready.
2. US1 → validated alone → **deliverable MVP**.
3. US2 (P1) → the header is no longer duplicated, a defect that NTConfig works around today.
4. US3 (P2) → section footers, end of file, blank lines.
5. US4 (P2) → `ConfigComments`: NTConfig can rebuild without re-reading the file text.
6. US5 (P3) → comments per list item in YAML, fold without loss elsewhere.
7. Polish → README (FR-031), JSON/HOCON non-regression, `./gradlew test-everything japicmp`.

### Parallel Team Strategy

1. The team finishes Setup + Foundational together.
2. Then: one developer on US1 (YAML), one on US1 (TOML), one on US4 (`ConfigComments`), who
   share no file.
3. US2, US3 then US5 are played in series, in this order: they overlap on the writers and the
   parsers.
4. Any PR that modifies an upstream file cites the justification of [plan.md](plan.md) (FR-030).

---

## Notes

- [P] = different files, no dependency on an unfinished task.
- The corpus first, red: it reproduces the defects measured in [spec.md](spec.md) (duplicated
  header, TOML merge, lost end of line comment).
- Each fixed defect keeps its regression test (constitution V).
- The `(VALUE, *)` positions are not written for an entry whose value is a section (FR-005).
- An entry whose value is a block sequence sees "after the key" and "before the value"
  folded above the line of the key: the engine would attach the line to item 0
  ([contracts/format-rules.md](contracts/format-rules.md) § 3).
- An entry whose value is a section sees its "after the key" folded above the line of
  the key, after its comment before the key: the engine reads back the line placed between `section:` and its
  first key as the comment before the key of that one
  ([contracts/format-rules.md](contracts/format-rules.md) § 3).
- The footer of the root is the **end of the file** in both formats: in TOML it follows all the
  tables, in column 0, and the footer of a table stays indented
  ([contracts/format-rules.md](contracts/format-rules.md) § 4).
- TOML carries only three of the six positions: the twin ones are written one after the other and read back
  merged, the text is not lost (`data-model.md` § 6).
- No implementation of this list starts before the merge of spec 001 (research R8) outside
  Setup and Foundational; the corpus and `core` can advance before.
