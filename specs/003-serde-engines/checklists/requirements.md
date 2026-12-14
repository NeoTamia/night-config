# Specification Quality Checklist: Gson and Jackson conversion engines

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-12-13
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
- [x] Success criteria are technology-agnostic (no implementation details)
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

- Spec F of `NTConfig/docs/roadmap.md`, resulting from the split of the NTConfig spec `003-serialization-engines`: the engines come here, the integration stays in NTConfig. Depends on spec 001 (User Story 1, shipped).
- Gson and Jackson are the very subject of the feature, not implementation choices. The annotations of the default engine (`@SerdeKey`, `@SerdeComment`…) and the rules S1 to D3 of spec 001 are facts of the repository, cited to delimit the expected behavior. Key access is described as a need, without signature.
- The module names (`serde-gson`, `serde-jackson`) are a proposal in the assumptions, fixed in the plan.
- No [NEEDS CLARIFICATION]: the major version of Jackson (3.x only) and the Gson version range (fixed in the plan) are explicit assumptions. A missing key without default value follows the behavior of the chosen engine (edge cases), to review in clarification if needed.
- SC-007 assumes a small user test; failing that, read it again as a manual review criterion.
- Iteration 1: all the items pass.
- Iteration 2 (2026-12-13, after review):
  - The metadata annotations of the fork are not read by NTConfig but applied by the default engine during the conversion. New User Story 2 and FR-040 to FR-042: a public metadata layer in `core`, applied by the Gson and Jackson modules identically, and a bridge that applies a naming strategy of the fork to the engine (the rename of the engine wins). FR-004 allows it on request. FR-019 keeps the error only for the annotations that change a key or the presence of a field; `@SerdeConfig` is concerned only if `key` or a `skip…` member is filled.
  - Key access becomes User Story 3 and is extended: direction in which a field is skipped, section or opaque value (adapters of the instance included), "property" for Jackson, error for `@JsonUnwrapped` and any-getter/any-setter (FR-024), "not available" answer for an external engine without this access (FR-025). Jackson becomes User Story 4.
  - The key order is part of the equivalence (FR-016, FR-031, SC-001); the modules follow the default engine, which never sorts, and neutralize a possible sort of the engine.
  - Read into an existing object is a scenario of User Story 1 and an explicit requirement (FR-018). The "Gson absent" and "found version" cases are removed (not verifiable reliably); the version range tested at its bounds remains. A Jackson 2.x instance or module cannot be used.
  - All the items pass.
