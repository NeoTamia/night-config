# Implementation Plan: Moteur de conversion remplaçable et synchronisation avec night-config d'origine

**Branch**: `spec/001-serde-seam-upstream-sync` (depuis `dev`) | **Date**: 2026-12-01 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/001-serde-seam-upstream-sync/spec.md` (clarifiée, session 2026-12-01)

## Summary

On ajoute au fork deux contrats publics, `ConfigSerializer` et `ConfigDeserializer`, implémentés par
`ObjectSerializer` et `ObjectDeserializer`. `SerdeContext` les accepte, et l'accès typé
(`getTyped` / `setTyped`, plus de nouvelles variantes qui prennent un `java.lang.reflect.Type`) passe
par eux. NTConfig 003 peut ainsi brancher Gson puis Jackson. Les types d'erreur deviennent créables
de l'extérieur.

En parallèle :
- le chargement YAML est rendu identique et sûr sur ses deux chemins : rejet des étiquettes inconnues
  par défaut, mode tolérant optionnel, clés dupliquées et structures récursives rejetées ;
- les lots records, TOML 1.1 et la correction des entiers hexadécimaux sont repris de l'origine, avec
  un script qui adapte les noms de paquets ;
- le suivi de l'origine passe par un registre `UPSTREAM-SYNC.md` et un workflow hebdomadaire qui tient
  à jour une seule issue ;
- japicmp est réparé (il ne fonctionnait pas) et devient bloquant sur chaque PR, contre la dernière
  release publiée.

## Technical Context

**Language/Version**: Java 21 (`multiRelease { targetVersions(21) }`, un seul source set par module). Build : Gradle 8.8 (wrapper), qui doit tourner sous JDK 21.

**Primary Dependencies**: SnakeYAML Engine 2.10 (`yaml`), JetBrains Annotations 26.0.2 (`compileOnly`). Build : plugin `me.champeau.gradle.japicmp` 0.4.2, `me.champeau.mrjar` 0.1.1. Outils : Bash, git, `gh` (workflow). Aucune dépendance d'exécution nouvelle.

**Storage**: N/A. Seul le registre `UPSTREAM-SYNC.md` est versionné dans le dépôt.

**Testing**: JUnit Jupiter 5.10.2 (JUnit Platform), `./gradlew test-everything` ; suite `toml-test` (sous-module) dans `test-multiple` ; japicmp (`./gradlew japicmp`).

**Prérequis de build** : le sous-module `toml-test` est récupéré en HTTPS
(`https://github.com/toml-lang/toml-test.git`, PR #19, branche `fix/toml-test-https`, à fusionner
dans `dev` avant l'implémentation). Sans lui, `StandardTomlTests` échoue
(`NoSuchFileException …/files-toml-1.0.0`) : c'était la seule erreur de `./gradlew test-everything`
sur la branche de la spec, alors basée sur `dev` au commit `ab68f27`.

**Target Platform**: bibliothèque JVM (Java 21+), publiée sur `https://repo.neotamia.re/snapshots` (dépôt `snapshots`, qui contient aussi les releases). CI GitHub Actions (workflows réutilisables `NeoTamia/actions`).

**Project Type**: bibliothèque Gradle multi-module (`core`, `json`, `toml`, `yaml`, `hocon`, `test-shared`, `test-multiple`).

**Performance Goals**: aucun objectif nouveau. Le chemin par défaut de `getTyped` / `setTyped` ne gagne qu'un appel d'interface. Une bombe d'alias YAML échoue avant expansion (limite de 50 alias, déjà en place).

**Constraints**: aucune rupture d'API binaire ni source (japicmp, exclusions inchangées). Divergence minimale avec l'origine (constitution I) : les nouveaux types vont dans de nouveaux fichiers. Lecture YAML sûre prouvée par des tests sur les deux chemins (constitution IV). Tests d'abord (constitution V).

**Scale/Scope**: 12 commits d'origine hors merges à répertorier, dont 10 repris et 2 écartés. Environ 4 fichiers d'origine modifiés pour le point d'extension (`ObjectSerializer`, `ObjectDeserializer`, `SerdeException`, `SerdeAssertException`). 3 fichiers du fork modifiés pour le point d'extension (`SerdeContext`, bloc d'accès typé de `UnmodifiableConfig`) et pour YAML (`YamlParser`, `YamlFormat`). Le reste est en fichiers nouveaux.

Aucun « NEEDS CLARIFICATION » ne reste : les cinq points ouverts ont été tranchés en clarification,
et les inconnues techniques sont levées dans [research.md](research.md).

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principe | Vérification | Avant Phase 0 | Après Phase 1 |
|---|---|---|---|
| I. Divergence minimale | Les contrats, `UnknownTagPolicy`, le constructeur YAML tolérant, les scripts, le registre et le workflow sont dans des fichiers nouveaux. Fichiers d'origine modifiés : `implements` et une méthode dans `ObjectSerializer` / `ObjectDeserializer`, visibilité des constructeurs dans `SerdeException` / `SerdeAssertException` ; chaque modification est justifiée dans [research.md](research.md) (R1, R2, R5). `YamlFormat` / `YamlParser` sont déjà réécrits par le fork (SnakeYAML Engine). | ✅ | ✅ |
| II. Registre tenu à jour | `UPSTREAM-SYNC.md` : base et 12 commits avec statut ; `9c3631b` écarté avec un test de preuve ; reprises avec `port.sh` (adaptation des paquets) ; vérification hebdomadaire. | ✅ | ✅ (format : [contrat](contracts/upstream-sync-registry.md)) |
| III. Compatibilité de l'API | Seulement des ajouts : interfaces, constructeur, méthodes, méthodes par défaut, élargissement de visibilité. japicmp réparé et bloquant en CI ; sans rupture sur `dev` contre 3.10.5 (vérifié). Les contrats n'exposent aucun mécanisme interne (FR-006, contrat § 7). | ✅ | ✅ |
| IV. Lecture sûre | Matrice de tests (étiquettes, alias, clés dupliquées ou récursives, structure auto-référente) sur les deux chemins. Trois défauts du chemin commenté et un `StackOverflowError` sur les deux chemins ont été constatés ; ils seront corrigés après des tests qui échouent d'abord. | ✅ | ✅ ([contrat YAML](contracts/yaml-unknown-tags.md)) |
| V. Tests d'abord | Chaque lot commence par ses tests : contrat moteur, matrice YAML, tests d'origine (records, TOML) repris avant le code ; test de régression pour les trois défauts YAML. Les tests repris de l'origine sont conservés. | ✅ | ✅ |
| Contraintes techniques | Java 21 inchangé ; style du code existant (tabulations dans les fichiers d'origine) ; annotations JetBrains et Javadoc sur toute API ajoutée ; aucune dépendance d'exécution nouvelle. | ✅ | ✅ |
| Flux | Branche depuis `dev`, commits conventionnels (le script de reprise force un type conventionnel), spec dans `specs/`. | ✅ | ✅ |

Aucun écart : « Complexity Tracking » est vide.

## Project Structure

### Documentation (this feature)

```text
specs/001-serde-seam-upstream-sync/
├── spec.md
├── plan.md                         # ce fichier
├── research.md                     # Phase 0 : décisions R1 à R10
├── data-model.md                   # Phase 1 : entités (contrats, contexte, politiques, registre)
├── quickstart.md                   # Phase 1 : validation de bout en bout
├── contracts/
│   ├── serde-engine-api.md         # contrats d'écriture et de lecture, SerdeContext, accès typé, erreurs
│   ├── yaml-unknown-tags.md        # UnknownTagPolicy, matrice de comportement des deux chemins
│   └── upstream-sync-registry.md   # format du registre, port.sh, check.sh, workflow
├── checklists/requirements.md
└── tasks.md                        # Phase 2 (/speckit-tasks, pas encore créé)
```

### Source Code (repository root)

```text
build.gradle.kts                                   # japicmp : référence publiée, archives et classpaths séparés
CONTRIBUTING.md                                    # nouvelle procédure japicmp, lien vers UPSTREAM-SYNC.md
UPSTREAM-SYNC.md                                   # NOUVEAU : registre
japicmp-previous-version/                          # SUPPRIMÉ (remplacé par la configuration Gradle)
settings.gradle.kts                                # foojay 1.0.0 (reprise 9e61e56)
README.md                                          # ligne TOML (reprise 6c02403)
scripts/upstream/
├── port.sh                                        # NOUVEAU : reprise d'un commit d'origine
├── check.sh                                       # NOUVEAU : registre contre origine
├── sync-issue.sh                                  # NOUVEAU : création / mise à jour / fermeture de l'issue (gh remplaçable)
├── rewrite.sed                                    # NOUVEAU : règles d'adaptation des paquets et chemins
└── test/                                          # NOUVEAU : run.sh, *_test.sh, fixtures/
.github/workflows/
├── test.yml                                       # test-command: ./gradlew test japicmp
└── upstream-sync.yml                              # NOUVEAU : vérification hebdomadaire, issue unique

core/src/main/java/re/neotamia/nightconfig/core/
├── UnmodifiableConfig.java                        # bloc fork : getTyped/getTypedOrElse(…, Type)
└── serde/
    ├── ConfigSerializer.java                      # NOUVEAU : contrat d'écriture
    ├── ConfigDeserializer.java                    # NOUVEAU : contrat de lecture
    ├── SerdeContext.java                          # fork : accepte les contrats
    ├── ObjectSerializer.java                      # origine : implements ConfigSerializer
    ├── ObjectDeserializer.java                    # origine : implements ConfigDeserializer + deserialize(Object, Type)
    ├── SerdeException.java                        # origine : constructeurs publics
    ├── SerdeAssertException.java                  # origine : constructeurs publics
    └── ConfigToPojoDeserializer.java              # origine : reprise 77d6684, 311c857, bd97c85
core/src/test/java/re/neotamia/nightconfig/core/serde/
├── external/SerdeEngineContractTest.java          # NOUVEAU : moteur minimal de test, hors paquet serde (US1)
├── DefaultEngineContractTest.java                 # NOUVEAU : moteur par défaut contre les contrats
├── SerdeRecordKeyTest.java                        # NOUVEAU : clés des composants de record (fork)
└── SerdeWithRecordTest.java                       # tests d'origine repris

yaml/src/main/java/re/neotamia/nightconfig/yaml/
├── UnknownTagPolicy.java                          # NOUVEAU
├── KeepRawTagConstructor.java                     # NOUVEAU : constructeur SnakeYAML Engine du mode KEEP_RAW
├── YamlFormat.java                                # fabrique + accesseur de politique
└── YamlParser.java                                # contrôles du chemin Compose, récursion ; chemin sans commentaires : Compose + construction
yaml/src/test/java/re/neotamia/nightconfig/yaml/
├── YamlSafetyTest.java                            # NOUVEAU : matrice des deux chemins
├── SafetySentinel.java                            # NOUVEAU : classe sentinelle (jamais référencée directement)
└── SafetyCounters.java                            # NOUVEAU : compteurs de chargement et d'instanciation

toml/src/main/java/re/neotamia/nightconfig/toml/   # reprises 71da4cc, 8e767c2, d47ee2a, 7d4b04f, 9d2c956
├── TomlVersion.java                               # NOUVEAU (repris de l'origine)
└── StringParser, TableParser, TemporalParser, TomlParser, ValueParser, StringWriter, TomlFormat, TomlWriter
toml/src/test/java/…/TomlParserTest.java, TomlWriterTest.java (repris), TomlRoundTripTest.java, TomlVersionDefaultTest.java (NOUVEAUX)
toml/src/test/resources/roundtrip-v1.0.toml, roundtrip-v1.0.expected.toml (NOUVEAUX)
test-multiple/src/test/java/StandardTomlTests.java # reprise d47ee2a
test-multiple/src/test/resources/toml-test         # sous-module : pointeur de d47ee2a
```

**Structure Decision**: la structure multi-module existante est conservée. Les nouveaux types vont
dans le paquet de leur module (`core.serde`, `yaml`) et dans des fichiers nouveaux. L'outillage de
synchronisation est à la racine (`UPSTREAM-SYNC.md`, `scripts/upstream/`, `.github/workflows/`).

## Ordre de réalisation (indicatif pour `/speckit-tasks`)

1. **japicmp d'abord** (R6) : il protège tout le reste. Il doit être vert sur `dev` avant toute
   modification d'API.
2. **US1, point d'extension** (P1) : test de contrat rouge → interfaces → `implements` →
   `SerdeContext` → accès typé `Type` → constructeurs publics des erreurs → japicmp vert.
3. **US2, YAML** (P1) : matrice de tests rouge → `UnknownTagPolicy` → chemin `Compose` → constructeur
   tolérant → récursion.
4. **US5, outillage de synchro** (P3, avancé parce que US3 et US4 en dépendent) : `rewrite.sed`,
   `port.sh`, `check.sh`, registre initial (tout « à reprendre », sauf les deux « écartée »).
5. **US4, TOML** (P2) avec `port.sh` : `71da4cc` → `8e767c2` → `d47ee2a` → `7d4b04f`, puis
   `9d2c956` (hunks `toml/`) et `6c02403`.
6. **US3, records** (P2) avec `port.sh` : `77d6684` → `311c857` → `bd97c85`.
7. `9e61e56`, puis registre final (`check.sh` → 0), puis workflow `upstream-sync.yml`.

US1 et US2 sont indépendantes et peuvent avancer en parallèle. US3 et US4 dépendent de `port.sh`, pas
l'une de l'autre.

## Décisions prises (2026-12-03)

- **Records et stratégie de nommage** : accepté. La lecture d'un record résout la clé d'un composant
  par `@SerdeKey`, puis par la stratégie de nommage, comme l'écriture (FR-024). Le changement est
  annoncé dans le changelog par un commit `fix(core)` dédié (tâche US3). Il sera publié avec la
  prochaine version, qui apportera aussi la spec 002.
- **Vérification périodique** : pas de fusion anticipée de `dev` dans `main`. Le workflow
  `upstream-sync.yml` arrivera sur `main` avec la prochaine release (job `gitflow-release` de
  `release-please.yml`) et s'exécutera à partir de là. SC-006 est mesuré à partir de cette release.
- **Sous-module `toml-test` en HTTPS** : PR #19 (`fix/toml-test-https`, vers `dev`). Les tâches
  supposent qu'elle est fusionnée.

## Points ouverts

- **Dépôt des releases** : les releases sont publiées dans le dépôt Maven `snapshots`. La référence
  japicmp suit ce fait. Si les releases passent un jour dans un dépôt `releases`, il faudra changer
  l'URL dans `build.gradle.kts`.
- **Version TOML par défaut** : `v1_0` comme à l'origine. Si NTConfig veut TOML 1.1 par défaut, il
  l'active sur son parseur, ou une décision séparée change le défaut du fork (divergence).
- **Proposer les contrats à l'origine** : hors périmètre ; la constitution le recommande pour plus
  tard.
- **Environnement de build local** : le JDK par défaut de la machine (27) ne fait pas tourner Gradle
  8.8. Mettre à jour Gradle relève d'une autre décision ; en attendant, `JAVA_HOME` pointe vers un
  JDK 21.

## Complexity Tracking

Aucun écart à la constitution.
