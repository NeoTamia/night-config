# Implementation Plan: Conservation des commentaires YAML et TOML à l'aller-retour

**Branch**: `spec/002-comment-roundtrip` (depuis `dev`) | **Date**: 2026-12-03 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/002-comment-roundtrip/spec.md`

> **Questions tranchées** : Q1 à Q4 ont reçu la réponse de l'utilisateur et sont appliquées ici. Q2
> (commentaires des éléments de liste) a changé de réponse : **YAML d'abord, TOML inchangé** — chaque
> élément YAML garde ses commentaires tant que la liste n'a pas changé, sinon ils sont repliés
> au-dessus de la clé de l'entrée ; TOML replie toujours. La section « Si les réponses changent » garde
> les solutions écartées, chiffrées.

## Summary

- **Stockage des nouveaux commentaires** : un objet de mise en page par section, `CommentLayout`,
  porte les six positions de clé et de valeur de BoostedYAML (avant, en fin de ligne, après), les
  pieds de section et les lignes vides. Les commentaires des éléments de liste y ont leur propre
  stockage par index, `listComments` (clé directe → `ListComments`, avec l'empreinte de la liste lue),
  en YAML seulement : en TOML, et en YAML quand la liste a changé, ils se replient dans « avant la
  valeur ». On obtient la mise en page par une seule méthode par défaut, `getCommentLayout()`. Le
  commentaire avant la clé reste dans `getComment` / `setComment`, inchangés.
- **Intégrateur** : une classe utilitaire nouvelle, `ConfigComments`, copie et déplace toutes les
  positions pour NTConfig, commentaires par élément et empreinte compris.
- **YAML** : la lecture attribue les commentaires de SnakeYAML Engine d'après le nœud (clé, valeur ou
  élément), la position et la colonne. L'écriture produit elle-même la suite d'événements YAML, ce qui
  est nécessaire pour indenter correctement les pieds de sections imbriquées et pour placer les
  commentaires par élément (vérifié).
- **TOML** : le commentaire de fin de ligne n'est plus fusionné, et les pieds et la fin de fichier
  sont lus et écrits. Le format n'a pas de nœud de clé distinct du nœud de valeur : deux positions
  jumelles s'écrivent l'une après l'autre et se relisent fusionnées ([data-model.md](data-model.md)
  § 6).
- **Corrections** : l'en-tête n'est plus dupliqué dans les deux formats, et le texte des commentaires
  est conservé tel quel.
- **Documentation** : le `README.md` du fork expose les limites de YAML et de TOML pour les
  commentaires (FR-031), y compris celles des éléments de liste.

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
`getComment`), plus le pied de section, l'en-tête et les commentaires par élément de liste en YAML.
2 formats. Environ 17 classes de `core` qui délèguent une méthode. 10 cas de corpus, chacun en deux
formats.

Aucun point technique n'est laissé « NEEDS CLARIFICATION » : les inconnues techniques sont levées
dans [research.md](research.md). Q1 à Q4 sont répondues et appliquées, y compris Q2 (commentaires des
éléments de liste : YAML par élément tant que la liste n'a pas changé, repli sinon, TOML replié).

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principe | Vérification | Avant Phase 0 | Après Phase 1 |
|---|---|---|---|
| I. Divergence minimale | Types nouveaux dans des fichiers nouveaux (`CommentLayout`, `UnmodifiableCommentLayout`, `ListComments`, `UnmodifiableListComments`, `CommentPosition`, `CommentTarget`, `ConfigComments`, l'implémentation `SimpleCommentLayout`). Fichiers d'origine : une méthode par défaut dans deux interfaces, une délégation d'une ligne dans chaque enveloppe, la gestion de la mise en page dans `AbstractCommentedConfig`, et les parseurs et écrivains TOML (attribution, inévitable). YAML : fichiers du fork. Liste complète ci-dessous. | ✅ | ✅ |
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
├── UnmodifiableListComments.java         # NOUVEAU : commentaires par élément, + record ListFingerprint (imbriqué)
├── ListComments.java                     # NOUVEAU : vue modifiable (above / inline par index, empreinte)
├── CommentPosition.java                  # NOUVEAU : BEFORE, INLINE, AFTER
├── CommentTarget.java                      # NOUVEAU : KEY, VALUE
├── SimpleCommentLayout.java              # NOUVEAU : implémentation (cartes concurrentes si la config l'est)
├── UnmodifiableCommentLayoutView.java    # NOUVEAU : vue en lecture seule, exposée par UnmodifiableCommentLayout.view(...)
├── ConfigComments.java                   # NOUVEAU : copyAll, move, raccourcis par chemin
├── BackingMapCreator.java                # NOUVEAU : fournisseur de maps qui connaît sa concurrence (interne)
├── file/AutosaveCommentLayout.java        # NOUVEAU : mise en page qui sauvegarde à chaque écriture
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
├── YamlFormat.java                       # origine : + createWriter() qui transmet les DumpSettings
└── YamlCommentEvents.java                # NOUVEAU : traduction mise en page → CommentEvent

toml/src/main/java/re/neotamia/nightconfig/toml/
├── TableParser.java, TomlParser.java, ArrayParser.java, Toml.java     # origine : attribution (R6)
└── TableWriter.java, TomlWriter.java, ArrayWriter.java                # origine : écriture (R7)

test-shared/src/main/resources/comments/  # NOUVEAU : corpus (contrat format-rules § 1)
core/src/test/java/.../core/CommentLayoutTest.java, ConfigCommentsTest.java, ThirdPartyCommentedConfigTest.java
yaml/src/test/java/.../yaml/CommentRoundTripTest.java
toml/src/test/java/.../toml/CommentRoundTripTest.java
test-multiple/src/test/java/CommentCopyTest.java
yaml/src/test/java/.../yaml/YamlHeaderCommentTest.java, YamlParserTest.java, YamlWriterCommentsTest.java, YamlWriterTest.java   # origine : tests réactivés et étendus
toml/src/test/java/.../toml/TomlHeaderCommentTest.java, TomlParserTest.java, TomlWriterTest.java, TomlRoundTripTest.java     # origine : tests réactivés et étendus
toml/src/test/resources/roundtrip-v1.0.expected.toml   # origine : + les lignes vides que FR-015 conserve
yaml/test-comments-output.yml                          # origine : ressource de test régénérée
json/src/test/java/.../json/JsonConfigTest.java, hocon/src/test/java/.../hocon/HoconParserTest.java   # origine : + non-régression (FR-024)

README.md                                 # section « CommentedConfig: Configuration with Comments » : limites YAML / TOML (FR-031)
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
4. **YAML** : lecture (R4), commentaires par élément de liste compris, puis écriture par événements
   (R5), avec le repli quand la liste a changé.
5. **TOML** : correction de la fusion du commentaire de fin de ligne et de l'en-tête, puis pieds,
   fin de fichier et lignes vides ; et la fusion des positions jumelles (data-model § 6). Les listes
   restent en ligne et les commentaires d'éléments sont repliés : rien de neuf par élément.
6. **`CommentCopyTest`** (usage de NTConfig), **documentation** : `README.md`, section
   « CommentedConfig: Configuration with Comments », avec les limites de YAML et de TOML (FR-031),
   puis vérification complète.

## Si les réponses changent

| Question | Réponse retenue | Si la réponse est autre |
|---|---|---|
| Q1 Granularité | **répondue** : modèle BoostedYAML complet, avant / en fin de ligne / après × clé / valeur (six positions), plus lignes vides, pied et en-tête. Appliqué dans la spec, le modèle de données, les contrats et R1, R4 à R7. | Revenir à des positions par entrée sans rôle de nœud (l'ancienne réponse à Q1, depuis remplacée) : `CommentLayout` perd `afterKey`, `afterValue`, `beforeValue`, `inlineKey` et garde un seul `inlineValue` ; l'attribution YAML ne distingue plus la clé de la valeur ; le corpus `key-value-positions.*` disparaît. Environ deux positions sur six en moins, donc deux à trois fois moins de tests de corpus, mais un déplacement visible des commentaires de section (`server: # …` deviendrait un commentaire avant la valeur) et TOML n'aurait plus rien à fusionner. |
| Q2 Éléments de liste | **répondue** : YAML d'abord, TOML inchangé (R3). En YAML, `CommentLayout.listComments` garde les commentaires de chaque élément par index avec l'empreinte de la liste lue ; l'écrivain émet un commentaire par élément tant que l'empreinte correspond, et les replie au-dessus de la clé de l'entrée sinon. En TOML, repli dans les commentaires « avant » et listes en ligne. Appliqué dans la spec (FR-014, FR-031, US5, SC-001), le modèle de données § 3, les contrats et R3, R4 à R7. | *Les deux solutions écartées* : le comportement de BoostedYAML pour les deux formats (l'ancienne réponse) et l'écriture TOML des listes sur plusieurs lignes. Revenir à la première retire `listComments`, `ListComments` / `UnmodifiableListComments`, l'empreinte et le corpus `lists.*` par format attendu (un quart des tâches de format en moins) ; revenir à la seconde ajoute l'écriture multi-ligne de `ArrayWriter` et un fichier attendu TOML différent pour `lists.*`. Dans les deux cas, le corpus `lists-changed.*` disparaît, et retrouver la place d'origine demanderait de modifier l'émetteur du moteur dans le fork (R3, « SnakeYAML Engine seul »). |
| Q3 Lignes vides | **répondue** : oui, nombre de lignes vides avant chaque entrée et avant chaque pied de section (FR-015). | Non conservées : retirer `blankLinesBefore` et `blankLinesBeforeFooter` ; les écrivains gardent leur mise en page actuelle. La règle « ligne vide » de l'en-tête et des pieds TOML reste à la lecture. |
| Q4 Règle de l'en-tête | **répondue** : oui, un bloc suivi d'une ligne vide est l'en-tête, sinon il appartient à la première clé (FR-003). | « Tout bloc en tête » : le premier commentaire d'un fichier n'appartient jamais à la première clé. « Jamais à la lecture » : l'en-tête n'est plus lu (changement de comportement, à annoncer). La règle TOML des pieds devra être revue, car elle s'appuie sur la même règle. |

## Points ouverts

- **Aucune question de clarification** : Q1 à Q4 sont répondues. Les risques qui restent sont ceux
  du découpage, listés ci-dessous.
- **Recouvrement avec la spec 001** : il faut la fusionner d'abord (research R8). Si elle prend du
  retard, seules les étapes 1 et 2 avancent.
- **Forme YAML des commentaires d'éléments de liste** : avec la décision Q2, ils sont écrits par le
  moteur après l'indicateur `- `, la valeur passant à la ligne suivante (`- # above 1` puis
  `  1 # inline 1`), à chaque élément, tant que l'empreinte de la liste correspond. La mise en page
  du fichier d'origine n'est pas retrouvée : elle demanderait de modifier l'émetteur du moteur dans le
  fork, et c'est hors périmètre (research R3, « SnakeYAML Engine seul »). Une seconde écriture est
  stable.
- **Empreinte des listes** : elle n'est valable que pour la liste lue. `ConfigComments.copyAll` la
  copie telle quelle (contrat, L9), et toute modification de la liste fait retomber les commentaires
  dans « avant la valeur ». Aucun texte n'est perdu, et aucune correspondance approximative entre
  anciens et nouveaux index n'est tentée.
- **NTConfig** : le remplacement de `UserComments.copy` et de la relecture du texte par
  `ConfigComments.copyAll` se fait dans le dépôt NTConfig, hors de cette spec.

## Complexity Tracking

Aucun écart à la constitution.
