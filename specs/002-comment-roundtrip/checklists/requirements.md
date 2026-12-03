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
- Itération 2 (2026-12-03, après réponses) : les quatre questions de la section Clarifications ont
  une réponse sauf **Q2**, qui reste en attente de confirmation. Q1 (modèle complet de BoostedYAML :
  avant / en fin de ligne / après, séparément pour la clé et pour la valeur), Q3 (lignes vides
  conservées) et Q4 (en-tête = bloc suivi d'une ligne vide) sont tranchées et appliquées dans FR-001
  à FR-005, FR-014, FR-015, les scénarios d'acceptation, le modèle de données et les contrats.
- Q2 porte une **recommandation** (faire comme BoostedYAML : le texte des commentaires d'éléments de
  liste est conservé, replié dans la position « avant la valeur » de l'entrée) et l'alternative est
  chiffrée dans le plan. La spec reste testable dans les deux cas : seul le périmètre de FR-014
  change, et SC-001 exclut la position des commentaires d'éléments tant que Q2 est ouverte.
- Les noms de formats (YAML, TOML, JSON, HOCON) et de projets (NTConfig, BoostedYAML) sont des faits
  du domaine, pas des choix d'implémentation.
