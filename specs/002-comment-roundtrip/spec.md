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
l'élément (avant, en fin de ligne, après) et selon qu'il est attaché à la clé ou à la valeur.

## Clarifications

### Session 2026-12-03

Questions posées à l'utilisateur, **sans réponse à ce jour**. La réponse indiquée est **provisoire** :
c'est la recommandation retenue pour que le plan soit complet. Elle sera remplacée par la réponse de
l'utilisateur, et le plan sera ajusté en conséquence.

- Q1 (ouverte) : Quelle granularité pour le modèle des commentaires : des positions par entrée
  (au-dessus, fin de ligne) plus un pied de section et l'en-tête, ou le modèle complet de BoostedYAML
  (avant / fin de ligne / après, chacun séparément pour la clé et pour la valeur) ? → Provisoire :
  positions par entrée, pied de section et en-tête.
- Q2 (ouverte) : Les commentaires des éléments de liste sont-ils conservés, et à quelle condition ?
  → Provisoire : conservés par position (au-dessus et fin de ligne de chaque élément), seulement si
  la liste réécrite est identique à la liste lue (même taille, mêmes valeurs) ; abandonnés sinon.
- Q3 (ouverte) : Les lignes vides entre les entrées sont-elles conservées ? → Provisoire : oui, sous
  forme du nombre de lignes vides avant chaque entrée et avant le pied de section.
- Q4 (ouverte) : Quand un bloc de commentaires en tête de fichier est-il l'en-tête plutôt que le
  commentaire de la première clé ? → Provisoire : quand il est suivi d'une ligne vide ; sinon il
  appartient à la première clé.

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
   réécrite, **Then** ses commentaires de fin de section sont toujours écrits dans la section vide.

---

### User Story 4 - Accès programmatique pour l'intégrateur (Priority: P2)

NTConfig lit le fichier, reconstruit une configuration à partir de son modèle, puis la réécrit. Il
doit pouvoir lire, écrire, supprimer et recopier chaque sorte de commentaire (au-dessus, en fin de
ligne, fin de section, en-tête, fin de fichier) d'une configuration vers une autre, et déplacer les
commentaires d'une clé avec elle lors d'une migration.

**Why this priority**: sans cet accès, les commentaires conservés à la lecture seraient perdus dès
que NTConfig reconstruit l'arbre (branche NTConfig `fix/unknown-keys-warn-backup`).

**Independent Test**: lire un fichier commenté, recopier tous ses commentaires dans une configuration
reconstruite avec les mêmes clés, réécrire cette dernière et comparer au fichier d'origine.

**Acceptance Scenarios**:

1. **Given** une configuration lue depuis un fichier commenté, **When** l'intégrateur recopie ses
   commentaires dans une autre configuration de même forme puis la réécrit, **Then** le résultat
   contient les mêmes commentaires aux mêmes places.
2. **Given** une clé déplacée vers un autre chemin, **When** l'intégrateur déplace aussi ses
   commentaires, **Then** tous ses commentaires (au-dessus et en fin de ligne) suivent la clé.
3. **Given** du code existant qui n'utilise que l'accès actuel aux commentaires, **When** il est
   recompilé contre la nouvelle version, **Then** il compile et se comporte à l'identique.

---

### User Story 5 - Commentaires des éléments de liste (Priority: P3)

Un utilisateur commente les éléments d'une liste (au-dessus d'un élément, ou en fin de ligne). Ces
commentaires sont conservés tant que la liste n'a pas été modifiée (réponse provisoire à Q2).

**Why this priority**: demandé « si c'est raisonnable ». Les listes n'ont pas aujourd'hui d'endroit
où ranger un commentaire par élément.

**Independent Test**: lire puis réécrire une liste multi-ligne commentée, en YAML et en TOML.

**Acceptance Scenarios**:

1. **Given** une liste YAML dont un élément est commenté au-dessus et un autre en fin de ligne,
   **When** le fichier est lu puis réécrit sans modifier la liste, **Then** les deux commentaires
   restent sur leurs éléments.
2. **Given** la même liste dont un élément a été retiré par programme, **When** elle est réécrite,
   **Then** les commentaires des éléments de cette liste sont abandonnés, et aucun n'est attaché à un
   autre élément que le sien.

---

### Edge Cases

- Valeur sur plusieurs lignes (bloc YAML `|`, chaîne multi-ligne TOML, liste multi-ligne) suivie
  d'un commentaire en fin de ligne : le commentaire reste après la fin de la valeur.
- Commentaire en fin de ligne sur une table en ligne TOML ou une collection en ligne YAML
  (`{a: 1}`, `[1, 2]`) : il reste en fin de ligne ; les commentaires **à l'intérieur** de ces
  valeurs ne sont pas conservés (les formats ne les écrivent pas aujourd'hui).
- Texte de commentaire contenant `#` ou des espaces significatives : conservé tel quel.
- Clé supprimée par programme : ses commentaires disparaissent avec elle ; aucun commentaire orphelin
  n'est écrit à sa place.
- Valeur remplacée par un autre type (scalaire → section) : les commentaires de l'entrée restent.
- Commentaire flottant au milieu d'une section, séparé des clés par des lignes vides : il devient le
  commentaire au-dessus de la clé qui le suit (règle simple et prévisible).
- Fichier qui ne contient que des commentaires : ils sont conservés (en-tête ou fin de fichier selon
  la règle de l'en-tête).
- Configuration sans prise en charge des commentaires, ou format sans commentaires (JSON) :
  comportement inchangé.
- HOCON : comportement inchangé ; les nouvelles sortes de commentaires y sont ignorées à l'écriture,
  sans perte par rapport à aujourd'hui.
- TOML : les caractères de contrôle restent interdits dans les commentaires, quelle que soit leur
  position.
- TOML : rien n'indique dans le texte où finit une table. Les commentaires entre la dernière clé
  d'une table et l'en-tête de la table suivante sont un pied de section s'ils sont séparés de cet
  en-tête par une ligne vide ; sinon ils sont le commentaire au-dessus de la table suivante (même
  règle que l'en-tête, Q4).

## Requirements *(mandatory)*

### Functional Requirements

**Sortes de commentaires**

- **FR-001**: La bibliothèque DOIT distinguer, pour chaque entrée d'une configuration commentée, le
  commentaire **au-dessus** de l'entrée et le commentaire **en fin de ligne** de l'entrée, sections
  comprises.
- **FR-002**: La bibliothèque DOIT conserver, pour chaque section (racine comprise), les commentaires
  placés **après sa dernière entrée** (pied de section). Le pied de la racine est la **fin du
  fichier**.
- **FR-003**: L'**en-tête** du fichier est le bloc de commentaires placé en tête et suivi d'une
  ligne vide (règle provisoire, Q4). Il NE DOIT PAS être aussi attribué à la première entrée. Sans ligne vide, ce bloc est
  le commentaire au-dessus de la première entrée et il n'y a pas d'en-tête.
- **FR-004**: Un commentaire au milieu d'une section, qui n'est ni en fin de ligne ni après la
  dernière entrée, DOIT être attribué au-dessus de l'entrée qui le suit.

**Lecture et écriture YAML et TOML**

- **FR-010**: Les lecteurs YAML et TOML DOIVENT lire chaque sorte de commentaire définie en FR-001 à
  FR-004 et l'attribuer à sa place, sans fusionner deux sortes.
- **FR-011**: Les écrivains YAML et TOML DOIVENT écrire chaque sorte de commentaire à sa place : au-
  dessus de l'entrée, en fin de ligne de l'entrée, après la dernière entrée de la section, en tête et
  en fin de fichier.
- **FR-012**: Le texte d'un commentaire DOIT être conservé tel quel après le marqueur de commentaire
  et une espace facultative : pas d'espace ajoutée, pas d'espace intérieure retirée.
- **FR-013**: Une lecture suivie d'une écriture, puis d'une nouvelle lecture et d'une nouvelle
  écriture, DOIT produire deux fois exactement le même texte (stabilité).
- **FR-014**: Les commentaires des éléments de liste (au-dessus et en fin de ligne d'un élément)
  DOIVENT être conservés quand la liste réécrite est identique à la liste lue (même taille, mêmes
  valeurs), et abandonnés sinon (provisoire, Q2).
- **FR-015**: Le nombre de lignes vides avant chaque entrée et avant chaque pied de section DOIT être
  conservé ; une entrée ajoutée par programme n'en a aucune, sauf les règles de mise en page actuelles
  de l'écrivain (provisoire, Q3).

**Accès programmatique et compatibilité**

- **FR-020**: L'accès existant aux commentaires d'une entrée (lecture, écriture, suppression)
  DOIT garder son sens : il porte sur le commentaire au-dessus de l'entrée.
- **FR-021**: Chaque nouvelle sorte de commentaire DOIT pouvoir être lue, écrite et supprimée par
  programme, pour une entrée donnée ou une section donnée.
- **FR-022**: Tous les commentaires d'un arbre de configuration DOIVENT pouvoir être recopiés vers un
  autre arbre, et ceux d'une entrée déplacés vers un autre chemin, en une opération chacun.
- **FR-023**: Aucune signature publique existante NE DOIT être supprimée ou modifiée de façon
  incompatible ; la vérification de compatibilité de l'API (spec 001) fait foi. Une implémentation
  tierce de configuration commentée, écrite contre la version actuelle, DOIT continuer à compiler.
- **FR-024**: Les configurations sans commentaires, le format JSON et le format HOCON DOIVENT garder
  leur comportement actuel.

**Divergence avec l'origine**

- **FR-030**: Les modifications de fichiers issus du projet d'origine DOIVENT être limitées au
  nécessaire, listées dans le plan et justifiées ; les nouveaux types vont dans de nouveaux fichiers.

### Key Entities

- **Commentaire au-dessus** : lignes de commentaire placées juste avant une entrée. C'est le
  commentaire de l'accès existant.
- **Commentaire en fin de ligne** : commentaire placé après la valeur (ou après l'en-tête de section)
  sur la même ligne.
- **Pied de section** : lignes de commentaire placées après la dernière entrée d'une section. Le pied
  de la racine est la fin du fichier.
- **En-tête** : bloc de commentaires en tête de fichier, suivi d'une ligne vide (existe déjà dans le
  fork).
- **Commentaire d'élément de liste** : au-dessus et en fin de ligne d'un élément, valable tant que
  la liste n'a pas changé (provisoire, Q2).
- **Lignes vides** : nombre de lignes vides avant une entrée ou un pied de section (provisoire, Q3).

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Sur un corpus de fichiers de référence YAML et TOML qui contient chaque sorte de
  commentaire, 100 % des commentaires sont présents après lecture puis réécriture, avec le même
  texte et la même sorte de position.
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
- Les règles d'attribution (FR-003, FR-004) suivent la mise en page la plus courante d'un fichier de
  configuration ; elles ne cherchent pas à deviner l'intention dans les cas ambigus.
- Les lignes vides ne sont pas une sorte de commentaire, mais elles sont conservées avec les entrées
  (provisoire, Q3).
- Le modèle retient des positions par entrée (au-dessus, fin de ligne), un pied par section et
  l'en-tête, sans distinguer clé et valeur comme BoostedYAML (provisoire, Q1). Un commentaire placé
  entre `section:` et sa première clé est le commentaire au-dessus de cette clé.
- Le format TOML écrit aujourd'hui les listes en ligne (`x = [1, 2]`) ; conserver un commentaire par
  élément de liste impose de les écrire sur plusieurs lignes quand un élément est commenté.

### Hors périmètre

- La mise en forme autre que les commentaires : guillemets, indentation, style des clés, ordre des
  tables TOML.
- Les commentaires à l'intérieur des valeurs en ligne (tables en ligne TOML, collections en ligne
  YAML).
- HOCON et JSON.
- La fusion avec un fichier de valeurs par défaut (l'« updater » de BoostedYAML) : c'est le rôle de
  NTConfig.
- Les modifications côté NTConfig elles-mêmes (dépôt séparé).
