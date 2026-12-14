# Specification Quality Checklist: Keeping YAML and TOML comments on round trip

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-12-03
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

- Iteration 1: all the items pass.
- Iteration 2 (2026-12-03, after answers): the **four** questions of the Clarifications section have
  an answer. Q1 (full BoostedYAML model: before / at end of line / after, separately for the
  key and for the value), Q2 (then: like BoostedYAML), Q3 (blank lines kept) and Q4 (header =
  block followed by a blank line) are settled in FR-001 to FR-005, FR-014, FR-015, the acceptance
  scenarios, the data model and the contracts.
- Iteration 3 (answer of Q2 reviewed): Q2 becomes **YAML first, TOML unchanged** and replaces the
  answer "like BoostedYAML". The comments per list item have their storage by index in
  YAML (`ListComments`, with the fingerprint of the read list), and fold into "before the value"
  when the list has changed, in YAML as in TOML. FR-014 is rewritten, US5 and SC-001 follow, and
  FR-031 adds a requirement of **user documentation** (README of the fork), with its task in the
  plan.
- The answer of Q2 comes with **deliberate scope limits**, not open points: the
  place per item is not kept in TOML; the original layout of the comments of
  YAML items is not restored (`- # …` of the engine); the rejected solutions are listed in
  the research and given with figures in the plan.
- The format names (YAML, TOML, JSON, HOCON) and project names (NTConfig, BoostedYAML) are facts
  of the domain, not implementation choices. FR-031 names `README.md` as the location of the
  documentation: it is a fact of the repository, not an implementation detail.
