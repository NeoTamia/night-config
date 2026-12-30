# Specification Quality Checklist: Declarative constraints on the fields of a model

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-12-28
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details), except the names that are the subject of the feature: SC-003 names ECMA-262 (the pattern dialect that JSON Schema imposes), SC-005 and SC-008 the Gson and Jackson engines of spec 003, SC-006 the compatibility check that the constitution requires, SC-007 the deprecated `@Spec*` annotations and Bean Validation that the target developer already knows; no other technology is named
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- Spec of night-config that serves the NTConfig spec `002-config-validation` (User Story 3, FR-030 to FR-032). Depends on spec 003 (key access, error path, metadata layer), merged into `dev` first.
- The annotations of the fork (`@SerdeAssert`, `@SerdeDefault`, `@SerdeSkip`, the deprecated `@Spec*`), ECMA-262 and JSON Schema are facts of the repository and of the consumers, cited to delimit the expected behavior; they are not implementation choices. The reading access and the check are described as needs, without signature (signatures in `contracts/`).
- Four decisions belong to the user and were asked before writing the spec (session 2026-12-28, section Clarifications): typed numeric bounds in two families (integer and decimal), portable pattern subset with the ECMA-262 meaning and a search not anchored, all the violations in one error plus a non-raising check, separate described value not joined to the key description of spec 003.
- The other choices are decided with their rationale in [research.md](../research.md): both directions without phase, null never reported, length in code points, allowed values for text included, exclusive decimal bounds, records checked in both directions, Kotlin through the field target, `@Spec*` left as they are.
- SC-007 assumes a small user test; failing that, read it again as a manual review criterion.
- Iteration 1: all the items pass.
- Iteration 2 (2026-12-28, `/speckit-clarify`): coverage scan of the taxonomy. The four questions of the session cover the high-impact gaps (API of the bounds, pattern dialect, reporting, reading access); no other question changes the API or the scope. Performance and concurrency were partial: FR-016 (declarations read once, no second walk for a type without constraint) and the concurrency edge case are added as decisions, without a question. All the items pass.
- Iteration 3 (2026-12-28, `/speckit-analyze` after `/speckit-tasks`): no constitution conflict; every functional requirement has a task (SC-007 stays a manual review criterion). Findings fixed in the documents:
  - A1 (inconsistency, high): FR-051 spoke of the keys written and read, the walk reports the written key (research R11); FR-051 now says so.
  - A2 (underspecification, medium): a class reachable only through an open declared type cannot be checked before the conversion; FR-041, the edge case of the read into an existing object and R13 now state when it is checked.
  - A3 (coverage, medium): the Kotlin placement could not be tested in a build without Kotlin; FR-003 now requires the targets that give it, checked by T009.
  - A4 (inconsistency, medium): `Size` counted the entries of a configuration that no applicable type allowed; `UnmodifiableConfig` joins the sized types (R2, data-model, contract).
  - A5 (inconsistency, low): the plan counted three fork files of spec 003 against two in T033.
  - A6 (ambiguity, medium): the compatibility with the whitelist of NTSchema 001 was asserted without proof; the assumption now names NTSchema 002 and leaves the check of 001 to NTConfig.
  - A7 (coverage, high): constrained fields of the data model without `Entity.field` citation in T010, T012 and T014; citations added.
  - A8 (coverage, low): FR-034 and FR-062 had no check; added to T038 and T010.
  - A9 (ambiguity, low): "a type converted by an adapter" cannot be seen on a declared type; the edge case lists the refused types instead.
  - A10 (inconsistency, low): T004 and T005 marked parallel while T005 depends on T004.
  - A11 (inconsistency, medium): `BigDecimal.valueOf(1.0)` is `1.0`, not equal to `1`; the bounds are normalized with `stripTrailingZeros()` (data-model, R3, contract, T011).
- Iteration 4 (2026-12-28, review against the code of `dev` and `feat/003-serde-engines`, regex probes with JDK 25 and Node): every finding verified; fixed in the documents (pattern subset with lookarounds for `\b`, refusals of `\u{...}`, identity escapes and huge bounds, stack exhaustion turned into an error; walk bounded to classes that can reach a constraint, never into JDK classes; caches per class; conditional skips and `validate` aligned with the write; constraints before assertions with every engine; hooks in two upstream files; unsatisfiable intervals refused; points for NTConfig 002; merge order). New decision of the user: a read into an existing object is restored on a constraint error (Clarifications, R8b, FR-017). All the items pass.
- Iteration 5 (2026-12-28, evaluation of the assertions added by the user, then `/speckit-analyze`): new decision of the user, a collecting mode of the engines (Clarifications, R19, FR-035, FR-036, SC-008, contract constraints-api § 10). The tasks were renumbered (T029 to T031 added; the task ids cited in the notes of the iterations above are those of their time). Findings fixed: the out-of-scope line on `@SerdeAssert` now says "outside an evaluation"; the Done when of T030 checked the main source set while its test is in the test set; the plan did not list the decision. All the items pass.
- Iteration 6 (2026-12-29, review of the evaluator against the compiled sources, then `/speckit-analyze`): paths walked with their own reachability and an identity map with ancestors, one failure per condition with each check called once, the three throwing shapes and the kept cause in `AnnotationProcessor` (decided by the integrator), a method reference in the contexts, the scope as a per-thread stack closed in `finally`, partial evaluations carried by `SerdeEvaluationException`, constraint violations produced once, exact order (post-order assertions on read), shared instances reported at each path. Analysis findings fixed: stale API list in R17, verification range of the contract (E11), the scenario US2-9 and the assumption on the upstream files. All the items pass.
- Iteration 7 (2026-12-29, verification of the reviewed evaluator, then `/speckit-analyze`): paths by test count rather than failure count, `CUSTOM` not called on null with a primitive parameter and "not called" errors told apart from a throwing check, only the outermost entry of a scope frame records the constraints, an inconsistent declaration found after the read wrapped with the partial evaluation, write skips decided on the raw value as the engine does, partial evaluations by direction, cost of a shared instance stated, post-order read assertions recorded as a requirement on spec 003. Analysis finding fixed: a stale "k-th failure" in R19. All the items pass.
- Iteration 8 (2026-12-29, review of PR #57 by CodeRabbit, then `/speckit-analyze`): every point verified against the sources and fixed; presence of a key by the name present, Jackson inclusion kept by checking the written keys, recursive restore for engines that update in place, documented determinism of skip predicates and write providers (chosen over carrying the decisions, to keep the upstream footprint), the cause of a write provider kept in `SerializerContext`, infinities in the satisfiability rule, paths of a stopped read, the early stack base, a deterministic stack test, SC-008 and the note on the criteria. Analysis findings fixed: the API list of R17 and the snapshot of the data model. All the items pass.
- Iteration 9 (2026-12-29, follow-up of PR #57, then `/speckit-analyze`): the write of the default engine checks its constraints at the field hook of `SerializerContext` (R20), so the value checked is the value written and the determinism requirement on skip predicates and default providers is gone for conversions (it stays only for `validate`, which predicts a write); the destination is restored on a violation; the order on write is field by field. NTReview fixes: configurations in the `SerdeSize` row, the section of the stack message, the example of a size message. Analysis findings fixed: stale "before anything is written" texts in the plan, research R11 and R13, and T020. All the items pass.
- Iteration 10 (2026-12-30, NTReview findings on PR #57 and a full self-consistency pass): the restore on a late inconsistent declaration is recorded in FR-017, the Clarifications note and the NTConfig points (R8b already did it); the Gson and Jackson engines restore the destination of a write too (FR-050, M10, R8, R14, T033, T036: an overload `planWrite(source, destination)` and one call in each engine module, no upstream line). Other contradictions fixed: FR-001 and the last assumption without configurations, FR-032 and US2-6 against C6 (no failed assertion, deterministic code), US3 against FR-041 (open types), FR-061 and the assumption on the upstream files against R20 (field hook, routed calls, kept causes), the plan summary, a garbled sentence of M10, R9 against the write order of R20. All the items pass.
- Iteration 11 (2026-12-30, CodeRabbit and NTReview findings on PR #57, then a self-consistency pass of the restore and write-order rules): full 17-emoji text in the quickstart; `validate` over-reports, never misses, the conditional keys of an engine that decides the inclusion (C6, FR-032, US2-6, R8); conditional candidates kept in field order and the error chosen after the conversion (M10, R8, T033, T036); a stopped write holds what was collected before the error (E10, R19, T029); containers restored by the least intrusive operation, unchanged and unmodifiable ones untouched (R8b, C7, T020); the write boundary restores and raises its own constraint error when a nested `SerializerContext` wrapped it (R20, C7, data model, T020); write-first and skip-first predicate tests separated. All the items pass.
- Iteration 12 (2026-12-30, NTReview findings on PR #57): the Javadoc of `validate` aligned with C6 (over-report for the keys whose inclusion the engine decides); data-model § 4 aligned with contract § 5 and T017 (violations non-empty when thrown, empty after a Java deserialization, path kept). All the items pass.
- Iteration 13 (2026-12-30, independent review of PR #57): checks of the default engine at the field hooks of both contexts in Phase 4 with a locating walk (R21), which gives `AssertionTest`, the test counter and the paths one home in Phase 4 (`ConstraintCheck`, `ConstraintLocator`); a conversion error wins over pending failures with Gson and Jackson, and the divergence of M13 is stated; the post-order of the read assertions cited as rule M3 of spec 003 (text given to the integrator of 003); violations not located with an empty path; read skips not checked; quantified assertions refused; the stale hook name; no release between Phase 4 and Phase 6. All the items pass.
