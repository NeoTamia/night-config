# Quickstart : valider la feature

**Spec** : [spec.md](spec.md) · **Plan** : [plan.md](plan.md)

Ce guide liste les vérifications de bout en bout. Le détail des comportements est dans
[contracts/](contracts/) ; le code des tests est produit à l'implémentation.

## Prérequis

- Un JDK qui fait tourner Gradle 9.9.1 (vérifié avec le JDK 27 de la machine) ; les modules
  compilent avec la toolchain Java 21, fournie par Foojay.
- Sous-module `toml-test` initialisé : `git submodule update --init`.
- Accès réseau à Maven Central (Gson 2.10.1 et 2.15.0, Jackson 3.3.0) et à
  `https://repo.neotamia.re/snapshots` (référence japicmp).

## 1. Non-régression et compatibilité (SC-006)

```sh
./gradlew test-everything japicmp --continue
```

Résultat attendu : succès, sans test existant modifié ; japicmp sans rupture ni nouvelle exclusion.

## 2. Dépendances (FR-002, FR-003, SC-002)

```sh
./gradlew :core:dependencies :json:dependencies :toml:dependencies :yaml:dependencies :hocon:dependencies --configuration runtimeClasspath
./gradlew :serde-gson:dependencies --configuration runtimeClasspath
./gradlew :serde-gson:generatePomFileForMavenPublication :serde-gson:generateMetadataFileForMavenPublication
```

Résultat attendu : la première sortie est identique à celle d'avant la feature (instantané pris en
Phase 1 de [tasks.md](tasks.md)) et ne contient ni `gson` ni `jackson` ; la deuxième ne contient pas
`com.google.code.gson` ; le POM et le fichier `.module` de `serde-gson` (dans
`serde-gson/build/publications/maven/`) ne citent pas Gson. `serde-jackson` cite
`tools.jackson.core:jackson-databind:3.3.0`.

## 3. Moteur Gson, deux bornes (US1, FR-031, FR-032, SC-001)

```sh
./gradlew :serde-gson:check            # test (Gson 2.10.1) et gsonUpperBound (Gson 2.15.0)
./gradlew :serde-gson:gsonUpperBound   # Gson 2.15.0 seul
! grep -rn 'com\.google\.gson\.internal' serde-gson/src   # R18 : aucune référence
```

Résultat attendu : les deux tâches passent, le `grep` ne trouve rien. `GsonEquivalenceTest` compare, pour chaque format et
chaque modèle, la configuration écrite par Gson à celle du moteur par défaut (clés, ordre, valeurs,
classes des valeurs, aucun objet Gson) et relit chaque configuration en nouvel objet, en objet
existant et en record. Vérifier dans les rapports
(`serde-gson/build/reports/tests/test/index.html` et `…/gsonUpperBound/index.html`) que le nombre de
tests est le même.

Essai manuel (facultatif), dans un test jetable :

```java
Gson gson = new GsonBuilder().create();
GsonSerdeEngine engine = GsonSerdeEngine.builder(gson).namingStrategy(NamingStrategy.KEBAB_CASE).build();
CommentedConfig config = TomlFormat.instance().createConfig();
config.setSerdeContext(engine.serdeContext());
engine.serializeFields(new Settings(), config);   // keys in kebab-case, comments set
```

## 4. Accès aux clés (US3, FR-020 à FR-025, SC-004)

```sh
./gradlew :core:test --tests '*DefaultKeyDescriberTest*'
./gradlew :serde-gson:test --tests '*KeyAccess*' --tests '*KeyConformance*' \
          :serde-gson:gsonUpperBound --tests '*KeyAccess*' --tests '*KeyConformance*'
```

Résultat attendu : succès. La conformité confronte chaque réponse de `describe` à ce que le moteur
écrit et lit. Un `SerdeContext` construit avec un moteur externe de test sans l'interface rend
`Optional.empty()`.

## 5. Métadonnées et nommage (US2, FR-040 à FR-042, SC-005)

```sh
./gradlew :core:test --tests '*metadata.SerdeMetadataTest*'
./gradlew :serde-gson:check   # les deux bornes
```

Résultat attendu : mêmes commentaires, mêmes valeurs par défaut, mêmes erreurs d'assertion qu'avec le
moteur par défaut ; `maxHP` devient `max-hp` avec le pont (et `max-h-p` avec
`FieldNamingPolicy.LOWER_CASE_WITH_DASHES`) ; un fichier TOML écrit par le moteur par défaut en
kebab-case est relu puis réécrit par Gson sans clé non reconnue.

## 6. Moteur Jackson (US4)

```sh
./gradlew :serde-jackson:test
```

Résultat attendu : succès, dont la suite d'équivalence, l'ordre des clés avec héritage malgré le tri
alphabétique par défaut de Jackson 3, et les erreurs explicites pour `@JsonUnwrapped`, any-getter et
any-setter.

## 7. Documentation (FR-033, SC-007)

Lire les sections Gson et Jackson du `README.md` : construire et attacher le contexte, pont de
nommage, plage de versions de Gson et procédure pour la relever, table des équivalences
d'annotations, écarts connus. Critère de revue SC-007 : un lecteur qui connaît Gson branche le
moteur sur une configuration existante en suivant seulement le README.

`--tests` ne s'applique qu'à la tâche qui le précède : pour filtrer les deux bornes, le répéter après
`test` et après `gsonUpperBound`.
