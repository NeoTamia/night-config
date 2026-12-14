# Data model: replaceable conversion engine and synchronization

**Spec**: [spec.md](spec.md) · **Contracts**: [contracts/](contracts/)

This feature stores no data. The entities are API types and one versioned document.

## 1. Write contract: `ConfigSerializer`

| Element | Description |
|---|---|
| Role | Converts a Java object into a configuration value (scalar, `List` or `Config`) |
| Operations | `serialize(value, configSupplier)`; `serializeFields(source, destination)`; by default: `serializeFields(source, configSupplier)` |
| Implementations | `ObjectSerializer` (default); external engines (spec 003-serde-engines: Gson, Jackson) |
| Invariants | output made only of configuration types (S1); errors as `SerdeException` (S2) |

## 2. Read contract: `ConfigDeserializer`

| Element | Description |
|---|---|
| Role | Converts a configuration value into a Java object |
| Operations | `deserialize(configValue, Type)` → new object; `deserializeFields(source, destination)` → existing object; by default: `deserializeFields(source, supplier)` → new object, `deserializeToRecord(source, recordClass)` → record |
| Implementations | `ObjectDeserializer` (default); external engines |
| Invariants | input never `null` (D2); result assignable to the requested type (D3); errors as `SerdeException` / `SerdeAssertException` (D1) |

## 3. Conversion context: `SerdeContext`

| Field | Type | Rule |
|---|---|---|
| `serializer` | `ConfigSerializer` | not null |
| `deserializer` | `ConfigDeserializer` | not null |

- It is attached to a configuration by `Config.setSerdeContext` (existing) and read by
  `getSerdeContext`.
- "Default engine" means `serializer instanceof ObjectSerializer` (and likewise for reading). The
  operations specific to the default engine (`getSerializer`, `getDeserializer`, `registerTypeAdapter`)
  only exist in that case; otherwise they throw `IllegalStateException`.
- Immutable as to the choice of engine: no setter. To change engine, a new context is created.

## 4. Conversion errors

| Type | Parent | External creation |
|---|---|---|
| `SerdeException` | `RuntimeException` | `new SerdeException(message)` and `new SerdeException(message, cause)` |
| `SerdeAssertException` (final) | `SerdeException` | `new SerdeAssertException(message)` and `new SerdeAssertException(message, cause)` |

## 5. YAML tag policy: `UnknownTagPolicy`

| Value | Effect |
|---|---|
| `REJECT` (default) | unknown tag → `ParsingException` (tag and position) |
| `KEEP_RAW` | tag ignored; scalar → `String`, sequence → `List`, table → `Config` |

It is carried by `YamlFormat` (immutable) and applied in the same way by both `YamlParser` paths.

## 6. Accepted TOML version: `TomlVersion` (ported from upstream)

| Value | Effect |
|---|---|
| `v1_0` (default) | TOML 1.0 grammar, current behavior |
| `v1_1` | adds the TOML 1.1 novelties ported from upstream |

It is carried by `TomlParser` (`getTomlVersion` / `setTomlVersion`).

## 7. Sync registry (`UPSTREAM-SYNC.md`)

| Element | Fields | Rules |
|---|---|---|
| Header | upstream (URL, branch), fork base (full SHA, date) | a single base |
| Entry | upstream SHA (≥ 7 chars), date, subject, batch, status, detail | one entry per upstream commit outside merges after the base; unique SHA; the detail cites no fork SHA, which a squash merge rewrites |

Lifecycle of an entry:

```text
(absent) ──check.sh──▶ reported in the upstream-sync issue
    │ manual addition to the registry
    ▼
à reprendre ──port.sh + review──▶ reprise (proof: Upstream-Commit trailer, or PR)
    │
    └──justified decision──▶ écartée (detail: reason [+ test])
```

`reprise` and `écartée` are final states. Reverting a decision is done by modifying the line, with an
explanation in the PR.

## 8. Tracking notification (GitHub issue)

| Element | Value |
|---|---|
| Key | label `upstream-sync`, open state; at most one issue |
| Content | complete list of the upstream commits missing from the registry, rewritten on every run |
| Closing | automatic, on the first run where `check.sh` returns 0 |
