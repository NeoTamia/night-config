# Implementation Plan: Declarative constraints on the fields of a model

**Branch**: `spec/004-serde-constraints` (from `dev`) | **Date**: 2026-12-28 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/004-serde-constraints/spec.md`

## Summary

Eight annotations of `core.serde.annotations` (`@SerdeMin`, `@SerdeMax`, `@SerdeDecimalMin`,
`@SerdeDecimalMax`, `@SerdeLength`, `@SerdeSize`, `@SerdePattern`, `@SerdeAllowedValues`) declare the
values a field or a record component accepts. `core.serde` reads them into an immutable described
value (`FieldConstraints`, through `SerdeConstraints.of`), checked for consistency at the first use,
which carries the verdict of each constraint. A walk over the converted value, driven by the key
description of spec 003 (`ConfigKeyDescriber`), collects every violation with its path; a conversion
that meets one raises a single `SerdeConstraintException`, and `ConstraintValidator.validate` returns
the same list without raising it.

The default engine calls the check at its public entry points (`ObjectSerializer`, `ObjectDeserializer`)
and at the field hook of `SerializerContext` and `DeserializerContext`, which also serves the evaluation
of the assertions; the Gson and Jackson engines get it through the metadata layer of spec 003, with one
call changed in each engine module. Patterns are a portable subset of ECMA-262, translated to
`java.util.regex` with the ECMA-262 meaning and proven against a committed corpus of ECMA-262
verdicts.

## Technical Context

**Language/Version**: Java 21 (toolchain fixed by `me.champeau.mrjar`, `multiRelease { targetVersions(21) }`). Gradle wrapper of the repository.

**Primary Dependencies**: none new. `core` keeps JetBrains Annotations 26.0.2 (`compileOnly`). The test corpus generator needs Node.js 20 or later, by hand only, never in the build.

**Storage**: N/A (a committed test resource: the pattern corpus).

**Testing**: JUnit Jupiter 5.10.2 (JUnit Platform), `core/src/test`; shared suite in `test-serde` (spec 003), run by `serde-gson` and `serde-jackson`; `./gradlew test-everything japicmp`.

**Target Platform**: JVM library (Java 21+), published by the `night-config-lib` plugin; main consumer NTConfig.

**Project Type**: multi-module Gradle library; no new module.

**Performance Goals**: no quantified goal. Declarations read once per field (cache); no walk when the root class reaches no constraint (FR-016); outside an evaluation, one thread-local read per converted field (R19); the walk is linear in the number of paths of the converted value (the written tree: a shared instance counts once per path, like the write of the engine).

**Constraints**: no API break (japicmp); upstream files changed only at the places of research R12 and R19 (constitution I, Complexity Tracking); behavior unchanged for the models without constraint (FR-015); tests first (constitution V); spec 003 merged first (research R14).

**Scale/Scope**: 8 annotations, 10 public types (and the nested types of `FieldConstraints`), 6 package-private classes in `core.serde` (`ConstraintReader`, `PortablePattern`, `ConstraintWalker`, `ConstraintCheck` with its nested interface `AssertionTest`, `ConstraintLocator`, `EvaluationScope`); `AnnotationProcessor` keeps the cause of an invoked method (2 changed lines, R19); 2 upstream files changed at their public entry points (`ObjectSerializer`: 2 routed calls (R20); `ObjectDeserializer`: 2 added statements, 4 routed `return`; research R12); fork files of spec 003 changed: `SerdeMetadata`, `WritePlan`, `ReadPlan`, and one call in each engine module; 1 shared suite and 2 engine tests.

No "NEEDS CLARIFICATION" remains: the six decisions of the user are in the spec (Clarifications),
the other choices in [research.md](research.md) (R1 to R21).

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Verification | Before Phase 0 | After Phase 1 |
|---|---|---|---|
| I. Minimal divergence | Annotations, described values, walk, pattern translator, check: new files. Upstream files changed only at the public entry points of the default engine (`ObjectSerializer`: 2 routed calls (R20); `ObjectDeserializer`: 2 added statements, 4 routed `return`; `AbstractObjectDeserializer` untouched) and, for the evaluation of the assertions (R19), the condition of the `if (!assertField(...))` of `SerializerContext` and `DeserializerContext` routed through `ConstraintCheck.checkField` (one changed line each, plus the kept cause of a write provider in `SerializerContext`), and `AnnotationProcessor` keeps the cause of an invoked method (two changed lines), justified in "Complexity Tracking". The `@Spec*` path untouched. | ✅ | ✅ ([R12](research.md), [R16](research.md)) |
| II. Registry kept up to date | No upstream change is ported; `UPSTREAM-SYNC.md` is not touched. The annotations stay upstreamable (FR-062). | ✅ | ✅ |
| III. API compatibility | Additions only (R17); japicmp green without new exclusion. The public API exposes neither `ValueSerializer`, `SerializerContext`, `TypeConstraint` nor the compiled Java pattern. | ✅ | ✅ |
| IV. Safe reading | No class is instantiated from the content of a file; the walk reads only objects already built by the engine. A pattern comes from the code (annotation), never from the file, but the text comes from the file: the subset does not bound backtracking, so `find` turns a `StackOverflowError` into a `SerdeException` (tested on a 100,000-character text on a thread with a 256 KiB stack, T006), and the README states that the time of a match is not bounded (contract pattern-subset § 4). | ✅ | ✅ |
| V. Tests first | Every task of code starts with a red test; the pattern verdicts are proven by the committed ECMA-262 corpus; the engines by the shared suite. | ✅ | ✅ |
| Technical constraints | Java 21 unchanged; no new dependency (Node.js only for the corpus generator, by hand); Javadoc and JetBrains annotations on every public API; 100-character lines. | ✅ | ✅ |
| Flow | Branches from `dev`, one per phase, stacked (R18); conventional commits; release-please. | ✅ | ✅ |

## Project Structure

### Documentation (this feature)

```text
specs/004-serde-constraints/
├── spec.md
├── plan.md                       # this file
├── research.md                   # R1 to R21
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── constraint-annotations.md # the eight annotations
│   ├── constraints-api.md        # reading, check, error, messages, engine rules
│   └── pattern-subset.md         # portable subset, translation, corpus
├── checklists/
│   └── requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
core/src/main/java/re/neotamia/nightconfig/core/serde/annotations/
├── SerdeMin.java, SerdeMax.java                 # NEW (public)
├── SerdeDecimalMin.java, SerdeDecimalMax.java   # NEW (public)
├── SerdeLength.java, SerdeSize.java             # NEW (public)
└── SerdePattern.java, SerdeAllowedValues.java   # NEW (public)

core/src/main/java/re/neotamia/nightconfig/core/serde/
├── SerdeConstraints.java          # NEW (public): of(Field), of(RecordComponent), validator(...)
├── FieldConstraints.java          # NEW (public): Constraint, Minimum, Maximum, Length, Size, Pattern, AllowedValues
├── ConstraintValidator.java       # NEW (public): validate, checkDeclarations
├── ConstraintViolation.java       # NEW (public record)
├── SerdeConstraintException.java  # NEW (public, extends SerdeException)
├── ConstraintReader.java          # NEW (package-private): annotations, consistency, cache
├── PortablePattern.java           # NEW (package-private): parse, refuse, translate, find
├── ConstraintWalker.java          # NEW (package-private): walk, paths, resolver
├── ConstraintCheck.java           # NEW (package-private): calls of the default engine, field hook, AssertionTest, fast path
├── SerdeEvaluator.java            # NEW (public): evaluateRead, evaluateWrite (R19)
├── ModelEvaluation.java           # NEW (public record)
├── AssertionFailure.java          # NEW (public record)
├── FieldViolation.java            # NEW (public sealed interface)
├── SerdeEvaluationException.java  # NEW (public): partial evaluation of a stopped evaluation
├── EvaluationScope.java           # NEW (package-private): collecting mode of an evaluation (Phase 5)
├── ConstraintLocator.java         # NEW (package-private): locating walk of the hook tests (Phase 4, R21)
├── AnnotationProcessor.java       # upstream: the cause of an invoked method kept, 2 changed lines (R19)
├── SerializerContext.java         # upstream: 2 changed lines, the field hook (constraints and assertions, R20, R21, R19) and the cause of a provider kept
├── DeserializerContext.java       # upstream: 1 changed line, the field hook (constraints of a read and assertions, R21, R19)
├── ObjectSerializer.java          # upstream: 2 routed calls (R12, R20)
├── ObjectDeserializer.java        # upstream: 2 added statements, 4 routed return (R12)
├── SerdeMetadata.java             # fork (spec 003): declarations and walk in planWrite, planRead, planReadInto
├── WritePlan.java                 # fork (spec 003): conditional keys checked and destination restored in applyComments
└── ReadPlan.java                  # fork (spec 003): walk in complete
serde-gson/.../GsonSerdeEngine.java, serde-jackson/.../JacksonSerdeEngine.java   # fork (spec 003): planWrite(source, destination) in serializeFields

core/src/test/java/re/neotamia/nightconfig/core/serde/
├── annotations/ConstraintAnnotationsTest.java
├── FieldConstraintsTest.java, ConstraintReaderTest.java, PortablePatternTest.java
├── ConstraintValidatorTest.java, SerdeConstraintExceptionTest.java
├── DefaultEngineConstraintTest.java, ConstraintCheckTest.java
└── constraints/                   # separate package: models used through the public API only
    └── ConstraintModels.java
core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-corpus.tsv   # generated, committed
core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-refused.tsv  # refused constructs

scripts/pattern-corpus/
├── input.tsv
└── generate.mjs

test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/
├── model/ConstraintModel.java     # NEW: constraint model of the shared suite
└── AbstractConstraintEquivalenceTest.java   # NEW
test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/DefaultEngineConstraintEquivalenceTest.java  # NEW
serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonConstraintEquivalenceTest.java       # NEW
serde-jackson/src/test/java/re/neotamia/nightconfig/serde/jackson/JacksonConstraintEquivalenceTest.java  # NEW

README.md                          # section "Constraints", table of the @Spec* replacements
```

**Structure Decision**: everything in `core.serde`, like the key access and the metadata layer of
spec 003, so that the default engine, the metadata layer and the walk share package-private members
(`ObjectSerializer.findDefaultValueSupplier`, the walker) without widening the public API; the
annotations join the other serde annotations. No new module.

## Implementation order (indicative for `/speckit-tasks`)

1. **Setup**: prerequisite (spec 003 in `dev`), baseline, stack.
2. **Patterns** (FR-020 to FR-022): corpus and generator, `PortablePattern`.
3. **Declarations** (US2 reading, US3 rules): annotations, `FieldConstraints`, `ConstraintReader`,
   `SerdeConstraints.of`.
4. **Default engine** (US1): `ConstraintViolation`, `SerdeConstraintException`, `ConstraintWalker`,
   `ConstraintCheck`, the calls in the two upstream files.
5. **Check without conversion and evaluation** (US2, up-front check of US3): `ConstraintValidator`,
   `SerdeConstraints.validator`, then the evaluator of the assertions and constraints (`SerdeEvaluator`,
   collecting mode, R19).
6. **Engines** (US4): metadata layer, shared suite, Gson and Jackson tests.
7. **Documentation and polish**: README, `@Spec*` table, final verification.

Each step needs the previous one (`FieldConstraints.Pattern` needs `PortablePattern`; the walk needs
the declarations; the public check reuses the walk; the engines reuse the check).

## Decisions taken (2026-12-28)

- **User**: typed bounds in two families (`@SerdeMin`/`@SerdeMax` on `long`,
  `@SerdeDecimalMin`/`@SerdeDecimalMax` on `double` with `exclusive`); portable ECMA-262 subset, search
  not anchored; every violation in one `SerdeConstraintException` plus a non-raising check; a separate
  described value, not joined to `KeyEntry` (spec, Clarifications).
- Allowed values for text included (R6); exclusive bounds on the decimal family only (R7); both
  directions without phase, null never reported (R8); records checked in both directions (R15);
  `@Spec*` unchanged with a replacement table (R16).
- **User**: the failed assertions of a read or a write are collected by a collecting mode of the engines
  (`SerdeEvaluator`, R19), enabled per call, not by a builder option; `@SerdeAssert` unchanged outside it.
- **User**: a read into an existing object is restored on a constraint error (R8b).
- Order: after spec 003 is merged into `dev` (R14); one stacked pull request per phase (R18).

## Open questions

- **Constraints on the elements of a collection** (`List<@SerdeMax(10) Integer>`): out of scope; a
  `TYPE_USE` target would be an addition, compatible, if NTConfig asks for it.
- **Up-front check of the default values**: left to the integrator (R8); night-config could offer it
  for the providers that are static, if a need appears.
- **Proposal to the upstream project**: out of scope; the walk depends on the key description of spec
  003, which is fork-specific.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| Calls at the public entry points of the upstream files `ObjectSerializer` (2 routed calls, R20) and `ObjectDeserializer` (2 added statements, 4 routed `return`) | The default engine must check the constraints of every conversion (FR-010); the entry points are the only places that see a whole conversion once: the result on read, the destination to snapshot and restore on write (R20) | A check inside `SerializerContext` and `DeserializerContext` changes the loops of two upstream files in several places and needs a path stack there (R11); a wrapper engine forces every user to change their code (R12) |
| One changed line in each of the upstream files `SerializerContext` and `DeserializerContext`: the condition of `if (!assertField(...))` routed through `ConstraintCheck.checkField` | The constraints are checked on the value that the engine converts, after its own skip decision and default (R20, R21), and the collecting mode of the engines chosen by the user (R19) needs the same place to let the real conversion go on after a failure; without a frame of `ConstraintCheck` nor an evaluation scope, the routed test behaves exactly as before | An evaluator that reads by itself from the raw configuration changes no upstream file but gives `CUSTOM` predicates another object than a normal read (not chosen by the user); a context parameter needs new constructors in both contexts |
| One more changed line in `SerializerContext`: `e` passed as the cause of `Error in default value provider` | The write counterpart of the kept cause of `AnnotationProcessor`: without it the exception of a default provider is lost on write (its read counterpart in `DeserializerContext` already keeps it) | Leaving the gap (an asymmetry between read and write that FR-036 and FR-061 would not cover) |
| Two changed lines in the upstream file `AnnotationProcessor`: `e` passed as the cause of the `SerdeException` of `supplierFromMethod` and `predicateFromMethod` | The exception of a static `CUSTOM` check is dropped today, so FR-036 cannot report it; it is an upstream bug of two tokens | Unwrapping the message text (the exception is gone, nothing to unwrap); refusing static checks (a regression for their users) |
