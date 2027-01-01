# Contract: metadata layer

**Module**: `core` · **Package**: `re.neotamia.nightconfig.core.serde`
**Consumers**: modules `serde-gson` and `serde-jackson`; any external engine that wants to apply
the metadata annotations of the fork
**Requirements**: FR-040, FR-041, FR-012 (assertions) · **Decisions**: [research.md](../research.md) R13

This document is authoritative for the public signatures (same reservations as
[key-access-api.md](key-access-api.md)). The three classes are in new files. The
default engine does not use them and does not change (FR-041).

Paths: `List<Object>` of keys (`String`) and of list indexes (`Integer`), from the root of the
conversion to the entry; the keys are those of `KeyEntry.key` (or of an alternate name present,
M8), therefore those that the engine writes and reads.

---

## 1. `SerdeMetadata`

```java
public final class SerdeMetadata {

    /** A metadata layer that finds sections, fields and keys with this describer. */
    public static @NotNull SerdeMetadata of(@NotNull ConfigKeyDescriber describer);

    /**
     * Resolves the defaults and checks the assertions of the SERIALIZING phase on source and on
     * every section reachable from it, before any conversion.
     *
     * @throws SerdeAssertException if an assertion fails (path of the entry, M3)
     * @throws SerdeException if a default value provider is invalid or fails, or if describe fails
     */
    public @NotNull WritePlan planWrite(@Nullable Object source);

    /**
     * Decides, from the raw values of source, which defaults of the DESERIALIZING phase apply,
     * for a value of type target.
     */
    public @NotNull ReadPlan planRead(@NotNull Object source, @NotNull Type target);

    /** Same as planRead, for a read into the existing object destination. */
    public @NotNull ReadPlan planReadInto(@NotNull UnmodifiableConfig source, @NotNull Object destination);
}
```

## 2. `WritePlan`

```java
public final class WritePlan {

    /** True if the engine must write replacement(path) instead of the value at path. */
    public boolean replaces(@NotNull List<Object> path);

    /**
     * The default value to write at path, may be null.
     * @throws IllegalArgumentException if replaces(path) is false
     */
    public @Nullable Object replacement(@NotNull List<Object> path);

    /**
     * Sets the comments of every written section on written, if it is a CommentedConfig
     * (sub-configurations included); does nothing otherwise.
     */
    public void applyComments(@NotNull Config written);
}
```

Known gap: `applyComments` takes the configuration written at the root. When the root of a write
is a list of sections (`serialize(List.of(section), ...)`), the comments of its sections are not
placed; the write succeeds, without comments.

## 3. `ReadPlan`

```java
public final class ReadPlan {

    /** True if the engine must not convert the entry at path (a default value replaces it). */
    public boolean omits(@NotNull List<Object> path);

    /**
     * After the engine has built result: assigns the defaults to the omitted entries, then checks
     * the assertions of the DESERIALIZING phase, on result and every section reachable from it.
     *
     * @throws SerdeAssertException if an assertion fails (path of the entry, M3)
     */
    public void complete(@NotNull Object result);
}
```

## 4. Protocol of an engine

Write (`serialize`, `serializeFields`):
1. `plan = metadata.planWrite(source)`;
2. conversion by the engine; at each entry of a section, in order, if
   `plan.replaces(path)`, the engine converts `plan.replacement(path)` (with the declared type of the
   field, through its own write path, metadata included) **in place of** the value of the
   field;
3. `plan.applyComments(written configuration)`.

Read (`deserialize`, `deserializeFields`, `deserializeToRecord`):
1. `plan = metadata.planRead(value, type)` or `planReadInto(config, destination)`;
2. conversion by the engine, without the entries for which `plan.omits(path)`;
3. `plan.complete(result)`.

## 5. Rules

- M1. **Comments**: for a field, the comments of `@SerdeConfig.comments` if there are any,
  otherwise the `@SerdeComment` of the field; several comments are joined by `\n` in the order of
  declaration (`AnnotationProcessor.getSerdeComment`). A comment is set only if the key was
  written and the configuration is a `CommentedConfig`.
- M2. **Default values**: `@SerdeDefault` annotations of the field, replaced condition by
  condition by those of `@SerdeConfig.defaults`; phase `BOTH` counts for both directions; two
  annotations applicable to the same situation → `SerdeException` (existing rule).
  - write (`SERIALIZING`): Java value `null` → `IS_NULL`; empty value (`Util.isEmpty`) →
    `IS_EMPTY`;
  - read (`DESERIALIZING`): raw value missing → `IS_MISSING`; `NullObject.NULL_OBJECT` →
    `IS_NULL`; empty value → `IS_EMPTY`;
  - supplier: field or method of the instance (write: the object written; read: the object
    built by the engine), or static member of `cls`; same checks and messages as
    `AnnotationProcessor.resolveConfigDefaultProvider`.
  - validation at plan time: the `@SerdeDefault` declarations of every field of every section
    walked are validated (conflicts) when the layer plans them, before any conversion, where the
    default engine validates a field when it converts it; with two invalid fields, the first error
    can therefore name another field than the one of the default engine.
- M3. **Assertions**: `@SerdeAssert` of the field and `@SerdeConfig.asserts`, current phase or `BOTH`,
  on the effective value (after default value). Failure → `SerdeAssertException`, raised
  directly at any depth, whose message is that of the default engine
  (``Field `...` has an invalid value: ...``) and whose `getConfigPath()` is the path of the entry. The
  default engine, for its part, wraps the assertion of a field of a nested section in a
  `SerdeException` (research R13); only an assertion of a top-level field surfaces on its side
  as `SerdeAssertException`. On read, the assertions are evaluated in post-order, like the
  default engine: the fields of a nested section (and of the sections in its lists, arrays and map
  values) are asserted before the field that holds it, so that when both fail, the first error is
  the one of the nested field (rule M7).
- M4. **Order**: on write, a default value is written in place of the value of the field
  (M2), therefore at the same position; an assertion that fails is raised before any conversion.
- M5. **Records**: on write, like a class (M1 to M3). On read, nothing is applied,
  like the default engine (gap E3): `omits` always returns `false` under a record.
- M6. **Walk**: sections (`TypeKeys.Section`), and their occurrences in lists, arrays and
  dictionary values, at any depth; on write according to the class of each value, on
  read according to the declared type and the shape of the raw values. A `Value` or
  `EnumConstants` value stops the descent. The walk is recursive and refuses a value that is not
  a scalar more than 512 keys and list indexes below the root (its path is longer than 512): the
  root is at depth 0, so the 513th section of a chain below the root is refused, and so is a
  section below the key of a field and 512 nested lists. The `SerdeException` says "value" on
  write and "configuration" on read, and gives the first 64 elements of the path, in the message
  and in `getConfigPath()`. The content of an `Optional`, of an `AtomicReference` or of a property
  without field is not followed. The bound assumes a thread stack of at least 512 KiB. On read, the sections of a list of the configuration
  are paired with the elements of the result by their index, which only a `List` or an array
  keeps: when sections with metadata (a default value that applies, an assertion, or such a
  section below them) are read into another collection (a `Set`, even a `LinkedHashSet`, which
  drops a duplicate, or a `TreeSet`, which sorts), `complete` raises a `SerdeException` at the
  path of the collection rather than apply the metadata to the wrong element. A collection whose
  sections carry no metadata is not concerned.
- M7. **Equivalence**: for the same object or the same configuration, an engine that follows § 4 produces
  the same comments and the same default values under the same conditions as the default
  engine; for an assertion that fails, both raise an exception whose cause chain
  contains a `SerdeAssertException`, and the first of each chain has the same message (SC-005).
  The path is compared only for the tested engine, the default engine not giving one (P1).
- M8. **Alternate names**: on read, the raw value of an entry is that of its key, otherwise
  that of the first alternate name present; `omits` applies to the key actually present.
- M9. **Errors of the walk**: a refusal of `describe` for an annotation of the default engine
  (FR-019, K5) is surfaced as a new `SerdeException`, same message, the original error as cause,
  whose path is that of the section followed by the relative path of the original error
  (SC-003). An engine may give the layer a describer that answers the other refusals of its own
  describer (a class it cannot describe key by key) in its own way, under one condition: no
  annotation of the fork is skipped in silence. The Gson engine answers the section of the fields
  Gson binds (G7): a bound field that carries an annotation of the default engine Gson does not
  apply is refused with its equivalent (FR-019), one that carries a metadata annotation
  (`@SerdeComment`, `@SerdeDefault`, `@SerdeAssert`, `@SerdeConfig`) is refused with a
  `SerdeException` that gives the reason of the describer, at the key of the field; the other
  fields are walked like those of any section (their values by their class on write, their declared
  type on read), so the sections below get their metadata, and a refusal below carries its real
  path, list indexes included. The conversion raises the error of the engine, if any.

## 6. Verification

- `SerdeMetadataTest` (core): a naive test engine (public fields, no annotation read)
  combined with the layer, compared with the default engine on the metadata model: M1 to M5, M8.
- Shared metadata equivalence suite (`test-serde`), extended by Gson and Jackson (SC-005).
