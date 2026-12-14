# Contract: safe YAML reading, unknown tags and limits

**Module**: `yaml` · **Package**: `re.neotamia.nightconfig.yaml`
**Requirements**: FR-010 to FR-012, SC-003 · **Decisions**: [research.md](../research.md) R7

## 1. Public API added

```java
/** What the YAML parser does with a tag that is not a standard YAML tag. */
public enum UnknownTagPolicy {
    /** Fail with a ParsingException naming the tag and its position. Default. */
    REJECT,
    /** Ignore the tag and keep the data as a plain value: String for a scalar,
     *  List for a sequence, Config for a mapping. */
    KEEP_RAW
}
```

`YamlFormat`:

```java
// new
public static YamlFormat configuredInstance(LoadSettings loadSettings, DumpSettings dumpSettings,
                                            UnknownTagPolicy unknownTagPolicy);
public UnknownTagPolicy getUnknownTagPolicy();
```

The existing factories (`defaultInstance()`, `configuredInstance(LoadSettings, DumpSettings)`,
`configuredInstance(LoadSettings)`) and the `YamlParser(LoadSettings)` constructor remain and use
`REJECT`.

"Standard tag": the tags of the YAML 1.2 core schema recognized by SnakeYAML Engine (`!!str`, `!!int`,
`!!float`, `!!bool`, `!!null`, `!!seq`, `!!map`), plus the implicit tags (no tag written). Any other tag
(`!foo`, `!!java.io.File`, `!<tag:…>`, but also `!!binary`, `!!set`, `!!timestamp`, `!!omap`) is
unknown, even when SnakeYAML Engine knows how to build it.

The comparison is done on the tag value: the engine only returns its shared instances for implicit
tags, a written tag (`!!str`) is a new instance.

A tag constructor registered by the caller in `LoadSettings` (`setTagConstructors`) is ignored: its tag
is not standard, so it is rejected (`REJECT`) or read as raw data (`KEEP_RAW`). This rule follows from
the definition above, it is not a new decision.

## 2. Required behavior, identical on both paths

The two read paths are: destination `CommentedConfig`, which goes through `Compose` and keeps the
comments; and destination `Config`, which goes through the same `Compose` then builds the tree with
`StandardConstructor`, after the same checks.

| Input | `REJECT` (default) | `KEEP_RAW` |
|---|---|---|
| Scalar with unknown tag (`a: !foo bar`) | `ParsingException` | `a = "bar"` (String) |
| Sequence with unknown tag (`a: !foo [1, 2]`) | `ParsingException` | `a = [1, 2]` (List) |
| Table with unknown tag (`a: !foo {b: 1}`) | `ParsingException` | `a` = sub-configuration `{b = 1}` |
| Java class tag (`a: !!java.io.File /tmp/x`) | `ParsingException` | `a = "/tmp/x"`; no instance of `File` |
| Tag known to the engine but not standard (`a: !!binary "aGk="`, `a: !!set {b: null}`, `a: !!java.util.UUID '…'`) | `ParsingException` | raw data: `"aGk="`, `{b = null}`, the string of the UUID |
| Tag constructor registered by the caller (`a: !thing x`) | `ParsingException` | `a = "x"`; the constructor is not called |
| Standard tag written (`a: !!str 123`, `a: !!int '7'`) | `a = "123"`, `a = 7` | same |
| Standard tag on a node of the wrong kind (`m: !!str {b: 1}`, `m: !!int [1]`, `m: !!map x`, `m: !!seq {b: 1}`) | `ParsingException` | `ParsingException` |
| Duplicate key (`a: 1` then `a: 2`) | `ParsingException` | `ParsingException` |
| Non-scalar key (`{x: 1}: 2`) | `ParsingException` | `ParsingException` |
| Recursive key (`&k [*k]: 1`, limit `setAllowRecursiveKeys(false)`) | `ParsingException` | `ParsingException` |
| Self-referencing structure (`a: &r [*r]`) | `ParsingException` | `ParsingException` |
| More than 50 collection aliases (alias bomb) | `ParsingException` | `ParsingException` |

Rules:
- Y1. No value stored in a configuration is an object of SnakeYAML Engine (`Node`, `ScalarNode`...).
- Y2. No class is instantiated from a tag, whatever the policy. The policy is applied on the node tree,
  before any construction: an unknown tag never reaches a constructor, even the one the caller
  registered.
- Y3. The message of the `ParsingException` (or of its direct cause) names the tag, with the line and
  the column when SnakeYAML Engine provides them.
- Y4. No `Error` (including `StackOverflowError`) escapes the parser for an input of the table above.
- Y5. The `LoadSettings` settings provided by the caller (number of aliases, duplicate keys) apply to
  both paths: both compose the document, so the composer applies the alias and recursive key limits,
  and the fork itself rejects a non-scalar key, a check that SnakeYAML Engine usually does in its
  constructor.

## 3. Required tests

A test class parameterized on both paths covers each row of the table, for both policies, and each tag
that the engine knows how to build without being standard (`!!binary`, `!!set`, `!!timestamp`,
`!!java.util.UUID`). These are "malicious" YAML test files. For each, the test checks that no class is
loaded or instantiated, by means of a sentinel class whose constructor and static initializer increment
a counter (SC-003: 0 instantiation). The test also registers a constructor for the tag of the sentinel
class in the `LoadSettings` of the caller: the counter proves that this constructor is never called.
These tests are the proof that classifies `9c3631b` as "declined" in the registry.

## 4. What does not change

YAML writing, the comments and the conversion of the standard scalars (`convertScalarValue` for
`!!bool`, `!!int`, `!!float`, `!!str`, `!!null`) stay unchanged; the conversion is now done on the tag
value, including when it is written explicitly.

One exception: quoted `'null'` and `"null"` give the string `"null"` on both paths, whereas `dev` read
it as `null` on the path with comments and lost the value on the round trip, since `YamlWriter` writes
the string `"null"` as `'null'`. A written `!!null` tag stays `null`.
