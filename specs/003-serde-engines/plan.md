# Implementation Plan: Moteurs de conversion Gson et Jackson

**Branch**: `spec/003-serde-engines` (depuis `dev`) | **Date**: 2026-12-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/003-serde-engines/spec.md`

## Summary

Deux modules publiés, `serde-gson` puis `serde-jackson`, implémentent les contrats
`ConfigSerializer` et `ConfigDeserializer` de la spec 001 à partir d'une instance Gson ou Jackson
configurée par le développeur. Ils convertissent par l'arbre du moteur (`JsonElement`, `JsonNode`)
et le traduisent en `Config`, listes et scalaires du format, sans objet du moteur dans la
configuration. Chaque module dérive sa propre instance du moteur avec quelques réglages imposés par
la spec (nuls, nombres exacts, énumérations strictes, ordre des clés, construction), et sait lire
dans un objet existant.

`core` reçoit deux API publiques, dans des fichiers nouveaux :
- un **accès aux clés** (`ConfigKeyDescriber`, `TypeKeys`, `KeyEntry`) : pour un type, les clés
  écrites, les noms alternatifs, les champs ignorés et dans quel sens, section ou valeur opaque, noms
  écrits des constantes. Il a la même forme pour le moteur par défaut, Gson et Jackson ;
- une **couche de métadonnées** (`SerdeMetadata`) : elle applique `@SerdeComment`, `@SerdeDefault` et
  `@SerdeAssert` à partir de cet accès, pour n'importe quel moteur, en réutilisant
  `AnnotationProcessor` sans changer le moteur par défaut.

Les erreurs de conversion portent un chemin structuré (`SerdeException.getConfigPath()`). Des ponts
appliquent une stratégie de nommage du fork à Gson et à Jackson. Gson est fourni par l'environnement
(`compileOnly`) et testé à ses deux bornes, 2.10.1 et 2.15.0.

## Technical Context

**Language/Version**: Java 21 (toolchain fixée par `me.champeau.mrjar`, `multiRelease { targetVersions(21) }`). Gradle 9.9.1 (wrapper), qui tourne aussi sous le JDK 27 de la machine.

**Primary Dependencies**: Gson 2.10.1 (`compileOnly`, borne basse) et 2.15.0 (tests, borne haute) ; `tools.jackson.core:jackson-databind` 3.3.0 (annotations `com.fasterxml.jackson.core:jackson-annotations` 2.23) ; JetBrains Annotations 26.0.2 (`compileOnly`). Aucune nouvelle dépendance dans `core` ni dans les formats.

**Storage**: N/A.

**Testing**: JUnit Jupiter 5.10.2 (JUnit Platform). Suites communes dans le module non publié `test-serde` ; suite JVM `gsonUpperBound` pour la borne haute de Gson ; `./gradlew test-everything japicmp`.

**Target Platform**: bibliothèque JVM (Java 21+), publiée sur Maven Central et `repo.neotamia.re` par le plugin `night-config-lib` ; consommateur principal : mods et plugins Minecraft 1.20.5+ (NTConfig).

**Project Type**: bibliothèque Gradle multi-module (ajout de `serde-gson`, `serde-jackson`, `test-serde`).

**Performance Goals**: aucun objectif chiffré. Une conversion Gson ou Jackson construit un arbre intermédiaire puis la configuration (deux passes linéaires). Les descriptions de types sont en cache. Lire dans un objet existant avec Gson crée une instance Gson par appel (accepté : chargement de fichier, R8).

**Constraints**: aucune rupture d'API (japicmp, exclusions inchangées) ; Gson jamais transitif ; moteur par défaut inchangé (FR-041) ; divergence minimale (constitution I) ; tests d'abord (constitution V).

**Scale/Scope**: environ 14 classes nouvelles dans `core` (dont 5 publiques de l'accès aux clés, 3 de la couche de métadonnées), 3 fichiers d'origine modifiés par ajout (`SerdeException`, `SerdeAssertException`, `ObjectSerializer`), 2 fichiers du fork modifiés (`SerdeContext`, convention `night-config-lib`), environ 10 classes par module de moteur.

Aucun « NEEDS CLARIFICATION » ne reste : les inconnues techniques sont levées dans
[research.md](research.md) (R1 à R17).

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principe | Vérification | Avant Phase 0 | Après Phase 1 |
|---|---|---|---|
| I. Divergence minimale | Accès aux clés, couche de métadonnées, ponts, modules : fichiers nouveaux. `SerdeMetadata` réutilise `AnnotationProcessor` sans le modifier. Fichiers d'origine modifiés, par ajout seulement : `SerdeException` (constructeur, champ, accesseur) et `SerdeAssertException` (un constructeur package-private) pour le chemin d'erreur (FR-012) ; `ObjectSerializer` (une méthode package-private de recherche par classe) pour `DefaultKeyDescriber` ; justifiés en « Complexity Tracking ». | ✅ | ✅ ([R11](research.md), [R13](research.md)) |
| II. Registre tenu à jour | Aucune reprise de l'origine ; le registre n'est pas touché. Les deux fichiers d'origine modifiés le sont par ajout, sans changer les lignes existantes. | ✅ | ✅ |
| III. Compatibilité de l'API | Seulement des ajouts dans `core` (types, méthode `SerdeContext.keyDescriber()`, constructeur et méthode de `SerdeException`). japicmp vert sans nouvelle exclusion. L'accès aux clés et la couche n'exposent ni `ValueSerializer`, ni `SerializerContext`, ni `TypeConstraint`. | ✅ | ✅ ([R16](research.md)) |
| IV. Lecture sûre | Les moteurs ne lisent pas de texte : le texte reste lu par les formats du fork, déjà couverts. Aucun nom de classe n'est lu depuis la configuration ; pas de polymorphisme (hors périmètre). `disableJdkUnsafe()` empêche Gson de créer un objet sans constructeur. | ✅ | ✅ |
| V. Tests d'abord | Chaque comportement commence par un test rouge : suites communes de `test-serde`, tests de module, tests de `core` ; Gson testé aux deux bornes. | ✅ | ✅ |
| Contraintes techniques | Java 21 inchangé ; nouvelles dépendances justifiées et jamais transitives hors du module qui les choisit (FR-002, FR-003) ; Javadoc et annotations JetBrains sur toute API publique. | ✅ | ✅ |
| Flux | Branche depuis `dev`, commits conventionnels, versions par release-please (paquet unique : les nouveaux modules suivent sans configuration). | ✅ | ✅ |

## Project Structure

### Documentation (this feature)

```text
specs/003-serde-engines/
├── spec.md
├── plan.md                       # ce fichier
├── research.md                   # Phase 0 : décisions R1 à R17
├── data-model.md                 # Phase 1 : entités et contraintes
├── quickstart.md                 # Phase 1 : validation de bout en bout
├── contracts/
│   ├── key-access-api.md         # ConfigKeyDescriber, TypeKeys, KeyEntry, chemin d'erreur
│   ├── metadata-layer-api.md     # SerdeMetadata, WritePlan, ReadPlan, protocole d'un moteur
│   └── engine-modules.md         # GsonSerdeEngine, JacksonSerdeEngine, ponts, FR-019
├── checklists/requirements.md
└── tasks.md                      # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
settings.gradle.kts                      # include serde-gson, serde-jackson, test-serde
build.gradle.kts                         # jacocoAggregation : serde-gson, serde-jackson
gradle/libs.versions.toml                # gson, gsonUpperBound, jackson, junitJupiterApi, junitJupiterParams
buildSrc/src/main/kotlin/night-config-lib.gradle.kts   # nom de module : '-' → '.'
.github/renovate.json5                   # pas de mise à jour automatique de Gson
README.md, CONTRIBUTING.md               # sections Gson et Jackson ; relèvement de la borne Gson

core/src/main/java/re/neotamia/nightconfig/core/serde/
├── ConfigKeyDescriber.java              # NOUVEAU (public)
├── TypeKeys.java                        # NOUVEAU (public, scellé : Section, EnumConstants, Value)
├── KeyEntry.java                        # NOUVEAU (public)
├── DefaultKeyDescriber.java             # NOUVEAU (package-private)
├── SerdeMetadata.java                   # NOUVEAU (public)
├── WritePlan.java                       # NOUVEAU (public)
├── ReadPlan.java                        # NOUVEAU (public)
├── MetadataWalker.java                  # NOUVEAU (package-private : parcours commun)
├── SerdeContext.java                    # fork : keyDescriber()
├── SerdeException.java                  # origine : chemin (ajout)
├── SerdeAssertException.java            # origine : constructeur avec chemin (ajout)
└── ObjectSerializer.java                # origine : findValueSerializerForClass, package-private (ajout)
core/src/test/java/re/neotamia/nightconfig/core/serde/
├── SerdeExceptionPathTest.java          # NOUVEAU
├── DefaultKeyDescriberTest.java         # NOUVEAU
└── metadata/                            # paquet à part : n'utilise que l'API publique
    ├── SerdeMetadataTest.java           # NOUVEAU
    └── NaiveEngine.java                 # NOUVEAU : moteur de test qui ignore les annotations

test-serde/                              # NOUVEAU, non publié
├── build.gradle.kts
└── src/main/java/re/neotamia/nightconfig/serde/testkit/
    ├── Formats.java, ConfigAssertions.java
    ├── model/…                          # modèles d'équivalence et de métadonnées
    ├── AbstractEngineEquivalenceTest.java
    ├── AbstractKeyConformanceTest.java
    └── AbstractMetadataEquivalenceTest.java
test-serde/src/test/java/…/ConfigAssertionsTest.java

serde-gson/                              # NOUVEAU, publié
├── build.gradle.kts                     # compileOnly gson ; suite gsonUpperBound, dont check dépend
└── src/main/java/re/neotamia/nightconfig/serde/gson/
    ├── GsonSerdeEngine.java             # public
    ├── GsonNamingBridge.java            # public
    ├── package-info.java
    ├── JsonTreeConverter.java           # arbre ↔ configuration (S1)
    ├── ExactNumberStrategy.java, IntegralNumbers.java, StrictEnums.java
    ├── ExistingInstanceReader.java      # lecture dans un objet existant
    ├── GsonFields.java, GsonFieldProbe.java   # champs, clés ; exclusions observées par sonde (R12)
    ├── GsonKeyDescriber.java            # accès aux clés et FR-019
    └── GsonErrorLocator.java            # passe de diagnostic (chemin d'erreur)
serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/
    ├── GsonEquivalenceTest.java, GsonConversionTest.java, GsonExistingObjectTest.java,
    ├── GsonErrorTest.java, GsonKeyAccessTest.java, GsonKeyConformanceTest.java,
    └── GsonMetadataTest.java, GsonNamingBridgeTest.java, GsonForbiddenAnnotationsTest.java

serde-jackson/                           # NOUVEAU, publié (structure parallèle)
└── src/main/java/re/neotamia/nightconfig/serde/jackson/
    ├── JacksonSerdeEngine.java, JacksonNamingBridge.java, package-info.java
    ├── JsonNodeConverter.java, DeclarationOrder.java, ExactNumbers.java
    └── JacksonKeyDescriber.java
```

**Structure Decision**: la structure multi-module est conservée. Les nouveaux types de `core` vont
dans `core.serde`, dans des fichiers nouveaux. Chaque moteur a son module publié, nommé `serde-…`,
et les suites communes sont dans un module de test non publié, comme `test-shared`.

## Ordre de réalisation (indicatif pour `/speckit-tasks`)

1. **Build et fondations** : catalogue de versions, nom de module dans la convention, modules
   `test-serde` et `serde-gson` vides (dépendances vérifiées), chemin d'erreur dans `SerdeException`.
2. **US1, Gson** (P1) : suite d'équivalence rouge → convertisseur d'arbre → nombres → moteur →
   objet existant → énumérations et erreurs → deux bornes.
3. **US3, accès aux clés** (P2, avancée parce que US2 en dépend) : API et descripteur du moteur par
   défaut dans `core` → conformité commune → descripteur Gson.
4. **US2, métadonnées et nommage** (P1) : couche dans `core` (prouvée contre le moteur par défaut)
   → pont de nommage Gson → intégration dans le moteur Gson → FR-019 → documentation Gson. Le module
   Gson est alors livrable (FR-030).
5. **US4, Jackson** (P3) : module, conversion, ordre, accès aux clés, métadonnées, documentation.
   Livrable dans une version ultérieure (FR-030).

US1 ne dépend que des fondations. US3 a besoin du moteur Gson (US1) pour son descripteur Gson. US2
a besoin de US3. US4 réutilise tout.

## Décisions prises (2026-12-14)

- Noms : `serde-gson` et `serde-jackson`, paquets `re.neotamia.nightconfig.serde.gson` et
  `.serde.jackson` (R2).
- Gson 2.10.1 à 2.15.0 (spec) ; procédure de relèvement de la borne haute dans R3 et le README.
- Jackson 3.3.0, version courante au 2026-12-14 (R1).
- Les écarts relevés entre spec, code et moteurs sont listés dans [tasks.md](tasks.md) (E1 à
  E13), tous tranchés.
- **E1 (utilisateur)** : le moteur Gson désactive la construction par `Unsafe`
  (`disableJdkUnsafe()`) ; une classe sans constructeur sans argument utilisable demande un
  `InstanceCreator`.
- **E4 (utilisateur)** : le moteur par défaut est corrigé, pas recopié : un `@SerdeConfig` à `key`
  vide suit la stratégie de nommage. Le correctif est une PR de night-config à part (branche
  `fix/serde-config-key-naming`), fusionnée avant l'implémentation de cette spec (prérequis, T001) ;
  les ponts et l'accès aux clés n'ont donc aucun cas particulier.
- Aucune référence à `com.google.gson.internal` : Gson est un module nommé sous NeoForge et Forge
  (R18).

## Points ouverts

- **Records en lecture** : le moteur par défaut n'applique ni `@SerdeDefault` ni `@SerdeAssert` à la
  lecture d'un record (E3) ; la couche de métadonnées fait de même. Un correctif du moteur par défaut
  changerait les deux ensemble.
- **japicmp pour les nouveaux modules** : à ajouter à la liste de `build.gradle.kts` après la
  première release qui les publie (R16).
- **Proposer les modules à l'origine** : hors périmètre (spec).

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| Ajouts dans deux fichiers d'origine (`SerdeException`, `SerdeAssertException`), alors que les hypothèses de la spec prévoyaient des fichiers propres au fork (écart E7, hypothèse corrigée dans la spec) | FR-012 exige un chemin exploitable sans analyser le message, y compris pour une erreur d'assertion | Une sous-classe propre au fork ne couvre pas `SerdeAssertException`, qui est `final` ; un chemin seulement dans le message ne satisfait pas FR-012. Les ajouts ne changent aucune ligne existante (conflit de synchronisation improbable). |
| Ajout d'une méthode package-private `findValueSerializerForClass(Class<?>, SerializerContext)` dans `ObjectSerializer` (fichier d'origine, écart E7) | `DefaultKeyDescriber` doit savoir si un type est une section sans avoir de valeur : les fournisseurs sont privés et `findValueSerializer` prend une valeur | Une copie des fournisseurs par réflexion dans un fichier du fork serait plus fragile qu'une méthode de quelques lignes ; les lignes existantes ne changent pas (R12). |
| Sonde des champs Gson (`GsonFieldProbe`) au lieu de lire les règles d'exclusion | `Gson.excluder()` rend une classe de `com.google.gson.internal`, non exportée : `IllegalAccessError` quand Gson est un module nommé (NeoForge, Forge) (R18) | Réimplémenter les exclusions ignorerait les stratégies de l'utilisateur ; la sonde les observe toutes, y compris les champs `Object`, `JsonElement` et `@JsonAdapter` (elle observe les sauts à la lecture), avec deux limites documentées : classe non constructible, constructeur qui refuse les valeurs par défaut (R12). |
