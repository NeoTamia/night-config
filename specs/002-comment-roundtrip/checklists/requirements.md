# Specification Quality Checklist: Conservation des commentaires YAML et TOML à l'aller-retour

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

- Itération 1 : tous les items passent.
- Itération 2 (2026-12-03, après réponses) : les **quatre** questions de la section Clarifications ont
  une réponse. Q1 (modèle complet de BoostedYAML : avant / en fin de ligne / après, séparément pour la
  clé et pour la valeur), Q2 (commentaires d'éléments de liste : comme BoostedYAML, le texte est
  conservé, replié dans la position « avant la valeur » de l'entrée, la place par élément ne l'est
  pas), Q3 (lignes vides conservées) et Q4 (en-tête = bloc suivi d'une ligne vide) sont tranchées et
  appliquées dans FR-001 à FR-005, FR-014, FR-015, les scénarios d'acceptation, le modèle de données et
  les contrats.
- La réponse de Q2 s'accompagne d'une **limite de périmètre assumée**, pas d'un point en suspens :
  SC-001 vérifie le texte des commentaires d'éléments de liste, jamais leur place par élément, et
  l'alternative par élément est écartée et chiffrée dans le plan.
- Les noms de formats (YAML, TOML, JSON, HOCON) et de projets (NTConfig, BoostedYAML) sont des faits
  du domaine, pas des choix d'implémentation.
