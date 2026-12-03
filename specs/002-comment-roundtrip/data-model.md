# Modèle de données : commentaires conservés

**Spec** : [spec.md](spec.md) · **Contrat** : [contracts/comment-layout-api.md](contracts/comment-layout-api.md)

Rien n'est persisté hors des fichiers de configuration. Les entités sont des types en mémoire.

## 1. Positions de commentaire

Le modèle est celui de BoostedYAML (Q1, répondue) : une place — **avant**, **en fin de ligne**,
**après** — croisée avec un nœud — **clé** ou **valeur**. Six positions par entrée, plus les lignes
vides, le pied de section et l'en-tête.

| Position | Porteur | Stockage | Existant ? |
|---|---|---|---|
| En-tête | configuration racine | `getHeaderComment` / `setHeaderComment` | oui (fork) |
| Avant la clé | section parente, clé de l'entrée | `commentMap` via `getComment` / `setComment` | oui (origine) |
| En fin de ligne de la clé | section parente, clé de l'entrée | `CommentLayout.inlineKey` | nouveau |
| Après la clé | section parente, clé de l'entrée | `CommentLayout.afterKey` | nouveau |
| Avant la valeur | section parente, clé de l'entrée | `CommentLayout.beforeValue` | nouveau |
| En fin de ligne de la valeur | section parente, clé de l'entrée | `CommentLayout.inlineValue` | nouveau |
| Après la valeur | section parente, clé de l'entrée | `CommentLayout.afterValue` | nouveau |
| Lignes vides avant une entrée (Q3) | section parente, clé de l'entrée | `CommentLayout.blankLinesBefore` | nouveau |
| Pied de section | la section elle-même | `CommentLayout.footer` | nouveau |
| Lignes vides avant le pied (Q3) | la section elle-même | `CommentLayout.blankLinesBeforeFooter` | nouveau |

Le pied de la configuration racine est la **fin du fichier**. Les commentaires des éléments de liste
ne sont pas une position à part : ils tombent dans « avant la valeur » (§ 3).

## 2. `CommentLayout` (une par section)

| Champ | Type | Règles |
|---|---|---|
| `inlineKey` | clé directe → texte | une seule ligne ; `null` ou vide revient à supprimer |
| `afterKey` | clé directe → texte | multi-ligne, lignes séparées par `\n` |
| `beforeValue` | clé directe → texte | multi-ligne ; c'est là que vont les commentaires d'éléments de liste (Q2) |
| `inlineValue` | clé directe → texte | une seule ligne |
| `afterValue` | clé directe → texte | multi-ligne |
| `blankLinesBefore` | clé directe → entier | ≥ 0 ; 0 n'est pas stocké |
| `footer` | texte | multi-ligne ; `null` ou vide revient à supprimer |
| `blankLinesBeforeFooter` | entier | ≥ 0 |

Cycle de vie :
- une entrée supprimée (`remove`, `clear`) perd ses données de mise en page ;
- `clearComments()` vide aussi la mise en page ;
- remplacer la valeur d'une entrée (`set`) garde la mise en page, y compris `beforeValue` : les
  commentaires appartiennent à l'entrée, pas à la valeur (c'est le comportement mesuré de
  BoostedYAML, [research.md](research.md) R3) ;
- une sous-section créée par `createSubConfig()` a sa propre `CommentLayout`, vide ;
- les positions de valeur ne sont écrites que si la valeur est un scalaire ou une collection (FR-005).

## 3. Éléments de liste (Q2, en attente de confirmation)

**Recommandation, suivie par le plan** : faire comme BoostedYAML. Aucun type dédié. À la lecture, les
commentaires des nœuds d'éléments d'une séquence sont repliés dans `beforeValue` de l'entrée, dans
l'ordre du fichier : ils s'écrivent donc au-dessus du premier élément, et ils suivent l'entrée quand
la liste change. La distinction fin de ligne / bloc et l'index de l'élément sont perdus, le texte est
conservé ([research.md](research.md) R3, avec les citations du code de BoostedYAML).

**Si l'alternative est retenue** (une position par élément, valable seulement tant que la liste lue
n'a pas changé) : `CommentLayout` gagne `listComments`, de clé directe → `ListComments`, avec
`above` (index → texte), `inline` (index → texte) et `fingerprint` (taille + `hashCode` de chaque
élément au moment de la lecture). À l'écriture, les commentaires ne sont écrits que si la liste
courante a la même empreinte ; sinon ils sont ignorés, jamais transférés à un autre élément.

Dans les deux cas, les listes de sections (liste de tables en YAML, `[[array]]` en TOML) ne sont pas
concernées : leurs éléments sont des sections, qui ont leur propre mise en page.

## 4. Règles d'attribution à la lecture (communes aux deux formats)

1. Un bloc en tête de fichier suivi d'une ligne vide est l'**en-tête** ; sinon il appartient à la
   première entrée (Q4, répondue).
2. Un commentaire sur la même ligne qu'une valeur ou qu'un en-tête de section est « en fin de ligne » :
   de la **valeur** pour `key = value # …` et `port: 80 # …`, de la **clé** pour `[table] # …` et
   `server: # …` (c'est là que les deux formats le rangent, research R4 et R6).
3. Les lignes de commentaire placées après la dernière entrée d'une section forment son **pied**.
   Elles ne remplissent donc pas « après la valeur » de cette dernière entrée : c'est la même place
   dans le fichier, et le pied l'emporte, pour rester réécrivable quand la section est vidée. En YAML,
   l'indentation désigne la section. En TOML, seule la partie séparée de l'en-tête de table suivant
   par une ligne vide est un pied ; la partie collée est au-dessus de la table suivante (research R6).
4. Tout autre commentaire est le commentaire **avant la clé** de l'entrée qui le suit (FR-004).
5. Les commentaires des éléments d'une liste sont repliés dans **avant la valeur** de l'entrée (§ 3).
6. Les lignes vides avant un bloc (commentaire et entrée) sont comptées dans `blankLinesBefore`
   (Q3, répondue).

## 5. Texte d'un commentaire

- Le marqueur (`#`) et **une** espace qui le suit sont retirés ; le reste est conservé tel quel, y
  compris les espaces intérieures (FR-012). Les espaces en fin de ligne sont retirées.
- À l'écriture : `#`, une espace, puis le texte. Une ligne vide du texte s'écrit `#`.
- TOML : les caractères de contrôle restent refusés (règle actuelle de `TomlParser.setComment`).

## 6. Correspondance TOML : trois places physiques pour six positions

TOML n'a **pas** de nœud de clé distinct du nœud de valeur : `key = value` est une seule ligne, et
`[table]` n'a pas de valeur. Les deux positions jumelles d'une même place physique sont donc
**écrites l'une après l'autre, sans perte de texte**, et **relues fusionnées**.

| Place physique | Positions du modèle | Écriture | Relecture |
|---|---|---|---|
| lignes au-dessus de `key =` ou `[table]` | avant la clé + avant la valeur | lignes de la clé, puis lignes de la valeur | avant la clé (la séparation est perdue) |
| ` # …` en fin de ligne | en fin de ligne de la clé + en fin de ligne de la valeur | clé puis valeur sur la même ligne, séparées par une espace | en fin de ligne de la valeur (entrée simple), en fin de ligne de la clé (`[table] # …`) |
| lignes après l'entrée | après la clé + après la valeur + pied de section | clé puis valeur, suivies d'une ligne vide si une entrée suit | pied de section, ou avant la clé de l'entrée suivante si la ligne vide manque |

Ce que TOML **ne peut pas** porter, et que seul YAML distingue :

- **avant la valeur** séparé de **avant la clé** : les deux sont au-dessus de la ligne ;
- **en fin de ligne de la clé** séparé de **en fin de ligne de la valeur** : une seule ligne, un seul
  `#` ; `key = value # …` ne permet pas de commentaire entre la clé et la valeur ;
- **après la clé** séparé de **après la valeur** : mêmes lignes, après l'entrée.

Conséquences pour une configuration lue en YAML puis écrite en TOML : les positions jumelles sont
conservées en texte, écrites dans l'ordre clé puis valeur, et la relecture du TOML les rend en une
seule position. Une seconde écriture TOML est identique à la première (FR-013) ; c'est la position,
pas le texte, qui se simplifie. Une configuration lue en TOML puis écrite en YAML ne gagne pas de
position : les positions vides restent vides.
