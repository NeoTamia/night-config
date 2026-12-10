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
`matrix` de `lists.*` le montre.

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
   première entrée (Q4, répondue).
2. Un commentaire sur la même ligne qu'une valeur ou qu'un en-tête de section est « en fin de ligne » :
   de la **valeur** pour `key = value # …` et `port: 80 # …`, de la **clé** pour `[table] # …` et
   `server: # …` (c'est là que les deux formats le rangent, research R4 et R6).
3. Les lignes de commentaire placées après la dernière entrée d'une section forment son **pied**.
   Elles ne remplissent donc pas « après la valeur » de cette dernière entrée : c'est la même place
   dans le fichier, et le pied l'emporte, pour rester réécrivable quand la section est vidée. En YAML,
   l'indentation désigne la section, et une section se referme dès qu'une clé de sa section parente
   est lue : une ligne indentée comme ses clés qui vient après n'est plus son pied, mais le
   commentaire avant la clé qui la suit. En TOML, seule la partie séparée de l'en-tête de table suivant
   par une ligne vide est un pied ; la partie collée est au-dessus de la table suivante (research R6).
   À la fin du fichier, les blocs se départagent : les lignes **indentées**, et celles en **colonne 0
   collées** à la dernière entrée de la dernière table (aucune ligne vide devant elles), sont le pied
   de cette table (les fichiers écrits à la main n'indentent pas leurs tables, comme `footers.toml`) ;
   une ligne en **colonne 0 précédée d'une ligne vide** ouvre le pied de la racine, qui va jusqu'à la
   fin du fichier (§ 6).
4. Tout autre commentaire est le commentaire **avant la clé** de l'entrée qui le suit (FR-004).
   Un fichier qui ne contient **que des commentaires**, ou rien, est une configuration vide : le
   premier bloc, suivi d'une ligne vide, est l'en-tête, et le reste est le pied de la racine ; sans
   ligne vide, tout le bloc est ce pied, comme en TOML. L'écrivain réécrit alors ces lignes seules,
   sans `{}`.
4 bis. YAML : SnakeYAML Engine lit une ligne de commentaire **alignée** sur le `#` d'un commentaire de
   fin de ligne comme la suite de celui-ci (`a: 1 # x` puis `     # y`). Une fin de ligne n'a qu'une
   ligne : la première reste en fin de ligne, les suivantes vont à la place de bloc qui suit la ligne
   dans le fichier — « après la valeur » d'un scalaire (« après la clé » si la valeur est sur la ligne
   suivante), le commentaire avant la première clé d'une section (« après la clé » si elle est vide),
   « avant la valeur » d'une liste (écrite au-dessus de la clé), l'`above` d'un élément de liste.
5. Les commentaires des éléments d'une liste YAML sont mémorisés **par élément** (§ 3) ; en TOML, et
   en YAML quand l'empreinte de la liste ne correspond plus, ils sont repliés dans **avant la
   valeur** de l'entrée.
6. Les lignes vides avant un bloc (commentaire et entrée) sont comptées dans `blankLinesBefore`
   (Q3, répondue).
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
sépare du premier en-tête de sous-table : c'est ainsi qu'il est relu comme le pied de la table. Une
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
Le nombre est gardé, la place change une fois. Avant un `[[array]]`, l'écrivain écrit exactement les
lignes vides lues, sans en compter une pour le séparateur qu'il n'écrit pas.

Un commentaire de fin de ligne posé sur une valeur qui n'est **pas** un scalaire reste sur la ligne de
la valeur quand l'écrivain y écrit la valeur — les listes TOML restent en ligne, `x = [1, 2] # …` — et
passe sur la ligne de l'**en-tête** quand la valeur devient une `[table]` (`[t] # …`, FR-005, E2). Il
est donc toujours relu en fin de ligne, de la valeur ou de la clé ; rien n'est replié au-dessus de la
ligne, sauf les commentaires d'éléments de liste, qui n'ont pas de place à eux.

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
  deux fins de ligne sont écrites au-dessus de la clé ;
- **clé qui n'est pas une clé simple** (vide, plus longue que la limite des réglages, sur plusieurs
  lignes) : le moteur l'écrit `? clé` puis `: valeur`, sans place entre les deux ni sur leurs lignes ;
  toutes les positions de l'entrée, sauf « après la valeur », sont écrites au-dessus de la clé ;
- **lignes vides entre les éléments-sections d'une liste** : le moteur écrit une ligne émise avant un
  élément après son `- ` ; elles sont écrites à la fin de l'élément du dessus. Les lignes vides entre
  la clé et le premier `- `, ou avant un élément qui suit un scalaire, n'ont pas de place et sont
  perdues ;

- **ligne vide après un bloc scalaire** (`|` ou `>`) : le moteur lit cette ligne vide comme la fin du
  bloc, pas comme une ligne vide du document, et elle n'arrive donc pas dans les `blockComments` de la
  clé suivante. La ligne vide est perdue, et le fichier reste stable sans elle (cas
  `multiline-values.*` du corpus) ;

- **après la valeur** : le moteur n'écrit un commentaire de bloc qu'à l'indentation de l'entrée, pas sur la
  ligne de la valeur ; l'écrivain l'écrit donc à cette indentation et la relecture le rend comme le
  commentaire avant la clé de l'entrée suivante — la position change une fois, puis le fichier est
  stable (FR-013) ;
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
