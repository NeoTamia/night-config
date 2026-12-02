# Contrat : point d'extension du moteur de conversion

**Module** : `core` · **Paquet** : `re.neotamia.nightconfig.core.serde` (et `re.neotamia.nightconfig.core` pour l'accès typé)
**Consommateur principal** : NTConfig `003-serialization-engines` (moteurs Gson puis Jackson)
**Exigences** : FR-001 à FR-009 · **Décisions** : [research.md](../research.md) R1 à R6

Ce document fait foi pour les signatures publiques. Les noms de paramètres et la Javadoc peuvent être
précisés à l'implémentation ; les types, les noms de méthodes et les comportements décrits ne peuvent
pas l'être sans revenir sur ce contrat.

Les annotations `@NotNull` / `@Nullable` sont celles de `org.jetbrains.annotations`.

---

## 1. `ConfigSerializer` (nouveau, fichier propre au fork)

```java
package re.neotamia.nightconfig.core.serde;

/**
 * Converts Java objects into configuration values.
 * Implemented by ObjectSerializer (default engine) and by external engines.
 */
public interface ConfigSerializer {

    /**
     * Converts a single value into a value that can be stored in a configuration.
     *
     * @param value          value to convert, may be null
     * @param configSupplier creates the configurations used for nested sections; the format of
     *                       the configurations it returns defines which value types are allowed
     * @return a Config (for sections), a List, or a plain value supported by the configuration
     *         format; null if value is null
     * @throws SerdeException if the value cannot be converted
     */
    @Nullable Object serialize(@Nullable Object value, @NotNull Supplier<? extends Config> configSupplier);

    /**
     * Writes the fields of source into destination, as configuration entries.
     *
     * @throws SerdeException if a field cannot be converted
     */
    void serializeFields(@NotNull Object source, @NotNull Config destination);

    /**
     * Creates a configuration with configSupplier and writes the fields of source into it.
     * Default: serializeFields(source, configSupplier.get()), then returns that configuration.
     */
    default <C extends Config> @NotNull C serializeFields(@NotNull Object source, @NotNull Supplier<C> configSupplier) { … }
}
```

**Règles imposées aux implémentations** :
- S1. `serialize` ne rend jamais un objet propre au moteur, comme un `JsonElement` ou un `JsonNode`.
  Une section devient un `Config` créé par `configSupplier` (ou par `createSubConfig()` sur un
  `Config` créé ainsi), une liste devient une `java.util.List`, et un scalaire devient un type
  accepté par `configSupplier.get().configFormat().supportsType(...)`.
- S2. Une erreur de conversion lève `SerdeException` (voir §4), jamais l'exception native du moteur.
  L'exception native peut être passée en cause.
- S3. Un champ `null` est écrit comme `null` (`Config.set` le transforme selon les règles de la
  configuration). Le moteur ne rend pas un marqueur de nullité qui lui est propre.

## 2. `ConfigDeserializer` (nouveau, fichier propre au fork)

```java
package re.neotamia.nightconfig.core.serde;

/**
 * Converts configuration values into Java objects.
 * Implemented by ObjectDeserializer (default engine) and by external engines.
 */
public interface ConfigDeserializer {

    /**
     * Converts a configuration value into a new object of the given type.
     *
     * @param configValue a value as returned by UnmodifiableConfig#get: an UnmodifiableConfig
     *                    (section), a List, or a plain value; never null
     * @param targetType  the full target type, generic parameters included
     *                    (e.g. List<ResourceLocation>)
     * @return the new object, assignable to targetType
     * @throws SerdeException if the value cannot be converted to targetType
     */
    <T> T deserialize(@NotNull Object configValue, @NotNull Type targetType);

    /**
     * Writes the entries of source into the fields of an existing object.
     *
     * @throws SerdeException if an entry cannot be converted
     */
    void deserializeFields(@NotNull UnmodifiableConfig source, @NotNull Object destination);

    /**
     * Creates an object with destinationSupplier and writes the entries of source into it.
     * Default: deserializeFields(source, destinationSupplier.get()), then returns that object.
     */
    default <R> R deserializeFields(@NotNull UnmodifiableConfig source, @NotNull Supplier<? extends R> destinationSupplier) { … }

    /**
     * Converts a section into a new record.
     * Default: throws IllegalArgumentException if recordClass is not a record,
     * otherwise returns deserialize(source, recordClass).
     *
     * @throws SerdeException if the engine cannot build the record; the message names the
     *                        record and the component involved
     */
    default <R extends Record> R deserializeToRecord(@NotNull UnmodifiableConfig source, @NotNull Class<R> recordClass) { … }
}
```

**Règles imposées aux implémentations** :
- D1. Une erreur de conversion lève `SerdeException` ; une assertion non vérifiée lève
  `SerdeAssertException`. Un moteur qui ne gère pas les records lève `SerdeException` avec un message
  explicite : pas de `null`, pas d'objet partiellement construit.
- D2. `deserialize` ne reçoit jamais `null` : `SerdeContext` rend `null` lui-même pour une valeur
  absente.
- D3. La valeur rendue est assignable à `targetType` (type brut pour un type paramétré).

## 3. Implémentations par défaut (fichiers d'origine, modification minimale)

| Classe | Changement | Compatibilité |
|---|---|---|
| `ObjectSerializer` | `implements ConfigSerializer` ; aucune méthode ajoutée (les signatures existent déjà) | ajout d'interface : compatible |
| `ObjectDeserializer` | `implements ConfigDeserializer` ; ajout de `public <T> T deserialize(Object configValue, Type targetType)`, qui fait `new DeserializerContext(this).deserializeValue(configValue, new TypeConstraint(targetType))` | ajout d'interface et de méthode : compatible |

Les deux classes restent `final`. `deserializeFields(…, Supplier)` et `deserializeToRecord` existent
déjà avec la même signature : elles remplacent les méthodes par défaut.

## 4. Types d'erreur

| Classe | Avant | Après |
|---|---|---|
| `SerdeException(String)` | package-private | `public` |
| `SerdeException(String, Throwable)` | package-private | `public` |
| `SerdeAssertException(String)` | package-private | `public` |
| `SerdeAssertException(String, Throwable)` | package-private | `public` |

Rien d'autre ne change : `SerdeException extends RuntimeException`, `SerdeAssertException` reste
`final`.

## 5. `SerdeContext` (fichier propre au fork)

```java
public class SerdeContext {
    // existing, kept (binary signature unchanged)
    public SerdeContext(@NotNull ObjectSerializer serializer, @NotNull ObjectDeserializer deserializer);
    // new
    public SerdeContext(@NotNull ConfigSerializer serializer, @NotNull ConfigDeserializer deserializer);

    public static Builder builder();                                  // unchanged: builds the default engine

    // existing, kept: return the default engine, IllegalStateException if the engine is external
    public ObjectSerializer getSerializer();
    public ObjectDeserializer getDeserializer();
    // new
    public @NotNull ConfigSerializer getConfigSerializer();
    public @NotNull ConfigDeserializer getConfigDeserializer();

    // existing: IllegalStateException (with nothing modified) if either engine is external
    public <J, C> void registerTypeAdapter(@NotNull TypeAdapter<J, C> adapter);

    // existing, now delegate to the contracts
    public @Nullable Object serialize(@Nullable Object value);                        // serializer.serialize(value, Config::inMemory)
    public <T> @Nullable T deserialize(@Nullable Object rawValue, @NotNull Class<T> type);
    // new
    public <T> @Nullable T deserialize(@Nullable Object rawValue, @NotNull Type type);
}
```

Comportements :
- C1. `null` en entrée de `serialize` ou de `deserialize` rend `null` sans appeler le moteur
  (comportement actuel).
- C2. Le message de `IllegalStateException` nomme la classe du moteur externe et l'accesseur à
  utiliser (`getConfigSerializer()` / `getConfigDeserializer()`), ou, pour `registerTypeAdapter`,
  précise que les adaptateurs s'enregistrent dans le moteur externe lui-même.
- C3. On peut combiner un moteur externe et le moteur par défaut, par exemple écrire avec le défaut et
  lire avec Gson. Les accesseurs concrets ne fonctionnent alors que pour le côté par défaut.

## 6. Accès typé (`UnmodifiableConfig`, bloc propre au fork)

Existant et inchangé : `getTyped(String, Class<T>)`, `getTyped(List<String>, Class<T>)`,
`getTypedOrElse(String, Class<T>, T)`, `getTypedOrElse(List<String>, Class<T>, T)`,
`Config.setTyped(String, Object)`, `Config.setTyped(List<String>, Object)`.

Nouveau (méthodes par défaut) :

```java
default <T> @Nullable T getTyped(@NotNull String path, @NotNull Type type);
default <T> @Nullable T getTyped(@NotNull List<String> path, @NotNull Type type);
default <T> @NotNull T getTypedOrElse(@NotNull String path, @NotNull Type type, @NotNull T defaultValue);
default <T> @NotNull T getTypedOrElse(@NotNull List<String> path, @NotNull Type type, @NotNull T defaultValue);
```

- T1. Sans `SerdeContext` attaché : `IllegalStateException` (même message que les variantes
  existantes).
- T2. Chaîne d'appel : `getTyped(path, type)`, puis `get(path)`, puis
  `getSerdeContext().deserialize(raw, type)`, puis `ConfigDeserializer.deserialize(raw, type)`.
  `setTyped(path, v)` appelle `getSerdeContext().serialize(v)`, puis
  `ConfigSerializer.serialize(v, Config::inMemory)`, puis `set(path, …)`.
- T3. Avec un argument `Foo.class`, la surcharge `Class<T>` reste choisie : aucun appel existant ne
  change de cible.

## 7. Ce que les contrats n'exposent pas (FR-006)

Ni `ValueSerializer`, ni `ValueDeserializer`, ni leurs fournisseurs, ni `TypeAdapter`, ni
`NamingStrategy`, ni `SerializerContext`, ni `DeserializerContext`, ni `TypeConstraint`, ni les
constructeurs (builders). Un moteur externe se configure avec ses propres moyens, par exemple
`GsonBuilder` ou `ObjectMapper`.

## 8. Vérification

- japicmp contre la dernière release publiée (§ R6) : aucune rupture binaire ni source.
- Test de contrat dans `core/src/test` : un moteur minimal écrit pour le test, sans aucune classe
  interne du moteur par défaut, est branché dans un `SerdeContext`. Il vérifie que `setTyped` puis
  `getTyped(Class)` et `getTyped(Type)` passent par lui (US1, scénarios 1 et 5), qu'un
  `SerdeException` créé par lui remonte tel quel (scénario 4), et que `registerTypeAdapter` et
  `getSerializer()` lèvent `IllegalStateException`.

## 9. Introspection du sérialiseur par défaut (FR-040 à FR-042, demande NTConfig)

NTConfig (`UnknownKeyPreserver`, branche `fix/preserve-unknown-keys`) lit aujourd'hui par réflexion le
champ privé `ObjectSerializer.applyTransientModifier`. Il recopie aussi la logique de
`SerializerContext.preCheck` et de `configKey` pour savoir quelles clés un modèle décrit. Cette API
remplace les deux.

Nouveau fichier propre au fork : `re.neotamia.nightconfig.core.serde.SerializedFields`.

```java
public final class SerializedFields {
    private SerializedFields() {}

    /**
     * Returns the configuration keys that serializer would write for an instance of type, each with
     * the field it comes from.
     * Same rules as ObjectSerializer#serializeFields: static and synthetic fields excluded; transient
     * fields excluded unless the serializer serializes them; key from @SerdeConfig, then @SerdeKey,
     * then the naming strategy; fields of superclasses included (up to Object, excluded).
     * Rules that depend on a field's value (@SerdeSkip, @SerdeSkipSerializingIf, SerdeConfig skip
     * predicates) are NOT applied.
     * Order: the class first, then its superclasses, each in declaration order. When two fields
     * map to the same key, the field of the most derived class is returned.
     * No side effect: fields are not made accessible.
     *
     * @return an unmodifiable, ordered map key -> field
     */
    public static @NotNull Map<String, Field> of(@NotNull ObjectSerializer serializer, @NotNull Class<?> type);

    /**
     * @return true if serializer writes transient fields
     *         (built with ObjectSerializerBuilder#serializeTransientFields())
     */
    public static boolean serializesTransientFields(@NotNull ObjectSerializer serializer);
}
```

Règles :
- I1. La clé est calculée par le même code que l'écriture. On extrait une méthode statique
  package-private `AbstractDeSerializerContext.configKey(Field, NamingStrategy)` (fichier du fork),
  vers laquelle délègue la méthode d'instance existante. `SerializerContext` (fichier d'origine)
  n'est pas modifié.
- I2. Le test de parité (SC-008) compare `SerializedFields.of(s, C.class).keySet()` aux clés de
  `s.serializeFields(instanceDeC, Config.inMemory())`, avec et sans `serializeTransientFields()`.
  C'est ce test qui protège contre une dérive entre `SerializedFields` et `SerializerContext.preCheck`.
- I3. Ce n'est pas une méthode des contrats `ConfigSerializer` / `ConfigDeserializer` (FR-042) : un
  moteur Gson ou Jackson a ses propres règles d'introspection.
