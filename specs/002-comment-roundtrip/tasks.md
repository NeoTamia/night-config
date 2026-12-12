# Tasks: Conservation des commentaires YAML et TOML à l'aller-retour

**Input** : documents de conception de `/specs/002-comment-roundtrip/`

**Prerequisites** : [plan.md](plan.md) (obligatoire), [spec.md](spec.md) (obligatoire, histoires
utilisateur), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/),
[quickstart.md](quickstart.md), `.specify/memory/constitution.md`

**Tests** : obligatoires. La constitution (principe V) et le plan (§ « Ordre de réalisation »,
étape 1) imposent les tests d'abord, et SC-001 à SC-005 portent sur le corpus. Chaque tâche de test
est écrite et échoue avant la tâche d'implémentation qu'elle couvre.

**Organization** : les tâches sont groupées par histoire utilisateur, dans l'ordre de priorité de
[spec.md](spec.md), pour que chaque histoire reste implémentable et testable seule.

## Format : `[ID] [P?] [Story] Description`

- **[P]** : peut tourner en parallèle (fichiers différents, aucune dépendance sur une tâche non finie)
- **[Story]** : histoire utilisateur de [spec.md](spec.md) (US1 à US5). Les phases Setup, Foundational
  et Polish n'en portent pas.
- Chaque description donne le chemin de fichier exact, à la racine du dépôt.

## Path Conventions

Dépôt Gradle multi-module (`settings.gradle.kts`) : `core/`, `yaml/`, `toml/`, `hocon/`, `json/`,
`test-shared/`, `test-multiple/`. Un source set par module, paquet
`re.neotamia.nightconfig.<module>`. Le corpus de référence partagé va dans
`test-shared/src/main/resources/comments/` ([contracts/format-rules.md](contracts/format-rules.md) § 1) ;
`yaml`, `toml`, `core` et `test-multiple` ont déjà `testImplementation(project(":test-shared"))`.

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose** : base verte et échafaudage du corpus, communs à tous les formats.

- [X] T001 Vérifier la base de travail avant toute modification : JDK 21 actif, `./gradlew test-everything` et `./gradlew japicmp` verts sur la branche courante, tâche `japicmp` présente dans `build.gradle.kts` (prérequis de [quickstart.md](quickstart.md) et de SC-004)
  - _Note : la base n'est pas verte avant modification, et ce n'est pas dû à cette spec : `TomlWriterTest.writeCategoryAndValueComments` échoue (espacement des en-têtes, PR amont #20 / US1), `:test-multiple:test` a 12 échecs `StandardTomlTests` (`invalid/…`) et `japicmp` ne peut pas tourner sans le correctif de la spec 001. Mesuré avant toute modification ; voir T048._
  - _Vérifié sur `feat/002-comment-roundtrip-formats` (depuis `origin/dev`, spec 001 et PR #20 fusionnées) : JDK 21 (Corretto 21.0.11), `./gradlew test-everything japicmp --continue` BUILD SUCCESSFUL. Comptes : `core` 382 tests, `yaml` 109 (15 ignorés), `toml` 82 (18 ignorés), `json` 25, `hocon` 11, `test-multiple` 1797, 0 échec ; `japicmp` passe. La base est donc verte ici._
- [X] T002 Créer l'échafaudage du corpus : répertoire `test-shared/src/main/resources/comments/` et chargeur `test-shared/src/main/java/re/neotamia/sharedtests/CommentCorpus.java` rendant, pour un nom de cas et une extension, le texte d'entrée et le texte attendu (convention `X.<ext>` / `X.expected.<ext>` de [contracts/format-rules.md](contracts/format-rules.md) § 1) ; aucune dépendance JUnit dans ce module

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose** : types de mise en page et plomberie de `core`, sans lesquels aucune histoire ne démarre.

**⚠️ CRITICAL** : aucune histoire utilisateur ne commence avant la fin de cette phase.

- [X] T003 [P] Créer l'énumération `CommentPosition` (`BEFORE`, `INLINE`, `AFTER`) dans `core/src/main/java/re/neotamia/nightconfig/core/CommentPosition.java`
- [X] T004 [P] Créer l'énumération `CommentTarget` (`KEY`, `VALUE`) dans `core/src/main/java/re/neotamia/nightconfig/core/CommentTarget.java`
- [X] T005 Créer `UnmodifiableListComments` avec son record imbriqué `ListFingerprint` (`of(List<?>)`, `matches(List<?>)`) dans `core/src/main/java/re/neotamia/nightconfig/core/UnmodifiableListComments.java`, en implémentant les champs contraints `data-model.md` § 3 `UnmodifiableListComments.above` (multi-ligne), `data-model.md` § 3 `UnmodifiableListComments.inline` (une ligne) et `data-model.md` § 3 `UnmodifiableListComments.fingerprint` (notée à la lecture, recopiée telle quelle, jamais recalculée par la bibliothèque)
- [X] T006 Créer `ListComments` dans `core/src/main/java/re/neotamia/nightconfig/core/ListComments.java` (`setAbove`, `setInline`, `setFingerprint`, `clear` ; `null` ou vide supprime et rend l'ancienne valeur, contrat [comment-layout-api](contracts/comment-layout-api.md) § 3)
- [X] T007 Créer `UnmodifiableCommentLayout` dans `core/src/main/java/re/neotamia/nightconfig/core/UnmodifiableCommentLayout.java`, en respectant `data-model.md` § 1 (l'en-tête et le commentaire avant la clé ne sont **pas** dans la mise en page : ils restent `getHeaderComment` et `commentMap`), `data-model.md` § 2 `CommentLayout.footer` (lu par `getFooterComment`) et `data-model.md` § 2 `CommentLayout.blankLinesBeforeFooter`
- [X] T008 Créer `CommentLayout` dans `core/src/main/java/re/neotamia/nightconfig/core/CommentLayout.java`, en implémentant les champs contraints `data-model.md` § 2 `CommentLayout.inlineKey` (une seule ligne), `data-model.md` § 2 `CommentLayout.afterKey` (multi-ligne), `data-model.md` § 2 `CommentLayout.beforeValue` (multi-ligne, cible du repli des commentaires d'éléments), `data-model.md` § 2 `CommentLayout.inlineValue` (une seule ligne), `data-model.md` § 2 `CommentLayout.afterValue` (multi-ligne), `data-model.md` § 2 `CommentLayout.listComments` (clé directe → `ListComments`), `data-model.md` § 2 `CommentLayout.blankLinesBefore` (≥ 0, 0 n'est pas stocké), ainsi que `removeEntry`, `removeListComments` et `clear`
- [X] T009 [P] Écrire `CommentLayoutTest` (rouge) dans `core/src/test/java/re/neotamia/nightconfig/core/CommentLayoutTest.java` : L3 (un `INLINE` multi-ligne est refusé par `IllegalArgumentException`, `BEFORE` et `AFTER` l'acceptent), les six positions sont indépendantes deux à deux, `blankLinesBefore` à 0 n'est pas stocké et `isEmpty` le reflète ; le couple `(KEY, BEFORE)` est refusé par `IllegalArgumentException` ([contracts/comment-layout-api.md](contracts/comment-layout-api.md) § 3)
- [X] T010 Implémenter `SimpleCommentLayout` dans `core/src/main/java/re/neotamia/nightconfig/core/SimpleCommentLayout.java` (cartes concurrentes quand la configuration l'est, `data-model.md` § 2) ; refuser `(KEY, BEFORE)`, qui reste le commentaire de `getComment` de la configuration ([contracts/comment-layout-api.md](contracts/comment-layout-api.md) § 3)
- [X] T011 [P] Ajouter la méthode par défaut `getCommentLayout()` à `core/src/main/java/re/neotamia/nightconfig/core/UnmodifiableCommentedConfig.java` (rend `null`) et la surcharge covariante dans `core/src/main/java/re/neotamia/nightconfig/core/CommentedConfig.java`, y compris la vue `unmodifiable()` déléguée ([comment-layout-api](contracts/comment-layout-api.md) § 2)
- [X] T012 Porter la mise en page dans `core/src/main/java/re/neotamia/nightconfig/core/AbstractCommentedConfig.java` : `remove(path)` et `clear()` retirent la mise en page des entrées supprimées, `clearComments()` la vide récursivement, `set` la conserve (L2 et cycle de vie de `data-model.md` § 2 ; `core/src/main/java/re/neotamia/nightconfig/core/SimpleCommentedConfig.java` en hérite)
- [X] T013 Écrire le test de délégation (rouge) dans `core/src/test/java/re/neotamia/nightconfig/core/CommentLayoutDelegationTest.java` : chaque implémentation et enveloppe de `core` rend une mise en page qui reflète les écritures faites par une autre vue sur la même configuration, et une vue non modifiable rend une vue non modifiable ([comment-layout-api](contracts/comment-layout-api.md) § 6)
- [X] T014 [P] Déléguer `getCommentLayout()` dans `core/src/main/java/re/neotamia/nightconfig/core/concurrent/StampedConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/concurrent/SynchronizedConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/conversion/AbstractConvertedCommentedConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/conversion/ConvertedCommentedConfig.java` et `core/src/main/java/re/neotamia/nightconfig/core/conversion/ConvertedCommentedFileConfig.java`
- [X] T015 [P] Déléguer `getCommentLayout()` dans `core/src/main/java/re/neotamia/nightconfig/core/file/AsyncFileConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/file/AutoreloadFileConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/file/AutosaveCommentedFileConfig.java`, `core/src/main/java/re/neotamia/nightconfig/core/file/CheckedCommentedFileConfig.java` et `core/src/main/java/re/neotamia/nightconfig/core/file/SyncFileConfig.java`
- [X] T016 [P] Déléguer `getCommentLayout()` dans `core/src/main/java/re/neotamia/nightconfig/core/utils/CommentedConfigWrapper.java`, `core/src/main/java/re/neotamia/nightconfig/core/utils/ConcurrentCommentedConfigWrapper.java`, `core/src/main/java/re/neotamia/nightconfig/core/utils/FakeCommentedConfig.java` et `core/src/main/java/re/neotamia/nightconfig/core/utils/FakeUnmodifiableCommentedConfig.java`

**Checkpoint** : les types de mise en page existent, toutes les vues les délèguent, le test de
délégation passe. Les histoires peuvent démarrer.

---

## Phase 3: User Story 1 - Commentaires au-dessus et en fin de ligne conservés (Priority: P1) 🎯 MVP

**Goal** : chaque commentaire au-dessus d'une clé et en fin de ligne (de la clé comme de la valeur)
revient à sa place, avec le même texte, en YAML et en TOML ; les positions jumelles de TOML sont
écrites l'une après l'autre et relues fusionnées.

**Independent Test** : `./gradlew :yaml:test --tests '*CommentRoundTripTest*'` et
`./gradlew :toml:test --tests '*CommentRoundTripTest*'` sur les cas `above-inline`,
`key-value-positions`, `multiline-values` et `inline-collections` : écriture de la lecture identique
au fichier attendu, seconde écriture identique à la première, chaque position relue séparément par
l'API.

### Tests for User Story 1 ⚠️

> **NOTE: écrire ces tests d'abord, les vérifier rouges avant toute implémentation**

- [X] T017 [P] [US1] Ajouter les entrées et fichiers attendus YAML du corpus pour `above-inline`, `key-value-positions`, `multiline-values` et `inline-collections` dans `test-shared/src/main/resources/comments/` (`above-inline.yaml`, `above-inline.expected.yaml`, idem pour les trois autres) ; `above-inline` commence par un bloc collé à la première clé, sans ligne vide (Q4, ce n'est pas un en-tête) ; multi-lignes, `#` et espaces intérieures inclus ([contracts/format-rules.md](contracts/format-rules.md) § 1)
  - _Note : les quatre cas sont activés et verts dans `CommentRoundTripTest` YAML (`écrire(lire(X)) == X.expected` et stabilité). `multiline-values.yaml` a perdu la ligne vide placée juste après le bloc `folded:` : le moteur la compte dans le scalaire de bloc, elle ne peut donc pas revenir, et R4/Q3 ne la voit pas._
- [X] T018 [P] [US1] Ajouter les entrées et fichiers attendus TOML des quatre mêmes cas dans `test-shared/src/main/resources/comments/` (`*.toml`, `*.expected.toml`), le fichier attendu de `key-value-positions` montrant la fusion des positions jumelles ([contracts/format-rules.md](contracts/format-rules.md) § 1 et § 4)
  - _Note : les quatre cas TOML sont activés et verts dans `CommentRoundTripTest` (`écrire(lire(X)) == X.expected` et stabilité) ; `key-value-positions.expected.toml` montre les positions jumelles écrites l'une après l'autre puis relues fusionnées._
- [X] T019 [US1] Écrire `CommentRoundTripTest` YAML (rouge) dans `yaml/src/test/java/re/neotamia/nightconfig/yaml/CommentRoundTripTest.java` : `écrire(lire(X)) == X.expected` caractère par caractère, `écrire(lire(X.expected)) == X.expected` (FR-013), présence de chaque position vérifiée par l'API de la mise en page, en-tête compté une seule fois (SC-001 à SC-003)
  - _Note : `@Disabled` retiré, les neuf tests sont verts. L'assertion sur le commentaire de `first` du cas `above-inline` attend les deux lignes du bloc collé à la clé (« before the first key\non two lines ») : le fichier attendu les écrit toutes les deux, une seule ligne était une erreur du test._
- [X] T020 [US1] Écrire `CommentRoundTripTest` TOML (rouge) dans `toml/src/test/java/re/neotamia/nightconfig/toml/CommentRoundTripTest.java` avec les mêmes assertions, plus celle de la relecture fusionnée des positions jumelles
  - _Note : `@Disabled` retiré, les neuf cas et `lists-changed` sont verts._
- [X] T021 [P] [US1] Ajouter les tests de régression TOML dans `toml/src/test/java/re/neotamia/nightconfig/toml/TomlParserTest.java` et `toml/src/test/java/re/neotamia/nightconfig/toml/TomlWriterTest.java` : le commentaire de fin de ligne n'est plus fusionné avec celui du dessus, l'espace parasite `#  above a` disparaît (FR-012), les caractères de contrôle restent refusés par `TomlParser.setComment` (`data-model.md` § 5)
  - _Note : les quatre tests sont activés et verts : `testTheEndOfLineCommentIsNotMergedWithTheOneAbove` passe avec la fin de ligne de T026 et l'écriture de T027, les trois autres passaient déjà._
- [X] T022 [P] [US1] Ajouter le test de régression YAML du commentaire de fin de ligne perdu dans `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlWriterCommentsTest.java`
  - _Note : `@Disabled` retiré, vert : `a: 1 # inline a` revient depuis la position « en fin de ligne de la valeur »._

### Implementation for User Story 1

- [X] T023 [US1] Créer `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlCommentEvents.java` : traduction de chaque position de la mise en page en `CommentEvent(BLOCK)` ou `CommentEvent(IN_LINE)`, avec repli en bloc au-dessus quand un `IN_LINE` ne peut pas être écrit à sa place (research R5)
  - _Note : `YamlCommentEvents` écrit un `CommentEvent(BLOCK)` par ligne, un `CommentEvent(IN_LINE)` pour une ligne, et replie en lignes de bloc un `IN_LINE` de plusieurs lignes._
- [X] T024 [US1] Attribuer les positions à la lecture YAML dans `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` (research R4) : `data-model.md` § 2 `CommentLayout.inlineKey` depuis `inLineComments` du nœud de la clé, `data-model.md` § 2 `CommentLayout.afterKey` depuis `endComments` de la clé, `data-model.md` § 2 `CommentLayout.beforeValue` depuis `blockComments` de la valeur, `data-model.md` § 2 `CommentLayout.inlineValue` depuis `inLineComments` de la valeur, `data-model.md` § 2 `CommentLayout.afterValue` depuis `endComments` de la valeur ; aucune position fusionnée (FR-001, FR-010) et texte gardé après `#` et une espace facultative (FR-012, le découpage `trim()` actuel disparaît)
  - _Note : fait dans `YamlParser` ; les positions de valeur ne sont pas lues pour une entrée dont la valeur est une section (FR-005), et le commentaire de fin de ligne d'une collection reste lu sur le nœud de la valeur (cas `inline-collections`)._
- [X] T025 [US1] Écrire les six positions dans `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlWriter.java` via `YamlCommentEvents` (FR-011) ; ne rien écrire aux positions `(VALUE, *)` quand la valeur est une section (FR-005)
  - _Note : `YamlWriter` produit les événements lui-même (`Emitter`), avec le repli au-dessus de la clé décrit en § 3 ; le texte est gardé après `#` et une espace facultative, et les espaces de fin de ligne sont retirées._
- [X] T026 [US1] Attribuer les positions à la lecture TOML dans `toml/src/main/java/re/neotamia/nightconfig/toml/TableParser.java` et `toml/src/main/java/re/neotamia/nightconfig/toml/TomlParser.java` (research R6) : le commentaire qui suit la valeur sur la même ligne va en fin de ligne de la valeur et non dans les commentaires du dessus, `[table] # …` va en fin de ligne de la clé, le texte est conservé après `#` et une espace facultative (FR-012)
  - _Note : fait ; la fin de ligne d'une entrée simple va en fin de ligne de la valeur, celle d'un `[table] # …` en fin de ligne de la clé, le texte est gardé après `#` et une espace facultative._
- [X] T027 [US1] Écrire les positions en fin de ligne et les positions jumelles dans `toml/src/main/java/re/neotamia/nightconfig/toml/TableWriter.java` et `toml/src/main/java/re/neotamia/nightconfig/toml/TomlWriter.java` : clé puis valeur sur la même ligne, dans cet ordre, sans perte de texte (L5 et `data-model.md` § 6)
  - _Note : fait ; les positions jumelles sont écrites clé puis valeur sur la même ligne, et le commentaire d'une valeur qui devient un `[table]` passe sur la ligne de l'en-tête._

**Checkpoint** : US1 est fonctionnelle et testable seule ; c'est le MVP.

---

## Phase 4: User Story 2 - En-tête du fichier distinct du premier commentaire (Priority: P1)

**Goal** : un bloc de commentaires en tête suivi d'une ligne vide est l'en-tête, écrit une seule fois,
et n'est plus attribué à la première entrée ; sans ligne vide, il appartient à la première clé.

**Independent Test** : `./gradlew :yaml:test --tests '*YamlHeaderCommentTest*'` et
`./gradlew :toml:test --tests '*TomlHeaderCommentTest*'`, plus le cas `header` du corpus : l'en-tête
apparaît exactement une fois et le commentaire de la première clé reste le sien.

### Tests for User Story 2 ⚠️

- [X] T028 [P] [US2] Ajouter les entrées et fichiers attendus YAML du cas `header` dans `test-shared/src/main/resources/comments/` (`header.yaml`, `header.expected.yaml` : en-tête, ligne vide, clé commentée ; le bloc collé sans ligne vide est dans `above-inline`, T017, [contracts/format-rules.md](contracts/format-rules.md) § 1)
  - _Note : les deux fichiers existent et le cas passe dans `CommentRoundTripTest` YAML (en-tête écrit une fois, commentaire de la première clé séparé)._
- [X] T029 [P] [US2] Ajouter les entrées et fichiers attendus TOML du cas `header` dans `test-shared/src/main/resources/comments/` (`header.toml`, `header.expected.toml`)
  - _Note : les deux fichiers existent et le cas passe dans `CommentRoundTripTest` TOML._
- [X] T030 [US2] Étendre `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlHeaderCommentTest.java` (rouge) : en-tête et commentaire de la première clé distincts à la lecture, en-tête écrit une seule fois suivi d'une ligne vide, bloc sans ligne vide = commentaire de la première clé et pas d'en-tête
  - _Note : la PR amont #20 les avait déjà écrits et implémentés ; les trois tests sont activés (l'`@Disabled` est retiré) et verts : en-tête et commentaire de la première clé distincts, en-tête écrit une fois suivi d'une ligne vide, bloc sans ligne vide attribué à la première clé. Rien à réimplémenter._
- [X] T031 [US2] Étendre `toml/src/test/java/re/neotamia/nightconfig/toml/TomlHeaderCommentTest.java` (rouge) avec les mêmes trois cas
  - _Note : la PR amont #20 les avait déjà écrits et implémentés ; les trois tests sont activés (l'`@Disabled` est retiré) et verts, avec les mêmes trois cas qu'en YAML._

### Implementation for User Story 2

- [X] T032 [US2] Appliquer la règle de l'en-tête en YAML dans `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` (les lignes `BLOCK` avant le premier `BLANK_LINE` de la première clé, qui ne sont donc plus aussi le commentaire de cette clé) et l'écrire une seule fois dans `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlWriter.java`, suivi d'un `CommentEvent(BLANK_LINE)` (`data-model.md` § 1 ligne « En-tête », FR-003, Q4)
  - _Note : déjà fait par la PR amont #20 (`parseFileHeader` retire le bloc et la ligne vide du commentaire de la première clé, l'écrivain écrit l'en-tête une fois puis une ligne vide) ; `YamlHeaderCommentTest` est activé et vert (T030). La production d'événements de T025 devra conserver ce comportement._
- [X] T033 [US2] Corriger l'en-tête TOML : dans `toml/src/main/java/re/neotamia/nightconfig/toml/TomlParser.java`, `parseHeaderComment` n'attribue plus le bloc à la première entrée, et `toml/src/main/java/re/neotamia/nightconfig/toml/TomlWriter.java` l'écrit une fois suivi d'une ligne vide (FR-003, Q4)
  - _Note : déjà fait par la PR amont #20 ; `TomlHeaderCommentTest` est activé et vert (T031). L'écrivain écrit l'en-tête une fois puis une ligne vide, et `parseFileHeader` ne l'attribue plus à la première entrée._

**Checkpoint** : US1 et US2 fonctionnent indépendamment, chacune testable seule.

---

## Phase 5: User Story 3 - Commentaires de fin de section et de fin de fichier (Priority: P2)

**Goal** : les commentaires après la dernière entrée d'une section et à la fin du fichier survivent à
la réécriture, à leur place, y compris quand toutes les entrées de la section ont été supprimées ; le
nombre de lignes vides avant chaque entrée et chaque pied est conservé ; en TOML, la règle de la ligne
vide départage un pied de table de l'en-tête suivant.

**Independent Test** : `./gradlew :yaml:test --tests '*CommentRoundTripTest*'` et
`./gradlew :toml:test --tests '*CommentRoundTripTest*'` sur les cas `footers`, `blank-lines` et
`toml-merge` ; plus le test de la section vidée par programme dont le pied est toujours écrit.

### Tests for User Story 3 ⚠️

- [X] T034 [P] [US3] Ajouter les entrées et fichiers attendus YAML du cas `footers` dans `test-shared/src/main/resources/comments/` (`footers.yaml`, `footers.expected.yaml`) : pieds de sections imbriquées sur deux niveaux, pied de racine, section dont le pied suit des sous-sections
  - _Note : activé et vert dans `CommentRoundTripTest` YAML (pieds de sections imbriquées sur deux niveaux, pied de racine)._
- [X] T035 [P] [US3] Ajouter les entrées et fichiers attendus YAML du cas `blank-lines` dans `test-shared/src/main/resources/comments/` (`blank-lines.yaml`, `blank-lines.expected.yaml`, Q3)
  - _Note : activé et vert dans `CommentRoundTripTest` YAML, y compris `getBlankLinesBefore` et `getBlankLinesBeforeFooter`._
- [X] T036 [P] [US3] Ajouter les entrées et fichiers attendus TOML des cas `footers` et `blank-lines` dans `test-shared/src/main/resources/comments/` (`footers.toml`, `footers.expected.toml`, `blank-lines.toml`, `blank-lines.expected.toml`)
  - _Note : les deux cas sont verts : le pied d'une table qui a des sous-tables suit sa dernière entrée simple, puis une ligne vide le sépare du premier en-tête de sous-table, et le pied de la racine vient après toutes les tables en colonne 0._
- [X] T037 [P] [US3] Ajouter les entrées et fichiers attendus TOML du cas `toml-merge` dans `test-shared/src/main/resources/comments/` (`toml-merge.toml`, `toml-merge.expected.toml`) : `key = value # …`, `[table] # …`, commentaires après une entrée séparés ou non de l'en-tête suivant par une ligne vide (`data-model.md` § 6)
  - _Note : le cas est vert : les positions jumelles de la fin de ligne et des lignes après l'entrée, et le partage pied de table / pied de racine à la fin du fichier._
- [X] T038 [US3] Étendre les tests de pied et de lignes vides (rouge) dans `yaml/src/test/java/re/neotamia/nightconfig/yaml/CommentRoundTripTest.java` et `toml/src/test/java/re/neotamia/nightconfig/toml/CommentRoundTripTest.java`, et ajouter dans `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlParserTest.java` le cas d'une section dont toutes les entrées ont été supprimées par programme et dont le pied est toujours écrit (US3 scénario 3)
  - _Note : étendu et vert des deux côtés ; le cas YAML de la section vidée par programme est dans `YamlParserTest.testTheFooterOfAnEmptiedSectionIsKeptButNotWritten`._

### Implementation for User Story 3

- [X] T039 [US3] Attribuer le pied et les lignes vides à la lecture YAML dans `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` : lignes `BLOCK` de colonne supérieure à la clé qui les porte (section déduite de l'indentation), `endComments` de la racine répartis de même, comptage des `BLANK_LINE` de tête (research R4) — `data-model.md` § 2 `CommentLayout.footer`, `data-model.md` § 2 `CommentLayout.blankLinesBeforeFooter`, `data-model.md` § 2 `CommentLayout.blankLinesBefore`
  - _Note : fait ; une ligne de commentaire dont la colonne est celle des clés d'une section est le pied de cette section, les `endComments` de la racine sont répartis de la même manière, et les `BLANK_LINE` de tête sont comptées._
- [X] T040 [US3] Écrire le pied et les lignes vides en YAML dans `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlWriter.java` : `CommentEvent(BLOCK)` juste avant le `MappingEndEvent` de la section, à chaque niveau, et autant de `CommentEvent(BLANK_LINE)` que mémorisé (research R5, FR-002, FR-015)
  - _Note : fait ; le pied est écrit juste avant le `MappingEndEvent` de sa section, et une section vide n'a pas de ligne à lui._
- [X] T041 [US3] Attribuer le pied à la lecture TOML dans `toml/src/main/java/re/neotamia/nightconfig/toml/TomlParser.java` et `toml/src/main/java/re/neotamia/nightconfig/toml/TableParser.java` : la partie séparée de l'en-tête de table suivant par une ligne vide est le pied de la table qui se termine, la partie collée est le commentaire au-dessus de cette table, le reste à la fin du fichier est le pied de la racine (research R6)
  - _Note : fait ; le partage entre le pied de la table qui se termine et le commentaire au-dessus de l'en-tête suivant suit la ligne vide, et à la fin du fichier les lignes indentées ou collées à la dernière entrée sont le pied de la dernière table, une ligne en colonne 0 après une ligne vide ouvrant le pied de la racine (voir la précision de `contracts/format-rules.md` § 4)._
- [X] T042 [US3] Écrire le pied et les lignes vides en TOML dans `toml/src/main/java/re/neotamia/nightconfig/toml/TableWriter.java` et `toml/src/main/java/re/neotamia/nightconfig/toml/TomlWriter.java` : après les entrées (clé puis valeur), ligne vide obligatoire avant l'en-tête de table suivant, pied de la racine après toutes les tables (research R7)
  - _Note : fait ; ligne vide obligatoire avant l'en-tête suivant, pied d'une table à son indentation, pied de la racine après toutes les tables en colonne 0 avec au moins une ligne vide devant lui quand une table le précède._
- [X] T043 [P] [US3] Ajouter dans `toml/src/test/java/re/neotamia/nightconfig/toml/TomlWriterTest.java` le test de régression de la ligne vide obligatoire entre un pied de table et l'en-tête suivant, et de la stabilité à la seconde écriture (FR-013)
  - _Note : `testABlankLineSeparatesTheFooterOfATableFromTheNextHeader` est activé et vert (ligne vide obligatoire, stabilité à la seconde écriture)._

**Checkpoint** : US1, US2 et US3 fonctionnent indépendamment.

---

## Phase 6: User Story 4 - Accès programmatique pour l'intégrateur (Priority: P2)

**Goal** : NTConfig peut recopier tous les commentaires (six positions, pied, en-tête, fin de fichier,
commentaires par élément et empreinte) d'un arbre vers un autre, et déplacer ceux d'une entrée avec
elle ; une implémentation tierce existante compile toujours.

**Independent Test** : `./gradlew :core:test --tests '*ConfigCommentsTest*' --tests '*ThirdPartyCommentedConfigTest*'`
et `./gradlew :test-multiple:test --tests '*CommentCopyTest*'` ; `./gradlew japicmp` sans exclusion
nouvelle.

### Tests for User Story 4 ⚠️

- [X] T044 [P] [US4] Écrire `ConfigCommentsTest` (rouge) dans `core/src/test/java/re/neotamia/nightconfig/core/ConfigCommentsTest.java` : `copyAll` recopie en-tête, avant la clé, six positions, lignes vides, pieds et commentaires par élément avec leur empreinte (C1, L9), ne crée aucune entrée et ne remplace aucune valeur (C2), se rabat sur avant la clé et l'en-tête quand la mise en page manque (C3) ; `move` déplace toutes les positions ; les raccourcis par chemin descendent dans les sous-sections ; `getComment` / `setComment` avec `(KEY, BEFORE)` lisent et écrivent le commentaire de `getComment` / `setComment` de la configuration
- [X] T045 [P] [US4] Écrire `ThirdPartyCommentedConfigTest` (rouge) dans `core/src/test/java/re/neotamia/nightconfig/core/ThirdPartyCommentedConfigTest.java` : une implémentation tierce minimale de `CommentedConfig` sans `getCommentLayout` compile et rend `null`, et `ConfigComments.copyAll` vers elle copie les commentaires avant la clé ([comment-layout-api](contracts/comment-layout-api.md) § 6)

### Implementation for User Story 4

- [X] T046 [US4] Implémenter `core/src/main/java/re/neotamia/nightconfig/core/ConfigComments.java` : `copyAll`, `move`, `getComment` / `setComment` par chemin (`List<String>` et `"a.b.c"`), récursifs, avec les surcharges `(CommentTarget, CommentPosition)` du contrat § 4 (FR-021, FR-022, R2) ; `(KEY, BEFORE)` est traduit en `getComment` / `setComment` de la configuration ([contracts/comment-layout-api.md](contracts/comment-layout-api.md) § 3)
- [X] T047 [US4] Écrire `test-multiple/src/test/java/CommentCopyTest.java` : lire un fichier du corpus, reconstruire une configuration vide de même forme, `ConfigComments.copyAll`, réécrire, comparer au fichier attendu, sans jamais relire le texte du fichier (SC-005, [quickstart.md](quickstart.md) § 2)
  - _Note : le test lit chaque cas du corpus, reconstruit une configuration de même forme sans aucun commentaire, copie avec `ConfigComments.copyAll` et compare le texte écrit au fichier attendu ; les cas posés par programme (`list-positions`, `section-positions`) en sont exclus, leur mise en page n'étant pas celle du fichier lu (elle est couverte par `ConfigCommentsTest`, T044)._
- [X] T048 [US4] Lancer `./gradlew japicmp` et n'ajouter aucune exclusion dans `build.gradle.kts` : uniquement des ajouts (méthodes par défaut, types nouveaux) et le cas `METHOD_NEW_DEFAULT` déjà exclu (FR-023, [comment-layout-api](contracts/comment-layout-api.md) § 5)
  - _Note : `./gradlew japicmp` passe sans exclusion ajoutée : la spec n'ajoute que des types et des méthodes par défaut._

**Checkpoint** : l'intégrateur dispose des opérations de copie et de déplacement, la compatibilité est
vérifiée.

---

## Phase 7: User Story 5 - Commentaires des éléments de liste (Priority: P3)

**Goal** : en YAML, chaque élément d'une liste inchangée garde son commentaire au-dessus et en fin de
ligne, par index, dans la mise en page du moteur ; si la liste a changé, les commentaires sont repliés
au-dessus de la clé de l'entrée, sans perte de texte ; en TOML, ils sont toujours repliés et les listes
restent en ligne.

**Independent Test** : `./gradlew :yaml:test --tests '*CommentRoundTripTest*'` et
`./gradlew :toml:test --tests '*CommentRoundTripTest*'` sur les cas `lists`, `lists-changed`,
`list-positions` et `section-positions`, plus `core` sur `ListCommentsTest` : commentaires par index
retrouvés quand la liste n'a pas changé, repli sans perte de texte sinon, seconde écriture identique.

### Tests for User Story 5 ⚠️

- [X] T049 [P] [US5] Ajouter les entrées et fichiers attendus YAML du cas `lists` dans `test-shared/src/main/resources/comments/` (`lists.yaml`, `lists.expected.yaml`) : le fichier attendu garde les commentaires **par élément** dans la mise en page du moteur (`- # …`, valeur sur la ligne suivante, [contracts/format-rules.md](contracts/format-rules.md) § 1)
  - _Note : activé et vert ; le fichier attendu garde les commentaires par élément dans la mise en page du moteur (`- # …`, valeur sur la ligne suivante)._
- [X] T050 [P] [US5] Ajouter les entrées et fichiers attendus TOML du cas `lists` dans `test-shared/src/main/resources/comments/` (`lists.toml`, `lists.expected.toml`) : commentaires repliés au-dessus de la ligne de la clé, liste en ligne (`x = [1, 2]`)
  - _Note : le cas est vert : les commentaires d'éléments sont repliés au-dessus de la ligne de la clé et la liste reste en ligne._
- [X] T051 [P] [US5] Ajouter les entrées et fichiers attendus YAML du cas `lists-changed` dans `test-shared/src/main/resources/comments/` (`lists-changed.yaml`, `lists-changed.expected.yaml`) : tous les commentaires d'éléments repliés au-dessus de la **ligne de la clé** de l'entrée, dans l'ordre du fichier, ceux de fin de ligne en lignes de bloc (FR-014)
  - _Note : activé et vert ; les commentaires d'éléments sont repliés au-dessus de la ligne de la clé dès que l'empreinte ne correspond plus, ceux de fin de ligne en lignes de bloc._
- [X] T052 [P] [US5] Ajouter les entrées et fichiers attendus TOML du cas `lists-changed` dans `test-shared/src/main/resources/comments/` (`lists-changed.toml`, `lists-changed.expected.toml`), identique à celui de `lists` par décision Q2
  - _Note : le fichier attendu TOML de `lists-changed` est identique à celui de `lists`, et les deux cas sont verts._
- [X] T052a [P] [US5] Ajouter l'entrée et le fichier attendu YAML du cas `list-positions` dans `test-shared/src/main/resources/comments/` (`list-positions.yaml`, `list-positions.expected.yaml`) : une entrée dont la valeur est une séquence de bloc, portant « après la clé » et « avant la valeur », que l'écrivain replie **au-dessus de la ligne de la clé**, après le commentaire avant la clé ; aucun fichier YAML ne porte ces deux positions, donc le test les pose par programme sur la configuration lue, comme `lists-changed` modifie la liste ([contracts/format-rules.md](contracts/format-rules.md) § 1 et § 3)
  - _Note : activé et vert, positions posées par programme puis stables à la seconde écriture._
- [X] T052b [P] [US5] Ajouter l'entrée et le fichier attendu YAML du cas `section-positions` dans `test-shared/src/main/resources/comments/` (`section-positions.yaml`, `section-positions.expected.yaml`) : une entrée dont la valeur est une **section**, dont le « après la clé » est posé par programme et replié **au-dessus de la ligne de la clé**, après le commentaire avant la clé ; le commentaire écrit à la main entre `section:` et sa première clé reste celui de cette clé ([contracts/format-rules.md](contracts/format-rules.md) § 1 et § 3, même repli que T052a)
  - _Note : activé et vert ; le commentaire écrit à la main au-dessus de la première clé de la section reste le sien._
- [X] T053 [US5] Écrire `ListCommentsTest` (rouge) dans `core/src/test/java/re/neotamia/nightconfig/core/ListCommentsTest.java` : `ListFingerprint.of` / `matches` sur une liste de même taille et de même contenu, sur un élément remplacé et sur une taille différente ; `setAbove` / `setInline` par index ; un index au-delà de la taille de l'empreinte n'est jamais écrit par élément (L7)
  - _Note : `ListCommentsTest` est vert ; l'écriture par élément (L7/L8) est vérifiée par le YAML depuis T055._

### Implementation for User Story 5

- [X] T054 [US5] Lire les commentaires d'éléments YAML dans `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` : `blockComments` et `inLineComments` du nœud de chaque élément rangés par index dans `data-model.md` § 3 `UnmodifiableListComments.above` et `data-model.md` § 3 `UnmodifiableListComments.inline`, avec `data-model.md` § 3 `UnmodifiableListComments.fingerprint` prise sur la liste lue (R4, L6, L7)
  - _Note : fait ; `blockComments` et `inLineComments` du nœud de chaque élément sont rangés par index, avec `ListFingerprint.of` sur la liste lue, et une liste de sections n'en reçoit aucun (L6)._
- [X] T055 [US5] Écrire les commentaires d'éléments YAML dans `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlWriter.java` et `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlCommentEvents.java` : `CommentEvent(BLOCK)` avant l'élément et `CommentEvent(IN_LINE)` après lui tant que l'empreinte correspond ; sinon repli en `CommentEvent(BLOCK)` au-dessus de la **ligne de la clé**, par index croissant, `above` puis `inline` en lignes de bloc (L8, FR-014, research R3). Dans le même passage, quand la valeur est écrite en séquence de bloc, « après la clé » et « avant la valeur » sont repliés au-dessus de la ligne de la clé, juste après le commentaire avant la clé, dans cet ordre : avant la clé, « après la clé », « avant la valeur », puis les commentaires d'éléments repliés — le moteur rattacherait la ligne à l'élément 0. Le même repli s'applique au « après la clé » d'une entrée dont la valeur est une **section** : au-dessus de la ligne de la clé, après le commentaire avant la clé, puisque le moteur relit la ligne placée entre `section:` et sa première clé comme le commentaire avant la clé de celle-ci ([contracts/format-rules.md](contracts/format-rules.md) § 3, research R5)
  - _Note : fait ; par élément (`- # …`, valeur sur la ligne suivante) tant que l'empreinte correspond, repli au-dessus de la clé sinon, plus le repli de « après la clé »/« avant la valeur » d'une séquence de bloc et de « après la clé » d'une section._
- [X] T056 [US5] Replier les commentaires d'éléments en TOML dans `toml/src/main/java/re/neotamia/nightconfig/toml/ArrayParser.java` (lecture du texte, replié dans « avant la valeur », aucune lecture par index) et laisser la forme des listes inchangée dans `toml/src/main/java/re/neotamia/nightconfig/toml/ArrayWriter.java` (`x = [1, 2]`, R7, FR-014)
  - _Note : fait ; `ArrayParser` remet le texte des commentaires d'éléments au-dessus de la clé (avant la valeur) et `ArrayWriter` n'a pas changé de forme._

**Checkpoint** : toutes les histoires sont fonctionnelles et testables indépendamment.

---

## Phase 8: Polish & Cross-Cutting Concerns

**Purpose** : documentation utilisateur, non-régression des autres formats, vérification finale.

- [X] T057 [P] Documenter les limites et les différences YAML / TOML dans la section « CommentedConfig: Configuration with Comments » de `README.md` (FR-031) : commentaires par élément en YAML seulement, mise en page du moteur (`- # …`, valeur sur la ligne suivante), repli au-dessus de la clé quand la liste a changé, « après la clé » et « avant la valeur » d'une entrée à valeur de séquence repliées au-dessus de la clé, repli TOML avec listes en ligne, positions jumelles de `data-model.md` § 6 ; aucun nouveau document
  - _Note : section « Where Each Format Can Keep a Comment » ajoutée à `README.md` : le tableau des places de chaque format, les replis (éléments de liste, « après la clé » et « avant la valeur » d'une séquence ou d'une section, positions jumelles TOML), et les collections en ligne non conservées._
- [X] T058 [P] Ajouter le test de non-régression des formats sans commentaires et HOCON (FR-024) dans `json/src/test/java/re/neotamia/nightconfig/json/JsonConfigTest.java` et `hocon/src/test/java/re/neotamia/nightconfig/hocon/HoconParserTest.java` : comportement inchangé, mise en page ignorée à l'écriture (research R9)
  - _Note : `JsonConfigTest.testTheCommentLayoutIsIgnoredByBothWriters` (les deux écrivains rendent le même texte avec et sans mise en page, et `supportsComments()` est faux) et `HoconParserTest.theLayoutIsNotWritten` (l'en-tête et le commentaire au-dessus de la clé restent, positions, lignes vides et pieds ne sont pas écrits)._
- [X] T059 Vérifier la divergence avec l'origine (FR-030, constitution I) : `git diff --name-only` ne contient aucun fichier d'origine absent de la liste de [plan.md](plan.md) « Source Code », et chaque fichier d'origine modifié est justifié ; sinon corriger le plan, pas le code
  - _Note : `git diff --name-only origin/dev...HEAD` ne montre que des fichiers du plan, une fois le plan complété : `YamlFormat.java` (origine, `createWriter()` transmet les `DumpSettings`), les tests réactivés des deux formats, `roundtrip-v1.0.expected.toml`, `yaml/test-comments-output.yml`, et les tests de non-régression JSON et HOCON. Aucun fichier d'origine hors de cette liste._
- [X] T060 Vérifier le style et l'API publique : `Coding Style.md` respecté (UTF-8, LF, tabulations, 100 caractères), annotations JetBrains de nullabilité et Javadoc sur chaque type et méthode publique ajoutés (constitution, « Contraintes techniques »)
  - _Note : les lignes ajoutées sont ramenées à 100 caractères (Javadoc et code), UTF-8, LF, tabulations pour TOML, indentation à 4 espaces du fork YAML, aucune espace de fin de ligne. Les lignes d'origine plus longues que 100 caractères restent telles quelles (constitution I) : 8 dans `YamlParser`, 3 dans `YamlWriter`. `YamlCommentEvents` est package-private et documenté ; aucune API publique nouvelle dans ce lot._
- [X] T061 Exécuter la validation de [quickstart.md](quickstart.md) : les quatre groupes de commandes, y compris la vérification à la main du fichier `/tmp/c.yml`, et consigner les résultats
  - _Note : les quatre groupes passent. § 1 : `:yaml:test --tests '*CommentRoundTripTest*'` et `:toml:test --tests '*CommentRoundTripTest*'` verts. § 2 : `:core:test --tests '*CommentLayoutTest*' --tests '*ConfigCommentsTest*'` et `:test-multiple:test --tests '*CommentCopyTest*'` verts. § 3 : `./gradlew test-everything japicmp` — BUILD SUCCESSFUL. § 4 : le fichier `/tmp/c.yml` du quickstart relu puis réécrit avec `YamlFormat.defaultInstance()` rend exactement son texte (en-tête, ligne vide, fin de ligne, section, commentaire indenté et pied de racine)._
- [X] T062 Lancer la porte complète `./gradlew test-everything japicmp` et la faire passer : 100 % de la suite existante verte, aucune rupture signalée (SC-004)
  - _Note : `./gradlew test-everything japicmp` — BUILD SUCCESSFUL. core 382, hocon 12, json 26, test-multiple 1799, toml 82, yaml 109 : 2410 tests, 0 échec, 0 ignoré ; `japicmp` sans rupture et sans exclusion nouvelle. Les `config-night.*` réécrits par la suite ont été restaurés (`git checkout -- test-multiple`)._

---

## Phase 9: Revue de la PR #26

**Purpose** : corriger les régressions et les pertes relevées par la revue, chacune avec son test d'abord.

- [X] T063 [P] YAML : lire un commentaire de fin de ligne continué sur la ligne suivante (première ligne en fin de ligne, la suite repliée, `data-model.md` § 4, règle 4 bis) et ne jamais écrire deux fins de ligne l'une sous l'autre — `YamlEndOfLineCommentTest`
- [X] T064 [P] YAML : écrire la fin de ligne d'une collection vide et celle d'une clé qui n'est pas une clé simple au-dessus de la clé, au lieu d'échouer — `YamlEndOfLineCommentTest`
- [X] T065 YAML : garder les lignes vides entre les éléments-sections d'une liste (corpus `list-of-sections.*`) et les commentaires des éléments d'une liste qui contient une section (corpus `mixed-list.*`, `mixed-list-empty.*`), FR-014, FR-015
- [X] T066 YAML : écrire une configuration sans commentaires avec le `Dump` du moteur, comme `origin/dev`, et les valeurs d'une configuration commentée (grands nombres, tableaux, ensembles, `NaN`, infinis) par le représentant du moteur ; relire `.nan`, `.inf` et les grands entiers (FR-024) — `YamlWriterValueTest`
- [X] T067 [P] TOML : garder la ligne `#` vide en tête d'un bloc, les lignes vides des deux côtés d'un commentaire et avant un `[[array]]` (FR-012, FR-015) — `TomlCommentTextTest`, `TomlBlankLinesTest`
- [X] T068 [P] TOML : écrire toutes les positions d'une entrée écrite comme une table, garder l'en-tête d'une table de sous-tables qui a une fin de ligne, replier les commentaires d'éléments lus en YAML (`data-model.md` § 3, § 6) — `TomlTableCommentTest`, `YamlToTomlCommentTest`
- [X] T069 TOML : relire un fichier dans un `StampedConfig` en `REPLACE` sans doubler les commentaires des tables — `TomlCommentReloadTest`

---

## Phase 10: Seconde revue de la PR #26

**Purpose** : la première écriture est le point fixe (FR-013), sur ce qu'a trouvé une revue par fuzzing (environ 600 000 documents, 21 variantes de `DumpSettings`) ; chaque correction a son test d'abord.

- [X] T070 YAML : rendre les lignes placées sous un bloc scalaire (`|`, `>`) à ce qui suit, et écrire au-dessus de la clé, ou de l'élément, la fin de ligne d'une valeur écrite en bloc (`data-model.md` § 4, règle 4 ter) — `YamlBlockScalarCommentTest`
- [X] T071 YAML : écrire « après la valeur » sous les lignes vides de l'entrée suivante ou du pied, ou au-dessus de l'élément suivant ; idem pour un commentaire TOML qui ferme une entrée — `YamlEndOfLineCommentTest`, `TomlToYamlCommentTest`
- [X] T072 YAML : n'écrire aucune ligne vide sous un bloc scalaire — `YamlBlockScalarCommentTest`
- [X] T073 YAML et TOML : garder les lignes vides sous la ligne vide de l'en-tête comme celles de la première entrée ; TOML : compter celle de l'en-tête avant une table — `YamlHeaderCommentTest`, `TomlHeaderCommentTest`, `TomlBlankLinesTest`
- [X] T074 TOML : compter les lignes vides d'un `[[array]]` à son premier élément — `TomlBlankLinesTest`
- [X] T075 TOML : replier les commentaires des éléments d'un `[[array]]` en temps linéaire, avec un seul utilitaire pour les quatre replis — `TomlParsingTimeTest` (100 000 éléments sous 10 s ; 10 000 et 40 000 éléments : 17 et 51 ms, contre 15 et 38 ms sur `origin/dev` et 183 et 3 588 ms avant)
- [X] T076 YAML : écrire chaque valeur d'une configuration commentée de façon que le lecteur la relise (`data-model.md` § 7) ; un `Dump` sans commentaires reste celui d'`origin/dev` — `YamlWriterValueTest`
- [X] T077 YAML : écrire un document `canonical` comme un graphe de nœuds — `YamlDumpSettingsTest`
- [X] T078 YAML et TOML : abandonner un pied fait seulement de `#` vides avec ses lignes vides ; garder un `#` vide en tête du pied d'une section YAML — `YamlRootFooterTest`, `TomlBlankLinesTest`
- [X] T079 YAML : écrire le pied d'une section vide après `{}`, garder « avant » et « après la valeur » d'une section ; TOML : replier les commentaires des sections d'une valeur en ligne — `YamlParserTest`, `TomlToYamlCommentTest`, `YamlToTomlCommentTest`
- [X] T080 YAML : relire le pied d'une section d'un élément au-dessus d'un élément scalaire, écrire le pied d'un élément suivi d'un autre au-dessus de lui, et rien au-dessus d'un élément vide — `YamlNestedListCommentTest`
- [X] T081 YAML : n'écrire aucune ligne vide entre deux commentaires que le moteur aligne (indentation de plus de deux colonnes) — `YamlDumpSettingsTest`
- [X] T082 TOML : couper à sa dernière ligne vide le bloc au-dessus d'une entrée, et écrire « après la valeur » de la dernière entrée simple sous les lignes vides du pied — `TomlBlankLinesTest`, `YamlToTomlCommentTest`
- [X] T082 bis YAML : avec des fins de ligne en CR seul, n'écrire aucune ligne vide avant un élément de liste, que le moteur ne relit pas ; abandonner le pied fait seulement de `#` d'un document de commentaires — `YamlLineEndingTest`, `TomlToYamlCommentTest`
- [X] T083 Qualité : `writeEntry` découpé (replis, valeur), le représentant et le constructeur créés une fois par écriture, `comment()` remplacé par l'appel direct, la place d'une section dans une liste en un `record`. La sentinelle `\u0000` du flux reste : la remplacer par un compteur de lignes vides en attente demanderait de savoir où l'émetteur écrit le `- ` de l'élément suivant, ce que le flux seul ne dit pas
  - _Note : limites restantes dans `data-model.md` § 8 (formes TOML rares, défaut de SnakeYAML Engine sur certains commentaires écrits à la main)._

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)** : aucune dépendance, démarre immédiatement.
- **Foundational (Phase 2)** : dépend de Setup ; **bloque** toutes les histoires.
- **User Stories (Phase 3 à 7)** : dépendent de Foundational.
- **Polish (Phase 8)** : dépend des histoires retenues.

### User Story Dependencies

- **US1 (P1)** : après Foundational, aucune dépendance sur une autre histoire. **MVP.**
- **US2 (P1)** : après Foundational, mais elle modifie `YamlParser`, `YamlWriter`, `TomlParser` et
  `TomlWriter`, que US1 touche aussi : la jouer **après US1**, même priorité.
- **US3 (P2)** : après US1 et US2 (mêmes fichiers d'écriture ; la règle de la ligne vide du pied TOML
  réutilise celle de l'en-tête posée en US2).
- **US4 (P2)** : après Foundational et après le corpus de US1 (dont `CommentCopyTest` se sert) ; ne
  dépend d'aucune autre histoire. Parallélisable avec US3.
- **US5 (P3)** : après US1 (lecture et écriture YAML) et US3 (repli dans `beforeValue`) ; les types
  `ListComments` / `ListFingerprint` viennent de Foundational.

### Within Each User Story

- Les tests s'écrivent et échouent avant l'implémentation (constitution V).
- Le corpus (entrée et fichier attendu) précède le test qui l'utilise.
- Les types de `core` précèdent les lecteurs et les écrivains.
- La lecture précède l'écriture, qui consomme le stockage rempli à la lecture.
- Chaque histoire se termine par son checkpoint, testée seule.

### Parallel Opportunities

- Setup : T001 doit finir avant T002 (la base doit être verte avant d'ajouter le corpus).
- Foundational : T003, T004, T009 et T011 sont parallélisables ; T014, T015 et T016 (enveloppes de
  trois répertoires différents) aussi, une fois T013 écrit.
- Corpus : toutes les tâches de fichiers de corpus d'une même phase sont indépendantes entre elles et
  entre formats.
- Tests de régression d'un format donné ([P] T021, T022, T043) parallélisables deux à deux.
- Polish : T057, T058 indépendantes.

---

## Parallel Example: User Story 1

```bash
# Les deux corpus de US1 (fichiers distincts, aucun code) :
Task: "Ajouter les entrées et fichiers attendus YAML du corpus above-inline, key-value-positions, multiline-values, inline-collections"
Task: "Ajouter les entrées et fichiers attendus TOML des quatre mêmes cas"

# Puis les tests de régression des deux formats, en parallèle :
Task: "Tests de régression TOML (fusion du commentaire de fin de ligne, espace parasite) dans TomlParserTest.java et TomlWriterTest.java"
Task: "Test de régression YAML du commentaire de fin de ligne perdu dans YamlWriterCommentsTest.java"

# Puis les écrivains, quand la lecture est en place :
Task: "Écrire les six positions dans YamlWriter.java via YamlCommentEvents"
Task: "Écrire les positions jumelles dans TableWriter.java et TomlWriter.java"
```

## Parallel Example: Foundational

```bash
# Les types de base, fichiers neufs et indépendants :
Task: "Créer l'énumération CommentPosition dans CommentPosition.java"
Task: "Créer l'énumération CommentTarget dans CommentTarget.java"

# Les enveloppes, un répertoire par tâche :
Task: "Déléguer getCommentLayout() dans concurrent/ et conversion/"
Task: "Déléguer getCommentLayout() dans file/"
Task: "Déléguer getCommentLayout() dans utils/"
```

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. Phase 1 : Setup (base verte, échafaudage du corpus).
2. Phase 2 : Foundational — **bloque tout le reste**.
3. Phase 3 : US1, commentaires au-dessus et en fin de ligne, en YAML et en TOML.
4. **STOP et VALIDER** : `./gradlew :yaml:test --tests '*CommentRoundTripTest*'` et
   `./gradlew :toml:test --tests '*CommentRoundTripTest*'`, puis `./gradlew :core:test`.
5. C'est le plus gros gain : les commentaires en fin de ligne, perdus en YAML et déplacés en TOML,
   reviennent à leur place.

### Incremental Delivery

1. Setup + Foundational → socle prêt.
2. US1 → validée seule → **MVP livrable**.
3. US2 (P1) → l'en-tête n'est plus dupliqué, défaut que NTConfig contourne aujourd'hui.
4. US3 (P2) → pieds de section, fin de fichier, lignes vides.
5. US4 (P2) → `ConfigComments` : NTConfig peut reconstruire sans relire le texte du fichier.
6. US5 (P3) → commentaires par élément de liste en YAML, repli sans perte ailleurs.
7. Polish → README (FR-031), non-régression JSON/HOCON, `./gradlew test-everything japicmp`.

### Parallel Team Strategy

1. L'équipe termine Setup + Foundational ensemble.
2. Ensuite : un développeur sur US1 (YAML), un sur US1 (TOML), un sur US4 (`ConfigComments`), qui ne
   partagent aucun fichier.
3. US2, US3 puis US5 se jouent en série, dans cet ordre : elles se recouvrent sur les écrivains et les
   parseurs.
4. Toute PR qui modifie un fichier d'origine cite la justification de [plan.md](plan.md) (FR-030).

---

## Notes

- [P] = fichiers différents, aucune dépendance sur une tâche non finie.
- Le corpus d'abord, rouge : il reproduit les défauts mesurés dans [spec.md](spec.md) (en-tête
  dupliqué, fusion TOML, commentaire de fin de ligne perdu).
- Chaque défaut corrigé garde son test de régression (constitution V).
- Les positions `(VALUE, *)` ne s'écrivent pas pour une entrée dont la valeur est une section (FR-005).
- Une entrée dont la valeur est une séquence de bloc voit « après la clé » et « avant la valeur »
  repliés au-dessus de la ligne de la clé : le moteur rattacherait la ligne à l'élément 0
  ([contracts/format-rules.md](contracts/format-rules.md) § 3).
- Une entrée dont la valeur est une section voit son « après la clé » replié au-dessus de la ligne de
  la clé, après son commentaire avant la clé : le moteur relit la ligne placée entre `section:` et sa
  première clé comme le commentaire avant la clé de celle-ci
  ([contracts/format-rules.md](contracts/format-rules.md) § 3).
- Le pied de la racine est la **fin du fichier** dans les deux formats : en TOML il suit toutes les
  tables, en colonne 0, et le pied d'une table reste indenté
  ([contracts/format-rules.md](contracts/format-rules.md) § 4).
- TOML ne porte que trois des six positions : les jumelles s'écrivent l'une après l'autre et se relisent
  fusionnées, le texte n'est pas perdu (`data-model.md` § 6).
- Aucune implémentation de cette liste ne commence avant la fusion de la spec 001 (research R8) hors
  Setup et Foundational ; le corpus et `core` peuvent avancer avant.
