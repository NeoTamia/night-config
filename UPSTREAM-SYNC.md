# Synchronization with the upstream night-config

- Origin: https://github.com/TheElectronWill/night-config (branch `master`)
- Fork base: `a3f403b26eb8cfd8a87ab4d49418798b6e8efe3b` (2025-08-08, upstream tag `v3.8.3`)
- Porting procedure: see "Porting a change" below.
- Check: `scripts/upstream/check.sh --ref upstream/master` (exit code 0 when this registry covers
  every upstream change published after the base).
- A `ported` row is proven by the `Upstream-Commit: <upstream sha>` trailer of the fork history, and
  not by a fork SHA nor by a pull request number: a squash merge rewrites those SHAs, whereas the
  trailer stays in the body of the merged commit.
- Merge commits are not listed: their content is that of the commits they merge.

| SHA | Date | Upstream subject | Batch | Status | Detail |
|---|---|---|---|---|---|
| `71da4cc` | 2026-03-22 | toml: fix serialization of literal multiline strings | TOML 1.1 | ported | `buildSrc` version hunk removed (the version comes from release-please) |
| `8e767c2` | 2026-03-22 | Implement TOML v1.1 | TOML 1.1 | ported | `StringParser` and `TableParser` conflicts, fork code kept and `getTomlVersion()` branches added; `v1_0` default kept |
| `d47ee2a` | 2026-03-22 | toml: update the test suite and fix bugs for TOML v1.1 | TOML 1.1 | ported | `toml-test` submodule pointer updated |
| `4279e15` | 2026-03-22 | Bump version | — | declined | the fork version is managed by release-please; porting it would overwrite the computed version |
| `77d6684` | 2026-05-02 | Check SerdeKey annotation when deserializing records | records | ported | component key resolved by `ctx.configKey` (`@SerdeKey` then naming strategy), not by the upstream private method |
| `311c857` | 2026-05-02 | Deserialize config objects when deserializing records | records | ported | `deserializeToRecord(value, cls, ctx)` and `ctx.deserializeValue(value, typeConstraint)` |
| `bd97c85` | 2026-05-02 | Fix helpful error message | records | ported | the keys are resolved before the values are read, so that every missing component is listed |
| `6c02403` | 2026-06-06 | update the readme | docs | ported | TOML line of the README adapted (`v1.0 and v1.1`), YAML stays `v1.2` |
| `9e61e56` | 2026-06-06 | upgrade foojay gradle plugin to fix IBM_SEMERU error | build | ported | applies cleanly (same Gradle 8.8 as upstream) |
| `9d2c956` | 2026-06-06 | fix some javadoc issues | docs | ported | `toml/` hunks ported, `YamlFormat` hunk not applicable (file rewritten for SnakeYAML Engine) |
| `9c3631b` | 2026-07-14 | yaml: Use a safe constructor by default | YAML | declined | targets SnakeYAML 1.x; the fork uses SnakeYAML Engine v2. Proof that the fork is not concerned: `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlSafetyTest.java`, which covers both read paths, unknown tags, duplicate, non-scalar and recursive keys, self-referencing structures and the alias bomb |
| `7d4b04f` | 2026-11-20 | Fix parsing hex integers ending in E/e | TOML 1.1 | ported | added by clarification Q2, applies cleanly |

The merges `afff983`, `d91d791`, `8f47687` and `a971a95` are not listed (format rule).

## Porting a change

1. Fetch upstream: `git fetch upstream --no-tags`.
2. Port the commit, with its conventional type:
   `scripts/upstream/port.sh --type 'fix(toml)' <sha>`. The script adapts the packages and the
   paths (`scripts/upstream/rewrite.sed`), rewrites the subject as `<type>: <upstream subject>` and
   adds the `Upstream-Commit: <full sha>` trailer.
3. On a conflict, the script stops (exit code 1) and lists the files. Resolve them by keeping the
   code of the fork and adding the upstream behaviour to it, then `git add` and
   `git am --continue`.
4. Prove the test fails first: put the file concerned back in its state before the port
   (`git checkout HEAD~1 -- <file>`), run the test concerned and check that it fails, then restore it
   (`git checkout HEAD -- <file>`). Record the command in the pull request.
5. Update the registry line: status `ported`, and in the Detail column the port note (conflicts
   resolved, hunks declined). Do not put a fork SHA there: `check.sh` proves the status by the
   `Upstream-Commit: <upstream sha>` trailer left by `port.sh`.
6. Check the registry: `scripts/upstream/check.sh --ref upstream/master; echo $?` must print `0`. A
   squash merge rewrites the fork SHAs but keeps the body of the merged commit: keep the
   `Upstream-Commit:` lines in the pull request body (`BEGIN_COMMIT_OVERRIDE` of release-please, task
   T034). If the merge lost the trailer, it is restored without touching the code:
   `git commit --allow-empty --trailer "Upstream-Commit: <upstream sha>"`; with a git that does not
   support `--trailer`, an empty commit whose message ends with the trailer, alone in its paragraph:
   `git commit --allow-empty -m "Port of <upstream sha>" -m "Upstream-Commit: <sha>"`. A pull request
   number in the Detail column proves nothing: only the trace in the history counts.

A declined change is justified in the Detail column, and cites the test that proves that the fork is
not concerned when that is verifiable (constitution II).
