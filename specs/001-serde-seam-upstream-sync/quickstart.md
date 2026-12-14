# Quickstart: validating the feature

**Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

This guide lists the end-to-end checks. The detail of the behaviors is in [contracts/](contracts/),
and the test code is produced at implementation time.

## Prerequisites

- JDK 21: Gradle 8.8 does not start with a more recent JDK. For example:
  `export JAVA_HOME=~/.gradle/jdks/amazon_com_inc_-21-amd64-linux.2`.
- `toml-test` submodule initialized over HTTPS (`.gitmodules` points to
  `https://github.com/toml-lang/toml-test.git` since the `fix/toml-test-https` fix):
  `git submodule sync && git submodule update --init`.
- `upstream` remote present: `git remote -v` shows
  `upstream https://github.com/TheElectronWill/night-config.git (fetch)`. Otherwise:
  `git remote add upstream https://github.com/TheElectronWill/night-config.git && git remote set-url --push upstream DISABLED && git config remote.upstream.tagOpt --no-tags && git fetch upstream`.
- Network access to `https://repo.neotamia.re/snapshots` (japicmp reference).

## 1. Full non-regression (SC-001, SC-004)

```sh
./gradlew test-everything
```

Expected result: success. The existing tests are not modified, apart from those ported from upstream
and adapted by the script.

## 2. API compatibility (FR-007, FR-009, SC-007)

```sh
./gradlew japicmp                                   # reference: latest.release
./gradlew japicmp -PjapicmpBaselineVersion=3.10.5   # explicit reference
```

Expected result: success, report in `build/reports/japicmp.html`. Counter-check to do once, locally,
without committing it: make `SerdeContext.getSerializer()` package-private; the task must then fail
with "Detected binary changes".

In CI: the Test job of the PR runs `./gradlew test japicmp`.

## 3. External engine (US1)

```sh
./gradlew :core:test --tests '*SerdeEngineContractTest*'
```

This test checks that the minimal test engine is called by `setTyped`, `getTyped(Class)` and
`getTyped(Type)` (list of objects), that a `SerdeException` created by it comes back unchanged, and
that `getSerializer()` and `registerTypeAdapter` throw `IllegalStateException`. See
[contracts/serde-engine-api.md](contracts/serde-engine-api.md) § 8.

## 4. YAML safety (US2, SC-003)

```sh
./gradlew :yaml:test --tests '*YamlSafetyTest*'
```

The matrix of the [YAML contract](contracts/yaml-unknown-tags.md) § 2 must pass on both paths and for
both policies, with 0 instantiation of the sentinel class. Manual check:

```sh
printf 'a: !foo bar\n' > /tmp/t.yml
# Parse with YamlFormat.defaultInstance(), once into Config.inMemory() and once into
# CommentedConfig.inMemory(): both must throw ParsingException mentioning "!foo".
```

## 5. Records and TOML (US3, US4)

```sh
./gradlew :core:test --tests '*SerdeWithRecordTest*'
./gradlew :toml:test :test-multiple:test
```

The tests ported from upstream pass: records with `@SerdeKey`, sub-configurations in records, an error
message that names the record and the component, TOML 1.1 with
`TomlParser#setTomlVersion(TomlVersion.v1_1)`, `0xBEE` read as an integer. A TOML 1.0 file read then
rewritten stays identical.

## 6. Registry and porting (US5, SC-005)

```sh
git fetch upstream
scripts/upstream/check.sh --ref upstream/master; echo "exit=$?"
```

Expected result: `exit=0`, which means the 12 commits outside merges are listed with a valid status.
The `reprise` lines are proven by their `Upstream-Commit:` trailers in the history, not by a fork SHA
(rule R4). A trailer lost by a squash merge is restored without touching the code:
`git commit --allow-empty --trailer "Upstream-Commit: <upstream sha>"`; a PR number in the Detail
column does not replace that trailer.

Trying the port script in a throwaway worktree (already ported: it must refuse, by idempotence):

```sh
git worktree add --detach /tmp/port-try HEAD
(cd /tmp/port-try && scripts/upstream/port.sh --type 'fix(toml)' 7d4b04f); echo "exit=$?"
git worktree remove --force /tmp/port-try
```

## 7. Periodic check (FR-032, SC-006)

It is only possible once `upstream-sync.yml` is on `main`, that is after the next release, or on a test
copy of the repository.

1. Remove a line from the registry on a test branch, then run the workflow
   (`gh workflow run upstream-sync.yml --ref <branch>`, if the file exists on `main`).
   Expected: an `upstream-sync` issue is open and lists this commit.
2. Run the workflow again. Expected: the same issue is updated, without a new issue.
3. Put the line back and run again. Expected: the issue is commented, then closed.

Without `main`: `scripts/upstream/check.sh --format issue` allows checking the produced body locally.
