# Contrat : API des commentaires conservés

**Module** : `core` · **Paquet** : `re.neotamia.nightconfig.core`
**Consommateur principal** : NTConfig (réécriture et migrations)
**Exigences** : FR-014, FR-020 à FR-024 · **Décisions** : [research.md](../research.md) R1 à R3

Les annotations sont celles de `org.jetbrains.annotations`. Les signatures font foi ; les noms de
paramètres et la Javadoc peuvent être précisés à l'implémentation.

## 1. Inchangé (FR-020)

`getComment`, `setComment`, `removeComment`, `containsComment`, `commentMap`, `getComments`,
`putAllComments`, `clearComments` (sauf pour la mise en page, voir § 3), `getHeaderComment`,
`setHeaderComment` et `removeHeaderComment` gardent leur signature et leur sens. Le commentaire d'une
entrée est son commentaire **avant la clé**.

## 2. Accès à la mise en page (méthodes par défaut nouvelles)

```java
// UnmodifiableCommentedConfig
/** Comment layout of this section, or null if this implementation does not keep one. */
default @Nullable UnmodifiableCommentLayout getCommentLayout() { return null; }

// CommentedConfig (covariant override)
@Override
default @Nullable CommentLayout getCommentLayout() { return null; }
```

Les implémentations du fork rendent un objet non nul. Les enveloppes et les vues délèguent à la
configuration qu'elles enveloppent ; une vue non modifiable rend une vue non modifiable.

## 3. `UnmodifiableCommentLayout` / `CommentLayout` (fichiers nouveaux)

Deux énumérations nouvelles, calquées sur celles de BoostedYAML (`Comments.Position`, `NodeRole`) :

```java
/** Place of the comment relative to the node. */
public enum CommentPosition { BEFORE, INLINE, AFTER }

/** Which node of the entry the comment is attached to. */
public enum CommentTarget { KEY, VALUE }
```

L'énumération s'appelle `CommentTarget` et non `CommentNode` : le record imbriqué
`UnmodifiableCommentedConfig.CommentNode` existe déjà, il masque un type du même paquet dans toute
classe qui implémente `UnmodifiableCommentedConfig`, et `import re.neotamia.nightconfig.core.*`
combiné à l'import du record imbriqué rendrait le nom ambigu.

Les six positions de FR-001 sont donc les six couples `(CommentTarget, CommentPosition)`. « Avant la
clé » n'est pas dans la mise en page : c'est le commentaire de `getComment` (§ 1). Les méthodes de
`UnmodifiableCommentLayout` et `CommentLayout` qui prennent un couple refusent donc `(KEY, BEFORE)`
avec `IllegalArgumentException` ; `ConfigComments` (§ 4), qui a accès à la configuration, le traduit
en `getComment` / `setComment` de la configuration.

```java
public interface UnmodifiableCommentLayout {
    /** Comment of the entry key at the given node and position, or null. */
    @Nullable String getComment(@NotNull String key, @NotNull CommentTarget node, @NotNull CommentPosition position);
    /** Comments of the items of the list stored at the direct entry key, or null. Never creates. */
    @Nullable UnmodifiableListComments getListComments(@NotNull String key);
    /** Number of blank lines before the direct entry key (its comment included). */
    int getBlankLinesBefore(@NotNull String key);
    /** Comments after the last entry of this section; for the root, the end of the file. */
    @Nullable String getFooterComment();
    int getBlankLinesBeforeFooter();
    /** True if nothing is stored. */
    boolean isEmpty();
    /** Read-only view of a layout that reflects its writes, or null if the layout is null. */
    static @Nullable UnmodifiableCommentLayout view(@Nullable CommentLayout layout);
}

public interface CommentLayout extends UnmodifiableCommentLayout {
    /** null or empty removes; returns the previous value. */
    @Nullable String setComment(@NotNull String key, @NotNull CommentTarget node, @NotNull CommentPosition position, @Nullable String comment);
    /** Comments of the items of the list at the direct entry key, created on first access. */
    @NotNull ListComments getOrCreateListComments(@NotNull String key);
    /** Comments of the items of the list at the direct entry key, or null. Never creates. */
    @Override
    @Nullable ListComments getListComments(@NotNull String key);
    /** Removes the item comments stored for the direct entry key. */
    @Nullable ListComments removeListComments(@NotNull String key);
    void setBlankLinesBefore(@NotNull String key, int count);   // count >= 0
    @Nullable String setFooterComment(@Nullable String comment);
    void setBlankLinesBeforeFooter(int count);
    /** Removes everything stored for the direct entry key. */
    void removeEntry(@NotNull String key);
    /** Removes the layout of every entry, keeping the footer and its blank lines. */
    void clearEntries();
    /** Removes everything, the footer included. */
    void clear();
}
```

Les commentaires **par élément de liste** sont un stockage à part, par index (Q2, répondue : YAML
d'abord, TOML inchangé) :

```java
/** Comments of the items of one list, by index. YAML only. */
public interface UnmodifiableListComments {
    /** Size of a list and the hash of each of its items, taken when its comments were read. */
    record ListFingerprint(int size, @NotNull List<Integer> itemHashes) {
        /** Records the current state of the given list. */
        static @NotNull ListFingerprint of(@NotNull List<?> list);
        /** True if the given list has the same size and the same item hashes. */
        boolean matches(@NotNull List<?> list);
    }

    /** Block comment above the item at index, or null. */
    @Nullable String getAbove(int index);
    /** Comment on the same line as the item at index, after it, or null. */
    @Nullable String getInline(int index);
    /** Fingerprint of the list these comments were read from, or null if not recorded. */
    @Nullable ListFingerprint getFingerprint();
    /** Indices that have a comment, ascending; may exceed the size of the fingerprint. */
    @NotNull SortedSet<Integer> indices();
    /** True if no comment is stored. */
    boolean isEmpty();
}

public interface ListComments extends UnmodifiableListComments {
    /** null or empty removes; returns the previous value. */
    @Nullable String setAbove(int index, @Nullable String comment);
    /** null or empty removes; returns the previous value. */
    @Nullable String setInline(int index, @Nullable String comment);
    void setFingerprint(@Nullable ListFingerprint fingerprint);
    void clear();
}
```

`getListComments` ne crée jamais rien, ni sur l'interface modifiable ni sur la vue non modifiable :
une lecture ne doit pas changer `isEmpty()`. La création passe par `getOrCreateListComments`, sur
`CommentLayout` seulement. `ListFingerprint` refuse une taille négative ou différente du nombre de
hachages ; deux éléments de même `hashCode` comptent comme inchangés.

Les types `UnmodifiableListComments` / `ListComments` ne servent qu'en **YAML** : en TOML, les
commentaires des éléments d'une liste sont repliés dans les commentaires « avant » de l'entrée, et en
YAML la même chose se produit quand la liste a changé depuis la lecture ([data-model.md](../data-model.md)
§ 3, [research.md](../research.md) R3).

Règles :
- L1. Les clés sont celles des entrées **directes** de la section. Le chemin complet passe par
  `ConfigComments` (§ 4).
- L2. `CommentedConfig.remove(path)` retire la mise en page de l'entrée supprimée. `clear()` retire
  la mise en page des entrées qu'il supprime, mais **garde** le pied de la section et ses lignes
  vides (US3 scénario 3 : une section vidée par programme garde son pied). `clearComments()` vide
  toute la mise en page, pied compris, récursivement, comme pour les commentaires avant la clé. Le
  commentaire avant la clé suit le comportement existant de `commentMap` (D6).
- L3. Un commentaire de fin de ligne (`INLINE`, clé ou valeur) contenant un saut de ligne est refusé
  avec `IllegalArgumentException`. Les positions `BEFORE` et `AFTER` acceptent plusieurs lignes.
- L4. Les positions `(VALUE, *)` ne sont écrites par les écrivains que si la valeur de l'entrée est un
  scalaire ou une collection (FR-005) ; les stocker reste permis.
- L5. Dans un format qui ne distingue pas la clé de la valeur (TOML), deux positions jumelles de la
  même place physique sont écrites l'une après l'autre, dans l'ordre clé puis valeur, et relues
  fusionnées ([data-model.md](../data-model.md) § 6).
- L6. Les commentaires par élément ne s'appliquent qu'à une entrée dont la valeur est une collection
  de scalaires. Une liste de sections n'en a pas : ses éléments sont des sections, avec leur propre
  mise en page.
- L7. Les index sont ceux de la liste lue, à partir de 0. La création passe par
  `getOrCreateListComments`, jamais par une lecture. Un commentaire rangé au-delà de la taille de
  l'empreinte n'est jamais écrit par élément, mais il est conservé et recopié : seul l'index borne
  l'écriture.
- L8. À l'écriture YAML, les commentaires par élément ne sont écrits pour leur index que si
  `getFingerprint()` n'est pas `null` et `matches(liste courante)` est vrai ; sinon `above` puis
  `inline` (en lignes de bloc) sont repliés au-dessus de la clé de l'entrée, à la suite de son
  commentaire avant la clé, par index croissant, sans
  perte de texte. L'écrivain TOML replie toujours, et ne lit jamais `listComments`.
- L9. La copie d'une mise en page recopie `listComments` **tel quel** — empreinte et **tous** les
  index rangés (`indices()`, y compris au-delà de la taille de l'empreinte) — (`ConfigComments.copyAll`,
  C1), de sorte qu'une configuration reconstruite avec la même liste écrit toujours par élément.
  Déplacer une entrée (`ConfigComments.move`) déplace aussi ses commentaires par élément.

Limite connue : les vues brutes `valueMap()` et l'itérateur de `entrySet()` de `core` exposent les
maps d'origine, et une suppression faite par ces chemins ne touche pas la mise en page : celle de
l'entrée survit jusqu'au prochain `remove`, `clear` ou `removeAll`. Les méthodes de `Config`
(`remove`, `clear`, `removeAll`) et de `CommentLayout` (`removeEntry`, `clearEntries`, `clear`) la
tiennent à jour ; dans `core`, `removeAll` passe par `remove`.

`clear()` d'une configuration adossée à des maps garde le pied et ses lignes vides en les sauvant
puis en les remettant : ce n'est pas atomique, et un `setFooterComment` concurrent peut y être perdu.
`StampedConfig` et `SynchronizedConfig` vident leur mise en page sous leur propre verrou.

Autre limite : `unmodifiable()` et les vues rendues par les opérations bulk d'une
`SynchronizedConfig` exposent une mise en page en lecture seule (`UnmodifiableCommentLayout.view`),
mais sans tenir son moniteur racine : elle n'est pas modifiable par ces vues, et une lecture
concurrente peut être périmée. `getCommentLayout()` de la configuration, lui, tient le moniteur.

## 4. `ConfigComments` (fichier nouveau, classe utilitaire)

```java
public final class ConfigComments {
    /** Copies every comment kind of source into target, recursively, for entries present in both. */
    public static void copyAll(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target);
    /** Moves every comment kind of the entry at from to the entry at to, merging (both must exist). */
    public static void move(@NotNull CommentedConfig config, @NotNull List<String> from, @NotNull List<String> to);
    public static @Nullable String getComment(@NotNull UnmodifiableCommentedConfig config, @NotNull List<String> path, @NotNull CommentTarget node, @NotNull CommentPosition position);
    public static @Nullable String setComment(@NotNull CommentedConfig config, @NotNull List<String> path, @NotNull CommentTarget node, @NotNull CommentPosition position, @Nullable String comment);
    // + String-path overloads ("a.b.c")
}
```

- C1. `copyAll` copie l'en-tête, les commentaires avant la clé et les six positions de la mise en
  page de chaque section, avec les lignes vides et les pieds, ainsi que les commentaires par élément
  de liste et leur empreinte (L9). Une liste de sections (liste de tables en YAML, `[[array]]` en
  TOML) est parcourue élément par élément quand les deux listes ont la même taille.
- C2. `copyAll` ne crée aucune entrée et ne remplace aucune valeur dans la cible.
- C3. Si la source ou la cible n'a pas de mise en page (`getCommentLayout() == null`), seuls les
  commentaires avant la clé et l'en-tête sont copiés, sans erreur.
- C4. `copyAll` et `move` **fusionnent** : un commentaire absent de la source (ou `null`) laisse
  celui de la cible intact, pour toutes les sortes — en-tête, avant la clé, les six positions, pied,
  lignes vides et commentaires par élément. C'est l'usage de NTConfig, qui reconstruit une
  configuration portant déjà les commentaires d'un schéma puis dépose ceux du fichier de
  l'utilisateur. `copyAll(c, c)` et `copyAll(c.unmodifiable(), c)` sont sans effet de bord : la
  source et la cible égales ne font rien.
- C5. `move` exige que les deux entrées existent, sinon `IllegalArgumentException`. `setComment`
  ne crée jamais les sections intermédiaires du chemin, et un commentaire vide sur `(KEY, BEFORE)`
  supprime le commentaire avant la clé comme les autres positions.

## 5. Compatibilité (FR-023)

Seulement des ajouts : interfaces, énumérations et classe nouvelles, et méthodes par défaut dans
`UnmodifiableCommentedConfig` et `CommentedConfig`. japicmp, contre la dernière release publiée,
doit passer sans exclusion nouvelle. Une implémentation tierce compile sans changement et rend
`null` pour la mise en page.

## 6. Tests de contrat

- Une implémentation tierce minimale de `CommentedConfig`, écrite pour le test et sans
  `getCommentLayout`, compile ; `ConfigComments.copyAll` vers elle copie les commentaires avant la
  clé.
- Chaque implémentation et enveloppe de `core` (liste dans [plan.md](../plan.md)) rend une mise en
  page qui reflète les écritures faites par une autre vue sur la même configuration.
- La mise en page est publiée une seule fois, et ses écritures sont sûres quand la configuration
  l'est : `SynchronizedConfig` rend un délégué qui tient son moniteur racine, `StampedConfig`
  publie la sienne par `AtomicReference`, et la mise en page d'un accumulateur est copiée dans des
  maps concurrentes au `replaceContentBy` (`CommentLayoutConcurrencyTest`).
- Les six positions sont indépendantes deux à deux : écrire l'une ne change pas les cinq autres.
- Une position écrite en TOML puis relue revient dans la position jumelle documentée (§ 3, L5).
- `remove`, `clear` et `clearComments` suivent L2.
- Commentaires par élément : rangés puis relus avec la même liste, ils reviennent par index (L8) ;
  une fois la liste modifiée (taille ou élément), l'écriture les replie au-dessus de la clé sans en
  perdre aucun ; `copyAll` les copie avec leur empreinte et la cible écrit toujours par élément
  (L9).
