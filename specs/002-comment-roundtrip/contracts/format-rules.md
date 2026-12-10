# Contrat : règles de lecture et d'écriture des commentaires (YAML et TOML)

**Exigences** : FR-001 à FR-015 · **Décisions** : [research.md](../research.md) R3 à R7 ·
**Modèle** : [data-model.md](../data-model.md) § 4 à § 6

## 1. Corpus de référence

Les fichiers vivent dans `test-shared/src/main/resources/comments/` (lisibles par les modules `yaml`,
`toml` et `test-multiple`). Chaque cas existe en YAML et en TOML, sauf `toml-merge.*`, propre à TOML,
`list-positions.*` et `section-positions.*`, propres à YAML :

| Fichier | Contenu |
|---|---|
| `header.*` | en-tête + ligne vide + clé commentée (Q4). Le cas inverse, un bloc collé à la première clé sans ligne vide, ouvre `above-inline.*` : c'est un commentaire avant la clé |
| `above-inline.*` | le fichier commence par un bloc collé à la première clé (sans ligne vide, donc pas un en-tête) ; commentaires avant la clé et en fin de ligne, sur des clés simples et des sections, multi-lignes, avec `#` et espaces intérieures |
| `key-value-positions.*` | les six positions du modèle sur une même entrée : avant la clé, en fin de ligne de la clé, après la clé, avant la valeur, en fin de ligne de la valeur, après la valeur (Q1) ; en TOML, le fichier attendu montre la fusion des positions jumelles |
| `footers.*` | pieds de sections imbriquées (2 niveaux), pied de racine (fin de fichier : en TOML il vient après **toutes** les tables, en colonne 0), section dont le pied suit des sous-sections |
| `blank-lines.*` | lignes vides entre entrées, entre groupes, avant un pied (Q3, répondue) |
| `lists.*` | listes multi-lignes avec commentaires d'éléments (au-dessus, en fin de ligne), listes inchangées ; c'est le cas du **fichier écrit à la main** : un commentaire placé entre `items:` et le premier `- ` est lu par le moteur comme le commentaire de l'**élément 0**, pas de l'entrée, et il le reste à l'écriture (§ 3) ; le fichier attendu YAML garde les commentaires **par élément**, avec la mise en page du moteur (`- # …`, valeur sur la ligne suivante) ; le fichier attendu TOML les replie au-dessus de la ligne de la clé, liste en ligne (Q2, répondue, R3) |
| `lists-changed.*` | même fichier que `lists.*`, lu puis modifié par programme (un élément ajouté, un retiré) avant l'écriture ; le fichier attendu YAML replie tous les commentaires d'éléments au-dessus de la **ligne de la clé**, dans l'ordre du fichier, les commentaires de fin de ligne en lignes de bloc ; le fichier attendu TOML est celui de `lists.*` (Q2, repli) |
| `list-positions.*` | YAML seulement : une entrée dont la valeur est une séquence de bloc porte « après la clé » et « avant la valeur ». Aucun fichier YAML ne porte ces deux positions (le moteur attache la ligne à l'élément 0), donc le test les pose par programme sur la configuration lue, comme `lists-changed.*` modifie la liste ; le fichier attendu les écrit **au-dessus de la clé**, après son commentaire avant la clé (§ 3, limite du format) |
| `section-positions.*` | YAML seulement : une entrée dont la valeur est une section porte « après la clé », posé par programme pour la même raison. Le fichier attendu l'écrit **au-dessus de la clé**, après son commentaire avant la clé, et garde tel quel le commentaire écrit à la main au-dessus de la première clé de la section (§ 3, limite du format) |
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
1. `écrire(lire(X)) == X.expected`, comparé caractère par caractère. Les cas **posés par
   programme** font exception, parce que leur fichier d'entrée ne suffit pas à décrire la mise en
   page à écrire : `*-changed.*`, dont le test modifie la liste, et `list-positions.*` et
   `section-positions.*`, dont le test pose les positions sur la configuration lue. Ils ne sont
   comparés qu'à l'assertion 2, plus leur test dédié ;
2. `écrire(lire(X.expected)) == X.expected` (stabilité, FR-013), y compris pour les cas posés par
   programme : le repli s'écrit au-dessus de la clé, donc il est relu comme le commentaire avant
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
| Après la clé | `endComments` du nœud de la clé | `CommentEvent(BLOCK)` après le `ScalarEvent` de la clé ; au-dessus de la clé, après son commentaire avant la clé, quand la valeur est une séquence écrite en bloc ou une section (§ 3, repli) |
| Avant la valeur | `blockComments` du nœud de la valeur, plus les commentaires des éléments d'une séquence repliés ici quand la liste a changé (Q2, R3) ; pour une entrée dont la valeur est une séquence de bloc, rien n'y est jamais lu : le moteur attache la ligne placée entre la clé et le premier `- ` à l'**élément 0** (R3) | `CommentEvent(BLOCK)` après le `ScalarEvent` de la clé, avant le nœud de la valeur ; au-dessus de la clé quand la valeur est une séquence écrite en bloc (§ 3, repli) |
| En fin de ligne de la valeur | `inLineComments` du nœud de la valeur (`port: 80 # …`) | `CommentEvent(IN_LINE)` après le `ScalarEvent` de la valeur |
| Après la valeur | `endComments` du nœud de la valeur | `CommentEvent(BLOCK)` après le `ScalarEvent` de la valeur, donc à l'indentation de l'entrée (limite du format, voir ci-dessous) |
| Au-dessus d'un élément de liste (Q2) | `blockComments` du nœud de l'**élément**, rangés par index | `CommentEvent(BLOCK)` avant le `ScalarEvent` de l'élément, si l'empreinte de la liste correspond ; le moteur écrit `- # …` et la valeur à la ligne suivante |
| En fin de ligne d'un élément de liste (Q2) | `inLineComments` du nœud de l'**élément**, rangés par index | `CommentEvent(IN_LINE)` après le `ScalarEvent` de l'élément, sous la même condition |
| Lignes vides (Q3) | nombre de `BLANK_LINE` dans les `blockComments` | autant de `CommentEvent(BLANK_LINE)` |
| Pied | lignes dont la colonne est celle des clés de la section, prises dans les `blockComments` de la clé suivante de niveau supérieur ou dans les `endComments` de la racine ; une section se referme dès qu'une clé de sa section parente est lue, donc une ligne indentée qui vient après une telle clé n'est plus son pied mais le commentaire avant la clé qui la suit | `CommentEvent(BLOCK)` juste avant le `MappingEndEvent` de la section |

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

Le moteur n'écrit un commentaire de bloc qu'à l'indentation de l'entrée : une ligne de
commentaire placée sur la ligne de la valeur n'a pas de colonne à elle, et une seconde ligne
de fin de ligne s'aligne sous le `#` de la première, pas sous la valeur. « Après la valeur »
est donc écrit à l'indentation de l'entrée, et la relecture le rend dans les `blockComments`
de la clé suivante, c'est-à-dire comme son commentaire **avant la clé** : la position change
une fois, puis le fichier est stable (FR-013). Le cas `key-value-positions.*` du corpus le
montre. Une entrée dont la valeur est une section ne porte pas de position de valeur du tout
(FR-005).

Une entrée dont la valeur est une **séquence écrite en bloc** ne peut pas porter « après la clé » ni
« avant la valeur » à leur place : le moteur rattache toute ligne de commentaire comprise entre la
ligne de la clé et le premier `- ` à l'**élément 0** (R3, mesuré). Un commentaire écrit là reviendrait
donc au commentaire de l'élément 0, puis se déplacerait ou disparaîtrait avec lui. L'écrivain replie
ces deux positions **au-dessus de la ligne de la clé**, juste après le commentaire avant la clé de
l'entrée, dans cet ordre : avant la clé, après la clé, avant la valeur, puis, quand la liste a changé,
les commentaires d'éléments repliés (paragraphe précédent). À la relecture, tout le bloc est le
commentaire avant la clé : la position change **une fois**, puis le fichier est stable (FR-013). Un
commentaire qu'un utilisateur écrit lui-même entre la clé et le premier `- ` reste le commentaire de
l'**élément 0** : cette règle ne change pas, et `lists.*` en est le cas (`- # …`, valeur sur la ligne
suivante). Le cas `list-positions.*` montre la forme repliée ; il est posé par programme, puisque
aucun texte YAML ne porte ces deux positions.

Une entrée dont la valeur est une **section** ne peut pas porter « après la clé » après le nœud de la
clé non plus : le moteur écrit une ligne placée entre `section:` et sa première clé à l'indentation de
la section, et la relit dans les `blockComments` de cette première clé (R4, mesuré), qui l'emporterait
avec elle. L'écrivain la replie donc **au-dessus de la ligne de la clé**, juste après le commentaire
avant la clé de l'entrée, comme pour une séquence de bloc : la relecture rend les deux lignes comme le
commentaire avant la clé de `section`, à l'indentation de cette clé, et la seconde écriture est
identique (FR-013). Un commentaire qu'un utilisateur écrit lui-même entre `section:` et sa première
clé reste celui de cette clé : cette règle ne change pas. Le cas `section-positions.*` montre les
deux ensemble ; il est posé par programme, la position étant écrite par l'API.

Un format construit avec ses propres `DumpSettings` (`YamlFormat.configuredInstance`) écrit les
marqueurs de document qu'il demande : `setExplicitStart(true)` écrit `---`, `setExplicitEnd(true)` écrit
`...`. L'en-tête reste **devant** `---`, comme le projet d'origine l'écrivait, et la relecture le rend
comme l'en-tête du fichier. Quand les réglages demandent `setDumpComments(false)`, l'émetteur du moteur
ne peut écrire aucun commentaire : l'écrivain repasse alors par le graphe de nœuds, qui écrit l'en-tête
directement, si bien que le fichier garde son en-tête (`YamlDumpSettingsTest`).

## 4. TOML : trois places pour six positions

| Position du modèle | Lecture | Écriture | Relecture |
|---|---|---|---|
| En-tête | bloc en tête suivi d'une ligne vide (`parseHeaderComment`) ; plus attribué à la première entrée | inchangé | en-tête |
| Avant la clé | lignes `#` collées avant `key =` ou `[table]` | au-dessus de la ligne | avant la clé |
| Avant la valeur | mêmes lignes (TOML ne les sépare pas) | au-dessus de la ligne, après celles de la clé | **fusionnée** avec avant la clé |
| En fin de ligne de la clé | `#` après `]` d'un en-tête de table | ` # texte` après l'en-tête de table | en fin de ligne de la clé |
| En fin de ligne de la valeur | `#` après la valeur sur la même ligne | ` # texte` après la valeur quand l'écrivain l'écrit sur cette ligne (`x = [1, 2]`) ; sur la ligne de l'en-tête (`[t] # …`) quand la valeur devient une table | en fin de ligne de la valeur, ou de la clé pour une table |
| Après la clé / après la valeur | lignes `#` après l'entrée et **séparées** de la suivante par une ligne vide | après l'entrée, une ligne vide avant l'entrée suivante | pied de table, ou après la clé / la valeur selon la place |
| Pied d'une table | lignes `#` après la dernière entrée, séparées de l'en-tête suivant par une ligne vide | après la dernière entrée simple, puis une ligne vide obligatoire avant l'en-tête suivant ; une table **vidée** qui garde un pied (ou un autre commentaire) s'écrit `[table]` et non `table = {}`, sinon le pied serait perdu | pied de table |
| Pied d'une table qui a des sous-tables | lignes `#` collées à la dernière entrée simple de la table, une ligne vide avant le premier en-tête de sous-table | après la dernière entrée simple, puis une ligne vide avant le premier en-tête de sous-table | pied de table. Une table **sans** entrée simple n'a pas de ligne à lui : son pied est écrit collé au-dessus du premier en-tête de sous-table, et relu comme le commentaire avant la clé de cette sous-table (limite du format) |
| Fin de fichier | pied de la **racine**, comme en YAML. Après la dernière entrée de la dernière table, les lignes se départagent : celles qui sont **indentées**, et celles en **colonne 0 collées** à cette entrée (aucune ligne vide devant elles), sont le pied de la dernière table ; une ligne en **colonne 0 précédée d'une ligne vide** ouvre le pied de la racine, qui va jusqu'à la fin du fichier. Un fichier écrit à la main n'indente pas ses tables (`footers.toml`), un fichier écrit par la bibliothèque indente le pied de ses tables (`blank-lines.expected.toml`) | après toutes les tables, en colonne 0, avec ses lignes vides devant lui — au moins une quand une table le précède, pour qu'il ne soit pas relu comme le pied de cette table ; le pied d'une table reste indenté à l'indentation de cette table, après sa dernière entrée | pied de la racine |
| Lignes vides (Q3) | lignes vides comptées avant l'entrée ou le bloc de commentaires | même nombre de lignes vides | idem |
| Élément de liste | `#` au-dessus d'un élément ou après sa virgule, dans une liste multi-ligne : lu, mais **replié** dans les commentaires « avant » de l'entrée (aucune lecture par élément) | au-dessus de la ligne de la clé, la liste gardant sa forme en ligne (`x = [1, 2]`) | avant la valeur, puis avant la clé (Q2, décision TOML inchangée) |
| Liste de tables (`[[array]]`) | le bloc au-dessus de l'en-tête de chaque élément est **replié** dans le commentaire avant la clé du parent, dans l'ordre du fichier ; le `# …` de fin de ligne du premier en-tête va en fin de ligne de la clé, celui des suivants se replie aussi | le commentaire replié au-dessus du **premier** élément, puis les éléments, une ligne vide entre eux | le commentaire avant la clé du parent, qu'une ligne vide sépare de l'en-tête suivant (une ligne vide entre deux éléments n'est pas représentée : la clé n'a qu'un `blankLinesBefore`) |

Le pied de la racine est donc la **fin du fichier**, en TOML comme en YAML : il est écrit une seule
fois, après la dernière table, en colonne 0, avec ses lignes vides devant lui — au moins une quand
une table le
précède, sans quoi il serait relu comme le pied de cette table — et c'est là qu'il est relu. Rien de
ce qui précède la première table n'est un pied : ces lignes sont le commentaire **avant la clé** de
la première table (FR-004), et elles restent au-dessus d'elle, comme `# Database` au-dessus de
`[database]`.

Un bloc de commentaires qui précède une table et qui fermerait la **racine** n'est pas un pied : le
pied d'une racine est la fin du fichier. Il est donc rangé comme « après la valeur » de la dernière
entrée de la racine, sa seule autre place, et relu là quand une ligne vide le sépare de l'entrée
suivante — la position change une fois, puis le fichier est stable (FR-013). Les lignes vides entre
deux blocs d'un même commentaire ne sont pas représentées : les lignes du commentaire se suivent.
Quand la racine n'a **pas encore d'entrée** — les blocs sont entre l'en-tête et la première table — le
bloc n'a personne à fermer : il est rangé dans le commentaire **avant la clé** de cette table, dans
l'ordre du fichier et avant les lignes qui lui sont collées (data-model § 4, règle 4), de sorte que
`# header`, puis `# orphan`, puis `# orphan2` reviennent au-dessus de `[a]` et qu'aucun texte n'est
perdu ; les blocs se suivent alors sans ligne vide, et la seconde écriture est identique à la première.

Un commentaire de fin de ligne posé sur une valeur qui n'est pas un scalaire reste sur la ligne de
la valeur quand l'écrivain l'y écrit — les listes TOML restent en ligne — et passe sur la ligne de
l'en-tête quand la valeur devient une `[table]`. Il est donc toujours relu en fin de ligne, de la
valeur ou de la clé (FR-005, E2) ; rien n'est replié au-dessus de la ligne, sauf les commentaires
d'éléments de liste, qui n'ont pas de place à eux en TOML.

Une **clé pointée** déclare son entrée dans la sous-table qu'elle crée : `a.b = 1` est l'entrée `b`
de la table `a`. Ses commentaires sont donc rangés dans la mise en page de `a`, sous la clé `b`, et
l'écriture les rend avec cette table (`[a]` puis `b = 1 # …`) — sans quoi ils se retrouvaient sur
`[a]` et disparaissaient.

Les positions que TOML **ne peut pas** porter, et qui ne survivent qu'en YAML, sont listées dans
[data-model.md](../data-model.md) § 6 : avant la valeur face à avant la clé, en fin de ligne de la clé
face à en fin de ligne de la valeur, après la clé face à après la valeur.

## 5. Hors règles

- Commentaires à l'intérieur d'une table en ligne ou d'une collection en ligne : ni lus, ni écrits.
- HOCON et JSON : inchangés (FR-024).
