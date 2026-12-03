# Contrat : API des commentaires conservés

**Module** : `core` · **Paquet** : `re.neotamia.nightconfig.core`
**Consommateur principal** : NTConfig (réécriture et migrations)
**Exigences** : FR-020 à FR-024 · **Décisions** : [research.md](../research.md) R1 à R3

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
public enum CommentNode { KEY, VALUE }
```

Les six positions de FR-001 sont donc les six couples `(CommentNode, CommentPosition)`. « Avant la
clé » n'est pas dans la mise en page : c'est le commentaire de `getComment` (§ 1).

```java
public interface UnmodifiableCommentLayout {
    /** Comment of the entry key at the given node and position, or null. */
    @Nullable String getComment(@NotNull String key, @NotNull CommentNode node, @NotNull CommentPosition position);
    /** Number of blank lines before the direct entry key (its comment included). */
    int getBlankLinesBefore(@NotNull String key);
    /** Comments after the last entry of this section; for the root, the end of the file. */
    @Nullable String getFooterComment();
    int getBlankLinesBeforeFooter();
    /** True if nothing is stored. */
    boolean isEmpty();
}

public interface CommentLayout extends UnmodifiableCommentLayout {
    /** null or empty removes; returns the previous value. */
    @Nullable String setComment(@NotNull String key, @NotNull CommentNode node, @NotNull CommentPosition position, @Nullable String comment);
    void setBlankLinesBefore(@NotNull String key, int count);   // count >= 0
    @Nullable String setFooterComment(@Nullable String comment);
    void setBlankLinesBeforeFooter(int count);
    /** Removes everything stored for the direct entry key. */
    void removeEntry(@NotNull String key);
    void clear();
}
```

`UnmodifiableListComments` / `ListComments` sont ajoutés **seulement si Q2 retient l'alternative**
(une position par élément) : `getAbove(int)`, `getInline(int)`, `setAbove(int, String)`,
`setInline(int, String)`, `size()`, `capture(List<?> readList)`, `appliesTo(List<?> currentList)`.
La recommandation suivie par le plan n'en a pas besoin ([data-model.md](../data-model.md) § 3).

Règles :
- L1. Les clés sont celles des entrées **directes** de la section. Le chemin complet passe par
  `ConfigComments` (§ 4).
- L2. `CommentedConfig.remove(path)` et `clear()` retirent la mise en page des entrées supprimées.
  `clearComments()` vide aussi la mise en page, récursivement, comme pour les commentaires avant la
  clé.
- L3. Un commentaire de fin de ligne (`INLINE`, clé ou valeur) contenant un saut de ligne est refusé
  avec `IllegalArgumentException`. Les positions `BEFORE` et `AFTER` acceptent plusieurs lignes.
- L4. Les positions `(VALUE, *)` ne sont écrites par les écrivains que si la valeur de l'entrée est un
  scalaire ou une collection (FR-005) ; les stocker reste permis.
- L5. Dans un format qui ne distingue pas la clé de la valeur (TOML), deux positions jumelles de la
  même place physique sont écrites l'une après l'autre, dans l'ordre clé puis valeur, et relues
  fusionnées ([data-model.md](../data-model.md) § 6).

## 4. `ConfigComments` (fichier nouveau, classe utilitaire)

```java
public final class ConfigComments {
    /** Copies every comment kind of source into target, recursively, for entries present in both. */
    public static void copyAll(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target);
    /** Moves every comment kind of the entry at from to the entry at to (both must exist in config). */
    public static void move(@NotNull CommentedConfig config, @NotNull List<String> from, @NotNull List<String> to);
    public static @Nullable String getComment(@NotNull UnmodifiableCommentedConfig config, @NotNull List<String> path, @NotNull CommentNode node, @NotNull CommentPosition position);
    public static @Nullable String setComment(@NotNull CommentedConfig config, @NotNull List<String> path, @NotNull CommentNode node, @NotNull CommentPosition position, @Nullable String comment);
    // + String-path overloads ("a.b.c")
}
```

- C1. `copyAll` copie l'en-tête, les commentaires avant la clé et les six positions de la mise en
  page de chaque section, avec les lignes vides et les pieds.
- C2. `copyAll` ne crée aucune entrée et ne remplace aucune valeur dans la cible.
- C3. Si la source ou la cible n'a pas de mise en page (`getCommentLayout() == null`), seuls les
  commentaires avant la clé et l'en-tête sont copiés, sans erreur.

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
- Les six positions sont indépendantes deux à deux : écrire l'une ne change pas les cinq autres.
- Une position écrite en TOML puis relue revient dans la position jumelle documentée (§ 3, L5).
- `remove`, `clear` et `clearComments` suivent L2.
