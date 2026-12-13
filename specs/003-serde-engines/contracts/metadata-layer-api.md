# Contrat : couche de métadonnées

**Module** : `core` · **Paquet** : `re.neotamia.nightconfig.core.serde`
**Consommateurs** : modules `serde-gson` et `serde-jackson` ; tout moteur externe qui veut appliquer
les annotations de métadonnées du fork
**Exigences** : FR-040, FR-041, FR-012 (assertions) · **Décisions** : [research.md](../research.md) R13

Ce document fait foi pour les signatures publiques (mêmes réserves que
[key-access-api.md](key-access-api.md)). Les trois classes sont dans des fichiers nouveaux. Le
moteur par défaut ne les utilise pas et ne change pas (FR-041).

Chemins : `List<Object>` de clés (`String`) et d'index de liste (`Integer`), de la racine de la
conversion vers l'entrée ; les clés sont celles de `KeyEntry.key` (ou d'un nom alternatif présent,
M8), donc celles que le moteur écrit et lit.

---

## 1. `SerdeMetadata`

```java
public final class SerdeMetadata {

    /** A metadata layer that finds sections, fields and keys with this describer. */
    public static @NotNull SerdeMetadata of(@NotNull ConfigKeyDescriber describer);

    /**
     * Resolves the defaults and checks the assertions of the SERIALIZING phase on source and on
     * every section reachable from it, before any conversion.
     *
     * @throws SerdeAssertException if an assertion fails (path of the entry, M3)
     * @throws SerdeException if a default value provider is invalid or fails, or if describe fails
     */
    public @NotNull WritePlan planWrite(@Nullable Object source);

    /**
     * Decides, from the raw values of source, which defaults of the DESERIALIZING phase apply,
     * for a value of type target.
     */
    public @NotNull ReadPlan planRead(@NotNull Object source, @NotNull Type target);

    /** Same as planRead, for a read into the existing object destination. */
    public @NotNull ReadPlan planReadInto(@NotNull UnmodifiableConfig source, @NotNull Object destination);
}
```

## 2. `WritePlan`

```java
public final class WritePlan {

    /** True if the engine must write replacement(path) instead of the value at path. */
    public boolean replaces(@NotNull List<Object> path);

    /**
     * The default value to write at path, may be null.
     * @throws IllegalArgumentException if replaces(path) is false
     */
    public @Nullable Object replacement(@NotNull List<Object> path);

    /**
     * Sets the comments of every written section on written, if it is a CommentedConfig
     * (sub-configurations included); does nothing otherwise.
     */
    public void applyComments(@NotNull Config written);
}
```

## 3. `ReadPlan`

```java
public final class ReadPlan {

    /** True if the engine must not convert the entry at path (a default value replaces it). */
    public boolean omits(@NotNull List<Object> path);

    /**
     * After the engine has built result: assigns the defaults to the omitted entries, then checks
     * the assertions of the DESERIALIZING phase, on result and every section reachable from it.
     *
     * @throws SerdeAssertException if an assertion fails (path of the entry, M3)
     */
    public void complete(@NotNull Object result);
}
```

## 4. Protocole d'un moteur

Écriture (`serialize`, `serializeFields`) :
1. `plan = metadata.planWrite(source)` ;
2. conversion par le moteur ; à chaque entrée d'une section, dans l'ordre, si
   `plan.replaces(path)`, le moteur convertit `plan.replacement(path)` (avec le type déclaré du
   champ, par son propre chemin d'écriture, métadonnées comprises) **à la place** de la valeur du
   champ ;
3. `plan.applyComments(configuration écrite)`.

Lecture (`deserialize`, `deserializeFields`, `deserializeToRecord`) :
1. `plan = metadata.planRead(valeur, type)` ou `planReadInto(config, destination)` ;
2. conversion par le moteur, sans les entrées pour lesquelles `plan.omits(path)` ;
3. `plan.complete(résultat)`.

## 5. Règles

- M1. **Commentaires** : pour un champ, les commentaires de `@SerdeConfig.comments` s'il y en a,
  sinon les `@SerdeComment` du champ ; plusieurs commentaires sont joints par `\n` dans l'ordre de
  déclaration (`AnnotationProcessor.getSerdeComment`). Un commentaire n'est posé que si la clé a été
  écrite et que la configuration est une `CommentedConfig`.
- M2. **Valeurs par défaut** : annotations `@SerdeDefault` du champ, remplacées condition par
  condition par celles de `@SerdeConfig.defaults` ; phase `BOTH` vaut pour les deux sens ; deux
  annotations applicables à la même situation → `SerdeException` (règle existante).
  - écriture (`SERIALIZING`) : valeur Java `null` → `IS_NULL` ; valeur vide (`Util.isEmpty`) →
    `IS_EMPTY` ;
  - lecture (`DESERIALIZING`) : valeur brute absente → `IS_MISSING` ; `NullObject.NULL_OBJECT` →
    `IS_NULL` ; valeur vide → `IS_EMPTY` ;
  - fournisseur : champ ou méthode de l'instance (écriture : l'objet écrit ; lecture : l'objet
    construit par le moteur), ou membre statique de `cls` ; mêmes contrôles et messages que
    `AnnotationProcessor.resolveConfigDefaultProvider`.
- M3. **Assertions** : `@SerdeAssert` du champ et `@SerdeConfig.asserts`, phase courante ou `BOTH`,
  sur la valeur effective (après valeur par défaut). Échec → `SerdeAssertException`, levée
  directement à toute profondeur, dont le message est celui du moteur par défaut
  (``Field `…` has an invalid value: …``) et dont `getConfigPath()` est le chemin de l'entrée. Le
  moteur par défaut, lui, enveloppe l'assertion d'un champ de section imbriquée dans une
  `SerdeException` (research R13) ; seule une assertion d'un champ de premier niveau sort chez lui
  comme `SerdeAssertException`.
- M4. **Ordre** : à l'écriture, une valeur par défaut est écrite à la place de la valeur du champ
  (M2), donc à la même position ; une assertion qui échoue est levée avant toute conversion.
- M5. **Records** : à l'écriture, comme une classe (M1 à M3). À la lecture, rien n'est appliqué,
  comme le moteur par défaut (écart E3) : `omits` rend toujours `false` sous un record.
- M6. **Parcours** : sections (`TypeKeys.Section`), et leurs occurrences dans des listes, tableaux et
  valeurs de dictionnaires, à toute profondeur ; à l'écriture d'après la classe de chaque valeur, à
  la lecture d'après le type déclaré et la forme des valeurs brutes. Une valeur `Value` ou
  `EnumConstants` arrête la descente.
- M7. **Équivalence** : pour un même objet ou une même configuration, un moteur qui suit § 4 produit
  les mêmes commentaires et les mêmes valeurs par défaut dans les mêmes conditions que le moteur par
  défaut ; pour une assertion qui échoue, les deux lèvent une exception dont la chaîne des causes
  contient une `SerdeAssertException`, et la première de chaque chaîne a le même message (SC-005).
  Le chemin n'est comparé que pour le moteur testé, le moteur par défaut n'en donnant pas (P1).
- M8. **Noms alternatifs** : à la lecture, la valeur brute d'une entrée est celle de sa clé, sinon
  celle du premier nom alternatif présent ; `omits` vaut pour la clé effectivement présente.
- M9. **Erreurs du parcours** : une `SerdeException` de `describe` (K5) est relevée comme une
  nouvelle `SerdeException`, même message, l'erreur d'origine en cause, dont le chemin est celui de
  la section suivi du chemin relatif de l'erreur d'origine (SC-003).

## 6. Vérification

- `SerdeMetadataTest` (core) : un moteur de test naïf (champs publics, aucune annotation lue)
  combiné à la couche, comparé au moteur par défaut sur le modèle de métadonnées : M1 à M5, M8.
- Suite commune d'équivalence des métadonnées (`test-serde`), étendue par Gson et Jackson (SC-005).
