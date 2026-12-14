# Contrat : modules `serde-gson` et `serde-jackson`

**Modules** : `serde-gson` (paquet `re.neotamia.nightconfig.serde.gson`), `serde-jackson` (paquet
`re.neotamia.nightconfig.serde.jackson`)
**Exigences** : FR-001 à FR-005, FR-010 à FR-019, FR-024, FR-030, FR-042 · **Décisions** :
[research.md](../research.md) R2 à R11, R14, R15

Ce document fait foi pour les signatures publiques (mêmes réserves que
[key-access-api.md](key-access-api.md)). Les règles S1 à S3 et D1 à D3 de
[serde-engine-api.md](../../001-serde-seam-upstream-sync/contracts/serde-engine-api.md) s'appliquent.

---

## 1. Artefacts et dépendances

| Module | Artefact | Dépendance du moteur | Nom de module (manifeste) |
|---|---|---|---|
| `serde-gson` | `re.neotamia.night-config:serde-gson` | `compileOnly` Gson **2.10.1** ; testé contre 2.10.1 et **2.15.0** ; jamais publiée comme dépendance | `re.neotamia.nightconfig.serde.gson` |
| `serde-jackson` | `re.neotamia.night-config:serde-jackson` | `api` `tools.jackson.core:jackson-databind` **3.3.0** (annotations `com.fasterxml.jackson.core:jackson-annotations` 2.23, transitives) | `re.neotamia.nightconfig.serde.jackson` |

Les deux dépendent de `core` en `api`. Aucun autre module ne dépend d'eux (FR-002, SC-002).

## 2. `serde-gson`

```java
package re.neotamia.nightconfig.serde.gson;

/** A conversion engine backed by a Gson instance configured by the developer. */
public final class GsonSerdeEngine implements ConfigSerializer, ConfigDeserializer, ConfigKeyDescriber {

    /** An engine for this Gson instance, without naming bridge. */
    public static @NotNull GsonSerdeEngine of(@NotNull Gson gson);

    public static @NotNull Builder builder(@NotNull Gson gson);

    /** A new SerdeContext that reads and writes with this engine (new SerdeContext(this, this)). */
    public @NotNull SerdeContext serdeContext();

    // ConfigSerializer: serialize(Object, Supplier<? extends Config>), serializeFields(Object, Config)
    // ConfigDeserializer: deserialize(Object, Type), deserializeFields(UnmodifiableConfig, Object),
    //                     deserializeToRecord(UnmodifiableConfig, Class) (overridden: metadata, path)
    // ConfigKeyDescriber: describe(Type)

    public static final class Builder {
        /** Applies a naming strategy of the fork to the Gson instance (FR-042). */
        public @NotNull Builder namingStrategy(@NotNull NamingStrategy strategy);
        public @NotNull GsonSerdeEngine build();
    }
}

/** Bridges a NamingStrategy of the fork to Gson. */
public final class GsonNamingBridge {
    public static @NotNull FieldNamingStrategy of(@NotNull NamingStrategy strategy);
}
```

Règles :
- G1. **Instance dérivée** : l'instance fournie n'est jamais modifiée. Le moteur en dérive une par
  `gson.newBuilder()` avec exactement les changements de research R10 (nuls, nombres, énumérations
  strictes, `disableJdkUnsafe()`, pont de nommage sur demande). Les options de sortie (indentation,
  échappement HTML) restent sans effet : le texte est écrit par le format du fork.
- G2. **Conversion** : par l'arbre `JsonElement` (R4). Une configuration écrite ne contient que des
  `Config` du fournisseur reçu, des `ArrayList` et des scalaires acceptés par le format (S1) ;
  sinon `SerdeException` au chemin.
- G3. **Nombres** : un entier reste du type Java écrit (`Integer`, `Long`, `Short`, `Byte`), un
  décimal reste `Float` ou `Double` ; `BigInteger` et `BigDecimal` sont écrits en texte, comme le
  moteur par défaut (R4) ; une cible non typée reçoit exactement le nombre de la configuration ; une
  conversion avec perte vers un entier est refusée (R5).
- G4. **Objet existant** : `deserializeFields` remplit `destination` ; seuls les champs dont la clé
  est présente changent (R8). Type de destination pris par un adaptateur → `SerdeException`.
- G5. **Records** : `deserialize(config, RecordClass)` et `deserializeToRecord` construisent le record
  par Gson (canonique), composants absents à leur valeur par défaut Java, comme Gson.
- G6. **Erreurs** : toute exception levée pendant la conversion (sauf une `SerdeException`, qui
  remonte telle quelle) devient une `SerdeException` dont la cause est l'exception d'origine et dont
  `getConfigPath()` est le chemin trouvé par la passe de diagnostic (R11). Cas couverts : type non
  constructible (interface, classe abstraite, classe sans constructeur sans argument ni
  `InstanceCreator`), valeur d'un mauvais type, constante inconnue (message : noms acceptés), valeur
  de configuration sans représentation JSON (date native…). Un dictionnaire à clés non textuelles
  n'est pas une erreur : ses clés sont écrites en texte (`String.valueOf`) et relues (écart E13).
- G7. **Métadonnées** : `serialize`, `serializeFields`, `deserialize`, `deserializeFields` et
  `deserializeToRecord` suivent le protocole de [metadata-layer-api.md § 4](metadata-layer-api.md),
  avec `SerdeMetadata.of(this)`.
- G8. **Accès aux clés** : `describe` suit research R12 (sonde : écriture d'une instance neuve,
  sauts observés à la lecture) ; il lève les erreurs de § 4 (FR-019) et une `SerdeException` pour
  une classe que la sonde ne peut pas instancier (limites de R12).
- G9. **Pont de nommage** : `translateName(field)` rend `strategy.transformName(field.getName())`,
  pour tout champ, `@SerdeConfig` compris (écart E4, règle corrigée du moteur par défaut) ;
  `@SerializedName` l'emporte (règle de Gson).
- G10. **JPMS** : aucune référence symbolique à `com.google.gson.internal.*` (paquet non exporté par
  le module Gson ; research R18), dans le code principal comme dans les tests.

## 3. `serde-jackson`

```java
package re.neotamia.nightconfig.serde.jackson;

/** A conversion engine backed by a Jackson 3 ObjectMapper configured by the developer. */
public final class JacksonSerdeEngine implements ConfigSerializer, ConfigDeserializer, ConfigKeyDescriber {
    public static @NotNull JacksonSerdeEngine of(@NotNull ObjectMapper mapper);
    public static @NotNull Builder builder(@NotNull ObjectMapper mapper);
    public @NotNull SerdeContext serdeContext();

    public static final class Builder {
        public @NotNull Builder namingStrategy(@NotNull NamingStrategy strategy);
        public @NotNull JacksonSerdeEngine build();
    }
}

/** Bridges a NamingStrategy of the fork to Jackson. */
public final class JacksonNamingBridge {
    public static @NotNull PropertyNamingStrategy of(@NotNull NamingStrategy strategy);
}
```

`ObjectMapper` et `PropertyNamingStrategy` sont ceux de `tools.jackson.databind` (Jackson 3.x).

Règles :
- J1. **Instance dérivée** : `mapper.rebuild()` avec exactement les changements de research R10
  (inclusion `ALWAYS`, `ACCEPT_FLOAT_AS_INT` désactivé, module d'ordre, pont de nommage sur demande).
- J2. **Conversion** : par l'arbre `JsonNode` (R15) ; même règle S1 que G2 et mêmes nombres que G3
  (`BigInteger` et `BigDecimal` en texte ; `Byte` gardé par le module `ExactNumbers`, `Short` déjà
  gardé par Jackson),
  sauf le décimal vers un entier (écart E10). Une valeur de
  configuration que JSON ne représente pas devient un `POJONode` à la lecture.
- J3. **Ordre** : ordre du moteur par défaut (classe la plus dérivée d'abord, puis déclaration),
  sauf `@JsonPropertyOrder` ou `@JsonProperty(index)` (R7).
- J4. **Objet existant** : `readerForUpdating(destination)` (R8).
- J5. **Erreurs** : comme G6 ; le chemin vient de `JacksonException.getPath()`. `@JsonUnwrapped`,
  any-getter et any-setter → `SerdeException` à la conversion comme à l'accès aux clés (FR-024).
- J6. **Métadonnées**, **accès aux clés**, **pont de nommage** : comme G7 à G9, avec
  `nameForField`, `nameForGetterMethod`, `nameForSetterMethod` et `nameForConstructorParameter`, qui
  appliquent la stratégie au nom implicite, sans cas particulier ; `@JsonProperty` avec un nom
  l'emporte (règle de Jackson).
- J7. **Visibilité** : non modifiée ; un champ privé sans accesseur n'est pas une propriété (écart
  E5, documenté).

## 4. Annotations du moteur par défaut sur une classe convertie par Gson ou Jackson (FR-019)

`describe` (donc aussi toute conversion, par la couche de métadonnées) lève une `SerdeException` si
un champ d'une section porte une annotation qui change une clé ou la présence d'un champ. Le message
nomme la classe, le champ, l'annotation et l'équivalent :

| Annotation du moteur par défaut | Gson | Jackson |
|---|---|---|
| `@SerdeKey("k")`, `@SerdeConfig(key = "k")` | `@SerializedName("k")` | `@JsonProperty("k")` |
| `@SerdeSkip` (`ALWAYS`), `@SerdeConfig(skip = …ALWAYS)` | `transient`, ou `@Expose` avec `excludeFieldsWithoutExposeAnnotation()` | `@JsonIgnore` |
| `@SerdeSkipSerializingIf(ALWAYS)` | `@Expose(serialize = false)` | `@JsonProperty(access = WRITE_ONLY)` |
| `@SerdeSkipDeserializingIf(ALWAYS)` | `@Expose(deserialize = false)` | `@JsonProperty(access = READ_ONLY)` |
| `@SerdeSkip…` selon la valeur (`IS_NULL`, `IS_EMPTY`, `IS_MISSING`, `CUSTOM`) | aucun équivalent | `@JsonInclude(NON_NULL / NON_EMPTY)` à l'écriture ; aucun à la lecture |

Un `@SerdeConfig` qui ne renseigne que `comments`, `defaults` ou `asserts` n'est pas concerné : la
couche de métadonnées l'applique.

## 5. Vérification

- Équivalence (FR-031, SC-001) : suite commune de `test-serde`, pour chaque format, étendue par
  `GsonEquivalenceTest` (aux deux bornes de Gson) et `JacksonEquivalenceTest`.
- Comportements G1 à G10, J1 à J7 et § 4 : tests de chaque module, cités par les tâches.
- Dépendances (FR-002, FR-003, SC-002) : graphe de dépendances de `core` et des formats inchangé ;
  POM et métadonnées Gradle de `serde-gson` sans Gson ; `runtimeClasspath` de `serde-jackson` avec
  `jackson-databind`.
