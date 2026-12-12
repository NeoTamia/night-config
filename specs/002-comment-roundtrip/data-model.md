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
| Commentaires d'éléments de liste, YAML (Q2) | section parente, clé de l'entrée | `CommentLayout.listComments` | nouveau |

Le pied de la configuration racine est la **fin du fichier**. Les commentaires des éléments de liste
ont, en YAML, un stockage **par élément** (§ 3) ; en TOML, et en YAML quand la liste a changé depuis
la lecture, ils tombent dans « avant la valeur ».

## 2. `CommentLayout` (une par section)

| Champ | Type | Règles |
|---|---|---|
| `inlineKey` | clé directe → texte | une seule ligne ; `null` ou vide revient à supprimer |
| `afterKey` | clé directe → texte | multi-ligne, lignes séparées par `\n` |
| `beforeValue` | clé directe → texte | multi-ligne ; c'est là que se replient les commentaires d'éléments de liste quand leur place par élément ne s'applique pas (Q2) |
| `inlineValue` | clé directe → texte | une seule ligne |
| `afterValue` | clé directe → texte | multi-ligne |
| `listComments` | clé directe → `ListComments` | YAML seulement ; commentaires par index d'élément, plus l'empreinte de la liste lue (§ 3) |
| `blankLinesBefore` | clé directe → entier | ≥ 0 ; 0 n'est pas stocké |
| `footer` | texte | multi-ligne ; `null` ou vide revient à supprimer |
| `blankLinesBeforeFooter` | entier | ≥ 0 |

Cycle de vie :
- une entrée supprimée (`remove`, `clear`) perd ses données de mise en page, commentaires d'éléments
  de liste compris ;
- `clearComments()` vide aussi la mise en page ;
- remplacer la valeur d'une entrée (`set`) garde la mise en page, y compris `beforeValue` : les
  commentaires appartiennent à l'entrée, pas à la valeur (c'est le comportement mesuré de
  BoostedYAML, [research.md](research.md) R3). Les `listComments` sont gardés aussi, mais l'empreinte
  ne correspond plus dès que la liste change : ils se replient alors dans `beforeValue` (§ 3) ;
- le pied survit à `clear()` : il appartient à la section, pas à ses entrées. Un analyseur le pose donc
  **une fois**, à la fin de la lecture, par `ParsingMode.putFooterComment`, comme l'en-tête par
  `putHeaderComment` : `REPLACE` remplace le pied et ses lignes vides, `MERGE` ne le pose que si le
  fichier en a un, `ADD` seulement si la destination n'en a pas encore. `REPLACE` repart aussi d'une
  mise en page vide, si bien qu'une relecture n'ajoute jamais le pied du contenu précédent ;
- une sous-section créée par `createSubConfig()` a sa propre `CommentLayout`, vide ;
- les positions de valeur ne sont écrites que si la valeur est un scalaire ou une collection (FR-005).

## 3. Éléments de liste (Q2, répondue : YAML par élément, TOML replié)

**Décision** : un stockage par élément en YAML, rien par élément en TOML.

**YAML, liste inchangée depuis la lecture.** `CommentLayout` gagne `listComments`, de clé directe →
`UnmodifiableListComments` / `ListComments` :

| Champ | Type | Règles |
|---|---|---|
| `above` | index → texte | commentaire de bloc au-dessus de l'élément ; une ou plusieurs lignes (`\n`) |
| `inline` | index → texte | commentaire de fin de ligne de l'élément ; une seule ligne |
| `fingerprint` | taille + hachage de chaque élément | notée à la lecture, recopiée telle quelle, jamais recalculée par la bibliothèque |

Lecture : les `blockComments` et les `inLineComments` du nœud de **chaque** élément d'une séquence
sont rangés par index ([research.md](research.md) R4). Écriture : un `CommentEvent(BLOCK)` avant
l'élément et un `CommentEvent(IN_LINE)` après lui, et seulement si la liste courante a la même
empreinte que celle notée à la lecture. Le moteur écrit alors `- # au-dessus 1` puis la valeur sur la
ligne suivante (R3, « SnakeYAML Engine seul ») : la mise en page d'origine n'est pas retrouvée, et
c'est accepté, l'émetteur du moteur n'est pas corrigé dans le fork. Une seconde écriture est
identique à la première.

**YAML, élément qui est lui-même une collection** (`- [1, 2] # …`, `- - 3 # …`) : il n'a pas de ligne à
lui pour un commentaire de fin de ligne, et les commentaires de ses propres éléments n'ont pas de place
par élément — le modèle n'a qu'un `above` et un `inline` par index. Leurs textes sont donc repliés dans
le `above` de l'élément, dans l'ordre du fichier ; l'écrivain les écrit devant le `- ` de l'élément, le
moteur les relit sur cet élément, et la seconde écriture est identique (FR-014, FR-013). Le cas
`matrix` de `lists.*` le montre. Quand l'élément est une liste dont le premier élément, à n'importe
quelle profondeur (`- - {x: 1} # c`, `- - - {x: 1}`), est une section non vide, le moteur relit une
ligne écrite après le `- ` comme le commentaire de la première clé de cette section : l'écrivain y
écrit donc ces lignes, au-dessus de cette clé, et la relecture les lui donne. La place change une
fois (de l'élément à la clé), la première écriture est déjà stable. Le pied d'une section qui est
un élément d'une telle liste, suivie d'un élément scalaire, est écrit au-dessus de cet élément,
après son `- `, et relu comme ce pied (§ 4, règle 3).

**YAML, liste modifiée** (empreinte différente : taille, ou hachage d'un élément) : les commentaires
par élément ne sont pas perdus. Ils sont écrits dans le commentaire **avant la clé** de l'entrée, à
la suite de celui qu'elle porte déjà, dans l'ordre du fichier — index croissant, `above` puis
`inline` — et les `inline` deviennent des lignes de bloc. Le texte est conservé, la place par élément
ne l'est pas : c'est le comportement de BoostedYAML (R3). Écrire au-dessus de la clé, et non
au-dessus du premier élément, est ce qui rend le repli stable : les lignes y sont relues comme le
commentaire avant la clé (SnakeYAML Engine rattacherait des lignes au-dessus du premier `- ` à
l'élément 0, et la seconde écriture différerait).

La forme repliée est stable : elle est écrite au-dessus de la ligne de la clé, donc relue comme le
commentaire avant la clé, et `écrire(lire(attendu)) == attendu` se vérifie sur cette forme repliée
elle-même — c'est là que porte l'assertion de stabilité (FR-013) pour `lists-changed.*`, dont le
fichier d'entrée est celui de `lists`, avec une liste que le test modifie.

**TOML** : rien n'est lu par élément. Les commentaires des éléments sont repliés dans les
commentaires « avant » de l'entrée, et la liste garde sa forme en ligne (`x = [1, 2]`, jamais sur
plusieurs lignes). Les commentaires à l'intérieur d'un tableau entre crochets sont rares en TOML,
surtout dans des configurations de mod, et night-config d'origine (utilisé par NeoForge) ne les a
jamais pris en charge.

Ce point ne concerne pas les entrées des listes de sections (liste de tables en YAML, `[[array]]` en
TOML) : leurs éléments sont des sections, qui ont leur propre mise en page. En YAML, les commentaires
des **autres** éléments d'une liste qui contient une section restent lus par index, et ceux que porte
l'élément-section lui-même (fin de ligne d'un `{…}`) sont repliés dans son `above`.

**YAML, élément commenté qui est une collection vide** (`- {} # …`, `- []`) : le moteur l'écrit `{}` ou
`[]` sans place pour un commentaire autour (une ligne de bloc émise avant lui casse l'indentation).
Tous les commentaires d'éléments de la liste sont alors repliés au-dessus de la clé, comme pour une
liste modifiée ; le cas `mixed-list-empty.*` du corpus le montre. Un commentaire de fin de ligne posé
par programme sur un élément qui est une collection est écrit au-dessus de l'élément.

**TOML, lecture d'un YAML** : les `listComments` lus en YAML sont écrits par l'écrivain TOML dans les
lignes « avant la valeur » de l'entrée, `above` puis `inline` par index, que la liste soit écrite en
ligne (`x = [1, 2]`) ou en `[[array]]` (au-dessus du premier en-tête).

**TOML, `[[array]]` : une limite du modèle.** Le modèle n'a **qu'un commentaire par clé** de la
section parente, et une liste de tables est une seule clé. Les commentaires écrits au-dessus de
l'en-tête de chaque élément, et ceux de fin de ligne de ces en-têtes, se **replient donc dans le
commentaire avant la clé**, dans l'ordre du fichier ; l'écrivain les écrit au-dessus du **premier**
élément, et une ligne vide sépare les éléments — sans elle, l'en-tête d'un élément prendrait le pied
de celui du dessus pour son propre commentaire. Aucun texte n'est perdu ni écrit deux fois, mais tous
les en-têtes partagent la place du premier (`toml-array-of-tables` n'est pas au corpus : c'est un
test du module `toml`).

## 4. Règles d'attribution à la lecture (communes aux deux formats)

1. Un bloc en tête de fichier suivi d'une ligne vide est l'**en-tête** ; sinon il appartient à la
   première entrée (Q4, répondue). La ligne vide qui le sépare de la suite est celle que l'écrivain
   écrit après lui ; les lignes vides **suivantes** sont celles de la première entrée
   (`blankLinesBefore`), écrites sous l'en-tête. L'écrivain TOML compte la ligne vide de l'en-tête
   parmi celles d'une table : quand une table suit l'en-tête, le lecteur TOML la compte aussi.
2. Un commentaire sur la même ligne qu'une valeur ou qu'un en-tête de section est « en fin de ligne » :
   de la **valeur** pour `key = value # …` et `port: 80 # …`, de la **clé** pour `[table] # …` et
   `server: # …` (c'est là que les deux formats le rangent, research R4 et R6).
3. Les lignes de commentaire placées après la dernière entrée d'une section forment son **pied**.
   Elles ne remplissent donc pas « après la valeur » de cette dernière entrée : c'est la même place
   dans le fichier, et le pied l'emporte, pour rester réécrivable quand la section est vidée. En
   YAML, l'indentation désigne la section, et une section se referme dès qu'une clé de sa section
   parente est lue : une ligne indentée comme ses clés qui vient après n'est plus son pied, mais le
   commentaire avant la clé qui la suit. Le moteur donne les lignes placées sous la dernière clé
   d'un élément de liste à l'élément suivant : quand c'est un scalaire, celles qui sont indentées
   comme les clés d'une section ouverte par l'élément du dessus en sont le pied, comme au-dessus
   d'une clé ; le pied de l'élément lui-même n'a pas d'indentation qui le distingue, il est relu
   au-dessus de l'élément suivant. Une ligne **seule sur sa ligne** au-dessus du `- ` d'un élément,
   indentée comme les clés de la section de l'élément du dessus (qui sont aussi celles de
   l'élément), ferme cette section ; une ligne écrite après le `- ` est le commentaire de l'élément,
   ainsi que toutes celles qui la suivent. Quand l'élément est lui-même une liste, le moteur donne
   ces lignes à son premier scalaire, lu de la même façon. Dans une liste qui est elle-même un
   élément de liste, dont les éléments n'ont pas de commentaire à eux, une ligne écrite après le
   `- ` de l'élément suivant (le moteur y écrit le pied) est aussi ce pied : à la colonne de
   l'élément scalaire, à n'importe quelle colonne quand l'élément est une liste. Les pieds d'un
   bloc de lignes sont ses premières lignes : dès qu'une ligne ne ferme rien, les suivantes non
   plus, et les pieds restent au-dessus du commentaire de ce qui suit. Une ligne ne ferme qu'une
   section que le document n'a pas dépassée : sous le début de son dernier nœud et au-dessus du
   nœud qui la suit ; la section d'un élément d'avant le précédent, ou d'une liste déjà finie, ne
   prend pas de pied, quelle que soit sa colonne. Une valeur laissée vide (`clé:`), que le moteur
   place sur le jeton qui la suit, sous les lignes de commentaire, compte pour la ligne de sa clé.
   Un pied qui commence par une ligne `#` vide la garde. En TOML,
   seule la partie séparée de l'en-tête de table suivant par une ligne vide est un pied ; la partie
   collée est au-dessus de la table suivante (research R6). À la fin du fichier, les blocs se
   départagent : les lignes **indentées**, et celles en **colonne 0 collées** à la dernière entrée
   de la dernière table (aucune ligne vide devant elles), sont le pied de cette table (les fichiers
   écrits à la main n'indentent pas leurs tables, comme `footers.toml`) ; une ligne en **colonne 0
   précédée d'une ligne vide** ouvre le pied de la racine, qui va jusqu'à la fin du fichier (§ 6).
4. Tout autre commentaire est le commentaire **avant la clé** de l'entrée qui le suit (FR-004).
   Un fichier qui ne contient **que des commentaires**, ou rien, est une configuration vide : le
   premier bloc, suivi d'une ligne vide, est l'en-tête, et le reste est le pied de la racine ; sans
   ligne vide, tout le bloc est ce pied, comme en TOML. Comme en règle 1, la ligne vide sous
   l'en-tête est celle que l'écrivain écrit avec lui : `blankLinesBeforeFooter` compte celles qui la
   suivent, dans les deux formats. L'écrivain réécrit alors ces lignes seules, sans `{}`.
4 bis. YAML : SnakeYAML Engine lit une ligne de commentaire **alignée** sur le `#` d'un commentaire de
   fin de ligne comme la suite de celui-ci (`a: 1 # x` puis `     # y`). Une fin de ligne n'a qu'une
   ligne : la première reste en fin de ligne, les suivantes vont à la place de bloc qui suit la ligne
   dans le fichier — « après la valeur » d'un scalaire (« après la clé » si la valeur est sur la ligne
   suivante), le commentaire avant la première clé d'une section (« après la clé » si elle est vide),
   « avant la valeur » d'une liste (écrite au-dessus de la clé), et, pour la fin de ligne d'un élément
   de liste, l'`above` de ce même élément, à la suite de celui qu'il porte déjà.
4 ter. YAML : un **bloc scalaire** (`|` ou `>`) se termine là où commence une ligne moins indentée.
   SnakeYAML Engine donne les lignes de commentaire placées sous lui au scalaire, comme commentaires de
   fin de ligne, mais elles sont sur des lignes à elles : le lecteur les rend à ce qui suit, comme
   toute autre ligne de commentaire — le commentaire avant la clé suivante, l'`above` de l'élément
   suivant, ou le pied de la section, que l'indentation de chaque ligne départage (règle 3). Un
   commentaire sur la ligne de l'indicateur (`a: | # …`) reste en fin de ligne de la clé.
5. Les commentaires des éléments d'une liste YAML sont mémorisés **par élément** (§ 3) ; en TOML, et
   en YAML quand l'empreinte de la liste ne correspond plus, ils sont repliés dans **avant la
   valeur** de l'entrée.
6. Les lignes vides avant un bloc (commentaire et entrée) sont comptées dans `blankLinesBefore`
   (Q3, répondue). TOML : une ligne vide **à l'intérieur** du bloc au-dessus d'une entrée le coupe,
   comme au-dessus d'une table : la partie au-dessus de la dernière ligne vide ferme l'entrée du
   dessus (« après la valeur »), le reste est le commentaire avant la clé. YAML : après un scalaire
   simple (sans guillemets), le scanner de SnakeYAML Engine 2.10 ne s'arrête avant les lignes vides,
   qu'il rend alors, que si la ligne suivante est moins indentée, est un commentaire ou commence par
   un mot qui finit par `:`. Au-dessus de `max players: 2`, ou du `- ` d'un élément, il les prend
   pour des fins de ligne du scalaire et n'en rend aucune. Le lecteur les compte entre la fin du
   scalaire et la clé suivante quand toutes ces lignes ne contiennent, dans le texte lu, que des
   espaces ou des tabulations, et que le moteur n'y rend ni commentaire ni ligne vide ; il les met
   au-dessus de la clé comme celles que le moteur rend. Une ligne qui porte un indicateur (`-` ou
   `?` seul, `- !!map`, `- &ancre`) n'est pas vide : l'écart est laissé tel quel. Entre un élément
   scalaire et un élément section (`- word`, ligne vide, `- b: 1`), la ligne vide est lue sur la
   première clé de la section, mais l'écrivain n'écrit de lignes vides entre deux éléments qu'à la
   fin d'un élément section : elle n'est pas écrite (la première écriture est stable).
6 bis. Un pied fait **seulement** de lignes `#` vides est abandonné avec ses lignes vides, comme un tel
   en-tête (YAML, et pied d'une table TOML) : sinon ses lignes vides seraient écrites une fois, puis
   perdues à la relecture.
7. Une fin de ligne CRLF est **une** fin de ligne : le `\n` qui suit le `\r` ne compte pas comme une
   ligne vide, et il n'ajoute donc pas de `blankLinesBefore` (TOML, les deux formats l'acceptant déjà
   en lecture). À l'écriture, chaque format écrit ses fins de ligne : LF par défaut, ou le style qu'on
   lui demande (`TomlWriter.setNewline`).

## 5. Texte d'un commentaire

- Le marqueur (`#`) et **une** espace qui le suit sont retirés ; le reste est conservé tel quel, y
  compris les espaces intérieures (FR-012). Les espaces en fin de ligne sont retirées.
- À l'écriture : `#`, une espace, puis le texte. Une ligne vide du texte s'écrit `#`.
- Une ligne vide **entre deux blocs de commentaires** n'est pas représentée : les lignes d'un
  commentaire se suivent sans ligne vide. Les lignes vides *avant* un commentaire, elles, sont
  gardées (`blankLinesBefore`, `blankLinesBeforeFooter`). Exception, le pied de la racine : une
  ligne vide entre deux de ses blocs y est gardée comme une ligne vide du texte, donc réécrite `#`
  (`# eof 1`, ligne vide, `# eof 2` revient en `# eof 1`, `#`, `# eof 2`) ; aucun texte n'est
  perdu et la seconde écriture est identique à la première.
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

Le pied d'une table qui a des sous-tables suit sa **dernière entrée simple**, puis une ligne vide le
sépare du premier en-tête de sous-table : c'est ainsi qu'il est relu comme le pied de la table.
« Après la clé » et « après la valeur » de cette dernière entrée sont écrits **sous les lignes vides
du pied**, juste au-dessus de lui — de même au-dessus du pied de la racine quand aucune table ne suit :
écrits au-dessus de ces lignes vides, le lecteur couperait les deux blocs à la ligne vide, et la
seconde écriture la déplacerait. Ils sont relus comme le début du pied. Une
table qui n'a **aucune** entrée simple n'a pas de ligne à lui : son pied est écrit collé au-dessus du
premier en-tête de sous-table, et relu comme le commentaire avant la clé de cette sous-table (limite du
format).

Une entrée écrite comme une `[table]` ou un `[[array]]` n'a qu'une ligne, son en-tête : « après la clé »,
« avant la valeur », les commentaires d'éléments (§ 3) et « après la valeur » sont écrits au-dessus de
l'en-tête, après le commentaire avant la clé, et relus comme ce commentaire ; les deux fins de ligne
sont écrites sur l'en-tête, `[t] # clé # valeur`, comme sur la ligne d'une entrée simple. Une table qui
ne contient que des sous-tables garde son en-tête quand il porte un commentaire de fin de ligne,
qui n'a pas d'autre ligne.

Les lignes vides de part et d'autre d'un commentaire sont toutes comptées (FR-015) : celles au-dessus
d'un commentaire qui ferme l'entrée du dessus (« après la valeur ») sont écrites sous lui, avant
l'entrée suivante ; celles sous un commentaire collé à la clé suivante sont écrites au-dessus de lui.
Le nombre est gardé, la place change une fois. Un `[[array]]` n'a qu'un nombre de lignes vides, celui
de sa clé : c'est celui de son **premier** élément, les lignes vides avant les éléments suivants ne
sont pas gardées. Avant un `[[array]]`, l'écrivain écrit exactement les
lignes vides lues, sans en compter une pour le séparateur qu'il n'écrit pas.

Un commentaire de fin de ligne posé sur une valeur qui n'est **pas** un scalaire reste sur la ligne de
la valeur quand l'écrivain y écrit la valeur — les listes TOML restent en ligne, `x = [1, 2] # …` — et
passe sur la ligne de l'**en-tête** quand la valeur devient une `[table]` (`[t] # …`, FR-005, E2). Il
est donc toujours relu en fin de ligne, de la valeur ou de la clé ; rien n'est replié au-dessus de la
ligne, sauf les commentaires d'éléments de liste, qui n'ont pas de place à eux, et ceux des sections
qu'une valeur écrite sur une ligne contient — une liste YAML qui mêle des sections et des scalaires
devient un tableau de tables en ligne : les commentaires de ces sections sont repliés au-dessus de
l'entrée, dans l'ordre du fichier.

Les blocs des éléments d'un `[[array]]` se replient dans un seul commentaire de la clé (§ 3) : le
lecteur rassemble leurs lignes pendant la lecture et pose le commentaire une fois, à la fin, si bien
que lire n éléments commentés prend un temps proportionnel à n.

## 6 bis. Correspondance YAML : cinq places physiques pour six positions

YAML distingue la clé de la valeur, mais **pas** « après la clé » de « avant la valeur » : les deux
sont les lignes de commentaire comprises entre la ligne de la clé et la valeur (`server:` puis
`# …`, puis les clés de la section). Un lecteur les range dans l'une des deux, jamais dans les deux,
et un écrivain les écrit à la suite l'une de l'autre dans cet ordre. Les quatre autres positions ont
chacune leur place (avant la clé, en fin de ligne de la clé, en fin de ligne de la valeur, après la
valeur), plus le pied, l'en-tête et les lignes vides.

Conséquence pour une configuration lue puis écrite : rien ne se perd en texte, une position se
simplifie, et la seconde écriture est identique à la première (FR-013).

Une limite commune aux deux formats : **une ligne vide entre un commentaire et la clé qu'il précède**
(`port: 1` / `port = 1` après le commentaire et une ligne vide) n'a pas de place dans le modèle, qui ne
retient que `blankLinesBefore`, donc avant le bloc. L'écrivain l'écrit **au-dessus du commentaire**
(YAML `server:` puis ligne vide puis le commentaire ; TOML `[server]` puis ligne vide puis le
commentaire), et la relecture la garde là : le nombre de lignes vides est conservé, sa place change une
fois, puis le fichier est stable (FR-013, FR-015).

Autres limites, propres à YAML :

- **une seule fin de ligne par ligne** : deux commentaires de fin de ligne écrits l'un sous l'autre
  seraient relus comme un seul sur deux lignes (§ 4, règle 4 bis). Pour une section ou une liste qui
  porte à la fois « fin de ligne de la clé » et « fin de ligne de la valeur », la seconde est écrite
  au-dessus de la clé ;
- **collection vide** (`{}`, `[]`) : le moteur n'a pas de place pour un commentaire sur sa ligne ; ses
  deux fins de ligne sont écrites au-dessus de la clé, avant les lignes qui suivent la clé, dans
  l'ordre du fichier (de même pour une collection sous une clé qui n'est pas une clé simple) ;
- **clé qui n'est pas une clé simple** (vide, plus longue que la limite des réglages, sur plusieurs
  lignes) : le moteur l'écrit `? clé` puis `: valeur`, sans place entre les deux ni sur leurs lignes ;
  toutes les positions de l'entrée, sauf « après la valeur », sont écrites au-dessus de la clé. Le
  moteur écrit la première clé d'une section valeur sur la ligne du `:` : quand cette clé a un
  commentaire ou des lignes vides au-dessus d'elle, l'écrivain passe d'abord à la ligne, et ils sont
  relus comme ceux de cette clé, et non comme la fin de ligne de la section ;
- **lignes vides entre les éléments-sections d'une liste** : le moteur écrit une ligne émise avant un
  élément après son `- ` ; elles sont écrites à la fin de l'élément du dessus. Les lignes vides entre
  la clé et le premier `- `, ou avant un élément qui suit un scalaire, n'ont pas de place et sont
  perdues ;

- **ligne vide après un bloc scalaire** (`|` ou `>`) : le moteur lit cette ligne vide comme la fin du
  bloc, pas comme une ligne vide du document, et elle n'arrive donc pas dans les `blockComments` de la
  clé suivante ; un bloc qui garde ses dernières fins de ligne (`|+`) la prendrait même pour une ligne
  de plus de sa valeur. L'écrivain n'écrit donc **aucune** ligne vide sous une valeur qu'il écrit en
  bloc — celles de l'entrée suivante, du pied ou de l'élément suivant —, et la première écriture est
  déjà stable (cas `multiline-values.*` du corpus) ;
- **fin de ligne d'une valeur écrite en bloc** (une chaîne sur plusieurs lignes, écrite `|`) : le bloc
  finit avec sa dernière ligne, et le moteur écrit un commentaire émis après lui sur une ligne à lui,
  relu comme le commentaire de ce qui suit. Ce commentaire est écrit **au-dessus de la clé** (ou de
  l'élément de liste), comme celui d'une collection vide ; « en fin de ligne de la clé » reste sur la
  ligne de l'indicateur (`a: | # …`). C'est l'analyse de l'émetteur qui permet le bloc : elle le
  refuse pour une chaîne qui a une espace avant une fin de ligne ou à la fin, ou un caractère autre
  que `\n` et l'ASCII imprimable (une tabulation, un retour chariot), sauf un caractère unicode
  imprimable quand les réglages permettent l'unicode (`Emitter.analyzeScalar`, SnakeYAML Engine
  2.10). L'écrivain applique la même règle et écrit une telle chaîne entre guillemets doubles,
  comme une valeur simple : la fin de ligne de la clé reste sur la ligne de la clé, la valeur
  passe dessous, la fin de ligne de la valeur reste sur sa ligne, et les lignes vides sous elle
  sont gardées ;
- **après la valeur** : le moteur n'écrit un commentaire de bloc qu'à l'indentation de l'entrée, pas sur la
  ligne de la valeur. L'écrivain l'écrit **sous les lignes vides de ce qui suit** — l'entrée suivante,
  le pied de la section — ou au-dessus de l'élément de liste suivant ; écrit au-dessus de ces lignes
  vides, il serait relu comme le commentaire de ce qui suit avec une ligne vide sous lui, et la
  seconde écriture déplacerait la ligne vide. La relecture le rend comme le commentaire avant la clé
  suivante, le début du pied, ou l'`above` de l'élément suivant : la position change une fois, et la
  première écriture est déjà stable (FR-013). Sans rien qui le suive dans sa section, il la termine,
  et il est relu comme son pied ;
- **pied d'un élément de liste suivi d'un autre** : le moteur donne les lignes placées sous la
  dernière clé d'un élément à l'élément suivant, à n'importe quelle indentation ; le pied d'une
  section qui est un élément, et pas le dernier, est donc écrit au-dessus de l'élément suivant, où il
  est relu. Un élément qui est une collection vide (`{}`, `[]`) n'a pas de place pour une ligne
  au-dessus de lui : ces lignes attendent l'élément d'après ;
- **pied d'une section vide** : une section vide s'écrit `{}`, sans ligne pour un pied ; le pied est
  écrit après elle, comme « après la valeur », et relu comme le commentaire de ce qui suit (une
  section vidée par programme, ou une table vide lue en TOML) ;
- **« avant la valeur » et « après la valeur » d'une section** : le lecteur n'en donne pas à une
  section (FR-005), mais celles posées par programme, ou lues en TOML, sont gardées : la première
  au-dessus de la clé, la seconde après la section, comme après toute valeur ;
- **commentaire aligné sur une fin de ligne, sous une ligne vide** : le moteur lit une ligne de
  commentaire alignée sur le `#` d'une fin de ligne comme sa suite, et échoue quand une ligne vide les
  sépare. Le commentaire de la première clé d'une section peut être aligné sur la fin de ligne de la
  clé de la section quand cette clé a au plus l'indentation moins deux points de code (`k0: # x` avec
  une indentation de 4) : les lignes vides entre les deux ne sont alors pas écrites. Une clé plus
  longue garde ces lignes vides ;
- **valeur écrite comme une section** : l'entrée ne reçoit aucune position de valeur (FR-005) ; le
  commentaire placé entre `section:` et sa première clé est le commentaire avant la clé de cette
  première clé — le moteur le range sur le nœud de cette clé (mesuré sur SnakeYAML Engine 2.10). Son
  « après la clé » n'a donc pas de place après le nœud de la clé : l'écrivain le replie **au-dessus
  de la ligne de la clé**, après le commentaire avant la clé de l'entrée, et la relecture le rend avec
  lui — la position change une fois, puis le fichier est stable (FR-013). C'est le même repli que
  pour une séquence de bloc ; le cas `section-positions.*` du corpus le montre, posé par programme ;
- **valeur écrite comme une séquence de bloc** : « après la clé » et « avant la valeur » n'ont pas de
  place à eux, parce que le moteur attache toute ligne comprise entre la clé et le premier `- ` à
  l'**élément 0**. L'écrivain les replie **au-dessus de la ligne de la clé**, après le commentaire
  avant la clé de l'entrée, dans l'ordre : avant la clé, après la clé, avant la valeur, puis les
  commentaires d'éléments repliés quand la liste a changé (§ 3). La relecture rend tout le bloc comme
  commentaire avant la clé : la position change une fois, puis le fichier est stable (FR-013). Un
  commentaire écrit à la main entre la clé et le premier `- ` reste celui de l'élément 0 ; le cas
  `list-positions.*` du corpus montre la forme repliée, posée par programme.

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

## 7. Valeurs d'une configuration YAML commentée

Une configuration qui **n'est pas** une `CommentedConfig` est écrite par le `Dump` du moteur, octet
pour octet comme `origin/dev` (y compris `!!set`, `!!binary` ou une étiquette Java, que le lecteur
refuse), à une exception près : les réglages du format n'écrivent plus une collection en ligne sur
plusieurs lignes (`setMultiLineFlow(false)`), et une collection vide s'écrit `{}` ou `[]` sur la
ligne de sa clé, et non plus `{` puis `}` sur la ligne suivante, dans les deux écrivains. Une
`CommentedConfig`, même sans aucun commentaire (c'est le type par défaut du format YAML), est écrite
événement par événement, et chaque valeur doit être relue par le lecteur du format :

- un nombre entier, un booléen, une énumération (son nom), une chaîne, une liste, une section : comme
  avant ;
- un tableau Java est une liste de ses éléments, chacun écrit comme toute valeur, et il est relu
  comme une `List` (un `byte[]` revient en `List<Integer>`) ; `origin/dev` écrivait `'[B@…'`, qui
  perdait la donnée ;
- toute autre valeur passe par le représentant du moteur, mais son résultat n'est gardé que si c'est
  un scalaire à étiquette standard (`str`, `int`, `float`, `bool`, `null`) **et** qu'il se relit
  comme la valeur elle-même, ou comme un nombre du même genre et de même valeur (un flottant relu en
  `Double`, un `BigInteger` relu dans le plus petit type qui le contient : `5` et non plus `'5'`,
  quelle que soit sa taille ; `NaN` et les infinis sont écrits `.nan`, `.inf`, `-.inf`, et non plus
  `!!float 'NaN'`) ;
- sinon la valeur est écrite comme son texte, comme `origin/dev` l'écrivait : un ensemble (`'[1, 2]'`),
  un `BigDecimal` (`'1.50'`, un `Double` perdrait son échelle), un nombre atomique (`'5'`), un
  `Optional`, un `UUID`, un type `java.time`.

Un document `canonical` n'a pas de place pour une fin de ligne, un pied ou une ligne vide : il est
écrit comme le graphe de nœuds, comme `origin/dev` l'écrivait.

## 8. Limites connues

- TOML, rare : une table qui n'a **aucune** entrée simple et porte un pied ou un commentaire, quand
  elle est suivie de sous-tables ou d'un `[[array]]` à plusieurs niveaux, peut voir ce commentaire
  relu comme le pied d'une autre table (son indentation change une fois) ; de même pour les lignes
  vides entre un « après la valeur », un pied et un en-tête de sous-table écrit depuis une table en
  ligne. Le texte est gardé, la seconde écriture est stable. Ces formes viennent surtout d'un YAML
  écrit en TOML ; un fichier TOML relu puis réécrit les rencontre rarement.
- YAML, fins de ligne en CR seul (`setBestLineBreak("\r")`) : le moteur ne lit aucune ligne vide
  avant le `- ` d'un élément ; l'écrivain n'en écrit donc pas là, et ces lignes vides sont perdues.
- TOML : une chaîne de `[[a.b]]` imbriqués sans entrée simple peut demander une troisième écriture
  avant d'être stable.
- YAML : SnakeYAML Engine échoue (`ClassCastException`) sur certaines suites de commentaires qu'un
  fichier écrit à la main peut contenir, par exemple `--- # commentaire`, ou sous un bloc scalaire
  une ligne de commentaire indentée, une ligne vide puis une autre ligne indentée, ou un commentaire
  sur la ligne de l'indicateur d'un bloc scalaire qui est directement un élément de liste
  (`- | # c`) ; `a: | # c` et `- k: | # c` sont lus. `origin/dev` échoue de la même façon. Le
  lecteur rend alors une `ParsingException` ; l'écrivain n'écrit jamais ces formes.
- YAML : un document qui n'a que des commentaires et un marqueur `---` (ou `{}` à la racine) perd ses
  commentaires ; `origin/dev` les perdait aussi. Pour la même raison, une configuration sans entrée
  est écrite sans les directives des réglages (`setYamlDirective`, `setTagDirective`), qui
  demandent un marqueur `---` ; une configuration qui a des entrées les écrit, comme `origin/dev`.
- YAML, alias : la fin de ligne d'une ligne d'alias (`b: *x # c`) est perdue, et le commentaire du
  nœud ancré est répété sur chaque alias. C'est le moteur qui les rend ainsi.
- YAML : une ligne vide au-dessus d'un élément de liste scalaire, ou entre une clé et son premier
  élément, est perdue : un élément n'a pas de `blankLinesBefore`, seule la première clé d'un élément
  section en porte un (§ 4, règle 6). `origin/dev` les perdait aussi ; la première écriture est
  stable.
- YAML : une ligne qui ne tient qu'un `?`, dans le texte d'un bloc scalaire ou la suite d'un scalaire
  simple, juste au-dessus de la première clé d'un élément section (`- |`, ` ?`, `- k: 1`), est prise
  pour l'indicateur de cette clé : la colonne des clés de la section est mal lue, et son pied la
  quitte (il est relu plus haut, par exemple comme pied de la racine). Le texte est gardé, la
  première écriture est stable.
- YAML, `LoadSettings.setUseMarks(false)` : sans position, le lecteur ne départage plus un pied par sa
  colonne et ne recompte pas les lignes vides que le scanner avale. Le pied d'une section est relu
  au-dessus de la clé qui la suit (ou rejoint le pied de la section la plus profonde), et ces lignes
  vides sont perdues. Les lignes de commentaire sous un bloc scalaire imbriqué sont relues au-dessus
  de sa clé, une ligne par écriture ; une ligne vide ou un tel commentaire peut encore bouger aux
  écritures suivantes. Aucun texte n'est perdu.
