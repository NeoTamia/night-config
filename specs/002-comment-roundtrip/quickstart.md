# Quickstart: verifying that comments are kept

**Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

## Prerequisites

- JDK 21 (`JAVA_HOME`). Gradle 8.8 does not start with a more recent JDK.
- Branch rebased on a `dev` that contains spec 001 (research R8), with the repaired `japicmp`
  task.

## 1. Round trip corpus (SC-001 to SC-003)

```sh
./gradlew :yaml:test --tests '*CommentRoundTripTest*'
./gradlew :toml:test --tests '*CommentRoundTripTest*'
```

Expected: for each file of the corpus ([contract format-rules](contracts/format-rules.md) § 1), the
four assertions of § 2 pass.

## 2. API and integrator (US4, SC-005)

```sh
./gradlew :core:test --tests '*CommentLayoutTest*' --tests '*ConfigCommentsTest*'
./gradlew :test-multiple:test --tests '*CommentCopyTest*'
```

`CommentCopyTest` reproduces the usage of NTConfig: read a file of the corpus, rebuild an
empty configuration of the same shape, call `ConfigComments.copyAll`, rewrite, then compare to the
expected file. The test never re-reads the file text.

## 3. Non-regression and compatibility (SC-004)

```sh
./gradlew test-everything japicmp
```

## 4. Manual verification

```sh
printf '# Test file\n\n# HTTP port\nport: 80 # default\nserver:\n  host: x\n  # debug: true\n# end\n' > /tmp/c.yml
```

Read `/tmp/c.yml` with `YamlFormat.defaultInstance().createParser()` into a `CommentedConfig`,
then write it with `createWriter()`. The text obtained must be identical to the input.
