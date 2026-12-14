# Implementation Plan: Replaceable conversion engine and synchronization with upstream night-config

**Branch**: `spec/001-serde-seam-upstream-sync` (from `dev`) | **Date**: 2026-12-01 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/001-serde-seam-upstream-sync/spec.md` (clarified, session 2026-12-01)

## Summary

We add to the fork two public contracts, `ConfigSerializer` and `ConfigDeserializer`, implemented by
`ObjectSerializer` and `ObjectDeserializer`. `SerdeContext` accepts them, and typed access
(`getTyped` / `setTyped`, plus new variants that take a `java.lang.reflect.Type`) goes through them.
NTConfig 003 can thus plug Gson then Jackson. The error types become creatable from the outside.

In parallel:
- YAML loading is made identical and safe on its two paths: unknown tags rejected by default, optional
  tolerant mode, duplicate keys and recursive structures rejected;
- the records and TOML 1.1 batches and the hexadecimal integer fix are ported from upstream, with a
  script that adapts package names;
- upstream tracking goes through a registry `UPSTREAM-SYNC.md` and a weekly workflow that keeps a
  single issue up to date;
- japicmp is repaired (it was not working) and becomes blocking on every PR, against the latest
  published release.

## Technical Context

**Language/Version**: Java 21 (`multiRelease { targetVersions(21) }`, one source set per module). Build: Gradle 8.8 (wrapper), which must run under JDK 21.

**Primary Dependencies**: SnakeYAML Engine 2.10 (`yaml`), JetBrains Annotations 26.0.2 (`compileOnly`). Build: `me.champeau.gradle.japicmp` plugin 0.4.2, `me.champeau.mrjar` 0.1.1. Tools: Bash, git, `gh` (workflow). No new runtime dependency.

**Storage**: N/A. Only the `UPSTREAM-SYNC.md` registry is versioned in the repository.

**Testing**: JUnit Jupiter 5.10.2 (JUnit Platform), `./gradlew test-everything`; `toml-test` suite (submodule) in `test-multiple`; japicmp (`./gradlew japicmp`).

**Build prerequisites**: the `toml-test` submodule is fetched over HTTPS
(`https://github.com/toml-lang/toml-test.git`, PR #19, branch `fix/toml-test-https`, to be merged into
`dev` before implementation). Without it, `StandardTomlTests` fails
(`NoSuchFileException …/files-toml-1.0.0`): it was the only error of `./gradlew test-everything` on the
spec branch, then based on `dev` at commit `ab68f27`.

**Target Platform**: JVM library (Java 21+), published on `https://repo.neotamia.re/snapshots` (`snapshots` repository, which also contains the releases). GitHub Actions CI (reusable workflows `NeoTamia/actions`).

**Project Type**: multi-module Gradle library (`core`, `json`, `toml`, `yaml`, `hocon`, `test-shared`, `test-multiple`).

**Performance Goals**: no new objective. The default path of `getTyped` / `setTyped` only gains one interface call. A YAML alias bomb fails before expansion (limit of 50 aliases, already in place).

**Constraints**: no binary or source API break (japicmp, exclusions unchanged). Minimal divergence from upstream (constitution I): the new types go into new files. Safe YAML reading proven by tests on both paths (constitution IV). Tests first (constitution V).

**Scale/Scope**: 12 upstream commits outside merges to list, 10 of them ported and 2 dropped. About 4 upstream files modified for the extension point (`ObjectSerializer`, `ObjectDeserializer`, `SerdeException`, `SerdeAssertException`). 3 fork files modified for the extension point (`SerdeContext`, typed access block of `UnmodifiableConfig`) and for YAML (`YamlParser`, `YamlFormat`). The rest is in new files.

No "NEEDS CLARIFICATION" remains: the five open questions were settled in clarification, and the
technical unknowns are lifted in [research.md](research.md).

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Verification | Before Phase 0 | After Phase 1 |
|---|---|---|---|
| I. Minimal divergence | The contracts, `UnknownTagPolicy`, the tolerant YAML constructor, the scripts, the registry and the workflow are in new files. Upstream files modified: `implements` and one method in `ObjectSerializer` / `ObjectDeserializer`, constructor visibility in `SerdeException` / `SerdeAssertException`; each modification is justified in [research.md](research.md) (R1, R2, R5). `YamlFormat` / `YamlParser` are already rewritten by the fork (SnakeYAML Engine). | ✅ | ✅ |
| II. Registry kept up to date | `UPSTREAM-SYNC.md`: base and 12 commits with status; `9c3631b` dropped with a proof test; ports with `port.sh` (package adaptation); weekly check. | ✅ | ✅ (format: [contract](contracts/upstream-sync-registry.md)) |
| III. API compatibility | Additions only: interfaces, constructor, methods, default methods, visibility widening. japicmp repaired and blocking in CI; no break on `dev` against 3.10.5 (verified). The contracts expose no internal mechanism (FR-006, contract § 7). | ✅ | ✅ |
| IV. Safe reading | Test matrix (tags, aliases, duplicate or recursive keys, self-referencing structure) on both paths. Three defects of the commented path and one `StackOverflowError` on both paths were found; they will be fixed after tests that fail first. | ✅ | ✅ ([YAML contract](contracts/yaml-unknown-tags.md)) |
| V. Tests first | Each batch starts with its tests: engine contract, YAML matrix, upstream tests (records, TOML) ported before the code; regression test for the three YAML defects. The tests ported from upstream are kept. | ✅ | ✅ |
| Technical constraints | Java 21 unchanged; style of the existing code (tabs in the upstream files); JetBrains annotations and Javadoc on every added API; no new runtime dependency. | ✅ | ✅ |
| Flow | Branch from `dev`, conventional commits (the port script forces a conventional type), spec in `specs/`. | ✅ | ✅ |

No deviation: "Complexity Tracking" is empty.

## Project Structure

### Documentation (this feature)

```text
specs/001-serde-seam-upstream-sync/
├── spec.md
├── plan.md                         # this file
├── research.md                     # Phase 0: decisions R1 to R10
├── data-model.md                   # Phase 1: entities (contracts, context, policies, registry)
├── quickstart.md                   # Phase 1: end-to-end validation
├── contracts/
│   ├── serde-engine-api.md         # write and read contracts, SerdeContext, typed access, errors
│   ├── yaml-unknown-tags.md        # UnknownTagPolicy, behavior matrix of both paths
│   └── upstream-sync-registry.md   # registry format, port.sh, check.sh, workflow
├── checklists/requirements.md
└── tasks.md                        # Phase 2 (/speckit-tasks, not created yet)
```

### Source Code (repository root)

```text
build.gradle.kts                                   # japicmp: published reference, separate archives and classpaths
CONTRIBUTING.md                                    # new japicmp procedure, link to UPSTREAM-SYNC.md
UPSTREAM-SYNC.md                                   # NEW: registry
japicmp-previous-version/                          # REMOVED (replaced by the Gradle configuration)
settings.gradle.kts                                # foojay 1.0.0 (port 9e61e56)
README.md                                          # TOML line (port 6c02403)
scripts/upstream/
├── port.sh                                        # NEW: porting an upstream commit
├── check.sh                                       # NEW: registry against upstream
├── sync-issue.sh                                  # NEW: creating / updating / closing the issue (gh replaceable)
├── rewrite.sed                                    # NEW: package and path adaptation rules
└── test/                                          # NEW: run.sh, *_test.sh, fixtures/
.github/workflows/
├── test.yml                                       # test-command: ./gradlew test japicmp
└── upstream-sync.yml                              # NEW: weekly check, single issue

core/src/main/java/re/neotamia/nightconfig/core/
├── UnmodifiableConfig.java                        # fork block: getTyped/getTypedOrElse(…, Type)
└── serde/
    ├── ConfigSerializer.java                      # NEW: write contract
    ├── ConfigDeserializer.java                    # NEW: read contract
    ├── SerdeContext.java                          # fork: accepts the contracts
    ├── ObjectSerializer.java                      # upstream: implements ConfigSerializer
    ├── ObjectDeserializer.java                    # upstream: implements ConfigDeserializer + deserialize(Object, Type)
    ├── SerdeException.java                        # upstream: public constructors
    ├── SerdeAssertException.java                  # upstream: public constructors
    └── ConfigToPojoDeserializer.java              # upstream: port 77d6684, 311c857, bd97c85
core/src/test/java/re/neotamia/nightconfig/core/serde/
├── external/SerdeEngineContractTest.java          # NEW: minimal test engine, outside the serde package (US1)
├── DefaultEngineContractTest.java                 # NEW: default engine against the contracts
├── SerdeRecordKeyTest.java                        # NEW: record component keys (fork)
└── SerdeWithRecordTest.java                       # upstream tests ported

yaml/src/main/java/re/neotamia/nightconfig/yaml/
├── UnknownTagPolicy.java                          # NEW
├── KeepRawTagConstructor.java                     # NEW: SnakeYAML Engine constructor of the KEEP_RAW mode
├── YamlFormat.java                                # factory + policy accessor
└── YamlParser.java                                # Compose path checks, recursion; path without comments: Compose + construction
yaml/src/test/java/re/neotamia/nightconfig/yaml/
├── YamlSafetyTest.java                            # NEW: matrix of both paths
├── SafetySentinel.java                            # NEW: sentinel class (never referenced directly)
└── SafetyCounters.java                            # NEW: load and instantiation counters

toml/src/main/java/re/neotamia/nightconfig/toml/   # ports 71da4cc, 8e767c2, d47ee2a, 7d4b04f, 9d2c956
├── TomlVersion.java                               # NEW (ported from upstream)
└── StringParser, TableParser, TemporalParser, TomlParser, ValueParser, StringWriter, TomlFormat, TomlWriter
toml/src/test/java/…/TomlParserTest.java, TomlWriterTest.java (ported), TomlRoundTripTest.java, TomlVersionDefaultTest.java (NEW)
toml/src/test/resources/roundtrip-v1.0.toml, roundtrip-v1.0.expected.toml (NEW)
test-multiple/src/test/java/StandardTomlTests.java # port d47ee2a
test-multiple/src/test/resources/toml-test         # submodule: pointer of d47ee2a
```

**Structure Decision**: the existing multi-module structure is kept. The new types go into the package
of their module (`core.serde`, `yaml`) and into new files. The synchronization tooling is at the root
(`UPSTREAM-SYNC.md`, `scripts/upstream/`, `.github/workflows/`).

## Implementation order (indicative for `/speckit-tasks`)

1. **japicmp first** (R6): it protects all the rest. It must be green on `dev` before any API
   modification.
2. **US1, extension point** (P1): red contract test → interfaces → `implements` → `SerdeContext` →
   `Type` typed access → public error constructors → japicmp green.
3. **US2, YAML** (P1): red test matrix → `UnknownTagPolicy` → `Compose` path → tolerant constructor →
   recursion.
4. **US5, sync tooling** (P3, moved forward because US3 and US4 depend on it): `rewrite.sed`,
   `port.sh`, `check.sh`, initial registry (all "à reprendre", except the two "écartée").
5. **US4, TOML** (P2) with `port.sh`: `71da4cc` → `8e767c2` → `d47ee2a` → `7d4b04f`, then `9d2c956`
   (`toml/` hunks) and `6c02403`.
6. **US3, records** (P2) with `port.sh`: `77d6684` → `311c857` → `bd97c85`.
7. `9e61e56`, then final registry (`check.sh` → 0), then the `upstream-sync.yml` workflow.

US1 and US2 are independent and can move forward in parallel. US3 and US4 depend on `port.sh`, not on
each other.

## Decisions taken (2026-12-03)

- **Records and naming strategy**: accepted. Reading a record resolves the key of a component by
  `@SerdeKey`, then by the naming strategy, like writing (FR-024). The change is announced in the
  changelog by a dedicated `fix(core)` commit (US3 task). It will be published with the next version,
  which will also bring spec 002.
- **Periodic check**: no early merge of `dev` into `main`. The `upstream-sync.yml` workflow will arrive
  on `main` with the next release (`gitflow-release` job of `release-please.yml`) and will run from
  there. SC-006 is measured from that release.
- **`toml-test` submodule over HTTPS**: PR #19 (`fix/toml-test-https`, to `dev`). The tasks assume it is
  merged.

## Open questions

- **Releases repository**: the releases are published in the `snapshots` Maven repository. The japicmp
  reference follows this fact. If the releases ever move to a `releases` repository, the URL in
  `build.gradle.kts` will have to change.
- **Default TOML version**: `v1_0` as upstream. If NTConfig wants TOML 1.1 by default, it enables it on
  its parser, or a separate decision changes the fork default (divergence).
- **Proposing the contracts upstream**: out of scope; the constitution recommends it for later.
- **Local build environment**: the machine default JDK (27) does not run Gradle 8.8. Updating Gradle is
  another decision; meanwhile, `JAVA_HOME` points to a JDK 21.

## Complexity Tracking

No deviation from the constitution.
