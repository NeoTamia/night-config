# Implementation Plan: Conservation des commentaires YAML et TOML à l'aller-retour

**Branch**: `spec/002-comment-roundtrip` (depuis `dev`) | **Date**: 2026-12-03 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/002-comment-roundtrip/spec.md`

> **Questions ouvertes** : Q1 à Q4 de la spec n'ont pas encore de réponse de l'utilisateur. Ce plan
> s'appuie sur les réponses **provisoires**. La section « Si les réponses changent » dit ce qui
> bouge pour chacune.

## Summary

- **Stockage des nouveaux commentaires** : un objet de mise en page par section, `CommentLayout`,
  porte les commentaires de fin de ligne, les pieds de section, les lignes vides et les commentaires
  d'éléments de liste. On l'obtient par une seule méthode par défaut, `getCommentLayout()`. Le
  commentaire au-dessus reste dans `getComment` / `setComment`, inchangés.
- **Intégrateur** : une classe utilitaire nouvelle, `ConfigComments`, copie et déplace tous les
  commentaires pour NTConfig.
- **YAML** : la lecture attribue les commentaires de SnakeYAML Engine d'après leur sorte et leur
  colonne. L'écriture produit elle-même la suite d'événements YAML, ce qui est nécessaire pour
  indenter correctement les pieds de sections imbriquées (vérifié).
- **TOML** : le commentaire de fin de ligne n'est plus fusionné, et les pieds et la fin de fichier
  sont lus et écrits.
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

**Scale/Scope**: 4 sortes de commentaires nouvelles. 2 formats. Environ 17 classes de `core` qui
délèguent une méthode. 7 cas de corpus, chacun en deux formats.

Aucun point technique n'est laissé « NEEDS CLARIFICATION » : les inconnues techniques sont levées
dans [research.md](research.md). Les quatre questions ouvertes portent sur le périmètre fonctionnel
et ont une réponse provisoire.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principe | Vérification | Avant Phase 0 | Après Phase 1 |
|---|---|---|---|
| I. Divergence minimale | Types nouveaux dans des fichiers nouveaux (`CommentLayout`, `UnmodifiableCommentLayout`, `ListComments`, `ConfigComments`, l'implémentation `SimpleCommentLayout`). Fichiers d'origine : une méthode par défaut dans deux interfaces, une délégation d'une ligne dans chaque enveloppe, la gestion de la mise en page dans `AbstractCommentedConfig`, et les parseurs et écrivains TOML (attribution, inévitable). YAML : fichiers du fork. Liste complète ci-dessous. | ✅ | ✅ |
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
├── data-model.md                 # sortes de commentaires, CommentLayout, règles d'attribution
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
├── UnmodifiableListComments.java         # NOUVEAU (Q2)
├── ListComments.java                     # NOUVEAU (Q2)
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
5. **TOML** : correction de la fusion du commentaire de fin de ligne et de l'en-tête, puis pieds et
   fin de fichier, lignes vides, éléments de liste.
6. **`CommentCopyTest`** (usage de NTConfig), README, puis vérification complète.

## Si les réponses changent

| Question | Réponse provisoire | Si la réponse est autre |
|---|---|---|
| Q1 Granularité | positions par entrée, pied, en-tête | Modèle BoostedYAML complet : `CommentLayout` gagne « après » et le rôle clé / valeur ; l'attribution YAML distingue la clé de la valeur ; le corpus gagne des cas. L'architecture reste. |
| Q2 Éléments de liste | conservés si la liste n'a pas changé | Hors périmètre : retirer `ListComments`, la lecture des commentaires d'éléments et l'écriture TOML multi-ligne (environ un quart du travail de format). Sans condition : retirer l'empreinte, et accepter un décalage possible des commentaires. |
| Q3 Lignes vides | conservées (nombre avant chaque entrée et chaque pied) | Non conservées : retirer `blankLinesBefore` et `blankLinesBeforeFooter` ; les écrivains gardent leur mise en page actuelle. La règle « ligne vide » de l'en-tête et des pieds TOML reste à la lecture. |
| Q4 Règle de l'en-tête | bloc suivi d'une ligne vide | « Tout bloc en tête » : le premier commentaire d'un fichier n'appartient jamais à la première clé. « Jamais à la lecture » : l'en-tête n'est plus lu (changement de comportement, à annoncer). La règle TOML des pieds devra être revue, car elle s'appuie sur la même règle. |

## Points ouverts

- Les quatre questions Q1 à Q4.
- **Recouvrement avec la spec 001** : il faut la fusionner d'abord (research R8). Si elle prend du
  retard, seules les étapes 1 et 2 avancent.
- **Forme YAML des commentaires d'éléments de liste** : SnakeYAML Engine écrit le commentaire au-dessus
  d'un élément sur la ligne du tiret (`- # …`). L'aller-retour est stable, mais la forme diffère de
  la forme usuelle (commentaire sur sa propre ligne). On l'accepte en v1. Avec l'écriture par
  événements, on pourra essayer d'émettre le commentaire avant le tiret, si l'`Emitter` le permet.
- **NTConfig** : le remplacement de `UserComments.copy` et de la relecture du texte par
  `ConfigComments.copyAll` se fait dans le dépôt NTConfig, hors de cette spec.

## Complexity Tracking

Aucun écart à la constitution.
