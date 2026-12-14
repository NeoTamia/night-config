# Research : moteurs de conversion Gson et Jackson

**Date** : 2026-12-14 · **Spec** : [spec.md](spec.md) · **Plan** : [plan.md](plan.md)

Chaque section donne la décision, la raison et les alternatives écartées. Les constats marqués
« vérifié » ont été faits le 2026-12-14 :

- sur la branche de la spec, alors basée sur `dev` au commit `22eb2e39` (point d'extension de la
  spec 001 livré : `ConfigSerializer`, `ConfigDeserializer`, `SerdeContext(ConfigSerializer,
  ConfigDeserializer)`) ;
- sur les métadonnées de Maven Central (`maven-metadata.xml`) ;
- sur les sources publiées (`-sources.jar` de Maven Central) de Gson 2.10.1, 2.11.0, 2.12.0, 2.13.2,
  2.14.0 et 2.15.0, de `tools.jackson.core:jackson-databind:3.3.0` et de
  `tools.jackson.core:jackson-core:3.3.0`.

Les numéros de ligne cités renvoient à ces sources.

---

## R1. Versions vérifiées

**Constats (vérifiés)** :

| Artefact | Fait | Source |
|---|---|---|
| `com.google.code.gson:gson` | 2.10.1 et 2.15.0 publiés (2.15.0 le 2026-10-24) ; 2.15.0 est la dernière version | `maven-metadata.xml`, `lastUpdated 20261024012745` |
| `tools.jackson.core:jackson-databind` | dernière version **3.3.0** (publiée le 2026-11-08) ; série 3.1.x, 3.2.x puis 3.3.0 | `maven-metadata.xml`, `lastUpdated 20261124221823` |
| Annotations de Jackson 3.3.0 | `com.fasterxml.jackson.core:jackson-annotations` **2.23** (paquet `com.fasterxml.jackson.annotation`) | `jackson-bom-3.3.0.pom` : `jackson.version.annotations = 2.23` ; `jackson-databind-3.3.0.pom` : « Annotations remain at Jackson 2.x group id » |
| Java requis par Jackson 3.x | 17 (`javac.src.version 17` de `jackson-base-3.3.0.pom`) : compatible avec le fork (Java 21) | |

Des versions `jackson-annotations` `3.0-rc1` à `3.0-rc5` existent sur Central, mais Jackson 3.3.0
dépend de la 2.23 : les classes annotées des utilisateurs gardent `com.fasterxml.jackson.annotation`.

**Décision** : Gson est compilé contre **2.10.1** (borne basse) et testé aussi contre **2.15.0**
(borne haute) ; Jackson est en **3.3.0**. Les trois versions vont dans `gradle/libs.versions.toml`
(R3, R15).

## R2. Modules, artefacts et publication

**Constats (vérifiés)** :
- `settings.gradle.kts` inclut `core`, `hocon`, `json`, `toml`, `yaml`, `test-shared`,
  `test-multiple`. Les modules publiés appliquent le plugin de convention `night-config-lib`
  (`buildSrc/src/main/kotlin/night-config-lib.gradle.kts`) et `me.champeau.mrjar` 0.1.1 avec
  `multiRelease { targetVersions(21) }`, qui fixe la cible Java 21. `test-shared` et `test-multiple`
  n'appliquent pas `night-config-lib` : ils ne sont pas publiés.
- La convention publie chaque module avec `groupId = re.neotamia.night-config`,
  `artifactId = <nom du projet>`, via `com.vanniktech.maven.publish.base` (Maven Central sur
  `-PmavenCentral=true`, sinon `repo.neotamia.re`). release-please n'a qu'un paquet (`"."`) et une
  version commune (`gradle.properties`) : tout module qui applique la convention est publié par le
  workflow de build sur un tag `v*`, sans autre configuration.
- La convention écrit `Automatic-Module-Name = re.neotamia.nightconfig.${project.name}` et
  `Bundle-SymbolicName` de même. Un nom de projet avec un tiret (`serde-gson`) donnerait
  `re.neotamia.nightconfig.serde-gson`, qui n'est pas un nom de module JPMS valide.
- Le rapport Jacoco agrégé de la racine liste ses modules en dur (`build.gradle.kts`, bloc
  `jacocoAggregation`). `test-everything` dépend des tâches `Test` de tous les sous-projets.

**Décision** :
- Deux modules publiés : **`serde-gson`** et **`serde-jackson`** (artefacts
  `re.neotamia.night-config:serde-gson` et `:serde-jackson`), paquets
  `re.neotamia.nightconfig.serde.gson` et `re.neotamia.nightconfig.serde.jackson`.
- Dans la convention, le nom de module et le `Bundle-SymbolicName` remplacent `-` par `.` :
  `re.neotamia.nightconfig.serde.gson`. Les modules existants n'ont pas de tiret : leur manifeste ne
  change pas (vérifié par une tâche).
- Chaque module applique `night-config-lib` et `me.champeau.mrjar` comme `json` ou `toml`, est ajouté
  à `settings.gradle.kts` et à `jacocoAggregation`. La publication et le changelog suivent sans
  autre changement.
- Un module de test non publié, **`test-serde`** (comme `test-shared`), porte les modèles et les
  suites abstraites communes aux deux moteurs (R17).

**Raison** : `serde-` dit que ce sont des moteurs de conversion, pas des formats. Un artefact
`gson` laisserait croire à un format JSON lu par Gson, ce que la spec exclut (hors périmètre).

**Alternatives écartées** : `gson` / `jackson` (ambigus, voir plus haut) ; un seul module
`serde-engines` (imposerait Jackson aux utilisateurs de Gson, contraire à FR-002) ; changer la règle
du nom de module seulement pour ces deux projets (une exception de plus dans la convention).

## R3. Dépendance Gson et tests aux deux bornes

**Constats** :
- FR-003 : Gson n'est ni embarqué ni imposé ; c'est l'environnement (Minecraft, serveur) qui le
  fournit. L'API publique du module expose `Gson` et `FieldNamingStrategy`.
- Renovate est actif (`.github/renovate.json5`, `config:best-practices`) : il proposerait de monter
  la borne basse, qui doit rester 2.10.1.

**Décision** :
- `serde-gson` déclare Gson en `compileOnly(libs.gson)` (2.10.1) : ni le POM ni les métadonnées
  Gradle publiées ne le citent. Un projet hors Minecraft ajoute Gson lui-même (README).
- Le source set de test utilise la borne basse (`testImplementation(libs.gson)`).
- Une suite de test JVM `gsonUpperBound` (API `testing.suites` de Gradle) reprend les sources de
  `src/test/java` avec `libs.gsonUpperBound` (2.15.0) et `project()`. Le jar du module, compilé
  contre 2.10.1, est donc exécuté contre 2.15.0 : c'est la compatibilité binaire qui compte pour un
  utilisateur. `check` dépend de `gsonUpperBound`, et la commande de test de la CI
  (`.github/workflows/test.yml`, `test-command`) l'ajoute à `test`. `finalizedBy` est écarté : il
  ignore `--tests`, si bien qu'un test filtré à la borne basse lancerait toute la suite à la borne
  haute (reproduit par la relecture).
- Renovate : une règle désactive les mises à jour de `com.google.code.gson:gson` ; les bornes ne
  bougent qu'avec Minecraft.
- **Relever la borne haute** (procédure du README, section de développement de `CONTRIBUTING.md`) :
  1. lire la version de Gson dans le manifeste de version Mojang de la nouvelle version de Minecraft
     (`libraries[].name = com.google.code.gson:gson:<v>`) ;
  2. changer `gsonUpperBound` dans `gradle/libs.versions.toml` ;
  3. `./gradlew :serde-gson:gsonUpperBound` ; corriger le module si un test échoue (ne jamais
     monter la borne basse pour cela) ;
  4. mettre à jour le tableau de versions du README et la plage de la spec.

**Alternatives écartées** :
- `implementation` ou `api` : rendrait Gson transitif, contraire à FR-003.
- `compileOnlyApi` : publié dans les métadonnées Gradle, ce que FR-003 ne veut pas.
- Une tâche `Test` « à la main » avec un classpath recomposé : plus de code de build et plus
  fragile que la suite JVM (le plugin `mrjar` configure déjà les tâches `Test`). Elle reste le repli
  si la suite entre en conflit avec `mrjar` (noté dans la tâche concernée).

## R4. Chemin de conversion Gson : arbre `JsonElement`

**Constats (vérifiés)** :
- `Gson` 2.10.1 et 2.15.0 offrent `toJsonTree(Object, Type)` et `fromJson(JsonElement, Type)`
  (`Gson.java`), qui passent par les classes internes `JsonTreeWriter` et `JsonTreeReader`.
- Une sous-classe de `JsonReader` qui lirait directement une `Config` ne fonctionne pas pour les
  dictionnaires : `MapTypeAdapterFactory` appelle `JsonReaderInternalAccess.INSTANCE.promoteNameToValue(in)`,
  qui ne traite à part que `JsonTreeReader` et, sinon, manipule les champs privés de `JsonReader`
  (`peeked`, `doPeek()`), qu'une sous-classe ne peut pas alimenter.
- Une sous-classe de `JsonWriter` devrait surcharger toutes les méthodes `value(...)`, dont la liste
  change d'une version à l'autre ; `JsonTreeWriter` est maintenu par Gson.

**Décision** : écriture = `gson.toJsonTree(source, type)` puis conversion de l'arbre en valeurs de
configuration ; lecture = conversion de la valeur de configuration en arbre puis
`gson.fromJson(tree, type)`. Le convertisseur (classe interne `JsonTreeConverter`) applique la règle
S1 de la spec 001 :

| `JsonElement` | Valeur de configuration |
|---|---|
| `JsonObject` | `Config` : `configSupplier.get()` à la racine, `parent.createSubConfig()` en dessous ; membres dans l'ordre de l'objet |
| `JsonArray` | `ArrayList` |
| `JsonPrimitive` chaîne / booléen | `String` / `Boolean` |
| `JsonPrimitive` nombre | le `Number` stocké (R5) ; `BigInteger` et `BigDecimal` en texte (`toString()`) |
| `JsonNull` | `null` (`Config.set` le transforme) |

`BigInteger` et `BigDecimal` deviennent du texte comme avec le moteur par défaut, dont le
sérialiseur standard les écrit par `toString()` (`ObjectSerializerBuilder.registerStandardSerializers`) ;
le prédicat par défaut des formats JSON, TOML et HOCON (`InMemoryFormat.DEFAULT_PREDICATE`) ne les
accepte d'ailleurs pas. Gson et Jackson relisent ce texte vers un champ `BigInteger` ou
`BigDecimal`. Chaque scalaire est contrôlé par `configFormat().supportsType(classe)` de la configuration cible ;
un type non accepté donne une `SerdeException` au chemin (R11). Dans l'autre sens : `Config` →
`JsonObject`, `List` → `JsonArray`, `String`, `Boolean`, `Number`, `NullObject.NULL_OBJECT` →
`JsonNull`, `Character` → chaîne, `Enum` → `name()`. Toute autre valeur (dates natives de TOML ou
YAML, `byte[]`, …) donne une `SerdeException` qui nomme le chemin et le type (écart E2 de
[tasks.md](tasks.md)).

Un dictionnaire à clés non textuelles (`Map<Integer, String>`) n'est pas une erreur : Gson
(`MapTypeAdapterFactory`, sans `enableComplexMapKeySerialization`) et Jackson (sérialiseurs de clés
standard) écrivent la clé par `String.valueOf` et la relisent. Le moteur par défaut, lui, lève une
`SerdeException`. Le cas limite de la spec admet cette conversion en texte ; c'est un écart connu,
documenté (E13 de [tasks.md](tasks.md)).

Un `Number` d'une classe autre que `Byte`, `Short`, `Integer`, `Long`, `Float`, `Double`,
`BigInteger` et `BigDecimal` (par exemple le nombre « paresseux » que Gson crée en lisant du texte)
est normalisé par `new BigDecimal(n.toString())`, sans nommer sa classe (R18).

**Raison** : seule voie publique et stable sur toute la plage ; l'ordre des membres de `JsonObject`
est l'ordre d'insertion (`LinkedTreeMap`).

## R5. Nombres avec Gson

**Constats (vérifiés)** :
- `TypeAdapters.INTEGER`, `SHORT` et `BYTE` écrivent `out.value(value.intValue())` (resp.
  `shortValue`, `byteValue`), c'est-à-dire `JsonWriter.value(long)` ; `JsonTreeWriter.value(long)`
  crée `new JsonPrimitive(long)`. Un champ `int` devient donc un `Long` dans l'arbre, alors que le
  moteur par défaut écrit un `Integer` (sérialiseur trivial). `FLOAT` passe un `Number` (`Float`) et
  `DOUBLE` un `double` : leur type est conservé. (2.10.1 : `TypeAdapters.java` l. 175-260 ; 2.15.0 :
  l. 192-283.)
- Une cible non typée (`Object`, `Map<String, Object>`) passe par `ObjectTypeAdapter` et la
  `ToNumberStrategy` (défaut `DOUBLE`) : un entier deviendrait un `Double`. La stratégie ne reçoit
  que le `JsonReader`.
- `JsonParser.parseReader(JsonReader)` appelle `TypeAdapters.JSON_ELEMENT.read`, qui, pour un
  `JsonTreeReader`, rend `nextJsonElement()`, c'est-à-dire **l'instance de `JsonElement` de l'arbre**
  (2.10.1 : `TypeAdapters.java` l. 763, `JsonTreeReader.java` l. 258 ; 2.15.0 :
  `JsonElementTypeAdapter.java` l. 79, `JsonTreeReader.java` l. 311). `JsonPrimitive.getAsNumber()`
  rend le `Number` stocké.
- `JsonTreeReader.nextInt()` tronque en silence un décimal (`getAsInt()` sur `3.5` rend `3`) ; le
  moteur par défaut refuse une conversion avec perte (`RiskyNumberDeserializer`).

**Décision** : l'instance Gson dérivée par le module (R10) reçoit :
1. une `ToNumberStrategy` « exacte » (`ExactNumberStrategy`), posée par `setObjectToNumberStrategy`
   et `setNumberToNumberStrategy` : `JsonParser.parseReader(in).getAsNumber()`, puis normalisation
   (un `Number` d'une autre classe que les huit classes standard → `Integer`, `Long`, `BigInteger`
   ou `Double` selon la valeur, sans référence à une classe interne de Gson, R18). Une cible non typée reçoit donc exactement le nombre de la configuration (FR-014) ;
2. une fabrique d'adaptateurs pour `byte`, `short`, `int`, `long` et leurs enveloppes
   (`IntegralNumbers`), qui ne s'applique que si l'adaptateur délégué
   (`gson.getDelegateAdapter`) est l'adaptateur intégré, reconnu par identité avec celui d'une
   instance `new Gson()` (les adaptateurs intégrés sont des singletons statiques). Un adaptateur
   enregistré par l'utilisateur pour ces types est laissé tel quel (FR-010).
   - écriture : la valeur Java d'origine (`Integer`, `Short`, `Byte`, `Long`) est passée à
     `out.value(Number)`, ce qui garde son type dans l'arbre ;
   - lecture : le nombre de l'arbre est converti sans perte, avec la règle de
     `RiskyNumberDeserializer` du moteur par défaut ; sinon erreur au chemin (FR-014). Un
     `JsonPrimitive` chaîne est laissé à l'adaptateur intégré (Gson accepte `"5"` pour un `int`,
     écart documenté).

**Alternatives écartées** : laisser `Long` (types différents de ceux du moteur par défaut, contraire
à la suite d'équivalence) ; `ToNumberPolicy.LONG_OR_DOUBLE` (un `Integer` relu en `Long`, un grand
entier en `Double`) ; `registerTypeAdapter(Object.class, …)` (refusé depuis Gson 2.11.0,
« Cannot override built-in adapter », et sans effet avant : `ObjectTypeAdapter` passe avant les
fabriques de l'utilisateur).

## R6. Valeurs nulles

**Constats (vérifiés)** :
- Gson omet les champs nuls sauf `serializeNulls()`. Le moteur par défaut écrit `null` par
  `destination.set(path, null)`.
- Avec un format qui n'accepte pas `null` (`TomlFormat.supportsType(null)` rend `false`), le moteur
  par défaut échoue : aucun sérialiseur standard ne convient, le fournisseur par défaut choisit
  `FieldsToConfigSerializer`, qui lève une `NullPointerException`, transformée en `SerdeException`
  (« Error during serialization of field »). La règle S3 de la spec 001 (« `Config.set` le
  transforme ») ne décrit pas ce cas.
- Jackson : l'inclusion des propriétés suit `JsonInclude` (réglage global et annotations).

**Décision** :
- Gson : `serializeNulls()` sur l'instance dérivée (FR-013). Jackson : inclusion globale forcée à
  `ALWAYS` (`changeDefaultPropertyInclusion`). Une annotation explicite `@JsonInclude` sur une classe
  ou une propriété reste respectée, et l'accès aux clés la signale comme « ignorée à l'écriture selon
  sa valeur » (écart E6).
- `null` vers un format qui ne l'accepte pas : `SerdeException` au chemin, comme le moteur par défaut
  (R4, contrôle `supportsType`) (écart E9).

## R7. Ordre des clés

**Constats (vérifiés)** :
- Moteur par défaut : `SerializerContext.serializeFields` parcourt la classe, puis ses superclasses
  (champs de la sous-classe d'abord), dans l'ordre de `getDeclaredFields()`.
- Gson : `ReflectiveTypeAdapterFactory.getBoundFields` fait le même parcours (sous-classe d'abord) et
  range les champs dans une `LinkedHashMap` : même ordre que le moteur par défaut.
- Jackson 3.3.0 :
  - `MapperFeature.SORT_PROPERTIES_ALPHABETICALLY(true)` : « enabled by default since 3.0 (in 2.x was
    disabled) » (`MapperFeature.java` l. 343-360) ;
  - `SORT_CREATOR_PROPERTIES_FIRST(true)` (l. 380) place les propriétés de créateur en tête
    (`POJOPropertiesCollector._sortProperties`, l. 1987-2079) ;
  - `AnnotatedFieldCollector._findFields` ajoute les champs de la **superclasse d'abord**
    (l. 61, « Let's add super-class' fields first, then ours »).

**Décision** :
- Gson : rien à faire ; un test d'héritage le prouve.
- Jackson : un `ValueSerializerModifier.orderProperties` (enregistré par un `SimpleModule` du module)
  remet les propriétés dans l'ordre du moteur par défaut (classe la plus dérivée d'abord, puis ordre
  de déclaration des champs ; propriétés sans champ à la fin, dans l'ordre de Jackson) ; il ne fait
  rien si la classe demande un ordre explicite (`@JsonPropertyOrder` avec des noms ou `alphabetic`,
  ou un `@JsonProperty(index)`), qui reste respecté (FR-016). Ce mécanisme neutralise le tri
  alphabétique quel que soit le réglage de l'instance.
- Les deux moteurs : l'accès aux clés rend les entrées dans l'ordre d'écriture (FR-023).

**Alternative écartée** : désactiver `SORT_PROPERTIES_ALPHABETICALLY` et
`SORT_CREATOR_PROPERTIES_FIRST` : n'inverse pas l'ordre superclasse / sous-classe.

## R8. Lecture dans un objet existant (FR-018)

**Constats (vérifiés)** :
- Gson n'a pas de fusion. Son adaptateur réflexif ne modifie que les champs présents dans l'entrée ;
  l'instance vient d'un `InstanceCreator` s'il en existe un pour le type exact.
- Jackson 3.3.0 : `ObjectMapper.readerForUpdating(Object)` (l. 2200), puis
  `ObjectReader.readValue(JsonNode)` (l. 1388). Les objets imbriqués sont remplacés, pas fusionnés,
  sans `@JsonMerge` : comme le moteur par défaut, qui crée un nouvel objet pour une section
  imbriquée.

**Décision** :
- Gson : à chaque appel, `derived.newBuilder().registerTypeAdapter(destination.getClass(), creator).create()`,
  puis `fromJson(tree, destination.getClass())`. `creator` rend `destination` à la première demande,
  puis une nouvelle instance par le constructeur sans argument (cas d'un objet imbriqué de la même
  classe), sinon `SerdeException`. Si le type de la destination est pris en charge par un adaptateur
  (valeur opaque), lire dans l'objet existant est impossible : `SerdeException`.
- Jackson : `readerForUpdating(destination).readValue(tree)`.
- Le coût de création d'une instance Gson par appel est accepté : NTConfig ne lit un fichier qu'au
  chargement et au rechargement.

**Alternative écartée (Gson)** : lire dans un nouvel objet puis copier les champs présents. Elle
exige un objet constructible et l'accès aux clés dès la User Story 1, et copie aussi les champs que
Gson aurait laissés.

## R9. Énumérations

**Constats (vérifiés)** :
- Gson : `EnumTypeAdapter.read` rend `null` pour un nom inconnu (2.10.1 `TypeAdapters.java`
  l. 911-912 ; 2.15.0 `EnumTypeAdapter.java` l. 119-122, « If none of the approaches find the
  constant, this returns null »). Le nom écrit vient de `@SerializedName` sur la constante.
- Jackson 3.3.0 : `EnumFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL(false)` : un nom inconnu lève une
  exception, avec son chemin.

**Décision** :
- Gson : une fabrique (`StrictEnums`) enveloppe l'adaptateur de tout type énuméré : elle lit
  l'élément (`JsonParser.parseReader`), le passe à l'adaptateur délégué, et lève une erreur si le
  résultat est `null` pour un élément non nul. Le message liste les noms acceptés (FR-015).
- Jackson : réglage par défaut conservé ; un test le vérifie.
- Accès aux clés : le nom écrit de chaque constante est obtenu en la convertissant avec le moteur
  (`gson.toJsonTree(constante)`, `mapper.valueToTree(constante)`) : il reflète exactement ce que le
  moteur écrit, `@SerializedName`, `@JsonProperty`, `@JsonValue` compris. Si une constante ne donne
  pas une chaîne, le type est une valeur opaque.

## R10. Instance dérivée et construction des objets

**Constats (vérifiés)** :
- `Gson.newBuilder()` (2.10.1 l. 353, 2.15.0 l. 287) rend un `GsonBuilder` qui reprend tous les
  réglages de l'instance (fabriques, `InstanceCreator`, stratégies de nommage et de nombres).
- Gson construit une classe sans constructeur sans argument par `Unsafe`, sans exécuter de
  constructeur ; `GsonBuilder.disableJdkUnsafe()` (2.10.1 l. 714) l'interdit. Les records sont pris en
  charge depuis 2.10 (`ReflectiveTypeAdapterFactory.RecordAdapter`).
- Jackson 3.3.0 : `ObjectMapper.rebuild()` (l. 368) rend un constructeur qui reprend les réglages.

**Décision** : chaque module dérive, une fois, sa propre instance du moteur fourni, sans modifier
l'instance de l'utilisateur. Changements, et seulement eux (FR-004) :

| Gson | Jackson | Raison |
|---|---|---|
| `serializeNulls()` | `changeDefaultPropertyInclusion(… ALWAYS)` | FR-013 (R6) |
| `setObjectToNumberStrategy`, `setNumberToNumberStrategy`, fabrique `IntegralNumbers` | `disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)`, module `ExactNumbers` (`Byte`) | FR-014 (R5, R15) |
| fabrique `StrictEnums` | (défaut déjà strict) | FR-015 (R9) |
| — | module d'ordre (`orderProperties`) | FR-016 (R7) |
| `disableJdkUnsafe()` | (déjà : pas de construction sans créateur) | FR-017 (écart E1) |
| `setFieldNamingStrategy(pont)`, sur demande | `propertyNamingStrategy(pont)`, sur demande | FR-042 (R14) |

## R11. Chemin des erreurs (FR-012)

**Constats** :
- `SerdeException` et `SerdeAssertException` (fichiers d'origine) ne portent qu'un message.
- Gson n'expose pas de chemin structuré : `JsonReader.getPath()` rend un texte (`$.a.b[0]`) qui
  n'échappe pas les clés contenant `.` ou `[`, et le lecteur d'arbre est créé dans `Gson.fromJson`.
  Envelopper tous les adaptateurs pour capturer ce chemin changerait le choix de l'adaptateur par
  `TypeAdapterRuntimeTypeWrapper`, qui teste `instanceof ReflectiveTypeAdapterFactory.Adapter`.
- Jackson 3.3.0 : `JacksonException.getPath()` rend une `List<Reference>` (`getPropertyName()`,
  `getIndex()`) (`jackson-core` `JacksonException.java` l. 35-98 et 391).

**Décision** :
- `SerdeException` reçoit un chemin optionnel : un constructeur public
  `SerdeException(String, Throwable, List<?>)` et `getConfigPath()`, qui rend une liste non
  modifiable de clés (`String`) et d'index (`Integer`), vide si le chemin est inconnu.
  `SerdeAssertException` reçoit un constructeur package-private `(String, List<?>)`, utilisé par la
  couche de métadonnées (même paquet). Les erreurs du moteur par défaut gardent un chemin vide.
  Contrat : [key-access-api.md § 6](contracts/key-access-api.md).
- Gson : en cas d'erreur, une passe de diagnostic (`GsonErrorLocator`, seulement sur le chemin
  d'erreur) redescend l'objet (écriture) ou l'arbre (lecture) champ par champ, élément par élément,
  avec les mêmes adaptateurs (`toJsonTree(valeur, typeDuChamp)` / `fromJson(sousArbre, typeDuChamp)`),
  jusqu'à l'élément le plus profond qui échoue encore. Son chemin est celui de l'erreur. Si la passe
  ne reproduit pas l'échec, le chemin est vide. La descente s'arrête sur une valeur opaque.
- Jackson : le chemin vient de `JacksonException.getPath()`.
- Erreur d'origine en cause (S2, D1) ; message en anglais qui contient le chemin et, pour un type,
  son nom.

**Alternatives écartées** : analyser le texte de `getPath()` (ambigu) ; une sous-classe
`SerdePathException` propre au fork (ne couvre pas `SerdeAssertException`, qui est `final`) ;
envelopper tous les adaptateurs Gson (voir constat).

## R12. Accès aux clés (US3)

**Décision** : API publique nouvelle dans `core`, détaillée dans
[contracts/key-access-api.md](contracts/key-access-api.md) :
`ConfigKeyDescriber.describe(Type)` rend un `TypeKeys` scellé : `Section` (entrées `KeyEntry` dans
l'ordre d'écriture), `EnumConstants` (nom écrit de chaque constante) ou `Value` (raison : scalaire,
collection, dictionnaire, adaptateur). `ConfigKeyDescriber.of(moteur)` et
`SerdeContext.keyDescriber()` rendent `Optional.empty()` pour un moteur sans accès (FR-025).

Implémentations :
- **Moteur par défaut** : `DefaultKeyDescriber`, fichier nouveau du paquet `core.serde`. Il reprend
  les règles de `AbstractDeSerializerContext.configKey` (`@SerdeConfig.key`, puis `@SerdeKey`, puis la
  stratégie de nommage), de `preCheck` (statiques, synthétiques, `transient` selon
  `applyTransientModifier`) et des `@SerdeSkip…` (toujours ou selon la valeur). « Section » veut
  dire : aucun fournisseur ni sérialiseur enregistré ne prend le type, et le fournisseur par défaut
  choisit `FieldsToConfigSerializer` pour le format `InMemoryFormat.defaultInstance()`. Les
  fournisseurs (`generalProviders`, `classBasedSerializers`, `defaultProvider`) sont **privés**
  dans `ObjectSerializer`, et `findValueSerializer(Object, SerializerContext)` prend une valeur, pas
  une classe. Décision : ajouter à `ObjectSerializer` une méthode package-private
  `@Nullable ValueSerializer<?, ?> findValueSerializerForClass(Class<?>, SerializerContext)` (même
  ordre de recherche, `null` si rien ne convient), sans toucher aux lignes existantes ; c'est le
  troisième fichier d'origine modifié (écart E7, plan « Complexity Tracking »). Côté lecture,
  `AbstractObjectDeserializer.findValueDeserializer` est `protected`, donc accessible depuis le même
  paquet avec une `Config` vide comme valeur témoin.
  Pas de cache : un `ObjectSerializer` reste modifiable (`setNamingStrategy`,
  `registerTypeAdapter`), donc chaque `describe` relit son état (K7).
- **Gson** (API publique seulement, R18) : candidats = champs non synthétiques de la classe puis de
  ses superclasses (ordre de `getBoundFields`) ; clé par `@SerializedName`, sinon
  `gson.fieldNamingStrategy().translateName(field)`. Les exclusions (modificateurs, `@Expose`,
  `@Since` / `@Until`, stratégies d'exclusion de l'utilisateur) ne sont pas recalculées mais
  **observées** avec la copie de Gson du moteur, par une sonde (`GsonFieldProbe`) :
  - écriture : une instance neuve (`fromJson(new JsonObject(), classe)`, donc constructeur sans
    argument, `InstanceCreator` de l'utilisateur ou constructeur canonique d'un record, appelé avec
    les valeurs par défaut des composants) est écrite par une copie de l'instance dérivée
    (`serializeNulls()` y est actif). Une fabrique ajoutée à cette copie remplace, quand elle le
    peut, l'adaptateur des champs par un adaptateur qui écrit `null`, pour ne pas descendre dans des
    valeurs imbriquées ; les champs qu'elle ne voit pas (`Object`, `JsonElement`, dont les fabriques
    intégrées passent avant celles de l'utilisateur, et `@JsonAdapter`, dont l'adaptateur de champ ne
    passe pas par les fabriques) sont écrits avec leur adaptateur réel et la valeur de l'instance
    neuve, ce qui ne change pas la présence de la clé. Les clés de l'objet obtenu sont exactement les
    clés écrites, dans l'ordre d'écriture ;
  - lecture : on observe les **sauts**, pas les lectures. L'adaptateur réflexif appelle
    `in.skipValue()` pour un nom qui ne correspond à aucun champ lisible (2.10.1
    `ReflectiveTypeAdapterFactory.java` l. 391 et 509 ; 2.15.0 l. 539). Pour chaque clé candidate,
    un appel `gson.fromJson(lecteur, classe)` (API publique) lit le texte `{"<clé>": null}` (écrit
    par un `JsonWriter`, qui échappe la clé) avec un lecteur `JsonReader` sur ce texte dont
    `skipValue()` note `getPath()` avant d'appeler la méthode d'origine. La clé est ignorée à la
    lecture si `$.<clé>` a été noté. Une exception levée ensuite (adaptateur qui refuse `null`,
    composant primitif d'un record : `readIntoArray` lève « null is not allowed as value for record
    component ») est ignorée : le saut, s'il a eu lieu, est déjà noté. Une clé par appel, parce
    qu'une telle exception arrête la lecture des clés suivantes. Ce lecteur est un vrai
    `JsonReader` sur du texte : aucune des limites d'une sous-classe qui lirait une `Config` (R4)
    ne s'applique. Cette lecture voit tous les champs, `Object`, `JsonElement` et `@JsonAdapter`
    compris, puisqu'elle n'intercepte aucun adaptateur.
  Une clé candidate absente du résultat d'écriture → `writeSkip = ALWAYS` ; sautée à la lecture →
  `readSkip = ALWAYS`. Limites documentées (README, écarts connus) : la sonde d'écriture a besoin
  d'une instance neuve, donc (a) une classe que Gson ne sait pas construire (ni constructeur sans
  argument, ni `InstanceCreator`, ni record) ne peut pas être décrite (c'est déjà une classe que le
  moteur ne sait pas lire, E1) ; (b) un constructeur qui refuse les valeurs par défaut fait échouer
  la sonde, par exemple un record dont le constructeur canonique appelle
  `Objects.requireNonNull` sur un composant, ou une classe dont le constructeur sans argument lève
  une exception. Dans les deux cas, `describe` lève une `SerdeException` qui nomme la classe et la
  limite, avec l'exception du constructeur en cause. Conséquence pour NTConfig : un tel type ne peut
  pas entrer dans un schéma généré avec le moteur Gson ; l'utilisateur enregistre un
  `InstanceCreator` qui rend une instance valide. Noms alternatifs par
  `@SerializedName.alternate`, et, à partir de Gson 2.13.1, par `FieldNamingStrategy.alternateNames`
  appelée par réflexion (méthode absente de 2.10.1, ajoutée en 2.13.1 : vérifié, absente de 2.12.0).
  « Section » : l'adaptateur délégué est de la même classe que celui qu'une instance `new Gson()`
  rend pour ce type et le type n'est ni un scalaire, ni une collection, ni un dictionnaire, ni une
  énumération ; sinon c'est un adaptateur de l'utilisateur, donc une valeur opaque (US3-2).
  `Gson.excluder()` est écarté : il rend `com.google.gson.internal.Excluder`, d'un paquet que le
  module Gson n'exporte pas (R18).
- **Jackson** : `mapper.serializationConfig().classIntrospectorInstance().introspectForSerialization(type, annotatedClass)`
  (et l'équivalent de désérialisation) ; `BeanDescription.findProperties()` : nom, alias
  (`findAliases()`), sens (`couldSerialize()`, `couldDeserialize()`), inclusion
  (`findInclusion()`) ; champ Java quand il existe. « Section » : le sérialiseur appelle
  `expectObjectFormat` sur un `JsonFormatVisitorWrapper` (`mapper.acceptJsonFormatVisitor`, API
  publique) ; `expectMapFormat` → dictionnaire ; autre chose → scalaire ou adaptateur.
  `@JsonUnwrapped` (`AnnotationIntrospector.findUnwrappingNameTransformer` non nul), any-getter
  (`findAnyGetter()`) et any-setter (`findAnySetterAccessor()`) → `SerdeException` (FR-024).
- Les trois descripteurs mettent leurs réponses en cache par `Type`.

**Raison** : un seul accès, une seule forme de réponse pour les trois moteurs (FR-022). Les réponses
sont tirées des mêmes règles que la conversion, et un test de conformité commun les confronte à ce
que chaque moteur écrit et lit (FR-023, SC-004).

**Alternatives écartées** : une méthode par question (clé, alias, sens…) au lieu d'une description
complète (plus d'appels, plus d'API) ; des classes finales avec accesseurs au lieu de records (plus
de code pour le même contrat ; ajouter un composant à un record plus tard sera une évolution
majeure, ce que le contrat assume).

## R13. Couche de métadonnées (US2)

**Constats (vérifiés)** :
- `AnnotationProcessor` (package-private) contient la résolution des annotations : commentaires
  (`resolveSerdeConfigComment`, `getSerdeComment`, lignes jointes par `\n`), valeurs par défaut
  (`createSerdePhaseEnumMapEnumMap`, `resolveConfigDefaultProvider`), assertions
  (`resolveAssertPredicate`, `resolveSerdeConfigAssertPredicate`). La colle autour (ordre des
  contrôles, conditions de valeur) est privée dans `SerializerContext`, `DeserializerContext`,
  `ObjectSerializer.findDefaultValueSupplier` et `AbstractObjectDeserializer.findDefaultValueSupplier`.
- Règles observées du moteur par défaut :
  - écriture, par champ : saut, puis valeur par défaut (phase `SERIALIZING`, valeur `null` →
    `IS_NULL`, valeur vide → `IS_EMPTY`), puis assertion sur la valeur effective, puis écriture,
    puis commentaire ;
  - lecture, par champ : valeur brute (absente → `IS_MISSING`, `NULL_OBJECT` → `IS_NULL`, vide →
    `IS_EMPTY`) ; si une valeur par défaut s'applique, elle est utilisée **sans convertir** la valeur
    brute ; puis assertion (phase `DESERIALIZING`) ; puis affectation ;
  - un `@SerdeConfig` qui porte des commentaires remplace les `@SerdeComment` isolés ; ses valeurs
    par défaut remplacent celles des `@SerdeDefault` isolés pour la même condition ;
  - lecture d'un **record** (`ConfigToPojoDeserializer.deserializeToRecord`) : seule la clé est
    résolue ; ni valeur par défaut, ni assertion (écart E3). L'écriture d'un record passe par
    `serializeFields` et applique tout ;
  - une assertion qui échoue dans une **section imbriquée** remonte enveloppée : la conversion du
    champ parent est dans un `try` / `catch (Exception)` qui lève une `SerdeException` (« Error
    during serialization of field … », et l'équivalent à la lecture) avec la
    `SerdeAssertException` en cause. Seule une assertion d'un champ de premier niveau sort comme
    `SerdeAssertException`.

**Décision** : `SerdeMetadata`, fichier nouveau de `core.serde`, public, qui s'appuie sur un
`ConfigKeyDescriber` pour trouver les sections, les champs et leurs clés, et appelle les méthodes
package-private d'`AnnotationProcessor` (aucune modification d'un fichier d'origine, le moteur par
défaut ne change pas : FR-041). Contrat : [contracts/metadata-layer-api.md](contracts/metadata-layer-api.md).
- Écriture : `planWrite(source)` résout valeurs par défaut et assertions **avant** la conversion (une
  assertion qui échoue ne laisse rien d'écrit par le moteur) ; le moteur, pendant sa propre
  conversion, remplace à sa place une valeur par défaut (`replacement(path)`), ce qui garde l'ordre
  des clés et évite de convertir une valeur que le moteur par défaut n'aurait pas convertie (un
  `null` vers TOML) ; puis `applyComments(config)`.
- Lecture : `planRead(source, type)` / `planReadInto(source, destination)` décident, sur les valeurs
  brutes, quelles valeurs par défaut s'appliquent ; le moteur ne convertit pas ces entrées
  (`omits(path)`) ; puis `complete(résultat)` affecte les valeurs par défaut (fournisseur résolu sur
  l'instance obtenue, comme le moteur par défaut) et vérifie les assertions.
- Records en lecture : rien n'est appliqué, comme le moteur par défaut (E3).
- Le parcours descend dans les sections imbriquées, les listes, tableaux et dictionnaires de
  sections.
- La couche lève la `SerdeAssertException` directement, avec son chemin, à toute profondeur.
  L'équivalence se juge donc sur la chaîne des causes : la première `SerdeAssertException` de la
  chaîne a le même message dans les deux cas (contrat metadata-layer M3, M7).
- L'équivalence avec le moteur par défaut est prouvée dans `core` par un moteur de test naïf (qui
  ignore toute annotation) combiné à la couche, comparé au moteur par défaut sur le modèle de
  métadonnées (SC-005), puis avec Gson et Jackson.

**Alternatives écartées** : refondre `SerializerContext` et `DeserializerContext` pour qu'ils
appellent la nouvelle couche (modifie des fichiers d'origine, risque de changer le moteur par
défaut) ; une passe après conversion qui remplace les valeurs par défaut (change l'ordre des clés si
l'entrée a dû être omise, et convertit des valeurs que le moteur par défaut ne convertit pas).

## R14. Ponts de nommage (FR-042)

**Constats (vérifiés)** :
- Gson : `ReflectiveTypeAdapterFactory.getFieldNames` utilise `@SerializedName` s'il est présent,
  sinon `fieldNamingPolicy.translateName(f)` : le renommage explicite l'emporte (2.10.1 l. 85-99 ;
  2.15.0 l. 89-105). `FieldNamingPolicy.LOWER_CASE_WITH_DASHES` insère un séparateur avant chaque
  majuscule : `maxHP` → `max-h-p` ; `NamingStrategy.KEBAB_CASE` du fork donne `max-hp`.
- Jackson 3.3.0 : `PropertyNamingStrategy` (classe) expose `nameForField`, `nameForGetterMethod`,
  `nameForSetterMethod`, `nameForConstructorParameter` (l. 58-117) ; une stratégie ne s'applique
  qu'aux noms implicites : `@JsonProperty("x")` l'emporte.
- Moteur par défaut, sur `dev` au 2026-12-14 : `AnnotationProcessor.resolveSerdeConfigKey` rend le
  nom Java brut quand un `@SerdeConfig` n'a pas de `key` : la stratégie de nommage n'est **pas**
  appliquée à ce champ (écart E4). Décision de l'utilisateur : ce défaut est corrigé dans le moteur
  par défaut par une PR à part (branche `fix/serde-config-key-naming`), fusionnée avant
  l'implémentation de cette spec ; après elle, un `@SerdeConfig` à `key` vide suit la stratégie.

**Décision** :
- `GsonNamingBridge.of(NamingStrategy)` rend un `FieldNamingStrategy` ;
  `JacksonNamingBridge.of(NamingStrategy)` rend une `PropertyNamingStrategy`. Ils sont publics, pour
  un intégrateur qui construit son instance lui-même, et utilisés par
  `GsonSerdeEngine.Builder.namingStrategy` / `JacksonSerdeEngine.Builder.namingStrategy`.
- Les deux appliquent la stratégie au nom Java de tout champ sans renommage explicite du moteur,
  sans cas particulier pour `@SerdeConfig` : c'est la règle du moteur par défaut une fois corrigé
  (E4).

## R15. Jackson : autres réglages vérifiés

**Constats (vérifiés, Jackson 3.3.0)** :
- `DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES(false)` : les clés inconnues sont ignorées,
  comme le moteur par défaut et Gson.
- `DeserializationFeature.ACCEPT_FLOAT_AS_INT(true)` : `3.5` vers un `int` est tronqué.
- `FAIL_ON_NULL_FOR_PRIMITIVES(true)`.
- `java.time` est intégré à `jackson-databind` 3.x (`ext/javatime`), et
  `DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS(false)` : les dates sont écrites en ISO-8601, comme le
  `toString()` du moteur par défaut. Les désérialiseurs `java.time` acceptent
  `VALUE_EMBEDDED_OBJECT` (`LocalDateDeserializer` l. 103 et 132), et
  `JsonNodeFactory.pojoNode(Object)` existe.
- `JsonNodeFactory.numberNode(int)` → `IntNode`, `numberNode(long)` → `LongNode` : les types des
  nombres sont conservés dans l'arbre, dans les deux sens, **sauf** `Byte`. `valueToTree` écrit
  directement dans un générateur qui construit l'arbre (`TreeBuildingGenerator`), sans relire de
  tampon. `NumberSerializers` associe `Short` à `ShortSerializer`, qui donne un `ShortNode`
  (`numberValue()` rend un `Short`) : rien à faire. Il associe `Byte` à `IntLikeSerializer`, qui
  donne un `IntNode` : le `Byte` du moteur par défaut deviendrait un `Integer`. (Constat de la
  relecture.)
- `writePOJO` ne convient pas pour corriger `Byte` : dans `TreeBuildingGenerator` (l. 457-478), il
  rappelle `_objectWriteContext.writeValue(this, value)` pour tout ce qui n'est ni `byte[]` ni
  `RawValue`, donc le sérialiseur qui l'a appelé : récursion sans fin (`StackOverflowError`).
  `writeTree(JsonNode)` (l. 481-492) insère le nœud tel quel.
- Visibilité par défaut : champs publics et accesseurs ; un champ privé sans accesseur n'est pas une
  propriété.
- Une instance Jackson 2.x (`com.fasterxml.jackson.databind.ObjectMapper`) n'est pas un
  `tools.jackson.databind.ObjectMapper` : elle ne compile pas avec le module.

**Décision** :
- Arbre `JsonNode` (`mapper.valueToTree`, `mapper.readerFor(type).readValue(JsonNode)`), convertisseur
  `JsonNodeConverter` : `ObjectNode` → `Config`, `ArrayNode` → `List`, `TextNode`, `BooleanNode`,
  `NumericNode.numberValue()`, `NullNode` → `null`, `POJONode` → sa valeur si le format l'accepte.
  Dans l'autre sens, une valeur que JSON ne représente pas (date native) devient un `POJONode` : un
  désérialiseur `java.time` la reçoit telle quelle, une cible non typée la garde (aucune conversion
  en texte).
- Un petit module (`ExactNumbers`) enregistre pour `byte` et `Byte` seulement un sérialiseur qui
  appelle `gen.writeTree(new POJONode(valeur))` : la configuration reçoit un `Byte`, comme avec le
  moteur par défaut et le module Gson (R5). `Short` garde son type sans aide (`ShortNode`). À la
  lecture, un `Byte` de la configuration devient un nœud numérique (`numberNode(int)`), que Jackson
  lit vers un champ `byte`.
- `ACCEPT_FLOAT_AS_INT` désactivé (FR-014) : un décimal vers un entier est refusé, même `3.0`, que le
  moteur par défaut accepte (écart E10, documenté).
- La visibilité n'est pas modifiée (FR-004) : les modèles de la suite d'équivalence ont des champs
  publics ou sont des records (écart E5).

## R16. Impact sur l'API de `core` (japicmp)

**Constats (vérifiés)** : `./gradlew japicmp` compare `core`, `hocon`, `json`, `toml`, `yaml` à la
dernière release publiée et exclut les changements compatibles (`compatibilityChangeExcludes`).

**Décision** :
- `core` ne reçoit que des ajouts : types nouveaux (`ConfigKeyDescriber`, `TypeKeys` et ses records,
  `KeyEntry`, `SerdeMetadata`, `WritePlan`, `ReadPlan`), méthode `SerdeContext.keyDescriber()`,
  constructeur et méthode `getConfigPath()` de `SerdeException`, constructeur package-private de
  `SerdeAssertException`. Aucun n'est incompatible : japicmp doit rester vert sans nouvelle exclusion.
- `serde-gson` et `serde-jackson` n'entrent pas dans japicmp avant leur première release
  (`latest.release` n'existerait pas). Les ajouter à la liste après cette release est un suivi
  (plan, « Points ouverts »).

## R17. Outillage de test commun : `test-serde`

**Décision** : module Gradle `test-serde` (non publié, comme `test-shared`), qui dépend de `core`,
`json`, `toml`, `yaml`, `hocon` et de l'API JUnit. Il contient :
- les modèles de la suite d'équivalence, à champs publics ou en records (scalaires `boolean`, `int`,
  `long`, `float`, `double`, `String`, énumération, sections imbriquées, héritage, record, `List` de
  scalaires et de sections, `Map<String, …>`, `Map<String, Object>` non typé) et le modèle de
  métadonnées de US2 ;
- `Formats` : les formats du fork (`JsonFormat.fancyInstance()`, `TomlFormat.instance()`,
  `YamlFormat.defaultInstance()`, `HoconFormat.instance()`) et leurs configurations ;
- `ConfigAssertions` : comparaison profonde de deux configurations (clés dans l'ordre, valeurs,
  classes des valeurs) et contrôle qu'aucune valeur n'est d'une classe de `com.google.gson` ou de
  `tools.jackson` (S1) ;
- des suites abstraites JUnit, étendues par chaque module : équivalence (US1, FR-031), conformité de
  l'accès aux clés (US3, FR-023), équivalence des métadonnées (US2, SC-005).

Hors équivalence, et documentés comme écarts : `char` (le moteur par défaut écrit un `Character`,
Gson et Jackson une chaîne), dates et heures, clés absentes sans valeur par défaut. `BigInteger` et
`BigDecimal` sont dans la suite : les moteurs les écrivent en texte, comme le moteur par défaut (R4).

## R18. Gson chargé comme module nommé (JPMS)

**Constats (vérifiés)** : le `module-info.java` de Gson 2.10.1 et 2.15.0 n'exporte que
`com.google.gson`, `com.google.gson.annotations`, `com.google.gson.reflect` et
`com.google.gson.stream`. NeoForge et Forge chargent Gson comme module nommé : une référence
symbolique à une classe de `com.google.gson.internal` depuis un autre module (appel de
`Gson.excluder()`, qui rend `com.google.gson.internal.Excluder`, `instanceof LazilyParsedNumber`,
`ReflectiveTypeAdapterFactory.Adapter`…) lève `IllegalAccessError` à l'exécution, même si la
compilation passe sur le classpath.

**Décision** : aucune référence symbolique à `com.google.gson.internal.*` dans `serde-gson` (code
principal et tests), contrôlée par un `grep` dans la vérification finale du module US1 (tâches).
Les décisions R5, R9 et R12 n'utilisent que l'API exportée : identité d'adaptateurs, comparaison
d'objets `Class` obtenus par `getClass()`, `Number`, sonde par l'instance dérivée.
