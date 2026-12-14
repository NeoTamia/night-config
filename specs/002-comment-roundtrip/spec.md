# Feature Specification: Keeping YAML and TOML comments on round trip

**Feature Branch**: `spec/002-comment-roundtrip` (from `dev`)

**Created**: 2026-12-03

**Status**: Draft

**Input**: User description: "Keep the comments of YAML and TOML files during a read → write round trip (above a key, at end of line, at the end of a section or of a file, possibly on list items), in the manner of BoostedYAML, without breaking getComment/setComment, limiting the divergence from upstream, and exposing these comments to NTConfig."

## Context: what happens today

Observation of 2026-12-03, on `dev` (`ab68f27`). A file containing every kind of comment was read then rewritten, in YAML and in TOML.

| Comment in the file | YAML today | TOML today |
|---|---|---|
| File header (block at the top, followed by a blank line) | read, but **duplicated**: it also becomes the comment of the first key and comes out twice on write | same defect |
| Above a key | kept | kept |
| At end of line of a key (`port: 80 # …`, `port = 80 # …`) | **lost** | attached to the right key, but **merged** with the comment above: it moves back above the key on write |
| At end of line of a section (`server: # …`, `[server] # …`) | **lost** | **merged** into the comment above the section |
| After the last key of a section | **lost**, or attached to the next key one level up | attached to the next section, otherwise **lost** |
| At end of file | **lost** | **lost** |
| On a list item | **lost** | **lost** |

Besides, in TOML, the comment lines that follow the first keep a stray space
(`#  above a` on rewrite).

BoostedYAML, the quoted reference, classifies each comment by its position relative to
the element (before, at end of line, after) and by whether it is attached to the key or to the value. It
is this model that is retained (Q1): the library no longer reads and writes "kinds" of comments
specific to each format, but these six positions.

## Clarifications

### Session 2026-12-03

User answers. The four questions are settled and applied here, in the plan, the data
model, the contracts and the research.

- **Q1 — granularity of the model: answered.** The **full BoostedYAML model**: **before**,
  **at end of line** and **after**, each separately for the **key** and for the **value**. That is six
  positions per entry, plus the blank lines, the section footer and the header. It is exactly the
  model of the reference: `Comments.Position` (`BEFORE`, `INLINE`, `AFTER`) crossed with `NodeRole`
  (`KEY`, `VALUE`), and six comment lists per block (research R1 and R3,
  `Block.java:42-44` of the tag `v1.3.8`). See FR-001 to FR-005, the contract
  [comment-layout-api](contracts/comment-layout-api.md) § 3, and [data-model.md](data-model.md) § 6
  for the TOML correspondence: TOML has no distinct nodes for the key and the value, so it only
  carries three of these six positions.
- **Q2 — comments of list items: answered: YAML first, TOML unchanged.** This answer
  **replaces** the previous one ("like BoostedYAML"), which kept the position in neither of the two
  formats; the measured facts of [research.md](research.md) R3 are kept, only the decision
  changes.
  - **YAML, list unchanged since the read**: each item keeps its own comments,
    the one above and the one at end of line, located by their index. It is what the engine knows how to
    render: on write, a block comment is emitted before the item and an end of line comment after
    it, and the engine writes `- # au-dessus 1` then the value on the next line.
    This layout is **that of the engine**, not that of the upstream file; it is accepted,
    the engine emitter is not fixed in the fork. A second write is identical to the
    first.
  - **YAML, modified list** (different fingerprint: size and hash of each item, noted at the
    read): the comments per item **are not lost**. They fall back on the behavior
    of BoostedYAML — folded into the "before the value" comments of the entry that carries the
    list, in file order, those at end of line becoming block lines. No comment
    text is lost.
  - **TOML: answer unchanged.** No read per item: these comments are folded into the
    "before" comments of the entry, the lists stay in line (`x = [1, 2]`) and there is no
    multi-line write. Reason: TOML is mostly used for mod configurations, the comments
    inside a bracketed array are rare there, and upstream night-config (used by
    NeoForge) never supported them.
  - **Documentation consequence**: a new requirement (FR-031) makes these limits and these
    YAML / TOML differences described in the user documentation of the fork.
- **Q3 — blank lines: answered: yes.** The number of blank lines before each entry and before the
  section footer is kept (FR-015).
- **Q4 — header rule: answered: yes.** A block of comments at the head of the file is
  the **header** when it is followed by a blank line; otherwise it belongs to the first key (FR-003).
  In TOML, the same rule tells a table footer apart from a comment above the next table.

## Actors

- **End user**: edits the configuration file by hand and writes comments in it.
- **Integrator** (NTConfig): reads the file, rebuilds the configuration from its model, then
  rewrites it. It takes the comments of the file over during this rewrite and moves them with the
  keys during migrations.
- **Fork maintainer**: synchronizes the fork with the upstream project (spec 001).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Comments above and at end of line kept (Priority: P1)

A user comments his file above the keys and at end of line. After a read then a
rewrite by the library, each comment is still there, in the same place, with the same
text, in YAML as in TOML.

**Why this priority**: it is the most common case, and today the comments at end of line
are lost (YAML) or moved (TOML).

**Independent Test**: read then rewrite a reference file that contains comments
above and at end of line, on simple keys and on sections; compare the result to the
expected file.

**Acceptance Scenarios**:

1. **Given** a YAML file with `port: 80 # port d'écoute`, **When** it is read then rewritten,
   **Then** the rewritten line carries `# port d'écoute` at end of line, after the value.
2. **Given** the same case in TOML (`port = 80 # port d'écoute`), **When** it is read then rewritten,
   **Then** the comment stays at end of line and is no longer merged with the comment above.
3. **Given** a key that has a comment above and a comment at end of line, **When** the
   file is read, **Then** the two are accessible separately, and the comment above is
   the one returned by the existing comment access.
4. **Given** a section commented at end of line (`server: # …` or `[server] # …`), **When** the
   file is read then rewritten, **Then** the comment stays at end of line of the section.
5. **Given** a comment of several lines above a key, **When** it is rewritten,
   **Then** each line keeps its text, without a space added or removed after the comment
   marker.
6. **Given** a YAML entry that carries a comment above its key, a comment at end of
   line of its key (`server: # clé`) and a comment at end of line of its value
   (`port: 80 # valeur`), **When** the file is read, **Then** the three are accessible separately
   and each is rewritten in its place.
7. **Given** the same configuration rewritten in TOML (key and value on a single line), **When**
   it is written, **Then** the key and value comments of one same physical position are
   written one after the other without loss of text, and reading the TOML back returns them in a single
   position (TOML does not distinguish the key from the value).

---

### User Story 2 - File header distinct from the first comment (Priority: P1)

A file starts with a block of comments (licence, description), followed by a blank line, then
by a commented key. After read and rewrite, the header appears once only, and the
comment of the first key stays its own.

**Why this priority**: current defect in both formats. NTConfig works around it today by
re-reading the file text itself.

**Independent Test**: read then rewrite a file with a header; count the occurrences of
the header in the result and read the comment of the first key.

**Acceptance Scenarios**:

1. **Given** a header followed by a blank line then by a commented key, **When** the file is
   read, **Then** the header and the comment of the first key are distinct.
2. **Given** the same file, **When** it is rewritten, **Then** the header appears exactly once,
   followed by a blank line.
3. **Given** a block of comments at the head of the file **without** a blank line before the first key,
   **When** the file is read, **Then** this block is the comment of the first key and there is
   no header.

---

### User Story 3 - End of section and end of file comments (Priority: P2)

A user leaves comments after the last key of a section (for example commented options
to re-enable) or at the end of the file. They survive the rewrite, in the same place.

**Why this priority**: it is the typical use of disabled options (`# debug: true`), today
lost or moved to another section.

**Independent Test**: read then rewrite a file with comments at the end of a nested section
and at end of file; check their place.

**Acceptance Scenarios**:

1. **Given** a comment after the last key of a nested section, **When** the file is
   read then rewritten, **Then** the comment stays in this section, after its last key.
2. **Given** comments after the last key of the file, **When** the file is read then
   rewritten, **Then** they stay at end of file.
3. **Given** a section whose keys have all been removed programmatically, **When** it is
   rewritten, **Then** its section footer stays in its layout, and it is written when the format
   keeps a line for the empty section (TOML). In YAML, an empty section is written `section: { }`: there
   is no line to put the footer on, and it stays in memory without being written.

---

### User Story 4 - Programmatic access for the integrator (Priority: P2)

NTConfig reads the file, rebuilds a configuration from its model, then rewrites it. It
must be able to read, write, remove and copy each comment position (the six positions of
key and of value, the section footer, the header, the end of file) from one configuration to
another, and to move the comments of a key with it during a migration.

**Why this priority**: without this access, the comments kept on read would be lost as soon as
NTConfig rebuilds the tree (NTConfig branch `fix/unknown-keys-warn-backup`).

**Independent Test**: read a commented file, copy all its comments into a configuration
rebuilt with the same keys, rewrite the latter and compare to the upstream file.

**Acceptance Scenarios**:

1. **Given** a configuration read from a commented file, **When** the integrator copies its
   comments into another configuration of the same shape then rewrites it, **Then** the result
   contains the same comments in the same places.
2. **Given** a key moved to another path, **When** the integrator also moves its
   comments, **Then** all its positions, the one of the key as the one of the value, follow the
   key.
3. **Given** existing code that uses only the current comment access, **When** it is
   recompiled against the new version, **Then** it compiles and behaves identically.

---

### User Story 5 - Comments of list items (Priority: P3)

A user comments the items of a list (above an item, or at end of line), in
YAML. As long as he does not touch the list, each item keeps its own comments on
rewrite. If he modifies the list, the comments stay, grouped above the key of
the entry. In TOML, they are always grouped above the entry and the lists stay in line
(Q2, answered: YAML first, TOML unchanged).

**Why this priority**: requested "if it is reasonable". Lists today have no place to
store a comment in YAML nor in TOML. The YAML engine keeps them per item; TOML, which is mostly
used for mod configurations, never needed it.

**Independent Test**: read then rewrite a commented multi-line list in YAML and in TOML;
compare the YAML to the measured facts of the engine alone ([research.md](research.md) R3), then modify the
list and check the fold, without loss of text.

**Acceptance Scenarios**:

1. **Given** a YAML list whose one item is commented above and another at end of line,
   **When** the file is read then rewritten without the list changing, **Then** each comment is
   written for its item: above the item (after the `- ` indicator, the value moving to the
   next line) and at end of line of the item, in the layout of the engine.
2. **Given** the same file rewritten twice, **When** the second write is compared to the
   first, **Then** the two texts are identical.
3. **Given** the same list whose one item has been added, removed or replaced programmatically,
   **When** it is rewritten, **Then** no comment is lost: they are folded above the first
   item, in the order of the read file, those at end of line as block lines (fold, FR-014).
4. **Given** a TOML list written on several lines with a comment above an item,
   **When** the file is read then rewritten, **Then** the comment text is written above
   the line of the key and the list returns to its in-line form (`x = [1, 2]`).

---

### Edge Cases

- Value on several lines (YAML block `|`, TOML multi-line string, multi-line list) followed
  by a comment at end of line: in TOML, the comment stays after the end of the value. In YAML,
  a scalar block ends with its last line, with no place for a comment: the one of the value
  is written above the key, and the comment lines placed under a block are those of what
  follows — the next key, the next item or the footer of the section
  ([data-model.md](data-model.md) § 4, rule 4 ter). No blank line is written under a block,
  which the engine would read back as the end of the block.
- Comment at end of line on an in-line YAML collection or an in-line TOML collection or table
  (`{a: 1}`, `[1, 2]`): it stays on the line of the **key**, because the writer writes the
  collection as a block, and it is read back at end of line of the key (FR-005, E2). A comment put
  on a value that becomes a table moves to the line of the header (`[t] # …`). The comments
  **inside** these values are not kept (the formats do not write them
  today).
- Comment text containing `#` or meaningful spaces: kept as is.
- Key removed programmatically: its layout positions (the five others, its blank lines and
  its list item comments) disappear with it, and no orphan comment is
  written in its place. The comment **before the key** follows the existing behavior of `commentMap`:
  it can stay there, and it comes back only with a key of the same name.
- Value replaced by another type (scalar → section): the comments of the entry stay.
- Commented YAML list whose value changes (item added, removed or replaced): the fingerprint of the
  list no longer matches, its item comments are folded above the key of the entry,
  without loss of text (FR-014).
- Entry whose value becomes a section: the "value" positions are no longer written for
  this entry (FR-005); the "after the key" is folded above the line of the key, after its
  comment before the key, and read back with it; the comment placed between `section:` and its first
  key is the one of this key, on read as on write.
- Entry whose value is a sequence written as a block: "after the key" and "before the value" have
  no place of their own there, because the engine attaches every line between the key and the first `- `
  to item 0 (limit of the format). The writer folds them above the line of the key, just
  after the comment before the key, in this order: before the key, then "after the key", then
  "before the value", then the folded item comments; reading back returns the whole block
  as comment before the key, and a second write is identical. A comment written by
  hand at that place stays the one of item 0.
- Configuration read in YAML then written in TOML: the six positions of the model do not fit on the
  three physical places of TOML; the twin positions are written one after the other and the
  TOML read back returns them merged, without loss of text.
- Floating comment in the middle of a section, separated from the keys by blank lines: it becomes the
  comment above the key that follows it (simple and predictable rule).
- File that contains only comments: they are kept (header or end of file according to
  the header rule).
- Configuration without comment support, or format without comments (JSON):
  behavior unchanged.
- HOCON: behavior unchanged; the positions of the model are ignored there on write, without loss
  compared to today.
- TOML: control characters stay forbidden in comments, whatever their
  position.
- Section emptied programmatically in YAML: the footer stays in the layout, but an empty section
  is written `section: { }`, which has no line to put it on: it is written after it, as "after the
  value", and read back as the comment of what follows; its text is not lost.
- TOML: the footer of a section that has sub-sections follows its last simple entry, then a blank
  line separates it from the first sub-section header, and it is read back as the footer of the section. A
  section that has **no** simple entry has no line of its own: its footer is written above the
  first sub-section header and read back as the comment before the key of this sub-section
  (limit of the format). A table emptied programmatically that keeps a footer is written `[table]` and keeps it,
  instead of `table = {}`.
- TOML: nothing in the text says where a table ends. The comments between the last key
  of a table and the header of the next table are a section footer if they are separated from this
  header by a blank line; otherwise they are the comment above the next table (same
  rule as the header, FR-003).

## Requirements *(mandatory)*

### Functional Requirements

**Comment positions**

- **FR-001**: The library MUST distinguish, for each entry of a commented configuration,
  **six positions**, those of BoostedYAML (Q1): **before**, **at end of line** and **after**,
  each separately for the **key** and for the **value**. For a simple entry:
  - before the key: the lines above the entry — it is the comment of the existing access;
  - at end of line of the key: what follows the colon (`server: # …`, `[server] # …`);
  - after the key: what the reader stores after the key node;
  - before the value: the lines between the key line and the value (`key:` then the comments
    then the rest);
  - at end of line of the value: what follows the value on the same line (`port: 80 # …`);
  - after the value: what the reader stores after the value node.
  None of these positions MUST be merged with another on read.
- **FR-002**: The library MUST keep, for each section (root included), the comments
  placed **after its last entry** (section footer). The footer of the root is the **end of the
  file**. The footer keeps a place of its own, and not the single "after the value" position of the
  last entry, to stay readable and rewritable when all the entries of the section have been
  removed.
- **FR-003**: The **header** of the file is the block of comments placed at the head and followed by a
  blank line (Q4, answered). It MUST NOT be also assigned to the first entry. Without a blank
  line, this block is the comment above the first entry and there is no header.
- **FR-004**: A comment in the middle of a section, which is neither at end of line nor after the
  last entry, MUST be assigned to the "before the key" position of the entry that follows it.
- **FR-005**: The **value** positions apply only to an entry whose value is a
  scalar or a collection. For an entry whose value is a section, the readers do not
  fill them and the writers write nothing at these positions; the comment placed between
  `section:` and its first key stays the comment above that key, and the "after the
  value" of the last entry is the section footer.
  In YAML, the "after the key" of an entry whose value is a section is folded **above the
  line of the key**, just after the comment before the key of the entry: written after the node of
  the key, it would fall between `section:` and its first key, where the engine reads it back as the
  comment before the key of that first key, and it would move with it. Reading back returns
  the whole block as comment before the key of `section`: the position changes once, then the
  file is stable (FR-013).
  A comment at end of line put on a value that the writer does not write on the line of the
  value — a YAML collection, written as a block — or on an entry that became `[table]` in TOML is
  written on the line of the key, at the "at end of line of the key" position, and read back there: it stays
  on one line, next to its key, without loss of text. The "before" and "after" positions of the
  value stay above and below the line of the key.

**YAML and TOML read and write**

- **FR-010**: The YAML and TOML readers MUST read each position defined in FR-001 to FR-005 that
  their format can carry and assign it to its place. Neither of the two formats carries the six
  positions: TOML carries three, YAML five — "after the key" and "before the value" share
  the same physical place there, between the line of the key and the value ([data-model.md](data-model.md) § 6).
- **FR-011**: The YAML and TOML writers MUST write each position in its place: before the key,
  at end of line of the key, after the key, before the value, at end of line of the value, after the
  value, plus the section footer, the header and the end of file. In a format that has no
  distinct physical place for two positions ([data-model.md](data-model.md) § 6), the two are
  written one after the other in the shared place, without loss of text.
- **FR-012**: The text of a comment MUST be kept as is after the comment marker
  and one optional space: no space added, no inner space removed.
- **FR-013**: A read followed by a write, then by a new read and a new
  write, MUST produce exactly the same text twice (stability).
- **FR-014**: The comments of the items of a list MUST be kept (Q2, answered: YAML
  first, TOML unchanged):
  - **YAML, list unchanged since the read**: the comment placed above an item and
    the one placed at end of line of that item MUST be stored separately, for that item,
    by its index, with the fingerprint of the read list (size and hash of each item). On
    write, if the current list has the same fingerprint, each comment is written for its
    item: a block comment before the item, an end of line comment after it — or
    above it when the item is a collection or a scalar block, which have no line of
    their own for an end of line. The layout obtained is that of the engine (`- # …`, value on
    the next line) and not that of the upstream file; it is stable from the first write
    (FR-013).
  - **YAML, different fingerprint** (item added, removed or replaced): the comments per item
    MUST NOT be lost. They are folded into the comment **before the key** of the entry that
    carries the list, after the one it already has, in the order of the read file, those at end of
    line becoming block lines. This place is read back as the comment before the key, so
    a second write is identical to the first (FR-013).
  - **TOML**: no position per item is read and none is written. The item
    comments are folded into the "before" comments of the entry, and the lists keep their
    in-line form (`x = [1, 2]`).
  No comment text MUST be lost, in any of these cases. A list of sections is
  not affected: its items are sections, with their own layout.
- **FR-015**: The number of blank lines before each entry and before each section footer MUST be
  kept (Q3, answered), including when the entry carries comments; an entry added
  programmatically has none, except for the current layout rules of the writer.

**Programmatic access and compatibility**

- **FR-020**: The existing access to the comments of an entry (read, write, removal)
  MUST keep its meaning: it applies to the comment before the key (the `(KEY, BEFORE)` position of the
  model of the reference).
- **FR-021**: Each position of the model MUST be readable, writable and removable programmatically,
  for a given entry or a given section; the comments per list item (FR-014)
  MUST be readable and writable by index, and clearable.
- **FR-022**: All the comments of a configuration tree MUST be copyable to another
  tree, list item comments and fingerprint included, and those of an entry movable
  to another path, in one operation each.
- **FR-023**: No existing public signature MUST be removed or modified in an incompatible way;
  the API compatibility check (spec 001) is the authority. A third-party implementation of a commented
  configuration, written against the current version, MUST keep compiling.
- **FR-024**: Configurations without comments, the JSON format and the HOCON format MUST keep
  their current behavior.

**Divergence from upstream**

- **FR-030**: The modifications of files coming from the upstream project MUST be limited to
  what is necessary, listed in the plan and justified; the new types go into new files.

**User documentation**

- **FR-031**: The user documentation of the fork MUST describe the limits of comment
  keeping and the differences between YAML and TOML: comments per list item in **YAML
  only**; layout of the engine (`- # …`, value on the next line) instead of the layout
  of the upstream file; fold above the key when the list has changed since the
  read; TOML fold of the item comments with lists that stay in line; the
  twin positions of TOML and the five positions of YAML ([data-model.md](data-model.md) § 6);
  the footer of a TOML section that has sub-sections, written after its last simple entry then
  read back as the footer of the section, and above the first sub-section only when the
  section has no simple entry; the footer of a section emptied in YAML, written after `{}` and read back
  as the comment of what follows, whereas an emptied TOML table keeps its own by being written
  `[table]`; the comments of the items of a list of TOML tables, folded above the first
  item because the key has only one comment; the blank line that a YAML scalar block swallows, which
  the writer does not write; and the positions that change once, from the first write
  ("after the value" in YAML, blank line between a comment and its key). This documentation is the
  `README.md` of the fork, section "CommentedConfig: Configuration with Comments", where the other
  format limits are already described; no new document is created for it.

### Key Entities

- **Position**: pair (place, node) of the BoostedYAML model — place `avant` / `en fin de ligne` /
  `après`, nœud `clé` / `valeur` (Q1). Six positions per entry.
- **Comment before the key**: comment lines placed just before an entry. It is the
  comment of the existing access (`getComment` / `setComment`).
- **Comment at end of line of the key**: comment placed on the line of the key, after the
  colon (`server: # …`, `[server] # …`).
- **Comment after the key**: comment lines stored after the key node.
- **Comment before the value**: comment lines placed between the line of the key and the
  value. It is there that the comments of the list items go when their place per item is
  not kept: in TOML always, in YAML when the list has changed (Q2, answered, FR-014).
- **Comment at end of line of the value**: comment placed after the value on the same line
  (`port: 80 # …`).
- **Comment after the value**: comment lines stored after the value node; for
  the last entry of a section, it is the section footer.
- **Section footer**: comment lines placed after the last entry of a section. The footer
  of the root is the end of the file.
- **Header**: block of comments at the head of the file, followed by a blank line (already exists in the
  fork).
- **Blank lines**: number of blank lines before an entry or a section footer (Q3, answered).
- **List item comments**: for a YAML list, the comment above and the one at end
  of line of each item, located by the index of the item, with the **fingerprint** of the read list
  (size and hash of each item) that says whether the place per item is still valid (Q2,
  answered).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: On a corpus of YAML and TOML reference files that contains each comment
  position, 100 % of the comments are present after read then rewrite, with the same
  text and the same position. Two exceptions, which never concern the text (Q2, answered):
  the comments of YAML list items keep their item as long as the list has not changed,
  but in the layout of the engine (`- # …`), not in that of the upstream file; and when the
  list has changed, in YAML as in TOML, they are folded above the entry. Their text is
  checked, their upstream layout never is.
- **SC-002**: On this corpus, the second rewrite is identical, character for character, to the
  first.
- **SC-003**: The header appears exactly once in 100 % of the rewritten files of the corpus.
- **SC-004**: 100 % of the existing test suite passes, and the API compatibility check
  reports no break.
- **SC-005**: An integrator rebuilds and rewrites a file keeping 100 % of its
  comments without re-reading the file text itself.

## Assumptions

- The work starts from `dev`. Spec 001 (extension point, YAML safety, upstream portings) advances
  in parallel; it also modifies `YamlParser`. The merge order and the resolution of this
  overlap are handled in the plan.
- The assignment rules (FR-003, FR-004, FR-005) follow the most common layout of a configuration
  file; they do not try to guess the intent in the ambiguous cases.
- The blank lines are not a comment, but they are kept with the entries (Q3,
  answered).
- The model keeps the six positions of BoostedYAML, key and value separated (Q1, answered). A
  comment placed between `section:` and its first key stays the comment above that key
  (FR-005).
- TOML has no key node distinct from the value node: it only carries three of the six positions, and
  two twin positions there are written one after the other then read back merged
  ([data-model.md](data-model.md) § 6).
- With decision Q2, the comments of list items are stored **per item** in YAML,
  with the fingerprint of the read list: replacing an item counts as a change, therefore as a
  fold. In TOML, they stay "before" comments and the lists keep their in-line form
  (`x = [1, 2]`), without multi-line write.

### Out of scope

- Formatting other than the comments: quotes, indentation, style of the keys, order of the
  TOML tables.
- The comments inside in-line values (TOML in-line tables, in-line YAML
  collections).
- The per-item place of the list comments **in TOML**: it is neither read nor written, the
  comments are folded above the entry, and the writing of TOML lists on several lines
  stays out of scope (Q2, answered, FR-014).
- The upstream layout of the comments of YAML list items: the form written by the engine
  (`- # …`, value on the next line) is accepted, the engine emitter is not fixed in
  the fork (FR-014).
- HOCON and JSON.
- The merge with a default values file (the "updater" of BoostedYAML): it is the role of
  NTConfig.
- The NTConfig-side changes themselves (separate repository).
