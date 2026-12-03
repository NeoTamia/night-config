# Contrat : règles de lecture et d'écriture des commentaires (YAML et TOML)

**Exigences** : FR-001 à FR-015 · **Décisions** : [research.md](../research.md) R3 à R7 ·
**Modèle** : [data-model.md](../data-model.md) § 4 à § 6

## 1. Corpus de référence

Les fichiers vivent dans `test-shared/src/main/resources/comments/` (lisibles par les modules `yaml`,
`toml` et `test-multiple`). Chaque cas existe en YAML et en TOML, sauf `toml-merge.*`, propre à TOML :

| Fichier | Contenu |
|---|---|
| `header.*` | en-tête + ligne vide + clé commentée (Q4). Le cas inverse, un bloc collé à la première clé sans ligne vide, ouvre `above-inline.*` : c'est un commentaire avant la clé |
| `above-inline.*` | le fichier commence par un bloc collé à la première clé (sans ligne vide, donc pas un en-tête) ; commentaires avant la clé et en fin de ligne, sur des clés simples et des sections, multi-lignes, avec `#` et espaces intérieures |
| `key-value-positions.*` | les six positions du modèle sur une même entrée : avant la clé, en fin de ligne de la clé, après la clé, avant la valeur, en fin de ligne de la valeur, après la valeur (Q1) ; en TOML, le fichier attendu montre la fusion des positions jumelles |
| `footers.*` | pieds de sections imbriquées (2 niveaux), pied de racine (fin de fichier), section dont le pied suit des sous-sections |
| `blank-lines.*` | lignes vides entre entrées, entre groupes, avant un pied (Q3, répondue) |
| `lists.*` | listes multi-lignes avec commentaires d'éléments (au-dessus, en fin de ligne), listes inchangées ; le fichier attendu YAML garde les commentaires **par élément**, avec la mise en page du moteur (`- # …`, valeur sur la ligne suivante) ; le fichier attendu TOML les replie au-dessus de la ligne de la clé, liste en ligne (Q2, répondue, R3) |
| `lists-changed.*` | même fichier que `lists.*`, lu puis modifié par programme (un élément ajouté, un retiré) avant l'écriture ; le fichier attendu YAML replie tous les commentaires d'éléments au-dessus du premier élément, dans l'ordre du fichier, les commentaires de fin de ligne en lignes de bloc ; le fichier attendu TOML est celui de `lists.*` (Q2, repli) |
| `multiline-values.*` | blocs YAML `\|`, chaînes multi-lignes TOML et listes multi-lignes suivies d'un commentaire de fin de ligne |
| `inline-collections.*` | `{a: 1} # …`, `[1, 2] # …` ; commentaires à l'intérieur (non conservés, documenté) |
| `toml-merge.*` | TOML seulement : les positions que TOML ne distingue pas : `key = value # …`, `[table] # …`, commentaires après une entrée séparés ou non par une ligne vide ([data-model.md](../data-model.md) § 6) |

Pour chaque fichier `X.<ext>` (`yaml` ou `toml`), `X.expected.<ext>` est le résultat attendu de la lecture suivie de l'écriture.
Il est identique à `X` sauf pour la mise en page que l'écrivain impose déjà aujourd'hui (indentation,
guillemets, style des collections) et pour les positions que le format ne peut pas porter (§ 3, § 4).
Quand un fichier attendu doit expliquer une différence, il le fait en tête, avec des lignes préfixées
par `#| ` ; `CommentCorpus.expected` les retire avant la comparaison, si bien qu'elles ne font jamais
partie du texte attendu de l'écrivain.

## 2. Assertions sur le corpus (SC-001 à SC-003)

Pour chaque format et chaque fichier :
1. `écrire(lire(X)) == X.expected`, comparé caractère par caractère. Les cas `*-changed.*` font
   exception : leur fichier d'entrée est celui d'un autre cas, et c'est le test qui modifie la liste
   avant d'écrire ; ils ne sont comparés qu'à l'assertion 2 ;
2. `écrire(lire(X.expected)) == X.expected` (stabilité, FR-013), y compris pour les cas
   `*-changed.*` : le repli s'écrit au-dessus de la clé, donc il est relu comme le commentaire avant
   la clé et la seconde écriture est identique ;
3. chaque commentaire de `X` est présent dans le résultat, avec la même position : vérification par
   l'API (contrat comment-layout-api). Les commentaires d'éléments de liste font exception, par
   décision (Q2) : en YAML ils reviennent par index tant que la liste n'a pas changé, mais dans la
   mise en page du moteur (`- # …`), pas dans celle du fichier ; quand la liste a changé
   (`lists-changed.*`), et toujours en TOML, ils reviennent au-dessus de la clé de l'entrée. Seul
   leur texte est vérifié, jamais leur mise en page d'origine ;
4. l'en-tête apparaît une seule fois.

## 3. YAML : correspondance avec SnakeYAML Engine

| Position | Lecture | Écriture (événements produits par `YamlWriter`) |
|---|---|---|
| En-tête | `BLOCK` en tête de la première clé, avant le premier `BLANK_LINE` | `CommentEvent(BLOCK)` avant la première clé, puis `CommentEvent(BLANK_LINE)` |
| Avant la clé | `blockComments` de la clé, hors en-tête, lignes vides et pied | `CommentEvent(BLOCK)` avant le `ScalarEvent` de la clé |
| En fin de ligne de la clé | `inLineComments` du nœud de la clé (`server: # …`) | `CommentEvent(IN_LINE)` après le `ScalarEvent` de la clé |
| Après la clé | `endComments` du nœud de la clé | `CommentEvent(BLOCK)` après le `ScalarEvent` de la clé |
| Avant la valeur | `blockComments` du nœud de la valeur, plus les commentaires des éléments d'une séquence repliés ici quand la liste a changé (Q2, R3) | `CommentEvent(BLOCK)` après le `ScalarEvent` de la clé, avant le nœud de la valeur |
| En fin de ligne de la valeur | `inLineComments` du nœud de la valeur (`port: 80 # …`) | `CommentEvent(IN_LINE)` après le `ScalarEvent` de la valeur |
| Après la valeur | `endComments` du nœud de la valeur | `CommentEvent(BLOCK)` après le `ScalarEvent` de la valeur |
| Au-dessus d'un élément de liste (Q2) | `blockComments` du nœud de l'**élément**, rangés par index | `CommentEvent(BLOCK)` avant le `ScalarEvent` de l'élément, si l'empreinte de la liste correspond ; le moteur écrit `- # …` et la valeur à la ligne suivante |
| En fin de ligne d'un élément de liste (Q2) | `inLineComments` du nœud de l'**élément**, rangés par index | `CommentEvent(IN_LINE)` après le `ScalarEvent` de l'élément, sous la même condition |
| Lignes vides (Q3) | nombre de `BLANK_LINE` dans les `blockComments` | autant de `CommentEvent(BLANK_LINE)` |
| Pied | lignes dont la colonne est celle des clés de la section, prises dans les `blockComments` de la clé suivante de niveau supérieur ou dans les `endComments` de la racine | `CommentEvent(BLOCK)` juste avant le `MappingEndEvent` de la section |

Un `IN_LINE` posé sur une valeur que l'écrivain n'écrit pas sur la ligne de la valeur — une
collection, écrite en bloc — est écrit en `CommentEvent(IN_LINE)` après le `ScalarEvent` de la
**clé** : le commentaire reste sur la ligne de la clé, et il est relu à la position « en fin de ligne
de la clé » (FR-005, E2). Les positions `(VALUE, *)` ne sont pas écrites pour une entrée dont la
valeur est une section.

Quand la liste lue a changé (empreinte différente), les commentaires par élément sont écrits en
`CommentEvent(BLOCK)` **au-dessus de la clé** de l'entrée, à la suite de son commentaire avant la
clé, dans l'ordre du fichier, ceux de fin de ligne devenant des lignes de bloc : c'est le repli, et
rien n'est perdu (Q2, R3). Écrire au-dessus du premier élément ne conviendrait pas : le moteur
rattache ces lignes à l'élément 0, et la seconde écriture différerait (FR-013). La mise en page des
commentaires par élément d'une liste inchangée est celle du moteur (`- # …`, valeur sur la ligne
suivante) ; celle du fichier d'origine n'est pas retrouvée, et c'est accepté.

## 4. TOML : trois places pour six positions

| Position du modèle | Lecture | Écriture | Relecture |
|---|---|---|---|
| En-tête | bloc en tête suivi d'une ligne vide (`parseHeaderComment`) ; plus attribué à la première entrée | inchangé | en-tête |
| Avant la clé | lignes `#` collées avant `key =` ou `[table]` | au-dessus de la ligne | avant la clé |
| Avant la valeur | mêmes lignes (TOML ne les sépare pas) | au-dessus de la ligne, après celles de la clé | **fusionnée** avec avant la clé |
| En fin de ligne de la clé | `#` après `]` d'un en-tête de table | ` # texte` après l'en-tête de table | en fin de ligne de la clé |
| En fin de ligne de la valeur | `#` après la valeur sur la même ligne | ` # texte` après la valeur quand l'écrivain l'écrit sur cette ligne (`x = [1, 2]`) ; sur la ligne de l'en-tête (`[t] # …`) quand la valeur devient une table | en fin de ligne de la valeur, ou de la clé pour une table |
| Après la clé / après la valeur | lignes `#` après l'entrée et **séparées** de la suivante par une ligne vide | après l'entrée, une ligne vide avant l'entrée suivante | pied de table, ou après la clé / la valeur selon la place |
| Pied d'une table | lignes `#` après la dernière entrée, séparées de l'en-tête suivant par une ligne vide | après la dernière entrée simple, puis une ligne vide obligatoire avant l'en-tête suivant | pied de table |
| Pied d'une table qui a des sous-tables | aucune place propre | au-dessus du premier en-tête de sous-table, à son indentation | commentaire avant la clé de cette sous-table (limite du format) |
| Fin de fichier | lignes `#` restantes à la fin | après toutes les tables | pied de la dernière table : la racine n'a qu'un pied, celui qui suit sa dernière entrée simple, avant la première table |
| Lignes vides (Q3) | lignes vides comptées avant l'entrée ou le bloc de commentaires | même nombre de lignes vides | idem |
| Élément de liste | `#` au-dessus d'un élément ou après sa virgule, dans une liste multi-ligne : lu, mais **replié** dans les commentaires « avant » de l'entrée (aucune lecture par élément) | au-dessus de la ligne de la clé, la liste gardant sa forme en ligne (`x = [1, 2]`) | avant la valeur, puis avant la clé (Q2, décision TOML inchangée) |

Un commentaire de fin de ligne posé sur une valeur qui n'est pas un scalaire reste sur la ligne de
la valeur quand l'écrivain l'y écrit — les listes TOML restent en ligne — et passe sur la ligne de
l'en-tête quand la valeur devient une `[table]`. Il est donc toujours relu en fin de ligne, de la
valeur ou de la clé (FR-005, E2) ; rien n'est replié au-dessus de la ligne, sauf les commentaires
d'éléments de liste, qui n'ont pas de place à eux en TOML.

Les positions que TOML **ne peut pas** porter, et qui ne survivent qu'en YAML, sont listées dans
[data-model.md](../data-model.md) § 6 : avant la valeur face à avant la clé, en fin de ligne de la clé
face à en fin de ligne de la valeur, après la clé face à après la valeur.

## 5. Hors règles

- Commentaires à l'intérieur d'une table en ligne ou d'une collection en ligne : ni lus, ni écrits.
- HOCON et JSON : inchangés (FR-024).
