# Feature Specification: Conservation des commentaires YAML et TOML à l'aller-retour

**Feature Branch**: `spec/002-comment-roundtrip` (depuis `dev`)

**Created**: 2026-12-03

**Status**: Draft

**Input**: User description: « Conserver les commentaires des fichiers YAML et TOML lors d'un aller-retour lecture → écriture (au-dessus d'une clé, en fin de ligne, en fin de section ou de fichier, éventuellement sur les éléments de liste), à la manière de BoostedYAML, sans casser getComment/setComment, en limitant l'écart avec l'origine, et exposer ces commentaires à NTConfig. »

## Contexte : ce qui se passe aujourd'hui

Constat du 2026-12-03, sur `dev` (`ab68f27`). Un fichier contenant chaque sorte de commentaire a été lu puis réécrit, en YAML et en TOML.

| Commentaire dans le fichier | YAML aujourd'hui | TOML aujourd'hui |
|---|---|---|
| En-tête du fichier (bloc en tête, suivi d'une ligne vide) | lu, mais **dupliqué** : il devient aussi le commentaire de la première clé et sort deux fois à l'écriture | même défaut |
| Au-dessus d'une clé | conservé | conservé |
| En fin de ligne d'une clé (`port: 80 # …`, `port = 80 # …`) | **perdu** | rattaché à la bonne clé, mais **fusionné** avec le commentaire du dessus : il remonte au-dessus de la clé à l'écriture |
| En fin de ligne d'une section (`server: # …`, `[server] # …`) | **perdu** | **fusionné** dans le commentaire au-dessus de la section |
| Après la dernière clé d'une section | **perdu**, ou rattaché à la clé suivante de niveau supérieur | rattaché à la section suivante, sinon **perdu** |
| En fin de fichier | **perdu** | **perdu** |
| Sur un élément de liste | **perdu** | **perdu** |

Par ailleurs, en TOML, les lignes de commentaire qui suivent la première gardent une espace parasite
(`#  above a` à la réécriture).

BoostedYAML, la référence citée, classe chaque commentaire selon sa position par rapport à
l'élément (avant, en fin de ligne, après) et selon qu'il est attaché à la clé ou à la valeur. C'est
ce modèle qui est retenu (Q1) : la bibliothèque ne lit et n'écrit plus des « sortes » de commentaires
propres à chaque format, mais ces six positions.

## Clarifications

### Session 2026-12-03

Réponses de l'utilisateur. Les quatre questions sont tranchées et appliquées ici, dans le plan, le
modèle de données, les contrats et la recherche.

- **Q1 — granularité du modèle : répondue.** Le **modèle complet de BoostedYAML** : **avant**,
  **en fin de ligne** et **après**, chacun séparément pour la **clé** et pour la **valeur**. Soit six
  positions par entrée, plus les lignes vides, le pied de section et l'en-tête. C'est exactement le
  modèle de la référence : `Comments.Position` (`BEFORE`, `INLINE`, `AFTER`) croisé avec `NodeRole`
  (`KEY`, `VALUE`), et six listes de commentaires par bloc (research R1 et R3,
  `Block.java:42-44` de l'étiquette `v1.3.8`). Voir FR-001 à FR-005, le contrat
  [comment-layout-api](contracts/comment-layout-api.md) § 3, et [data-model.md](data-model.md) § 6
  pour la correspondance TOML : TOML n'a pas de nœuds distincts pour la clé et la valeur, il ne
  porte donc que trois de ces six positions.
- **Q2 — commentaires des éléments de liste : répondue : YAML d'abord, TOML inchangé.** Cette réponse
  **remplace** la précédente (« comme BoostedYAML »), qui ne gardait la place dans aucun des deux
  formats ; les faits mesurés de [research.md](research.md) R3 sont conservés, seule la décision
  change.
  - **YAML, liste inchangée depuis la lecture** : chaque élément garde ses propres commentaires,
    celui du dessus et celui de fin de ligne, repérés par leur index. C'est ce que le moteur sait
    rendre : à l'écriture, un commentaire de bloc est émis avant l'élément et un commentaire de fin
    de ligne après lui, et le moteur écrit `- # au-dessus 1` puis la valeur sur la ligne suivante.
    Cette mise en page est **celle du moteur**, pas celle du fichier d'origine ; elle est acceptée,
    l'émetteur du moteur n'est pas corrigé dans le fork. Une seconde écriture est identique à la
    première.
  - **YAML, liste modifiée** (empreinte différente : taille et hachage de chaque élément, notés à la
    lecture) : les commentaires par élément **ne sont pas perdus**. Ils retombent sur le comportement
    de BoostedYAML — repliés dans les commentaires « avant la valeur » de l'entrée qui porte la
    liste, dans l'ordre du fichier, ceux de fin de ligne devenant des lignes de bloc. Aucun texte de
    commentaire n'est perdu.
  - **TOML : réponse inchangée.** Pas de lecture par élément : ces commentaires sont repliés dans les
    commentaires « avant » de l'entrée, les listes restent en ligne (`x = [1, 2]`) et il n'y a pas
    d'écriture multi-ligne. Raison : TOML sert surtout à des configurations de mod, les commentaires
    à l'intérieur d'un tableau entre crochets y sont rares, et night-config d'origine (utilisé par
    NeoForge) ne les a jamais pris en charge.
  - **Conséquence documentaire** : une exigence nouvelle (FR-031) fait décrire ces limites et ces
    différences YAML / TOML dans la documentation utilisateur du fork.
- **Q3 — lignes vides : répondue : oui.** Le nombre de lignes vides avant chaque entrée et avant le
  pied de section est conservé (FR-015).
- **Q4 — règle de l'en-tête : répondue : oui.** Un bloc de commentaires en tête de fichier est
  l'**en-tête** quand il est suivi d'une ligne vide ; sinon il appartient à la première clé (FR-003).
  En TOML, la même règle départage un pied de table d'un commentaire au-dessus de la table suivante.

## Acteurs

- **Utilisateur final** : édite le fichier de configuration à la main et y écrit des commentaires.
- **Intégrateur** (NTConfig) : lit le fichier, reconstruit la configuration depuis son modèle, puis
  la réécrit. Il reprend les commentaires du fichier lors de cette réécriture et les déplace avec les
  clés lors des migrations.
- **Mainteneur du fork** : synchronise le fork avec le projet d'origine (spec 001).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Commentaires au-dessus et en fin de ligne conservés (Priority: P1)

Un utilisateur commente son fichier au-dessus des clés et en fin de ligne. Après une lecture puis une
réécriture par la bibliothèque, chaque commentaire est toujours là, au même endroit, avec le même
texte, en YAML comme en TOML.

**Why this priority**: c'est le cas le plus courant, et aujourd'hui les commentaires en fin de ligne
sont perdus (YAML) ou déplacés (TOML).

**Independent Test**: lire puis réécrire un fichier de référence qui contient des commentaires
au-dessus et en fin de ligne, sur des clés simples et sur des sections ; comparer le résultat au
fichier attendu.

**Acceptance Scenarios**:

1. **Given** un fichier YAML avec `port: 80 # port d'écoute`, **When** il est lu puis réécrit,
   **Then** la ligne réécrite porte `# port d'écoute` en fin de ligne, après la valeur.
2. **Given** le même cas en TOML (`port = 80 # port d'écoute`), **When** il est lu puis réécrit,
   **Then** le commentaire reste en fin de ligne et n'est plus fusionné avec le commentaire du dessus.
3. **Given** une clé qui a un commentaire au-dessus et un commentaire en fin de ligne, **When** le
   fichier est lu, **Then** les deux sont accessibles séparément, et le commentaire au-dessus est
   celui que renvoie l'accès existant aux commentaires.
4. **Given** une section commentée en fin de ligne (`server: # …` ou `[server] # …`), **When** le
   fichier est lu puis réécrit, **Then** le commentaire reste en fin de ligne de la section.
5. **Given** un commentaire de plusieurs lignes au-dessus d'une clé, **When** il est réécrit,
   **Then** chaque ligne garde son texte, sans espace ajoutée ou retirée après le marqueur de
   commentaire.
6. **Given** une entrée YAML qui porte un commentaire au-dessus de sa clé, un commentaire en fin de
   ligne de sa clé (`server: # clé`) et un commentaire en fin de ligne de sa valeur
   (`port: 80 # valeur`), **When** le fichier est lu, **Then** les trois sont accessibles séparément
   et chacun est réécrit à sa place.
7. **Given** la même configuration réécrite en TOML (clé et valeur sur une seule ligne), **When**
   elle est écrite, **Then** les commentaires de clé et de valeur d'une même position physique sont
   écrits l'un après l'autre sans perte de texte, et la relecture du TOML les rend en une seule
   position (TOML ne distingue pas la clé de la valeur).

---

### User Story 2 - En-tête du fichier distinct du premier commentaire (Priority: P1)

Un fichier commence par un bloc de commentaires (licence, description), suivi d'une ligne vide, puis
d'une clé commentée. Après lecture et réécriture, l'en-tête apparaît une seule fois, et le
commentaire de la première clé reste le sien.

**Why this priority**: défaut actuel dans les deux formats. NTConfig le contourne aujourd'hui en
relisant lui-même le texte du fichier.

**Independent Test**: lire puis réécrire un fichier avec en-tête ; compter les occurrences de
l'en-tête dans le résultat et lire le commentaire de la première clé.

**Acceptance Scenarios**:

1. **Given** un en-tête suivi d'une ligne vide puis d'une clé commentée, **When** le fichier est
   lu, **Then** l'en-tête et le commentaire de la première clé sont distincts.
2. **Given** le même fichier, **When** il est réécrit, **Then** l'en-tête apparaît exactement une
   fois, suivi d'une ligne vide.
3. **Given** un bloc de commentaires en tête de fichier **sans** ligne vide avant la première clé,
   **When** le fichier est lu, **Then** ce bloc est le commentaire de la première clé et il n'y a
   pas d'en-tête.

---

### User Story 3 - Commentaires de fin de section et de fin de fichier (Priority: P2)

Un utilisateur laisse des commentaires après la dernière clé d'une section (par exemple des options
commentées à réactiver) ou à la fin du fichier. Ils survivent à la réécriture, au même endroit.

**Why this priority**: c'est l'usage typique des options désactivées (`# debug: true`), aujourd'hui
perdues ou déplacées vers une autre section.

**Independent Test**: lire puis réécrire un fichier avec des commentaires en fin de section imbriquée
et en fin de fichier ; vérifier leur place.

**Acceptance Scenarios**:

1. **Given** un commentaire après la dernière clé d'une section imbriquée, **When** le fichier est
   lu puis réécrit, **Then** le commentaire reste dans cette section, après sa dernière clé.
2. **Given** des commentaires après la dernière clé du fichier, **When** le fichier est lu puis
   réécrit, **Then** ils restent en fin de fichier.
3. **Given** une section dont toutes les clés ont été supprimées par programme, **When** elle est
   réécrite, **Then** son pied de section reste dans sa mise en page, et il est écrit quand le format
   garde une ligne pour la section vide (TOML). En YAML, une section vide s'écrit `section: { }` : il
   n'y a pas de ligne où poser le pied, qui reste en mémoire sans être écrit.

---

### User Story 4 - Accès programmatique pour l'intégrateur (Priority: P2)

NTConfig lit le fichier, reconstruit une configuration à partir de son modèle, puis la réécrit. Il
doit pouvoir lire, écrire, supprimer et recopier chaque position de commentaire (les six positions de
clé et de valeur, le pied de section, l'en-tête, la fin de fichier) d'une configuration vers une
autre, et déplacer les commentaires d'une clé avec elle lors d'une migration.

**Why this priority**: sans cet accès, les commentaires conservés à la lecture seraient perdus dès
que NTConfig reconstruit l'arbre (branche NTConfig `fix/unknown-keys-warn-backup`).

**Independent Test**: lire un fichier commenté, recopier tous ses commentaires dans une configuration
reconstruite avec les mêmes clés, réécrire cette dernière et comparer au fichier d'origine.

**Acceptance Scenarios**:

1. **Given** une configuration lue depuis un fichier commenté, **When** l'intégrateur recopie ses
   commentaires dans une autre configuration de même forme puis la réécrit, **Then** le résultat
   contient les mêmes commentaires aux mêmes places.
2. **Given** une clé déplacée vers un autre chemin, **When** l'intégrateur déplace aussi ses
   commentaires, **Then** toutes ses positions, celle de la clé comme celle de la valeur, suivent la
   clé.
3. **Given** du code existant qui n'utilise que l'accès actuel aux commentaires, **When** il est
   recompilé contre la nouvelle version, **Then** il compile et se comporte à l'identique.

---

### User Story 5 - Commentaires des éléments de liste (Priority: P3)

Un utilisateur commente les éléments d'une liste (au-dessus d'un élément, ou en fin de ligne), en
YAML. Tant qu'il ne touche pas à la liste, chaque élément garde ses propres commentaires à la
réécriture. S'il modifie la liste, les commentaires restent, regroupés au-dessus de la clé de
l'entrée. En TOML, ils sont toujours regroupés au-dessus de l'entrée et les listes restent en ligne
(Q2, répondue : YAML d'abord, TOML inchangé).

**Why this priority**: demandé « si c'est raisonnable ». Les listes n'ont aujourd'hui d'endroit où
ranger un commentaire ni en YAML ni en TOML. Le moteur YAML les garde par élément ; TOML, qui sert
surtout à des configurations de mod, n'en a jamais eu besoin.

**Independent Test**: lire puis réécrire une liste multi-ligne commentée en YAML et en TOML ;
comparer le YAML aux faits mesurés du moteur seul ([research.md](research.md) R3), puis modifier la
liste et vérifier le repli, sans perte de texte.

**Acceptance Scenarios**:

1. **Given** une liste YAML dont un élément est commenté au-dessus et un autre en fin de ligne,
   **When** le fichier est lu puis réécrit sans que la liste change, **Then** chaque commentaire est
   écrit pour son élément : au-dessus de l'élément (après l'indicateur `- `, la valeur passant à la
   ligne suivante) et en fin de ligne de l'élément, dans la mise en page du moteur.
2. **Given** le même fichier réécrit deux fois, **When** la seconde écriture est comparée à la
   première, **Then** les deux textes sont identiques.
3. **Given** la même liste dont un élément a été ajouté, retiré ou remplacé par programme, **When**
   elle est réécrite, **Then** aucun commentaire n'est perdu : ils sont repliés au-dessus du premier
   élément, dans l'ordre du fichier lu, ceux de fin de ligne en lignes de bloc (repli, FR-014).
4. **Given** une liste TOML écrite sur plusieurs lignes avec un commentaire au-dessus d'un élément,
   **When** le fichier est lu puis réécrit, **Then** le texte du commentaire est écrit au-dessus de
   la ligne de la clé et la liste reprend sa forme en ligne (`x = [1, 2]`).

---

### Edge Cases

- Valeur sur plusieurs lignes (bloc YAML `|`, chaîne multi-ligne TOML, liste multi-ligne) suivie
  d'un commentaire en fin de ligne : en TOML, le commentaire reste après la fin de la valeur. En YAML,
  un bloc scalaire finit avec sa dernière ligne, sans place pour un commentaire : celui de la valeur
  est écrit au-dessus de la clé, et les lignes de commentaire placées sous un bloc sont celles de ce
  qui suit — la clé suivante, l'élément suivant ou le pied de la section
  ([data-model.md](data-model.md) § 4, règle 4 ter). Aucune ligne vide n'est écrite sous un bloc,
  que le moteur relirait comme la fin du bloc.
- Commentaire en fin de ligne sur une collection en ligne YAML ou une collection ou table en ligne
  TOML (`{a: 1}`, `[1, 2]`) : il reste sur la ligne de la **clé**, parce que l'écrivain écrit la
  collection en bloc, et il est relu en fin de ligne de la clé (FR-005, E2). Un commentaire posé sur
  une valeur qui devient une table passe sur la ligne de l'en-tête (`[t] # …`). Les commentaires
  **à l'intérieur** de ces valeurs ne sont pas conservés (les formats ne les écrivent pas
  aujourd'hui).
- Texte de commentaire contenant `#` ou des espaces significatives : conservé tel quel.
- Clé supprimée par programme : ses positions de mise en page (les cinq autres, ses lignes vides et
  ses commentaires d'éléments de liste) disparaissent avec elle, et aucun commentaire orphelin n'est
  écrit à sa place. Le commentaire **avant la clé** suit le comportement existant de `commentMap` :
  il peut y rester, et il ne revient qu'avec une clé de même nom.
- Valeur remplacée par un autre type (scalaire → section) : les commentaires de l'entrée restent.
- Liste YAML commentée dont la valeur change (élément ajouté, retiré ou remplacé) : l'empreinte de la
  liste ne correspond plus, ses commentaires d'éléments sont repliés au-dessus de la clé de l'entrée,
  sans perte de texte (FR-014).
- Entrée dont la valeur devient une section : les positions « valeur » ne sont plus écrites pour
  cette entrée (FR-005) ; le « après la clé » est replié au-dessus de la ligne de la clé, après son
  commentaire avant la clé, et relu avec lui ; le commentaire placé entre `section:` et sa première
  clé est celui de cette clé, à la lecture comme à l'écriture.
- Entrée dont la valeur est une séquence écrite en bloc : « après la clé » et « avant la valeur » n'y
  ont pas de place à eux, car le moteur rattache toute ligne comprise entre la clé et le premier `- `
  à l'élément 0 (limite du format). L'écrivain les replie au-dessus de la ligne de la clé, juste
  après le commentaire avant la clé, dans cet ordre : avant la clé, puis « après la clé », puis
  « avant la valeur », puis les commentaires d'éléments repliés ; la relecture rend tout le bloc
  comme commentaire avant la clé, et une seconde écriture est identique. Un commentaire écrit à la
  main à cet endroit reste celui de l'élément 0.
- Configuration lue en YAML puis écrite en TOML : les six positions du modèle ne tiennent pas sur les
  trois places physiques de TOML ; les positions jumelles sont écrites l'une après l'autre et la
  relecture TOML les rend fusionnées, sans perte de texte.
- Commentaire flottant au milieu d'une section, séparé des clés par des lignes vides : il devient le
  commentaire au-dessus de la clé qui le suit (règle simple et prévisible).
- Fichier qui ne contient que des commentaires : ils sont conservés (en-tête ou fin de fichier selon
  la règle de l'en-tête).
- Configuration sans prise en charge des commentaires, ou format sans commentaires (JSON) :
  comportement inchangé.
- HOCON : comportement inchangé ; les positions du modèle y sont ignorées à l'écriture, sans perte
  par rapport à aujourd'hui.
- TOML : les caractères de contrôle restent interdits dans les commentaires, quelle que soit leur
  position.
- Section vidée par programme en YAML : le pied reste dans la mise en page, mais une section vide
  s'écrit `section: { }`, qui n'a pas de ligne où le poser : il est écrit après elle, comme « après la
  valeur », et relu comme le commentaire de ce qui suit ; son texte n'est pas perdu.
- TOML : le pied d'une section qui a des sous-sections suit sa dernière entrée simple, puis une ligne
  vide le sépare du premier en-tête de sous-section, et il est relu comme le pied de la section. Une
  section qui n'a **aucune** entrée simple n'a pas de ligne à elle : son pied est écrit au-dessus du
  premier en-tête de sous-section et relu comme le commentaire avant la clé de cette sous-section
  (limite du format). Une table vidée par programme qui garde un pied s'écrit `[table]` et le garde,
  au lieu de `table = {}`.
- TOML : rien n'indique dans le texte où finit une table. Les commentaires entre la dernière clé
  d'une table et l'en-tête de la table suivante sont un pied de section s'ils sont séparés de cet
  en-tête par une ligne vide ; sinon ils sont le commentaire au-dessus de la table suivante (même
  règle que l'en-tête, FR-003).

## Requirements *(mandatory)*

### Functional Requirements

**Positions de commentaire**

- **FR-001**: La bibliothèque DOIT distinguer, pour chaque entrée d'une configuration commentée,
  **six positions**, celles de BoostedYAML (Q1) : **avant**, **en fin de ligne** et **après**,
  chacune séparément pour la **clé** et pour la **valeur**. Pour une entrée simple :
  - avant la clé : les lignes au-dessus de l'entrée — c'est le commentaire de l'accès existant ;
  - en fin de ligne de la clé : ce qui suit le deux-points (`server: # …`, `[server] # …`) ;
  - après la clé : ce que le lecteur range après le nœud de la clé ;
  - avant la valeur : les lignes entre la ligne de la clé et la valeur (`key:` puis les commentaires
    puis la suite) ;
  - en fin de ligne de la valeur : ce qui suit la valeur sur la même ligne (`port: 80 # …`) ;
  - après la valeur : ce que le lecteur range après le nœud de la valeur.
  Aucune de ces positions NE DOIT être fusionnée avec une autre à la lecture.
- **FR-002**: La bibliothèque DOIT conserver, pour chaque section (racine comprise), les commentaires
  placés **après sa dernière entrée** (pied de section). Le pied de la racine est la **fin du
  fichier**. Le pied garde une place à part, et non la seule position « après la valeur » de la
  dernière entrée, pour rester lisible et réécrivable quand toutes les entrées de la section ont été
  supprimées.
- **FR-003**: L'**en-tête** du fichier est le bloc de commentaires placé en tête et suivi d'une
  ligne vide (Q4, répondue). Il NE DOIT PAS être aussi attribué à la première entrée. Sans ligne
  vide, ce bloc est le commentaire au-dessus de la première entrée et il n'y a pas d'en-tête.
- **FR-004**: Un commentaire au milieu d'une section, qui n'est ni en fin de ligne ni après la
  dernière entrée, DOIT être attribué à la position « avant la clé » de l'entrée qui le suit.
- **FR-005**: Les positions de **valeur** ne s'appliquent qu'à une entrée dont la valeur est un
  scalaire ou une collection. Pour une entrée dont la valeur est une section, les lecteurs ne les
  remplissent pas et les écrivains n'écrivent rien à ces positions ; le commentaire placé entre
  `section:` et sa première clé reste le commentaire au-dessus de cette clé, et le « après la
  valeur » de la dernière entrée est le pied de section.
  En YAML, le « après la clé » d'une entrée dont la valeur est une section est replié **au-dessus de
  la ligne de la clé**, juste après le commentaire avant la clé de l'entrée : écrit après le nœud de
  la clé, il tomberait entre `section:` et sa première clé, où le moteur le relit comme le
  commentaire avant la clé de cette première clé, et il se déplacerait avec elle. La relecture rend
  le bloc entier comme commentaire avant la clé de `section` : la position change une fois, puis le
  fichier est stable (FR-013).
  Un commentaire de fin de ligne posé sur une valeur que l'écrivain n'écrit pas sur la ligne de la
  valeur — une collection YAML, écrite en bloc — ou sur une entrée devenue `[table]` en TOML est
  écrit sur la ligne de la clé, à la position « en fin de ligne de la clé », et relu là : il reste
  sur une ligne, à côté de sa clé, sans perte de texte. Les positions « avant » et « après » de la
  valeur restent au-dessus et au-dessous de la ligne de la clé.

**Lecture et écriture YAML et TOML**

- **FR-010**: Les lecteurs YAML et TOML DOIVENT lire chaque position définie en FR-001 à FR-005 que
  leur format permet de porter et l'attribuer à sa place. Aucun des deux formats ne porte les six
  positions : TOML en porte trois, YAML cinq — « après la clé » et « avant la valeur » y partagent
  la même place physique, entre la ligne de la clé et la valeur ([data-model.md](data-model.md) § 6).
- **FR-011**: Les écrivains YAML et TOML DOIVENT écrire chaque position à sa place : avant la clé,
  en fin de ligne de la clé, après la clé, avant la valeur, en fin de ligne de la valeur, après la
  valeur, plus le pied de section, l'en-tête et la fin de fichier. Dans un format qui n'a pas de
  place physique distincte pour deux positions ([data-model.md](data-model.md) § 6), les deux sont
  écrites l'une après l'autre dans la place commune, sans perte de texte.
- **FR-012**: Le texte d'un commentaire DOIT être conservé tel quel après le marqueur de commentaire
  et une espace facultative : pas d'espace ajoutée, pas d'espace intérieure retirée.
- **FR-013**: Une lecture suivie d'une écriture, puis d'une nouvelle lecture et d'une nouvelle
  écriture, DOIT produire deux fois exactement le même texte (stabilité).
- **FR-014**: Les commentaires des éléments d'une liste DOIVENT être conservés (Q2, répondue : YAML
  d'abord, TOML inchangé) :
  - **YAML, liste inchangée depuis la lecture** : le commentaire placé au-dessus d'un élément et
    celui placé en fin de ligne de cet élément DOIVENT être mémorisés séparément, pour cet élément,
    par son index, avec l'empreinte de la liste lue (taille et hachage de chaque élément). À
    l'écriture, si la liste courante a la même empreinte, chaque commentaire est écrit pour son
    élément : un commentaire de bloc avant l'élément, un commentaire de fin de ligne après lui — ou
    au-dessus de lui quand l'élément est une collection ou un bloc scalaire, qui n'ont pas de ligne à
    eux pour une fin de ligne. La mise en page obtenue est celle du moteur (`- # …`, valeur sur la
    ligne suivante) et non celle du fichier d'origine ; elle est stable dès la première écriture
    (FR-013).
  - **YAML, empreinte différente** (élément ajouté, retiré ou remplacé) : les commentaires par élément
    NE DOIVENT PAS être perdus. Ils sont repliés dans le commentaire **avant la clé** de l'entrée qui
    porte la liste, à la suite de celui qu'elle a déjà, dans l'ordre du fichier lu, ceux de fin de
    ligne devenant des lignes de bloc. Cette place est relue comme le commentaire avant la clé, donc
    une seconde écriture est identique à la première (FR-013).
  - **TOML** : aucune position par élément n'est lue et aucune n'est écrite. Les commentaires
    d'éléments sont repliés dans les commentaires « avant » de l'entrée, et les listes gardent leur
    forme en ligne (`x = [1, 2]`).
  Aucun texte de commentaire NE DOIT être perdu, dans aucun de ces cas. Une liste de sections n'est
  pas concernée : ses éléments sont des sections, avec leur propre mise en page.
- **FR-015**: Le nombre de lignes vides avant chaque entrée et avant chaque pied de section DOIT être
  conservé (Q3, répondue), y compris quand l'entrée porte des commentaires ; une entrée ajoutée par
  programme n'en a aucune, sauf les règles de mise en page actuelles de l'écrivain.

**Accès programmatique et compatibilité**

- **FR-020**: L'accès existant aux commentaires d'une entrée (lecture, écriture, suppression)
  DOIT garder son sens : il porte sur le commentaire avant la clé (la position `(KEY, BEFORE)` du
  modèle de la référence).
- **FR-021**: Chaque position du modèle DOIT pouvoir être lue, écrite et supprimée par programme,
  pour une entrée donnée ou une section donnée ; les commentaires par élément de liste (FR-014)
  DOIVENT pouvoir être lus et écrits par index, et effacés.
- **FR-022**: Tous les commentaires d'un arbre de configuration DOIVENT pouvoir être recopiés vers un
  autre arbre, commentaires par élément de liste et empreinte compris, et ceux d'une entrée déplacés
  vers un autre chemin, en une opération chacun.
- **FR-023**: Aucune signature publique existante NE DOIT être supprimée ou modifiée de façon
  incompatible ; la vérification de compatibilité de l'API (spec 001) fait foi. Une implémentation
  tierce de configuration commentée, écrite contre la version actuelle, DOIT continuer à compiler.
- **FR-024**: Les configurations sans commentaires, le format JSON et le format HOCON DOIVENT garder
  leur comportement actuel.

**Divergence avec l'origine**

- **FR-030**: Les modifications de fichiers issus du projet d'origine DOIVENT être limitées au
  nécessaire, listées dans le plan et justifiées ; les nouveaux types vont dans de nouveaux fichiers.

**Documentation utilisateur**

- **FR-031**: La documentation utilisateur du fork DOIT exposer les limites de la conservation des
  commentaires et les différences entre YAML et TOML : commentaires par élément de liste en **YAML
  seulement** ; mise en page du moteur (`- # …`, valeur sur la ligne suivante) à la place de la mise
  en page du fichier d'origine ; repli au-dessus de la clé quand la liste a changé depuis la
  lecture ; repli TOML des commentaires d'éléments avec des listes qui restent en ligne ; les
  positions jumelles de TOML et les cinq positions de YAML ([data-model.md](data-model.md) § 6) ;
  le pied d'une section TOML qui a des sous-sections, écrit après sa dernière entrée simple puis
  relu comme le pied de la section, et au-dessus de la première sous-section seulement quand la
  section n'a aucune entrée simple ; le pied d'une section vidée en YAML, écrit après `{}` et relu
  comme le commentaire de ce qui suit, alors qu'une table TOML vidée garde le sien en s'écrivant
  `[table]` ; les commentaires des éléments d'une liste de tables TOML, repliés au-dessus du premier
  élément parce que la clé n'a qu'un commentaire ; la ligne vide qu'un bloc scalaire YAML avale, que
  l'écrivain n'écrit pas ; et les positions qui changent une fois, dès la première écriture
  (« après la valeur » en YAML, ligne vide entre un commentaire et sa clé). Cette documentation est le
  `README.md` du fork, section « CommentedConfig: Configuration with Comments », là où les autres
  limites de formats sont déjà décrites ; aucun nouveau document n'est créé pour elle.

### Key Entities

- **Position** : couple (place, nœud) du modèle de BoostedYAML — place `avant` / `en fin de ligne` /
  `après`, nœud `clé` / `valeur` (Q1). Six positions par entrée.
- **Commentaire avant la clé** : lignes de commentaire placées juste avant une entrée. C'est le
  commentaire de l'accès existant (`getComment` / `setComment`).
- **Commentaire en fin de ligne de la clé** : commentaire placé sur la ligne de la clé, après le
  deux-points (`server: # …`, `[server] # …`).
- **Commentaire après la clé** : lignes de commentaire rangées après le nœud de la clé.
- **Commentaire avant la valeur** : lignes de commentaire placées entre la ligne de la clé et la
  valeur. C'est là que vont les commentaires des éléments de liste quand leur place par élément n'est
  pas conservée : en TOML toujours, en YAML quand la liste a changé (Q2, répondue, FR-014).
- **Commentaire en fin de ligne de la valeur** : commentaire placé après la valeur sur la même ligne
  (`port: 80 # …`).
- **Commentaire après la valeur** : lignes de commentaire rangées après le nœud de la valeur ; pour
  la dernière entrée d'une section, c'est le pied de section.
- **Pied de section** : lignes de commentaire placées après la dernière entrée d'une section. Le pied
  de la racine est la fin du fichier.
- **En-tête** : bloc de commentaires en tête de fichier, suivi d'une ligne vide (existe déjà dans le
  fork).
- **Lignes vides** : nombre de lignes vides avant une entrée ou un pied de section (Q3, répondue).
- **Commentaires d'élément de liste** : pour une liste YAML, le commentaire du dessus et celui de fin
  de ligne de chaque élément, repérés par l'index de l'élément, avec l'**empreinte** de la liste lue
  (taille et hachage de chaque élément) qui dit si la place par élément est encore valable (Q2,
  répondue).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Sur un corpus de fichiers de référence YAML et TOML qui contient chaque position de
  commentaire, 100 % des commentaires sont présents après lecture puis réécriture, avec le même
  texte et la même position. Deux exceptions, qui ne portent jamais sur le texte (Q2, répondue) :
  les commentaires d'éléments de liste YAML gardent leur élément tant que la liste n'a pas changé,
  mais dans la mise en page du moteur (`- # …`), pas dans celle du fichier d'origine ; et quand la
  liste a changé, en YAML comme en TOML, ils sont repliés au-dessus de l'entrée. Leur texte est
  vérifié, leur mise en page d'origine ne l'est jamais.
- **SC-002**: Sur ce corpus, la deuxième réécriture est identique, caractère pour caractère, à la
  première.
- **SC-003**: L'en-tête apparaît exactement une fois dans 100 % des fichiers réécrits du corpus.
- **SC-004**: 100 % de la suite de tests existante passe, et la vérification de compatibilité de
  l'API ne signale aucune rupture.
- **SC-005**: Un intégrateur reconstruit et réécrit un fichier en conservant 100 % de ses
  commentaires sans relire lui-même le texte du fichier.

## Assumptions

- Le travail part de `dev`. La spec 001 (point d'extension, sûreté YAML, reprises d'origine) avance
  en parallèle ; elle modifie aussi `YamlParser`. L'ordre de fusion et la résolution de ce
  recouvrement sont traités dans le plan.
- Les règles d'attribution (FR-003, FR-004, FR-005) suivent la mise en page la plus courante d'un
  fichier de configuration ; elles ne cherchent pas à deviner l'intention dans les cas ambigus.
- Les lignes vides ne sont pas un commentaire, mais elles sont conservées avec les entrées (Q3,
  répondue).
- Le modèle retient les six positions de BoostedYAML, clé et valeur séparées (Q1, répondue). Un
  commentaire placé entre `section:` et sa première clé reste le commentaire au-dessus de cette clé
  (FR-005).
- TOML n'a pas de nœud de clé distinct du nœud de valeur : il ne porte que trois des six positions, et
  deux positions jumelles y sont écrites l'une après l'autre puis relues fusionnées
  ([data-model.md](data-model.md) § 6).
- Avec la décision Q2, les commentaires d'éléments de liste sont stockés **par élément** en YAML,
  avec l'empreinte de la liste lue : remplacer un élément compte comme un changement, donc comme un
  repli. En TOML, ils restent des commentaires « avant » et les listes gardent leur forme en ligne
  (`x = [1, 2]`), sans écriture multi-ligne.

### Hors périmètre

- La mise en forme autre que les commentaires : guillemets, indentation, style des clés, ordre des
  tables TOML.
- Les commentaires à l'intérieur des valeurs en ligne (tables en ligne TOML, collections en ligne
  YAML).
- La place par élément des commentaires de liste **en TOML** : elle n'est ni lue ni écrite, les
  commentaires sont repliés au-dessus de l'entrée, et l'écriture des listes TOML sur plusieurs lignes
  reste hors périmètre (Q2, répondue, FR-014).
- La mise en page d'origine des commentaires d'éléments de liste YAML : la forme écrite par le moteur
  (`- # …`, valeur sur la ligne suivante) est acceptée, l'émetteur du moteur n'est pas corrigé dans
  le fork (FR-014).
- HOCON et JSON.
- La fusion avec un fichier de valeurs par défaut (l'« updater » de BoostedYAML) : c'est le rôle de
  NTConfig.
- Les modifications côté NTConfig elles-mêmes (dépôt séparé).
