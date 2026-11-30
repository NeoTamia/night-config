# Feature Specification: Moteur de conversion remplaçable et synchronisation avec night-config d'origine

**Feature Branch**: `spec/001-serde-seam-upstream-sync` (depuis `dev`)

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: découpage de la feuille de route NTConfig (`NTConfig/docs/roadmap.md`, spec D). (1) Permettre de brancher un moteur de conversion objets ↔ configuration autre que celui de night-config (Gson, Jackson), sans perdre l'accès typé aux valeurs. (2) Reprendre les corrections du projet d'origine (désérialisation des records, TOML 1.1). (3) Vérifier par un test que le chargement YAML ne peut pas construire de types arbitraires. (4) Savoir à tout moment ce qui a été repris ou non du projet d'origine.

## Rôle de cette spec dans l'ensemble

La spec NTConfig `003-serialization-engines` (moteurs Gson et Jackson) dépend du point d'extension défini ici (User Story 1). Le reste de cette spec est indépendant de NTConfig mais en conditionne la fiabilité.

## Acteurs

- **Intégrateur** (NTConfig en premier lieu) : branche son propre moteur de conversion dans le fork.
- **Utilisateur du fork** : charge et sauvegarde des configurations (records, TOML, YAML).
- **Mainteneur du fork** : suit et reprend les évolutions du projet night-config d'origine.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Brancher un moteur de conversion alternatif (Priority: P1)

Un intégrateur fournit sa propre implémentation de la conversion objet → configuration et configuration → objet (par exemple basée sur Gson) et la donne au contexte de conversion attaché aux configurations. L'accès typé aux valeurs d'une configuration (lire ou écrire une valeur directement sous forme d'objet) utilise alors ce moteur. Le moteur actuel reste le défaut et le code existant continue de fonctionner sans modification.

**Why this priority**: Débloque les moteurs Gson et Jackson côté NTConfig. Aujourd'hui, les deux composants de conversion sont des classes concrètes non extensibles et le contexte n'accepte qu'eux.

**Independent Test**: Écrire, dans les tests, un moteur minimal qui convertit un objet simple ; le brancher dans un contexte ; vérifier que l'écriture puis la lecture typées passent par ce moteur et donnent l'objet d'origine. Exécuter la suite de tests existante sans modification : elle passe.

**Acceptance Scenarios**:

1. **Given** un moteur personnalisé branché dans le contexte de conversion, **When** une valeur est écrite puis relue de façon typée, **Then** les deux opérations passent par le moteur personnalisé.
2. **Given** du code existant qui crée le contexte avec les composants actuels, **When** il est recompilé contre la nouvelle version, **Then** il compile et se comporte à l'identique.
3. **Given** le contrat du point d'extension, **When** un intégrateur l'implémente, **Then** il n'a à fournir que les opérations de conversion (objet → configuration, configuration → objet existant, configuration → nouvel objet, configuration → record), sans mécanisme d'enregistrement propre au moteur actuel.
4. **Given** un moteur personnalisé qui rencontre une valeur invalide, **When** il signale l'erreur, **Then** il peut utiliser les mêmes types d'erreur que le moteur actuel (conversion et assertion), de sorte que l'appelant n'a qu'un type d'erreur à traiter.

---

### User Story 2 - Chargement YAML sûr, démontré par un test (Priority: P1)

Un utilisateur charge un fichier YAML non fiable (fourni par un tiers, téléchargé). Le chargement ne peut en aucun cas construire un objet d'une classe arbitraire, quel que soit le type de configuration de destination (avec ou sans commentaires).

**Why this priority**: Sécurité. Le projet d'origine a durci son chargement YAML ; le fork utilise une autre bibliothèque YAML et deux chemins de lecture distincts, dont celui utilisé par NTConfig. La sûreté doit être prouvée par un test, pas supposée.

**Independent Test**: Charger un fichier YAML contenant une étiquette demandant la construction d'une classe Java donnée, via chacun des deux chemins de lecture ; vérifier qu'aucune instance n'est créée.

**Acceptance Scenarios**:

1. **Given** un fichier YAML contenant une étiquette de construction de classe arbitraire, **When** il est chargé dans une configuration sans commentaires, **Then** aucune instance de la classe n'est créée et le comportement (échec ou valeur conservée sous forme de donnée brute) est celui documenté.
2. **Given** le même fichier, **When** il est chargé dans une configuration avec commentaires, **Then** le comportement est identique.
3. **Given** un fichier avec un grand nombre d'alias imbriqués (« bombe » d'alias), **When** il est chargé, **Then** le chargement échoue rapidement avec une erreur explicite.

---

### User Story 3 - Désérialisation des records corrigée (Priority: P2)

Un utilisateur désérialise une configuration vers un record. Les corrections apportées par le projet d'origine (cas de records qui échouaient, message d'erreur peu explicite) s'appliquent au fork.

**Why this priority**: Les records sont un mode de déclaration courant pour les configurations NTConfig ; les corrections existent déjà et touchent un seul fichier.

**Independent Test**: Exécuter sur le fork les tests de records ajoutés par le projet d'origine avec ces corrections.

**Acceptance Scenarios**:

1. **Given** les cas de records corrigés par le projet d'origine, **When** leurs tests sont exécutés sur le fork, **Then** ils passent.
2. **Given** une configuration incompatible avec le record cible, **When** la désérialisation échoue, **Then** le message identifie le record et le composant en cause.

---

### User Story 4 - TOML 1.1 (Priority: P2)

Un utilisateur lit et écrit des fichiers TOML utilisant les nouveautés de TOML 1.1 prises en charge par le projet d'origine.

**Why this priority**: Correction de conformité déjà disponible dans le projet d'origine ; reprise mécanique.

**Independent Test**: Exécuter sur le fork les tests TOML 1.1 ajoutés par le projet d'origine.

**Acceptance Scenarios**:

1. **Given** les fichiers de test TOML 1.1 du projet d'origine, **When** ils sont lus puis réécrits par le fork, **Then** les tests correspondants passent.
2. **Given** un fichier TOML 1.0 existant, **When** il est lu puis réécrit, **Then** le résultat est inchangé par rapport à la version précédente du fork.

---

### User Story 5 - Registre de synchronisation et alerte (Priority: P3)

Le mainteneur consulte un registre qui liste chaque modification du projet d'origine postérieure à la base du fork avec son statut : reprise (et où), à reprendre, ou écartée (avec la raison). Une vérification périodique le prévient lorsqu'une nouvelle modification apparaît dans le projet d'origine.

**Why this priority**: Évite de découvrir après coup des corrections manquées ; ne change rien pour les utilisateurs à court terme.

**Independent Test**: Comparer la liste des modifications du projet d'origine depuis la base du fork avec le registre : chacune a un statut. Déclencher manuellement la vérification périodique avec une modification non répertoriée : une notification est créée.

**Acceptance Scenarios**:

1. **Given** le registre, **When** le mainteneur le consulte, **Then** il y trouve la base du fork et chaque modification ultérieure du projet d'origine avec un statut.
2. **Given** une nouvelle modification dans le projet d'origine non présente dans le registre, **When** la vérification périodique s'exécute, **Then** une notification de suivi est créée, sans doublon lors des exécutions suivantes.
3. **Given** une modification reprise, **When** le mainteneur l'intègre, **Then** la procédure documentée (dont l'adaptation des noms de paquets) permet de la reprendre sans réécriture manuelle.

---

### Edge Cases

- Code tiers qui étendait ou référençait les classes concrètes de conversion : le point d'extension ne doit casser aucune signature publique existante.
- Moteur personnalisé qui ne gère pas les records : il doit pouvoir le signaler par une erreur explicite plutôt qu'un comportement silencieux.
- Correction du projet d'origine qui touche un fichier déjà fortement modifié dans le fork : statut « à reprendre » avec note de conflit plutôt que reprise partielle silencieuse.
- Modification du projet d'origine sans objet pour le fork (ex. durcissement d'une bibliothèque YAML que le fork n'utilise plus) : statut « écartée » avec la raison et, si pertinent, le test qui prouve que le fork n'est pas concerné.
- Fichier YAML commenté contenant une étiquette personnalisée légitime : comportement documenté identique sur les deux chemins de lecture.

## Requirements *(mandatory)*

### Functional Requirements

**Point d'extension**

- **FR-001**: Le fork DOIT définir un contrat d'écriture (objet → configuration) et un contrat de lecture (configuration → objet existant, → nouvel objet, → record), limités aux opérations de conversion.
- **FR-002**: Les composants de conversion actuels DOIVENT implémenter ces contrats sans changement de comportement.
- **FR-003**: Le contexte de conversion attaché aux configurations DOIT accepter n'importe quelle implémentation de ces contrats, en conservant les façons actuelles de le construire.
- **FR-004**: L'accès typé aux valeurs d'une configuration DOIT passer par les contrats du contexte, et donc par le moteur branché.
- **FR-005**: Les types d'erreur de conversion et d'assertion DOIVENT pouvoir être créés par un moteur externe.
- **FR-006**: Les contrats NE DOIVENT PAS exposer l'enregistrement de convertisseurs, d'adaptateurs de types ou de stratégies de nommage propres au moteur actuel.
- **FR-007**: Aucune signature publique existante NE DOIT être supprimée ou modifiée de façon incompatible.

**Sûreté YAML**

- **FR-010**: Un test DOIT démontrer, pour chacun des deux chemins de lecture YAML (configuration avec et sans commentaires), qu'aucune classe arbitraire n'est instanciée à partir d'une étiquette.
- **FR-011**: Le comportement face à une étiquette inconnue DOIT être documenté et identique sur les deux chemins.
- **FR-012**: Les limites existantes (nombre d'alias, clés dupliquées, clés récursives) DOIVENT être couvertes par des tests sur les deux chemins.

**Reprise des corrections**

- **FR-020**: Les corrections du projet d'origine concernant la désérialisation des records et le message d'erreur associé DOIVENT être reprises, avec leurs tests.
- **FR-021**: La prise en charge TOML 1.1 du projet d'origine DOIT être reprise, avec ses tests.
- **FR-022**: Les corrections de documentation du projet d'origine DOIVENT être reprises lorsqu'elles portent sur des fichiers existant dans le fork.

**Synchronisation**

- **FR-030**: Le fork DOIT contenir un registre de synchronisation indiquant la base du fork et, pour chaque modification ultérieure du projet d'origine, son statut (reprise, à reprendre, écartée) et une justification pour les modifications écartées.
- **FR-031**: Une procédure documentée DOIT permettre de reprendre une modification du projet d'origine en adaptant automatiquement les noms de paquets.
- **FR-032**: Une vérification périodique automatisée DOIT signaler les modifications du projet d'origine absentes du registre, sans créer de doublon.

### Key Entities

- **Contrat d'écriture / contrat de lecture** : opérations de conversion qu'un moteur doit fournir.
- **Contexte de conversion** : porté par les configurations, il détient le moteur d'écriture et le moteur de lecture actifs.
- **Registre de synchronisation** : base du fork + liste des modifications du projet d'origine avec statut et justification.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100 % de la suite de tests existante du fork passe sans modification après l'introduction du point d'extension.
- **SC-002**: Un moteur de conversion minimal se branche en implémentant au plus deux contrats, sans dépendre d'aucune classe interne du moteur actuel.
- **SC-003**: 0 instanciation de classe arbitraire sur l'ensemble des fichiers YAML malveillants de test, sur les deux chemins de lecture.
- **SC-004**: 100 % des tests records et TOML 1.1 repris du projet d'origine passent.
- **SC-005**: 100 % des modifications du projet d'origine postérieures à la base du fork ont un statut dans le registre.
- **SC-006**: Une nouvelle modification du projet d'origine est signalée au mainteneur dans les 7 jours suivant sa publication.

## Assumptions

- Le travail part de la branche `dev` du fork, qui a 10 commits d'avance sur `main` (nouveaux types pris en charge par la conversion : nombres de précision arbitraire, dates et heures, extraction de la validation des clés).
- Le projet d'origine est `TheElectronWill/night-config` ; la base du fork est le commit `a3f403b` (2025-08-08). Au moment de l'analyse, 14 modifications ultérieures existaient (records, TOML 1.1, durcissement YAML, documentation).
- Le durcissement YAML du projet d'origine vise une bibliothèque YAML que le fork n'utilise plus ; il est attendu qu'il soit « écarté » avec un test prouvant que le fork n'est pas concerné (US2), plutôt que porté tel quel.
- Le contexte de conversion, les adaptateurs de types et la stratégie de nommage sont propres au fork ; les composants de conversion concrets sont issus du projet d'origine mais divergent déjà, donc l'ajout du point d'extension n'augmente pas sensiblement le coût de synchronisation.
- La vérification périodique s'exécute sur l'hébergement Git du fork (tâche planifiée) et notifie via le suivi de tickets.

### Hors périmètre

- Revenir aux noms de paquets du projet d'origine (décision séparée, même si elle simplifierait les synchronisations).
- Changer le schéma de numérotation des versions du fork pour refléter la version d'origine (décision séparée).
- Les moteurs Gson et Jackson eux-mêmes (spec NTConfig `003-serialization-engines`).
- Toute modification de la spécification de configuration (`ConfigSpec`) du projet d'origine.
- Proposer le point d'extension au projet d'origine (souhaitable mais hors de ce périmètre).
