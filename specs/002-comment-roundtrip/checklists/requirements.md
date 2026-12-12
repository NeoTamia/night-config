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
  clé et pour la valeur), Q2 (alors : comme BoostedYAML), Q3 (lignes vides conservées) et Q4 (en-tête =
  bloc suivi d'une ligne vide) sont tranchées dans FR-001 à FR-005, FR-014, FR-015, les scénarios
  d'acceptation, le modèle de données et les contrats.
- Itération 3 (réponse de Q2 revue) : Q2 devient **YAML d'abord, TOML inchangé** et remplace la
  réponse « comme BoostedYAML ». Les commentaires par élément de liste ont leur stockage par index en
  YAML (`ListComments`, avec l'empreinte de la liste lue), et se replient dans « avant la valeur »
  quand la liste a changé, en YAML comme en TOML. FR-014 est réécrite, US5 et SC-001 suivent, et
  FR-031 ajoute une exigence de **documentation utilisateur** (README du fork), avec sa tâche dans le
  plan.
- La réponse de Q2 s'accompagne de **limites de périmètre assumées**, pas de points en suspens : la
  place par élément n'est pas conservée en TOML ; la mise en page d'origine des commentaires
  d'éléments YAML n'est pas retrouvée (`- # …` du moteur) ; les solutions écartées sont listées dans
  la recherche et chiffrées dans le plan.
- Les noms de formats (YAML, TOML, JSON, HOCON) et de projets (NTConfig, BoostedYAML) sont des faits
  du domaine, pas des choix d'implémentation. FR-031 nomme `README.md` comme emplacement de la
  documentation : c'est un fait du dépôt, pas un détail d'implémentation.
