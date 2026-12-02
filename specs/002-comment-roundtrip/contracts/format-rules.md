# Contrat : règles de lecture et d'écriture des commentaires (YAML et TOML)

**Exigences** : FR-001 à FR-015 · **Décisions** : [research.md](../research.md) R4 à R7 ·
**Modèle** : [data-model.md](../data-model.md) § 4 et § 5

## 1. Corpus de référence

Les fichiers vivent dans `test-shared/src/main/resources/comments/` (lisibles par les modules `yaml`,
`toml` et `test-multiple`). Chaque cas existe en YAML et en TOML :

| Fichier | Contenu |
|---|---|
| `header.*` | en-tête + ligne vide + clé commentée ; puis bloc collé à la première clé, sans ligne vide |
| `above-inline.*` | commentaires au-dessus et en fin de ligne, sur des clés simples et des sections, multi-lignes, avec `#` et espaces intérieures |
| `footers.*` | pieds de sections imbriquées (2 niveaux), pied de racine (fin de fichier), section dont le pied suit des sous-sections |
| `blank-lines.*` | lignes vides entre entrées, entre groupes, avant un pied (Q3) |
| `lists.*` | listes multi-lignes avec commentaires d'éléments au-dessus et en fin de ligne (Q2) |
| `multiline-values.*` | blocs YAML `|`, chaînes multi-lignes TOML et listes multi-lignes suivies d'un commentaire de fin de ligne |
| `inline-collections.*` | `{a: 1} # …`, `[1, 2] # …` ; commentaires à l'intérieur (non conservés, documenté) |

Pour chaque fichier `X`, `X.expected` est le résultat attendu de la lecture suivie de l'écriture.
Il est identique à `X` sauf pour la mise en page que l'écrivain impose déjà aujourd'hui (indentation,
guillemets). Ces différences sont listées en tête de chaque fichier attendu.

## 2. Assertions sur le corpus (SC-001 à SC-003)

Pour chaque format et chaque fichier :
1. `écrire(lire(X)) == X.expected`, comparé caractère par caractère ;
2. `écrire(lire(X.expected)) == X.expected` (stabilité, FR-013) ;
3. chaque commentaire de `X` est présent dans le résultat, avec la même sorte : vérification par
   l'API (contrat comment-layout-api) ;
4. l'en-tête apparaît une seule fois.

## 3. YAML : correspondance avec SnakeYAML Engine

| Sorte | Lecture | Écriture (événements produits par `YamlWriter`) |
|---|---|---|
| En-tête | `BLOCK` en tête de la première clé, avant le premier `BLANK_LINE` | `CommentEvent(BLOCK)` avant la première clé, puis `CommentEvent(BLANK_LINE)` |
| Au-dessus | reste des `blockComments` de la clé | `CommentEvent(BLOCK)` avant le `ScalarEvent` de la clé |
| Lignes vides (Q3) | nombre de `BLANK_LINE` dans les `blockComments` | autant de `CommentEvent(BLANK_LINE)` |
| Fin de ligne, valeur simple | `inLineComments` du nœud valeur | `CommentEvent(IN_LINE)` après le `ScalarEvent` de la valeur |
| Fin de ligne, section ou liste | `inLineComments` du nœud clé | `CommentEvent(IN_LINE)` après le `ScalarEvent` de la clé |
| Pied | lignes dont la colonne est celle des clés de la section, prises dans les `blockComments` de la clé suivante de niveau supérieur ou dans les `endComments` de la racine | `CommentEvent(BLOCK)` juste avant le `MappingEndEvent` de la section |
| Élément de liste (Q2) | `blockComments` et `inLineComments` du nœud élément | `CommentEvent(BLOCK)` avant l'élément et `CommentEvent(IN_LINE)` après lui, si l'empreinte correspond |

## 4. TOML

| Sorte | Lecture | Écriture |
|---|---|---|
| En-tête | bloc en tête suivi d'une ligne vide (`parseHeaderComment`) ; plus attribué à la première entrée | inchangé |
| Au-dessus | lignes `#` collées avant `key =` ou `[table]` | inchangé |
| Fin de ligne | `#` après la valeur ou après `]` d'un en-tête de table, sur la même ligne | ` # texte` après la valeur ou l'en-tête |
| Lignes vides (Q3) | lignes vides comptées avant l'entrée ou le bloc de commentaires | même nombre de lignes vides |
| Pied d'une table | lignes `#` après la dernière entrée, séparées de l'en-tête suivant par une ligne vide | après la dernière entrée simple, puis une ligne vide obligatoire avant l'en-tête suivant |
| Fin de fichier | lignes `#` restantes à la fin | après toutes les tables |
| Élément de liste (Q2) | `#` au-dessus d'un élément ou après sa virgule, dans une liste multi-ligne | liste écrite sur plusieurs lignes si un commentaire d'élément s'applique |

## 5. Hors règles

- Commentaires à l'intérieur d'une table en ligne ou d'une collection en ligne : ni lus, ni écrits.
- HOCON et JSON : inchangés (FR-024).
