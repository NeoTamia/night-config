# Research : conservation des commentaires YAML et TOML

**Date** : 2026-12-03 · **Spec** : [spec.md](spec.md) · **Plan** : [plan.md](plan.md)

Les constats « vérifiés » ont été reproduits sur `dev` (`ab68f27`), avec SnakeYAML Engine 2.10 et
les jars construits du fork. Les décisions marquées « provisoire » dépendent des questions Q1 à Q4
de la spec ; la section « Si la réponse change » de chaque décision dit ce qui bouge.

---

## R1. Où ranger les nouveaux commentaires

**Décision** : un objet de mise en page par section, `CommentLayout` (fichier nouveau, propre au
fork). Il contient, pour les entrées **directes** de la section :
- le commentaire en fin de ligne de chaque entrée ;
- le nombre de lignes vides avant chaque entrée (Q3) ;
- les commentaires d'éléments de liste (Q2) ;
- le pied de la section et le nombre de lignes vides avant ce pied.

Le commentaire au-dessus d'une entrée reste dans le stockage actuel (`commentMap`, `getComment` /
`setComment`) et n'est pas copié dans `CommentLayout`. L'en-tête reste `getHeaderComment` (existant
dans le fork).

Accès : une seule méthode par défaut ajoutée à chaque interface.
- `UnmodifiableCommentedConfig.getCommentLayout()` rend une vue en lecture seule, ou `null` si
  l'implémentation ne gère pas la mise en page.
- `CommentedConfig.getCommentLayout()` rend la vue modifiable (type de retour covariant).

**Raison** :
- **Divergence minimale** (constitution I) : chaque implémentation ou enveloppe de `CommentedConfig`
  (17 classes dans `core`, presque toutes issues de l'origine) n'a qu'**une** méthode à déléguer, au
  lieu d'une dizaine (lecture, écriture, suppression × positions × surcharges `String` / `List`).
- **Compatibilité** : une méthode par défaut est autorisée par japicmp (`METHOD_NEW_DEFAULT`). Une
  implémentation tierce compile toujours (FR-023) ; elle rend `null`, et les écrivains se comportent
  alors comme aujourd'hui.
- `getComment` / `setComment` gardent exactement leur sens (FR-020).

**Alternatives écartées** :
- *Méthodes par position directement sur `CommentedConfig`* (`getInlineComment(path)`…) : une
  dizaine de méthodes à surcharger dans 17 classes, donc beaucoup plus de lignes modifiées dans des
  fichiers d'origine.
- *Méthodes abstraites, comme l'a fait le fork pour l'en-tête* : cela casse la compilation des
  implémentations tierces, et japicmp échoue (`failOnSourceIncompatibility`).
- *Encoder la position dans le texte du commentaire existant* : cela change le sens de
  `getComment`, et NTConfig lirait des marqueurs.

**Si la réponse à Q1 change** (modèle BoostedYAML complet : avant / fin de ligne / après, × clé /
valeur) : `CommentLayout` gagne les cases « après » et « valeur », et l'attribution YAML de R4
distingue le commentaire de la clé de celui de la valeur. L'architecture (un objet par section)
reste la même.

## R2. Accès pour l'intégrateur (US4)

**Décision** : une classe utilitaire nouvelle, `ConfigComments` (fichier du fork). Elle porte les
opérations transverses :
- `copyAll(source, target)` : recopie récursive de tous les commentaires (au-dessus, mise en page,
  en-tête) vers un arbre de même forme. Les entrées absentes de la cible sont ignorées.
- `move(config, fromPath, toPath)` : déplace tous les commentaires d'une entrée.
- des raccourcis par chemin, `inline(config, path)` et `setInline(config, path, text)`, qui
  descendent dans les sous-sections jusqu'à celle qui porte la mise en page.

`CommentedConfig.putAllComments(…)`, une méthode d'origine, n'est pas modifiée : elle continue de ne
copier que les commentaires au-dessus.

**Raison** : FR-021 et FR-022 sans toucher au comportement d'une méthode existante. Un seul fichier
nouveau. NTConfig remplace sa copie manuelle (`UserComments.copy`) et sa relecture du texte du
fichier par `ConfigComments.copyAll`.

## R3. Commentaires des éléments de liste (provisoire, Q2)

**Décision** : `CommentLayout` stocke, pour une entrée de type liste, un tableau de commentaires
(au-dessus et en fin de ligne) **et une empreinte de la liste lue** : sa taille et le
`hashCode` de chaque élément. À l'écriture, les commentaires ne sont utilisés que si la liste
courante a la même empreinte ; sinon ils sont ignorés et non écrits (scénario 2 de US5).

Les listes de sections (liste de tables en YAML, `[[array]]` en TOML) n'utilisent pas ce mécanisme :
leurs éléments sont des sections, qui ont déjà leurs propres commentaires.

**Si Q2 = hors périmètre** : on retire de `CommentLayout` les cases « élément de liste », la
lecture des commentaires dans les séquences YAML et dans `ArrayParser`, et l'écriture TOML des
listes sur plusieurs lignes. Environ un quart des tâches de format disparaît.

## R4. YAML : lecture (vérifié)

Constats sur `Compose` avec `setParseComments(true)` :

| Texte | Où SnakeYAML Engine range le commentaire |
|---|---|
| `# …` au-dessus d'une clé | `blockComments` du nœud de la **clé** |
| ligne vide | `CommentLine` de type `BLANK_LINE` dans ces mêmes `blockComments` |
| `a: 1 # …` | `inLineComments` du nœud de la **valeur** |
| `t: # …` (section) | `inLineComments` du nœud de la **clé** |
| `- 1 # …`, `# …` au-dessus d'un élément | `inLineComments` et `blockComments` du nœud de l'élément |
| `# …` après la dernière clé du document | `endComments` du `MappingNode` **racine** |
| `# …` après la dernière clé d'une section imbriquée, suivie d'une clé de niveau supérieur | `blockComments` de cette clé suivante |
| idem, en fin de document | `endComments` de la racine, mêlés au pied de la racine |

Chaque `CommentLine` porte sa colonne (`getStartMark()`, vérifié : `@2` pour un commentaire indenté
de deux espaces).

**Décision** : `YamlParser` (fichier du fork) attribue chaque ligne de commentaire selon la spec :
- **en-tête** : à la première clé, les lignes `BLOCK` qui précèdent le premier `BLANK_LINE`
  (provisoire, Q4) ;
- **fin de ligne** : `inLineComments` de la valeur, ou de la clé pour une section ;
- **lignes vides** : le nombre de `BLANK_LINE` en tête des `blockComments` (Q3). Une ligne vide au
  milieu d'un bloc est comptée avec les lignes vides d'avant le bloc ;
- **pied de section** : une ligne `BLOCK` dont la colonne est **supérieure** à celle de la clé qui
  la porte appartient au pied de la section dont l'indentation correspond. Les `endComments` de la
  racine sont répartis de la même manière ;
- le reste des `blockComments` d'une clé est son commentaire au-dessus.

Le texte d'une ligne est la valeur de la `CommentLine`, privée d'une seule espace initiale. Le
découpage actuel (`trim()`) est retiré (FR-012).

## R5. YAML : écriture (vérifié)

Constats sur l'émetteur de SnakeYAML Engine (`Dump.dumpNode` avec `setDumpComments(true)`) :
- **écrits correctement** : le commentaire au-dessus d'une clé, le commentaire de fin de ligne
  d'une valeur et celui d'une section, les lignes vides (`BLANK_LINE`), et le pied de la racine ;
- **élément de liste** : le commentaire au-dessus d'un élément est écrit sur la ligne du tiret
  (`- # above item`, valeur à la ligne suivante). Le texte se relit correctement, donc l'aller-retour
  est stable. La forme est inhabituelle mais acceptable ;
- **pied d'une section imbriquée**, placé dans les `endComments` du `MappingNode` : il est écrit en
  **colonne 0**, puis relu comme commentaire de la clé suivante de niveau supérieur. C'est une perte
  de place, donc FR-002 n'est pas tenu.

En revanche, une suite d'événements construite par le fork, avec un `CommentEvent(BLOCK)` émis
**avant** le `MappingEndEvent` de la section, est écrite à l'indentation de la section, à chaque
niveau (vérifié : `  # end of t`, `  # end of u`, `# end of root`).

**Décision** : `YamlWriter` (fichier du fork) produit lui-même les événements, à partir de la
configuration, et les passe à `org.snakeyaml.engine.v2.emitter.Emitter`. Il ne construit plus d'arbre
de `Node` pour `Dump`. Les styles et réglages (`DumpSettings`) sont les mêmes qu'aujourd'hui. Les
autres sortes de commentaires sont émises par `CommentEvent`, comme le fait le sérialiseur de
SnakeYAML Engine.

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
- `TableParser` : le commentaire qui suit la valeur sur la même ligne va dans `CommentLayout`, en fin
  de ligne. Il ne va plus dans les commentaires du dessus. Le nombre de lignes vides avant une entrée
  est compté pendant le saut des lignes inutiles (Q3).
- `TomlParser` :
  - `[table] # …` : commentaire de fin de ligne de la table ;
  - commentaires entre la dernière entrée d'une table et l'en-tête de table suivant : la partie
    **séparée de l'en-tête suivant par une ligne vide** est le pied de la table qui se termine. La
    partie **collée** à l'en-tête suivant est le commentaire au-dessus de cette table. C'est la même
    règle de ligne vide que pour l'en-tête du fichier (provisoire, Q4). Ainsi `# Database` juste au-
    dessus de `[database]` reste son commentaire, comme aujourd'hui (FR-020) ;
  - commentaires restant à la fin du fichier : pied de la racine (fin de fichier) ;
  - en-tête : il n'est plus aussi attribué à la première entrée (Q4).
- `ArrayParser` : il conserve les commentaires au-dessus et en fin de ligne de chaque élément
  (Q2).
- Le texte d'une ligne est conservé après `#` et une espace facultative. L'espace parasite
  (`#  above a`) est corrigée.

**Limites propres à TOML** (rien dans le texte ne les lève) :
- un pied **sans ligne vide** avant la table suivante est relu comme commentaire au-dessus de cette
  table. L'écrivain écrit donc toujours une ligne vide entre un pied et l'en-tête de table suivant ;
- le pied d'une table qui **a des sous-tables** est écrit après ses entrées simples, donc avant la
  première sous-table, puis relu par la règle précédente : pied, si une ligne vide les sépare. Le
  texte reste stable dès la deuxième écriture (SC-002).

## R7. TOML : écriture

**Décision** :
- `TableWriter` et `TomlWriter` écrivent :
  - le commentaire de fin de ligne après la valeur (`key = value # …`) et après l'en-tête de table
    (`[t] # …`) ;
  - le pied après la dernière entrée simple de la table ;
  - le pied de la racine en fin de fichier, après toutes les tables ;
  - les lignes vides mémorisées (Q3).
- `ArrayWriter` écrit une liste sur plusieurs lignes **uniquement** si au moins un de ses éléments a
  un commentaire conservé (R3) ; sinon, la forme reste `[1, 2]`.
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
