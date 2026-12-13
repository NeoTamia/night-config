# Modèle de données : moteurs de conversion Gson et Jackson

**Spec** : [spec.md](spec.md) · **Contrats** : [contracts/](contracts/)

Cette feature ne stocke aucune donnée. Les entités sont des types d'API, une instance de moteur
dérivée et des modules Gradle. Les contraintes canoniques des champs sont ici ; les tâches les citent
sous la forme `Entité.champ`.

## 1. Moteur de conversion : `GsonSerdeEngine`, `JacksonSerdeEngine`

| Champ | Type | Contrainte |
|---|---|---|
| `GsonSerdeEngine.gson` | `Gson` | instance dérivée (§ 2), jamais celle de l'utilisateur ; non null |
| `GsonSerdeEngine.metadata` | `SerdeMetadata` | `SerdeMetadata.of(this)` ; non null |
| `GsonSerdeEngine.keys` | cache `Type` → `TypeKeys` | concurrent ; rempli à la demande (K7) ; l'instance dérivée est immuable, donc le cache ne vieillit pas |
| `JacksonSerdeEngine.mapper` | `ObjectMapper` (Jackson 3) | instance dérivée (§ 2) ; non null |
| `JacksonSerdeEngine.metadata` | `SerdeMetadata` | `SerdeMetadata.of(this)` |
| `JacksonSerdeEngine.keys` | cache `Type` → `TypeKeys` | concurrent |

- Implémente `ConfigSerializer`, `ConfigDeserializer` et `ConfigKeyDescriber`.
- Immuable et sûr en accès concurrent après `build()`.
- `serdeContext()` rend un `SerdeContext` neuf qui l'utilise dans les deux sens.

## 2. Instance du moteur dérivée

| Champ | Gson | Jackson | Contrainte |
|---|---|---|---|
| `Instance.nulls` | `serializeNulls()` | inclusion globale `ALWAYS` | FR-013 ; une annotation explicite `@JsonInclude` reste |
| `Instance.numbers` | `ExactNumberStrategy` (objet et `Number`) + fabrique `IntegralNumbers` | `ACCEPT_FLOAT_AS_INT` désactivé + module `ExactNumbers` (`Byte` écrit par `writeTree(new POJONode(…))` ; `Short` déjà conservé) | FR-014 |
| `Instance.enums` | fabrique `StrictEnums` | défaut (strict) | FR-015 |
| `Instance.order` | aucun changement (déjà l'ordre du moteur par défaut) | module `DeclarationOrder` (`orderProperties`) | FR-016 ; ordre explicite respecté |
| `Instance.construction` | `disableJdkUnsafe()` | défaut | FR-017 (écart E1, décidé) : sans constructeur sans argument utilisable, un `InstanceCreator` est nécessaire avec Gson |
| `Instance.naming` | `GsonNamingBridge.of(s)` si demandé | `JacksonNamingBridge.of(s)` si demandé | FR-042 ; renommage explicite prioritaire |
| `Instance.rest` | repris de l'instance fournie | repris | FR-004 : aucun autre changement |

Règle : la dérivation a lieu une fois, dans `build()` ; l'instance fournie n'est jamais modifiée.

## 3. Description des clés d'un type : `TypeKeys`

| Variante | Champs | Contrainte |
|---|---|---|
| `TypeKeys.Section` | `type`, `entries : List<KeyEntry>` | liste non modifiable, ordre d'écriture (K1), peut être vide |
| `TypeKeys.EnumConstants` | `type`, `writtenNames : Map<Enum<?>, String>` | une entrée par constante, ordre des ordinaux ; nom = ce que le moteur écrit |
| `TypeKeys.Value` | `type`, `reason : SCALAR / COLLECTION / MAP / ADAPTER` | `ADAPTER` pour un type pris par un adaptateur, un sérialiseur ou un module de l'instance |

« Non disponible » n'est pas une variante : c'est `Optional.empty()` de `ConfigKeyDescriber.of` et
`SerdeContext.keyDescriber()` (FR-025).

## 4. Entrée d'une section : `KeyEntry`

| Champ | Type | Contrainte |
|---|---|---|
| `KeyEntry.javaName` | `String` | nom du champ, de la propriété ou du composant |
| `KeyEntry.kind` | `FIELD / PROPERTY / RECORD_COMPONENT` | `PROPERTY` seulement pour Jackson |
| `KeyEntry.key` | `String` | clé écrite ; non vide |
| `KeyEntry.alternateKeys` | `List<String>` | noms acceptés à la lecture en plus de `key` ; sans doublon ni `key` |
| `KeyEntry.valueType` | `Type` | type déclaré, paramètres génériques compris |
| `KeyEntry.writeSkip` | `NEVER / CONDITIONAL / ALWAYS` | `CONDITIONAL` = selon la valeur ; la clé reste déclarée |
| `KeyEntry.readSkip` | `NEVER / CONDITIONAL / ALWAYS` | idem à la lecture |
| `KeyEntry.field` | `Field` ou `null` | `null` seulement pour une propriété Jackson sans champ |

## 5. Couche de métadonnées : `SerdeMetadata`, `WritePlan`, `ReadPlan`

| Champ | Type | Contrainte |
|---|---|---|
| `SerdeMetadata.describer` | `ConfigKeyDescriber` | non null ; seule source des sections, champs et clés |
| `WritePlan.replacements` | chemin → valeur Java (peut être `null`) | une entrée par champ dont une valeur par défaut `SERIALIZING` s'applique (M2) |
| `WritePlan.comments` | chemin → texte | une entrée par champ commenté qui sera écrit (M1) |
| `ReadPlan.omitted` | chemin → annotation `@SerdeDefault` applicable | une entrée par champ dont une valeur par défaut `DESERIALIZING` s'applique ; jamais sous un record (M5) |
| `ReadPlan.asserted` | chemins des champs à contrôler | phase `DESERIALIZING` ou `BOTH` (M3) |

Cycle de vie : un plan est créé pour une conversion, utilisé par le moteur pendant cette conversion,
puis abandonné. Il n'est pas partagé entre fils.

## 6. Chemin d'erreur

| Champ | Type | Contrainte |
|---|---|---|
| `SerdeException.configPath` | `List<Object>` | non modifiable ; éléments `String` (clé) ou `Integer` (index) ; vide si inconnu (P1, P2) |

## 7. Pont de nommage

| Champ | Type | Contrainte |
|---|---|---|
| `GsonNamingBridge.strategy` | `NamingStrategy` | appliquée au nom Java de tout champ, `@SerdeConfig` compris (E4) ; `@SerializedName` prioritaire |
| `JacksonNamingBridge.strategy` | `NamingStrategy` | appliquée au nom implicite de la propriété ; `@JsonProperty` avec un nom prioritaire |

## 8. Modules Gradle

| Module | Publié | Dépendances | Contrainte |
|---|---|---|---|
| `serde-gson` | oui | `api(:core)`, `compileOnly(gson 2.10.1)` | Gson absent du POM et des métadonnées Gradle (FR-003) ; suites `test` (2.10.1) et `gsonUpperBound` (2.15.0), `check` dépend des deux ; aucune référence à `com.google.gson.internal` (R18) |
| `serde-jackson` | oui | `api(:core)`, `api(jackson-databind 3.3.0)` | — |
| `test-serde` | non | `api` de `core`, `json`, `toml`, `yaml`, `hocon`, API JUnit | modèles et suites abstraites (R17) |
