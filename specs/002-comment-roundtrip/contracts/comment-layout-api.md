# Contrat : API des commentaires conservés

**Module** : `core` · **Paquet** : `re.neotamia.nightconfig.core`
**Consommateur principal** : NTConfig (réécriture et migrations)
**Exigences** : FR-020 à FR-024 · **Décisions** : [research.md](../research.md) R1 à R3

Les annotations sont celles de `org.jetbrains.annotations`. Les signatures font foi ; les noms de
paramètres et la Javadoc peuvent être précisés à l'implémentation.

## 1. Inchangé (FR-020)

`getComment`, `setComment`, `removeComment`, `containsComment`, `commentMap`, `getComments`,
`putAllComments`, `clearComments` (sauf pour la mise en page, voir § 3), `getHeaderComment`,
`setHeaderComment` et `removeHeaderComment` gardent leur signature et leur sens. Le commentaire
d'une entrée est son commentaire **au-dessus**.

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

```java
public interface UnmodifiableCommentLayout {
    /** End-of-line comment of the direct entry key, or null. */
    @Nullable String getInlineComment(@NotNull String key);
    /** Number of blank lines before the direct entry key (its comment included). */
    int getBlankLinesBefore(@NotNull String key);
    /** Comments after the last entry of this section; for the root, the end of the file. */
    @Nullable String getFooterComment();
    int getBlankLinesBeforeFooter();
    /** Comments of the items of the list stored at the direct entry key, or null. */
    @Nullable UnmodifiableListComments getListComments(@NotNull String key);
    /** True if nothing is stored. */
    boolean isEmpty();
}

public interface CommentLayout extends UnmodifiableCommentLayout {
    @Nullable String setInlineComment(@NotNull String key, @Nullable String comment); // null/empty removes
    void setBlankLinesBefore(@NotNull String key, int count);                          // count >= 0
    @Nullable String setFooterComment(@Nullable String comment);                       // null/empty removes
    void setBlankLinesBeforeFooter(int count);
    @NotNull ListComments getOrCreateListComments(@NotNull String key);
    void removeListComments(@NotNull String key);
    /** Removes everything stored for the direct entry key. */
    void removeEntry(@NotNull String key);
    void clear();
}
```

`UnmodifiableListComments` / `ListComments` (provisoire, Q2) : `getAbove(int)`, `getInline(int)`,
`setAbove(int, String)`, `setInline(int, String)`, `size()`, `capture(List<?> readList)` (enregistre
l'empreinte), `appliesTo(List<?> currentList)`.

Règles :
- L1. Les clés sont celles des entrées **directes** de la section. Le chemin complet passe par
  `ConfigComments` (§ 4).
- L2. `CommentedConfig.remove(path)` et `clear()` retirent la mise en page des entrées supprimées.
  `clearComments()` vide aussi la mise en page, récursivement, comme pour les commentaires
  au-dessus.
- L3. Un commentaire de fin de ligne contenant un saut de ligne est refusé avec
  `IllegalArgumentException`.

## 4. `ConfigComments` (fichier nouveau, classe utilitaire)

```java
public final class ConfigComments {
    /** Copies every comment kind of source into target, recursively, for entries present in both. */
    public static void copyAll(@NotNull UnmodifiableCommentedConfig source, @NotNull CommentedConfig target);
    /** Moves every comment kind of the entry at from to the entry at to (both must exist in config). */
    public static void move(@NotNull CommentedConfig config, @NotNull List<String> from, @NotNull List<String> to);
    public static @Nullable String getInlineComment(@NotNull UnmodifiableCommentedConfig config, @NotNull List<String> path);
    public static @Nullable String setInlineComment(@NotNull CommentedConfig config, @NotNull List<String> path, @Nullable String comment);
    // + String-path overloads ("a.b.c")
}
```

- C1. `copyAll` copie l'en-tête, les commentaires au-dessus, la mise en page de chaque section et
  les commentaires d'éléments de liste.
- C2. `copyAll` ne crée aucune entrée et ne remplace aucune valeur dans la cible.
- C3. Si la source ou la cible n'a pas de mise en page (`getCommentLayout() == null`), seuls les
  commentaires au-dessus et l'en-tête sont copiés, sans erreur.

## 5. Compatibilité (FR-023)

Seulement des ajouts : interfaces et classe nouvelles, et méthodes par défaut dans
`UnmodifiableCommentedConfig` et `CommentedConfig`. japicmp, contre la dernière release publiée,
doit passer sans exclusion nouvelle. Une implémentation tierce compile sans changement et rend
`null` pour la mise en page.

## 6. Tests de contrat

- Une implémentation tierce minimale de `CommentedConfig`, écrite pour le test et sans
  `getCommentLayout`, compile ; `ConfigComments.copyAll` vers elle copie les commentaires au-dessus.
- Chaque implémentation et enveloppe de `core` (liste dans [plan.md](../plan.md)) rend une mise en
  page qui reflète les écritures faites par une autre vue sur la même configuration.
- `remove`, `clear` et `clearComments` suivent L2.
