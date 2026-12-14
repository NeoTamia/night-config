# Contrat : accès aux clés et chemin des erreurs

**Module** : `core` · **Paquet** : `re.neotamia.nightconfig.core.serde`
**Consommateurs** : [metadata-layer-api.md](metadata-layer-api.md) (couche de métadonnées), modules
`serde-gson` et `serde-jackson`, NTConfig (`003-serialization-engines` : schéma, clés inconnues, clé
de version, migrations)
**Exigences** : FR-012, FR-020 à FR-025 · **Décisions** : [research.md](../research.md) R11, R12, R16

Ce document fait foi pour les signatures publiques. Les noms de paramètres et la Javadoc peuvent être
précisés à l'implémentation ; les types, les noms de méthodes et les comportements décrits ne peuvent
pas l'être sans revenir sur ce contrat. Tous les types sont dans des fichiers nouveaux, propres au
fork, sauf § 6. Les annotations `@NotNull` / `@Nullable` sont celles de `org.jetbrains.annotations`.

---

## 1. `ConfigKeyDescriber`

```java
package re.neotamia.nightconfig.core.serde;

/**
 * Describes, for a Java type, the keys that an engine writes and reads.
 * Implemented by the engines that offer it (Gson and Jackson modules); the default engine is
 * described by ConfigKeyDescriber.of(...).
 */
public interface ConfigKeyDescriber {

    /**
     * @param type the type to describe, generic parameters included
     * @return how the engine writes values of this type
     * @throws SerdeException if the engine cannot describe the type key by key
     *         (K5: unwrapped or dynamic properties, annotations of the default engine that change
     *         a key on a class converted by another engine)
     */
    @NotNull TypeKeys describe(@NotNull Type type);

    /**
     * The describer of an engine object (a ConfigSerializer or a ConfigDeserializer).
     *
     * @return the engine itself if it implements ConfigKeyDescriber; a describer of the default
     *         engine if engine is an ObjectSerializer or an ObjectDeserializer; empty otherwise
     *         ("not available", FR-025)
     */
    static @NotNull Optional<ConfigKeyDescriber> of(@NotNull Object engine) { … }
}
```

## 2. `TypeKeys`

```java
public sealed interface TypeKeys permits TypeKeys.Section, TypeKeys.EnumConstants, TypeKeys.Value {

    /** The described type. */
    @NotNull Type type();

    /** Written as a section: one entry per field, property or record component, in write order. */
    record Section(@NotNull Type type, @NotNull List<KeyEntry> entries) implements TypeKeys { }

    /** An enum written as a string: the written name of each constant, in ordinal order. */
    record EnumConstants(@NotNull Type type, @NotNull Map<Enum<?>, String> writtenNames)
            implements TypeKeys { }

    /** Written as a single value, not described key by key. */
    record Value(@NotNull Type type, @NotNull Reason reason) implements TypeKeys {
        public enum Reason {
            /** String, boolean, number, character, or any type the format stores as is. */
            SCALAR,
            /** Collection or array: describe the element type to go further. */
            COLLECTION,
            /** Map with string keys: describe the value type to go further. */
            MAP,
            /** Handled by an adapter, serializer or module registered on the engine. */
            ADAPTER
        }
    }
}
```

Les records copient leurs listes et dictionnaires (`List.copyOf`, dictionnaire non modifiable qui
garde l'ordre) et refusent `null`.

## 3. `KeyEntry`

```java
public record KeyEntry(
        @NotNull String javaName,          // field, property or component name
        @NotNull Kind kind,
        @NotNull String key,               // key written by the engine
        @NotNull List<String> alternateKeys, // other keys accepted on read, in engine order
        @NotNull Type valueType,           // declared type, generic parameters included
        @NotNull Skip writeSkip,
        @NotNull Skip readSkip,
        @Nullable Field field) {           // backing field, null for a Jackson property without one

    public enum Kind { FIELD, PROPERTY, RECORD_COMPONENT }

    public enum Skip {
        /** Never skipped in this direction. */
        NEVER,
        /** Skipped depending on the value (the key stays a declared key). */
        CONDITIONAL,
        /** Always skipped in this direction. */
        ALWAYS
    }
}
```

## 4. `SerdeContext.keyDescriber()` (fichier propre au fork, ajout)

```java
/**
 * The describer of the engine that writes with this context: ConfigKeyDescriber.of(serializer),
 * or else ConfigKeyDescriber.of(deserializer).
 */
public @NotNull Optional<ConfigKeyDescriber> keyDescriber();
```

## 5. Règles

- K1. **Ordre** : `Section.entries` suit l'ordre dans lequel le moteur écrit les clés (FR-016,
  FR-023). Une entrée `writeSkip = ALWAYS` est à la place qu'elle aurait si elle était écrite.
- K2. **Présence** : une entrée `writeSkip = ALWAYS` et `readSkip = ALWAYS` n'est pas une clé du
  fichier ; elle reste listée pour qu'un intégrateur sache que le champ est ignoré. Une entrée
  `CONDITIONAL` est une clé déclarée (FR-020).
- K3. **Exactitude** : pour chaque moteur, un test confronte chaque réponse à ce que le moteur écrit
  et lit réellement (FR-023, SC-004) : clés et ordre, noms alternatifs acceptés, champs ignorés, types
  opaques écrits comme une seule valeur, noms écrits des constantes.
- K4. **Moteur par défaut** (`DefaultKeyDescriber`, package-private) :
  - champs de la classe puis de ses superclasses, dans l'ordre de `getDeclaredFields()` ; sans les
    champs statiques et synthétiques ; sans les champs `transient` si `applyTransientModifier` ;
  - clé : `@SerdeConfig.key` non vide, sinon `@SerdeKey`, sinon la stratégie de nommage ; un
    `@SerdeConfig` à `key` vide n'est pas un cas particulier (règle du moteur par défaut après le
    correctif prérequis, écart E4) ;
  - `alternateKeys` vide ;
  - `@SerdeSkip(ALWAYS)` → `ALWAYS` dans les deux sens ; autre condition → `CONDITIONAL` ;
    `@SerdeSkipSerializingIf` / `@SerdeSkipDeserializingIf` (et les membres `skip…` de
    `@SerdeConfig`) → `ALWAYS` ou `CONDITIONAL` dans leur sens ;
  - `Section` si aucun fournisseur enregistré, aucun sérialiseur de classe ni aucun adaptateur de
    type ne prend le type (recherche par la méthode package-private
    `ObjectSerializer.findValueSerializerForClass(Class<?>, SerializerContext)`, seul ajout à
    `ObjectSerializer.java`, research R12), et que le fournisseur par défaut choisirait `FieldsToConfigSerializer`
    pour le format `InMemoryFormat.defaultInstance()` ; énumération sans sérialiseur dédié →
    `EnumConstants` avec `name()` ; `Collection`, tableau, `Iterable` → `COLLECTION` ; `Map` → `MAP` ;
    type pris par un fournisseur ou un adaptateur enregistré par l'utilisateur → `ADAPTER` ; autre →
    `SCALAR` ;
  - records : un `KeyEntry` par composant, `kind = RECORD_COMPONENT`, clé résolue comme un champ.
- K5. **Erreurs** : `describe` lève `SerdeException` (jamais `null`, jamais une description
  partielle) pour `@JsonUnwrapped`, un any-getter ou un any-setter (FR-024), pour une classe que le
  descripteur Gson ne peut pas instancier pour sa sonde (research R12 : pas de constructeur
  utilisable, ou constructeur qui refuse les valeurs par défaut), et, avec Gson ou
  Jackson, pour une annotation du moteur par défaut qui change une clé ou la présence d'un champ
  (FR-019, table de [engine-modules.md § 4](engine-modules.md)). Le message nomme la classe, le
  membre et l'équivalent du moteur, ou dit qu'il n'y en a pas. `getConfigPath()` vaut `[clé]`, la
  clé que le moteur donne au membre en cause (relative au type décrit) ; la couche de métadonnées
  la préfixe par le chemin de la section (M9), ce qui donne le chemin complet exigé par SC-003.
- K6. **Non disponible** : `ConfigKeyDescriber.of` et `SerdeContext.keyDescriber()` rendent
  `Optional.empty()` pour un moteur externe qui n'implémente pas l'interface ; une classe sans champ
  donne `Section` avec une liste vide (FR-025).
- K7. **Cache** : les descripteurs de Gson et de Jackson calculent une description par `Type` une
  seule fois (leur instance dérivée est immuable). Le descripteur du moteur par défaut ne met
  **rien** en cache, ni d'un appel de `describe` à l'autre, ni d'un appel de
  `SerdeContext.keyDescriber()` à l'autre : `ObjectSerializer` reste modifiable
  (`setNamingStrategy`, `registerTypeAdapter`) et chaque réponse reflète son état courant. Tous les
  descripteurs sont sûrs en accès concurrent.

## 6. Chemin des erreurs (fichiers d'origine, modification minimale)

| Classe | Ajout | Visibilité |
|---|---|---|
| `SerdeException` | constructeur `SerdeException(String message, Throwable cause, List<?> configPath)` | `public` |
| `SerdeException` | `@NotNull List<Object> getConfigPath()` | `public` |
| `SerdeAssertException` | constructeur `SerdeAssertException(String message, List<?> configPath)` | package-private |

- P1. `getConfigPath()` rend une liste non modifiable de `String` (clé de configuration) et
  d'`Integer` (index de liste), de la racine vers la valeur en cause ; vide si le chemin est inconnu,
  ce qui reste le cas de toutes les erreurs du moteur par défaut.
- P2. Le constructeur refuse un élément qui n'est ni `String` ni `Integer`
  (`IllegalArgumentException`) et copie la liste.
- P3. Les constructeurs existants ne changent pas ; `SerdeAssertException` reste `final`.
- P4. Les modules Gson et Jackson renseignent le chemin pour toute erreur de conversion (FR-012) ; la
  couche de métadonnées le renseigne pour les erreurs d'assertion qu'elle lève.

## 7. Vérification

- japicmp contre la dernière release : aucune rupture (R16).
- `DefaultKeyDescriberTest` (core) : K1, K2, K4, K6, K7 sur des modèles du moteur par défaut (dont
  un contexte qui mélange moteur par défaut et moteur externe), et K3 contre la sortie réelle de
  `ObjectSerializer`.
- Conformité commune (`test-serde`) étendue par Gson et Jackson : K1 à K3, K5.
- `SerdeExceptionPathTest` (core) : P1 à P3.
