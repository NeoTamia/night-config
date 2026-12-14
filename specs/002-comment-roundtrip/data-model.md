# Data model: comments kept

**Spec**: [spec.md](spec.md) · **Contract**: [contracts/comment-layout-api.md](contracts/comment-layout-api.md)

Nothing is persisted outside the configuration files. The entities are in-memory types.

## 1. Comment positions

The model is that of BoostedYAML (Q1, answered): a place — **before**, **at end of line**,
**after** — crossed with a node — **key** or **value**. Six positions per entry, plus the blank
lines, the section footer and the header.

| Position | Carrier | Storage | Existing? |
|---|---|---|---|
| Header | root configuration | `getHeaderComment` / `setHeaderComment` | yes (fork) |
| Before the key | parent section, key of the entry | `commentMap` via `getComment` / `setComment` | yes (upstream) |
| At end of line of the key | parent section, key of the entry | `CommentLayout.inlineKey` | new |
| After the key | parent section, key of the entry | `CommentLayout.afterKey` | new |
| Before the value | parent section, key of the entry | `CommentLayout.beforeValue` | new |
| At end of line of the value | parent section, key of the entry | `CommentLayout.inlineValue` | new |
| After the value | parent section, key of the entry | `CommentLayout.afterValue` | new |
| Blank lines before an entry (Q3) | parent section, key of the entry | `CommentLayout.blankLinesBefore` | new |
| Section footer | the section itself | `CommentLayout.footer` | new |
| Blank lines before the footer (Q3) | the section itself | `CommentLayout.blankLinesBeforeFooter` | new |
| List item comments, YAML (Q2) | parent section, key of the entry | `CommentLayout.listComments` | new |

The footer of the root configuration is the **end of the file**. The comments of the list items
have, in YAML, a storage **per item** (§ 3); in TOML, and in YAML when the list has changed since
the read, they fall into "before the value".

## 2. `CommentLayout` (one per section)

| Field | Type | Rules |
|---|---|---|
| `inlineKey` | direct key → text | a single line; `null` or empty removes |
| `afterKey` | direct key → text | multi-line, lines separated by `\n` |
| `beforeValue` | direct key → text | multi-line; it is there that the list item comments fold when their place per item does not apply (Q2) |
| `inlineValue` | direct key → text | a single line |
| `afterValue` | direct key → text | multi-line |
| `listComments` | direct key → `ListComments` | YAML only; comments by item index, plus the fingerprint of the read list (§ 3) |
| `blankLinesBefore` | direct key → integer | ≥ 0; 0 is not stored |
| `footer` | text | multi-line; `null` or empty removes |
| `blankLinesBeforeFooter` | integer | ≥ 0 |

Lifecycle:
- a removed entry (`remove`, `clear`) loses its layout data, list item comments
  included;
- `clearComments()` also empties the layout;
- replacing the value of an entry (`set`) keeps the layout, `beforeValue` included: the
  comments belong to the entry, not to the value (it is the measured behavior of
  BoostedYAML, [research.md](research.md) R3). The `listComments` are kept too, but the fingerprint
  no longer matches as soon as the list changes: they then fold into `beforeValue` (§ 3);
- the footer survives `clear()`: it belongs to the section, not to its entries. A parser therefore sets it
  **once**, at the end of the read, through `ParsingMode.putFooterComment`, as the header through
  `putHeaderComment`: `REPLACE` replaces the footer and its blank lines, `MERGE` sets it only if the
  file has one, `ADD` only if the destination does not have one yet. `REPLACE` also starts from an
  empty layout, so that a read back never adds the footer of the previous content;
- a sub-section created by `createSubConfig()` has its own `CommentLayout`, empty;
- the value positions are written only if the value is a scalar or a collection (FR-005).

## 3. List items (Q2, answered: YAML per item, TOML folded)

**Decision**: a storage per item in YAML, nothing per item in TOML.

**YAML, list unchanged since the read.** `CommentLayout` gains `listComments`, from direct key →
`UnmodifiableListComments` / `ListComments`:

| Field | Type | Rules |
|---|---|---|
| `above` | index → text | block comment above the item; one or more lines (`\n`) |
| `inline` | index → text | end of line comment of the item; a single line |
| `fingerprint` | size + hash of each item | noted on read, copied as is, never recomputed by the library |

Read: the `blockComments` and the `inLineComments` of the node of **each** item of a sequence
are stored by index ([research.md](research.md) R4). Write: a `CommentEvent(BLOCK)` before
the item and a `CommentEvent(IN_LINE)` after it, and only if the current list has the same
fingerprint as the one noted on read. The engine then writes `- # au-dessus 1` then the value on the
next line (R3, "SnakeYAML Engine alone"): the upstream layout is not found back, and
that is accepted, the engine emitter is not fixed in the fork. A second write is
identical to the first.

**YAML, item that is itself a collection** (`- [1, 2] # …`, `- - 3 # …`): it has no line of
its own for an end of line comment, and the comments of its own items have no place
per item — the model has only one `above` and one `inline` per index. Their texts are therefore folded into
the `above` of the item, in file order; the writer writes them before the `- ` of the item, the
engine reads them back on that item, and the second write is identical (FR-014, FR-013). The
`matrix` case of `lists.*` shows it. When the item is a list whose first item, at any
depth (`- - {x: 1} # c`, `- - - {x: 1}`), is a non-empty section, the engine reads back a
line written after the `- ` as the comment of the first key of that section: the writer therefore writes these lines there,
above that key, and the read back returns them to it. The place changes once
(from the item to the key), the first write is already stable. The footer of a section that is
an item of such a list, followed by a scalar item, is written above that item,
after its `- `, and read back as that footer (§ 4, rule 3).

**YAML, modified list** (different fingerprint: size, or hash of an item): the comments
per item are not lost. They are written into the comment **before the key** of the entry, after
the one it already carries, in file order — ascending index, `above` then
`inline` — and the `inline` become block lines. The text is kept, the place per item
is not: it is the behavior of BoostedYAML (R3). Writing above the key, and not
above the first item, is what makes the fold stable: the lines are read back there as the
comment before the key (SnakeYAML Engine would attach lines above the first `- ` to
item 0, and the second write would differ).

The folded form is stable: it is written above the line of the key, so read back as the
comment before the key, and `écrire(lire(attendu)) == attendu` is checked on this folded form
itself — it is there that the stability assertion (FR-013) applies for `lists-changed.*`, whose input
file is the one of `lists`, with a list that the test modifies.

**TOML**: nothing is read per item. The comments of the items are folded into the
"before" comments of the entry, and the list keeps its in-line form (`x = [1, 2]`, never on
several lines). The comments inside a bracketed array are rare in TOML,
especially in mod configurations, and upstream night-config (used by NeoForge) never
supported them.

This point does not concern the entries of lists of sections (list of tables in YAML, `[[array]]` in
TOML): their items are sections, which have their own layout. In YAML, the comments
of the **other** items of a list that contains a section stay read by index, and those that the
section item itself carries (end of line of a `{…}`) are folded into its `above`.

**YAML, commented item that is an empty collection** (`- {} # …`, `- []`): the engine writes it `{}` or
`[]` with no place for a comment around it (a block line emitted before it breaks the indentation).
All the item comments of the list are then folded above the key, as for a
modified list; the `mixed-list-empty.*` case of the corpus shows it. An end of line comment set
programmatically on an item that is a collection is written above the item.

**TOML, read of a YAML**: the `listComments` read in YAML are written by the TOML writer into the
"before the value" lines of the entry, `above` then `inline` by index, whether the list is written
in line (`x = [1, 2]`) or as `[[array]]` (above the first header).

**TOML, `[[array]]`: a limit of the model.** The model has **only one comment per key** of the
parent section, and a list of tables is a single key. The comments written above the
header of each item, and those at end of line of these headers, therefore **fold into the
comment before the key**, in file order; the writer writes them above the **first**
item, and a blank line separates the items — without it, the header of an item would take the footer
of the one above for its own comment. No text is lost or written twice, but all
the headers share the place of the first (`toml-array-of-tables` is not in the corpus: it is a
test of the `toml` module).

## 4. Assignment rules on read (common to both formats)

1. A block at the head of the file followed by a blank line is the **header**; otherwise it belongs to the
   first entry (Q4, answered). The blank line that separates it from the rest is the one that the writer
   writes after it; the **following** blank lines are those of the first entry
   (`blankLinesBefore`), written under the header. The TOML writer counts the blank line of the header
   among those of a table: when a table follows the header, the TOML reader counts it too.
2. A comment on the same line as a value or as a section header is "at end of line":
   of the **value** for `key = value # …` and `port: 80 # …`, of the **key** for `[table] # …` and
   `server: # …` (it is there that the two formats store it, research R4 and R6).
3. The comment lines placed after the last entry of a section form its **footer**.
   They therefore do not fill "after the value" of that last entry: it is the same place
   in the file, and the footer wins, to stay rewritable when the section is emptied. In
   YAML, the indentation designates the section, and a section closes as soon as a key of its parent
   section is read: a line indented like its keys that comes after is no longer its footer, but the
   comment before the key that follows it. The engine gives the lines placed under the last key
   of a list item to the next item: when it is a scalar, those indented
   like the keys of a section opened by the item above are its footer, as above
   a key; the footer of the item itself has no indentation that distinguishes it, it is read back
   above the next item. A line **alone on its line** above the `- ` of an item,
   indented like the keys of the section of the item above (which are also those of
   the item), closes that section; a line written after the `- ` is the comment of the item,
   as well as all those that follow it. When the item is itself a list, the engine gives
   these lines to its first scalar, read in the same way. In a list that is itself an
   item of a list, whose items have no comment of their own, a line written after the
   `- ` of the next item (the engine writes the footer there) is also that footer: at the column of
   the scalar item, at any column when the item is a list. The footers of a
   block of lines are its first lines: as soon as a line closes nothing, the following ones
   neither, and the footers stay above the comment of what follows. A line only closes a
   section that the document has not gone past: under the start of its last node and above the
   node that follows it; the section of an item before the previous one, or of a list already finished, takes
   no footer, whatever its column. A value left empty (`clé:`), which the engine
   places on the token that follows it, under the comment lines, counts for the line of its key.
   A footer that starts with an empty `#` line keeps it. In TOML,
   only the part separated from the next table header by a blank line is a footer; the part
   stuck to it is above the next table (research R6). At the end of the file, the blocks
   separate: the **indented** lines, and those in **column 0 stuck** to the last entry
   of the last table (no blank line before them), are the footer of that table (files
   written by hand do not indent their tables, like `footers.toml`); a line in **column 0
   preceded by a blank line** opens the footer of the root, which goes to the end of the file (§ 6).
4. Any other comment is the comment **before the key** of the entry that follows it (FR-004).
   A file that contains **only comments**, or nothing, is an empty configuration: the
   first block, followed by a blank line, is the header, and the rest is the footer of the root; without
   a blank line, the whole block is that footer, as in TOML. As in rule 1, the blank line under
   the header is the one the writer writes with it: `blankLinesBeforeFooter` counts those that
   follow it, in both formats. The writer then rewrites these lines alone, without `{}`.
4 bis. YAML: SnakeYAML Engine reads a comment line **aligned** on the `#` of an end of line comment as
   the continuation of it (`a: 1 # x` then `     # y`). An end of line has only one
   line: the first stays at end of line, the following ones go to the block place that follows the line
   in the file — "after the value" of a scalar ("after the key" if the value is on the next
   line), the comment before the first key of a section ("after the key" if it is empty),
   "before the value" of a list (written above the key), and, for the end of line of a list
   item, the `above` of that same item, after the one it already carries.
4 ter. YAML: a **scalar block** (`|` or `>`) ends where a less indented line begins.
   SnakeYAML Engine gives the comment lines placed under it to the scalar, as end of line
   comments, but they are on lines of their own: the reader returns them to what follows, as
   any other comment line — the comment before the next key, the `above` of the next item, or the
   footer of the section, which the indentation of each line separates (rule 3). A
   comment on the line of the indicator (`a: | # …`) stays at end of line of the key.
5. The comments of the items of a YAML list are stored **per item** (§ 3); in TOML, and
   in YAML when the fingerprint of the list no longer matches, they are folded into **before the
   value** of the entry.
6. The blank lines before a block (comment and entry) are counted in `blankLinesBefore`
   (Q3, answered). TOML: a blank line **inside** the block above an entry cuts it,
   as above a table: the part above the last blank line closes the entry above
   ("after the value"), the rest is the comment before the key. YAML: after a simple scalar
   (without quotes), the scanner of SnakeYAML Engine 2.10 only stops before the blank lines,
   which it then returns, if the next line is less indented, is a comment or starts with
   a word that ends with `:`. Above `max players: 2`, or the `- ` of an item, it takes them
   for end of lines of the scalar and returns none. The reader counts them between the end of the
   scalar and the next key when all these lines contain, in the read text, only
   spaces or tabs, and the engine returns neither comment nor blank line there; it puts them
   above the key like those the engine returns. A line that carries an indicator (`-` or
   `?` alone, `- !!map`, `- &ancre`) is not empty: the gap is left as is. Between a scalar item
   and a section item (`- word`, blank line, `- b: 1`), the blank line is read on the
   first key of the section, but the writer writes blank lines between two items only at the
   end of a section item: it is not written (the first write is stable).
6 bis. A footer made **only** of empty `#` lines is dropped with its blank lines, like such a
   header (YAML, and footer of a TOML table): otherwise its blank lines would be written once, then
   lost on read back.
7. A CRLF end of line is **one** end of line: the `\n` that follows the `\r` does not count as a
   blank line, and it therefore adds no `blankLinesBefore` (TOML, the two formats already accepting it
   on read). On write, each format writes its end of lines: LF by default, or the style one
   asks of it (`TomlWriter.setNewline`).

## 5. Text of a comment

- The marker (`#`) and **one** space that follows it are removed; the rest is kept as is, inner
  spaces included (FR-012). The spaces at end of line are removed.
- On write: `#`, a space, then the text. A blank line of the text is written `#`.
- A blank line **between two blocks of comments** is not represented: the lines of a
  comment follow one another without a blank line. The blank lines *before* a comment, for their part, are
  kept (`blankLinesBefore`, `blankLinesBeforeFooter`). Exception, the footer of the root: a
  blank line between two of its blocks is kept there as a blank line of the text, therefore rewritten `#`
  (`# eof 1`, blank line, `# eof 2` comes back as `# eof 1`, `#`, `# eof 2`); no text is
  lost and the second write is identical to the first.
- TOML: control characters stay refused (current rule of `TomlParser.setComment`).

## 6. TOML correspondence: three physical places for six positions

TOML has **no** key node distinct from the value node: `key = value` is a single line, and
`[table]` has no value. The two twin positions of one same physical place are therefore
**written one after the other, without loss of text**, and **read back merged**.

| Physical place | Positions of the model | Write | Read back |
|---|---|---|---|
| lines above `key =` or `[table]` | before the key + before the value | lines of the key, then lines of the value | before the key (the separation is lost) |
| ` # …` at end of line | at end of line of the key + at end of line of the value | key then value on the same line, separated by a space | at end of line of the value (simple entry), at end of line of the key (`[table] # …`) |
| lines after the entry | after the key + after the value + section footer | key then value, followed by a blank line if an entry follows | section footer, or before the key of the next entry if the blank line is missing |

The footer of a table that has sub-tables follows its **last simple entry**, then a blank line
separates it from the first sub-table header: it is thus read back as the footer of the table.
"After the key" and "after the value" of that last entry are written **under the blank lines
of the footer**, just above it — likewise above the footer of the root when no table follows:
written above these blank lines, the reader would cut the two blocks at the blank line, and the
second write would move it. They are read back as the start of the footer. A
table that has **no** simple entry has no line of its own: its footer is written stuck above the
first sub-table header, and read back as the comment before the key of that sub-table (limit of the
format).

An entry written as a `[table]` or a `[[array]]` has only one line, its header: "after the key",
"before the value", the item comments (§ 3) and "after the value" are written above the
header, after the comment before the key, and read back as that comment; the two ends of line
are written on the header, `[t] # clé # valeur`, as on the line of a simple entry. A table that
contains only sub-tables keeps its header when it carries an end of line comment,
which has no other line.

The blank lines on either side of a comment are all counted (FR-015): those above
a comment that closes the entry above ("after the value") are written under it, before
the next entry; those under a comment stuck to the next key are written above it.
The number is kept, the place changes once. A `[[array]]` has only one number of blank lines, that
of its key: it is the one of its **first** item, the blank lines before the following items are not
kept. Before an `[[array]]`, the writer writes exactly the
read blank lines, without counting one for the separator that it does not write.

An end of line comment put on a value that is **not** a scalar stays on the line of
the value when the writer writes the value there — TOML lists stay in line, `x = [1, 2] # …` — and
moves to the line of the **header** when the value becomes a `[table]` (`[t] # …`, FR-005, E2). It
is therefore always read back at end of line, of the value or of the key; nothing is folded above the
line, except the list item comments, which have no place of their own, and those of the sections
that a value written on one line contains — a YAML list that mixes sections and scalars
becomes an in-line array of tables: the comments of these sections are folded above
the entry, in file order.

The blocks of the items of an `[[array]]` fold into a single comment of the key (§ 3): the
reader gathers their lines during the read and sets the comment once, at the end, so
that reading n commented items takes a time proportional to n.

## 6 bis. YAML correspondence: five physical places for six positions

YAML distinguishes the key from the value, but **not** "after the key" from "before the value": the two
are the comment lines between the line of the key and the value (`server:` then
`# …`, then the keys of the section). A reader stores them in one of the two, never in the two,
and a writer writes them one after the other in this order. The four other positions each have
their place (before the key, at end of line of the key, at end of line of the value, after the
value), plus the footer, the header and the blank lines.

Consequence for a configuration read then written: nothing is lost in text, one position is
simplified, and the second write is identical to the first (FR-013).

A limit common to both formats: **a blank line between a comment and the key it precedes**
(`port: 1` / `port = 1` after the comment and a blank line) has no place in the model, which only
keeps `blankLinesBefore`, therefore before the block. The writer writes it **above the comment**
(YAML `server:` then blank line then the comment; TOML `[server]` then blank line then the
comment), and the read back keeps it there: the number of blank lines is kept, its place changes once,
then the file is stable (FR-013, FR-015).

Other limits, specific to YAML:

- **a single end of line per line**: two end of line comments written one under the other
  would be read back as a single one on two lines (§ 4, rule 4 bis). For a section or a list that
  carries both "end of line of the key" and "end of line of the value", the second is written
  above the key;
- **empty collection** (`{}`, `[]`): the engine has no place for a comment on its line; its
  two ends of line are written above the key, before the lines that follow the key, in
  file order (likewise for a collection under a key that is not a simple key);
- **key that is not a simple key** (empty, longer than the limit of the settings, on several
  lines): the engine writes it `? clé` then `: valeur`, with no place between the two nor on their lines;
  all the positions of the entry, except "after the value", are written above the key. The
  engine writes the first key of a value section on the line of the `:`: when that key has a
  comment or blank lines above it, the writer first moves to the next line, and they are
  read back as those of that key, and not as the end of line of the section;
- **blank lines between the section items of a list**: the engine writes a line emitted before an
  item after its `- `; they are written at the end of the item above. The blank lines between
  the key and the first `- `, or before an item that follows a scalar, have no place and are
  lost;

- **blank line after a scalar block** (`|` or `>`): the engine reads this blank line as the end of the
  block, not as a blank line of the document, and it therefore does not arrive in the `blockComments` of the
  next key; a block that keeps its last end of lines (`|+`) would even take it for one more line
  of its value. The writer therefore writes **no** blank line under a value that it writes as a
  block — be it those of the next entry, of the footer or of the next item —, and the first write is
  already stable (`multiline-values.*` case of the corpus);
- **end of line of a value written as a block** (a string on several lines, written `|`): the block
  ends with its last line, and the engine writes a comment emitted after it on a line of its own,
  read back as the comment of what follows. This comment is written **above the key** (or of
  the list item), like the one of an empty collection; "at end of line of the key" stays on the
  line of the indicator (`a: | # …`). It is the analysis of the emitter that allows the block: it
  refuses it for a string that has a space before an end of line or at the end, or a character other
  than `\n` and printable ASCII (a tab, a carriage return), except a printable unicode character
  when the settings allow unicode (`Emitter.analyzeScalar`, SnakeYAML Engine
  2.10). The writer applies the same rule and writes such a string between double quotes,
  like a simple value: the end of line of the key stays on the line of the key, the value
  moves below, the end of line of the value stays on its line, and the blank lines under it
  are kept;
- **after the value**: the engine writes a block comment only at the indentation of the entry, not on the
  line of the value. The writer writes it **under the blank lines of what follows** — the next entry,
  the footer of the section — or above the next list item; written above these blank
  lines, it would be read back as the comment of what follows with a blank line under it, and the
  second write would move the blank line. The read back returns it as the comment before the next key,
  the start of the footer, or the `above` of the next item: the position changes once, and the
  first write is already stable (FR-013). With nothing following it in its section, it ends it,
  and it is read back as its footer;
- **footer of a list item followed by another**: the engine gives the lines placed under the
  last key of an item to the next item, at any indentation; the footer of a
  section that is an item, and not the last one, is therefore written above the next item, where it
  is read back. An item that is an empty collection (`{}`, `[]`) has no place for a line
  above it: these lines wait for the item after;
- **footer of an empty section**: an empty section is written `{}`, without a line for a footer; the footer is
  written after it, as "after the value", and read back as the comment of what follows (a
  section emptied programmatically, or an empty table read in TOML);
- **"before the value" and "after the value" of a section**: the reader gives none to a
  section (FR-005), but those set programmatically, or read in TOML, are kept: the first
  above the key, the second after the section, as after any value;
- **comment aligned on an end of line, under a blank line**: the engine reads a comment line
  aligned on the `#` of an end of line as its continuation, and fails when a blank line separates them.
  The comment of the first key of a section can be aligned on the end of line of the
  key of the section when that key has at most the indentation minus two code points (`k0: # x` with
  an indentation of 4): the blank lines between the two are then not written. A longer key
  keeps these blank lines;
- **value written as a section**: the entry receives no value position (FR-005); the
  comment placed between `section:` and its first key is the comment before the key of that
  first key — the engine stores it on the node of that key (measured on SnakeYAML Engine 2.10). Its
  "after the key" therefore has no place after the node of the key: the writer folds it **above
  the line of the key**, after the comment before the key of the entry, and the read back returns it with
  it — the position changes once, then the file is stable (FR-013). It is the same fold as
  for a block sequence; the `section-positions.*` case of the corpus shows it, set programmatically;
- **value written as a block sequence**: "after the key" and "before the value" have no
  place of their own, because the engine attaches every line between the key and the first `- ` to
  **item 0**. The writer folds them **above the line of the key**, after the comment
  before the key of the entry, in this order: before the key, after the key, before the value, then the
  folded item comments when the list has changed (§ 3). The read back returns the whole block as
  comment before the key: the position changes once, then the file is stable (FR-013). A
  comment written by hand between the key and the first `- ` stays the one of item 0; the case
  `list-positions.*` of the corpus shows the folded form, set programmatically.

What TOML **cannot** carry, and that only YAML distinguishes:

- **before the value** separated from **before the key**: the two are above the line;
- **at end of line of the key** separated from **at end of line of the value**: a single line, a single
  `#`; `key = value # …` does not allow a comment between the key and the value;
- **after the key** separated from **after the value**: same lines, after the entry.

Consequences for a configuration read in YAML then written in TOML: the twin positions are
kept in text, written in the order key then value, and the TOML read back returns them in a single
position. A second TOML write is identical to the first (FR-013); it is the position,
not the text, that is simplified. A configuration read in TOML then written in YAML gains no
position: the empty positions stay empty.

## 7. Values of a commented YAML configuration

A configuration that is **not** a `CommentedConfig` is written by the `Dump` of the engine, byte
for byte like `origin/dev` (including `!!set`, `!!binary` or a Java tag, which the reader
refuses), with one exception: the settings of the format no longer write a collection in line on
several lines (`setMultiLineFlow(false)`), and an empty collection is written `{}` or `[]` on the
line of its key, and no longer `{` then `}` on the next line, in both writers. A
`CommentedConfig`, even without any comment (it is the default type of the YAML format), is written
event by event, and each value must be read back by the reader of the format:

- an integer, a boolean, an enumeration (its name), a string, a list, a section: as
  before;
- a Java array is a list of its items, each written like any value, and it is read back
  as a `List` (a `byte[]` comes back as a `List<Integer>`); `origin/dev` wrote `'[B@…'`, which
  lost the data;
- any other value goes through the representative of the engine, but its result is kept only if it is
  a scalar with a standard tag (`str`, `int`, `float`, `bool`, `null`) **and** it is read back
  as the value itself, or as a number of the same kind and of the same value (a float read back as
  `Double`, a `BigInteger` read back in the smallest type that contains it: `5` and no longer `'5'`,
  whatever its size; `NaN` and the infinities are written `.nan`, `.inf`, `-.inf`, and no longer
  `!!float 'NaN'`);
- otherwise the value is written as its text, as `origin/dev` wrote it: a set (`'[1, 2]'`),
  a `BigDecimal` (`'1.50'`, a `Double` would lose its scale), an atomic number (`'5'`), an
  `Optional`, a `UUID`, a `java.time` type.

A `canonical` document has no place for an end of line, a footer or a blank line: it is
written as the node graph, as `origin/dev` wrote it.

## 8. Known limits

- TOML, rare: a table that has **no** simple entry and carries a footer or a comment, when
  it is followed by sub-tables or by a multi-level `[[array]]`, can see that comment
  read back as the footer of another table (its indentation changes once); likewise for the blank
  lines between an "after the value", a footer and a sub-table header written from an in-line
  table. The text is kept, the second write is stable. These forms mostly come from a YAML
  written in TOML; a TOML file read back then rewritten rarely meets them.
- YAML, end of lines in CR alone (`setBestLineBreak("\r")`): the engine reads no blank line
  before the `- ` of an item; the writer therefore writes none there, and these blank lines are lost.
- TOML: a string of nested `[[a.b]]` without a simple entry can require a third write
  before being stable.
- YAML: SnakeYAML Engine fails (`ClassCastException`) on some comment sequences that a
  hand-written file can contain, for example `--- # commentaire`, or under a scalar block
  a comment line indented, a blank line then another indented line, or a comment
  on the line of the indicator of a scalar block that is directly a list item
  (`- | # c`); `a: | # c` and `- k: | # c` are read. `origin/dev` fails in the same way. The
  reader then returns a `ParsingException`; the writer never writes these forms.
- YAML: a document that has only comments and a `---` marker (or `{}` at the root) loses its
  comments; `origin/dev` lost them too. For the same reason, a configuration without an entry
  is written without the directives of the settings (`setYamlDirective`, `setTagDirective`), which
  require a `---` marker; a configuration that has entries writes them, like `origin/dev`.
- YAML, alias: the end of line of an alias line (`b: *x # c`) is lost, and the comment of the
  anchored node is repeated on each alias. It is the engine that returns them so.
- YAML: a blank line above a scalar list item, or between a key and its first
  item, is lost: an item has no `blankLinesBefore`, only the first key of a section item
  carries one (§ 4, rule 6). `origin/dev` lost them too; the first write is
  stable.
- YAML: a line that holds only a `?`, in the text of a scalar block or the continuation of a simple
  scalar, just above the first key of a section item (`- |`, ` ?`, `- k: 1`), is taken
  for the indicator of that key: the column of the keys of the section is badly read, and its footer
  leaves it (it is read back higher, for example as footer of the root). The text is kept, the
  first write is stable.
- YAML, `LoadSettings.setUseMarks(false)`: without position, the reader no longer separates a footer by its
  column and no longer recounts the blank lines that the scanner swallows. The footer of a section is read back
  above the key that follows it (or joins the footer of the deepest section), and these blank
  lines are lost. The comment lines under a nested scalar block are read back above
  its key, one line per write; a blank line or such a comment can still move on the following
  writes. No text is lost.
