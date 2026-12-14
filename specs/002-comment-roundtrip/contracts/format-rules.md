# Contract: read and write rules of the comments (YAML and TOML)

**Requirements**: FR-001 to FR-015 · **Decisions**: [research.md](../research.md) R3 to R7 ·
**Model**: [data-model.md](../data-model.md) § 4 to § 6

## 1. Reference corpus

The files live in `test-shared/src/main/resources/comments/` (readable by the `yaml`,
`toml` and `test-multiple` modules). Each case exists in YAML and in TOML, except `toml-merge.*`, specific to TOML,
`list-positions.*` and `section-positions.*`, specific to YAML:

| File | Content |
|---|---|
| `header.*` | header + blank line + commented key (Q4). The reverse case, a block stuck to the first key without a blank line, opens `above-inline.*`: it is a comment before the key |
| `above-inline.*` | the file starts with a block stuck to the first key (without a blank line, therefore not a header); comments before the key and at end of line, on simple keys and on sections, multi-line, with `#` and inner spaces |
| `key-value-positions.*` | the six positions of the model on one same entry: before the key, at end of line of the key, after the key, before the value, at end of line of the value, after the value (Q1); in TOML, the expected file shows the merge of the twin positions |
| `footers.*` | footers of nested sections (2 levels), footer of the root (end of file: in TOML it comes after **all** the tables, in column 0), section whose footer follows sub-sections |
| `blank-lines.*` | blank lines between entries, between groups, before a footer (Q3, answered) |
| `lists.*` | multi-line lists with item comments (above, at end of line), unchanged lists; it is the case of the **hand-written file**: a comment placed between `items:` and the first `- ` is read by the engine as the comment of **item 0**, not of the entry, and it stays so on write (§ 3); the YAML expected file keeps the comments **per item**, with the layout of the engine (`- # …`, value on the next line); the TOML expected file folds them above the line of the key, list in line (Q2, answered, R3) |
| `lists-changed.*` | same file as `lists.*`, read then modified programmatically (one item added, one removed) before the write; the YAML expected file folds all the item comments above the **line of the key**, in file order, the end of line comments as block lines; the TOML expected file is the one of `lists.*` (Q2, fold) |
| `list-positions.*` | YAML only: an entry whose value is a block sequence carries "after the key" and "before the value". No YAML file carries these two positions (the engine attaches the line to item 0), so the test sets them programmatically on the read configuration, as `lists-changed.*` modifies the list; the expected file writes them **above the key**, after its comment before the key (§ 3, limit of the format) |
| `section-positions.*` | YAML only: an entry whose value is a section carries "after the key", set programmatically for the same reason. The expected file writes it **above the key**, after its comment before the key, and keeps as is the comment written by hand above the first key of the section (§ 3, limit of the format) |
| `multiline-values.*` | YAML blocks `\|`, TOML multi-line strings and multi-line lists followed by an end of line comment |
| `inline-collections.*` | `{a: 1} # …`, `[1, 2] # …`; comments inside (not kept, documented) |
| `toml-merge.*` | TOML only: the positions that TOML does not distinguish: `key = value # …`, `[table] # …`, comments after an entry separated or not by a blank line ([data-model.md](../data-model.md) § 6) |

For each file `X.<ext>` (`yaml` or `toml`), `X.expected.<ext>` is the expected result of the read followed by the write.
It is identical to `X` except for the layout that the writer already imposes today (indentation,
quotes, style of the collections) and for the positions that the format cannot carry (§ 3, § 4).
When an expected file has to explain a difference, it does so at the head, with lines prefixed
by `#| `; `CommentCorpus.expected` removes them before the comparison, so that they are never
part of the expected text of the writer.

## 2. Assertions on the corpus (SC-001 to SC-003)

For each format and each file:
1. `écrire(lire(X)) == X.expected`, compared character by character. The cases **set
   programmatically** are exceptions, because their input file is not enough to describe the layout
   to write: `*-changed.*`, whose test modifies the list, and `list-positions.*` and
   `section-positions.*`, whose test sets the positions on the read configuration. They are compared
   only to assertion 2, plus their dedicated test;
2. `écrire(lire(X.expected)) == X.expected` (stability, FR-013), including for the cases set
   programmatically: the fold is written above the key, so it is read back as the comment before
   the key and the second write is identical;
3. each comment of `X` is present in the result, with the same position: check through
   the API (contract comment-layout-api). The comments of list items are exceptions, by
   decision (Q2): in YAML they come back by index as long as the list has not changed, but in the
   layout of the engine (`- # …`), not in that of the file; when the list has changed
   (`lists-changed.*`), and always in TOML, they come back above the key of the entry. Only
   their text is checked, never their upstream layout;
4. the header appears once only.

## 3. YAML: correspondence with SnakeYAML Engine

| Position | Read | Write (events produced by `YamlWriter`) |
|---|---|---|
| Header | `BLOCK` at the head of the first key, before the first `BLANK_LINE` | `CommentEvent(BLOCK)` before the first key, then `CommentEvent(BLANK_LINE)` |
| Before the key | `blockComments` of the key, except header, blank lines and footer | `CommentEvent(BLOCK)` before the `ScalarEvent` of the key |
| At end of line of the key | `inLineComments` of the node of the key (`server: # …`) | `CommentEvent(IN_LINE)` after the `ScalarEvent` of the key |
| After the key | `endComments` of the node of the key | `CommentEvent(BLOCK)` after the `ScalarEvent` of the key; above the key, after its comment before the key, when the value is a sequence written as a block or a section (§ 3, fold) |
| Before the value | `blockComments` of the node of the value, plus the comments of the items of a sequence folded here when the list has changed (Q2, R3); for an entry whose value is a block sequence, nothing is ever read there: the engine attaches the line placed between the key and the first `- ` to **item 0** (R3) | `CommentEvent(BLOCK)` after the `ScalarEvent` of the key, before the node of the value; above the key when the value is a sequence written as a block (§ 3, fold) |
| At end of line of the value | `inLineComments` of the node of the value (`port: 80 # …`) | `CommentEvent(IN_LINE)` after the `ScalarEvent` of the value |
| After the value | `endComments` of the node of the value | `CommentEvent(BLOCK)` after the `ScalarEvent` of the value, therefore at the indentation of the entry (limit of the format, see below) |
| Above a list item (Q2) | `blockComments` of the node of the **item**, stored by index | `CommentEvent(BLOCK)` before the `ScalarEvent` of the item, if the fingerprint of the list matches; the engine writes `- # …` and the value on the next line |
| At end of line of a list item (Q2) | `inLineComments` of the node of the **item**, stored by index | `CommentEvent(IN_LINE)` after the `ScalarEvent` of the item, under the same condition |
| Blank lines (Q3) | number of `BLANK_LINE` in the `blockComments` | as many `CommentEvent(BLANK_LINE)` |
| Footer | lines whose column is the one of the keys of the section, taken from the `blockComments` of the next key one level up or from the `endComments` of the root; a section closes as soon as a key of its parent section is read, so an indented line that comes after such a key is no longer its footer but the comment before the key that follows it | `CommentEvent(BLOCK)` just before the `MappingEndEvent` of the section |

An `IN_LINE` put on a value that the writer does not write on the line of the value — a
collection, written as a block — is written as `CommentEvent(IN_LINE)` after the `ScalarEvent` of the
**key**: the comment stays on the line of the key, and it is read back at the "at end of line
of the key" position (FR-005, E2). The `(VALUE, *)` positions are not written for an entry whose
value is a section.

When the read list has changed (different fingerprint), the comments per item are written as
`CommentEvent(BLOCK)` **above the key** of the entry, after its comment before the
key, in file order, those at end of line becoming block lines: it is the fold, and
nothing is lost (Q2, R3). Writing above the first item would not do: the engine
attaches these lines to item 0, and the second write would differ (FR-013). The layout of the
comments per item of an unchanged list is that of the engine (`- # …`, value on the next
line); that of the upstream file is not found back, and that is accepted.

The engine writes a block comment only at the indentation of the entry: a comment
line placed on the line of the value has no column of its own, and a second
end of line line aligns under the `#` of the first, not under the value. "After the value"
is therefore written at the indentation of the entry, and the read back returns it in the `blockComments`
of the next key, that is as its comment **before the key**: the position changes
once, then the file is stable (FR-013). The case `key-value-positions.*` of the corpus
shows it. An entry whose value is a section carries no value position at all
(FR-005).

An entry whose value is a **sequence written as a block** cannot carry "after the key" nor
"before the value" in their place: the engine attaches every comment line between the
line of the key and the first `- ` to **item 0** (R3, measured). A comment written there would
therefore come back as the comment of item 0, then move or disappear with it. The writer folds
these two positions **above the line of the key**, just after the comment before the key of
the entry, in this order: before the key, after the key, before the value, then, when the list has changed,
the folded item comments (previous paragraph). On read back, the whole block is the
comment before the key: the position changes **once**, then the file is stable (FR-013). A
comment that a user writes himself between the key and the first `- ` stays the comment of
**item 0**: this rule does not change, and `lists.*` is the case of it (`- # …`, value on the next
line). The case `list-positions.*` shows the folded form; it is set programmatically, since
no YAML text carries these two positions.

An entry whose value is a **section** cannot carry "after the key" after the node of the
key either: the engine writes a line placed between `section:` and its first key at the indentation of
the section, and reads it back in the `blockComments` of that first key (R4, measured), which would take it
along with itself. The writer therefore folds it **above the line of the key**, just after the comment
before the key of the entry, as for a block sequence: the read back returns the two lines as the
comment before the key of `section`, at the indentation of that key, and the second write is
identical (FR-013). A comment that a user writes himself between `section:` and its first
key stays the one of that key: this rule does not change. The case `section-positions.*` shows the
two together; it is set programmatically, the position being written through the API.

A format built with its own `DumpSettings` (`YamlFormat.configuredInstance`) writes the
document markers it asks for: `setExplicitStart(true)` writes `---`, `setExplicitEnd(true)` writes
`...`. The header stays **in front of** `---`, as the upstream project wrote it, and the read back returns it
as the header of the file. When the settings ask for `setDumpComments(false)`, the emitter of the engine
cannot write any comment: the writer then goes back through the node graph, which writes the header
directly, so that the file keeps its header (`YamlDumpSettingsTest`).

## 4. TOML: three places for six positions

| Position of the model | Read | Write | Read back |
|---|---|---|---|
| Header | block at the head followed by a blank line (`parseHeaderComment`); no longer assigned to the first entry | unchanged | header |
| Before the key | `#` lines stuck before `key =` or `[table]` | above the line | before the key |
| Before the value | same lines (TOML does not separate them) | above the line, after those of the key | **merged** with before the key |
| At end of line of the key | `#` after `]` of a table header | ` # texte` after the table header | at end of line of the key |
| At end of line of the value | `#` after the value on the same line | ` # texte` after the value when the writer writes it on that line (`x = [1, 2]`); on the line of the header (`[t] # …`) when the value becomes a table | at end of line of the value, or of the key for a table |
| After the key / after the value | `#` lines after the entry and **separated** from the next one by a blank line | after the entry, a blank line before the next entry | table footer, or after the key / the value according to the place |
| Footer of a table | `#` lines after the last entry, separated from the next header by a blank line | after the last simple entry, then a mandatory blank line before the next header; an **emptied** table that keeps a footer (or another comment) is written `[table]` and not `table = {}`, otherwise the footer would be lost | table footer |
| Footer of a table that has sub-tables | `#` lines stuck to the last simple entry of the table, a blank line before the first sub-table header | after the last simple entry, then a blank line before the first sub-table header | table footer. A table **without** a simple entry has no line of its own: its footer is written stuck above the first sub-table header, and read back as the comment before the key of that sub-table (limit of the format) |
| End of file | footer of the **root**, as in YAML. After the last entry of the last table, the lines separate: those that are **indented**, and those in **column 0 stuck** to that entry (no blank line before them), are the footer of the last table; a line in **column 0 preceded by a blank line** opens the footer of the root, which goes to the end of the file. A hand-written file does not indent its tables (`footers.toml`), a file written by the library indents the footer of its tables (`blank-lines.expected.toml`) | after all the tables, in column 0, with its blank lines before it — at least one when a table precedes it, so that it is not read back as the footer of that table; the footer of a table stays indented at the indentation of that table, after its last entry | footer of the root |
| Blank lines (Q3) | blank lines counted before the entry or the block of comments | same number of blank lines | same |
| List item | `#` above an item or after its comma, in a multi-line list: read, but **folded** into the "before" comments of the entry (no read per item) | above the line of the key, the list keeping its in-line form (`x = [1, 2]`) | before the value, then before the key (Q2, TOML decision unchanged) |
| List of tables (`[[array]]`) | the block above the header of each item is **folded** into the comment before the key of the parent, in file order; the end of line `# …` of the first header goes to end of line of the key, the one of the following ones folds too | the comment folded above the **first** item, then the items, a blank line between them | the comment before the key of the parent, which a blank line separates from the next header (a blank line between two items is not represented: the key has only one `blankLinesBefore`) |

The footer of the root is therefore the **end of the file**, in TOML as in YAML: it is written once only,
after the last table, in column 0, with its blank lines before it — at least one when
a table
precedes it, without which it would be read back as the footer of that table — and it is there that it is read back. Nothing of
what precedes the first table is a footer: these lines are the comment **before the key** of
the first table (FR-004), and they stay above it, like `# Database` above
`[database]`.

A block of comments that precedes a table and that would close the **root** is not a footer: the
footer of a root is the end of the file. It is therefore stored as "after the value" of the last
entry of the root, its only other place, and read back there when a blank line separates it from the next
entry — the position changes once, then the file is stable (FR-013). The blank lines between
two blocks of one same comment are not represented: the lines of the comment follow one another.
When the root has **no entry yet** — the blocks are between the header and the first table — the
block has nobody to close: it is stored in the comment **before the key** of that table, in
file order and before the lines stuck to it (data-model § 4, rule 4), so that
`# header`, then `# orphan`, then `# orphan2` come back above `[a]` and no text is
lost; the blocks then follow one another without a blank line, and the second write is identical to the first.

An end of line comment put on a value that is not a scalar stays on the line of
the value when the writer writes it there — TOML lists stay in line — and moves to the line of the
header when the value becomes a `[table]`. It is therefore always read back at end of line, of the
value or of the key (FR-005, E2); nothing is folded above the line, except the comments of list
items, which have no place of their own in TOML.

A **dotted key** declares its entry in the sub-table it creates: `a.b = 1` is the entry `b`
of the table `a`. Its comments are therefore stored in the layout of `a`, under the key `b`, and
the write returns them with that table (`[a]` then `b = 1 # …`) — without which they ended up on
`[a]` and disappeared.

The positions that TOML **cannot** carry, and that survive only in YAML, are listed in
[data-model.md](../data-model.md) § 6: before the value against before the key, at end of line of the key
against at end of line of the value, after the key against after the value.

## 5. Outside the rules

- Comments inside an in-line table or an in-line collection: neither read nor written.
- HOCON and JSON: unchanged (FR-024).
