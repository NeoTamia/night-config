# Contributor's guide

## How to run tests

You can run specific tests, here is an example for the `core` module and the test `SerdeTest#testMaps`:

```sh
gradle :core:test --tests '*serde.SerdeTest.testMaps'
```

Note that since we are building a Multi-Release JAR, we have multiple java versions, each with their own set of tests.
For instance, the sources of the Java 17 tests are in `src/test/java17`.

To **run all the tests**, do:
```sh
gradle test-everything
```

You may need to update the submodules first:
```sh
git submodule update --init
```

The results will be in the build directory of each module, in a subdirectory per test task:
- Results of `core:test` in [`./core/build/reports/tests/test/index.html`](./core/build/reports/tests/test/index.html).
- Results of `core:java11Test` in [`./core/build/reports/tests/java11Test/index.html`](./core/build/reports/tests/java11Test/index.html).
- Results of `core:java17Test` in [`./core/build/reports/tests/java17Test/index.html`](./core/build/reports/tests/java17Test/index.html).
- ...

## How to generate code coverage reports

Run code coverage (here for the `core` module):
```sh
gradle :core:jacocoTestReport :core:java11JacocoTestReport :core:java17JacocoTestReport
```

The results will be in the build directory of each module, in a subdirectory per report task:
- Results of [`core:jacocoTestReport`](./core/build/reports/jacoco/test/html/index.html).
- Results of [`core:java11JacocoTestReport`](./core/build/reports/jacoco/java11JacocoTestReport/html/index.html).
- Results of [`core:java17JacocoTestReport`](./core/build/reports/jacoco/java17JacocoTestReport/html/index.html).
- ...

## How to check for backward-compatibility

The reference is the last release published on the `snapshots` repository
(`https://repo.neotamia.re/snapshots`). It is downloaded automatically, so there is no JAR file to
collect by hand.

Run the API compatibility check with the `japicmp` task of the root project, under JDK 21:

```sh
./gradlew japicmp
```

To compare against another release, pass its version:

```sh
./gradlew japicmp -PjapicmpBaselineVersion=3.10.5
```

You will find the japicmp report in [`build/reports/japicmp.html`](./build/reports/japicmp.html).

If a compatibility breaks is detected, the task will fail with an error that looks like the following:

```
> Task :japicmp FAILED

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':japicmp'.
> A failure occurred while executing me.champeau.gradle.japicmp.JApiCmpWorkAction
   > Detected binary changes.
         - current: core-3.7.0-beta.jar, hocon-3.7.0-beta.jar, json-3.7.0-beta.jar, toml-3.7.0-beta.jar, yaml-3.7.0-beta.jar
         - baseline: core-3.6.7.jar, hocon-3.6.7.jar, json-3.6.7.jar, toml-3.6.7.jar, yaml-3.6.7.jar.

     See failure report at file:///home/guillaume/Documents/Projets/night-config/build/reports/japicmp.html
```

## Raising the supported Gson version

The `serde-gson` module is compiled against a lower bound of Gson and tested against an upper bound,
and neither bound follows the latest release: they follow the Gson of the Minecraft versions the
fork supports. Both live in [`gradle/libs.versions.toml`](./gradle/libs.versions.toml) (`gson` and
`gsonUpperBound`), because Renovate must not bump them on its own; see
[`.github/renovate.json5`](./.github/renovate.json5).

To raise a bound:

1. change `gson` (or `gsonUpperBound`) in `gradle/libs.versions.toml`, keeping `gson` at or
   below `gsonUpperBound`;
2. run `./gradlew :serde-gson:check`, which runs the tests twice: against the lower bound (`test`)
   and against the upper bound (`gsonUpperBound`);
3. if a test fails at the upper bound only, the behaviour of Gson changed: adapt the module, and not
   the bounds.

## Multi-module test suite

The Gradle module `test-multiple` implements tests that require multiple NightConfig modules.

In particular, it executes the tests of [the language agnostic TOML test suite](https://github.com/toml-lang/toml-test).
To avoid a test dependency on another programming language, we don't run the provided binary, but rather reimplement the tests using the same resources (valid and invalid TOML files).

## Upstream synchronization

The fork follows [TheElectronWill/night-config](https://github.com/TheElectronWill/night-config).
Every modification of the upstream project published after the fork base is tracked in
[`UPSTREAM-SYNC.md`](./UPSTREAM-SYNC.md), with a status: `ported`, `pending`, or `declined` (with
the reason and, when it exists, the test that proves the fork is not concerned).

The tooling lives in [`scripts/upstream`](./scripts/upstream):

- `scripts/upstream/check.sh --ref upstream/master` checks that the registry covers every upstream
  commit and that its lines are valid (exit 0 up to date, 1 missing commits, 2 invalid registry). A
  `ported` row is proven by the `Upstream-Commit` trailer of the fork history, not by a fork SHA:
  a squash merge rewrites those SHAs, the trailer stays in the squashed body. Nothing written in the
  registry is a proof, a pull request number included. If a squash merge lost the trailer, restore it
  without touching the code: `git commit --allow-empty --trailer "Upstream-Commit: <sha>"`; with a git
  that has no `--trailer`, an empty commit whose message ends with the trailer alone in its paragraph:
  `git commit --allow-empty -m 'Record the port' -m 'Upstream-Commit: <sha>'`.
- `scripts/upstream/port.sh --type 'fix(toml)' <sha>` ports an upstream commit: it adapts the
  package names and the multi-release source paths, applies the conventional commit type, strips a
  subject that already carries that scope, and records the original commit in an `Upstream-Commit`
  trailer.
  It refuses (exit 2, nothing applied) a commit whose source paths collapse onto one path once
  rewritten.
- `scripts/upstream/sync-issue.sh` keeps a single open `upstream-sync` issue in sync; it is called by
  the weekly [workflow](./.github/workflows/upstream-sync.yml).

The full procedure, including the red test to run before resolving a conflict, is in
[`UPSTREAM-SYNC.md`](./UPSTREAM-SYNC.md#porting-a-change). The tests of the tooling run with
`scripts/upstream/test/run.sh`.
