# Contract: API of the comments kept

**Module**: `core` · **Package**: `re.neotamia.nightconfig.core`
**Main consumer**: NTConfig (rewrite and migrations)
**Requirements**: FR-014, FR-020 to FR-024 · **Decisions**: [research.md](../research.md) R1 to R3

The annotations are those of `org.jetbrains.annotations`. The signatures are the authority; the
parameter names and the Javadoc can be refined at implementation.

## 1. Unchanged (FR-020)

`getComment`, `setComment`, `removeComment`, `containsComment`, `commentMap`, `getComments`,
`putAllComments`, `clearComments` (except for the layout, see § 3), `getHeaderComment`,
`setHeaderComment` and `removeHeaderComment` keep their signature and their meaning. The comment of an
entry is its comment **before the key**.

## 2. Access to the layout (new default methods)

```java
// UnmodifiableCommentedConfig
/** Comment layout of this section, or null if this implementation does not keep one. */
default @Nullable UnmodifiableCommentLayout getCommentLayout() { return null; }

// CommentedConfig (covariant override)
@Override
default @Nullable CommentLayout getCommentLayout() { return null; }
```

The implementations of the fork return a non-null object. The wrappers and the views delegate to the
configuration they wrap; an unmodifiable view returns an unmodifiable view.

## 3. `UnmodifiableCommentLayout` / `CommentLayout` (new files)

Two new enumerations, modelled on those of BoostedYAML (`Comments.Position`, `NodeRole`):

```java
/** Place of the comment relative to the node. */
public enum CommentPosition { BEFORE, INLINE, AFTER }

/** Which node of the entry the comment is attached to. */
public enum CommentTarget { KEY, VALUE }
```

The enumeration is called `CommentTarget` and not `CommentNode`: the nested record
`UnmodifiableCommentedConfig.CommentNode` already exists, it shadows a type of the same package in any
class that implements `UnmodifiableCommentedConfig`, and `import re.neotamia.nightconfig.core.*`
combined with the import of the nested record would make the name ambiguous.

The six positions of FR-001 are therefore the six pairs `(CommentTarget, CommentPosition)`. "Before
the key" is not in the layout: it is the comment of `getComment` (§ 1). The methods of
`UnmodifiableCommentLayout` and `CommentLayout` that take a pair therefore refuse `(KEY, BEFORE)`
with `IllegalArgumentException`; `ConfigComments` (§ 4), which has access to the configuration, translates it
into `getComment` / `setComment` of the configuration.

```java
public interface UnmodifiableCommentLayout {
    /** Comment of the entry key at the given node and position, or null. */
    @Nullable String getComment(@NotNull String key, @NotNull CommentTarget node, @NotNull CommentPosition position);
    /** Comments of the items of the list stored at the direct entry key, or null. Never creates. */
    @Nullable UnmodifiableListComments getListComments(@NotNull String key);
    /** Number of blank lines before the direct entry key (its comment included). */
    int getBlankLinesBefore(@NotNull String key);
    /** Comments after the last entry of this section; for the root, the end of the file. */
    @Nullable String getFooterComment();
    int getBlankLinesBeforeFooter();
    /** True if nothing is stored. */
    boolean isEmpty();
    /** Read-only view of a layout that reflects its writes, or null if the layout is null. */
    static @Nullable UnmodifiableCommentLayout view(@Nullable CommentLayout layout);
}

public interface CommentLayout extends UnmodifiableCommentLayout {
    /** null or empty removes; returns the previous value. */
    @Nullable String setComment(@NotNull String key, @NotNull CommentTarget node, @NotNull CommentPosition position, @Nullable String comment);
    /** Comments of the items of the list at the direct entry key, created on first access. */
    @NotNull ListComments getOrCreateListComments(@NotNull String key);
    /** Comments of the items of the list at the direct entry key, or null. Never creates. */
    @Override
    @Nullable ListComments getListComments(@NotNull String key);
    /** Removes the item comments stored for the direct entry key. */
    @Nullable ListComments removeListComments(@NotNull String key);
    void setBlankLinesBefore(@NotNull String key, int count);   // count >= 0
    @Nullable String setFooterComment(@Nullable String comment);
    void setBlankLinesBeforeFooter(int count);
    /** Removes everything stored for the direct entry key. */
    void removeEntry(@NotNull String key);
    /** Removes the layout of every entry, keeping the footer and its blank lines. */
    void clearEntries();
    /** Removes everything, the footer included. */
    void clear();
}
```

The comments **per list item** are a separate storage, by index (Q2, answered: YAML
first, TOML unchanged):

```java
/** Comments of the items of one list, by index. YAML only. */
public interface UnmodifiableListComments {
    /** Size of a list and the hash of each of its items, taken when its comments were read. */
    record ListFingerprint(int size, @NotNull List<Integer> itemHashes) {
        /** Records the current state of the given list. */
        static @NotNull ListFingerprint of(@NotNull List<?> list);
        /** True if the given list has the same size and the same item hashes. */
        boolean matches(@NotNull List<?> list);
    }

    /** Block comment above the item at index, or null. */
    @Nullable String getAbove(int index);
    /** Comment on the same line as the item at index, after it, or null. */
    @Nullable String getInline(int index);
    /** Fingerprint of the list these comments were read from, or null if not recorded. */
    @Nullable ListFingerprint getFingerprint();
    /** Indices that have a comment, ascending; may exceed the size of the fingerprint. */
    @NotNull SortedSet<Integer> indices();
    /** True if no comment is stored. */
    boolean isEmpty();
}

public interface ListComments extends UnmodifiableListComments {
    /** null or empty removes; returns the previous value. */
    @Nullable String setAbove(int index, @Nullable String comment);
    /** null or empty removes; returns the previous value. */
    @Nullable String setInline(int index, @Nullable String comment);
    void setFingerprint(@Nullable ListFingerprint fingerprint);
    void clear();
}
```

`getListComments` never creates anything, neither on the modifiable interface nor on the unmodifiable
view: a read must not change `isEmpty()`. Creation goes through `getOrCreateListComments`, on
`CommentLayout` only. `ListFingerprint` refuses a negative size or one different from the number of
hashes; two items with the same `hashCode` count as unchanged.

The `UnmodifiableListComments` / `ListComments` types are used only in **YAML**: in TOML, the
comments of the items of a list are folded into the "before" comments of the entry, and in
YAML the same thing happens when the list has changed since the read ([data-model.md](../data-model.md)
§ 3, [research.md](../research.md) R3).

Rules:
- L1. The keys are those of the **direct** entries of the section. The full path goes through
  `ConfigComments` (§ 4).
- L2. `CommentedConfig.remove(path)` removes the layout of the removed entry. `clear()` removes
  the layout of the entries it removes, but **keeps** the footer of the section and its blank
  lines (US3 scenario 3: a section emptied programmatically keeps its footer). `clearComments()` empties
  the whole layout, footer included, recursively, as for the comments before the key. The
  comment before the key follows the existing behavior of `commentMap` (D6).
- L3. An end of line comment (`INLINE`, key or value) containing a line break is refused
  with `IllegalArgumentException`. The `BEFORE` and `AFTER` positions accept several lines.
- L4. The `(VALUE, *)` positions are written by the writers only if the value of the entry is a
  scalar or a collection (FR-005); storing them stays allowed.
- L5. In a format that does not distinguish the key from the value (TOML), two twin positions of the
  same physical place are written one after the other, in the order key then value, and read back
  merged ([data-model.md](../data-model.md) § 6).
- L6. The comments per item apply only to an entry whose value is a collection
  of scalars. A list of sections has none: its items are sections, with their own
  layout.
- L7. The indices are those of the read list, from 0. Creation goes through
  `getOrCreateListComments`, never through a read. A comment stored beyond the size of
  the fingerprint is never written per item, but it is kept and copied: only the index bounds
  the write.
- L8. On YAML write, the comments per item are written for their index only if
  `getFingerprint()` is not `null` and `matches(liste courante)` is true; otherwise `above` then
  `inline` (as block lines) are folded above the key of the entry, after its
  comment before the key, by ascending index, without
  loss of text. The TOML writer always folds, and never reads `listComments`.
- L9. The copy of a layout copies `listComments` **as is** — fingerprint and **all** the
  stored indices (`indices()`, including beyond the size of the fingerprint) — (`ConfigComments.copyAll`,
  C1), so that a configuration rebuilt with the same list always writes per item.
  Moving an entry (`ConfigComments.move`) also moves its comments per item.

Known limit: the raw views `valueMap()` and the `entrySet()` iterator of `core` expose the
underlying maps, and a removal made through these paths does not touch the layout: the one of
the entry survives until the next `remove`, `clear` or `removeAll`. The methods of `Config`
(`remove`, `clear`, `removeAll`) and of `CommentLayout` (`removeEntry`, `clearEntries`, `clear`) keep
it up to date; in `core`, `removeAll` goes through `remove`.

`clear()` of a configuration backed by maps keeps the footer and its blank lines by saving them
then putting them back: it is not atomic, and a concurrent `setFooterComment` can be lost there.
`StampedConfig` and `SynchronizedConfig` empty their layout under their own lock.

Other limit: `unmodifiable()` and the views returned by the bulk operations of a
`SynchronizedConfig` expose a read-only layout (`UnmodifiableCommentLayout.view`),
but without holding its root monitor: it is not modifiable through these views, and a concurrent
read can be stale. The `getCommentLayout()` of the configuration, for its part, holds the monitor.

## 4. `ConfigComments` (new file, utility class)

```java
public final class ConfigComments {
    /** Copies every comment kind of source into target, recursively, for entries present in both. */
    public static void copyAll(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target);
    /** Moves every comment kind of the entry at from to the entry at to, merging (both must exist). */
    public static void move(@NotNull CommentedConfig config, @NotNull List<String> from, @NotNull List<String> to);
    public static @Nullable String getComment(@NotNull UnmodifiableCommentedConfig config, @NotNull List<String> path, @NotNull CommentTarget node, @NotNull CommentPosition position);
    public static @Nullable String setComment(@NotNull CommentedConfig config, @NotNull List<String> path, @NotNull CommentTarget node, @NotNull CommentPosition position, @Nullable String comment);
    // + String-path overloads ("a.b.c")
}
```

- C1. `copyAll` copies the header, the comments before the key and the six positions of the layout
  of each section, with the blank lines and the footers, as well as the comments per list
  item and their fingerprint (L9). A list of sections (list of tables in YAML, `[[array]]` in
  TOML) is walked item by item when the two lists have the same size.
- C2. `copyAll` creates no entry and replaces no value in the target.
- C3. If the source or the target has no layout (`getCommentLayout() == null`), only the
  comments before the key and the header are copied, without error.
- C4. `copyAll` and `move` **merge**: a comment absent from the source (or `null`) leaves
  the one of the target intact, for all the kinds — header, before the key, the six positions, footer,
  blank lines and comments per item. It is the usage of NTConfig, which rebuilds a
  configuration already carrying the comments of a schema then lays down those of the
  user file. `copyAll(c, c)` and `copyAll(c.unmodifiable(), c)` have no side effect: the
  equal source and target do nothing.
- C5. `move` requires both entries to exist, otherwise `IllegalArgumentException`. `setComment`
  never creates the intermediate sections of the path, and an empty comment on `(KEY, BEFORE)`
  removes the comment before the key like the other positions.

## 5. Compatibility (FR-023)

Additions only: new interfaces, enumerations and class, and default methods in
`UnmodifiableCommentedConfig` and `CommentedConfig`. japicmp, against the last published release,
must pass without a new exclusion. A third-party implementation compiles without change and returns
`null` for the layout.

## 6. Contract tests

- A minimal third-party implementation of `CommentedConfig`, written for the test and without
  `getCommentLayout`, compiles; `ConfigComments.copyAll` towards it copies the comments before the
  key.
- Each implementation and wrapper of `core` (list in [plan.md](../plan.md)) returns a layout
  that reflects the writes made by another view on the same configuration.
- The layout is published once only, and its writes are safe when the configuration
  is: `SynchronizedConfig` returns a delegate that holds its root monitor, `StampedConfig`
  publishes its own through `AtomicReference`, and the layout of an accumulator is copied into
  concurrent maps at `replaceContentBy` (`CommentLayoutConcurrencyTest`).
- The six positions are independent two by two: writing one does not change the five others.
- A position written in TOML then read back comes back in the documented twin position (§ 3, L5).
- `remove`, `clear` and `clearComments` follow L2.
- Comments per item: stored then read back with the same list, they come back by index (L8);
  once the list is modified (size or item), the write folds them above the key without
  losing any; `copyAll` copies them with their fingerprint and the target still writes per item
  (L9).
