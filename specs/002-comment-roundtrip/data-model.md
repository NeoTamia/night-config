# Modèle de données : commentaires conservés

**Spec** : [spec.md](spec.md) · **Contrat** : [contracts/comment-layout-api.md](contracts/comment-layout-api.md)

Rien n'est persisté hors des fichiers de configuration. Les entités sont des types en mémoire.

## 1. Sortes de commentaires

| Sorte | Porteur | Stockage | Existant ? |
|---|---|---|---|
| En-tête | configuration racine | `getHeaderComment` / `setHeaderComment` | oui (fork) |
| Au-dessus d'une entrée | section parente, clé de l'entrée | `commentMap` via `getComment` / `setComment` | oui (origine) |
| Fin de ligne d'une entrée | section parente, clé de l'entrée | `CommentLayout.inline` | nouveau |
| Lignes vides avant une entrée (Q3) | section parente, clé de l'entrée | `CommentLayout.blankLinesBefore` | nouveau |
| Pied de section | la section elle-même | `CommentLayout.footer` | nouveau |
| Lignes vides avant le pied (Q3) | la section elle-même | `CommentLayout.blankLinesBeforeFooter` | nouveau |
| Élément de liste (Q2) | section parente, clé de la liste | `CommentLayout.listComments` | nouveau |

Le pied de la configuration racine est la **fin du fichier**.

## 2. `CommentLayout` (une par section)

| Champ | Type | Règles |
|---|---|---|
| `inline` | clé directe → texte | texte non vide, sans fin de ligne (une seule ligne) ; `null` ou vide revient à supprimer |
| `blankLinesBefore` | clé directe → entier | ≥ 0 ; 0 n'est pas stocké |
| `footer` | texte, éventuellement multi-ligne | lignes séparées par `\n` ; `null` ou vide revient à supprimer |
| `blankLinesBeforeFooter` | entier | ≥ 0 |
| `listComments` | clé directe → `ListComments` | uniquement pour une entrée dont la valeur est une `List` de valeurs non-sections |

Cycle de vie :
- une entrée supprimée (`remove`, `clear`) perd ses données de mise en page ;
- `clearComments()` vide aussi la mise en page ;
- remplacer la valeur d'une entrée (`set`) garde la mise en page, sauf `listComments`, que
  l'empreinte invalide à l'écriture (§ 3) ;
- une sous-section créée par `createSubConfig()` a sa propre `CommentLayout`, vide.

## 3. `ListComments` (provisoire, Q2)

| Champ | Type | Règles |
|---|---|---|
| `above` | index → texte | index de 0 à `size - 1` |
| `inline` | index → texte | une seule ligne |
| `fingerprint` | taille + `hashCode` de chaque élément, au moment de la lecture | sert seulement à décider si les commentaires s'appliquent encore |

**Validité** : à l'écriture, les commentaires ne sont écrits que si la liste courante a la même
empreinte que la liste lue. Sinon, aucun commentaire d'élément n'est écrit. Les données restent
stockées, mais elles sont ignorées.

## 4. Règles d'attribution à la lecture (communes aux deux formats)

1. Un bloc en tête de fichier suivi d'une ligne vide est l'**en-tête** ; sinon il appartient à la
   première entrée (provisoire, Q4).
2. Un commentaire sur la même ligne qu'une valeur ou qu'un en-tête de section est le commentaire de
   **fin de ligne** de cette entrée.
3. Les lignes de commentaire placées après la dernière entrée d'une section forment son **pied**.
   En YAML, l'indentation désigne la section. En TOML, seule la partie séparée de l'en-tête de table
   suivant par une ligne vide est un pied ; la partie collée est au-dessus de la table suivante
   (research R6).
4. Tout autre commentaire est le commentaire **au-dessus** de l'entrée qui le suit (FR-004).
5. Les lignes vides avant un bloc (commentaire et entrée) sont comptées dans `blankLinesBefore`
   (provisoire, Q3).

## 5. Texte d'un commentaire

- Le marqueur (`#`) et **une** espace qui le suit sont retirés ; le reste est conservé tel quel, y
  compris les espaces intérieures (FR-012). Les espaces en fin de ligne sont retirées.
- À l'écriture : `#`, une espace, puis le texte. Une ligne vide du texte s'écrit `#`.
- TOML : les caractères de contrôle restent refusés (règle actuelle de `TomlParser.setComment`).
