---

description: "Task list: moteur de conversion remplaçable et synchronisation avec night-config d'origine"
---

# Tasks: Moteur de conversion remplaçable et synchronisation avec night-config d'origine

**Input**: documents de `specs/001-serde-seam-upstream-sync/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Tests**: obligatoires. La constitution (principe V, non négociable) impose un test qui échoue avant
chaque comportement nouveau.

**Organization**: une phase par user story, dans l'ordre des dépendances. US5 (P3) est découpée :
l'outillage de reprise est en Phase 2 (fondation, car US3 et US4 en dépendent), et le registre et la
vérification périodique sont en Phase 7.

## Conventions (à lire avant toute tâche)

- **JDK** : toutes les commandes `./gradlew` supposent `JAVA_HOME` pointé sur un **JDK 21**. Gradle
  8.8 ne démarre pas avec un JDK plus récent. Exemple :
  `export JAVA_HOME=$HOME/.gradle/jdks/amazon_com_inc_-21-amd64-linux.2`. Ajouter
  `--console=plain` pour des journaux lisibles.
- **Rouge / vert** : « Rouge attendu » donne une commande qui DOIT échouer avec le symptôme indiqué
  avant l'implémentation. « Fait quand » donne la commande qui DOIT réussir à la fin de la tâche.
  Une erreur de compilation due à un symbole absent compte comme rouge.
- **Ne pas modifier** les tests existants (SC-001), sauf ceux que les tâches de reprise font venir
  de l'origine.
- **Style** : garder l'indentation de chaque fichier (tabulations dans la plupart des fichiers
  d'origine, 4 espaces dans `SerdeContext.java`, `ObjectSerializer.java` et le bloc d'accès typé de
  `UnmodifiableConfig.java`). Lignes de 100 caractères au plus. Code et Javadoc en anglais.
  Annotations `org.jetbrains.annotations.NotNull` / `Nullable` sur toute API publique ajoutée, et
  Javadoc sur toute API publique ajoutée.
- **Fichiers d'origine** : ne changer que ce que la tâche demande (constitution I). Ne pas reformater,
  ne pas ajouter `@Override` aux méthodes existantes.
- **Commits** : conventionnels, au point « Commit » indiqué, jamais sur un état rouge. Ne jamais
  pousser. Les commits de reprise sont créés par `scripts/upstream/port.sh`.
- **Références** : « contrat X § n » renvoie à `contracts/X.md`, et « data-model § n `Entité.champ` »
  renvoie à `data-model.md`.

## Format: `[ID] [P?] [Story] Description`

- **[P]** : parallélisable (fichiers différents, aucune dépendance sur une tâche non terminée).
- **[USn]** : user story de `spec.md`.

---

## Phase 1: Setup

**Purpose** : un environnement reproductible et une base verte.

- [X] T001 Vérifier l'environnement, à la racine du dépôt.
  1. `./gradlew --version` affiche `JVM: 21`.
  2. `git remote get-url upstream` renvoie `https://github.com/TheElectronWill/night-config.git`.
     Sinon : `git remote add upstream https://github.com/TheElectronWill/night-config.git && git remote set-url --push upstream DISABLED && git config remote.upstream.tagOpt --no-tags`.
  3. `git fetch upstream --no-tags`.
  4. `git merge-base --is-ancestor a3f403b HEAD`.

  **Fait quand** : les quatre commandes réussissent, et
  `git rev-list --no-merges --count a3f403b..upstream/master` affiche `12`. Si le nombre est
  différent, s'arrêter et le signaler : de nouveaux commits d'origine sont arrivés, et le registre
  (T045) devra les inclure.
- [X] T002 Initialiser le sous-module de tests TOML `test-multiple/src/test/resources/toml-test`, en
  HTTPS.
  1. Prérequis : la branche contient le correctif `fix(build): fetch the toml-test submodule over HTTPS`
     (PR #19, branche `fix/toml-test-https`, supposée fusionnée dans `dev` ; `dev` est ensuite
     intégrée dans cette branche). Vérifier :
     `git config -f .gitmodules submodule.test-multiple/src/test/resources/toml-test.url` affiche
     `https://github.com/toml-lang/toml-test.git`. Sinon, s'arrêter et le signaler : ne pas modifier
     `.gitmodules` dans cette branche.
  2. `git submodule sync && git submodule update --init`.

  **Fait quand** : `ls test-multiple/src/test/resources/toml-test/tests/files-toml-1.0.0 | head -1`
  affiche un nom de fichier.
- [X] T003 Établir la base de tests : `./gradlew test-everything`. **Fait quand** : code de sortie 0.
  Si des tests échouent, s'arrêter et les signaler sans rien corriger. (Constat du 2026-12-02 : seul
  `StandardTomlTests` échoue, faute de T002.)
  **Écart constaté (2026-12-09)** : le sous-module de T002 étant initialisé, `test-everything` échoue
  encore. `:test-multiple:test` a 12 échecs de `StandardTomlTests` (cas TOML 1.0 invalides acceptés par
  le parseur : `a = 0x-1`, `[t1]` + `t2.t3.v` + `[t1.t2]`, décalages horaires sans minutes, etc.), déjà
  présents sur `origin/dev`. Ils relèvent de T037 et T038. D'ici là, les checkpoints exigent « les
  mêmes 12 échecs, aucun nouveau » ; à partir de T037, aucun.
  **Second écart constaté (2026-12-09)** : `:toml:test` a un échec préexistant, déjà rouge sur `dev` :
  `TomlWriterTest.writeCategoryAndValueComments` attend `#Header Comment` alors que le writer du fork
  écrit `# Header Comment` (l'attente de l'origine sur ce test a été modifiée côté fork, pas celle de
  l'en-tête). Aucune tâche de reprise ne le corrige, et SC-001 interdit de retoucher un test existant :
  les checkpoints « code de sortie 0 » de `:toml:test` se lisent donc comme « aucun nouvel échec ».

**Checkpoint** : environnement prêt, base verte.

---

## Phase 2: Foundational (bloque toutes les user stories)

**Purpose** : une vérification d'API fiable avant toute modification d'API, et l'outil de reprise
utilisé par US3, US4 et US5.

### japicmp (research R6)

- [X] T004 Réécrire la tâche `japicmp` de `build.gradle.kts` (racine) selon « Implémentation de
  référence » de [research.md](research.md) R6 :
  - ajouter le dépôt `https://repo.neotamia.re/snapshots`, la configuration `japicmpBaseline` et la
    propriété `japicmpBaselineVersion` (défaut `latest.release`) ;
  - remplacer `oldClasspath.from(previousJars)` et `newClasspath.from(newJars)` par
    `oldArchives`, `oldClasspath`, `newArchives` et `newClasspath` ;
  - supprimer la variable `previousJars` ;
  - garder `htmlOutputFile`, `onlyBinaryIncompatibleModified`, `failOnSourceIncompatibility`,
    `compatibilityChangeExcludes` et `classExcludes` à l'identique.

  **Fait quand** : `./gradlew japicmp` et `./gradlew japicmp -PjapicmpBaselineVersion=3.10.5`
  sortent avec le code 0, et `grep -c previousJars build.gradle.kts` affiche `0`.
- [X] T005 Contre-épreuve de T004, sans commit.
  1. Dans `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeContext.java`, retirer
     `public` de `getSerializer()`.
  2. `./gradlew japicmp` DOIT échouer, et sa sortie DOIT contenir `Detected binary changes`.
  3. Annuler : `git checkout -- core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeContext.java`.

  **Fait quand** : l'étape 2 a échoué comme prévu, et `git status --short core/` est vide.
  Dépend de T004.
- [X] T006 [P] Supprimer le dossier `japicmp-previous-version/` (`git rm -r japicmp-previous-version`).
  Dans `CONTRIBUTING.md`, réécrire la section « How to check for backward-compatibility » :
  référence téléchargée automatiquement (dernière release sur `repo.neotamia.re/snapshots`),
  commande `./gradlew japicmp`, surcharge `-PjapicmpBaselineVersion=<version>`, JDK 21, rapport dans
  `build/reports/japicmp.html`.
  **Fait quand** : `test ! -e japicmp-previous-version && grep -q japicmpBaselineVersion CONTRIBUTING.md`.
  Dépend de T004.
- [X] T007 [P] Dans `.github/workflows/test.yml`, ajouter sous `jobs.test.with` la ligne
  `test-command: "./gradlew test japicmp --continue"`, au même niveau que `submodules` et `codecov`.
  `--continue` est nécessaire : sans lui, un test en échec arrête Gradle avant `japicmp`.
  **Fait quand** : `grep -q 'test-command: "./gradlew test japicmp --continue"' .github/workflows/test.yml`.
  Dépend de T004.
  **Commit (T004 à T007)** : `build(api): check API compatibility against the last published release`.

### Outil de reprise (contrat upstream-sync-registry § 2, research R8)

- [X] T008 [P] Écrire le test de réécriture, qui doit être rouge.
  - `scripts/upstream/test/fixtures/sample.patch` : un patch au format `git format-patch` qui contient
    des chemins `core/src/main/java/com/electronwill/nightconfig/core/A.java`,
    `core/src/main/java17/com/electronwill/nightconfig/core/serde/B.java`,
    `toml/src/test/java11/com/electronwill/nightconfig/toml/CTest.java` et
    `core/src/test/java17/com/electronwill/nightconfig/core/DTest.java`, plus des lignes
    `package com.electronwill.nightconfig.core;` et `import com.electronwill.nightconfig.toml.X;`.
  - `scripts/upstream/test/fixtures/sample.expected.patch` : le même patch avec les quatre règles du
    contrat § 2, étape 3, appliquées à la main.
  - `scripts/upstream/test/run.sh` (exécutable, `set -euo pipefail`) : il exécute
    `sed -f scripts/upstream/rewrite.sed` sur le fixture, compare la sortie avec `diff -u` au
    résultat attendu, puis lance tous les fichiers `scripts/upstream/test/*_test.sh`.

  **Rouge attendu** : `scripts/upstream/test/run.sh` échoue, car `rewrite.sed` est introuvable.
- [X] T009 Créer `scripts/upstream/rewrite.sed`, avec exactement les quatre règles du contrat § 2,
  étape 3, une par ligne et commentées. **Fait quand** : `scripts/upstream/test/run.sh` sort avec le
  code 0. Dépend de T008.
- [X] T010 Écrire `scripts/upstream/test/port_test.sh`, qui doit être rouge. Le test crée un dépôt git
  jetable avec `mktemp -d` :
  - une branche `up` où vit `core/src/main/java/com/electronwill/nightconfig/core/A.java`
    (`package com.electronwill.nightconfig.core;`), avec un commit « Change A » qui modifie une ligne ;
  - une branche `main` avec le même fichier sous `re/neotamia/nightconfig`.

  Le dépôt jetable configure `user.name` et `user.email` en local, sans toucher à la configuration
  globale. Sur `main`, le test lance `scripts/upstream/port.sh --type 'fix(core)' <sha de Change A>`
  (chemin absolu du script du dépôt) et vérifie trois choses :
  1. le sujet de `HEAD` vaut `fix(core): Change A` ;
  2. `git log -1 --format=%B` contient `Upstream-Commit: <sha complet>` ;
  3. la ligne modifiée est présente dans le fichier `re/neotamia`.

  Une seconde exécution du même appel DOIT sortir avec le code 2 et un message qui contient
  `already ported`.
  **Rouge attendu** : `scripts/upstream/test/run.sh` échoue, car `port.sh` est introuvable.
  Dépend de T009.
  **Précision (révision 2026-12-09)** : le test couvre aussi un sujet de plus de 78 colonnes (replié
  par `git format-patch`), un sujet qui porte déjà la portée (`core: …`), un commit dont les deux
  variantes d'un fichier se réécrivent sur un même chemin, et le chemin de conflit (code 1, vrais
  marqueurs de conflit, aucun commit, procédure de reprise affichée).
- [X] T011 Créer `scripts/upstream/port.sh` (exécutable, `set -euo pipefail`), conforme au contrat § 2.
  - Il exige un worktree propre.
  - Il exige que chaque SHA existe localement (`git cat-file -e <sha>^{commit}`). Sinon, il affiche
    `run: git fetch upstream` et sort avec le code 2.
  - Il utilise `scripts/upstream/rewrite.sed`, dont le chemin est résolu depuis l'emplacement du
    script.
  - Il réécrit le sujet en `<type>: <sujet d'origine>` et ajoute le trailer avec
    `git interpret-trailers`.
  - Il applique avec `git am -3`.
  - En cas de conflit, il sort avec le code 1 et affiche les fichiers en conflit et la suite à faire.
  - Il demande `git format-patch --full-index`, retire les lignes de continuation du sujet replié,
    retire la portée du sujet d'origine quand elle est déjà là, et refuse (code 2, rien n'est
    appliqué) un commit dont la réécriture ferait porter deux fichiers sur un même chemin.

  Messages en anglais.
  **Fait quand** : `scripts/upstream/test/run.sh` sort avec le code 0, et `shellcheck scripts/upstream/*.sh`
  ne signale aucune erreur (si `shellcheck` est installé). Dépend de T010.
  **Commit (T008 à T011)** : `build(sync): add upstream port script with package rewriting`.

**Checkpoint** : `./gradlew japicmp` est fiable, et `port.sh` est testé. US1 et US2 peuvent
démarrer dès T007. US3 et US4 démarrent après T011, en parallèle seulement si chacune a son
worktree.

---

## Phase 3: User Story 1 - Brancher un moteur de conversion alternatif (Priority: P1) 🎯 MVP

**Goal** : deux contrats publics, implémentés par le moteur par défaut, acceptés par `SerdeContext`,
et utilisés par l'accès typé, y compris avec un type générique.

**Independent Test** : `./gradlew :core:test --tests '*SerdeEngineContractTest*' --tests '*DefaultEngineContractTest*'`,
puis `./gradlew japicmp`.

- [X] T012 [P] [US1] Créer `core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigSerializer.java`,
  conforme au contrat serde-engine-api § 1 et à data-model § 1 `ConfigSerializer.Invariants`
  (sortie en types de configuration, erreurs en `SerdeException`) : signatures exactes, Javadoc des
  règles S1 à S3, méthode
  par défaut `serializeFields(Object, Supplier<C>)` implémentée. **Fait quand** :
  `./gradlew :core:compileJava`. Dépend de la Phase 2.
- [X] T013 [P] [US1] Créer `core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigDeserializer.java`,
  conforme au contrat serde-engine-api § 2 et à data-model § 2 `ConfigDeserializer.Invariants`
  (entrée jamais `null`, résultat assignable au type demandé, erreurs en `SerdeException` /
  `SerdeAssertException`) : signatures exactes, Javadoc des règles D1 à D3.
  - Méthode par défaut `deserializeFields(UnmodifiableConfig, Supplier)` : crée l'objet, appelle
    `deserializeFields(source, objet)`, puis le rend.
  - Méthode par défaut `deserializeToRecord` : lève `IllegalArgumentException` si
    `!recordClass.isRecord()`, sinon rend `deserialize(source, recordClass)`.

  **Fait quand** : `./gradlew :core:compileJava`. Dépend de la Phase 2.
- [X] T014 [US1] Écrire le test de contrat
  `core/src/test/java/re/neotamia/nightconfig/core/serde/external/SerdeEngineContractTest.java`,
  dans le paquet `re.neotamia.nightconfig.core.serde.external`. Le paquet différent prouve que tout
  est public (SC-002). Le fichier ne doit importer que des types publics.
  - **Moteur de test** : une classe imbriquée `RecordingEngine implements ConfigSerializer, ConfigDeserializer`
    qui convertit à la main un `record Point(int x, int y)` vers et depuis un `Config` `{x, y}`,
    et une `List<Point>` vers et depuis une `List<Config>`. Elle enregistre chaque appel (méthode et
    `Type` reçu) et n'utilise aucune classe du moteur par défaut.
  - **Type paramétré** : une petite implémentation locale de `java.lang.reflect.ParameterizedType`
    pour `List<Point>` (`TypeConstraint.ManuallyParameterized` n'est pas public).

  Cas, un `@Test` chacun :
  - (a) `setTyped("p", point)` puis `getTyped("p", Point.class)` rendent un point égal, et les deux
    appels passent par le moteur (US1, scénario 1) ;
  - (b) `getTyped("l", typeListPoint)` et `getTypedOrElse(List.of("l"), typeListPoint, défaut)` :
    le moteur reçoit un `ParameterizedType` égal à `typeListPoint`, et le résultat est une
    `List<Point>` (US1, scénario 5 ; contrat § 6, T2) ;
  - (c) un moteur qui lève `new SerdeException("bad")` : `getTyped` propage la même instance
    (`assertSame`). Même chose avec `new SerdeAssertException("bad", cause)` (US1, scénario 4) ;
  - (d) avec le moteur externe, `getSerializer()` et `getDeserializer()` lèvent
    `IllegalStateException`, dont le message contient `getConfigSerializer` (respectivement
    `getConfigDeserializer`) ; `getConfigSerializer()` rend le moteur (contrat § 5, C2) ;
  - (e) contexte mixte (`ObjectSerializer.standard()` et moteur externe en lecture) :
    `registerTypeAdapter(adaptateur)` lève `IllegalStateException`, et un `setTyped` suivant avec un
    type que seul l'adaptateur saurait traiter se comporte comme avant l'appel, preuve qu'aucun
    enregistrement partiel n'a eu lieu (C2, C3) ;
  - (f) `new SerdeContext(ObjectSerializer.standard(), ObjectDeserializer.standard())` :
    `getSerializer()` rend la même instance (US1, scénario 2) ;
  - (g) `getTyped` sur une clé absente rend `null` sans appeler le moteur (C1) ;
  - (h) un moteur qui ne surcharge pas `deserializeToRecord` : l'appel délègue à `deserialize`, et
    `deserializeToRecord(config, (Class) String.class)` lève `IllegalArgumentException` ;
  - (i) sans `SerdeContext` attaché, `getTyped("p", typeListPoint)` lève `IllegalStateException`
    (T1).

  **Rouge attendu** : `./gradlew :core:compileTestJava` échoue. Les erreurs concernent le
  constructeur `SerdeContext(ConfigSerializer, ConfigDeserializer)`, `getConfigSerializer`,
  `getTyped(…, Type)` et l'accès aux constructeurs de `SerdeException`. Dépend de T012 et T013.
- [X] T015 [P] [US1] Écrire
  `core/src/test/java/re/neotamia/nightconfig/core/serde/DefaultEngineContractTest.java` :
  - `ConfigSerializer s = ObjectSerializer.standard();` et
    `ConfigDeserializer d = ObjectDeserializer.standard();` compilent ;
  - `d.deserialize(List.of(1, 2), <List<Integer>>)` rend `[1, 2]` ;
  - `d.deserialize(sectionConfig, Pojo.class)` remplit les champs d'un POJO de test ;
  - `d.deserialize("B", MyEnum.class)` rend `MyEnum.B` ;
  - pour les mêmes entrées, `new SerdeContext(ObjectSerializer.standard(), ObjectDeserializer.standard()).deserialize(raw, Cls.class)`
    donne le même résultat que `d.deserialize(raw, Cls.class)` (comportement par défaut inchangé,
    FR-002).

  **Rouge attendu** : `./gradlew :core:compileTestJava` signale des erreurs dans
  `DefaultEngineContractTest` (pas d'`implements`, pas de `deserialize(Object, Type)`). Dépend de
  T012 et T013.
- [X] T016 [US1] Rendre `public` les deux constructeurs de
  `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeException.java` et ceux de
  `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeAssertException.java`, en ajoutant une
  Javadoc à chacun (contrat § 4 ; data-model § 4 `SerdeException.Création externe` et
  `SerdeAssertException.Création externe`). Rien d'autre ne change : `SerdeAssertException` reste
  `final`.
  **Fait quand** : `./gradlew :core:compileJava`.
- [X] T017 [US1] Faire implémenter les contrats aux deux classes du moteur par défaut (contrat § 3).
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectSerializer.java` : ajouter
    `implements ConfigSerializer`, et rien d'autre.
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectDeserializer.java` : ajouter
    `implements ConfigDeserializer`. Ajouter, juste après `deserializeToRecord`, la méthode publique
    `<T> T deserialize(Object configValue, Type targetType)`, avec sa Javadoc, qui rend
    `(T) new DeserializerContext(this).deserializeValue(configValue, new TypeConstraint(targetType))`.

  **Fait quand** : `./gradlew :core:compileTestJava 2>&1 | grep -c DefaultEngineContractTest` affiche
  `0`. Dépend de T012, T013 et T015.
- [X] T018 [US1] Modifier `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeContext.java`
  conformément au contrat serde-engine-api § 5 (C1 à C3) et à data-model § 3 :
  - champs `SerdeContext.serializer` / `SerdeContext.deserializer` typés par les contrats, non null
    (`Objects.requireNonNull` dans le nouveau constructeur) ;
  - l'ancien constructeur délègue au nouveau ;
  - `getSerializer()` et `getDeserializer()` : `instanceof`, sinon `IllegalStateException` ;
  - `registerTypeAdapter` vérifie les deux côtés avant de modifier quoi que ce soit ;
  - `deserialize(Object, Class)` et `deserialize(Object, Type)` délèguent à
    `deserializer.deserialize(raw, type)` après le court-circuit `null` ;
  - `serialize` délègue à `serializer.serialize(value, Config::inMemory)` ;
  - Javadoc de classe complétée (moteur externe).

  `Builder` ne change pas. Dépend de T016 et T017.
- [X] T019 [US1] Ajouter dans `core/src/main/java/re/neotamia/nightconfig/core/UnmodifiableConfig.java`,
  juste après les variantes `getTypedOrElse(…, Class<T>, …)` existantes, les quatre méthodes par
  défaut du contrat § 6 (`getTyped(String, Type)`, `getTyped(List<String>, Type)`,
  `getTypedOrElse(String, Type, T)`, `getTypedOrElse(List<String>, Type, T)`), avec le même message
  d'`IllegalStateException` (T1) et une Javadoc. Importer `java.lang.reflect.Type`.
  **Fait quand** : `./gradlew :core:test` sort avec le code 0 (dont T014 et T015). Dépend de T018.
- [X] T020 [US1] Vérifier la non-régression : `./gradlew test-everything japicmp`.
  **Fait quand** : code de sortie 0. Si japicmp échoue, corriger le code (pas les exclusions, SC-007).
  **Commit (T012 à T020)** : `feat(core): add pluggable serde engine contracts`.
- [X] T021 [P] [US1] Dans `README.md`, section « SerdeContext: Type-Aware Config Operations », ajouter
  une sous-section « Using another serialization engine ». Elle montre un `SerdeContext` construit
  avec un `ConfigSerializer` et un `ConfigDeserializer` externes, `getTyped(path, Type)` pour une
  liste générique, et rappelle que `registerTypeAdapter` ne vaut que pour le moteur par défaut.
  **Fait quand** : `grep -q ConfigDeserializer README.md`.
  **Commit** : `docs(core): document pluggable serde engines`. Dépend de T020.

**Checkpoint** : US1 est livrable seule. C'est le déblocage de NTConfig 003.

---

## Phase 4: User Story 2 - Chargement YAML sûr, démontré par un test (Priority: P1)

**Goal** : un comportement identique et sûr sur les deux chemins de lecture YAML, conforme au contrat
yaml-unknown-tags.

**Independent Test** : `./gradlew :yaml:test --tests '*YamlSafetyTest*'`.

- [X] T022 [P] [US2] Créer `yaml/src/main/java/re/neotamia/nightconfig/yaml/UnknownTagPolicy.java`
  (Javadoc du contrat yaml-unknown-tags § 1). Valeurs : data-model § 5 `UnknownTagPolicy.REJECT`
  (valeur par défaut) et `UnknownTagPolicy.KEEP_RAW`. **Fait quand** : `./gradlew :yaml:compileJava`. Dépend de la Phase 2.
- [X] T023 [US2] Porter la politique sans changer le comportement (contrat § 1).
  - `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlFormat.java` : champ `unknownTagPolicy`,
    nouvelle fabrique `configuredInstance(LoadSettings, DumpSettings, UnknownTagPolicy)` et
    accesseur `getUnknownTagPolicy()`. Les fabriques existantes et `LOCAL_DEFAULT_FORMAT` utilisent
    `REJECT`.
  - `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` : champ `unknownTagPolicy`,
    lu depuis le format dans `YamlParser(YamlFormat)` ; `REJECT` dans `YamlParser()` et
    `YamlParser(LoadSettings)`.

  **Fait quand** : `./gradlew :yaml:test` sort avec le code 0, sans changement de comportement.
  Dépend de T022.
- [X] T024 [P] [US2] Créer les classes sentinelles de test.
  - `yaml/src/test/java/re/neotamia/nightconfig/yaml/SafetyCounters.java` : `public final class`
    avec `public static final AtomicInteger LOADS` et `INSTANCES`.
  - `yaml/src/test/java/re/neotamia/nightconfig/yaml/SafetySentinel.java` : `public class`, dont
    l'initialiseur statique incrémente `SafetyCounters.LOADS`, et dont les constructeurs public sans
    argument et `(String)` incrémentent `SafetyCounters.INSTANCES`.

  Les tests ne référencent jamais `SafetySentinel` directement, seulement par son nom en chaîne
  dans le YAML. **Fait quand** : `./gradlew :yaml:compileTestJava`.
- [X] T025 [US2] Écrire `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlSafetyTest.java`.
  - Tests paramétrés (JUnit `@ParameterizedTest`) sur le chemin : `PLAIN` (destination
    `Config.inMemory()`) et `COMMENTED` (destination `CommentedConfig.inMemory()`). Parseur :
    `YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, YamlFormat.DUMP_SETTINGS, policy).createParser()`,
    méthode `parse(new StringReader(yaml), destination, ParsingMode.REPLACE)`.
  - Couvrir chaque ligne du tableau du contrat yaml-unknown-tags § 2, pour les deux politiques, y
    compris la clé récursive `&k [*k]: 1` (constitution IV, FR-012).
    Ajouter `a: !!re.neotamia.nightconfig.yaml.SafetySentinel x` et
    `a: !!re.neotamia.nightconfig.yaml.SafetySentinel {b: 1}`. La bombe d'alias est générée par code :
    10 niveaux, 9 références par niveau.
  - Assertions :
    - `REJECT` : `ParsingException`, et un message de la chaîne des causes contient le nom de
      l'étiquette (`foo`, `java.io.File`, `SafetySentinel`) **et** le mot `line`, qui donne la
      position (FR-011, Y3) ;
    - `KEEP_RAW` : les valeurs attendues (`String`, `List`, `Config`) ;
    - toujours : aucune valeur de la configuration, parcourue récursivement, n'est une
      `org.snakeyaml.engine.v2.nodes.Node` (Y1) ;
    - après chaque cas : `SafetyCounters.LOADS.get() == 0` et `SafetyCounters.INSTANCES.get() == 0`
      (Y2, SC-003) ;
    - les cas « structure auto-référente » attendent `assertThrows(ParsingException.class, …)`, ce qui
      échoue si un `Error` sort (Y4).

  **Rouge attendu** : `./gradlew :yaml:test --tests '*YamlSafetyTest*'` échoue. Échecs attendus, d'après
  le constat de research R7 :
  - `COMMENTED` en `REJECT` : les trois étiquettes inconnues, la clé dupliquée, la clé non scalaire
    et la clé récursive (entrées perdues en silence) ;
  - les deux chemins : la structure auto-référente ; `PLAIN` : la clé récursive
    (`StackOverflowError`) ;
  - tous les cas `KEEP_RAW` avec étiquette.

  Dépend de T023 et T024.
- [X] T026 [US2] Corriger le chemin commenté dans
  `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` (`parseNodeWithComments` et
  `convertScalarValue`), selon le contrat yaml-unknown-tags § 2 (Y1, Y3, Y5) :
  - **étiquettes** : sur chaque nœud (scalaire, séquence, table), une étiquette hors de `Tag.STR`,
    `Tag.INT`, `Tag.FLOAT`, `Tag.BOOL`, `Tag.NULL`, `Tag.SEQ` et `Tag.MAP` est inconnue. En `REJECT`,
    elle lève `ParsingException` avec l'étiquette et `node.getStartMark()` (ligne et colonne) ;
    en `KEEP_RAW`, elle est traitée comme `STR`, `SEQ` ou `MAP` selon la nature du nœud ;
  - **clés** : une clé non scalaire, dont une clé récursive, lève `ParsingException` ; une clé déjà vue dans la même table
    lève `ParsingException` si `!loadSettings.getAllowDuplicateKeys()` ;
  - **pas de `Node` stocké** : supprimer le `return value;` final de `convertScalarValue`.

  **Fait quand** : dans `YamlSafetyTest`, tous les cas `COMMENTED` passent, sauf la structure
  auto-référente. La clé récursive est déjà rejetée comme clé non scalaire. Dépend de T025.
- [X] T027 [P] [US2] Créer `yaml/src/main/java/re/neotamia/nightconfig/yaml/KeepRawTagConstructor.java`
  (fichier nouveau, classe package-private `final`), qui étend
  `org.snakeyaml.engine.v2.constructor.StandardConstructor`. Surcharger
  `protected Optional<ConstructNode> findConstructorFor(Node node)` : si `super` rend un résultat
  vide, rendre `Optional.ofNullable(tagConstructors.get(t))`, où `t` vaut `Tag.STR`, `Tag.SEQ` ou
  `Tag.MAP` selon `node.getNodeType()`.
  **Fait quand** : `./gradlew :yaml:compileJava`. Dépend de T023.
- [X] T028 [US2] Dans `YamlFormat.java`, construire `Load` avec
  `new Load(loadSettings, new KeepRawTagConstructor(loadSettings))` quand la politique est
  `KEEP_RAW`, et `new Load(loadSettings)` sinon. **Fait quand** : tous les cas `PLAIN` en
  `KEEP_RAW` de `YamlSafetyTest` passent, sauf la structure auto-référente et la clé récursive.
  Dépend de T026 et T027.
- [X] T029 [US2] Structures auto-référentes et clés récursives (Y4, research R7, point 5) dans
  `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java`. Constats du 2026-12-02 :
  `a: &r [*r]` déborde dans `convertValue` ; `&k [*k]: 1` déborde dans SnakeYAML Engine
  (`ArrayList.hashCode` de la clé) avant tout code du fork.
  - Ajouter une méthode privée `checkNoRecursion(Node root)`. Elle parcourt `MappingNode` (clés et
    valeurs) et `SequenceNode`, avec un ensemble par identité des nœuds sur le chemin en cours, et
    lève `ParsingException("recursive YAML structure at line N")` (ligne tirée de
    `getStartMark()`) si un nœud réapparaît sur son propre chemin.
  - Chemin `COMMENTED` : appeler `checkNoRecursion` juste après `compose.composeReader(reader)`.
  - Chemin `PLAIN` : remplacer `yaml.loadFromReader(reader)` par `new Compose(loadSettings).composeReader(reader)`,
    puis `checkNoRecursion`, puis la construction
    `constructor.constructSingleDocument(Optional.of(node))`. `constructor` vaut
    `new KeepRawTagConstructor(loadSettings)` en `KEEP_RAW` et
    `new StandardConstructor(loadSettings)` sinon ; il est créé à chaque appel de `parse`, car un
    constructeur garde un état. Un document vide (`Optional.empty()`) ne change rien, comme
    aujourd'hui.
  - Ne pas rattraper `StackOverflowError`.
  **Fait quand** : `./gradlew :yaml:test` sort avec le code 0 (dont tout `YamlSafetyTest`).
  Dépend de T028.
  **Commit (T022 à T029)** : `fix(yaml): apply the same safety checks on both YAML read paths`,
  avec en corps « Adds UnknownTagPolicy (REJECT by default, KEEP_RAW opt-in). »
- [X] T030 [P] [US2] Dans `README.md`, section YAML : le comportement par défaut face aux étiquettes
  inconnues, et `YamlFormat.configuredInstance(…, UnknownTagPolicy.KEEP_RAW)`.
  **Fait quand** : `grep -q UnknownTagPolicy README.md`.
  **Commit** : `docs(yaml): document unknown tag policy`. Dépend de T029.

**Checkpoint** : US2 est livrable seule. La preuve qui écarte `9c3631b` existe : c'est
`YamlSafetyTest`.

---

## Phase 5: User Story 3 - Désérialisation des records corrigée (Priority: P2)

**Goal** : reprendre `77d6684`, `311c857` et `bd97c85` (research R8).

**Independent Test** : `./gradlew :core:test --tests '*SerdeWithRecordTest*' --tests '*SerdeRecordKeyTest*'`.

- [X] T031 [US3] Écrire `core/src/test/java/re/neotamia/nightconfig/core/serde/SerdeRecordKeyTest.java`
  (test propre au fork) :
  - (a) `record Settings(int maxPlayers, String serverName)`, sérialisé puis désérialisé par
    `ObjectSerializer` et `ObjectDeserializer` construits avec
    `withNamingStrategy(NamingStrategy.SNAKE_CASE)` : l'aller-retour rend un record égal, et la
    configuration contient `max_players` ;
  - (b) un record dont un composant porte `@SerdeKey("custom")` est lu depuis `custom` ;
  - (c) un record avec un composant qui est un autre record, ou un POJO, est lu depuis une
    sous-configuration (`311c857`) ;
  - (d) une configuration sans l'entrée d'un composant : le message de `SerdeException` contient le
    nom de la classe du record et la clé manquante (US3, scénario 2).

  **Rouge attendu** : `./gradlew :core:test --tests '*SerdeRecordKeyTest*'` échoue, au moins sur (a),
  (b) et (c). Dépend de la Phase 2.
- [X] T032 [US3] Reprendre les trois commits :
  `scripts/upstream/port.sh --type 'fix(core)' 77d6684 311c857 bd97c85`. Résoudre les conflits de
  `core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigToPojoDeserializer.java` :
  - clé de composant : `ctx.configKey(field)`, la méthode héritée d'`AbstractDeSerializerContext`,
    et non la méthode privée `configKey` ajoutée par l'origine (ne pas la reprendre) ;
  - `ctx.deserializeValue(configValue, resultType)` : la signature du fork prend une
    `TypeConstraint` nullable, pas un `Optional` ;
  - garder `deserializeToRecord(value, cls, ctx)` avec le contexte en paramètre.

  Pour `core/src/test/java/re/neotamia/nightconfig/core/serde/SerdeWithRecordTest.java`, garder les
  tests du fork et ajouter ceux de l'origine. Après chaque conflit : `git add` des fichiers, puis
  `git am --continue`.
  **Preuve du rouge**, une fois les trois commits appliqués :
  1. `git checkout HEAD~3 -- core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigToPojoDeserializer.java` ;
  2. `./gradlew :core:test --tests '*SerdeWithRecordTest*'` DOIT échouer ;
  3. `git checkout HEAD -- core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigToPojoDeserializer.java`.

  **Fait quand** : `git log -3 --format=%B | grep -c '^Upstream-Commit:'` affiche `3`, et
  `./gradlew :core:test` sort avec le code 0 (dont T031). Dépend de T031.
- [X] T033 [US3] `./gradlew japicmp`. **Fait quand** : code de sortie 0.
  **Commit** : `test(core): cover record component keys with naming strategy`. Ce commit contient
  T031 seul. Dépend de T032.
- [X] T034 [US3] Annoncer le changement de clés des records (FR-024) dans le changelog.
  release-please construit le changelog à partir des sujets de commit. Un commit `test(core)` n'apparaît
  que dans « Tests », et un pied `BREAKING CHANGE` ferait passer la version en majeure : on n'utilise
  ni l'un ni l'autre.
  1. Créer un commit vide :
     `git commit --allow-empty -m "fix(core): read record components with the naming strategy" -m "Record components are now read with the same keys as written: @SerdeKey (or @SerdeConfig) first, then the naming strategy. Records read with a non-identity naming strategy now use the transformed keys."`.
  2. Si la PR est fusionnée par squash, recopier ce message dans le corps de la PR, entre les lignes
     `BEGIN_COMMIT_OVERRIDE` et `END_COMMIT_OVERRIDE`, avec les autres entrées voulues (mécanisme de
     release-please). Le signaler dans la description de la PR.
  3. Recopier aussi les pieds `Upstream-Commit:` des commits repris dans ce corps : une fusion squash
     réécrit les SHA du fork, et c'est par ces pieds que `check.sh` prouve les lignes `reprise` du
     registre (R4, contrat upstream-sync-registry § 1).

  **Fait quand** :
  `git log --format=%s dev..HEAD | grep -qx 'fix(core): read record components with the naming strategy'`.
  Dépend de T033.

**Checkpoint** : US3 est livrable. SC-004 est atteint pour les records.

---

## Phase 6: User Story 4 - TOML 1.1 (Priority: P2)

**Goal** : reprendre `71da4cc`, `8e767c2`, `d47ee2a`, `7d4b04f`, `9d2c956` (hunks `toml/`) et
`6c02403`. La version par défaut reste `v1_0` (research R8 ; data-model § 6 `TomlVersion`).

**Independent Test** : `./gradlew :toml:test :test-multiple:test`.

> US3 et US4 touchent des fichiers différents, mais `port.sh` travaille sur la branche courante.
> Elles ne peuvent avancer en parallèle que dans deux worktrees, rebasés l'un sur l'autre à la fin.

- [X] T035 [US4] Écrire la garde de non-régression TOML 1.0 (US4, scénario 2), **avant** toute
  reprise.
  - `toml/src/test/resources/roundtrip-v1.0.toml` : tables, tableaux de tables, chaînes littérales
    multilignes, dates, entiers hexadécimaux, commentaires.
  - `toml/src/test/resources/roundtrip-v1.0.expected.toml` : le résultat de lecture puis réécriture
    de ce fichier par `TomlParser` et `TomlWriter`, **généré avec le code actuel du fork**.
  - `toml/src/test/java/re/neotamia/nightconfig/toml/TomlRoundTripTest.java` : relit le premier
    fichier, le réécrit, et compare au second.

  **Fait quand** : `./gradlew :toml:test --tests '*TomlRoundTripTest*'` passe sur le code actuel.
  **Commit** : `test(toml): add TOML 1.0 round-trip regression guard`. Dépend de la Phase 2.
- [X] T036 [US4] `scripts/upstream/port.sh --type 'fix(toml)' 71da4cc`. Conflit attendu dans
  `buildSrc/src/main/kotlin/night-config-lib.gradle.kts` : garder la version du fork
  (`git checkout --ours -- buildSrc/src/main/kotlin/night-config-lib.gradle.kts`), puis `git add`,
  puis `git am --continue`.
  **Preuve du rouge** : `git checkout HEAD~1 -- toml/src/main/java/re/neotamia/nightconfig/toml/StringWriter.java`,
  puis `./gradlew :toml:test --tests '*TomlWriterTest*'` DOIT échouer, puis
  `git checkout HEAD -- toml/src/main/java/re/neotamia/nightconfig/toml/StringWriter.java`.
  **Fait quand** : `./gradlew :toml:test` sort avec le code 0, et
  `git show --stat HEAD | grep -c buildSrc` affiche `0`. Dépend de T035.
- [X] T037 [US4] `scripts/upstream/port.sh --type 'feat(toml)' 8e767c2`, puis
  `scripts/upstream/port.sh --type 'fix(toml)' d47ee2a`.
  - Version : data-model § 6 `TomlVersion.v1_0` (valeur par défaut, à conserver) et
    `TomlVersion.v1_1`. Ne pas changer la valeur initiale de `tomlVersion` reprise dans
    `TomlParser.java`.
  - Conflits attendus dans `toml/src/main/java/re/neotamia/nightconfig/toml/StringParser.java` et
    `TableParser.java` : garder le code du fork et y ajouter les branches de l'origine conditionnées
    par `parser.getTomlVersion()`.
  - `d47ee2a` change le pointeur du sous-module : lancer ensuite
    `git submodule update --init test-multiple/src/test/resources/toml-test`.

  **Preuve du rouge** : `git checkout HEAD~2 -- toml/src/main`, puis
  `./gradlew :toml:test :test-multiple:test` DOIT échouer (compilation des tests repris ou tests
  TOML 1.1), puis `git checkout HEAD -- toml/src/main`.
  **Fait quand** : `./gradlew :toml:test :test-multiple:test` sort avec le code 0, et
  `git ls-tree HEAD test-multiple/src/test/resources/toml-test` donne le même SHA que
  `git ls-tree upstream/master test-multiple/src/test/resources/toml-test`. Dépend de T036.
- [X] T038 [US4] `scripts/upstream/port.sh --type 'fix(toml)' 7d4b04f`. Conflit attendu dans
  `toml/src/test/java/re/neotamia/nightconfig/toml/TomlParserTest.java` : garder les tests des deux
  côtés.
  **Preuve du rouge** : `git checkout HEAD~1 -- toml/src/main/java/re/neotamia/nightconfig/toml/ValueParser.java`,
  puis `./gradlew :toml:test --tests '*TomlParserTest*'` DOIT échouer, puis
  `git checkout HEAD -- toml/src/main/java/re/neotamia/nightconfig/toml/ValueParser.java`.
  **Fait quand** : `./gradlew :toml:test` sort avec le code 0. Dépend de T037.
- [X] T039 [US4] `scripts/upstream/port.sh --type 'docs(toml)' 9d2c956`. Conflits attendus :
  - `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlFormat.java` : hunk sans objet, à retirer avec
    `git checkout --ours -- yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlFormat.java` ;
  - `toml/src/main/java/re/neotamia/nightconfig/toml/TomlParser.java` : garder la Javadoc de
    l'origine et le code du fork.

  **Fait quand** : `./gradlew :toml:javadoc` sort avec le code 0, et
  `git show --stat HEAD | grep -c yaml/` affiche `0`. Dépend de T038.
- [X] T040 [US4] `scripts/upstream/port.sh --type 'docs' 6c02403`. Conflit attendu dans `README.md` :
  la ligne de la liste des formats devient `- [TOML](https://github.com/toml-lang/toml) v1.0 and v1.1`.
  **Fait quand** : `grep -q 'v1.0 and v1.1' README.md`. Dépend de T039.
- [X] T041 [US4] Écrire `toml/src/test/java/re/neotamia/nightconfig/toml/TomlVersionDefaultTest.java`.
  Il vérifie que `new TomlParser().getTomlVersion() == TomlVersion.v1_0`, qu'une construction propre
  à TOML 1.1 reprise des tests de l'origine est refusée par défaut, et qu'elle est acceptée après
  `setTomlVersion(TomlVersion.v1_1)`.
  Ce test fixe un choix du fork (défaut `v1_0`) : il est vert dès sa création, et c'est voulu.
  **Fait quand** : `./gradlew :toml:test :test-multiple:test japicmp` sort avec le code 0, dont
  `TomlRoundTripTest` inchangé.
  **Commit** : `test(toml): pin TOML 1.0 as the default parser version`. Dépend de T040.

**Checkpoint** : US4 est livrable. SC-004 est atteint pour TOML.

---

## Phase 7: User Story 5 - Registre de synchronisation et alerte (Priority: P3)

**Goal** : registre complet, vérification locale et hebdomadaire (contrat upstream-sync-registry
§ 1, § 3 et § 4 ; data-model § 7 et § 8).

**Independent Test** : `scripts/upstream/check.sh --ref upstream/master; echo $?` affiche `0`.

- [X] T042 [US5] `scripts/upstream/port.sh --type 'build(deps)' 9e61e56`. Le commit s'applique
  proprement.
  **Fait quand** : `grep -q 'foojay-resolver-convention") version "1.0.0"' settings.gradle.kts` et
  `./gradlew help` sortent avec le code 0. Dépend de la Phase 2.
- [X] T043 [P] [US5] Écrire `scripts/upstream/test/check_test.sh`, qui doit être rouge. Le test crée
  un dépôt jetable avec `mktemp -d` : un commit de base, trois commits ordinaires et un commit de
  fusion d'une branche latérale. Cas vérifiés :
  - registre complet → code 0 ;
  - une ligne retirée → code 1, et le SHA manquant dans la sortie ;
  - registres invalides (statut inconnu ; `écartée` sans raison ; `reprise` sans SHA ni `#n` ;
    SHA en double ; base absente) → code 2, un cas par règle R1 à R7 du contrat § 1 ;
  - la fusion n'est jamais demandée ;
  - `--format issue` produit un tableau Markdown avec un lien
    `https://github.com/TheElectronWill/night-config/commit/<sha>`.

  **Rouge attendu** : `scripts/upstream/test/run.sh` échoue, car `check.sh` est introuvable.
  **Précision (révision 2026-12-09)** : le cas R4 est vérifié dans les deux sens. Une ligne `reprise`
  est valide quand un pied `Upstream-Commit: <sha d'origine>` de l'historique la prouve (le test le
  pose dans le corps d'un commit de fusion, comme le fait une fusion squash), et invalide quand elle
  ne cite qu'un SHA du fork ou une note libre.
- [X] T044 [US5] Créer `scripts/upstream/check.sh` (exécutable, `set -euo pipefail`, messages en
  anglais), conforme au contrat § 3 et aux règles R1 à R7 du § 1, qui implémentent data-model § 7
  `En-tête.base du fork` (une seule base) et `Entrée.SHA d'origine` (au moins 7 caractères, unique),
  ainsi que `Entrée.statut` (`reprise`, `à reprendre` ou `écartée`). Options `--registry` (défaut
  `UPSTREAM-SYNC.md`), `--ref` (défaut `upstream/master`) et `--format text|issue`.
  **Fait quand** : `scripts/upstream/test/run.sh` sort avec le code 0. Dépend de T043.
- [X] T045 [US5] Créer `UPSTREAM-SYNC.md` à la racine, au format du contrat § 1 (data-model § 7
  `En-tête` et `Entrée`, dont `Entrée.statut` et `Entrée.détail`).
  - Les 12 lignes reprennent le « contenu initial prévu », avec les statuts finaux.
  - Chaque `reprise` est prouvée par le pied `Upstream-Commit: <sha d'origine>` de son commit du fork
    (`git log --format=%B | grep "^Upstream-Commit: <sha complet>"`). La colonne Détail ne cite pas de
    SHA du fork : une fusion squash les réécrit tous, alors qu'elle garde le corps du commit fusionné.
    Pour `6c02403`, le pied est dans le commit de T040.
  - `9c3631b` (`écartée`) cite `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlSafetyTest.java`.
  - Une section « Reprendre une modification » décrit la procédure : `git fetch upstream`,
    `port.sh --type …`, résolution des conflits, preuve du rouge (modèle de T032), mise à jour de la
    ligne du registre, puis `check.sh`.

  **Fait quand** : `scripts/upstream/check.sh --ref upstream/master; echo $?` affiche `0`, et
  `grep -c '| reprise |' UPSTREAM-SYNC.md` affiche `10`. Dépend de T029, T034, T041, T042 et T044.
- [X] T046 [P] [US5] Écrire `scripts/upstream/test/sync_issue_test.sh`, qui doit être rouge. Un faux
  `gh` (script temporaire passé par la variable `GH`) enregistre ses arguments dans un fichier.
  Il simule l'état « issue `upstream-sync` ouverte n° 7 » ou « aucune issue » selon une variable
  d'environnement du test. Cas, un par ligne du tableau du contrat upstream-sync-registry § 4 :
  - manquants et aucune issue → appels `label create upstream-sync` puis `issue create` ;
  - manquants et issue n° 7 → `issue edit 7` avec `--title` et `--body-file`, sans `issue create` ;
  - à jour et issue n° 7 → `issue comment 7` puis `issue close 7` ;
  - à jour et aucune issue → aucun appel en écriture ;
  - registre invalide (code 2) → sortie avec le code 2, aucun appel.

  Contrôle d'unicité : deux exécutions de suite du cas « manquants », la seconde en simulant
  l'issue créée par la première, donnent un seul `issue create` (data-model § 8
  `Notification.Clé` : au plus une issue ouverte).
  **Rouge attendu** : `scripts/upstream/test/run.sh` échoue, car `sync-issue.sh` est introuvable.
  Dépend de T044.
- [X] T047 [US5] Créer `scripts/upstream/sync-issue.sh` (exécutable, `set -euo pipefail`), conforme
  au contrat § 4 et à data-model § 8 (`Notification.Clé`, `Notification.Contenu`,
  `Notification.Fermeture`). Le CLI GitHub est appelé par `"${GH:-gh}"`. Recherche de l'issue :
  `issue list --label upstream-sync --state open --json number --jq '.[0].number'`.
  **Fait quand** : `scripts/upstream/test/run.sh` sort avec le code 0. Dépend de T046.
- [X] T048 [US5] Créer `.github/workflows/upstream-sync.yml`, conforme au contrat § 4 :
  `schedule` `0 6 * * 1` et `workflow_dispatch` ; permissions `contents: read` et `issues: write` ;
  `actions/checkout` avec `fetch-depth: 0` ; `git fetch --no-tags https://github.com/TheElectronWill/night-config.git master`.
  Les étapes suivantes s'enchaînent :
  1. `scripts/upstream/check.sh --ref FETCH_HEAD --format issue > "$RUNNER_TEMP/body.md"`, avec
     `set +e` pour garder le code de sortie ;
  2. `scripts/upstream/sync-issue.sh "$code" "$RUNNER_TEMP/body.md" "$(git rev-parse FETCH_HEAD)"`,
     avec `GH_TOKEN: ${{ github.token }}`.

  Le workflow ne contient aucune autre logique d'issue.
  **Fait quand** :
  `grep -q "cron: '0 6 \* \* 1'" .github/workflows/upstream-sync.yml && grep -q 'issues: write' .github/workflows/upstream-sync.yml && grep -q sync-issue.sh .github/workflows/upstream-sync.yml`,
  et `actionlint .github/workflows/upstream-sync.yml` ne signale rien (si `actionlint` est
  installé). Dépend de T047.
- [X] T049 [P] [US5] Dans `CONTRIBUTING.md`, ajouter une section « Upstream synchronization »
  renvoyant à `UPSTREAM-SYNC.md` et à `scripts/upstream/`.
  **Fait quand** : `grep -q UPSTREAM-SYNC.md CONTRIBUTING.md`.
  **Commit (T042 à T049 ; T042 est déjà un commit de `port.sh`)** :
  `build(sync): add upstream sync registry and weekly check`. Dépend de T045 et T048.

**Checkpoint** : US5 est livrable (SC-005). SC-006 deviendra mesurable à la prochaine release, qui
amène le workflow sur `main` (décision du plan).

---

## Phase 8: Polish & Cross-Cutting Concerns

- [X] T050 Vérification complète : `./gradlew test-everything japicmp`. **Fait quand** : code de
  sortie 0. Dépend de toutes les phases.
  **Écart constaté (2026-12-09)** : `--continue --rerun-tasks` exécute 2165 tests pour 1 échec,
  `TomlWriterTest.writeCategoryAndValueComments` (rouge sur `dev` avant cette branche, voir T003) ;
  `japicmp` passe. Le code de sortie est donc 1 et non 0 : l'échec préexistant est le seul.
- [X] T051 Dérouler [quickstart.md](quickstart.md), sections 1 à 6 (la section 7 attend la prochaine
  release).
  **Fait quand** : chaque commande donne le résultat attendu. Noter tout écart dans la PR.
  Dépend de T050.
  **Constat (2026-12-09)** : §2 vert avec `latest.release` et avec `3.10.5` ; §3, 9 tests ;
  §4, 22 cas, et l'essai manuel `a: !foo bar` lève bien `ParsingException` sur les deux chemins —
  sur le chemin `Config`, l'étiquette n'est nommée que par la cause directe (le
  `ConstructorException` de SnakeYAML), ce qui satisfait Y3 du contrat mais pas la formulation
  « mentioning "!foo" » du §4 ; §5, 6 tests ; §6, `check.sh` sort 0.
  **Écart corrigé (2026-12-09)** : la reprise de `7d4b04f` n'était pas refusée comme le §6 l'annonce.
  `port.sh` teste l'idempotence par `git log --format=%B HEAD | grep -qx` ; avec `pipefail`, `git log`
  meurt de SIGPIPE dès que l'historique dépasse le tampon du tube, et le garde laissait passer la
  reprise. Le test de `port.sh` ne le voyait pas (dépôt factice trop petit). Corrigé par le commit « fix(sync): keep the already-ported check working on a large history » :
  l'historique est capturé avant d'être cherché, et un `git am` qui n'a rien créé est signalé au lieu
  de rapporter le HEAD précédent comme commit de reprise. Le cas est couvert par `port_test.sh`.
- [X] T052 Vérifier l'historique de la branche :
  `git log --format=%s dev..HEAD | grep -vE '^(feat|fix|docs|test|build|ci|chore|refactor)(\([a-z0-9-]+\))?!?: '`
  ne doit rien afficher. `git log --format=%B dev..HEAD | grep -c '^Upstream-Commit:'` doit afficher
  `10`. Dépend de T050.
  **Constat (2026-12-09)** : aucune sortie de la première commande, `10` pour la seconde, sur
  32 commits depuis `dev`.

---

## Dependencies & Execution Order

### Phases

| Phase | Dépend de | Bloque |
|---|---|---|
| 1 Setup (T001 à T003) | — | tout |
| 2 Foundational (T004 à T011) | 1 | 3 à 7 (japicmp T004 à T007 pour toutes ; `port.sh` T008 à T011 pour 5, 6 et 7 seulement) |
| 3 US1 (T012 à T021) | T004 à T007 | 8 |
| 4 US2 (T022 à T030) | T004 à T007 | T045 |
| 5 US3 (T031 à T034) | 2 (`port.sh`) | T045 |
| 6 US4 (T035 à T041) | 2 (`port.sh`) | T045 |
| 7 US5 (T042 à T049) | 2 ; T045 attend aussi T029, T034 et T041 | 8 |
| 8 Polish (T050 à T052) | 3 à 7 | — |

### Chemin critique

T001 → T002 → T003 → T008 → T009 → T010 → T011 → T035 → T036 → T037 → T038 → T039 → T040 →
T041 → T045 → T049 → T050 → T051 → T052 (19 tâches). T004 à T007 courent en parallèle de T008 à T011,
et doivent être finies avant T041, qui lance `japicmp`.

US4 est la plus longue chaîne : six reprises en série, dont cinq avec conflits attendus. US1 (MVP) ne
dépend que de T004 à T007 et peut être livrée bien avant.

### Within each story

Test rouge, puis contrats et types, puis implémentation, puis vérification (`japicmp` et tests du
module), puis commit, puis documentation.

### Parallel Opportunities

- Phase 2 : T006 et T007 en parallèle après T004 ; la chaîne T008 à T011 en parallèle de T004 à T007.
- Après T004 à T007 : US1 et US2 en parallèle (fichiers disjoints, sauf `README.md` : T021 et T030
  touchent des sections différentes, à fusionner). US3 et US4 en parallèle seulement dans deux
  worktrees.
- US1 : T012 ∥ T013, puis T014 ∥ T015.
- US2 : T022 ∥ T024 ; T027 ∥ T026.
- US5 : T042 en parallèle de T043 ; T046 en parallèle de T045 ; T049 après T045.

## Parallel Example: User Story 1

```text
Agent A: T012 ConfigSerializer.java       Agent B: T013 ConfigDeserializer.java
Agent A: T014 SerdeEngineContractTest     Agent B: T015 DefaultEngineContractTest
then sequential: T016 → T017 → T018 → T019 → T020 → T021
```

## Parallel Example: User Story 2

```text
Agent A: T022 UnknownTagPolicy → T023 YamlFormat/YamlParser wiring
Agent B: T024 SafetyCounters + SafetySentinel
then: T025 (red) → T026 ∥ T027 → T028 → T029 → T030
```

## Implementation Strategy

### MVP First (User Story 1 only)

1. Phases 1 et 2.
2. Phase 3 (US1). On s'arrête sur `./gradlew test-everything japicmp`, et NTConfig 003 peut
   commencer.

### Incremental Delivery

1. MVP (US1), puis US2 (sécurité, P1).
2. US3 et US4 (reprises), puis US5 (registre complet et workflow), puis Polish.
3. Chaque phase se termine par un état vert et commité, qui peut être relu seul.

## Notes

- Relecture (Opus) : à chaque checkpoint, relire le diff de la phase contre le contrat cité ; pour
  les reprises, le diff contre le commit d'origine (`git show <sha>`) ; et vérifier que les
  « Rouge attendu » ont bien été constatés (journal de la tâche).
- Rien n'est poussé. La PR vers `dev` est une décision séparée.
