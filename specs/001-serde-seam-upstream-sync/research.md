# Research : moteur de conversion remplaçable et synchronisation avec l'origine

**Date** : 2026-12-01 · **Spec** : [spec.md](spec.md) · **Plan** : [plan.md](plan.md)

Chaque section donne la décision, la raison et les alternatives écartées. Les constats marqués
« vérifié » ont été reproduits le 2026-12-01 sur `de2b520` (branche de la spec, base `dev`).

---

## R1. Forme du point d'extension

**Décision** : deux interfaces publiques nouvelles dans `re.neotamia.nightconfig.core.serde`,
`ConfigSerializer` (écriture) et `ConfigDeserializer` (lecture), dans deux fichiers propres au fork.
`ObjectSerializer` et `ObjectDeserializer` les implémentent (`implements` ajouté, méthodes
existantes inchangées). Détail : [contracts/serde-engine-api.md](contracts/serde-engine-api.md).

- Écriture : `serialize(Object, Supplier<? extends Config>)` (valeur → valeur de configuration) et
  `serializeFields(Object, Config)` (objet → configuration existante) ; variante
  `serializeFields(Object, Supplier<C>)` en méthode par défaut.
- Lecture : `deserialize(Object, Type)` (valeur → nouvel objet, type générique accepté) et
  `deserializeFields(UnmodifiableConfig, Object)` (→ objet existant) ; variantes par défaut
  `deserializeFields(UnmodifiableConfig, Supplier)` (→ nouvel objet) et
  `deserializeToRecord(UnmodifiableConfig, Class)` (→ record).

**Raison** : les signatures reprennent exactement celles des classes actuelles, donc les deux classes
implémentent les contrats sans nouvelle méthode, sauf `ObjectDeserializer.deserialize(Object, Type)`
(voir R2). Un moteur externe n'a que deux méthodes abstraites à fournir par contrat. Les variantes par
défaut lui laissent la liberté de les surcharger (Gson et Jackson savent construire un record
directement). Aucune méthode ne touche aux convertisseurs, adaptateurs ou stratégies de nommage
(FR-006).

**Noms** : `ConfigSerializer` / `ConfigDeserializer`. Écartés : `ObjectWriter` / `ObjectReader`
(collision avec les classes Jackson du même nom, que NTConfig 003 importera dans les mêmes fichiers),
`Serializer` / `Deserializer` (trop générique, collision avec Gson), `SerdeEngine` unique (un seul
contrat empêcherait de combiner un moteur d'écriture et un moteur de lecture différents, ce que
`SerdeContext` permet déjà).

**Alternatives écartées** :
- *Rendre `ObjectSerializer` / `ObjectDeserializer` non `final` et laisser les moteurs en hériter* :
  le moteur externe hériterait de toute la mécanique interne (enregistrement, nommage), contraire à
  FR-006 et à la constitution (III). Cela obligerait aussi à modifier ces deux fichiers d'origine plus
  qu'il ne faut.
- *Classes abstraites plutôt qu'interfaces* : un moteur Gson ou Jackson aurait une super-classe
  imposée. Les interfaces avec méthodes par défaut suffisent.

## R2. Lecture d'une valeur vers un type arbitraire

**Décision** : ajouter à `ObjectDeserializer` la méthode publique
`<T> T deserialize(Object configValue, Type targetType)`. Elle fait exactement ce que fait aujourd'hui
`SerdeContext.deserialize` : `new DeserializerContext(this).deserializeValue(value, new TypeConstraint(targetType))`.

**Raison** : `getTyped` lit une valeur quelconque (chaîne, liste, section), pas seulement une
section. Le contrat doit donc avoir une lecture « valeur → objet ». `TypeConstraint` accepte déjà un
`java.lang.reflect.Type` complet. Le comportement par défaut ne change pas, puisque c'est le même
code, déplacé. C'est la seule méthode ajoutée à un fichier d'origine pour le point d'extension.

**Alternative écartée** : la garder dans `SerdeContext` avec un `instanceof ObjectDeserializer`.
Cela obligerait le contrat à exposer `DeserializerContext`, un mécanisme interne.

## R3. `SerdeContext` avec un moteur externe

**Décision** :
- Les champs deviennent `ConfigSerializer` et `ConfigDeserializer`. Le constructeur
  `SerdeContext(ObjectSerializer, ObjectDeserializer)` est conservé, et le constructeur
  `SerdeContext(ConfigSerializer, ConfigDeserializer)` est ajouté. Avec les types concrets, la
  surcharge la plus spécifique (l'ancienne) est choisie, donc le code existant recompile à
  l'identique.
- `getSerializer()` et `getDeserializer()` gardent leur type de retour concret. Ils lèvent
  `IllegalStateException` si le moteur correspondant n'est pas celui par défaut ; le message renvoie
  vers `getConfigSerializer()` / `getConfigDeserializer()`, deux méthodes nouvelles.
- `registerTypeAdapter` lève `IllegalStateException` dès qu'un des deux moteurs n'est pas celui par
  défaut. La vérification a lieu avant toute modification, donc pas d'enregistrement partiel. Cela
  correspond au scénario 4 de NTConfig 003 : l'erreur est explicite quand on enregistre un
  adaptateur propre au moteur par défaut sur un moteur Gson.
- `serialize(Object)` et `deserialize(Object, Class)` délèguent aux contrats. On ajoute
  `deserialize(Object, Type)`.
- `SerdeContext.Builder` reste inchangé : il construit toujours le moteur par défaut.

**Raison** : FR-003 (constructeurs actuels conservés) et FR-007 (aucune signature modifiée). Changer
le type de retour de `getSerializer()` serait une rupture binaire, que japicmp détecterait. Retourner
`null` à la place d'une exception déplacerait l'erreur loin de sa cause.

## R4. Accès typé et types génériques (clarification Q3)

**Décision** : quatre méthodes par défaut nouvelles dans `UnmodifiableConfig`, à côté des variantes
`Class<T>` propres au fork : `getTyped(String, Type)`, `getTyped(List<String>, Type)`,
`getTypedOrElse(String, Type, T)`, `getTypedOrElse(List<String>, Type, T)`. Elles appellent
`SerdeContext.deserialize(Object, Type)`. `Config.setTyped` ne change pas : il sérialise la valeur
d'après son type à l'exécution, via `SerdeContext.serialize`, donc via le contrat.

**Raison** : `METHOD_NEW_DEFAULT` est déjà exclu des ruptures dans la tâche japicmp. Avec un
argument `Foo.class`, la variante `Class<T>` est plus spécifique et reste choisie, donc aucun appel
existant ne change de cible. Le bloc d'accès typé de `UnmodifiableConfig` est propre au fork, ce qui
n'ajoute pas de conflit avec l'origine.

**Type générique côté appelant** : on accepte n'importe quel `java.lang.reflect.Type`. Les
intégrateurs fournissent le leur : `TypeToken.getType()` de Gson, `TypeReference.getType()` de
Jackson, ou une implémentation de `ParameterizedType`. `TypeConstraint.ManuallyParameterized` est
package-private et le reste. Le fork n'ajoute pas de « type token », ce qui évite une API de plus.

## R5. Types d'erreur créables par un moteur externe

**Décision** : les deux constructeurs de `SerdeException` et ceux de `SerdeAssertException` passent
de package-private à `public`, avec une Javadoc. Les classes ne changent pas autrement :
`SerdeAssertException` reste `final`.

**Raison** : FR-005. Élargir la visibilité d'un constructeur est compatible, en binaire comme en
source. Le changement est d'une ligne par constructeur dans deux fichiers d'origine.

**Alternative écartée** : des fabriques statiques dans un fichier du fork. Ce serait une API
parallèle, sans gain.

## R6. Vérification japicmp (clarification Q4)

**Constats (vérifiés)** :
- `japicmp-previous-version/` est vide (`*.jar` est ignoré par git) : la tâche actuelle ne compare
  rien tant que quelqu'un n'y a pas copié des jars à la main.
- Les releases du fork sont publiées dans le dépôt **`snapshots`** de `https://repo.neotamia.re`
  (nom par défaut de `repository.name`). `releases` renvoie 404. Pour `core`, `maven-metadata.xml`
  donne `release = 3.10.5` (versions 3.9.1 → 3.10.5).
- La tâche actuelle, une fois les jars 3.10.5 copiés, **échoue avant toute comparaison** :
  `Class not found: org.snakeyaml.engine.v2.api.StreamDataWriter`. Les dépendances des modules ne
  sont pas sur le classpath.
- Correctif prototypé dans un worktree jetable : une configuration Gradle `japicmpBaseline`
  (dépendances transitives), `oldArchives` limité aux cinq jars `re.neotamia.night-config`,
  `oldClasspath` = la configuration complète, `newArchives` = les cinq jars construits et
  `newClasspath` = les `runtimeClasspath` des modules. Résultat : **`dev` passe contre 3.10.5**,
  et une rupture introduite exprès (`getSerializer()` rendu package-private) fait échouer la tâche
  (« Detected binary changes »).
- Gradle 8.8 ne démarre pas avec le JDK 27 par défaut de la machine (« 27.0.1.0.3 ») ; JDK 21 requis
  (`JAVA_HOME`). La CI utilise déjà Java 21.

**Implémentation de référence** (prototype vérifié, à reprendre tel quel dans `build.gradle.kts`) :

```kotlin
repositories {
	mavenCentral()
	maven("https://repo.neotamia.re/snapshots")
}

val japicmpBaseline by configurations.creating
val japicmpBaselineVersion = providers.gradleProperty("japicmpBaselineVersion").orElse("latest.release")
dependencies {
	for (m in listOf("core", "hocon", "json", "toml", "yaml")) {
		japicmpBaseline("re.neotamia.night-config:$m:${japicmpBaselineVersion.get()}")
	}
}

tasks.register<JapicmpTask>("japicmp") {
	val newJars = files(/* the five project(":x").tasks.named("jar") as today */)
	val baselineJars = japicmpBaseline.incoming.artifactView {
		componentFilter {
			it is org.gradle.api.artifacts.component.ModuleComponentIdentifier &&
				it.group == "re.neotamia.night-config"
		}
	}.files
	oldArchives.from(baselineJars)
	oldClasspath.from(japicmpBaseline)
	newArchives.from(newJars)
	newClasspath.from(
		project(":yaml").configurations.named("runtimeClasspath"),
		project(":hocon").configurations.named("runtimeClasspath"),
		newJars,
	)
	// htmlOutputFile, onlyBinaryIncompatibleModified, failOnSourceIncompatibility,
	// compatibilityChangeExcludes, classExcludes: unchanged
}
```

**Décision** :
- Dans `build.gradle.kts` (racine) : dépôt `https://repo.neotamia.re/snapshots`, configuration
  `japicmpBaseline` et propriété Gradle `japicmpBaselineVersion` (défaut `latest.release`,
  surchargeable avec `-PjapicmpBaselineVersion=3.10.5`). La tâche utilise les archives et classpaths
  décrits plus haut. Le dossier `japicmp-previous-version/` et l'étape manuelle de
  `CONTRIBUTING.md` sont retirés ; `CONTRIBUTING.md` décrit la nouvelle commande.
- CI : `.github/workflows/test.yml` passe `test-command: "./gradlew test japicmp"` au workflow
  réutilisable `NeoTamia/actions/.github/workflows/jvm-test.yml`, qui expose déjà ce paramètre
  (défaut `./gradlew test`). Une rupture fait échouer le job, donc la PR.
- Les exclusions existantes (`FileConfigBuilder`, `CommentedFileConfigBuilder`, changements
  compatibles, `METHOD_NEW_DEFAULT`) restent ; aucune n'est ajoutée (SC-007).

**Raison** : `latest.release` suit automatiquement la dernière release publiée, sans tag local
(aucun tag de release du fork n'existe sur `origin` : le dernier est `v3.8.3`, celui de l'origine).
Pendant une PR de release, la version en cours n'est pas encore publiée, donc la référence reste la
précédente.

**Alternatives écartées** : construire la référence depuis `main` (plus lent, et moins fidèle à ce
que les consommateurs ont reçu) ; épingler la version dans `gradle.properties` (une mise à jour
manuelle de plus à chaque release).

## R7. YAML : étiquettes inconnues et limites, sur les deux chemins (clarification Q1)

**Constats (vérifiés)**, avec `YamlFormat.defaultInstance()` sur `de2b520` :

| Entrée | Sans commentaires (`loadFromReader`) | Avec commentaires (`Compose`) |
|---|---|---|
| `a: !foo bar` | ParsingException (`ConstructorException`, étiquette nommée) | **accepté, `ScalarNode` SnakeYAML stocké dans la config** |
| `a: !!java.io.File /tmp/x` | ParsingException | **accepté, `ScalarNode` stocké** |
| `a: !foo {b: 1}` | ParsingException | **accepté, étiquette ignorée en silence** |
| `a: 1\na: 2` | ParsingException (`DuplicateKeyException`) | **accepté, la dernière valeur gagne** |
| `&k {x: 1}: 2` (clé non scalaire) | ParsingException (cause `ClassCastException`) | **entrée perdue en silence** |
| `a: &r [*r]` (structure auto-référente) | **`StackOverflowError` non rattrapé** (dans `YamlParser.convertValue`) | **`StackOverflowError` non rattrapé** |
| `&k [*k]: 1` (clé récursive, vérifié le 2026-12-02) | **`StackOverflowError` non rattrapé** (dans SnakeYAML Engine : `ArrayList.hashCode` de la clé, malgré `setAllowRecursiveKeys(false)`) | **entrée perdue en silence** |
| Bombe d'alias (10 niveaux × 9) | ParsingException (`max=50`) | ParsingException (`max=50`) |

Aucune instanciation de classe arbitraire : SnakeYAML Engine n'a pas de constructeur de classes Java
(il n'a pas d'équivalent de `!!java...` comme SnakeYAML 1.x). C'est la preuve attendue pour classer
`9c3631b` comme « écartée ». En revanche, le chemin commenté contourne le constructeur, et avec lui
les contrôles de SnakeYAML Engine (étiquettes, clés dupliquées). Les deux chemins plantent sur une
structure auto-référente.

**Décision** :
1. Tests d'abord : une classe de test paramétrée sur les deux chemins (destination `Config` et
   destination `CommentedConfig`) couvre chaque ligne du tableau, plus une étiquette légitime
   personnalisée en mode tolérant. Ces tests échouent aujourd'hui pour les cellules en gras.
2. Nouveau type public propre au fork, `UnknownTagPolicy { REJECT, KEEP_RAW }`, dans
   `re.neotamia.nightconfig.yaml`. `REJECT` est la valeur par défaut. Il est porté par `YamlFormat`
   via une nouvelle fabrique `configuredInstance(LoadSettings, DumpSettings, UnknownTagPolicy)` et un
   accesseur `getUnknownTagPolicy()`. Les fabriques existantes gardent leur signature et utilisent
   `REJECT`. Contrat : [contracts/yaml-unknown-tags.md](contracts/yaml-unknown-tags.md).
3. Chemin sans commentaires : en `REJECT`, le comportement actuel de SnakeYAML Engine est conservé.
   En `KEEP_RAW`, on passe à `Load` un constructeur du fork (fichier nouveau, sous-classe de
   `StandardConstructor`) qui construit un nœud d'étiquette inconnue selon sa nature : chaîne,
   liste ou table.
4. Chemin commenté (`YamlParser`, code du fork) : contrôle explicite des étiquettes sur chaque nœud
   (scalaire, séquence, table), selon la politique. Les clés dupliquées et les clés non scalaires
   sont rejetées, comme sur l'autre chemin. Aucun `Node` n'est stocké : la branche `return value;`
   de `convertScalarValue` disparaît.
5. Structures auto-référentes et clés récursives : le chemin sans commentaires passe lui aussi par
   `Compose` (`Load.loadFromReader` ne fait rien d'autre que composer puis construire). Un même
   contrôle de récursion s'applique au graphe de nœuds sur les deux chemins, et lève une
   `ParsingException` explicite. Seulement ensuite, le chemin sans commentaires construit le
   document (`constructSingleDocument`) avec `StandardConstructor` ou `KeepRawTagConstructor`. Le
   débordement dans SnakeYAML Engine (clé récursive) n'est ainsi jamais atteint.
6. Message d'erreur : il nomme l'étiquette et la position (ligne et colonne, tirées du `Mark` du
   nœud), sous forme de `ParsingException`, comme les autres erreurs de lecture.

**Raison** : FR-010 à FR-012 et la constitution (IV) : chaque chemin doit être couvert par des tests,
et la sûreté se prouve par un test. Les écarts du chemin commenté sont des défauts du code du fork,
pas de l'origine. Les corriger ne crée aucune divergence supplémentaire.

**Alternative écartée** : faire passer le chemin commenté par le constructeur de SnakeYAML Engine
(`Compose` puis construction). On perdrait l'accès aux commentaires portés par les nœuds, raison
d'être de ce chemin.

## R8. Reprise des modifications d'origine et adaptation des paquets

**Constats (vérifiés)** :
- Remote `upstream` ajouté (`https://github.com/TheElectronWill/night-config.git`, push désactivé,
  `tagOpt --no-tags`). `a3f403b` est bien un ancêtre de `HEAD`.
- `a3f403b..upstream/master` : **16 commits, dont 12 hors merges** (les 14 de l'analyse, plus
  `7d4b04f` et son merge `a971a95`). Liste complète et statuts prévus :
  [contracts/upstream-sync-registry.md](contracts/upstream-sync-registry.md).
- Le fork a fusionné les source sets multi-release : un seul `src/main/java` et un seul
  `src/test/java` par module (Java 21). L'origine garde `src/main/java`, `src/main/java17`,
  `src/test/java11` et `src/test/java17`.
- Essai d'application (`git format-patch` → réécriture des paquets et des chemins → `git am -3`),
  chaque commit étant appliqué seul sur `HEAD` : seul `9e61e56` (foojay) passe proprement. Les autres
  sont en conflit ou dépendent d'un commit précédent non appliqué :
  `71da4cc` (hunk de version dans `buildSrc`), `8e767c2` (`StringParser`, `TableParser`),
  `7d4b04f` (`TomlParserTest`), `311c857` / `bd97c85` (`ConfigToPojoDeserializer`,
  `SerdeWithRecordTest`), `9d2c956` (`TomlParser`, `YamlFormat`), `6c02403` (README) et `4279e15`
  (version).

**Décision** :
- Script `scripts/upstream/port.sh` : prend un ou plusieurs SHA dans l'ordre chronologique et un type
  conventionnel obligatoire (`--type 'fix(toml)'`).
  1. `git format-patch -1 --stdout <sha>`.
  2. Réécriture : `com/electronwill/nightconfig` → `re/neotamia/nightconfig`,
     `com.electronwill.nightconfig` → `re.neotamia.nightconfig`, `src/main/java17/` →
     `src/main/java/`, `src/test/java11/` et `src/test/java17/` → `src/test/java/`.
  3. Sujet réécrit en `<type>: <sujet d'origine>`, et trailer `Upstream-Commit: <sha complet>` ajouté.
  4. `git am -3`. En cas de conflit, le script s'arrête avec la procédure à suivre (résoudre, puis
     `git am --continue`) et rappelle de mettre à jour le registre.
  Le script est idempotent : il refuse un SHA déjà présent dans un trailer `Upstream-Commit` de la
  branche.
- Ordre de reprise : `71da4cc` → `8e767c2` → `d47ee2a` → `7d4b04f` (TOML), puis `77d6684` →
  `311c857` → `bd97c85` (records), puis `9d2c956` (Javadoc, seulement les hunks des fichiers
  `toml/`). `9e61e56` (foojay) est repris aussi, puisqu'il passe proprement et ne touche que le
  build.
- Records : la clé d'un composant est résolue par `configKey(field)` du `DeserializerContext` du
  fork (`@SerdeKey`, puis stratégie de nommage). C'est la même règle que pour les champs, alors que
  l'origine n'a que `@SerdeKey`. Conséquence : un record lu avec une stratégie de nommage autre que
  l'identité utilise désormais les clés transformées, comme à l'écriture. Ce changement de
  comportement est couvert par un test et noté dans le registre.
- TOML 1.1 : `TomlVersion` (nouvel enum public) et `TomlParser#get/setTomlVersion` sont repris tels
  quels. La version par défaut reste **`v1_0`**, comme à l'origine (divergence minimale), et 1.1 est
  activable par le parseur. Le pointeur du sous-module `toml-test` suit celui de `d47ee2a`.
- Le hunk de version de `71da4cc` (`buildSrc`) est retiré à la résolution. La version vient de
  release-please.

**Alternatives écartées** : `git cherry-pick` sans réécriture (chemins introuvables, rien
n'applique) ; un filtre `git filter-repo` sur tout l'historique d'origine (lourd, et inutile pour une
douzaine de commits par an).

## R9. Registre et vérification périodique (clarification Q5)

**Décision** :
- Registre : `UPSTREAM-SYNC.md` à la racine, avec un tableau Markdown d'une ligne par commit d'origine
  hors merges. La colonne SHA est lue par le script de vérification. Format exact :
  [contracts/upstream-sync-registry.md](contracts/upstream-sync-registry.md).
- Les commits de fusion ne sont pas répertoriés : `--no-merges`, puisque leur contenu est celui des
  commits fusionnés. Le registre le dit en tête.
- `scripts/upstream/check.sh` :
  - lit la base dans le registre ;
  - liste `git rev-list --no-merges <base>..<ref>` ;
  - signale les SHA absents ;
  - valide les lignes : statut dans l'ensemble autorisé ; raison obligatoire pour « écartée » ;
    référence obligatoire (commit ou PR du fork) pour « reprise ».
  - Codes de sortie : 0 à jour, 1 commits manquants, 2 registre invalide.
  - `--format issue` produit le corps de l'issue.
- `.github/workflows/upstream-sync.yml` :
  - déclenchement : `schedule` (lundi 06:00 UTC, ce qui tient le délai de 7 jours de SC-006) et
    `workflow_dispatch` ;
  - permissions : `contents: read`, `issues: write` ;
  - étapes : checkout complet, puis `git fetch --no-tags` de `master` d'origine, puis `check.sh`,
    puis `gh` :
    - s'il y a des manquants et aucune issue ouverte avec le label `upstream-sync`, une issue est
      créée (label créé s'il le faut) ;
    - s'il y a des manquants et que l'issue existe, son corps est remplacé ;
    - s'il n'y a plus de manquants et que l'issue est ouverte, un commentaire est ajouté puis l'issue
      est fermée.
  Le doublon est impossible : il ne peut exister qu'une issue ouverte portant ce label, et la
  recherche se fait par label et par état.
- Le même `check.sh` (registre valide et complet par rapport à `upstream/master` au moment du merge)
  est lancé en local dans la procédure de reprise. Il n'est pas en CI de PR, pour qu'un commit
  d'origine publié pendant une PR ne la bloque pas.

**Contrainte** : GitHub n'exécute un workflow `schedule` que depuis la branche par défaut du dépôt,
ici `main`. La vérification périodique ne sera donc active qu'après la fusion de `dev` dans `main`.
Avant cela, on peut lancer le script à la main ou `workflow_dispatch` (lui aussi exige que le fichier
soit sur la branche par défaut).

**Alternatives écartées** : registre en YAML ou JSON (moins lisible pour le mainteneur, et un fichier
Markdown généré à maintenir en plus) ; une issue par commit (écartée en clarification).

## R10. Dépendances et outils

- Aucune dépendance d'exécution nouvelle. Le build ajoute une configuration Gradle limitée à japicmp.
- Les scripts sont en Bash avec `git` ; le workflow utilise `gh`, déjà présent sur les runners
  GitHub.
- JDK 21 pour construire (Gradle 8.8 ne gère pas le JDK 27 installé par défaut sur la machine de
  développement).

## R11. Introspection du sérialiseur par défaut (demande NTConfig, 2026-12-02)

**Besoin** : NTConfig (`UnknownKeyPreserver`) lit le champ privé
`ObjectSerializer.applyTransientModifier` par réflexion, et recopie `preCheck` et `configKey`.
Aujourd'hui, la copie donne les mêmes résultats. Mais toute évolution des règles du fork (nouvelle
annotation de clé, champ de record) la ferait diverger sans erreur, et la lecture par réflexion casse
en silence si le champ est renommé.

**Décision** : un fichier nouveau, `SerializedFields`, avec deux méthodes statiques (`of` et
`serializesTransientFields`), plus l'extraction d'un `configKey(Field, NamingStrategy)` statique dans
`AbstractDeSerializerContext` (fichier du fork). Un test de parité avec l'écriture réelle remplace le
partage de code avec `SerializerContext.preCheck`, ce qui évite de modifier ce fichier d'origine.
Contrat : [contracts/serde-engine-api.md](contracts/serde-engine-api.md) § 9.

**Alternatives écartées** :
- *Méthodes d'instance sur `ObjectSerializer`* (`serializer.describedFields(type)`) : l'API serait
  plus naturelle, mais on ajouterait deux méthodes dans un fichier d'origine (constitution I).
- *Les mettre dans les contrats* : elles exposeraient le fonctionnement du moteur par défaut (FR-006).
- *Appliquer aussi les annotations de saut* : elles dépendent de la valeur du champ, et NTConfig a
  justement besoin de distinguer « champ décrit mais sauté » de « clé inconnue ».
