# Research : conservation des commentaires YAML et TOML

**Date** : 2026-12-03 · **Spec** : [spec.md](spec.md) · **Plan** : [plan.md](plan.md)

Les constats « vérifiés » ont été reproduits sur `dev` (`ab68f27`), avec SnakeYAML Engine 2.10 et
les jars construits du fork. Ceux sur BoostedYAML viennent de son code et de son exécution : dépôt cloné
(`git clone --depth 1 https://github.com/dejvokep/boostedyaml`), **étiquette `v1.3.8`**, la dernière
publiée, compilée contre SnakeYAML Engine 2.10, puis exécutée sur des fichiers de référence. Les
citations `chemin/fichier.java:ligne` ci-dessous sont celles de cette étiquette ; la branche par
défaut du dépôt a le même code, à une vingtaine de lignes près dans `Block.java` et
`ExtendedRepresenter.java`, et les essais donnent le même résultat sur les deux.

Q1 à Q4 sont **répondues** et appliquées dans tous les documents. Q2 a **changé de réponse** après la
session 2026-12-03 : elle retient désormais YAML d'abord, TOML inchangé. R3 garde la comparaison avec
BoostedYAML et les mesures du moteur qui fondent cette réponse, et liste les deux solutions écartées.

---

## R1. Où ranger les nouveaux commentaires

**Décision** : un objet de mise en page par section, `CommentLayout` (fichier nouveau, propre au
fork). Il porte le modèle de commentaires de BoostedYAML, c'est-à-dire `Comments.Position`
(`BEFORE`, `INLINE`, `AFTER`) croisé avec `NodeRole` (`KEY`, `VALUE`)
(`src/main/java/dev/dejvokep/boostedyaml/block/Comments.java:46-93`,
`src/main/java/dev/dejvokep/boostedyaml/utils/format/NodeRole.java:21-29`), que `Block` stocke en six
listes (`src/main/java/dev/dejvokep/boostedyaml/block/Block.java:42-44`). Pour les entrées
**directes** de la section, `CommentLayout` contient donc :

- six positions par entrée : avant la clé, en fin de ligne de la clé, après la clé, avant la valeur,
  en fin de ligne de la valeur, après la valeur ;
- le nombre de lignes vides avant chaque entrée (Q3) ;
- le pied de la section et le nombre de lignes vides avant ce pied.

Deux exceptions, pour ne pas dupliquer ce qui existe :
- « avant la clé » **reste** dans le stockage actuel (`commentMap`, `getComment` / `setComment`) et
  n'est pas recopié dans `CommentLayout` ;
- l'en-tête reste `getHeaderComment` (existant dans le fork).

Accès : une seule méthode par défaut ajoutée à chaque interface, `getCommentLayout()`, puis les
lecteurs et écrivains par position sur la mise en page.
- `UnmodifiableCommentedConfig.getCommentLayout()` rend une vue en lecture seule, ou `null` si
  l'implémentation ne gère pas la mise en page.
- `CommentedConfig.getCommentLayout()` rend la vue modifiable (type de retour covariant).

**Raison** :
- **Divergence minimale** (constitution I) : chaque implémentation ou enveloppe de `CommentedConfig`
  (17 classes dans `core`, presque toutes issues de l'origine) n'a qu'**une** méthode à déléguer, au
  lieu d'une trentaine (six positions × lecture, écriture, suppression × surcharges `String` / `List`).
- **Compatibilité** : une méthode par défaut est autorisée par japicmp (`METHOD_NEW_DEFAULT`). Une
  implémentation tierce compile toujours (FR-023) ; elle rend `null`, et les écrivains se comportent
  alors comme aujourd'hui.
- `getComment` / `setComment` gardent exactement leur sens (FR-020), et la position « avant la clé »
  n'est stockée qu'une fois.
- Le découpage suit celui de la référence : un objet par section, six positions par entrée, ce qui
  rend la comparaison avec BoostedYAML directe (R3).

**Alternatives écartées** :
- *Méthodes par position directement sur `CommentedConfig`* (`getInlineValueComment(path)`…) : une
  trentaine de méthodes à surcharger dans 17 classes, donc beaucoup plus de lignes modifiées dans des
  fichiers d'origine.
- *Méthodes abstraites, comme l'a fait le fork pour l'en-tête* : cela casse la compilation des
  implémentations tierces, et japicmp échoue (`failOnSourceIncompatibility`).
- *Encoder la position dans le texte du commentaire existant* : cela change le sens de
  `getComment`, et NTConfig lirait des marqueurs.
- *Positions par entrée sans rôle de nœud*, l'ancienne réponse à Q1, depuis remplacée (un seul « en fin de
  ligne », pas d'« après ») : écartée par Q1, qui retient le modèle complet.

**Q1 est répondue** : les six positions sont retenues. Le plan, [data-model.md](data-model.md) § 2,
et le contrat [comment-layout-api](contracts/comment-layout-api.md) § 3 les décrivent. Q2, répondue
elle aussi, tranche le seul cas qui aurait demandé un stockage à part : les commentaires d'éléments de
liste n'en ont pas (R3).

## R2. Accès pour l'intégrateur (US4)

**Décision** : une classe utilitaire nouvelle, `ConfigComments` (fichier du fork). Elle porte les
opérations transverses :
- `copyAll(source, target)` : recopie récursive de tous les commentaires (en-tête, commentaires avant
  la clé, six positions de la mise en page) vers un arbre de même forme. Les entrées absentes de la
  cible sont ignorées.
- `move(config, fromPath, toPath)` : déplace toutes les positions d'une entrée.
- des raccourcis par chemin, `get(config, path, position)` / `set(config, path, position, text)`, qui
  descendent dans les sous-sections jusqu'à celle qui porte la mise en page.

`CommentedConfig.putAllComments(…)`, une méthode d'origine, n'est pas modifiée : elle continue de ne
copier que les commentaires avant la clé.

**Raison** : FR-021 et FR-022 sans toucher au comportement d'une méthode existante. Un seul fichier
nouveau. NTConfig remplace sa copie manuelle (`UserComments.copy`) et sa relecture du texte du
fichier par `ConfigComments.copyAll`.

## R3. Commentaires des éléments de liste : comparaison avec BoostedYAML (Q2, répondue : YAML par élément, TOML replié)

### Le moteur les garde

BoostedYAML lit les commentaires avec SnakeYAML Engine (`setParseComments(true)`,
`src/main/java/dev/dejvokep/boostedyaml/settings/loader/LoaderSettings.java:88`). Le moteur les range
sur chaque nœud d'élément. Pour

```yaml
list:
  # above 1
  - 1 # inline 1
  - 2
```

`Compose` avec `setParseComments(true)` donne, sur le nœud du **premier élément**,
`blockComments = [# above 1]` et `inLineComments = [# inline 1]` ; sur le second, les deux listes sont
vides (essai). **Le moteur conserve donc la place de chaque commentaire d'élément.** La perte vient de
BoostedYAML, pas de SnakeYAML Engine.

### BoostedYAML les déplace

1. Une liste n'a pas de blocs par élément : `Section.init` ne crée un `Section` que si la valeur
   construite est une `Map`, sinon un `TerminatedBlock(keyNode, valueNode, value)` — une séquence
   entière est **un** bloc (`src/main/java/dev/dejvokep/boostedyaml/block/implementation/Section.java:213-219`).
2. `Block.init` prend les commentaires du nœud de valeur
   (`src/main/java/dev/dejvokep/boostedyaml/block/Block.java:118-124`), puis `collectComments`
   descend dans chaque élément de la séquence et ajoute ses commentaires à la **même** liste, celle
   du « avant la valeur » du bloc
   (`src/main/java/dev/dejvokep/boostedyaml/block/Block.java:136-165`, boucle des éléments lignes
   147-154) ; les `IN_LINE` y sont convertis en `BLOCK`
   (`src/main/java/dev/dejvokep/boostedyaml/block/Block.java:176-184`).
3. À l'écriture, `ExtendedRepresenter.applyComments` pose cette liste en `blockComments` du nœud de la
   séquence (`src/main/java/dev/dejvokep/boostedyaml/engine/ExtendedRepresenter.java:183-206`), et
   n'accepte un `IN_LINE` que sur un scalaire en style bloc
   (`src/main/java/dev/dejvokep/boostedyaml/engine/ExtendedRepresenter.java:240-242`).

### Résultat mesuré

Entrée de gauche, sortie de `YamlDocument.create(...).dump()` à droite :

| Fichier lu | Réécrit par BoostedYAML |
|---|---|
| `list:`<br>`  # above 1`<br>`  - 1 # inline 1`<br>`  # above 2`<br>`  - 2` | `list:`<br>`  # above 1`<br>`  # inline 1`<br>`  # above 2`<br>`  - 1`<br>`  - 2` |

Le texte est conservé ; ni la position par élément, ni la distinction fin de ligne / bloc ne le sont.
Après modification de la liste (ajout d'un élément), les trois lignes restent au-dessus du premier
élément : elles appartiennent à l'entrée, pas aux éléments. La seconde réécriture est identique à la
première — la place obtenue est stable dès la première écriture.

Trois conséquences pour cette spec :
- ce n'est pas une perte de texte, mais un déplacement visible : c'est un repli acceptable, et c'est
  ce que fait le YAML quand la liste a changé, et le TOML toujours (FR-014) ;
- ces commentaires sont exactement la position « avant la valeur » de l'entrée, qui existe déjà
  (FR-001) : le repli ne demande aucun type nouveau ;
- BoostedYAML n'est donc plus le modèle dans le seul cas où le moteur fait mieux que lui : la liste
  YAML inchangée.

### SnakeYAML Engine seul (vérifié, 2.10)

Essai complémentaire, fait avec snakeyaml-engine 2.10 seul (`Parse`, `Compose`, `Dump.dumpNode` avec
`setDumpComments(true)`), sans BoostedYAML : jusqu'où le moteur va-t-il de lui-même ?

**Lecture** : il garde la place de chaque commentaire d'élément. Pour une séquence, les événements
sont `=COM BLOCK above 1`, `=VAL 1`, `=COM IN_LINE inline 1`, … ; après `Compose`, chaque
`ScalarNode` d'élément porte ses propres `blockComments` et `inLineComments`, et le `SequenceNode`
lui-même n'en porte aucun.

**Écriture** : `Dump.dumpNode` écrit le commentaire de fin de ligne à sa place, mais un commentaire de
bloc au-dessus d'un élément sort **après** l'indicateur `- `, la valeur passant à la ligne suivante :

```yaml
list:
  - # above 1
    1 # inline 1
  - # above 2
    2 # inline 2
```

C'est du YAML valide, et une seconde écriture est identique (stable). Les réglages d'indentation
(`setIndicatorIndent`, `setIndentWithIndicator`) ne changent pas cette place ; réémettre tels quels les
événements lus donne la même sortie (avec, en plus, le premier commentaire mal placé). Retirer un
élément retire ses commentaires et laisse les autres en place.

**Conséquence pour cette spec** : le chargement de haut niveau (`Load`) rend la séquence sous forme de
`ArrayList` Java et perd tous les commentaires d'éléments. night-config stocke ses listes comme des
`List` Java : garder un commentaire par élément demande donc un stockage par index, avec une empreinte
de la liste lue, et l'association à l'élément est perdue dès que la liste change. C'est un coût
acceptable en YAML, où le moteur fournit déjà les commentaires par nœud et sait les réécrire à leur
place, et inutile en TOML. Le replacer exactement où il était demanderait de corriger l'émetteur du
moteur dans le fork : la mise en page `- # …` est donc **acceptée**, et la place d'origine des
commentaires d'éléments est hors périmètre.

### Décision (Q2, répondue : YAML par élément, TOML replié)

**YAML, liste inchangée depuis la lecture** : `CommentLayout.listComments` (clé directe →
`ListComments`) range le commentaire du dessus et celui de fin de ligne par index, avec l'empreinte de
la liste lue (taille et `hashCode` de chaque élément). À l'écriture, `YamlWriter` émet un
`CommentEvent(BLOCK)` avant l'élément et un `CommentEvent(IN_LINE)` après lui, **seulement si** la
liste courante a la même empreinte. Le moteur écrit alors `- # above 1` puis la valeur sur la ligne
suivante (mesuré ci-dessus), et une seconde écriture est identique à la première. La mise en page du
fichier d'origine n'est pas retrouvée, et c'est accepté : l'émetteur du moteur n'est pas corrigé dans
le fork.

**YAML, liste modifiée** (empreinte différente) : les commentaires par élément ne sont pas perdus. Ils
sont repliés dans `beforeValue` de l'entrée, dans l'ordre du fichier — index croissant, `above` puis
`inline` —, ceux de fin de ligne devenant des lignes de bloc : c'est exactement le comportement de
BoostedYAML mesuré ci-dessus. Ce repli est ce qui garantit qu'aucun texte n'est perdu.

**TOML, inchangé** : les commentaires d'éléments sont repliés dans les commentaires « avant » de
l'entrée et la liste garde sa forme en ligne (`x = [1, 2]`), sans écriture multi-ligne. TOML sert
surtout à des configurations de mod, les commentaires à l'intérieur d'un tableau entre crochets y sont
rares, et night-config d'origine (utilisé par NeoForge) ne les a jamais pris en charge.

### Solutions écartées

- **Le comportement de BoostedYAML pour les deux formats** (l'ancienne réponse à Q2) : écartée, parce
  que le moteur YAML sait déjà garder la place par élément dès qu'une empreinte de la liste est
  conservée ; TOML, lui, garde cette réponse.
- **L'écriture TOML des listes sur plusieurs lignes**, pour garder une place par élément en TOML :
  écartée, parce que ces commentaires y sont rares, que la forme `x = [1, 2]` est celle d'aujourd'hui,
  et qu'elle aurait touché `ArrayWriter` et la mise en page des fichiers non commentés.

## R4. YAML : lecture (vérifié)

Constats sur `Compose` avec `setParseComments(true)` :

| Texte | Où SnakeYAML Engine range le commentaire | Position du modèle (Q1) |
|---|---|---|
| `# …` au-dessus d'une clé | `blockComments` du nœud de la **clé** | avant la clé |
| ligne vide | `CommentLine` de type `BLANK_LINE` dans ces mêmes `blockComments` | lignes vides |
| `a: 1 # …` | `inLineComments` du nœud de la **valeur** | en fin de ligne de la valeur |
| `t: # …` (section) | `inLineComments` du nœud de la **clé** | en fin de ligne de la clé |
| `# …` entre `t:` et sa première clé | `blockComments` de la clé de la première entrée | avant la clé de cette entrée (FR-005) |
| `- 1 # …` | `inLineComments` du nœud de l'**élément** | en fin de ligne de l'élément, par index (R3) |
| `# …` au-dessus d'un élément | `blockComments` du nœud de l'**élément** | au-dessus de l'élément, par index (R3) |
| ce que le moteur met dans `endComments` d'un nœud | `endComments` du nœud | après la clé, ou après la valeur |
| `# …` après la dernière clé du document | `endComments` du `MappingNode` **racine** | pied de la racine (fin de fichier) |
| `# …` après la dernière clé d'une section imbriquée, suivie d'une clé de niveau supérieur | `blockComments` de cette clé suivante | pied de section, d'après l'indentation |
| idem, en fin de document | `endComments` de la racine, mêlés au pied de la racine | pied de section, d'après l'indentation |

Chaque `CommentLine` porte sa colonne (`getStartMark()`, vérifié : `@2` pour un commentaire indenté
de deux espaces).

**Décision** : `YamlParser` (fichier du fork) attribue chaque ligne de commentaire à une des six
positions de la spec :
- **avant la clé** : le reste des `blockComments` de la clé (ce que `getComment` renvoie déjà) ;
- **en fin de ligne de la clé** : `inLineComments` du nœud de la clé — c'est `t: # …`, et c'est aussi
  ce que la référence y range (`Block.java:111`) ;
- **après la clé** : `endComments` du nœud de la clé ;
- **avant la valeur** : `blockComments` du nœud de la valeur ; pour une liste, les commentaires des
  éléments y sont repliés quand l'empreinte ne correspond plus (R3) ;
- **en fin de ligne de la valeur** : `inLineComments` du nœud de la valeur — c'est `a: 1 # …` ;
- **commentaires d'éléments de liste** : `blockComments` et `inLineComments` du nœud de chaque
  élément d'une séquence, rangés par index dans `listComments`, avec l'empreinte de la liste lue
  (R3) ;
- **après la valeur** : `endComments` du nœud de la valeur, sauf ceux de la dernière entrée d'une
  section, qui sont le pied de cette section (même place dans le fichier ; le pied l'emporte, pour
  qu'il survive à la suppression des entrées) ;
- **en-tête** : les lignes `BLOCK` qui précèdent le premier `BLANK_LINE` de la première clé (Q4,
  répondue) ;
- **lignes vides** : le nombre de `BLANK_LINE` en tête des `blockComments` (Q3, répondue). Une ligne
  vide au milieu d'un bloc est comptée avec les lignes vides d'avant le bloc ;
- **pied de section** : une ligne `BLOCK` dont la colonne est **supérieure** à celle de la clé qui la
  porte appartient au pied de la section dont l'indentation correspond. Les `endComments` de la racine
  sont répartis de la même manière.

Les positions « valeur » ne sont pas remplies pour une entrée dont la valeur est une section (FR-005) :
une ligne placée entre `section:` et sa première clé est rangée par le moteur dans les
`blockComments` du nœud de **cette clé**, pas sur le `MappingNode` de la section, dont la liste reste
vide (mesuré sur SnakeYAML Engine 2.10, ligne indentée ou en colonne 0) : c'est le commentaire avant
la clé de cette première entrée.

Le texte d'une ligne est la valeur de la `CommentLine`, privée d'une seule espace initiale. Le
découpage actuel (`trim()`) est retiré (FR-012).

## R5. YAML : écriture (vérifié)

Constats sur l'émetteur de SnakeYAML Engine (`Dump.dumpNode` avec `setDumpComments(true)`) :
- **écrits correctement** : le commentaire au-dessus d'une clé, le commentaire de fin de ligne d'une
  valeur et celui d'une clé (section), les lignes vides (`BLANK_LINE`), et le pied de la racine ;
- **élément de liste commenté** : un `blockComments` posé sur le nœud de la **séquence** est écrit
  au-dessus du premier élément, à l'indentation des éléments (vérifié sur BoostedYAML, R3 : les trois
  lignes de commentaire sortent avant `- 1`) — c'est la forme du repli ; un `blockComments` posé sur le
  **nœud de l'élément** est écrit après l'indicateur `- `, la valeur passant à la ligne suivante, et
  un `inLineComments` du même nœud reste en fin de ligne (mesuré dans R3, « SnakeYAML Engine seul ») —
  c'est la forme par élément ;
- **pied d'une section imbriquée**, placé dans les `endComments` du `MappingNode` : il est écrit en
  **colonne 0**, puis relu comme commentaire de la clé suivante de niveau supérieur. C'est une perte
  de place, donc FR-002 n'est pas tenu.

En revanche, une suite d'événements construite par le fork, avec un `CommentEvent(BLOCK)` émis
**avant** le `MappingEndEvent` de la section, est écrite à l'indentation de la section, à chaque
niveau (vérifié : `  # end of t`, `  # end of u`, `# end of root`).

**Décision** : `YamlWriter` (fichier du fork) produit lui-même les événements, à partir de la
configuration, et les passe à `org.snakeyaml.engine.v2.emitter.Emitter`. Il ne construit plus d'arbre
de `Node` pour `Dump`. Les styles et réglages (`DumpSettings`) sont les mêmes qu'aujourd'hui.

Les six positions se traduisent ainsi, dans l'ordre de la référence
(`ExtendedRepresenter.java:183-206`) : « avant la clé » et « avant la valeur » en
`CommentEvent(BLOCK)` avant le `ScalarEvent` correspondant, « après la clé » et « après la valeur » en
`CommentEvent(BLOCK)` après lui, « en fin de ligne » en `CommentEvent(IN_LINE)` après le `ScalarEvent`.
S'y ajoutent, pour une liste dont l'empreinte correspond, un `CommentEvent(BLOCK)` avant le
`ScalarEvent` de chaque élément et un `CommentEvent(IN_LINE)` après lui (R3, décision Q2) ; et, pour
une liste dont l'empreinte ne correspond plus, la suite de `CommentEvent(BLOCK)` du repli, au-dessus de
la **clé** de l'entrée, dans l'ordre du fichier.

Une entrée dont la valeur est une séquence écrite en bloc ne peut pas porter « après la clé » ni
« avant la valeur » entre la ligne de la clé et le premier `- ` : mesuré, le moteur rattache cette
ligne à l'**élément 0** (R3, « SnakeYAML Engine seul »), qui l'emporterait avec lui. `YamlWriter` les
replie donc au-dessus de la ligne de la clé, juste après le commentaire avant la clé, dans cet ordre :
avant la clé, « après la clé », « avant la valeur », puis les commentaires d'éléments repliés quand la
liste a changé. La relecture rend le bloc entier comme commentaire avant la clé : la position change
une fois, puis la seconde écriture est identique (FR-013). Le cas `list-positions.*` en donne le
texte, les deux positions étant posées par programme.

Une entrée dont la valeur est une **section** ne peut pas porter « après la clé » après le nœud de la
clé pour la même raison : mesuré, un `CommentEvent(BLOCK)` émis après le `ScalarEvent` de la clé et
avant le `MappingStartEvent` de la section sort à l'indentation de la section, entre `section:` et sa
première clé, et se relit dans les `blockComments` de cette première clé (R4). `YamlWriter` le replie
donc au-dessus de la ligne de la clé, juste après le commentaire avant la clé : les deux lignes
sortent à l'indentation de la clé, se relisent comme un seul commentaire avant la clé de `section`,
et la seconde écriture est identique (FR-013). Le cas `section-positions.*` en donne le texte, la
position étant posée par programme.
Quand une position ne peut pas être écrite à sa place — un `IN_LINE` sur une valeur qui n'est pas un
scalaire, par exemple une table en ligne — `YamlWriter` la replie en commentaire de bloc juste
au-dessus, comme le fait la référence (`ExtendedRepresenter.java:194-205`) : rien n'est perdu, la
position retombe sur « avant ».

**Alternatives écartées** :
- *Post-traiter le texte émis pour réindenter les pieds* : c'est fragile, car on ne distingue pas un
  pied de section d'un commentaire au-dessus de la clé suivante dont le texte est identique.
- *Écrire le YAML à la main, comme l'écrivain TOML* : il faudrait réimplémenter les règles de
  citation des scalaires de SnakeYAML Engine.

## R6. TOML : lecture

**Constats** :
- `TableParser.parseNormal` (lignes 74 à 81) ajoute le commentaire lu après la valeur à la liste des
  commentaires du dessus, puis attribue le tout à la clé. C'est la fusion observée.
- `TomlParser` attribue les commentaires placés avant `[table]` au-dessus de la table.
- `ArrayParser` saute les commentaires (`Toml.readUseful`).
- Les commentaires de fin de fichier sont perdus.
- L'en-tête est à la fois lu par `parseHeaderComment` et attribué à la première clé.

**Décision** (fichiers d'origine : modification limitée à l'attribution) :

TOML n'a **pas** de nœuds distincts pour la clé et la valeur : `key = value` est une seule ligne. Il
ne porte donc que **trois** des six positions du modèle, et les deux positions jumelles de chaque
place physique y sont fusionnées à la lecture ([data-model.md](data-model.md) § 6) :

| Place physique TOML | Positions du modèle qui y tombent | Relue comme |
|---|---|---|
| lignes `#` au-dessus de `key =` ou `[table]` | avant la clé, avant la valeur | avant la clé |
| ` # …` en fin de ligne | en fin de ligne de la clé, de la valeur | en fin de ligne de la valeur (entrée simple), de la clé (`[table] # …`) |
| lignes `#` après l'entrée | après la clé, après la valeur, pied de table | pied de table, ou avant la clé de l'entrée suivante (règle de la ligne vide) |

- `TableParser` : le commentaire qui suit la valeur sur la même ligne va dans `CommentLayout`, en fin
  de ligne de la valeur. Il ne va plus dans les commentaires du dessus. Le nombre de lignes vides
  avant une entrée est compté pendant le saut des lignes inutiles (Q3, répondue).
- `TomlParser` :
  - `[table] # …` : commentaire de fin de ligne de la clé de la table ;
  - commentaires entre la dernière entrée d'une table et l'en-tête de table suivant : la partie
    **séparée de l'en-tête suivant par une ligne vide** est le pied de la table qui se termine. La
    partie **collée** à l'en-tête suivant est le commentaire au-dessus de cette table. C'est la même
    règle de ligne vide que pour l'en-tête du fichier (Q4, répondue). Ainsi `# Database` juste au-
    dessus de `[database]` reste son commentaire, comme aujourd'hui (FR-020) ;
  - commentaires restant à la fin du fichier : pied de la **racine** (fin de fichier), comme en YAML.
    Après la dernière entrée de la dernière table, les lignes **indentées**, et celles en **colonne 0
    collées** à cette entrée (aucune ligne vide devant elles), sont le pied de la dernière table ; une
    ligne en **colonne 0 précédée d'une ligne vide** ouvre le pied de la racine, qui va jusqu'à la fin
    du fichier. Un fichier écrit à la main n'indente pas ses tables, d'où la règle de la ligne vide ;
    un fichier écrit par la bibliothèque indente le pied de ses tables, d'où la règle de l'indentation.
    Ce qui précède la première table n'est jamais un pied : c'est le commentaire au-dessus de cette
    table (FR-004) ;
  - en-tête : il n'est plus aussi attribué à la première entrée (Q4).
- `ArrayParser` : il garde le texte des commentaires d'éléments, replié dans la position « avant la
  valeur » de l'entrée ; aucune lecture par index, TOML n'en veut pas (R3, décision Q2).
- Le texte d'une ligne est conservé après `#` et une espace facultative. L'espace parasite
  (`#  above a`) est corrigée.

**Limites propres à TOML** (rien dans le texte ne les lève) :
- un pied **sans ligne vide** avant la table suivante est relu comme commentaire au-dessus de cette
  table. L'écrivain écrit donc toujours une ligne vide entre un pied et l'en-tête de table suivant ;
- le pied d'une table qui **a des sous-tables** est écrit après ses entrées simples, donc avant la
  première sous-table, puis relu par la règle précédente : pied, si une ligne vide les sépare. Le
  texte reste stable dès la deuxième écriture (SC-002) ;
- une configuration lue en YAML puis écrite en TOML perd la séparation clé / valeur : les positions
  jumelles sont écrites l'une après l'autre (R7) et la relecture les rend fusionnées. Le texte est
  conservé, la position se simplifie.

## R7. TOML : écriture

**Décision** :
- `TableWriter` et `TomlWriter` écrivent :
  - les commentaires « avant » (ceux de la clé puis ceux de la valeur, dans cet ordre) au-dessus de la
    ligne de l'entrée ;
  - les commentaires de fin de ligne après la valeur (`key = value # …`) et après l'en-tête de table
    (`[t] # …`), clé puis valeur sur la même ligne ;
  - les commentaires « après » (clé puis valeur) après l'entrée, suivis d'une ligne vide quand une
    autre entrée suit, pour qu'ils se relisent comme « après » et non comme « avant » de la suivante ;
  - le pied après la dernière entrée simple de la table ;
  - le pied de la racine en fin de fichier, après toutes les tables, en colonne 0 avec ses lignes
    vides devant lui, dont au moins une quand une table le précède ;
  - les lignes vides mémorisées (Q3, répondue).
- `ArrayWriter` ne change pas la forme des listes : la forme actuelle (`x = [1, 2]`) reste, et les
  commentaires d'éléments s'écrivent au-dessus de la ligne de la clé, repliés dans les commentaires
  « avant » (R3, décision Q2). Les commentaires par élément ne sont ni lus ni écrits en TOML, et
  l'écriture des listes sur plusieurs lignes reste hors périmètre.
- Pas de commentaire dans une table en ligne (comportement actuel).

## R8. Recouvrement avec la spec 001

- La spec 001 modifie `YamlParser` (sûreté, US2) et plusieurs fichiers du parseur TOML (reprises
  TOML 1.1 : `TableParser`, `TomlParser`, `StringParser`, `ValueParser`, `TemporalParser`).
- **Décision** : l'implémentation de cette spec commence **après la fusion de la spec 001 dans
  `dev`**, puis la branche est rebasée. Avant cela, seuls le corpus de tests et la partie `core`
  (`CommentLayout`, `ConfigComments`, délégations) peuvent avancer, car ils ne touchent pas les
  mêmes fichiers.
- La vérification japicmp de la spec 001 (dernière release publiée, bloquante sur les PR) sert
  aussi ici (FR-023, SC-004).
- Le registre de synchronisation de la spec 001 n'est pas touché. Les fichiers d'origine modifiés
  ici sont listés dans le plan, et chaque PR les justifie.

## R9. HOCON et JSON

**Décision** : aucun changement. HOCON lit et écrit les commentaires au-dessus et l'en-tête comme
aujourd'hui. Sa configuration rend une `CommentLayout` vide, que son écrivain ignore (FR-024).
