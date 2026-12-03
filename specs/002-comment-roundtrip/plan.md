# Implementation Plan: Conservation des commentaires YAML et TOML à l'aller-retour

**Branch**: `spec/002-comment-roundtrip` (depuis `dev`) | **Date**: 2026-12-03 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/002-comment-roundtrip/spec.md`

> **Questions ouvertes** : Q1, Q3 et Q4 ont reçu la réponse de l'utilisateur (session 2026-12-03) et
> sont appliquées ici. Q2 (commentaires des éléments de liste) reste **en attente de confirmation** :
> ce plan suit la recommandation — faire comme BoostedYAML — et la section « Si les réponses
> changent » chiffre l'alternative.

## Summary

- **Stockage des nouveaux commentaires** : un objet de mise en page par section, `CommentLayout`,
  porte les six positions de clé et de valeur de BoostedYAML (avant, en fin de ligne, après), les
  pieds de section, les lignes vides et, via « avant la valeur », les commentaires d'éléments de
  liste. On l'obtient par une seule méthode par défaut, `getCommentLayout()`. Le commentaire avant la
  clé reste dans `getComment` / `setComment`, inchangés.
- **Intégrateur** : une classe utilitaire nouvelle, `ConfigComments`, copie et déplace toutes les
  positions pour NTConfig.
- **YAML** : la lecture attribue les commentaires de SnakeYAML Engine d'après le nœud (clé ou valeur),
  la position et la colonne. L'écriture produit elle-même la suite d'événements YAML, ce qui est
  nécessaire pour indenter correctement les pieds de sections imbriquées (vérifié).
- **TOML** : le commentaire de fin de ligne n'est plus fusionné, et les pieds et la fin de fichier
  sont lus et écrits. Le format n'a pas de nœud de clé distinct du nœud de valeur : deux positions
  jumelles s'écrivent l'une après l'autre et se relisent fusionnées ([data-model.md](data-model.md)
  § 6).
- **Corrections** : l'en-tête n'est plus dupliqué dans les deux formats, et le texte des commentaires
  est conservé tel quel.

## Technical Context

**Language/Version**: Java 21 (un source set par module), Gradle 8.8 sous JDK 21.

**Primary Dependencies**: SnakeYAML Engine 2.10 (`yaml`), utilisé pour le parseur, le `Compose` et
l'`Emitter` ; JetBrains Annotations (`compileOnly`). Aucune dépendance nouvelle.

**Storage**: N/A (fichiers de configuration de l'utilisateur).

**Testing**: JUnit Jupiter 5.10.2. Corpus de fichiers dans `test-shared` ; japicmp, tel que réparé
par la spec 001.

**Target Platform**: bibliothèque JVM, consommée par NTConfig.

**Project Type**: bibliothèque Gradle multi-module.

**Performance Goals**: aucun objectif chiffré. La lecture ne fait pas de seconde passe sur le
texte ; l'en-tête, aujourd'hui relu par `parseHeaderComment`, garde son coût actuel.

**Constraints**:
- API compatible, japicmp vert (constitution III, FR-023) ;
- divergence minimale avec l'origine (constitution I, FR-030) ;
- tests d'abord (constitution V) ;
- dépend de la fusion de la spec 001 pour les fichiers YAML et TOML (research R8).

**Scale/Scope**: 5 positions de commentaire nouvelles (avant la clé existe déjà : c'est
`getComment`), plus le pied de section et l'en-tête. 2 formats. Environ 17 classes de `core` qui
délèguent une méthode. 9 cas de corpus, chacun en deux formats.

Aucun point technique n'est laissé « NEEDS CLARIFICATION » : les inconnues techniques sont levées
dans [research.md](research.md). Q1, Q3 et Q4 sont répondues et appliquées ; seule Q2 (commentaires
des éléments de liste) reste en attente, avec une recommandation suivie par ce plan.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principe | Vérification | Avant Phase 0 | Après Phase 1 |
|---|---|---|---|
| I. Divergence minimale | Types nouveaux dans des fichiers nouveaux (`CommentLayout`, `UnmodifiableCommentLayout`, `CommentPosition`, `CommentNode`, `ConfigComments`, l'implémentation `SimpleCommentLayout`). Fichiers d'origine : une méthode par défaut dans deux interfaces, une délégation d'une ligne dans chaque enveloppe, la gestion de la mise en page dans `AbstractCommentedConfig`, et les parseurs et écrivains TOML (attribution, inévitable). YAML : fichiers du fork. Liste complète ci-dessous. | ✅ | ✅ |
| II. Registre | Cette spec ne reprend rien de l'origine. Les fichiers d'origine qu'elle modifie sont listés pour que la synchronisation (spec 001) sache où chercher les conflits. | ✅ | ✅ |
| III. Compatibilité | Ajouts seulement : méthodes par défaut et types nouveaux. Implémentations tierces : elles compilent et rendent `null`. japicmp contre la dernière release. | ✅ | ✅ ([contrat API](contracts/comment-layout-api.md) § 5) |
| IV. Lecture sûre | Les chemins de lecture YAML (`Compose` et chargement simple) gardent les contrôles de sûreté de la spec 001. L'attribution des commentaires ne crée aucun objet à partir du contenu. Les règles TOML sur les caractères de contrôle sont conservées. | ✅ | ✅ |
| V. Tests d'abord | Le corpus et ses fichiers attendus sont écrits avant le code ; ils échouent aujourd'hui (constat du tableau de la spec). Un test de régression couvre chaque défaut : en-tête dupliqué, fusion TOML, espace parasite. | ✅ | ✅ |

Aucun écart : « Complexity Tracking » est vide.

## Project Structure

### Documentation (this feature)

```text
specs/002-comment-roundtrip/
├── spec.md
├── plan.md                       # ce fichier
├── research.md                   # R1 à R9
├── data-model.md                 # positions de commentaire, CommentLayout, règles d'attribution, correspondance TOML
├── quickstart.md
├── contracts/
│   ├── comment-layout-api.md     # API Java exposée à NTConfig
│   └── format-rules.md           # correspondance YAML / TOML, corpus de référence
└── checklists/requirements.md
```

### Source Code (repository root)

```text
core/src/main/java/re/neotamia/nightconfig/core/
├── UnmodifiableCommentLayout.java        # NOUVEAU
├── CommentLayout.java                    # NOUVEAU
├── CommentPosition.java                  # NOUVEAU : BEFORE, INLINE, AFTER
├── CommentNode.java                      # NOUVEAU : KEY, VALUE
├── UnmodifiableListComments.java         # seulement si Q2 retient l'alternative (stockage par élément)
├── ListComments.java                     # seulement si Q2 retient l'alternative (stockage par élément)
├── SimpleCommentLayout.java              # NOUVEAU : implémentation (cartes concurrentes si la config l'est)
├── ConfigComments.java                   # NOUVEAU : copyAll, move, raccourcis par chemin
├── UnmodifiableCommentedConfig.java      # origine : + getCommentLayout() par défaut
├── CommentedConfig.java                  # origine : + getCommentLayout() covariant ; vue unmodifiable() déléguée
├── AbstractCommentedConfig.java          # origine : porte la mise en page ; remove/clear/clearComments (L2)
├── CheckedCommentedConfig.java           # origine : délégation
├── concurrent/StampedConfig.java         # origine : délégation sous verrou
├── concurrent/SynchronizedConfig.java    # origine : délégation sous verrou
├── conversion/AbstractConvertedCommentedConfig.java, ConvertedCommentedConfig.java, ConvertedCommentedFileConfig.java   # délégation
├── file/AsyncFileConfig.java, AutoreloadFileConfig.java, AutosaveCommentedFileConfig.java, CheckedCommentedFileConfig.java, SyncFileConfig.java   # délégation
└── utils/CommentedConfigWrapper.java, ConcurrentCommentedConfigWrapper.java, FakeCommentedConfig.java, FakeUnmodifiableCommentedConfig.java     # délégation

yaml/src/main/java/re/neotamia/nightconfig/yaml/
├── YamlParser.java                       # fork : attribution (R4)
├── YamlWriter.java                       # fork : production des événements (R5)
└── YamlCommentEvents.java                # NOUVEAU : traduction mise en page → CommentEvent

toml/src/main/java/re/neotamia/nightconfig/toml/
├── TableParser.java, TomlParser.java, ArrayParser.java, Toml.java     # origine : attribution (R6)
└── TableWriter.java, TomlWriter.java, ArrayWriter.java                # origine : écriture (R7)

test-shared/src/main/resources/comments/  # NOUVEAU : corpus (contrat format-rules § 1)
core/src/test/java/.../core/CommentLayoutTest.java, ConfigCommentsTest.java, ThirdPartyCommentedConfigTest.java
yaml/src/test/java/.../yaml/CommentRoundTripTest.java
toml/src/test/java/.../toml/CommentRoundTripTest.java
test-multiple/src/test/java/CommentCopyTest.java
```

**Structure Decision**: on garde la structure multi-module. Les types nouveaux vont dans
`re.neotamia.nightconfig.core`, à côté de `CommentedConfig`, pour la découverte par les
utilisateurs. Le corpus va dans `test-shared` pour être partagé par les modules de format et par
`test-multiple`.

## Ordre de réalisation (indicatif pour `/speckit-tasks`)

1. **Corpus et fichiers attendus** (tests rouges), dans les deux formats. Possible dès maintenant.
2. **`core`** : types de mise en page, `AbstractCommentedConfig`, délégations, `ConfigComments`,
   puis tests de contrat et japicmp. Possible avant la fusion de la spec 001, car ce n'est pas le
   même fichier.
3. **Rebase sur `dev` après fusion de la spec 001.**
4. **YAML** : lecture (R4), puis écriture par événements (R5).
5. **TOML** : correction de la fusion du commentaire de fin de ligne et de l'en-tête, puis pieds,
   fin de fichier et lignes vides ; et la fusion des positions jumelles (data-model § 6).
6. **`CommentCopyTest`** (usage de NTConfig), README, puis vérification complète.

## Si les réponses changent

| Question | Réponse retenue | Si la réponse est autre |
|---|---|---|
| Q1 Granularité | **répondue** : modèle BoostedYAML complet, avant / en fin de ligne / après × clé / valeur (six positions), plus lignes vides, pied et en-tête. Appliqué dans la spec, le modèle de données, les contrats et R1, R4 à R7. | Revenir à des positions par entrée sans rôle de nœud (l'ancienne réponse provisoire) : `CommentLayout` perd `afterKey`, `afterValue`, `beforeValue`, `inlineKey` et garde un seul `inlineValue` ; l'attribution YAML ne distingue plus la clé de la valeur ; le corpus `key-value-positions.*` disparaît. Environ deux positions sur six en moins, donc deux à trois fois moins de tests de corpus, mais un déplacement visible des commentaires de section (`server: # …` deviendrait un commentaire avant la valeur) et TOML n'aurait plus rien à fusionner. |
| Q2 Éléments de liste | **en attente de confirmation**, recommandation : comme BoostedYAML (R3) — le texte est conservé, replié dans « avant la valeur » de l'entrée, sans stockage par élément ni empreinte. | *Alternative, une position par élément valable tant que la liste lue n'a pas changé* : `CommentLayout` gagne `listComments`, deux types `ListComments` / `UnmodifiableListComments`, une empreinte (taille + `hashCode` par élément), la lecture des commentaires des nœuds d'éléments YAML, un `CommentEvent` par élément à l'écriture, et l'écriture TOML des listes sur plusieurs lignes dès qu'un élément est commenté. C'est environ un quart des tâches de format, et le corpus `lists.*` demande alors des fichiers attendus par format. *Hors périmètre* : retirer la lecture des commentaires d'éléments ; le corpus `lists.*` vérifie seulement que rien n'est déplacé. |
| Q3 Lignes vides | **répondue** : oui, nombre de lignes vides avant chaque entrée et avant chaque pied de section (FR-015). | Non conservées : retirer `blankLinesBefore` et `blankLinesBeforeFooter` ; les écrivains gardent leur mise en page actuelle. La règle « ligne vide » de l'en-tête et des pieds TOML reste à la lecture. |
| Q4 Règle de l'en-tête | **répondue** : oui, un bloc suivi d'une ligne vide est l'en-tête, sinon il appartient à la première clé (FR-003). | « Tout bloc en tête » : le premier commentaire d'un fichier n'appartient jamais à la première clé. « Jamais à la lecture » : l'en-tête n'est plus lu (changement de comportement, à annoncer). La règle TOML des pieds devra être revue, car elle s'appuie sur la même règle. |

## Points ouverts

- **Q2** seulement : commentaires des éléments de liste. Le plan suit la recommandation (comme
  BoostedYAML) ; l'alternative est chiffrée dans le tableau ci-dessus.
- **Recouvrement avec la spec 001** : il faut la fusionner d'abord (research R8). Si elle prend du
  retard, seules les étapes 1 et 2 avancent.
- **Forme YAML des commentaires d'éléments de liste** : avec la recommandation, ils sont posés sur le
  nœud de la séquence et `Emitter` les écrit sur leurs propres lignes, au-dessus du premier élément
  (vérifié sur BoostedYAML, research R3). Si l'alternative est retenue, `Emitter` écrit le
  commentaire d'un élément sur la ligne du tiret (`- # …`), forme stable mais inhabituelle : il
  faudra alors émettre le `CommentEvent` avant le tiret, si l'`Emitter` le permet.
- **NTConfig** : le remplacement de `UserComments.copy` et de la relecture du texte par
  `ConfigComments.copyAll` se fait dans le dépôt NTConfig, hors de cette spec.

## Complexity Tracking

Aucun écart à la constitution.
