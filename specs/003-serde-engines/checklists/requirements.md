# Specification Quality Checklist: Moteurs de conversion Gson et Jackson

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

- Spec F de `NTConfig/docs/roadmap.md`, issue du découpage de la spec NTConfig `003-serialization-engines` : les moteurs viennent ici, l'intégration reste dans NTConfig. Dépend de la spec 001 (User Story 1, livrée).
- Gson et Jackson sont le sujet même de la fonctionnalité, pas des choix d'implémentation. Les annotations du moteur par défaut (`@SerdeKey`, `@SerdeComment`…) et les règles S1 à D3 de la spec 001 sont des faits du dépôt, cités pour délimiter le comportement attendu. L'accès aux clés est décrit comme un besoin, sans signature.
- Les noms de modules (`serde-gson`, `serde-jackson`) sont une proposition en hypothèse, fixée au plan.
- Pas de [NEEDS CLARIFICATION] : la version majeure de Jackson (3.x seulement) et la plage de versions Gson (fixée au plan) sont des hypothèses explicites. Une clé absente sans valeur par défaut suit le comportement du moteur choisi (cas limites), à revoir en clarification si besoin.
- SC-007 suppose un petit test utilisateur ; à défaut, le relire comme critère de revue manuelle.
- Itération 1 : tous les items passent.
- Itération 2 (2026-12-13, après revue) :
  - Les annotations de métadonnées du fork ne sont pas lues par NTConfig mais appliquées par le moteur par défaut pendant la conversion. Nouvelle User Story 2 et FR-040 à FR-042 : une couche de métadonnées publique dans `core`, appliquée par les modules Gson et Jackson à l'identique, et un pont qui applique une stratégie de nommage du fork au moteur (le renommage du moteur l'emporte). FR-004 l'autorise sur demande. FR-019 ne garde l'erreur que pour les annotations qui changent une clé ou la présence d'un champ ; `@SerdeConfig` n'est concerné que si `key` ou un membre `skip…` est renseigné.
  - L'accès aux clés devient la User Story 3 et s'étend : sens dans lequel un champ est ignoré, section ou valeur opaque (adaptateurs de l'instance compris), « propriété » pour Jackson, erreur pour `@JsonUnwrapped` et any-getter/any-setter (FR-024), réponse « non disponible » pour un moteur externe sans cet accès (FR-025). Jackson devient la User Story 4.
  - L'ordre des clés fait partie de l'équivalence (FR-016, FR-031, SC-001) ; les modules suivent le moteur par défaut, qui ne trie jamais, et neutralisent un éventuel tri du moteur.
  - La lecture dans un objet existant est un scénario de la User Story 1 et une exigence explicite (FR-018). Les cas « Gson absent » et « version trouvée » sont retirés (non vérifiables de façon fiable) ; reste la plage de versions testée à ses bornes. Une instance ou un module Jackson 2.x ne peut pas être utilisé.
  - Tous les items passent.
