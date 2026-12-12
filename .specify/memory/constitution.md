# night-config (fork NeoTamia) Constitution

## Core Principles

### I. Divergence minimale avec le projet d'origine

Le fork suit `TheElectronWill/night-config`. Chaque modification de code issu du projet d'origine
coûte un conflit à chaque synchronisation.

- Une fonctionnalité propre au fork DOIT, autant que possible, être ajoutée dans de nouveaux
  fichiers plutôt qu'en modifiant des fichiers d'origine.
- Une modification d'un fichier d'origine DOIT être limitée au strict nécessaire et justifiée dans
  la spec ou la PR.
- Les fichiers propres au fork (contexte de conversion, adaptateurs de types, stratégie de nommage,
  configuration serde) peuvent évoluer librement.

### II. Registre de synchronisation tenu à jour

- Le dépôt DOIT contenir un registre indiquant la base du fork et, pour chaque modification du
  projet d'origine postérieure, son statut : reprise, à reprendre ou écartée (avec la raison).
- Une modification du projet d'origine écartée parce que le fork n'est pas concerné DOIT, lorsque
  c'est vérifiable, être accompagnée d'un test qui le prouve.
- La reprise d'une modification d'origine DOIT suivre la procédure documentée d'adaptation des noms
  de paquets.

### III. Compatibilité de l'API publique

- Aucune signature publique existante NE DOIT être supprimée ou modifiée de façon incompatible hors
  d'une version majeure ; la vérification de compatibilité binaire (japicmp) fait foi.
- Les points d'extension ajoutés DOIVENT se limiter au contrat nécessaire et ne pas exposer les
  mécanismes internes du moteur par défaut.

### IV. Lecture sûre des données non fiables

- Aucun format NE DOIT pouvoir instancier une classe arbitraire à partir du contenu d'un fichier.
- Chaque chemin de lecture d'un format (avec et sans commentaires) DOIT être couvert par des tests
  de sûreté : étiquettes de type, alias en masse, clés dupliquées ou récursives.
- La sûreté se prouve par un test, jamais par une lecture du code.

### V. Tests d'abord (NON NÉGOCIABLE)

- Un comportement nouveau commence par un test qui échoue (JUnit Platform).
- Chaque bug corrigé DOIT avoir un test de régression.
- Les tests repris du projet d'origine DOIVENT être conservés et passer.

## Contraintes techniques

- Version Java fixée par le plugin de convention `night-config-lib` ; tout changement de version
  cible est une décision explicite (impact sur les consommateurs). Projet Gradle multi-module (`core`, `json`, `toml`, `yaml`,
  `hocon`, modules de test).
- Style de code : `Coding Style.md` (UTF-8, LF, tabulations, lignes de 100 caractères) ; le style du
  code existant fait référence.
- Annotations de nullabilité JetBrains sur l'API publique ; Javadoc sur toute API publique ajoutée.
- Toute dépendance nouvelle DOIT être justifiée et ne pas imposer de dépendance transitive aux
  consommateurs qui n'en ont pas besoin.

## Flux de développement

- Les branches partent de `dev` ; une branche par spec ou par correctif ; commits conventionnels ;
  versions et changelog produits par release-please.
- Les specs vivent dans `specs/`. La feuille de route qui relie night-config, NTSchema et NTConfig
  est `NTConfig/docs/roadmap.md`.
- Un changement utile au projet d'origine (ex. point d'extension) DEVRAIT lui être proposé, pour
  réduire durablement la divergence.

## Governance

Cette constitution prime sur les autres pratiques du dépôt. Toute spec, tout plan et toute revue
DOIVENT vérifier leur conformité ; un écart DOIT être justifié dans la section « Complexity
Tracking » du plan.

Amendement : modification de ce fichier par une PR dédiée, avec mise à jour de la version selon
SemVer (MAJOR : principe retiré ou redéfini de façon incompatible ; MINOR : principe ou section
ajouté, ou règle notablement étendue ; PATCH : clarification).

**Version**: 1.0.0 | **Ratified**: 2026-12-01 | **Last Amended**: 2026-12-01
