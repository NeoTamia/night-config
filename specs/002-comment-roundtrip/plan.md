# Implementation Plan: Keeping YAML and TOML comments on round trip

**Branch**: `spec/002-comment-roundtrip` (from `dev`) | **Date**: 2026-12-03 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/002-comment-roundtrip/spec.md`

> **Questions settled**: Q1 to Q4 received the user's answer and are applied here. Q2
> (comments of list items) changed answer: **YAML first, TOML unchanged** — each
> YAML item keeps its comments as long as the list has not changed, otherwise they are folded
> above the key of the entry; TOML always folds. The section "If the answers change" keeps
> the rejected solutions, with figures.

## Summary

- **Storage of the new comments**: one layout object per section, `CommentLayout`,
  carries the six key and value positions of BoostedYAML (before, at end of line, after), the
  section footers and the blank lines. The comments of the list items have their own
  storage by index there, `listComments` (direct key → `ListComments`, with the fingerprint of the read
  list), in YAML only: in TOML, and in YAML when the list has changed, they fold into "before the
  value". The layout is obtained through a single default method, `getCommentLayout()`. The
  comment before the key stays in `getComment` / `setComment`, unchanged.
- **Integrator**: a new utility class, `ConfigComments`, copies and moves all the
  positions for NTConfig, item comments and fingerprint included.
- **YAML**: the read assigns the comments of SnakeYAML Engine according to the node (key, value or
  item), the position and the column. The write produces the YAML event stream itself, which
  is necessary to indent the footers of nested sections correctly and to place the
  comments per item (verified).
- **TOML**: the end of line comment is no longer merged, and the footers and the end of file
  are read and written. The format has no key node distinct from the value node: two twin
  positions are written one after the other and read back merged ([data-model.md](data-model.md)
  § 6).
- **Fixes**: the header is no longer duplicated in the two formats, and the text of the comments
  is kept as is.
- **Documentation**: the `README.md` of the fork describes the YAML and TOML limits for the
  comments (FR-031), including those of the list items.

## Technical Context

**Language/Version**: Java 21 (one source set per module), Gradle 8.8 under JDK 21.

**Primary Dependencies**: SnakeYAML Engine 2.10 (`yaml`), used for the parser, the `Compose` and
the `Emitter`; JetBrains Annotations (`compileOnly`). No new dependency.

**Storage**: N/A (configuration files of the user).

**Testing**: JUnit Jupiter 5.10.2. File corpus in `test-shared`; japicmp, as fixed
by spec 001.

**Target Platform**: JVM library, consumed by NTConfig.

**Project Type**: multi-module Gradle library.

**Performance Goals**: no figure target. The read does no second pass over the
text; the header, today read back by `parseHeaderComment`, keeps its current cost.

**Constraints**:
- compatible API, japicmp green (constitution III, FR-023);
- minimal divergence from upstream (constitution I, FR-030);
- tests first (constitution V);
- depends on the merge of spec 001 for the YAML and TOML files (research R8).

**Scale/Scope**: 5 new comment positions (before the key already exists: it is
`getComment`), plus the section footer, the header and the comments per list item in YAML.
2 formats. About 17 classes of `core` that delegate one method. 10 corpus cases, each in two
formats.

No technical point is left "NEEDS CLARIFICATION": the technical unknowns are lifted
in [research.md](research.md). Q1 to Q4 are answered and applied, Q2 included (comments of the
list items: YAML per item as long as the list has not changed, fold otherwise, TOML folded).

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Check | Before Phase 0 | After Phase 1 |
|---|---|---|---|
| I. Minimal divergence | New types in new files (`CommentLayout`, `UnmodifiableCommentLayout`, `ListComments`, `UnmodifiableListComments`, `CommentPosition`, `CommentTarget`, `ConfigComments`, the `SimpleCommentLayout` implementation). Upstream files: one default method in two interfaces, a one-line delegation in each wrapper, the layout handling in `AbstractCommentedConfig`, and the TOML parsers and writers (assignment, unavoidable). YAML: files of the fork. Full list below. | ✅ | ✅ |
| II. Registry | This spec ports nothing from upstream. The upstream files it modifies are listed so that the synchronization (spec 001) knows where to look for conflicts. | ✅ | ✅ |
| III. Compatibility | Additions only: default methods and new types. Third-party implementations: they compile and return `null`. japicmp against the last release. | ✅ | ✅ ([API contract](contracts/comment-layout-api.md) § 5) |
| IV. Safe read | The YAML read paths (`Compose` and simple loading) keep the safety checks of spec 001. The comment assignment creates no object from the content. The TOML rules on control characters are kept. | ✅ | ✅ |
| V. Tests first | The corpus and its expected files are written before the code; they fail today (observation of the table of the spec). A regression test covers each defect: duplicated header, TOML merge, stray space. | ✅ | ✅ |

No gap: "Complexity Tracking" is empty.

## Project Structure

### Documentation (this feature)

```text
specs/002-comment-roundtrip/
├── spec.md
├── plan.md                       # this file
├── research.md                   # R1 to R9
├── data-model.md                 # comment positions, CommentLayout, assignment rules, TOML correspondence
├── quickstart.md
├── contracts/
│   ├── comment-layout-api.md     # Java API exposed to NTConfig
│   └── format-rules.md           # YAML / TOML correspondence, reference corpus
└── checklists/requirements.md
```

### Source Code (repository root)

```text
core/src/main/java/re/neotamia/nightconfig/core/
├── UnmodifiableCommentLayout.java        # NEW
├── CommentLayout.java                    # NEW
├── UnmodifiableListComments.java         # NEW: comments per item, + ListFingerprint record (nested)
├── ListComments.java                     # NEW: modifiable view (above / inline by index, fingerprint)
├── CommentPosition.java                  # NEW: BEFORE, INLINE, AFTER
├── CommentTarget.java                      # NEW: KEY, VALUE
├── SimpleCommentLayout.java              # NEW: implementation (concurrent maps if the config is)
├── UnmodifiableCommentLayoutView.java    # NEW: read-only view, exposed by UnmodifiableCommentLayout.view(...)
├── ConfigComments.java                   # NEW: copyAll, move, shortcuts by path
├── BackingMapCreator.java                # NEW: map provider that knows its concurrency (internal)
├── file/AutosaveCommentLayout.java        # NEW: layout that saves on each write
├── UnmodifiableCommentedConfig.java      # upstream: + getCommentLayout() by default
├── CommentedConfig.java                  # upstream: + covariant getCommentLayout(); delegated unmodifiable() view
├── AbstractCommentedConfig.java          # upstream: carries the layout; remove/clear/clearComments (L2)
├── CheckedCommentedConfig.java           # upstream: delegation
├── concurrent/StampedConfig.java         # upstream: delegation under lock
├── concurrent/SynchronizedConfig.java    # upstream: delegation under lock
├── conversion/AbstractConvertedCommentedConfig.java, ConvertedCommentedConfig.java, ConvertedCommentedFileConfig.java   # delegation
├── file/AsyncFileConfig.java, AutoreloadFileConfig.java, AutosaveCommentedFileConfig.java, CheckedCommentedFileConfig.java, SyncFileConfig.java   # delegation
└── utils/CommentedConfigWrapper.java, ConcurrentCommentedConfigWrapper.java, FakeCommentedConfig.java, FakeUnmodifiableCommentedConfig.java     # delegation

yaml/src/main/java/re/neotamia/nightconfig/yaml/
├── YamlParser.java                       # fork: assignment (R4)
├── YamlWriter.java                       # fork: event production (R5)
├── YamlFormat.java                       # upstream: + createWriter() that passes the DumpSettings
└── YamlCommentEvents.java                # NEW: layout → CommentEvent translation

toml/src/main/java/re/neotamia/nightconfig/toml/
├── TableParser.java, TomlParser.java, ArrayParser.java, Toml.java     # upstream: assignment (R6)
└── TableWriter.java, TomlWriter.java, ArrayWriter.java                # upstream: write (R7)

test-shared/src/main/resources/comments/  # NEW: corpus (contract format-rules § 1)
core/src/test/java/.../core/CommentLayoutTest.java, ConfigCommentsTest.java, ThirdPartyCommentedConfigTest.java
yaml/src/test/java/.../yaml/CommentRoundTripTest.java
toml/src/test/java/.../toml/CommentRoundTripTest.java
test-multiple/src/test/java/CommentCopyTest.java
yaml/src/test/java/.../yaml/YamlHeaderCommentTest.java, YamlParserTest.java, YamlWriterCommentsTest.java, YamlWriterTest.java   # upstream: re-enabled and extended tests
toml/src/test/java/.../toml/TomlHeaderCommentTest.java, TomlParserTest.java, TomlWriterTest.java, TomlRoundTripTest.java     # upstream: re-enabled and extended tests
toml/src/test/resources/roundtrip-v1.0.expected.toml   # upstream: + the blank lines that FR-015 keeps
yaml/test-comments-output.yml                          # upstream: regenerated test resource
json/src/test/java/.../json/JsonConfigTest.java, hocon/src/test/java/.../hocon/HoconParserTest.java   # upstream: + non-regression (FR-024)

README.md                                 # section "CommentedConfig: Configuration with Comments": YAML / TOML limits (FR-031)
```

**Structure Decision**: the multi-module structure is kept. The new types go into
`re.neotamia.nightconfig.core`, next to `CommentedConfig`, for discovery by the
users. The corpus goes into `test-shared` to be shared by the format modules and by
`test-multiple`.

## Implementation order (indicative for `/speckit-tasks`)

1. **Corpus and expected files** (red tests), in both formats. Possible right now.
2. **`core`**: layout types, `AbstractCommentedConfig`, delegations, `ConfigComments`,
   then contract tests and japicmp. Possible before the merge of spec 001, because it is not the
   same file.
3. **Rebase on `dev` after the merge of spec 001.**
4. **YAML**: read (R4), list item comments included, then write by events
   (R5), with the fold when the list has changed.
5. **TOML**: fix of the merge of the end of line comment and of the header, then footers,
   end of file and blank lines; and the merge of the twin positions (data-model § 6). The lists
   stay in line and the item comments are folded: nothing new per item.
6. **`CommentCopyTest`** (NTConfig usage), **documentation**: `README.md`, section
   "CommentedConfig: Configuration with Comments", with the YAML and TOML limits (FR-031),
   then full verification.

## If the answers change

| Question | Answer retained | If the answer is other |
|---|---|---|
| Q1 Granularity | **answered**: full BoostedYAML model, before / at end of line / after × key / value (six positions), plus blank lines, footer and header. Applied in the spec, the data model, the contracts and R1, R4 to R7. | Go back to positions per entry without a node role (the old answer to Q1, since replaced): `CommentLayout` loses `afterKey`, `afterValue`, `beforeValue`, `inlineKey` and keeps a single `inlineValue`; the YAML assignment no longer distinguishes the key from the value; the corpus `key-value-positions.*` disappears. About two positions out of six fewer, therefore two to three times fewer corpus tests, but a visible move of the section comments (`server: # …` would become a comment before the value) and TOML would have nothing left to merge. |
| Q2 List items | **answered**: YAML first, TOML unchanged (R3). In YAML, `CommentLayout.listComments` keeps the comments of each item by index with the fingerprint of the read list; the writer emits a comment per item as long as the fingerprint matches, and folds them above the key of the entry otherwise. In TOML, fold into the "before" comments and lists in line. Applied in the spec (FR-014, FR-031, US5, SC-001), the data model § 3, the contracts and R3, R4 to R7. | *The two rejected solutions*: the behavior of BoostedYAML for both formats (the old answer) and the TOML write of lists on several lines. Going back to the first removes `listComments`, `ListComments` / `UnmodifiableListComments`, the fingerprint and the corpus `lists.*` per expected format (a quarter of the format tasks fewer); going back to the second adds the multi-line write of `ArrayWriter` and a different TOML expected file for `lists.*`. In both cases, the corpus `lists-changed.*` disappears, and finding the upstream place back would require modifying the engine emitter in the fork (R3, "SnakeYAML Engine alone"). |
| Q3 Blank lines | **answered**: yes, number of blank lines before each entry and before each section footer (FR-015). | Not kept: remove `blankLinesBefore` and `blankLinesBeforeFooter`; the writers keep their current layout. The "blank line" rule of the header and of the TOML footers stays on read. |
| Q4 Header rule | **answered**: yes, a block followed by a blank line is the header, otherwise it belongs to the first key (FR-003). | "Every block at the head": the first comment of a file never belongs to the first key. "Never on read": the header is no longer read (behavior change, to be announced). The TOML footer rule will have to be reviewed, because it relies on the same rule. |

## Open questions

- **No clarification question**: Q1 to Q4 are answered. The risks that remain are those
  of the breakdown, listed below.
- **Overlap with spec 001**: it must be merged first (research R8). If it is
  late, only steps 1 and 2 advance.
- **YAML form of the list item comments**: with decision Q2, they are written by the
  engine after the `- ` indicator, the value moving to the next line (`- # above 1` then
  `  1 # inline 1`), for each item, as long as the fingerprint of the list matches. The layout
  of the upstream file is not found back: it would require modifying the engine emitter in the
  fork, and that is out of scope (research R3, "SnakeYAML Engine alone"). A second write is
  stable.
- **List fingerprint**: it is valid only for the read list. `ConfigComments.copyAll` copies it
  as is (contract, L9), and any modification of the list makes the comments fall back
  into "before the value". No text is lost, and no approximate matching between
  old and new indices is attempted.
- **NTConfig**: the replacement of `UserComments.copy` and of the text re-reading by
  `ConfigComments.copyAll` is done in the NTConfig repository, outside this spec.

## Complexity Tracking

No divergence from the constitution.
