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

## Formatting

The Java sources are formatted by [Spotless](https://github.com/diffplug/spotless) with the Eclipse
formatter and the profile [`config/eclipse-formatter.xml`](./config/eclipse-formatter.xml), the one
of the NeoTamia template: 160 columns for the code and the Javadoc (the `max_line_length` of
`.editorconfig`), a 4-space indent, and a line wrapped by hand is joined back when it fits. Code
between `// @formatter:off` and `// @formatter:on` is left as it is.

What the formatter does, and does not do:

- The Javadoc prose is reflowed to 160 columns. Its HTML keeps its structure (`<h2>`, `<ul>`, `<li>`
  and `<p>` stay on their own lines), and a `<pre>` block, code examples included, is kept exactly as
  written. Only a `<pre>` that opens on a Javadoc line and closes in the same comment counts: a
  `"<pre>"` string or a `// <pre>` comment does not stop the formatting of the code after it. The rule
  lives in `buildSrc/src/main/kotlin/SpotlessFence.kt`, tested by `./gradlew -p buildSrc test`. To
  name the tag in Javadoc prose, write `&lt;pre&gt;`: Eclipse reads `{@code <pre>}` as a real block
  and breaks the comment around it.
- A type annotation stays on the line of its type (`@Nullable C serialize(...)`), while `@Override`
  and the other declaration annotations of a method or a type stay on their own line.
- A string split by hand stays split once its line is joined: `"a " + "b"` is not merged into
  `"a b"`. Merge such literals by hand.

Format your changes before you push:

```sh
./gradlew spotlessApply
```

`./gradlew spotlessCheck` reports the differences without writing, and `./gradlew build` runs it as
part of `check`. In a pull request into `dev`, the [Lint workflow](./.github/workflows/lint.yml) runs
the same check.

Only some files are formatted, on purpose:

- **The ratchet.** Spotless formats and checks only the files that differ from `origin/dev` (at the
  merge-base with your branch), so the files nobody touched keep their layout and the history stays
  readable. Fetch `dev` first (`git fetch origin dev`); if your remote is not called `origin`, pass
  the reference: `./gradlew spotlessApply -PspotlessRatchetFrom=upstream/dev`. Where the ratchet
  cannot work, the build skips every Spotless task with a warning that names the cause, instead of
  failing, and never formats the whole tree. That is the case without git history (a source archive,
  a source tree extracted inside another repository), in a shallow or single-branch clone, without
  such a reference, and with a Cygwin or MSYS git, whose `/c/...` paths do not match the build root:
  use a native git for Windows. `-Pspotless.enforceCheck=false` also takes `spotlessCheck` out of
  `check`.
- **The upstream files.** The fork follows the upstream night-config (see
  [Upstream synchronization](#upstream-synchronization)). A file that comes from upstream is never
  formatted, even when the fork changes it: reformatting it would make every later port of an upstream
  change to that file conflict. These files are listed in
  [`config/spotless/upstream-files.txt`](./config/spotless/upstream-files.txt), written by
  `scripts/upstream/formatter-excludes.sh` from the fork base of [`UPSTREAM-SYNC.md`](./UPSTREAM-SYNC.md)
  and the files added by the ported commits. When a port adds a file, run the script again and commit
  the list; the Lint workflow fails while the list is out of date (`--check`). Two limits of that
  list: a squash merge that keeps an `Upstream-Commit:` trailer in its body makes every file it adds
  look ported, fork files included, so keep each port in a pull request of its own; and an upstream
  file that the fork renamed or moved is no longer found, so it drops out of the list and is formatted
  like a fork file.
- **The tests.** `src/test` is not formatted, as in the NeoTamia template.

Some fork files are still indented with tabs. The first change to one of them reindents the whole
file with spaces, which makes that diff larger than the change itself: review it with
`git diff -w`. A later `style:` pull request converts them all at once, and its commit goes into
`.git-blame-ignore-revs`.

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
- `scripts/upstream/formatter-excludes.sh` writes `config/spotless/upstream-files.txt`, the upstream
  files the formatter leaves alone (see [Formatting](#formatting)); run it after a port that adds a
  file, `--check` only compares.
- `scripts/upstream/sync-issue.sh` keeps a single open `upstream-sync` issue in sync; it is called by
  the weekly [workflow](./.github/workflows/upstream-sync.yml).

The full procedure, including the red test to run before resolving a conflict, is in
[`UPSTREAM-SYNC.md`](./UPSTREAM-SYNC.md#porting-a-change). The tests of the tooling run with
`scripts/upstream/test/run.sh`.
