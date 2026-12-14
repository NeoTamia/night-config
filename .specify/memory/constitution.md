# night-config (fork NeoTamia) Constitution

## Core Principles

### I. Minimal divergence from the upstream project

The fork tracks `TheElectronWill/night-config`. Every change to code that comes from the upstream
project costs a conflict on every sync.

- A fork-specific feature MUST, as far as possible, be added in new files rather than by modifying
  upstream files.
- A change to an upstream file MUST be limited to what is strictly necessary and justified in the
  spec or the PR.
- Fork-specific files (conversion context, type adapters, naming strategy, serde configuration) may
  evolve freely.

### II. A sync registry kept up to date

- The repository MUST contain a registry stating the fork base and, for every later upstream change,
  its status: ported, pending or declined (with the reason).
- An upstream change dropped because the fork is not concerned MUST, where this is verifiable, come
  with a test that proves it.
- Porting an upstream change MUST follow the documented procedure for adapting package names.

### III. Public API compatibility

- An existing public signature MUST NOT be removed or changed incompatibly outside of a major
  version; the binary compatibility check (japicmp) is authoritative.
- Added extension points MUST be limited to the necessary contract and MUST NOT expose the internal
  workings of the default engine.

### IV. Safe reading of untrusted data

- A format MUST NOT be able to instantiate an arbitrary class from the content of a file.
- Every read path of a format (with and without comments) MUST be covered by safety tests: type
  tags, mass aliasing, duplicate or recursive keys.
- Safety is proven by a test, never by reading the code.

### V. Tests first (NON-NEGOTIABLE)

- A new behavior starts with a failing test (JUnit Platform).
- Every fixed bug MUST have a regression test.
- Tests ported from the upstream project MUST be kept and MUST pass.

## Technical constraints

- The Java version is fixed by the `night-config-lib` convention plugin; any change of target version
  is an explicit decision (impact on consumers). Multi-module Gradle project (`core`, `json`, `toml`,
  `yaml`, `hocon`, test modules).
- Code style: `Coding Style.md` (UTF-8, LF, tabs, 100-character lines); the style of the existing code
  is authoritative.
- JetBrains nullability annotations on the public API; Javadoc on any added public API.
- Any new dependency MUST be justified and MUST NOT impose a transitive dependency on consumers that
  do not need it.

## Development flow

- Branches start from `dev`; one branch per spec or per fix; conventional commits; versions and
  changelog produced by release-please.
- Specs live in `specs/`. The roadmap that links night-config, NTSchema and NTConfig is
  `NTConfig/docs/roadmap.md`.
- A change that is useful to the upstream project (e.g. an extension point) SHOULD be proposed
  upstream, to reduce the divergence in the long term.

## Governance

This constitution takes precedence over the other practices of the repository. Every spec, every plan
and every review MUST check its compliance; a gap MUST be justified in the "Complexity Tracking"
section of the plan.

Specifications, plans, task lists and the constitution are written in English.

Amendment: a change to this file is made by a dedicated PR, with the version updated according to
SemVer (MAJOR: a principle is removed or redefined incompatibly; MINOR: a principle or section is
added, or a rule significantly extended; PATCH: a clarification).

**Version**: 1.1.0 | **Ratified**: 2026-12-01 | **Last Amended**: 2026-12-14
