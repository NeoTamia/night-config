---

description: "Task list: moteurs de conversion Gson et Jackson"
---

# Tasks: Moteurs de conversion Gson et Jackson

**Input**: documents de `specs/003-serde-engines/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Tests**: obligatoires. La constitution (principe V, non négociable) impose un test qui échoue avant
chaque comportement nouveau ; FR-023, FR-031 et FR-032 exigent des suites de conformité,
d'équivalence et un test aux deux bornes de Gson.

**Organization**: les fondations (build, modules vides, chemin des erreurs, outillage de test
commun) d'abord, puis une phase par user story **dans l'ordre des dépendances** : US1 (Gson), US3
(accès aux clés), US2 (métadonnées et nommage), US4 (Jackson). US3 (P2) passe avant US2 (P1) parce
que la couche de métadonnées s'appuie sur l'accès aux clés (spec, US3 : « Elle sert aussi de base à
la couche de métadonnées ») ; voir l'écart E8. Le module Gson est livrable à la fin de la Phase 5
(FR-030), le module Jackson à la fin de la Phase 6.

## Conventions (à lire avant toute tâche)

- **Branche** : l'implémentation part de `dev` une fois la PR de la spec (#48) fusionnée, sur une
  branche `feat/003-serde-engines`. Ne jamais pousser ; la PR est une décision séparée.
- **JDK** : tout JDK qui fait tourner Gradle 9.9.1 (le JDK 27 de la machine convient) ; les modules
  compilent avec la toolchain 21 (Foojay). Ajouter `--console=plain` pour des journaux lisibles.
- **Rouge / vert** : « Rouge attendu » donne une commande qui DOIT échouer avec le symptôme indiqué
  avant l'implémentation. « Fait quand » donne la commande qui DOIT réussir à la fin de la tâche.
  Une erreur de compilation due à un symbole absent compte comme rouge.
- **Ne pas modifier** les tests existants (SC-006). Ne jamais affaiblir une attente d'une suite
  commune pour faire passer un moteur : un écart réel va dans la liste des écarts documentés
  (research R17, README) avec l'accord de la relecture, et le modèle concerné sort de la suite.
- **Fichiers d'origine** : seulement les ajouts de T011 (`SerdeException.java`,
  `SerdeAssertException.java`) et de T030 (`ObjectSerializer.java` : une méthode package-private),
  sans reformater ni retoucher les lignes existantes (constitution I, E7). Ne pas modifier
  `AnnotationProcessor.java`, `SerializerContext.java`, `DeserializerContext.java`,
  `ObjectDeserializer.java` ni `AbstractObjectDeserializer.java` : le moteur par défaut ne change pas
  (FR-041).
- **Style** : fichiers nouveaux en 4 espaces, comme les fichiers du fork de `core.serde`
  (`ConfigSerializer.java`, `SerdeContext.java`) ; lignes de 100 caractères au plus ; code, Javadoc
  et messages d'erreur en anglais. Annotations `org.jetbrains.annotations.NotNull` / `Nullable` et
  Javadoc sur toute API publique ajoutée. `final` sur les classes qui ne sont pas faites pour être
  étendues.
- **Gson** : le code de `serde-gson/src/main` ne doit utiliser que l'API de Gson **2.10.1** (il est
  compilé contre elle). `FieldNamingStrategy.alternateNames` (2.13.1+) n'est appelée que par
  réflexion.
- **JPMS (Gson)** : aucune référence symbolique à `com.google.gson.internal.*` dans `serde-gson`,
  code principal et tests compris (import, nom de classe, `instanceof`, type de retour utilisé comme
  `Gson.excluder()`). Le module Gson n'exporte pas ce paquet : sous NeoForge et Forge, qui chargent
  Gson comme module nommé, la référence lève `IllegalAccessError` (research R18, contrat
  engine-modules G10). Un objet d'une classe interne n'est manipulé que par un type public
  (`Number`, `TypeAdapter`, `Class` obtenue par `getClass()`). Contrôlé par T026.
- **Filtres de test** : `--tests` ne s'applique qu'à la tâche qui le précède. Pour filtrer la borne
  haute de Gson aussi, écrire `:serde-gson:test --tests X :serde-gson:gsonUpperBound --tests X`.
  `./gradlew :serde-gson:check` lance les deux bornes sans filtre.
- **Source sets** : une classe de test qui ne compile pas bloque tous les `--tests` de son module.
  Les tâches de code d'un même source set ne sont donc jamais `[P]` : elles s'enchaînent dans l'ordre
  des numéros. `[P]` ne marque que des documents ou un autre module.
- **Références** : « contrat X § n » renvoie à `contracts/X.md` ; « data-model `Entité.champ` »
  renvoie à [data-model.md](data-model.md), source canonique des contraintes ; « R n » renvoie à
  [research.md](research.md) ; « En » renvoie à la liste des écarts ci-dessous.
- **Commits** : conventionnels, au point « Commit » indiqué, jamais sur un état rouge : à chaque
  point de commit, `./gradlew build -x test` réussit en plus de la commande « Fait quand » (un module
  qui n'a qu'un `package-info.java` fait échouer `javadoc` ; un module sans aucun fichier Java ne le
  fait pas).

## Format: `[ID] [P?] [Story] Description`

- **[P]** : parallélisable (fichiers différents, autre module ou document, aucune dépendance sur une
  tâche non terminée).
- **[USn]** : user story de `spec.md`.

## Écarts relevés entre les documents

Constatés en préparant le plan et cette liste, en confrontant la spec au code de `dev` et aux sources
de Gson et Jackson. Tous sont tranchés ; E1 et E4 l'ont été par l'utilisateur. E3 est reporté
(plan, « Points ouverts »). E4 a un prérequis : un correctif du moteur par défaut, livré par sa
propre PR avant cette implémentation (T001). Les corrections de la spec (E1, E2, E3, E7, E9) sont faites
(T004).

- **E1 — Classes sans constructeur avec Gson (FR-004 contre FR-017). Tranché par l'utilisateur.**
  FR-004 n'autorisait que les changements exigés par FR-011 à FR-016. Or Gson construit par défaut
  une classe sans constructeur sans argument par `Unsafe`, sans exécuter de constructeur, alors que
  FR-017 et le cas limite « classe sans constructeur utilisable et sans adaptateur » exigent une
  erreur, jamais un objet partiellement construit (règle D1). Deux options. (a) **Interdire
  `Unsafe`** (`disableJdkUnsafe()` sur l'instance dérivée) : FR-017 et D1 tenus, mais une classe qui
  n'a qu'un constructeur avec arguments (courant chez les utilisateurs de Gson) est refusée par le
  moteur Gson, à la lecture et pour l'accès aux clés, tant que l'utilisateur n'enregistre pas un
  `InstanceCreator` ; les records ne sont pas concernés. (b) **Garder le réglage de Gson** : ces
  classes se lisent comme avec Gson seul, mais un champ absent de la configuration reçoit `0` ou
  `null` au lieu de la valeur de son initialiseur, sans erreur, ce qui contredit FR-017 (à modifier
  alors). **Décision de l'utilisateur : (a).** Le moteur Gson désactive la construction par
  `Unsafe` (`disableJdkUnsafe()`, T020) ; FR-004 est corrigé en conséquence dans la spec (T004).
  Conséquence documentée (T041) : une classe sans constructeur sans argument utilisable demande un
  `InstanceCreator` enregistré sur la `Gson` fournie. Testé par T023 et T032.
- **E2 — Dates natives (TOML, YAML) avec Gson.** Le cas limite dit « sans adaptateur, l'erreur nomme
  le chemin et le type », ce qui laisse croire qu'un adaptateur Gson suffirait. Un `JsonElement` ne
  peut porter qu'une chaîne, un nombre ou un booléen : un `LocalDate` de la configuration ne peut
  pas atteindre un adaptateur sans être transformé en texte, ce que le même cas limite interdit.
  Décision : à la lecture, toute valeur de configuration sans représentation JSON lève une
  `SerdeException` qui nomme le chemin et le type, avec ou sans adaptateur ; à l'écriture, un
  adaptateur Gson écrit ce qu'il produit (une chaîne). Jackson n'a pas cette limite (`POJONode`,
  R15). Documenté (T041). Testé par T023 et T043.
- **E3 — Records en lecture.** US2 demande des métadonnées appliquées « à l'identique » avec les
  trois moteurs. Le moteur par défaut n'applique ni `@SerdeDefault` ni `@SerdeAssert` en lisant un
  record (`ConfigToPojoDeserializer.deserializeToRecord` ne résout que la clé), mais les applique en
  l'écrivant. Décision : la couche fait de même (contrat metadata-layer M5) ; la correction du moteur
  par défaut est un point ouvert du plan. Testé par T035.
- **E4 — `@SerdeConfig` sans `key` ignore la stratégie de nommage. Tranché par l'utilisateur.**
  Sur `dev`, `AnnotationProcessor.resolveSerdeConfigKey` rend le nom Java brut quand `key` est
  vide : un champ `maxHP` qui porte `@SerdeConfig(comments = …)` s'écrit `maxHP` même en kebab-case,
  alors que le pont de nommage appliquerait `max-hp`, ce qui casserait US2-6. Options : recopier ce
  défaut dans les ponts et l'accès aux clés, ou corriger le moteur par défaut. **Décision de
  l'utilisateur : corriger le moteur par défaut.** Un champ qui porte `@SerdeConfig` avec une `key`
  vide suit la stratégie de nommage comme tout autre champ (`AnnotationProcessor.resolveSerdeConfigKey`,
  `AbstractDeSerializerContext.configKey`). Le correctif est livré par sa propre PR de night-config
  (branche `fix/serde-config-key-naming`), **avant** cette implémentation : c'est un prérequis
  vérifié par T001. Conséquence, portée par ce correctif et son changelog, pas par cette spec : la
  clé de ces champs change dans les fichiers déjà écrits avec une stratégie autre que l'identité.
  Ici : aucun cas particulier pour `@SerdeConfig` sans `key`, ni dans les ponts (contrat
  engine-modules G9 et J6), ni dans l'accès aux clés (key-access K4). Testé par T028 et T037 avec la
  règle corrigée.
- **E5 — Visibilité de Jackson.** US4-1 veut le même résultat que le moteur par défaut, qui lit tous
  les champs, privés compris ; Jackson ne voit pas un champ privé sans accesseur, et FR-004 interdit
  de changer sa visibilité. Décision : réglage de l'utilisateur conservé ; les modèles de la suite
  d'équivalence ont des champs publics ou sont des records ; l'écart est documenté (T051) et prouvé
  par un test (T043).
- **E6 — `@JsonInclude` explicite contre FR-013.** FR-013 : un champ nul produit la même entrée
  « quel que soit le réglage d'omission des nuls du moteur ». Décision : le réglage global est forcé
  (`ALWAYS`) ; une annotation `@JsonInclude` sur une classe ou une propriété est une annotation du
  moteur, respectée (FR-010), et l'accès aux clés la signale `writeSkip = CONDITIONAL`. Testé par
  T043 et T047.
- **E7 — Fichiers d'origine.** Les hypothèses de la spec prévoient d'ajouter à `core` l'accès aux
  clés et la couche de métadonnées « dans des fichiers propres au fork ». FR-012 exige aussi un
  chemin structuré sur les erreurs, y compris d'assertion, ce qui n'est possible qu'en ajoutant un
  champ à `SerdeException` et un constructeur à `SerdeAssertException` (`final`), deux fichiers
  d'origine. De même, `DefaultKeyDescriber` ne peut pas savoir si un type est une section sans une
  recherche de sérialiseur par classe : les fournisseurs de `ObjectSerializer` sont privés et
  `findValueSerializer` prend une valeur. Décision : ajouts minimaux, sans retoucher de ligne
  existante (contrat key-access § 6 et K4 : `findValueSerializerForClass`, package-private), justifiés
  dans « Complexity Tracking » du plan ; hypothèse de la spec corrigée (T004). Fait par T010-T011 et
  T030.
- **E8 — Ordre des stories.** US2 (P1) s'appuie sur US3 (P2). Décision : phases US1, US3, US2, US4.
  Les priorités de la spec ne changent pas.
- **E9 — Valeur nulle vers TOML (règle S3).** La règle S3 de la spec 001 dit que `Config.set`
  transforme un `null`. En fait, avec un format qui n'accepte pas `null` (TOML), le moteur par défaut
  échoue (R6). FR-013 demande « la même chose qu'avec le moteur par défaut ». Décision : les moteurs
  lèvent une `SerdeException` au chemin (contrôle `supportsType`, R4). T004 l'a ajouté aux cas limites
  de la spec. Testé par T017.
- **E10 — Décimal vers entier.** FR-014 interdit toute perte de précision. Gson (lecteur d'arbre)
  tronque `3.5` vers un `int` ; Jackson aussi (`ACCEPT_FLOAT_AS_INT`). Décision : Gson applique la
  règle du moteur par défaut (`3.0` accepté, `3.5` refusé, R5) ; Jackson désactive
  `ACCEPT_FLOAT_AS_INT` et refuse aussi `3.0`, que le moteur par défaut accepte (écart documenté,
  T051). Testé par T017 et T043.
- **E11 — Exemple du README.** La section « Using another serialization engine » (spec 001) montre
  `new GsonSerializer(gson)` et `new GsonDeserializer(gson)`, qui n'existeront pas. Décision : T041
  la réécrit avec `GsonSerdeEngine`.
- **E12 — Scalaires hors équivalence.** FR-031 cite les « scalaires » sans les lister. `char` ne
  peut pas donner le même type : le moteur par défaut écrit un `Character`, Gson et Jackson une
  chaîne. À l'inverse, `BigInteger` et `BigDecimal`, que le
  moteur par défaut écrit en texte, peuvent l'être : les moteurs font de même (R4), ce qui évite
  aussi une erreur S1 en JSON, TOML et HOCON, dont les formats n'acceptent pas ces classes.
  Décision : `char` hors de la suite d'équivalence, comme les dates, documenté comme écart connu
  (FR-033, T041 et T051) et couvert par T017 et T043 ; `BigInteger` et `BigDecimal` dans la suite
  (T014).
- **E13 — Dictionnaire à clés non textuelles.** Le moteur par défaut lève une `SerdeException` pour
  un `Map<Integer, String>` ; Gson et Jackson écrivent la clé par `String.valueOf` et la relisent,
  sans erreur. Le cas limite de la spec admet une conversion en texte (« ou erreur explicite… si le
  moteur ne sait pas écrire ces clés en texte »). Décision : comportement des moteurs conservé,
  écart documenté (T041, T051), testé par T017 et T043 (écrit en clés texte, relu).

---

## Phase 1: Setup

**Purpose** : un environnement reproductible, une base de tests connue, les documents source
réconciliés.

- [ ] T001 Vérifier l'environnement, à la racine du dépôt.
  1. `git log -1 --format=%s` sur `dev` : la PR #48 est fusionnée (`ls specs/003-serde-engines/tasks.md`).
  2. `git switch -c feat/003-serde-engines dev`.
  3. `./gradlew --version` démarre (Gradle 9.9.1).
  4. Le point d'extension de la spec 001 est là :
     `grep -q 'public interface ConfigSerializer' core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigSerializer.java`.
  5. `git submodule update --init`.
  6. Prérequis E4 : la PR de night-config de la branche `fix/serde-config-key-naming` (un champ
     `@SerdeConfig` à `key` vide suit la stratégie de nommage) est fusionnée dans `dev` :
     `gh pr list --repo NeoTamia/night-config --head fix/serde-config-key-naming --state merged`
     affiche une PR. Sinon, s'arrêter et le signaler : T028, T037 et la suite des métadonnées
     supposent la règle corrigée.

  **Fait quand** : les six étapes réussissent.
- [ ] T002 Établir la base : `./gradlew test-everything japicmp --continue`.
  **Fait quand** : la commande a tourné jusqu'au bout. Noter dans le journal de la tâche la liste
  exacte des tests en échec, s'il y en a (aucun correctif ici). À partir de là, chaque checkpoint
  « vert » se lit « aucun échec nouveau par rapport à T002 ».
- [ ] T003 Prendre l'instantané des dépendances (SC-002), avant tout changement de build :
  `mkdir -p build/sc002 && ./gradlew -q :core:dependencies :json:dependencies :toml:dependencies :yaml:dependencies :hocon:dependencies --configuration runtimeClasspath > build/sc002/before.txt`.
  Ne pas lancer `./gradlew clean` avant T052 (sinon refaire cet instantané sur `dev`).
  **Fait quand** : `test -s build/sc002/before.txt && ! grep -Eq 'gson|jackson' build/sc002/before.txt`.
- [X] T004 Reporter dans `specs/003-serde-engines/spec.md` les écarts qui la contredisent (E1 :
  FR-004 renvoie à FR-011 à FR-017 ; E2 : dates natives avec Gson ; E3 : records lus sans
  métadonnées ; E7 : ajouts dans trois fichiers d'origine ; E9 : `null` vers TOML).
  **Fait** dans la branche de la spec (PR #48), commit
  `docs(specs): record the engine plan decisions in the spec`. Rien à faire à l'implémentation.

**Checkpoint** : environnement prêt, base connue.

---

## Phase 2: Foundational (bloque toutes les user stories)

**Purpose** : le build des nouveaux modules, le chemin structuré des erreurs, l'outillage de test
commun. Rien de visible pour un utilisateur.

### Build (research R1 à R3)

- [ ] T005 [P] Dans `gradle/libs.versions.toml`, ajouter :
  - `[versions]` : `gson = "2.10.1"`, `gsonUpperBound = "2.15.0"`, `jackson = "3.3.0"`, chacun avec
    un commentaire d'une ligne (borne basse compilée, borne haute testée, voir README ; Jackson 3.x) ;
  - `[libraries]` : `gson = { module = "com.google.code.gson:gson", version.ref = "gson" }`,
    `gsonUpperBound = { module = "com.google.code.gson:gson", version.ref = "gsonUpperBound" }`,
    `jacksonDatabind = { module = "tools.jackson.core:jackson-databind", version.ref = "jackson" }`,
    `junitJupiterApi = { module = "org.junit.jupiter:junit-jupiter-api", version.ref = "junit5" }`,
    `junitJupiterParams = { module = "org.junit.jupiter:junit-jupiter-params", version.ref = "junit5" }`.

  **Fait quand** : `./gradlew -q help` réussit.
- [ ] T006 [P] Dans `.github/renovate.json5`, ajouter
  `packageRules: [{ matchPackageNames: ['com.google.code.gson:gson'], enabled: false }]`, avec un
  commentaire : les bornes de Gson suivent Minecraft, pas la dernière version (R3).
  **Fait quand** : `grep -q "com.google.code.gson:gson" .github/renovate.json5`.
- [ ] T007 [P] Dans `buildSrc/src/main/kotlin/night-config-lib.gradle.kts`, bloc `tasks.jar`,
  calculer `val moduleName = "re.neotamia.nightconfig." + project.name.replace('-', '.')` et
  l'utiliser pour `Automatic-Module-Name` et `Bundle-SymbolicName` (R2). `Bundle-Name` ne change pas.
  **Fait quand** : `./gradlew -q :core:jar` puis
  `unzip -p "$(ls core/build/libs/core-*.jar | grep -Ev -- '-(sources|javadoc)\.jar$' | head -1)" META-INF/MANIFEST.MF | tr -d '\r' | grep -qx 'Automatic-Module-Name: re.neotamia.nightconfig.core'`
  (le manifeste des modules existants ne change pas).
  **Commit (T005 à T007)** : `build: prepare versions and module names for the serde engines`.
- [ ] T008 Créer le module non publié `test-serde` (R17, data-model § 8) :
  - `settings.gradle.kts` : `include("test-serde")`, à côté de `test-shared` ;
  - `test-serde/build.gradle.kts`, sur le modèle de `test-multiple/build.gradle.kts` : plugins
    `java-library` (sans `night-config-lib`), toolchain 21, suite `test` avec
    `useJUnitJupiter(junitVersion)` ; dépendances `api(project(":core"))`, `api(project(":json"))`,
    `api(project(":toml"))`, `api(project(":yaml"))`, `api(project(":hocon"))`,
    `api(libs.junitJupiterApi)`, `api(libs.junitJupiterParams)`.

  **Fait quand** : `./gradlew :test-serde:build`.
- [ ] T009 Créer le module `serde-gson` (contrat engine-modules § 1 ; data-model § 8 ; R2, R3) :
  - `settings.gradle.kts` : `include("serde-gson")` ;
  - `build.gradle.kts` (racine) : ajouter `"serde-gson"` à la liste `jacocoAggregation` ;
  - `serde-gson/build.gradle.kts` : plugins `night-config-lib` et `me.champeau.mrjar` 0.1.1,
    `multiRelease { targetVersions(21) }` (comme `json/build.gradle.kts`) ; dépendances
    `api(project(":core"))`, `compileOnly(libs.gson)`, `compileOnly(libs.jetbrainsAnnotations)`,
    `testImplementation(libs.gson)`, `testImplementation(project(":test-serde"))`,
    `testCompileOnly(libs.jetbrainsAnnotations)` ;
  - suite de test JVM `gsonUpperBound` : `testing.suites.register<JvmTestSuite>("gsonUpperBound")`,
    `useJUnitJupiter(junitVersion)` (version lue comme dans la convention),
    `sources { java { setSrcDirs(listOf("src/test/java")) } }`, dépendances `implementation(project())`,
    `implementation(libs.gsonUpperBound)`, `implementation(project(":test-serde"))`,
    `compileOnly(libs.jetbrainsAnnotations)` ; puis
    `tasks.named("check") { dependsOn(testing.suites.named("gsonUpperBound")) }`. Pas de
    `finalizedBy` sur `test` : il ignore `--tests` (R3). Si le plugin `mrjar` empêche la suite de se
    configurer, la remplacer par une tâche `Test` `gsonUpperBound` avec une configuration résolvable
    qui contient Gson 2.15.0 (R3, repli) ;
  - `.github/workflows/test.yml` : `test-command: "./gradlew test gsonUpperBound testCodeCoverageReport japicmp --continue"`
    (la CI lance `test`, pas `check`) ;
  - **aucun fichier Java** dans `serde-gson/src/main` : `package-info.java` arrive avec la première
    classe publique (T020) ; seul, il fait échouer `javadoc` (« No public or protected classes found
    to document »).

  **Fait quand** :
  1. `./gradlew :serde-gson:build` réussit (`compileJava` et `javadoc` en NO-SOURCE) ;
  2. même contrôle qu'en T007 sur le jar de `serde-gson/build/libs/` :
     `Automatic-Module-Name: re.neotamia.nightconfig.serde.gson` ;
  3. `./gradlew -q :serde-gson:dependencies --configuration runtimeClasspath | grep -c com.google.code.gson`
     affiche `0` ;
  4. `./gradlew :serde-gson:generatePomFileForMavenPublication :serde-gson:generateMetadataFileForMavenPublication`
     (noms vérifiés par `./gradlew :serde-gson:tasks --all | grep -i generate`), puis
     `! grep -rq com.google.code.gson serde-gson/build/publications/` (FR-003 ; chercher le groupe,
     le nom `serde-gson` contient déjà `gson`) ;
  5. `./gradlew :serde-gson:tasks --all | grep -q gsonUpperBound`, et
     `./gradlew :serde-gson:check --dry-run | grep -q ':serde-gson:gsonUpperBound'` ;
  6. `grep -q 'gsonUpperBound' .github/workflows/test.yml`.

  **Commit (T008 et T009)** : `build(serde-gson): add the Gson engine module and the serde test kit`.

### Chemin des erreurs (contrat key-access § 6, R11)

- [ ] T010 Écrire `core/src/test/java/re/neotamia/nightconfig/core/serde/SerdeExceptionPathTest.java`
  (data-model `SerdeException.configPath`) :
  - `new SerdeException("m", cause, List.of("a", 1, "b")).getConfigPath()` vaut `["a", 1, "b"]`,
    et la liste rendue n'est pas modifiable (`UnsupportedOperationException`) ;
  - la liste passée est copiée (la modifier ensuite ne change rien) ;
  - un élément ni `String` ni `Integer` → `IllegalArgumentException` (P2) ;
  - `new SerdeException("m")` et `new SerdeException("m", cause)` : `getConfigPath()` vide (P1) ;
  - `new SerdeAssertException("m", List.of("x"))` (constructeur package-private : le test est dans le
    paquet `re.neotamia.nightconfig.core.serde`) : `getConfigPath()` vaut `["x"]`, `getMessage()`
    vaut `"m"` ; les constructeurs existants donnent un chemin vide.

  **Rouge attendu** : `./gradlew :core:compileTestJava` échoue sur le constructeur à trois arguments
  et sur `getConfigPath`.
- [ ] T011 Dans `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeException.java`, ajouter
  un champ privé final `configPath`, le constructeur public
  `SerdeException(String message, Throwable cause, List<?> configPath)` et
  `public @NotNull List<Object> getConfigPath()`, avec Javadoc (P1, P2). Les constructeurs existants
  mettent une liste vide (data-model `SerdeException.configPath`). Dans
  `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeAssertException.java`,
  ajouter le constructeur package-private `SerdeAssertException(String message, List<?> configPath)`.
  Rien d'autre ne change (constitution I, E7).
  **Fait quand** : `./gradlew :core:test japicmp` (japicmp sans rupture). Dépend de T010.
  **Commit (T010 et T011)** : `feat(core): let serde errors carry the config path`.

### Outillage de test commun (R17)

- [ ] T012 Écrire `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/ConfigAssertionsTest.java` :
  - `assertSameConfig(expected, actual)` réussit sur deux configurations égales (sections
    imbriquées, listes de sections) ; échoue, avec un message qui donne le chemin de la différence,
    sur : clés dans un autre ordre, valeur différente, même valeur d'une autre classe (`1` en
    `Integer` contre `1L`), sous-section contre dictionnaire ;
  - `assertNoClassesFrom(config, String... packagePrefixes)` échoue si une valeur, à n'importe
    quelle profondeur (sections, listes), est d'une classe dont le nom commence par l'un des
    préfixes ; le test le prouve avec une classe locale et le préfixe de son propre paquet (pas de
    dépendance à Gson ni à Jackson) ;
  - `Formats.all()` rend les quatre formats de R17, et `Formats.commented()` ceux qui acceptent les
    commentaires (`supportsComments()`).

  **Rouge attendu** : `./gradlew :test-serde:test` échoue à la compilation (`ConfigAssertions`,
  `Formats` absents).
- [ ] T013 Créer `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/Formats.java` et
  `ConfigAssertions.java` (méthodes statiques publiques, Javadoc courte) pour T012. La comparaison
  parcourt `UnmodifiableConfig.entrySet()` dans l'ordre, descend dans les `UnmodifiableConfig` et les
  `List`, compare les classes des scalaires.
  **Fait quand** : `./gradlew :test-serde:test`. Dépend de T012.
- [ ] T014 Créer les modèles d'équivalence dans
  `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/model/` (R17), tous à champs
  publics ou en records, avec un constructeur sans argument, `equals` et `hashCode` :
  `Scalars` (`boolean`, `int`, `long`, `float`, `double`, `String`, les mêmes en enveloppes,
  `BigInteger` et `BigDecimal`),
  `Mode` (énumération), `Nested` (une section `Scalars` et un `Mode`), `Base` / `Derived` (héritage :
  champs dans les deux classes), `Point` (record), `Collections` (`List<String>`, `List<Point>`,
  `List<Nested>`, `Map<String, Integer>`, `Map<String, Nested>`, `Map<String, Object>` dont les
  valeurs sont un `Integer`, un `Long` hors de l'intervalle d'un `int`, un `Double` et une `String`),
  `Holder` (un champ de chaque modèle précédent). Plus `Models.all()`, qui rend une instance remplie
  de chaque modèle avec des valeurs distinctes de celles du constructeur, et `Models.blank(Class)`,
  une instance aux valeurs du constructeur.
  **Fait quand** : `./gradlew :test-serde:build`. Dépend de T013.
  **Commit (T012 à T014)** : `test(serde): add shared models and config assertions for engine tests`.

**Checkpoint** : `./gradlew test-everything japicmp --continue` sans échec nouveau (T002). US1 peut
démarrer ; la chaîne `core` de US3 (T028 à T030) aussi, en parallèle, dans un autre worktree.

---

## Phase 3: User Story 1 - Convertir avec Gson (Priority: P1) 🎯 MVP

**Goal** : `GsonSerdeEngine` écrit et lit tous les modèles comme le moteur par défaut, dans chaque
format, aux deux bornes de Gson, avec des erreurs du fork qui portent leur chemin.

**Independent Test** : `./gradlew :serde-gson:check` (bornes 2.10.1 et 2.15.0).

- [ ] T015 [US1] Créer
  `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/AbstractEngineEquivalenceTest.java`
  (FR-031, SC-001) : classe abstraite JUnit, méthodes abstraites `ConfigSerializer engineSerializer()`
  et `ConfigDeserializer engineDeserializer()`. Référence : `ObjectSerializer.standard()` et
  `ObjectDeserializer.standard()`. Tests paramétrés sur `Formats.all()` × `Models.all()` :
  - (a) `serializeFields(modèle, format.createConfig())` par le moteur et par la référence :
    `assertSameConfig`, puis `assertNoClassesFrom(config, "com.google.gson.", "tools.jackson.")`
    (US1-1, FR-011, FR-016) ;
  - (b) même chose avec `serialize(modèle, format::createConfig)` ;
  - (c) la configuration écrite par le moteur, relue par `deserialize(config, classe)`, est égale au
    modèle (US1-2) ;
  - (d) relue par `deserializeFields(config, Models.blank(classe))` : égale au modèle (US1-2,
    FR-018) ;
  - (e) pour `Point` : `deserializeToRecord(config, Point.class)` égale (FR-017) ;
  - (f) accès typé : configuration du format avec `new SerdeContext(moteur, moteur)` attaché ;
    `setTyped("m", modèle)` puis `getTyped("m", classe)` égale, et pour une `List<Point>`,
    `getTyped("l", typeListePoint)` égale, avec un `ParameterizedType` local (US1-6, FR-005) ;
  - (g) aller-retour par le texte : la configuration écrite par le moteur est écrite par le format
    (`format.createWriter().writeToString(config)`), relue par `format.createParser().parse(texte)`,
    puis lue par le moteur : égale au modèle. Ce cas attrape les dérives de type à la relecture
    (`Float` relu en `Double`, `Integer` en `Long`) que les cas (c) et (d), en mémoire, ne voient
    pas.

  Ajouter `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/DefaultEngineEquivalenceTest.java`,
  qui l'étend avec le moteur par défaut : contrôle de la mécanique de la suite.
  **Fait quand** : `./gradlew :test-serde:test` (la sous-classe du moteur par défaut passe).
  Dépend de T014.
- [ ] T016 [US1] Écrire
  `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonEquivalenceTest.java`, qui étend
  la suite avec `GsonSerdeEngine.of(new Gson())`.
  **Rouge attendu** : `./gradlew :serde-gson:compileTestJava` échoue (`GsonSerdeEngine` absent).
  Dépend de T015.
- [ ] T017 [US1] Écrire
  `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonConversionTest.java` (contrat
  engine-modules G1 à G3, G5 ; data-model `Instance.nulls`, `Instance.numbers`) :
  - renommage `@SerializedName("display-name")` : clé écrite et relue sous ce nom (US1-4) ;
  - adaptateur `TypeAdapter<Color>` enregistré sur la `Gson` (écrit `"#RRGGBB"`) : utilisé à
    l'écriture et à la lecture (US1-5) ;
  - fabrique `TypeAdapterFactory` enregistrée sur la `Gson` (par exemple, toutes les classes qui
    implémentent une interface `Named` s'écrivent par leur nom) : utilisée dans les deux sens (FR-010) ;
  - `Map<Integer, String>` : écrit avec des clés texte (`"1"`, `"2"`), relu égal (E13 ; le moteur par
    défaut lève une `SerdeException`, écart documenté) ;
  - nombres (G3, FR-014) : champs `int`, `long`, `short`, `byte`, `float`, `double` écrits en
    `Integer`, `Long`, `Short`, `Byte`, `Float`, `Double` ; un `Map<String, Object>` relu garde
    `Integer`, `Long`, `BigInteger` et `Double` tels qu'ils sont dans la configuration ; `3.0` vers un
    `int` donne `3`, `3.5` vers un `int` lève `SerdeException` (E10) ; `BigInteger` et `BigDecimal`
    écrits en `String` comme le moteur par défaut, et relus (R4) ; un champ `char` écrit en `String`
    (E12) ;
  - nuls (FR-013, E9) : avec une `Gson` sans `serializeNulls`, un champ nul donne, en JSON, la même
    entrée que le moteur par défaut ; en TOML, une `SerdeException` comme le moteur par défaut ;
  - ordre (FR-016) : `Derived` écrit les champs de `Derived` puis ceux de `Base`, comme le moteur par
    défaut ;
  - options de sortie (`setPrettyPrinting()`, `disableHtmlEscaping()`) sans effet sur la
    configuration ;
  - l'instance fournie n'est pas modifiée (G1) : après usage, `gson.toJson(objetAvecChampNul)`
    n'écrit toujours pas le champ nul ;
  - `serialize("x", supplier)` rend `"x"` ; `serialize(List.of(point), supplier)` rend une
    `ArrayList` de `Config` créées par `supplier` (S1).

  **Rouge attendu** : `./gradlew :serde-gson:compileTestJava` échoue (`GsonSerdeEngine` absent).
- [ ] T018 [US1] Créer `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/JsonTreeConverter.java`
  (package-private ; R4, contrat engine-modules G2) :
  - `Object toConfigValue(JsonElement, Supplier<? extends Config> sectionFactory, List<Object> path)`
    pour la racine, et l'écriture des membres d'un `JsonObject` dans une `Config` existante (avec
    `config.createSubConfig()` pour les sections imbriquées) ;
  - `JsonElement toTree(Object configValue, List<Object> path)` ;
  - contrôle `configFormat().supportsType(...)` de chaque scalaire et de `null` : sinon
    `SerdeException` avec le chemin et la classe (E9) ; valeur sans représentation JSON → idem (E2) ;
  - normalisation des nombres (R4, R5) : un `Number` d'une autre classe que les huit classes
    standard passe par `new BigDecimal(n.toString())` ; aucune référence à une classe de
    `com.google.gson.internal` (conventions, JPMS).

  Prévoir dès maintenant deux points d'accroche sans effet pour l'instant, utilisés par T040 :
  à l'écriture, avant chaque membre, un appel « remplacer la valeur à ce chemin ? » ; à la lecture,
  « omettre l'entrée à ce chemin ? ».
  **Fait quand** : `./gradlew :serde-gson:compileJava`.
- [ ] T019 [US1] Créer `ExactNumberStrategy.java` (`ToNumberStrategy`) et `IntegralNumbers.java`
  (`TypeAdapterFactory`) dans `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/`
  (package-private ; R5 ; data-model `Instance.numbers`). `IntegralNumbers` ne s'applique que si
  l'adaptateur délégué est identique (`==`) à celui de `new Gson().getAdapter(type)` ; contrôle sans
  perte repris de la règle de `RiskyNumberDeserializer` (sans dépendre de cette classe
  package-private).
  **Fait quand** : `./gradlew :serde-gson:compileJava`. Dépend de T018.
- [ ] T020 [US1] Créer `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/GsonSerdeEngine.java`
  (contrat engine-modules § 2 ; data-model `GsonSerdeEngine.gson`, `GsonSerdeEngine.metadata`
  (créé ici, utilisé en T040)) :
  - `of(Gson)`, `builder(Gson)` avec `build()` (l'option `namingStrategy` arrive en T038),
    `serdeContext()` ;
  - instance dérivée par `gson.newBuilder()` : `serializeNulls()`, `setObjectToNumberStrategy` et
    `setNumberToNumberStrategy(new ExactNumberStrategy())`, `registerTypeAdapterFactory(IntegralNumbers)`,
    `disableJdkUnsafe()` (E1) (data-model `Instance.nulls`, `Instance.numbers`,
    `Instance.construction`, `Instance.rest`) ;
  - `serialize`, `serializeFields`, `deserialize`, `deserializeToRecord` par
    `toJsonTree(source, source.getClass())`, `fromJson(tree, type)` et `JsonTreeConverter` ;
    `deserializeFields` lève provisoirement `UnsupportedOperationException` (remplacé en T022) ;
  - toute exception autre que `SerdeException` → `SerdeException` avec l'exception en cause, chemin
    vide pour l'instant (complété en T025).

  Javadoc de classe : construction, contexte, plage de Gson, liste des réglages imposés. Créer aussi
  `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/package-info.java` (Javadoc du paquet :
  moteur Gson, Gson fourni par l'environnement, plage 2.10.1 à 2.15.0), maintenant qu'il y a une
  classe publique à documenter.
  **Fait quand** : `./gradlew :serde-gson:test --tests '*GsonConversionTest*'` réussit (borne basse ;
  les deux bornes sont contrôlées en T026). Dépend de T016, T017 et T019.
- [ ] T021 [US1] Écrire
  `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonExistingObjectTest.java` (G4,
  FR-018) :
  - objet aux champs `a = 1`, `b = 2`, configuration `{a = 10}` : après `deserializeFields`, `a = 10`
    et `b = 2` (US1-3) ;
  - classe `Node { int value; Node child; }`, configuration avec un `child` : la destination est
    remplie, `child` est un nouvel objet distinct de la destination ;
  - destination d'un type pris par un adaptateur Gson → `SerdeException` ;
  - les cas (d) de `GsonEquivalenceTest`.

  **Rouge attendu** : `./gradlew :serde-gson:test --tests '*GsonExistingObjectTest*'` échoue
  (`UnsupportedOperationException`).
- [ ] T022 [US1] Créer `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/ExistingInstanceReader.java`
  (package-private, R8) et brancher `GsonSerdeEngine.deserializeFields` dessus : instance Gson par
  appel avec un `InstanceCreator` à un coup ; constructeur sans argument ensuite ; adaptateur
  utilisateur pour le type de la destination → `SerdeException`.
  **Fait quand** : `./gradlew :serde-gson:test --tests '*GsonExistingObjectTest*' --tests '*GsonEquivalenceTest*'`
  réussit (borne basse ; les deux bornes en T026). Dépend de T021.
- [ ] T023 [US1] Écrire `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/GsonErrorTest.java`
  (G6, FR-012, FR-015, FR-017, SC-003). Pour chaque cas : l'exception est une `SerdeException`, sa
  cause est une exception de `com.google.gson` (ou celle de l'adaptateur), et `getConfigPath()` vaut
  le chemin attendu :
  - champ d'un type interface, puis classe abstraite, puis classe sans constructeur sans argument
    (E1) : chemin `["inner"]`, message qui nomme le type (US1-7) ;
  - `"abc"` vers un `int` dans une section : `["section", "port"]` (US1-7) ;
  - erreur dans une liste : `["servers", 1, "port"]` ;
  - constante inconnue (dont une constante renommée par `@SerializedName`) : chemin du champ, et le
    message liste les noms acceptés (FR-015) ;
  - valeur `LocalDate` dans une configuration TOML lue vers un champ `LocalDate` : chemin et
    `java.time.LocalDate` dans le message (E2) ;
  - écriture d'un champ dont l'adaptateur lève une `IllegalStateException` : chemin du champ.

  **Rouge attendu** : `./gradlew :serde-gson:test --tests '*GsonErrorTest*'` échoue (chemins vides,
  constante inconnue lue comme `null`, classe sans constructeur construite).
- [ ] T024 [US1] Créer `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/StrictEnums.java`
  (`TypeAdapterFactory` package-private, R9) et l'enregistrer dans l'instance dérivée
  (data-model `Instance.enums`). Les noms acceptés sont ceux qu'écrit `toJsonTree(constante)`.
  **Fait quand** : `./gradlew :serde-gson:compileJava`.
- [ ] T025 [US1] Créer dans `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/` :
  - `GsonFields.java` : les champs candidats d'une classe (non synthétiques, sous-classe d'abord),
    leur clé par `@SerializedName` ou `gson.fieldNamingStrategy().translateName`, leurs noms
    alternatifs et leur type générique résolu ; réutilisé par T033 ;
  - `GsonFieldProbe.java` : la sonde de research R12, avec une copie de l'instance dérivée :
    - écriture : instance neuve (`fromJson(new JsonObject(), classe)`) écrite avec une fabrique qui
      remplace les adaptateurs de champ par un adaptateur qui écrit `null` quand elle le peut ; les
      clés de l'objet obtenu, dans l'ordre, sont les clés écrites ;
    - lecture : pour **chaque** clé candidate, un appel `gson.fromJson(lecteur, classe)` sur le
      texte `{"<clé>": null}` (écrit par un `JsonWriter`), où `lecteur` est une sous-classe de
      `JsonReader` dont `skipValue()` note `getPath()` puis appelle `super.skipValue()` ; une
      exception après coup est ignorée ; la clé est ignorée à la lecture si `$.<clé>` est noté ;
    - classe non instanciable, ou constructeur qui refuse les valeurs par défaut →
      `SerdeException` qui nomme la classe et la limite, avec l'exception d'origine en cause ;
    réutilisée par T033. Aucun appel à `Gson.excluder()` (conventions, JPMS) ;
  - `GsonErrorLocator.java` : passe de diagnostic de R11, en écriture (objet) et en lecture (arbre),
    qui rend le chemin le plus profond où l'échec se reproduit, ou un chemin vide.

  Dans `GsonSerdeEngine`, construire la `SerdeException` avec ce chemin
  (`SerdeException(String, Throwable, List<?>)`) ; le message cite le chemin.
  **Fait quand** : `./gradlew :serde-gson:test --tests '*GsonErrorTest*'` réussit (borne basse ; les
  deux bornes en T026). Dépend de T023
  et T024.
- [ ] T026 [US1] Faire passer tout le module aux deux bornes : `./gradlew :serde-gson:check` (qui
  lance `test` et `gsonUpperBound`). Corriger le code du module, jamais les attentes de la suite
  commune (conventions).
  **Fait quand** :
  1. la commande réussit, et les rapports `serde-gson/build/reports/tests/test/` et
     `serde-gson/build/reports/tests/gsonUpperBound/` comptent le même nombre de tests (FR-032) ;
  2. `! grep -rnE 'com\.google\.gson\.internal' serde-gson/src` ne trouve rien (JPMS, R18, G10) ;
  3. `./gradlew build -x test` réussit (javadoc du module compris).
- [ ] T027 [US1] Vérifier les dépendances (US1-8, FR-002, FR-003) et la non-régression.
  1. `./gradlew -q :json:dependencies --configuration runtimeClasspath | grep -c gson` affiche `0`.
  2. Refaire les contrôles 3 et 4 de T009.
  3. `./gradlew test-everything japicmp --continue` : aucun échec nouveau (T002).

  **Fait quand** : les trois étapes réussissent.
  **Commit (T015 à T027)** : `feat(serde-gson): convert objects with Gson`.

**Checkpoint** : US1 fonctionne seule : un développeur convertit avec Gson, sans commentaires ni
valeurs par défaut du fork (elles arrivent en Phase 5).

---

## Phase 4: User Story 3 - Connaître les clés que le moteur écrit et lit (Priority: P2)

**Goal** : un accès aux clés de même forme pour le moteur par défaut et Gson, confronté à ce que
chaque moteur écrit et lit.

**Independent Test** : `./gradlew :core:test --tests '*DefaultKeyDescriberTest*'`, puis
`./gradlew :test-serde:test :serde-gson:check`.

- [ ] T028 [P] [US3] Écrire `core/src/test/java/re/neotamia/nightconfig/core/serde/DefaultKeyDescriberTest.java`
  (contrat key-access K1, K2, K4, K6, K7 ; data-model `TypeKeys`, `KeyEntry.key`,
  `KeyEntry.writeSkip`, `KeyEntry.readSkip`, `KeyEntry.kind`). Descripteur obtenu par
  `ConfigKeyDescriber.of(ObjectSerializer.builder().withNamingStrategy(NamingStrategy.KEBAB_CASE).build())` :
  - classe avec `maxHP`, `@SerdeKey("custom")`, `@SerdeConfig(key = "configured")`,
    `@SerdeConfig(comments = "c")` sur `userName` (clé `user-name` : la stratégie s'applique, règle
    corrigée par le prérequis E4), champ `transient`, champ statique : clés `max-hp`, `custom`,
    `configured`, `user-name`, dans l'ordre de déclaration ; aucun champ statique ni `transient`
    (K4) ;
  - héritage : entrées de la sous-classe puis de la superclasse (K1) ;
  - `@SerdeSkip` → `ALWAYS` / `ALWAYS` ; `@SerdeSkip(IS_NULL)` → `CONDITIONAL` / `CONDITIONAL` ;
    `@SerdeSkipSerializingIf(ALWAYS)` → `ALWAYS` / `NEVER` ;
    `@SerdeSkipDeserializingIf(IS_MISSING)` → `NEVER` / `CONDITIONAL` (K2) ;
  - record : une entrée `RECORD_COMPONENT` par composant, clé par la stratégie (US3-5) ;
  - type pris par un `TypeAdapter` enregistré sur le sérialiseur → `Value(ADAPTER)` (US3-4) ;
    énumération → `EnumConstants` avec `name()` ; `List<String>` → `Value(COLLECTION)` ;
    `Map<String, Integer>` → `Value(MAP)` ; `String` → `Value(SCALAR)` ;
  - exactitude (K3) : pour chaque classe décrite, les clés écrites par
    `ObjectSerializer.serializeFields` (sur une instance aux champs non nuls) sont exactement les
    entrées `writeSkip != ALWAYS`, dans le même ordre ;
  - `SerdeContext.builder().build().keyDescriber()` est présent ; un `SerdeContext` construit avec
    un moteur de test qui n'implémente que `ConfigSerializer` et `ConfigDeserializer` rend
    `Optional.empty()`, alors qu'une classe sans champ donne une `Section` vide (US3-6, K6) ;
  - contexte mixte : `new SerdeContext(ObjectSerializer.standard(), moteurExterneDeTest)` rend le
    descripteur du moteur par défaut (côté écriture) ; `new SerdeContext(moteurExterneDeTest,
    ObjectDeserializer.standard())` rend celui du moteur par défaut construit depuis le désérialiseur
    (contrat key-access § 4) ;
  - pas de cache (K7) : après `serializer.setNamingStrategy(NamingStrategy.SNAKE_CASE)`, le même
    descripteur et un nouvel appel de `keyDescriber()` rendent `max_hp` ; après
    `context.registerTypeAdapter(adaptateur)`, le type de l'adaptateur devient `Value(ADAPTER)`.

  **Rouge attendu** : `./gradlew :core:compileTestJava` échoue (`ConfigKeyDescriber`, `TypeKeys`,
  `KeyEntry`, `keyDescriber` absents). Dépend de T011.
- [ ] T029 [US3] Créer dans `core/src/main/java/re/neotamia/nightconfig/core/serde/` les types
  publics du contrat key-access § 1 à § 3 : `ConfigKeyDescriber.java` (la méthode statique `of` rend
  `Optional.empty()` pour l'instant), `TypeKeys.java` (interface scellée et ses trois records, avec
  copie défensive et refus de `null` ; data-model `TypeKeys.Section`, `TypeKeys.EnumConstants`,
  `TypeKeys.Value`), `KeyEntry.java` (record et ses deux énumérations ; data-model
  `KeyEntry.javaName`, `KeyEntry.kind`, `KeyEntry.key`, `KeyEntry.alternateKeys`,
  `KeyEntry.valueType`, `KeyEntry.writeSkip`, `KeyEntry.readSkip`, `KeyEntry.field`). Javadoc
  complète, reprise du contrat.
  **Fait quand** : `./gradlew :core:compileJava`. Dépend de T028.
- [ ] T030 [US3] Créer `core/src/main/java/re/neotamia/nightconfig/core/serde/DefaultKeyDescriber.java`
  (package-private, contrat K4 et K7), compléter `ConfigKeyDescriber.of` (K6), et ajouter
  `keyDescriber()` à `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeContext.java`
  (contrat § 4, Javadoc). Le descripteur lit `ObjectSerializer.namingStrategy` et
  `applyTransientModifier` (même paquet) et ne garde rien en cache (K7). Pour savoir si un type est
  une section, ajouter à `core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectSerializer.java`
  la méthode package-private
  `@Nullable ValueSerializer<?, ?> findValueSerializerForClass(Class<?> valueClass, SerializerContext ctx)`,
  avec Javadoc : même ordre de recherche que `findValueSerializer` (fournisseurs généraux, puis
  sérialiseurs de classe, puis fournisseur par défaut), `null` si rien ne convient ; aucune ligne
  existante ne change (E7, plan « Complexity Tracking »). Le contexte est
  `new SerializerContext(serializer, InMemoryFormat::defaultInstance, Config::inMemory)`. Depuis un
  `ObjectDeserializer` seul, il utilise `findValueDeserializer` (`protected`, même paquet) avec une
  `Config` vide comme valeur témoin.
  **Fait quand** : `./gradlew :core:test japicmp`. Dépend de T029.
  **Commit (T028 à T030)** : `feat(core): describe the keys an engine writes and reads`.
- [ ] T031 [US3] Créer
  `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/AbstractKeyConformanceTest.java`
  (K3, FR-023, SC-004) : méthodes abstraites `ConfigSerializer engineSerializer()`,
  `ConfigDeserializer engineDeserializer()`, `ConfigKeyDescriber describer()`,
  `List<Object> extraSamples()` (instances propres au moteur : renommages, noms alternatifs,
  exclusions, adaptateurs). Pour chaque modèle de `Models.all()` et chaque échantillon :
  - les clés écrites sont les entrées `writeSkip != ALWAYS`, dans l'ordre ;
  - pour chaque nom alternatif : une configuration qui n'a que ce nom est relue, et la valeur
    arrive dans le champ ;
  - une entrée `readSkip = ALWAYS` : sa valeur dans la configuration n'arrive pas dans le champ ;
  - un champ `Value(ADAPTER)` est écrit comme une seule valeur (pas une `Config`) ;
  - pour une `EnumConstants`, chaque nom écrit est celui que le moteur écrit pour cette constante.

  Ajouter `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/DefaultEngineKeyConformanceTest.java`
  (moteur par défaut, `ConfigKeyDescriber.of`) : il doit passer d'emblée ; un échec révèle un défaut
  de T030 ou de la suite.
  **Fait quand** : `./gradlew :test-serde:test`. Dépend de T030.
- [ ] T032 [US3] Écrire dans `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/` :
  - `GsonKeyConformanceTest.java`, qui étend la suite avec un `GsonSerdeEngine` et des échantillons
    Gson ;
  - `GsonKeyAccessTest.java` (US3-1 à US3-3, US3-5 ; research R12) : `@SerializedName` et
    `FieldNamingPolicy.UPPER_CAMEL_CASE` sur la `Gson` fournie → clés de Gson ; `transient` →
    `ALWAYS` / `ALWAYS` ; avec `excludeFieldsWithoutExposeAnnotation()`, `@Expose(serialize = false)`
    → `ALWAYS` / `NEVER` ; `@SerializedName(value = "a", alternate = {"b", "c"})` → `["b", "c"]` ;
    type d'un adaptateur enregistré sur la `Gson` → `Value(ADAPTER)` (US3-2) ; énumération avec
    `@SerializedName` → noms écrits, pas les noms Java (US3-3) ; record (US3-5) ; une classe que Gson
    ne peut pas décrire (`java.time.LocalDate` sans adaptateur) → `SerdeException` ;
  - exclusions observées par la sonde (R12), sans `Gson.excluder()` : une `ExclusionStrategy` de
    l'utilisateur qui écarte un champ par son nom → `ALWAYS` / `ALWAYS` ; `@Since(2.0)` avec
    `setVersion(1.0)` → `ALWAYS` / `ALWAYS` ; `excludeFieldsWithModifiers(Modifier.STATIC)` : un
    champ `transient` devient une clé (`NEVER` / `NEVER`) ; une classe qui n'a qu'un constructeur avec
    arguments, sans `InstanceCreator` → `SerdeException` qui nomme la limite de la sonde (E1) ; avec
    un `InstanceCreator` enregistré → décrite ; un record dont le constructeur canonique appelle
    `Objects.requireNonNull` sur un composant `String` → `SerdeException` qui nomme la limite de la
    sonde (R12, limite b) ;
  - sonde de lecture sans faux `readSkip = ALWAYS` (R12) : un champ `Object` et un champ
    `JsonElement` → `readSkip = NEVER` (leurs adaptateurs intégrés passent avant toute fabrique de
    l'utilisateur) ; un champ annoté `@JsonAdapter` → `NEVER` (son adaptateur ne passe pas par les
    fabriques) ; un record `record R(int a, String b, int c)` → `NEVER` pour les trois composants
    (un `null` vers un composant primitif lève une exception en pleine lecture) ; chaque cas
    confirmé par la conformité (une configuration qui porte la clé est bien lue dans le champ) ;
  - contexte mixte : `new SerdeContext(ObjectSerializer.standard(), moteurGson)` rend le
    descripteur du moteur par défaut, `new SerdeContext(moteurGson, ObjectDeserializer.standard())`
    celui de Gson (contrat key-access § 4) ;
  - un cas pour `FieldNamingStrategy.alternateNames` : une stratégie de test qui déclare une méthode
    publique `alternateNames(Field)` **sans** `@Override` (le fichier compile contre 2.10.1 et
    2.15.0) ; `assumeTrue` que `FieldNamingStrategy` a cette méthode (borne haute seulement) ; ses
    noms apparaissent dans `alternateKeys`.

  **Rouge attendu** : `./gradlew :serde-gson:compileTestJava` échoue (`GsonSerdeEngine` n'est pas un
  `ConfigKeyDescriber`). Dépend de T031.
- [ ] T033 [US3] Créer `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/GsonKeyDescriber.java`
  (package-private, research R12 ; contrat key-access K1 à K3, K5, K7 ; data-model `GsonSerdeEngine.keys`) :
  champs et clés par `GsonFields`, exclusions et ordre d'écriture par `GsonFieldProbe` (T025),
  classification par comparaison de classe d'adaptateur avec `new Gson()`, noms des constantes par
  `toJsonTree`, `alternateNames` par réflexion. Faire implémenter `ConfigKeyDescriber` à
  `GsonSerdeEngine` (délégation, cache concurrent).
  **Fait quand** : `./gradlew :serde-gson:check` réussit (deux bornes), et le `grep` de T026 (JPMS)
  ne trouve rien. Dépend de T032.
  **Commit (T031 à T033)** : `feat(serde-gson): describe the keys Gson writes and reads`.

**Checkpoint** : US3 livrable pour le moteur par défaut et Gson (SC-004 partiel ; Jackson en
Phase 6).

---

## Phase 5: User Story 2 - Métadonnées et stratégie de nommage du fork avec tous les moteurs (Priority: P1)

**Goal** : `@SerdeComment`, `@SerdeDefault` et `@SerdeAssert` appliqués à l'identique avec Gson ;
stratégie de nommage du fork applicable à Gson ; annotations de clé du moteur par défaut refusées
avec leur équivalent.

**Independent Test** : `./gradlew :core:test --tests '*metadata.SerdeMetadataTest*'` puis
`./gradlew :serde-gson:check`.

- [ ] T034 [US2] Dans `test-serde/src/main/java/re/neotamia/nightconfig/serde/testkit/` :
  - `model/MetadataModel.java` (et ses classes) : champs publics qui combinent plusieurs
    `@SerdeComment` ; `@SerdeDefault` avec fournisseur dans la classe (méthode d'instance) et dans
    une autre classe (méthode statique), conditions `IS_MISSING`, `IS_NULL`, `IS_EMPTY`, phases
    `SERIALIZING`, `DESERIALIZING`, `BOTH` ; `@SerdeAssert(NOT_NULL)`, `NOT_EMPTY` et `CUSTOM` ;
    `@SerdeConfig(comments, defaults, asserts)` sans `key` ; un champ `maxHP` ; une section imbriquée
    commentée ; une `List` de sections commentées ; un champ `int` avec un `@SerdeDefault(IS_EMPTY)`
    pour une chaîne vide (valeur que le moteur par défaut ne convertit pas) ;
  - `AbstractMetadataEquivalenceTest.java` (SC-005, contrat metadata-layer M1 à M4, M7) : méthodes
    abstraites `SerdeContext engineContext(NamingStrategy)` et `boolean reportsPaths()` (le moteur
    testé renseigne-t-il `getConfigPath()` ? `false` pour le moteur par défaut, P1) ; référence :
    moteur par défaut avec la même stratégie (`SerdeContext.builder().withNamingStrategy(...)`).
    Cas, sur `Formats.commented()` et en kebab-case : commentaires identiques (US2-1) ; valeurs par
    défaut identiques dans chaque condition et chaque phase, à l'écriture et à la lecture, nouvel
    objet et objet existant (US2-2) ; mêmes clés (`max-hp`) (US2-4) ; assertions (US2-3), pour un
    champ de premier niveau **et** pour un champ d'une section imbriquée, à l'écriture et à la
    lecture : chez les deux moteurs, la chaîne des causes contient une `SerdeAssertException`, et la
    première de chaque chaîne a le même message (le moteur par défaut l'enveloppe dans une
    `SerdeException` pour une section imbriquée, la couche non : M3, M7) ; si `reportsPaths()`, le
    `getConfigPath()` de l'exception levée par le moteur testé est le chemin de l'entrée.
  - `test-serde/src/test/java/re/neotamia/nightconfig/serde/testkit/DefaultEngineMetadataEquivalenceTest.java` :
    la suite avec le moteur par défaut et `reportsPaths() == false` (contrôle de la mécanique).

  **Fait quand** : `./gradlew :test-serde:test`. Dépend de T031.
- [ ] T035 [P] [US2] Écrire, dans `core` :
  - `core/src/test/java/re/neotamia/nightconfig/core/serde/metadata/NaiveEngine.java` : moteur de
    test du paquet `re.neotamia.nightconfig.core.serde.metadata` (API publique seulement), qui écrit
    et lit les champs publics par réflexion, sous les clés de `ConfigKeyDescriber.of(serializer)`,
    sans lire aucune annotation, et suit le protocole du contrat metadata-layer § 4 ;
  - `core/src/test/java/re/neotamia/nightconfig/core/serde/metadata/SerdeMetadataTest.java` : sur un
    modèle local équivalent à `MetadataModel` (un test de `core` ne dépend pas de `test-serde`),
    `NaiveEngine` + `SerdeMetadata` donne les mêmes commentaires et valeurs par défaut que
    `ObjectSerializer.standard()` / `ObjectDeserializer.standard()`, et des erreurs d'assertion
    équivalentes au sens de M7 (même message pour la première `SerdeAssertException` de la chaîne des
    causes, champ de premier niveau et champ imbriqué), la couche levant une `SerdeAssertException`
    avec son chemin (M1 à M4, M7) ;
    `@SerdeConfig` remplace les `@SerdeComment` (M1) ; `IS_EMPTY` sur une chaîne vide vers un `int`
    ne convertit jamais la chaîne (M2) ; record écrit avec commentaires et valeurs par défaut, record
    lu sans (E3, M5) ; nom alternatif présent à la place de la clé (M8, avec un descripteur de test
    qui déclare un nom alternatif) ; une `SerdeException` de `describe` est relevée avec le chemin de
    la section devant (M9).

  **Rouge attendu** : `./gradlew :core:compileTestJava` échoue (`SerdeMetadata`, `WritePlan`,
  `ReadPlan` absents). Dépend de T030 (pas de T034 : autre module).
- [ ] T036 [US2] Créer dans `core/src/main/java/re/neotamia/nightconfig/core/serde/` :
  `SerdeMetadata.java`, `WritePlan.java`, `ReadPlan.java` (publics, contrat metadata-layer § 1 à § 3)
  et `MetadataWalker.java` (package-private : parcours M6). Réutiliser les méthodes package-private
  d'`AnnotationProcessor` (`getSerdeComment`, `resolveSerdeConfigComment`,
  `createSerdePhaseEnumMapEnumMap`, `resolveConfigDefaultProvider`, `resolveAssertPredicate`,
  `resolveSerdeConfigAssertPredicate`) et `Util.isEmpty`, sans les modifier (data-model
  `SerdeMetadata.describer`, `WritePlan.replacements`, `WritePlan.comments`, `ReadPlan.omitted`, `ReadPlan.asserted`).
  Assertions : `SerdeAssertException(message, chemin)` (T011).
  **Fait quand** : `./gradlew :core:test japicmp`. Dépend de T035.
  **Commit (T034 à T036)** : `feat(core): apply serde metadata annotations with any engine`.
- [ ] T037 [US2] Écrire dans `serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/` :
  - `GsonMetadataTest.java` : étend `AbstractMetadataEquivalenceTest` avec
    `GsonSerdeEngine.builder(new Gson()).namingStrategy(s).build().serdeContext()` ;
  - `GsonNamingBridgeTest.java` (FR-042) : `maxHP` → `max-hp` avec le pont, et `max-h-p` avec
    `FieldNamingPolicy.LOWER_CASE_WITH_DASHES` (US2-4) ; `@SerializedName` l'emporte sur le pont
    (US2-5) ; `@SerdeConfig(comments = …)` sur `userName` donne `user-name`, comme le moteur par
    défaut corrigé (E4) ; `GsonNamingBridge.of(s)` posé par l'utilisateur sur son `GsonBuilder` donne les mêmes
    clés que l'option du constructeur ; US2-6 et SC-005 : un fichier TOML écrit par le moteur par
    défaut en kebab-case (`TomlFormat.instance().createWriter().writeToString(...)`) est relu par
    `TomlFormat.instance().createParser()`, lu par Gson avec le pont, réécrit par Gson : mêmes clés
    dans le même ordre, mêmes valeurs, aucune clé non reconnue ;
  - `GsonForbiddenAnnotationsTest.java` (FR-019, contrat engine-modules § 4, SC-003) : pour chaque
    ligne de la table, colonne Gson, une classe dont un champ porte l'annotation : `describe` et
    `serializeFields` lèvent une `SerdeException` dont le message contient l'équivalent
    (`@SerializedName`, `transient`, `@Expose(serialize = false)`, `@Expose(deserialize = false)`,
    `no equivalent`) et dont `getConfigPath()` est le chemin du champ en cause (section imbriquée
    comprise) ; `@SerdeConfig` qui ne porte que `comments`, `defaults` ou `asserts` : accepté.

  **Rouge attendu** : `./gradlew :serde-gson:compileTestJava` échoue (`namingStrategy`,
  `GsonNamingBridge` absents). Dépend de T034 et T036.
- [ ] T038 [US2] Créer `serde-gson/src/main/java/re/neotamia/nightconfig/serde/gson/GsonNamingBridge.java`
  (public, contrat G9, data-model `GsonNamingBridge.strategy`) et ajouter
  `Builder.namingStrategy(NamingStrategy)` à `GsonSerdeEngine` (data-model `Instance.naming`).
  **Fait quand** : `./gradlew :serde-gson:test --tests '*GsonNamingBridgeTest*'` réussit (borne
  basse ; les deux bornes en T040), sauf le cas US2-6 s'il dépend de T040. Dépend de T037.
- [ ] T039 [US2] Dans `GsonKeyDescriber.java`, lever les erreurs de FR-019 (contrat engine-modules
  § 4, colonne Gson ; key-access K5 : chemin `[clé du champ]`).
  **Fait quand** : `./gradlew :serde-gson:test --tests '*GsonForbiddenAnnotationsTest*'` réussit
  pour les cas `describe` (borne basse ; les deux bornes en T040). Dépend de T038.
- [ ] T040 [US2] Intégrer la couche dans `GsonSerdeEngine` (contrat metadata-layer § 4, G7 ;
  data-model `GsonSerdeEngine.metadata`) : `planWrite`, remplacement à sa place dans
  `JsonTreeConverter` (le remplacement est converti par `serialize` du moteur avec le type déclaré du
  champ), `applyComments` ; `planRead` / `planReadInto`, omissions lors de la construction de l'arbre,
  `complete`. Les chemins de la couche et ceux du convertisseur sont les mêmes (clés de
  `KeyEntry.key`).
  **Fait quand** : `./gradlew :serde-gson:check` réussit (deux bornes), le `grep` de T026 (JPMS) ne
  trouve rien, puis `./gradlew test-everything japicmp --continue` sans échec nouveau. Dépend de
  T039.
  **Commit (T037 à T040)** : `feat(serde-gson): apply the fork's metadata and naming strategy with Gson`.
- [ ] T041 [P] [US2] Documenter le module Gson (FR-033, SC-007) :
  - `README.md` : nouvelle section « Gson engine » après « SerdeContext: Type-Aware Config
    Operations » : dépendance `re.neotamia.night-config:serde-gson` et Gson fourni par
    l'environnement (ajout de Gson hors Minecraft) ; tableau des versions de Gson et des versions de
    Minecraft (plage 2.10.1 à 2.15.0, spec) ; construire et attacher le contexte
    (`GsonSerdeEngine.of`, `builder(...).namingStrategy(...)`, `serdeContext()`,
    `config.setSerdeContext`) ; `GsonNamingBridge` ; table des équivalences d'annotations (contrat
    engine-modules § 4) ; réglages imposés (R10) ; écarts connus : clé absente sans valeur par défaut,
    `char` écrit en chaîne (E12), dictionnaire à clés non textuelles écrit avec des clés texte au
    lieu de l'erreur du moteur par défaut (E13), dates natives (E2), chaîne numérique acceptée pour
    un nombre, records lus sans métadonnées (E3), classes sans constructeur sans argument
    utilisable refusées sans `InstanceCreator` (E1), polymorphisme hors
    périmètre ; limites de l'accès aux clés (R12) : `describe` doit créer une instance neuve, donc
    une classe sans constructeur utilisable, ou dont le constructeur refuse les valeurs par défaut
    (record avec `requireNonNull` dans son constructeur canonique), ne peut pas être décrite, ni
    entrer dans un schéma généré par NTConfig, tant qu'un `InstanceCreator` ne rend pas une
    instance valide ; Gson peut être un module nommé (NeoForge, Forge) : le module n'exige aucun
    `--add-exports` (R18) ;
  - `README.md`, sous-section « Using another serialization engine » : remplacer l'exemple
    `GsonSerializer` / `GsonDeserializer` par `GsonSerdeEngine` (E11) ;
  - `README.md`, « Modules and Dependencies » : lignes `serde-gson` (puis `serde-jackson` en T051) ;
  - `CONTRIBUTING.md` : section « Raising the supported Gson version », procédure de R3.

  **Fait quand** : `grep -q GsonSerdeEngine README.md && ! grep -q 'new GsonSerializer' README.md && grep -q 'gsonUpperBound' CONTRIBUTING.md`.
  **Commit** : `docs(serde-gson): document the Gson engine`. Dépend de T040.

**Checkpoint** : le module Gson est complet (US1, US3, US2) : livrable seul (FR-030). C'est le
déblocage de NTConfig `003-serialization-engines`.

---

## Phase 6: User Story 4 - Convertir avec Jackson (Priority: P3)

**Goal** : `JacksonSerdeEngine` passe les mêmes suites que Gson ; ordre des clés du moteur par
défaut malgré le tri de Jackson 3 ; constructions non descriptibles refusées.

**Independent Test** : `./gradlew :serde-jackson:test`.

- [ ] T042 [US4] Créer le module `serde-jackson` comme T009 (contrat engine-modules § 1) :
  `include("serde-jackson")`, `"serde-jackson"` dans `jacocoAggregation`,
  `serde-jackson/build.gradle.kts` (plugins `night-config-lib`, `mrjar` ; `api(project(":core"))`,
  `api(libs.jacksonDatabind)`, `compileOnly(libs.jetbrainsAnnotations)`,
  `testImplementation(project(":test-serde"))` ; pas de suite de borne haute). **Aucun fichier
  Java** dans `serde-jackson/src/main` : `package-info.java` arrive avec `JacksonSerdeEngine` (T046),
  pour que `javadoc` ne casse pas le build au point de commit.
  **Fait quand** : `./gradlew :serde-jackson:build` (`compileJava` et `javadoc` en NO-SOURCE) ; le manifeste porte
  `re.neotamia.nightconfig.serde.jackson` ; `./gradlew -q :serde-jackson:dependencies --configuration runtimeClasspath | grep -q 'tools.jackson.core:jackson-databind:3.3.0'` ;
  `./gradlew -q :json:dependencies --configuration runtimeClasspath | grep -c jackson` affiche `0`
  (US4-5).
  **Commit** : `build(serde-jackson): add the Jackson engine module`.
- [ ] T043 [US4] Écrire dans `serde-jackson/src/test/java/re/neotamia/nightconfig/serde/jackson/` :
  - `JacksonEquivalenceTest.java` (suite commune, `JacksonSerdeEngine.of(JsonMapper.builder().build())`,
    US4-1) ;
  - `JacksonConversionTest.java` (contrat J1 à J4, J7) : `@JsonProperty("display-name")` (US4-2) ;
    `SimpleModule` avec sérialiseur et désérialiseur de `Color` (US4-3) ; objet existant partiel
    (FR-018) ; nombres comme T017, mais `3.0` et `3.5` vers un `int` refusés (E10) ; un champ
    `byte` et un champ `short` (et leurs enveloppes) écrits en `Byte` et `Short`, comme le moteur par
    défaut, puis relus égaux : `Byte` grâce au module `ExactNumbers` (sans lui, Jackson donnerait un
    `Integer`), `Short` sans aide (`ShortNode`) ; l'écriture d'un `Byte` se termine (pas de
    `StackOverflowError`, R15) ;
    `Map<Integer, String>` écrit avec des clés texte et relu (E13) ; mapper construit
    avec une inclusion globale `NON_NULL` : un champ nul donne la même entrée que le moteur par
    défaut, alors qu'une propriété `@JsonInclude(NON_NULL)` est omise (E6) ; ordre : `Derived` dans
    l'ordre du moteur par défaut malgré `SORT_PROPERTIES_ALPHABETICALLY` actif par défaut, et
    `@JsonPropertyOrder({"b", "a"})` respecté (J3, R7) ; valeur `LocalDate` d'une configuration TOML
    lue vers un champ `LocalDate`, et vers un `Map<String, Object>` où elle reste un `LocalDate`
    (E2, R15) ; champ privé sans accesseur ignoré par Jackson (E5) ; l'instance fournie n'est pas
    modifiée (J1) ;
  - `JacksonErrorTest.java` (J5, SC-003) : mêmes cas que T023 quand ils s'appliquent, chemins tirés de
    `JacksonException.getPath()`, cause de `tools.jackson`.

  **Rouge attendu** : `./gradlew :serde-jackson:compileTestJava` échoue (`JacksonSerdeEngine`
  absent). Dépend de T042 et T026.
- [ ] T044 [US4] Créer `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JsonNodeConverter.java`
  (package-private, R15, J2), avec les deux mêmes points d'accroche que T018.
  **Fait quand** : `./gradlew :serde-jackson:compileJava`.
- [ ] T045 [US4] Créer `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/DeclarationOrder.java`
  (package-private) : `ValueSerializerModifier.orderProperties` de R7 et un `SimpleModule` qui
  l'enregistre (data-model `Instance.order`). La fonction d'ordre est réutilisée par T048. Créer
  aussi `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/ExactNumbers.java`
  (package-private) : un `SimpleModule` dont le sérialiseur de `byte` et `Byte` **seulement**
  appelle `gen.writeTree(new POJONode(valeur))`, pour que l'arbre garde le type (R15 ; data-model
  `Instance.numbers`). Ne pas utiliser `writePOJO` : dans `TreeBuildingGenerator`, il rappelle le
  sérialiseur (récursion sans fin). Rien pour `Short`, que Jackson garde déjà.
  **Fait quand** : `./gradlew :serde-jackson:compileJava`. Dépend de T044.
- [ ] T046 [US4] Créer `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JacksonSerdeEngine.java`
  (contrat § 3 ; data-model `JacksonSerdeEngine.mapper`, `Instance.nulls`, `Instance.numbers`,
  `Instance.rest`) : `of`, `builder` (sans `namingStrategy`, ajouté en T050),
  `serdeContext()` ; instance dérivée par `mapper.rebuild()` (J1) ; conversions par `valueToTree`,
  `readerFor(type).readValue(JsonNode)`, `readerForUpdating(destination)` ; erreurs (J5) avec le
  chemin de `JacksonException.getPath()`. Créer aussi
  `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/package-info.java` (Jackson 3.x
  seulement, annotations `com.fasterxml.jackson.annotation`).
  **Fait quand** : `./gradlew :serde-jackson:test --tests '*JacksonEquivalenceTest*' --tests '*JacksonConversionTest*' --tests '*JacksonErrorTest*'`.
  Dépend de T043 et T045.
- [ ] T047 [US4] Écrire dans `serde-jackson/src/test/java/re/neotamia/nightconfig/serde/jackson/` :
  `JacksonKeyConformanceTest.java` (suite commune) et `JacksonKeyAccessTest.java` (US3 avec Jackson,
  US4-2) : `@JsonProperty` et `PropertyNamingStrategies.SNAKE_CASE` sur le mapper → clés de Jackson
  (`kind = PROPERTY`) ; `@JsonAlias` → `alternateKeys` ; `@JsonIgnore` → `ALWAYS` / `ALWAYS` ;
  `access = WRITE_ONLY` / `READ_ONLY` ; `@JsonInclude(NON_NULL)` → `writeSkip = CONDITIONAL` (E6) ;
  type d'un sérialiseur de module → `Value(ADAPTER)` ; énumération `@JsonProperty` → noms écrits ;
  record ; `@JsonUnwrapped`, any-getter, any-setter → `SerdeException` de `describe` (FR-024).
  **Rouge attendu** : `./gradlew :serde-jackson:compileTestJava` échoue (`JacksonSerdeEngine` n'est
  pas un `ConfigKeyDescriber`). Dépend de T046.
- [ ] T048 [US4] Créer `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JacksonKeyDescriber.java`
  (package-private, R12 ; contrat key-access K1 à K3, K5, K7 ; data-model `JacksonSerdeEngine.keys`)
  et faire implémenter `ConfigKeyDescriber` à `JacksonSerdeEngine`. Ordre des entrées : celui de `DeclarationOrder` (K1).
  **Fait quand** : `./gradlew :serde-jackson:test --tests '*JacksonKey*'`. Dépend de T047.
- [ ] T049 [US4] Écrire dans `serde-jackson/src/test/java/re/neotamia/nightconfig/serde/jackson/` :
  `JacksonMetadataTest.java` (suite commune des métadonnées), `JacksonNamingBridgeTest.java`
  (comme T037, avec `@JsonProperty` qui l'emporte et des propriétés tirées de champs publics),
  `JacksonForbiddenAnnotationsTest.java` (table § 4, colonne Jackson ; et `@JsonUnwrapped`,
  any-getter, any-setter refusés **à la conversion** avec le chemin, FR-024, US4-4).
  **Rouge attendu** : `./gradlew :serde-jackson:compileTestJava` échoue (`namingStrategy`,
  `JacksonNamingBridge` absents). Dépend de T048.
- [ ] T050 [US4] Créer `serde-jackson/src/main/java/re/neotamia/nightconfig/serde/jackson/JacksonNamingBridge.java`
  (public, J6, data-model `JacksonNamingBridge.strategy`), ajouter `Builder.namingStrategy`, lever
  les erreurs de FR-019 (colonne Jackson) dans `JacksonKeyDescriber`, et intégrer la couche de
  métadonnées dans `JacksonSerdeEngine` (protocole § 4, comme T040 ; data-model
  `JacksonSerdeEngine.metadata`, `Instance.naming`).
  **Fait quand** : `./gradlew :serde-jackson:test`, puis `./gradlew test-everything japicmp --continue`
  sans échec nouveau. Dépend de T049.
  **Commit (T043 à T050)** : `feat(serde-jackson): convert objects with Jackson`.
- [ ] T051 [P] [US4] Documenter le module Jackson dans `README.md` (FR-033) : section « Jackson
  engine » sur le modèle de T041 : Jackson 3.x seulement (paquets `tools.jackson`), annotations
  `com.fasterxml.jackson.annotation` inchangées, une instance Jackson 2.x ne compile pas ; contexte,
  `JacksonNamingBridge` ; table des équivalences (colonne Jackson) ; réglages imposés ; écarts
  connus : visibilité (E5), `3.0` vers un entier refusé (E10), `@JsonInclude` explicite (E6),
  constructions refusées (FR-024) ; ligne `serde-jackson` dans « Modules and Dependencies ».
  **Fait quand** : `grep -q JacksonSerdeEngine README.md && grep -q 'serde-jackson' README.md`.
  **Commit** : `docs(serde-jackson): document the Jackson engine`. Dépend de T050.

**Checkpoint** : US4 livrable (SC-001 et SC-004 complets).

---

## Phase 7: Polish & Cross-Cutting Concerns

- [ ] T052 Vérifier SC-002 : refaire la commande de T003 vers `build/sc002/after.txt`, puis
  `diff build/sc002/before.txt build/sc002/after.txt`.
  **Fait quand** : `diff` ne rend rien. Dépend des Phases 3 à 6.
- [ ] T053 Vérification complète : `./gradlew test-everything japicmp --continue`.
  **Fait quand** : aucun échec nouveau par rapport à T002 ; japicmp sans rupture ni exclusion
  ajoutée (`git diff dev -- build.gradle.kts | grep -c compatibilityChangeExcludes` affiche `0`).
- [ ] T054 Dérouler [quickstart.md](quickstart.md), sections 1 à 7.
  **Fait quand** : chaque section donne le résultat attendu ; noter tout écart dans la PR. Dépend de
  T053.
- [ ] T055 Vérifier l'historique de la branche :
  `git log --format=%s dev..HEAD | grep -vE '^(feat|fix|docs|test|build|ci|chore|refactor|perf|revert|style|deps)(\([a-z0-9-]+\))?!?: '`
  ne doit rien afficher.
  **Fait quand** : la commande n'affiche rien. Dépend de T054.

---

## Dependencies & Execution Order

### Phases

| Phase | Dépend de | Bloque |
|---|---|---|
| 1 Setup (T001 à T004) | — | tout |
| 2 Foundational (T005 à T014) | 1 | 3 à 7 |
| 3 US1 (T015 à T027) | 2 | T032 (US3 Gson), 5, 6 |
| 4 US3 (T028 à T033) | 2 (T028 à T030 : seulement T011) ; T032 attend aussi T026 | 5, 6 |
| 5 US2 (T034 à T041) | 4 (T034 : T031 ; T035 : T030) | 6, 7 |
| 6 US4 (T042 à T051) | 5 (suites communes et couche) ; T042 peut commencer après la Phase 2 | 7 |
| 7 Polish (T052 à T055) | 3 à 6 | — |

### Chemin critique

T001 → T002 → T003 → T005 → T008 → T009 → T012 → T013 → T014 → T015 → T016 → T017 → T018 → T019
→ T020 → T021 → T022 → T023 → T024 → T025 → T026 → T027 → T031 → T032 → T033 → T034 → T037 → T038
→ T039 → T040 → T043 → T044 → T045 → T046 → T047 → T048 → T049 → T050 → T052 → T053 → T054 → T055
(42 tâches). T010-T011 et T028 à T030 (`core`) courent en parallèle de la chaîne de build et de US1 ;
T035-T036 en parallèle de T034.

### Within each story

Test rouge, puis types et implémentation, puis les deux bornes (Gson) et `test-everything japicmp`,
puis commit, puis documentation.

### Parallel Opportunities

- Phase 2 : T005, T006, T007 en parallèle (fichiers différents) ; T010-T011 (`core`) en parallèle de
  T008-T009 et T012 à T014 (autres modules).
- Après T011 : la chaîne `core` de US3 (T028 → T029 → T030) en parallèle de la Phase 3, dans un autre
  worktree ; elle ne touche ni `serde-gson` ni `test-serde`.
- Phase 5 : T035-T036 (`core`) en parallèle de T034 (`test-serde`) ; T041 (documentation) en
  parallèle du début de la Phase 6.
- Phase 6 : T042 (build) peut être préparée dès la fin de la Phase 2 ; T051 en parallèle de la
  Phase 7.
- Jamais en parallèle : deux tâches de code du même source set (conventions).

## Parallel Example: User Story 1 et la base de User Story 3

```text
Agent A (worktree 1, serde-gson) : T015 → T016 → T017 → T018 → T019 → T020 → … → T027
Agent B (worktree 2, core)       : T028 → T029 → T030   (commit séparé, fusionné avant T031)
```

## Parallel Example: User Story 2

```text
Agent A (test-serde) : T034
Agent B (core)       : T035 → T036
puis séquentiel (serde-gson) : T037 → T038 → T039 → T040 ; T041 (docs) ensuite, en parallèle de T042
```

## Implementation Strategy

### MVP First (User Story 1 only)

1. Phases 1 et 2.
2. Phase 3 (US1) : conversion Gson dans tous les formats, aux deux bornes. On s'arrête sur
   `./gradlew test-everything japicmp` : la conversion est démontrable, sans les métadonnées du fork.

### Livraison utile à NTConfig

US1, puis US3, puis US2 (Phases 3 à 5) : le module Gson complet, documenté, livrable seul (FR-030).
NTConfig `003-serialization-engines` peut commencer.

### Incremental Delivery

1. MVP (US1), puis US3, puis US2 : release avec `serde-gson`.
2. US4 : release ultérieure avec `serde-jackson` (FR-030 l'autorise).
3. Chaque phase finit sur un état vert et commité, qui peut être relu seul.

## Notes

- Relecture : à chaque checkpoint, relire le diff de la phase contre le contrat cité, et vérifier
  dans le journal de la tâche que chaque « Rouge attendu » a été constaté.
- Après la première release qui publie les modules, les ajouter à japicmp (plan, « Points
  ouverts »).
- Rien n'est poussé. La PR vers `dev` est une décision séparée.
