# Research: keeping YAML and TOML comments

**Date**: 2026-12-03 · **Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

The "verified" observations were reproduced on `dev` (`ab68f27`), with SnakeYAML Engine 2.10 and
the built jars of the fork. Those on BoostedYAML come from its code and from its execution: cloned
repository (`git clone --depth 1 https://github.com/dejvokep/boostedyaml`), **tag `v1.3.8`**, the last
published one, compiled against SnakeYAML Engine 2.10, then run on reference files. The
`chemin/fichier.java:ligne` citations below are those of this tag; the default
branch of the repository has the same code, within about twenty lines in `Block.java` and
`ExtendedRepresenter.java`, and the trials give the same result on both.

Q1 to Q4 are **answered** and applied in all the documents. Q2 **changed answer** after the
session of 2026-12-03: it now retains YAML first, TOML unchanged. R3 keeps the comparison with
BoostedYAML and the engine measurements that found this answer, and lists the two rejected solutions.

---

## R1. Where to store the new comments

**Decision**: one layout object per section, `CommentLayout` (new file, specific to the
fork). It carries the comment model of BoostedYAML, that is `Comments.Position`
(`BEFORE`, `INLINE`, `AFTER`) crossed with `NodeRole` (`KEY`, `VALUE`)
(`src/main/java/dev/dejvokep/boostedyaml/block/Comments.java:46-93`,
`src/main/java/dev/dejvokep/boostedyaml/utils/format/NodeRole.java:21-29`), which `Block` stores in six
lists (`src/main/java/dev/dejvokep/boostedyaml/block/Block.java:42-44`). For the **direct**
entries of the section, `CommentLayout` therefore contains:

- six positions per entry: before the key, at end of line of the key, after the key, before the value,
  at end of line of the value, after the value;
- the number of blank lines before each entry (Q3);
- the footer of the section and the number of blank lines before this footer.

Two exceptions, to avoid duplicating what exists:
- "before the key" **stays** in the current storage (`commentMap`, `getComment` / `setComment`) and
  is not copied into `CommentLayout`;
- the header stays `getHeaderComment` (existing in the fork).

Access: one single default method added to each interface, `getCommentLayout()`, then the
readers and writers by position on the layout.
- `UnmodifiableCommentedConfig.getCommentLayout()` returns a read-only view, or `null` if
  the implementation does not handle the layout.
- `CommentedConfig.getCommentLayout()` returns the modifiable view (covariant return type).

**Reason**:
- **Minimal divergence** (constitution I): each implementation or wrapper of `CommentedConfig`
  (17 classes in `core`, almost all coming from upstream) has **one** method to delegate, instead
  of about thirty (six positions × read, write, removal × `String` / `List` overloads).
- **Compatibility**: a default method is allowed by japicmp (`METHOD_NEW_DEFAULT`). A
  third-party implementation still compiles (FR-023); it returns `null`, and the writers then behave
  as today.
- `getComment` / `setComment` keep exactly their meaning (FR-020), and the "before the key" position
  is stored only once.
- The breakdown follows that of the reference: one object per section, six positions per entry, which
  makes the comparison with BoostedYAML direct (R3).

**Rejected alternatives**:
- *Methods by position directly on `CommentedConfig`* (`getInlineValueComment(path)`…): about
  thirty methods to override in 17 classes, therefore many more modified lines in
  upstream files.
- *Abstract methods, as the fork did for the header*: it breaks the compilation of third-party
  implementations, and japicmp fails (`failOnSourceIncompatibility`).
- *Encoding the position in the text of the existing comment*: it changes the meaning of
  `getComment`, and NTConfig would read markers.
- *Positions per entry without a node role*, the old answer to Q1, since replaced (a single "at end of
  line", no "after"): rejected by Q1, which retains the full model.

**Q1 is answered**: the six positions are retained. The plan, [data-model.md](data-model.md) § 2,
and the contract [comment-layout-api](contracts/comment-layout-api.md) § 3 describe them. Q2, answered
too, settles the only case that would have required a separate storage: the comments of list
items have none (R3).

## R2. Access for the integrator (US4)

**Decision**: a new utility class, `ConfigComments` (file of the fork). It carries the
cross-cutting operations:
- `copyAll(source, target)`: recursive copy of all the comments (header, comments before
  the key, six positions of the layout) to a tree of the same shape. The entries absent from the
  target are ignored.
- `move(config, fromPath, toPath)`: moves all the positions of an entry.
- shortcuts by path, `get(config, path, position)` / `set(config, path, position, text)`, which
  descend into the sub-sections down to the one that carries the layout.

`CommentedConfig.putAllComments(…)`, an upstream method, is not modified: it keeps copying
only the comments before the key.

**Reason**: FR-021 and FR-022 without touching the behavior of an existing method. A single new
file. NTConfig replaces its manual copy (`UserComments.copy`) and its re-reading of the file
text by `ConfigComments.copyAll`.

## R3. Comments of list items: comparison with BoostedYAML (Q2, answered: YAML per item, TOML folded)

### The engine keeps them

BoostedYAML reads the comments with SnakeYAML Engine (`setParseComments(true)`,
`src/main/java/dev/dejvokep/boostedyaml/settings/loader/LoaderSettings.java:88`). The engine stores them
on each item node. For

```yaml
list:
  # above 1
  - 1 # inline 1
  - 2
```

`Compose` with `setParseComments(true)` gives, on the node of the **first item**,
`blockComments = [# above 1]` and `inLineComments = [# inline 1]`; on the second, the two lists are
empty (trial). **The engine therefore keeps the place of each item comment.** The loss comes from
BoostedYAML, not from SnakeYAML Engine.

### BoostedYAML moves them

1. A list has no blocks per item: `Section.init` creates a `Section` only if the built
   value is a `Map`, otherwise a `TerminatedBlock(keyNode, valueNode, value)` — a whole sequence
   is **one** block (`src/main/java/dev/dejvokep/boostedyaml/block/implementation/Section.java:213-219`).
2. `Block.init` takes the comments of the value node
   (`src/main/java/dev/dejvokep/boostedyaml/block/Block.java:118-124`), then `collectComments`
   descends into each item of the sequence and adds its comments to the **same** list, the
   one of "before the value" of the block
   (`src/main/java/dev/dejvokep/boostedyaml/block/Block.java:136-165`, item loop
   lines 147-154); the `IN_LINE` are converted there into `BLOCK`
   (`src/main/java/dev/dejvokep/boostedyaml/block/Block.java:176-184`).
3. On write, `ExtendedRepresenter.applyComments` puts this list as `blockComments` of the node of the
   sequence (`src/main/java/dev/dejvokep/boostedyaml/engine/ExtendedRepresenter.java:183-206`), and
   accepts an `IN_LINE` only on a scalar in block style
   (`src/main/java/dev/dejvokep/boostedyaml/engine/ExtendedRepresenter.java:240-242`).

### Measured result

Input on the left, output of `YamlDocument.create(...).dump()` on the right:

| File read | Rewritten by BoostedYAML |
|---|---|
| `list:`<br>`  # above 1`<br>`  - 1 # inline 1`<br>`  # above 2`<br>`  - 2` | `list:`<br>`  # above 1`<br>`  # inline 1`<br>`  # above 2`<br>`  - 1`<br>`  - 2` |

The text is kept; neither the position per item, nor the end of line / block distinction are.
After modification of the list (adding an item), the three lines stay above the first
item: they belong to the entry, not to the items. The second rewrite is identical to the
first — the place obtained is stable from the first write.

Three consequences for this spec:
- it is not a loss of text, but a visible move: it is an acceptable fold, and it is
  what YAML does when the list has changed, and TOML always (FR-014);
- these comments are exactly the "before the value" position of the entry, which already exists
  (FR-001): the fold requires no new type;
- BoostedYAML is therefore no longer the model in the only case where the engine does better than it: the
  unchanged YAML list.

### SnakeYAML Engine alone (verified, 2.10)

Complementary trial, made with snakeyaml-engine 2.10 alone (`Parse`, `Compose`, `Dump.dumpNode` with
`setDumpComments(true)`), without BoostedYAML: how far does the engine go on its own?

**Read**: it keeps the place of each item comment. For a sequence, the events
are `=COM BLOCK above 1`, `=VAL 1`, `=COM IN_LINE inline 1`, …; after `Compose`, each
item `ScalarNode` carries its own `blockComments` and `inLineComments`, and the `SequenceNode`
itself carries none.

**Write**: `Dump.dumpNode` writes the end of line comment in its place, but a block
comment above an item comes out **after** the `- ` indicator, the value moving to the next line:

```yaml
list:
  - # above 1
    1 # inline 1
  - # above 2
    2 # inline 2
```

It is valid YAML, and a second write is identical (stable). The indentation settings
(`setIndicatorIndent`, `setIndentWithIndicator`) do not change this place; re-emitting the
read events as they are gives the same output (with, in addition, the first comment badly placed).
Removing an item removes its comments and leaves the others in place.

**Consequence for this spec**: the high-level loading (`Load`) returns the sequence as a
Java `ArrayList` and loses all the item comments. night-config stores its lists as Java
`List`: keeping a comment per item therefore requires a storage by index, with a fingerprint
of the read list, and the association with the item is lost as soon as the list changes. It is an acceptable
cost in YAML, where the engine already provides the comments per node and knows how to rewrite them in their
place, and useless in TOML. Putting it back exactly where it was would require fixing the emitter of the
engine in the fork: the `- # …` layout is therefore **accepted**, and the upstream place of the
item comments is out of scope.

### Decision (Q2, answered: YAML per item, TOML folded)

**YAML, list unchanged since the read**: `CommentLayout.listComments` (direct key →
`ListComments`) stores the comment above and the one at end of line by index, with the fingerprint of
the read list (size and `hashCode` of each item). On write, `YamlWriter` emits a
`CommentEvent(BLOCK)` before the item and a `CommentEvent(IN_LINE)` after it, **only if** the
current list has the same fingerprint. The engine then writes `- # above 1` then the value on the next
line (measured above), and a second write is identical to the first. The layout of the
upstream file is not found back, and that is accepted: the engine emitter is not fixed in
the fork.

**YAML, modified list** (different fingerprint): the comments per item are not lost. They
are folded into `beforeValue` of the entry, in file order — ascending index, `above` then
`inline` —, those at end of line becoming block lines: it is exactly the behavior of
BoostedYAML measured above. This fold is what guarantees that no text is lost.

**TOML, unchanged**: the item comments are folded into the "before" comments of the
entry and the list keeps its in-line form (`x = [1, 2]`), without multi-line write. TOML is
mostly used for mod configurations, the comments inside a bracketed array are
rare there, and upstream night-config (used by NeoForge) never supported them.

### Rejected solutions

- **The behavior of BoostedYAML for both formats** (the old answer to Q2): rejected, because
  the YAML engine already knows how to keep the place per item as soon as a fingerprint of the list is
  kept; TOML, for its part, keeps this answer.
- **The TOML write of lists on several lines**, to keep a place per item in TOML:
  rejected, because these comments are rare there, that the `x = [1, 2]` form is today's,
  and that it would have touched `ArrayWriter` and the layout of the files without comments.

## R4. YAML: read (verified)

Observations on `Compose` with `setParseComments(true)`:

| Text | Where SnakeYAML Engine stores the comment | Position of the model (Q1) |
|---|---|---|
| `# …` above a key | `blockComments` of the node of the **key** | before the key |
| blank line | `CommentLine` of type `BLANK_LINE` in these same `blockComments` | blank lines |
| `a: 1 # …` | `inLineComments` of the node of the **value** | at end of line of the value |
| `t: # …` (section) | `inLineComments` of the node of the **key** | at end of line of the key |
| `# …` between `t:` and its first key | `blockComments` of the key of the first entry | before the key of that entry (FR-005) |
| `- 1 # …` | `inLineComments` of the node of the **item** | at end of line of the item, by index (R3) |
| `# …` above an item | `blockComments` of the node of the **item** | above the item, by index (R3) |
| what the engine puts in the `endComments` of a node | `endComments` of the node | after the key, or after the value |
| `# …` after the last key of the document | `endComments` of the **root** `MappingNode` | footer of the root (end of file) |
| `# …` after the last key of a nested section, followed by a key one level up | `blockComments` of that next key | section footer, according to the indentation |
| same, at end of document | `endComments` of the root, mixed with the footer of the root | section footer, according to the indentation |

Each `CommentLine` carries its column (`getStartMark()`, verified: `@2` for a comment indented
by two spaces).

**Decision**: `YamlParser` (file of the fork) assigns each comment line to one of the six
positions of the spec:
- **before the key**: the rest of the `blockComments` of the key (what `getComment` already returns);
- **at end of line of the key**: `inLineComments` of the key node — it is `t: # …`, and it is also
  what the reference stores there (`Block.java:111`);
- **after the key**: `endComments` of the key node;
- **before the value**: `blockComments` of the value node; for a list, the comments of the
  items are folded there when the fingerprint no longer matches (R3);
- **at end of line of the value**: `inLineComments` of the value node — it is `a: 1 # …`;
- **comments of list items**: `blockComments` and `inLineComments` of the node of each
  item of a sequence, stored by index in `listComments`, with the fingerprint of the read list
  (R3);
- **after the value**: `endComments` of the value node, except those of the last entry of a
  section, which are the footer of that section (same place in the file; the footer wins, so
  that it survives the removal of the entries);
- **header**: the `BLOCK` lines that precede the first `BLANK_LINE` of the first key (Q4,
  answered);
- **blank lines**: the number of `BLANK_LINE` at the head of the `blockComments` (Q3, answered). A blank
  line in the middle of a block is counted with the blank lines before the block;
- **section footer**: a `BLOCK` line whose column is **greater** than the one of the key that
  carries it belongs to the footer of the section whose indentation matches. The `endComments` of the root
  are distributed in the same way.

The "value" positions are not filled for an entry whose value is a section (FR-005):
a line placed between `section:` and its first key is stored by the engine in the
`blockComments` of the node of **that key**, not on the `MappingNode` of the section, whose list stays
empty (measured on SnakeYAML Engine 2.10, line indented or in column 0): it is the comment before
the key of that first entry.

The text of a line is the value of the `CommentLine`, stripped of a single leading space. The
current trimming (`trim()`) is removed (FR-012).

## R5. YAML: write (verified)

Observations on the emitter of SnakeYAML Engine (`Dump.dumpNode` with `setDumpComments(true)`):
- **written correctly**: the comment above a key, the end of line comment of a
  value and the one of a key (section), the blank lines (`BLANK_LINE`), and the footer of the root;
- **commented list item**: a `blockComments` put on the node of the **sequence** is written
  above the first item, at the indentation of the items (verified on BoostedYAML, R3: the three
  comment lines come out before `- 1`) — it is the form of the fold; a `blockComments` put on the
  **node of the item** is written after the `- ` indicator, the value moving to the next line, and
  an `inLineComments` of the same node stays at end of line (measured in R3, "SnakeYAML Engine alone") —
  it is the form per item;
- **footer of a nested section**, placed in the `endComments` of the `MappingNode`: it is written in
  **column 0**, then read back as comment of the next key one level up. It is a loss of
  place, so FR-002 is not met.

On the other hand, an event stream built by the fork, with a `CommentEvent(BLOCK)` emitted
**before** the `MappingEndEvent` of the section, is written at the indentation of the section, at each
level (verified: `  # end of t`, `  # end of u`, `# end of root`).

**Decision**: `YamlWriter` (file of the fork) produces the events itself, from the
configuration, and passes them to `org.snakeyaml.engine.v2.emitter.Emitter`. It no longer builds a
`Node` tree for `Dump`. The styles and settings (`DumpSettings`) are the same as today.

The six positions translate as follows, in the order of the reference
(`ExtendedRepresenter.java:183-206`): "before the key" and "before the value" as
`CommentEvent(BLOCK)` before the matching `ScalarEvent`, "after the key" and "after the value" as
`CommentEvent(BLOCK)` after it, "at end of line" as `CommentEvent(IN_LINE)` after the `ScalarEvent`.
To these are added, for a list whose fingerprint matches, a `CommentEvent(BLOCK)` before the
`ScalarEvent` of each item and a `CommentEvent(IN_LINE)` after it (R3, decision Q2); and, for
a list whose fingerprint no longer matches, the stream of `CommentEvent(BLOCK)` of the fold, above the
**key** of the entry, in file order.

An entry whose value is a sequence written as a block cannot carry "after the key" nor
"before the value" between the key line and the first `- `: measured, the engine attaches this
line to **item 0** (R3, "SnakeYAML Engine alone"), which would take it along with itself. `YamlWriter`
therefore folds them above the line of the key, just after the comment before the key, in this order:
before the key, "after the key", "before the value", then the folded item comments when the
list has changed. Reading back returns the whole block as comment before the key: the position changes
once, then the second write is identical (FR-013). The case `list-positions.*` gives its
text, the two positions being set programmatically.

An entry whose value is a **section** cannot carry "after the key" after the node of the
key for the same reason: measured, a `CommentEvent(BLOCK)` emitted after the `ScalarEvent` of the key and
before the `MappingStartEvent` of the section comes out at the indentation of the section, between `section:` and its
first key, and is read back in the `blockComments` of that first key (R4). `YamlWriter` therefore folds
it above the line of the key, just after the comment before the key: the two lines
come out at the indentation of the key, are read back as a single comment before the key of `section`,
and the second write is identical (FR-013). The case `section-positions.*` gives its text, the
position being set programmatically.
When a position cannot be written in its place — an `IN_LINE` on a value that is not a
scalar, for example an in-line table — `YamlWriter` folds it into a block comment just
above, as the reference does (`ExtendedRepresenter.java:194-205`): nothing is lost, the
position falls back on "before".

**Rejected alternatives**:
- *Post-processing the emitted text to reindent the footers*: it is fragile, because one cannot distinguish a
  section footer from a comment above the next key whose text is identical.
- *Writing the YAML by hand, like the TOML writer*: one would have to reimplement the scalar
  quoting rules of SnakeYAML Engine.

## R6. TOML: read

**Observations**:
- `TableParser.parseNormal` (lines 74 to 81) adds the comment read after the value to the list of
  comments above, then assigns the whole to the key. It is the merge observed.
- `TomlParser` assigns the comments placed before `[table]` above the table.
- `ArrayParser` skips the comments (`Toml.readUseful`).
- The end of file comments are lost.
- The header is both read by `parseHeaderComment` and assigned to the first key.

**Decision** (upstream files: modification limited to the assignment):

TOML has **no** distinct nodes for the key and the value: `key = value` is a single line. It
therefore carries only **three** of the six positions of the model, and the two twin positions of each
physical place are merged there on read ([data-model.md](data-model.md) § 6):

| TOML physical place | Positions of the model that fall there | Read back as |
|---|---|---|
| `#` lines above `key =` or `[table]` | before the key, before the value | before the key |
| ` # …` at end of line | at end of line of the key, of the value | at end of line of the value (simple entry), of the key (`[table] # …`) |
| `#` lines after the entry | after the key, after the value, table footer | table footer, or before the key of the next entry (blank line rule) |

- `TableParser`: the comment that follows the value on the same line goes into `CommentLayout`, at end
  of line of the value. It no longer goes into the comments above. The number of blank lines
  before an entry is counted while skipping the useless lines (Q3, answered).
- `TomlParser`:
  - `[table] # …`: end of line comment of the key of the table;
  - comments between the last entry of a table and the next table header: the part
    **separated from the next header by a blank line** is the footer of the table that ends. The
    part **stuck** to the next header is the comment above that table. It is the same
    blank line rule as for the file header (Q4, answered). Thus `# Database` just
    above `[database]` keeps being its comment, as today (FR-020);
  - comments left at the end of the file: footer of the **root** (end of file), as in YAML.
    After the last entry of the last table, the **indented** lines, and those in **column 0
    stuck** to that entry (no blank line before them), are the footer of the last table; a
    line in **column 0 preceded by a blank line** opens the footer of the root, which goes to the end
    of the file. A hand-written file does not indent its tables, hence the blank line rule;
    a file written by the library indents the footer of its tables, hence the indentation rule.
    What precedes the first table is never a footer: it is the comment above that
    table (FR-004);
  - header: it is no longer also assigned to the first entry (Q4).
- `ArrayParser`: it keeps the text of the item comments, folded into the "before the
  value" position of the entry; no read by index, TOML does not want one (R3, decision Q2).
- The text of a line is kept after `#` and one optional space. The stray space
  (`#  above a`) is fixed.

**Limits specific to TOML** (nothing in the text lifts them):
- a footer **without a blank line** before the next table is read back as comment above that
  table. The writer therefore always writes a blank line between a footer and the next table header;
- the footer of a table that **has sub-tables** is written after its simple entries, therefore before the
  first sub-table, then read back by the previous rule: footer, if a blank line separates them. The
  text stays stable from the second write (SC-002);
- a configuration read in YAML then written in TOML loses the key / value separation: the twin
  positions are written one after the other (R7) and the read back returns them merged. The text is
  kept, the position is simplified.

## R7. TOML: write

**Decision**:
- `TableWriter` and `TomlWriter` write:
  - the "before" comments (those of the key then those of the value, in this order) above the
    line of the entry;
  - the end of line comments after the value (`key = value # …`) and after the table header
    (`[t] # …`), key then value on the same line;
  - the "after" comments (key then value) after the entry, followed by a blank line when another
    entry follows, so that they are read back as "after" and not as "before" of the next one;
  - the footer after the last simple entry of the table;
  - the footer of the root at end of file, after all the tables, in column 0 with its blank
    lines before it, including at least one when a table precedes it;
  - the stored blank lines (Q3, answered).
- `ArrayWriter` does not change the form of the lists: the current form (`x = [1, 2]`) stays, and the
  item comments are written above the line of the key, folded into the "before" comments
  (R3, decision Q2). The comments per item are neither read nor written in TOML, and
  the writing of lists on several lines stays out of scope.
- No comment in an in-line table (current behavior).

## R8. Overlap with spec 001

- Spec 001 modifies `YamlParser` (safety, US2) and several files of the TOML parser (TOML
  1.1 portings: `TableParser`, `TomlParser`, `StringParser`, `ValueParser`, `TemporalParser`).
- **Decision**: the implementation of this spec starts **after the merge of spec 001 into
  `dev`**, then the branch is rebased. Before that, only the test corpus and the `core` part
  (`CommentLayout`, `ConfigComments`, delegations) can advance, because they do not touch the
  same files.
- The japicmp check of spec 001 (last published release, blocking on PRs) also serves
  here (FR-023, SC-004).
- The synchronization registry of spec 001 is not touched. The upstream files modified
  here are listed in the plan, and each PR justifies them.

## R9. HOCON and JSON

**Decision**: no change. HOCON reads and writes the comments above and the header as
today. Its configuration returns an empty `CommentLayout`, which its writer ignores (FR-024).
