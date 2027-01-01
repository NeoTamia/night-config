# Contract: sync registry, port script and periodic check

**Requirements**: FR-030 to FR-032, SC-005, SC-006 · **Decisions**: [research.md](../research.md) R8 and R9

## 1. Registry `UPSTREAM-SYNC.md` (repository root)

### Format

````markdown
# Synchronization with the upstream night-config

- Origin: https://github.com/TheElectronWill/night-config (branch `master`)
- Fork base: `a3f403b26eb8cfd8a87ab4d49418798b6e8efe3b` (2025-08-08, upstream tag `v3.8.3`)
- Porting procedure: see "Porting a change" below.
- Merge commits are not listed: their content is that of the commits they merge.

| SHA | Date | Upstream subject | Batch | Status | Detail |
|---|---|---|---|---|---|
| `71da4cc` | 2026-03-22 | toml: fix serialization of literal multiline strings | TOML 1.1 | ported | `buildSrc` version hunk removed (the `Upstream-Commit` trailer proves the port) |
| … | | | | | |

## Porting a change
(procedure, see § 2)
````

### Rules read by `check.sh`

- R1. The base line contains `` Fork base: `<sha>` ``; the SHA has at least 7 characters.
- R2. A commit line is a table line whose first cell is a SHA between backticks:
  `` ^\| `[0-9a-f]{7,40}` \| ``. It matches the upstream commit whose SHA starts with this value.
- R3. Status (5th cell): `ported`, `pending` or `declined`.
- R4. For `ported`, the fork history contains an `Upstream-Commit: <upstream sha>` trailer whose value
  starts with the SHA of the line (this is the trailer written by `port.sh`). Nothing else proves a
  port, not even a PR number in the Detail column. The Detail column cites no fork SHA (see the rule of
  § 2).
- R5. For `declined`, the Detail column contains a non-empty reason. When it is verifiable, it also cites
  the test that proves the fork is not concerned (constitution II).
- R6. For `pending`, the Detail column can contain a conflict note.
- R7. Each SHA appears only once.

### Planned initial content (12 commits outside merges, `a3f403b..upstream/master` as of 2026-12-01)

| SHA | Date | Subject | Batch | Status targeted at the end of the spec | Planned detail |
|---|---|---|---|---|---|
| `71da4cc` | 2026-03-22 | toml: fix serialization of literal multiline strings | TOML 1.1 | ported | version hunk of `buildSrc` removed |
| `8e767c2` | 2026-03-22 | Implement TOML v1.1 | TOML 1.1 | ported | `StringParser`, `TableParser` conflicts; `v1_0` default kept |
| `d47ee2a` | 2026-03-22 | toml: update the test suite and fix bugs for TOML v1.1 | TOML 1.1 | ported | `toml-test` submodule pointer updated |
| `4279e15` | 2026-03-22 | Bump version | none | declined | fork version managed by release-please |
| `77d6684` | 2026-05-02 | Check SerdeKey annotation when deserializing records | records | ported | component key resolved by `configKey` (`@SerdeKey` then naming strategy) |
| `311c857` | 2026-05-02 | Deserialize config objects when deserializing records | records | ported | |
| `bd97c85` | 2026-05-02 | Fix helpful error message | records | ported | |
| `6c02403` | 2026-06-06 | update the readme | docs | ported | TOML line of the README adapted by hand |
| `9e61e56` | 2026-06-06 | upgrade foojay gradle plugin to fix IBM_SEMERU error | build | ported | applies cleanly (same Gradle 8.8 as upstream) |
| `9d2c956` | 2026-06-06 | fix some javadoc issues | docs | ported | `toml/` hunks; `YamlFormat` hunk not applicable (file rewritten for SnakeYAML Engine) |
| `9c3631b` | 2026-07-14 | yaml: Use a safe constructor by default | YAML | declined | targets SnakeYAML 1.x; the fork uses SnakeYAML Engine v2; proof: YAML test of both paths (contract `yaml-unknown-tags.md`) |
| `7d4b04f` | 2026-11-20 | Fix parsing hex integers ending in E/e | TOML 1.1 | ported | added by clarification Q2 |

The merges `afff983`, `d91d791`, `8f47687` and `a971a95` are not listed (format rule).

## 2. Port script `scripts/upstream/port.sh`

```text
Usage: scripts/upstream/port.sh --type <type(scope)> <sha>...

  --type    conventional commit prefix of the ported commit, e.g. 'fix(toml)', 'feat(toml)'
  <sha>     upstream commits, in chronological order

Requires a clean worktree and every <sha> present locally (run: git fetch upstream).
Exit codes: 0 all applied, 1 conflict (git am stopped), 2 usage error, unknown or already ported sha.
```

For each SHA, in order:
1. Refusal (code 2, message `already ported`) if the SHA already appears in an `Upstream-Commit:` trailer of the `HEAD` history (idempotence), or if it is absent locally.
2. `git format-patch -1 --full-index --stdout <sha>`. `--full-index` gives full blob identifiers, so that
   the reconstruction of the merge point never works on an ambiguous short identifier.
3. Rewriting: `com/electronwill/nightconfig` → `re/neotamia/nightconfig`;
   `com.electronwill.nightconfig` → `re.neotamia.nightconfig`; `com/electronwill/sharedtests` →
   `re/neotamia/sharedtests` and `com.electronwill.sharedtests` → `re.neotamia.sharedtests` (the
   `test-shared` module); `src/main/java17/` → `src/main/java/`;
   `src/test/java11/` and `src/test/java17/` → `src/test/java/`. After rewriting, the script refuses
   (code 2, nothing is applied) a commit that these rules would make land on one and the same
   destination (the two variants of a file, for example): `git am` would apply two diffs on one path.
4. Subject: `<type>: <upstream subject>`. If the upstream subject already starts with `<scope>: `, this
   scope is removed (`toml: fix` ported as `fix(toml)` gives `fix(toml): fix`, not
   `fix(toml): toml: fix`). `git format-patch` folds a long subject onto continuation lines: they are
   removed, otherwise the end of the subject appears twice. Trailer: `Upstream-Commit: <full sha>`.
5. `git am -3`. On conflict: stop (code 1). The script shows the files in conflict and what to do next
   (resolve, `git add`, `git am --continue`, then update the registry). The file in conflict keeps real
   conflict markers and no commit is created.
6. Once all the SHAs are applied, the script reminds to set their line to `ported` in the registry; it
   is the `Upstream-Commit` trailer that proves it, not a fork SHA.

The Detail column does **not** cite a fork SHA: a squash merge (T034) rewrites all the SHAs of the
branch, whereas it keeps the body of the merged commit, trailers included. `check.sh` therefore checks
the `ported` status through these trailers (R4), and a squashed PR must keep the `Upstream-Commit:`
lines in its body (between `BEGIN_COMMIT_OVERRIDE` and `END_COMMIT_OVERRIDE`).

The rewriting rules live in a single file, `scripts/upstream/rewrite.sed`, shared and tested on a sample
patch.

## 3. Check script `scripts/upstream/check.sh`

```text
Usage: scripts/upstream/check.sh [--registry UPSTREAM-SYNC.md] [--ref upstream/master] [--format text|issue]

Exit codes: 0 registry valid and complete
            1 registry valid, upstream commits missing from it
            2 registry invalid (format rules R1-R7)
```

- Lists `git rev-list --no-merges --reverse <base>..<ref>`.
- Reads the `Upstream-Commit:` trailers of `git log --format=%B` to check R4.
- A commit is listed if a registry line has a SHA that is a prefix of it.
- `--format issue` writes to standard output the Markdown body of the issue: base, number of missing
  commits, and a table SHA / date / author / subject / link to the upstream commit.

## 4. Workflow `.github/workflows/upstream-sync.yml`

| Element | Value |
|---|---|
| Triggers | `schedule: cron '0 6 * * 1'` (Monday 06:00 UTC); `workflow_dispatch` |
| Permissions | `contents: read`, `issues: write` |
| Checkout | `actions/checkout` with `ref: dev` and `fetch-depth: 0`: the file lives on the default branch, but the ports and their trailers are on `dev` |
| Concurrency | group `upstream-sync`, `cancel-in-progress: false`: a manual run and the weekly run queue instead of creating two issues |
| Upstream source | `git fetch --no-tags https://github.com/TheElectronWill/night-config.git master` → `FETCH_HEAD` |
| Uniqueness key | **open** issue with the `upstream-sync` label (at most one) |
| Title | `Upstream sync: <n> upstream change(s) not listed in the registry` |

The issue logic lives in `scripts/upstream/sync-issue.sh`, not in the workflow YAML, so that it can be
tested without GitHub:

```text
Usage: scripts/upstream/sync-issue.sh <check-exit-code> <issue-body-file> <origin-sha>
Env:   GH (default: gh), the GitHub CLI to call; tests set it to a fake script.
Exit:  0 action done or nothing to do, 2 check-exit-code 2 (invalid registry) or usage error.
```

The workflow runs `check.sh`, keeps its exit code, then calls `sync-issue.sh`.

Behavior according to the exit code of `check.sh`:

| `check.sh` | `upstream-sync` issue open | Action |
|---|---|---|
| 1 (missing) | none | creates the label if missing, then creates the issue with the body of `--format issue` |
| 1 (missing) | one | replaces the title and the body (no new issue, no comment) |
| 0 (up to date) | one | comments "Registry up to date (<origin SHA>)" then closes the issue |
| 0 (up to date) | none | nothing |
| 2 (invalid registry) | none | the job fails; GitHub notifies the maintainer of the failure |

Constraint: `schedule` and `workflow_dispatch` only run if the file exists on the default branch
(`main`). The workflow arrives there with the next release; no early merge of `dev` into `main` is
planned. The work is then done on `dev`, hence the explicit checkout.
