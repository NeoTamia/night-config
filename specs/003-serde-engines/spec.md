# Feature Specification: Moteurs de conversion Gson et Jackson

**Feature Branch**: `spec/003-serde-engines` (depuis `dev`)

**Created**: 2026-12-13

**Status**: Draft

**Input**: User description: découpage de la feuille de route NTConfig (`NTConfig/docs/roadmap.md`, spec F). La spec NTConfig `003-serialization-engines` est scindée : les moteurs Gson et Jackson eux-mêmes viennent dans le fork, en modules séparés, branchés sur le point d'extension de la spec 001 ; NTConfig ne garde que leur intégration. Dans l'écosystème Minecraft, Gson est presque toujours présent : un développeur doit pouvoir convertir ses objets en configuration (et l'inverse) avec Gson, puis Jackson, et leur vocabulaire (annotations, adaptateurs), dans tous les formats du fork, sans perdre les commentaires, valeurs par défaut, assertions et la stratégie de nommage du fork.

## Rôle de cette spec dans l'ensemble

- **Dépend de** la spec 001 `001-serde-seam-upstream-sync`, User Story 1 (livrée dans `dev`) : contrats d'écriture et de lecture, contexte de conversion qui accepte un moteur externe, accès typé générique, types d'erreur créables par un moteur externe. Les règles S1 à S3 et D1 à D3 de [contracts/serde-engine-api.md](../001-serde-seam-upstream-sync/contracts/serde-engine-api.md) s'appliquent aux deux moteurs de cette spec.
- **Débloque** la spec NTConfig `003-serialization-engines` (choix du moteur dans NTConfig, schéma, rapport de validation, détection des clés inconnues, migrations). NTConfig ne lit pas lui-même les annotations de métadonnées : aujourd'hui, le moteur par défaut les applique pendant la conversion. Avec Gson ou Jackson, c'est la couche de métadonnées de cette spec (User Story 2) qui le fait. NTConfig s'appuie aussi sur l'accès aux clés (User Story 3) partout où il lit aujourd'hui `@SerdeKey`, `@SerdeSkip` et la stratégie de nommage directement.

## Acteurs

- **Développeur de mod/plugin Minecraft** : a Gson à disposition (fourni par le jeu ou le serveur), connaît ses annotations et ses adaptateurs, et veut les réutiliser pour ses fichiers de configuration.
- **Développeur utilisant Jackson** : idem avec Jackson (annotations, modules).
- **Intégrateur** (NTConfig en premier lieu) : branche un de ces moteurs, applique sa stratégie de nommage, et a besoin de savoir quelles clés le moteur écrit et lit.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Convertir avec Gson (Priority: P1)

Un développeur ajoute le module Gson du fork, construit un contexte de conversion à partir de son instance Gson déjà configurée et l'attache à ses configurations. L'écriture d'un objet dans une configuration, la lecture d'une configuration vers un objet (nouveau, existant ou record) et l'accès typé aux valeurs passent par Gson. Ses annotations et adaptateurs Gson sont respectés dans les deux sens, et le résultat est le même qu'avec le moteur par défaut pour les types courants, dans chaque format du fork, clés dans le même ordre.

**Why this priority**: Forte valeur d'adoption dans l'écosystème Minecraft : un seul vocabulaire de sérialisation au lieu de deux. C'est le premier moteur demandé par NTConfig.

**Independent Test**: Exécuter une suite d'équivalence sur un jeu de modèles (scalaires, énumérations, sections imbriquées, records, listes, dictionnaires) : écrire chaque objet avec le moteur par défaut puis avec Gson, dans chaque format ; comparer les configurations obtenues (mêmes clés dans le même ordre, mêmes valeurs, mêmes types) ; relire chacune avec le moteur qui l'a écrite et comparer à l'objet d'origine.

**Acceptance Scenarios**:

1. **Given** un contexte de conversion construit avec Gson, **When** un objet des types courants est écrit dans une configuration de n'importe quel format du fork, **Then** la configuration est identique à celle que produit le moteur par défaut (mêmes clés, dans l'ordre de déclaration des champs, mêmes valeurs, mêmes types), et ne contient aucun objet propre à Gson.
2. **Given** la même configuration, **When** elle est relue avec Gson vers un nouvel objet, vers un objet existant ou vers un record, **Then** l'objet obtenu est égal à l'objet d'origine.
3. **Given** un objet existant dont certains champs ont déjà une valeur, **When** une configuration qui ne contient qu'une partie de ses clés est lue dans cet objet avec Gson, **Then** les champs dont la clé est présente sont remplacés et les autres gardent leur valeur.
4. **Given** un champ qui porte un renommage Gson, **When** l'objet est écrit puis relu, **Then** la clé écrite est le nom défini par Gson, et la lecture utilise ce nom.
5. **Given** un adaptateur de type Gson enregistré sur l'instance Gson, **When** un objet du type concerné est écrit puis relu, **Then** l'adaptateur est utilisé dans les deux sens.
6. **Given** une configuration à laquelle le contexte Gson est attaché, **When** une valeur est lue ou écrite de façon typée, avec une classe ou avec un type générique (liste d'objets), **Then** la conversion passe par Gson.
7. **Given** une valeur que Gson ne sait pas convertir (type sans constructeur utilisable, valeur d'un mauvais type), **When** la lecture échoue, **Then** l'erreur est une erreur de conversion du fork, qui nomme le chemin du champ et garde l'erreur de Gson comme cause.
8. **Given** un projet qui dépend du fork sans le module Gson, **When** ses dépendances sont résolues, **Then** Gson n'y apparaît pas ; **And given** un projet qui dépend du module Gson, **Then** Gson n'est ni embarqué ni imposé : c'est la version de l'environnement qui est utilisée.

---

### User Story 2 - Métadonnées et stratégie de nommage du fork avec tous les moteurs (Priority: P1)

Un développeur qui annote ses classes avec les annotations de métadonnées du fork (commentaire, valeur par défaut, assertion) et qui utilise une stratégie de nommage du fork passe de son moteur par défaut à Gson, sans rien changer d'autre. Les commentaires écrits, les valeurs par défaut appliquées, les assertions vérifiées et les clés produites sont les mêmes qu'avant. Un intégrateur peut appliquer une stratégie de nommage du fork à son instance Gson ou Jackson ; les annotations de renommage du moteur gardent le dernier mot.

**Why this priority**: Sans elle, passer à Gson ferait perdre silencieusement les commentaires, valeurs par défaut et assertions, et changerait les clés de fichiers existants. C'est ce dont NTConfig a besoin pour rester identique quel que soit le moteur.

**Independent Test**: Sur un modèle qui combine `@SerdeComment` (plusieurs lignes), `@SerdeDefault` (fournisseur dans la classe et dans une autre classe, conditions sur la valeur, phase), `@SerdeAssert` et les mêmes membres de `@SerdeConfig`, avec la stratégie de nommage kebab-case : écrire et relire avec le moteur par défaut puis avec Gson ; comparer les commentaires, les valeurs obtenues, les erreurs d'assertion et les clés.

**Acceptance Scenarios**:

1. **Given** un champ qui porte plusieurs `@SerdeComment`, **When** l'objet est écrit avec Gson dans une configuration commentée, **Then** le commentaire écrit est le même qu'avec le moteur par défaut, lignes jointes de la même façon.
2. **Given** un champ qui porte un `@SerdeDefault` avec fournisseur, conditions sur la valeur (absente, nulle, vide) et phase, **When** l'objet est écrit ou relu avec Gson dans chacune de ces conditions, **Then** la valeur par défaut est appliquée exactement comme avec le moteur par défaut.
3. **Given** un champ qui porte un `@SerdeAssert`, **When** une valeur qui ne la respecte pas est écrite ou relue avec Gson, **Then** une erreur d'assertion du fork est levée, comme avec le moteur par défaut.
4. **Given** une instance Gson à laquelle est appliquée la stratégie de nommage kebab-case du fork, **When** un objet avec un champ `maxHP` est écrit, **Then** la clé est `max-hp`, comme avec le moteur par défaut (et non `max-h-p`, ce que donnerait la politique de nommage intégrée à Gson).
5. **Given** la même instance et un champ qui porte un renommage Gson, **When** l'objet est écrit, **Then** le renommage Gson l'emporte sur la stratégie de nommage.
6. **Given** un fichier écrit par le moteur par défaut avec une stratégie de nommage du fork, **When** le même modèle est relu puis réécrit avec Gson et la même stratégie appliquée, **Then** toutes les clés sont reconnues et les valeurs sont conservées.

---

### User Story 3 - Connaître les clés que le moteur écrit et lit (Priority: P2)

Un intégrateur qui génère un schéma, détecte des clés inconnues ou lit une clé de version demande au moteur branché, pour une classe donnée : la clé écrite pour chaque champ (propriété, pour Jackson) ou composant de record, les noms alternatifs acceptés à la lecture, ce qui est ignoré à l'écriture, à la lecture ou dans les deux sens, si un type est écrit comme une section ou comme une valeur opaque (parce qu'un adaptateur ou un sérialiseur le prend en charge), et le nom écrit pour chaque constante d'une énumération. La même question se pose de la même façon au moteur par défaut, à Gson et à Jackson.

**Why this priority**: Nécessaire à NTConfig pour que le schéma, la détection des clés inconnues, la clé de version et les migrations suivent les clés réellement écrites (spec NTConfig `003-serialization-engines`). Un intégrateur ne voit pas les adaptateurs enregistrés sur une instance Gson ; sans cet accès, il devrait réimplémenter les règles de chaque moteur. Elle sert aussi de base à la couche de métadonnées (User Story 2).

**Independent Test**: Pour un modèle qui combine renommages, noms alternatifs, stratégie de nommage, champs ignorés dans un seul sens ou dans les deux, types pris en charge par un adaptateur et énumérations aux noms personnalisés, comparer les réponses de l'accès aux clés avec ce que chaque moteur écrit et lit réellement.

**Acceptance Scenarios**:

1. **Given** une classe dont un champ porte un renommage Gson et une instance Gson configurée avec une stratégie de nommage, **When** l'intégrateur demande les clés de la classe, **Then** il obtient, pour chaque champ, la clé que Gson écrit, et pour chaque champ ignoré, le sens dans lequel il l'est.
2. **Given** un type pris en charge par un adaptateur Gson enregistré sur l'instance, **When** l'intégrateur demande comment ce type est écrit, **Then** la réponse est « valeur opaque », et non une section dont il faudrait vérifier les clés.
3. **Given** une énumération dont une constante porte un nom sérialisé personnalisé, **When** l'intégrateur demande ses noms, **Then** il obtient les noms écrits, pas les noms Java.
4. **Given** le moteur par défaut avec une stratégie de nommage, des `@SerdeKey`, des `@SerdeSkip` et un adaptateur de type du fork, **When** l'intégrateur pose les mêmes questions, **Then** il obtient les réponses du moteur par défaut, par le même accès.
5. **Given** un record, **When** l'intégrateur demande ses clés, **Then** il obtient la clé de chaque composant.
6. **Given** un moteur externe qui n'offre pas cet accès, **When** l'intégrateur pose la question, **Then** il obtient une réponse explicite « non disponible », distincte d'une classe sans clé.

---

### User Story 4 - Convertir avec Jackson (Priority: P3)

Même parcours que les User Stories 1 à 3, avec Jackson : le développeur construit le contexte de conversion à partir de son instance Jackson configurée (modules, stratégie de nommage), et ses annotations et modules Jackson sont respectés dans les deux sens.

**Why this priority**: Moins courant dans l'écosystème Minecraft ; vient après Gson et réutilise la même suite d'équivalence, la même couche de métadonnées et le même accès aux clés.

**Independent Test**: La suite d'équivalence de la User Story 1, les vérifications des User Stories 2 et 3, avec Jackson.

**Acceptance Scenarios**:

1. **Given** un contexte de conversion construit avec Jackson, **When** un objet des types courants est écrit puis relu dans chaque format du fork, **Then** le résultat est le même qu'avec le moteur par défaut, clés dans l'ordre de déclaration, sans objet propre à Jackson dans la configuration.
2. **Given** une propriété qui porte un renommage Jackson, **When** l'objet est écrit puis relu, **Then** la clé écrite est le nom défini par Jackson, dans le fichier comme dans l'accès aux clés.
3. **Given** un module Jackson enregistré sur l'instance Jackson, **When** un objet d'un type qu'il gère est écrit puis relu, **Then** le module est utilisé dans les deux sens.
4. **Given** une classe qui utilise une propriété « déballée » (`@JsonUnwrapped`) ou des propriétés dynamiques (any-getter, any-setter), **When** elle est convertie ou que ses clés sont demandées, **Then** une erreur explicite indique que ce cas n'est pas pris en charge.
5. **Given** un projet qui dépend du fork sans le module Jackson, **When** ses dépendances sont résolues, **Then** Jackson n'y apparaît pas.

---

### Edge Cases

- **Nombres** : Gson lit un nombre sans type précis, et une cible non typée (objet quelconque, dictionnaire de valeurs quelconques) reçoit par défaut un décimal. Un entier de la configuration DOIT rester un entier, dans les deux sens et pour toute cible, sans dériver en décimal à la réécriture. Un entier trop grand pour un décimal ne perd pas de précision.
- **Valeurs nulles** : Gson omet par défaut les champs nuls ; Jackson suit son propre réglage. Ces réglages ne DOIVENT pas changer les clés écrites : un champ nul produit la même chose qu'avec le moteur par défaut (règle S3 de la spec 001). Avec un format qui n'accepte pas `null` (TOML), le moteur par défaut échoue ; les moteurs Gson et Jackson aussi, avec le chemin du champ.
- **Énumérations** : une constante au nom sérialisé personnalisé est écrite et lue sous ce nom ; un nom inconnu à la lecture donne une erreur au chemin du champ, qui liste les noms acceptés, plutôt qu'une valeur nulle silencieuse.
- **Type que le moteur ne sait pas construire** (interface, classe abstraite, classe sans constructeur utilisable et sans adaptateur) : erreur de conversion du fork au chemin du champ, jamais un objet partiel ni une valeur nulle (règle D1).
- **Types que le moteur par défaut gère et pas Gson** (dates et heures, par exemple, que TOML et YAML lisent nativement) : la valeur de la configuration n'est ni perdue ni transformée en texte en silence ; sans adaptateur, l'erreur nomme le chemin et le type. Avec Gson, une telle valeur lue dans la configuration donne toujours cette erreur, même avec un adaptateur : l'arbre de Gson ne peut porter qu'une chaîne, un nombre ou un booléen. Jackson la transmet telle quelle à ses désérialiseurs. Ces types sont hors de la suite d'équivalence.
- **Annotations du moteur par défaut qui changent une clé ou la présence d'un champ** (`@SerdeKey`, `@SerdeSkip`, `@SerdeSkipSerializingIf`, `@SerdeSkipDeserializingIf`, et `@SerdeConfig` quand son membre `key` ou un de ses membres `skip…` est renseigné) sur une classe convertie par Gson ou Jackson : erreur explicite qui nomme l'équivalent du moteur choisi, plutôt qu'un fichier aux clés différentes. Un `@SerdeConfig` qui ne porte que des commentaires, valeurs par défaut ou assertions n'est pas concerné : il est appliqué comme les annotations de métadonnées.
- **Annotations de métadonnées** (`@SerdeComment`, `@SerdeDefault`, `@SerdeAssert`, et les membres correspondants de `@SerdeConfig`) : appliquées à l'identique avec les trois moteurs, par la couche de métadonnées (User Story 2).
- **Stratégie de nommage et renommage du moteur** : quand une stratégie de nommage du fork est appliquée à l'instance du moteur, un renommage explicite du moteur (`@SerializedName`, `@JsonProperty` avec un nom) l'emporte. Les politiques de nommage intégrées au moteur peuvent différer de celles du fork (`maxHP` donne `max-h-p` avec celle de Gson, `max-hp` avec celle du fork) : seul le pont garantit les mêmes clés que le moteur par défaut.
- **Clé absente** à la lecture : sans valeur par défaut déclarée, le moteur par défaut échoue ; Gson et Jackson gardent la valeur de construction du champ, selon leur réglage. Avec `@SerdeDefault`, la couche de métadonnées applique la valeur par défaut comme le moteur par défaut. Sans, le comportement du moteur choisi est conservé et documenté ; la suite d'équivalence porte sur des configurations complètes. Un record lu par le moteur par défaut ne reçoit ni valeur par défaut ni assertion ; la couche de métadonnées fait de même.
- **Lecture dans un objet existant** : Gson ne sait pas remplir un objet déjà construit. Le module DOIT quand même le faire (FR-018) : c'est le seul chemin de chargement de NTConfig.
- **Ordre des clés** : l'ordre des clés du fichier est l'ordre d'insertion dans la configuration, décidé par le moteur. Il DOIT être l'ordre de déclaration, comme avec le moteur par défaut. Le moteur par défaut ne trie jamais : il suit l'ordre de déclaration, et les configurations gardent l'ordre d'insertion (réglage `nightconfig.preserveInsertionOrder`, actif par défaut). Les modules suivent la même règle : si l'instance fournie trie les propriétés par ordre alphabétique, quel que soit le réglage par défaut de la version du moteur, le module neutralise ce tri (FR-004). Un ordre demandé explicitement par une annotation du moteur reste respecté.
- **Options de sortie du moteur** (indentation, échappement HTML) : sans effet, puisque le texte du fichier est écrit par le format du fork, pas par le moteur.
- **Dictionnaire à clés non textuelles** : converti comme par le moteur par défaut, ou erreur explicite au chemin du champ si le moteur ne sait pas écrire ces clés en texte.
- **Moteurs combinés** : écrire avec le moteur par défaut et lire avec Gson (ou l'inverse) reste possible (règle C3 de la spec 001) ; l'accès aux clés renvoie celles du moteur interrogé.
- **Version de Gson** : le module n'est garanti que dans la plage de versions documentée, testée à ses deux bornes ; hors de cette plage, rien n'est promis.
- **Jackson 2.x** : une instance ou un module Jackson 2.x ne peut pas être passé au module Jackson, qui vise Jackson 3.x (paquets différents) ; la documentation le dit.
- **Polymorphisme** : un adaptateur polymorphe enregistré par le développeur sur son instance Gson fonctionne comme tout adaptateur, mais le cas n'est ni garanti ni testé (hors périmètre).

## Requirements *(mandatory)*

### Functional Requirements

**Modules et dépendances**

- **FR-001**: Le fork DOIT fournir un module de conversion Gson et un module de conversion Jackson, distincts l'un de l'autre et des modules existants (`core`, formats, modules de test). Chacun DOIT implémenter les contrats d'écriture et de lecture de la spec 001, dans les deux sens (objet → configuration, configuration → nouvel objet, objet existant, record).
- **FR-002**: Gson et Jackson NE DOIVENT PAS devenir des dépendances, transitives ou non, de `core`, des modules de format, ni d'un projet qui ne dépend pas du module correspondant.
- **FR-003**: Le module Gson NE DOIT PAS embarquer Gson ni l'imposer en dépendance d'exécution : il utilise la version fournie par l'environnement (Minecraft, serveur), dans une plage supportée documentée. Un projet hors d'un tel environnement ajoute Gson lui-même.
- **FR-004**: Chaque module DOIT permettre de construire, à partir d'une instance du moteur déjà configurée par le développeur, un contexte de conversion prêt à être attaché à une configuration. Le module NE DOIT PAS changer les réglages fournis, sauf ce qu'exigent FR-011 à FR-017 (nuls, nombres, énumérations, ordre des clés, construction des objets) et, sur demande de l'appelant, l'application d'une stratégie de nommage du fork (FR-042).
- **FR-005**: L'accès typé aux valeurs (lecture et écriture, avec une classe ou un type générique) d'une configuration à laquelle ce contexte est attaché DOIT passer par le moteur choisi.

**Conversion**

- **FR-010**: Les annotations et adaptateurs du moteur choisi DOIVENT être respectés à l'écriture et à la lecture : renommage, noms alternatifs à la lecture, exclusion de champs, stratégie de nommage, adaptateurs de types et fabriques d'adaptateurs pour Gson, sérialiseurs, désérialiseurs et modules pour Jackson.
- **FR-011**: Une configuration écrite par un de ces moteurs NE DOIT contenir aucun objet propre au moteur : une section devient une configuration créée par le fournisseur reçu, une liste une liste, un scalaire un type accepté par le format (règle S1).
- **FR-012**: Toute erreur de conversion DOIT être levée comme erreur de conversion du fork (ou erreur d'assertion), avec l'erreur native du moteur en cause (règles S2 et D1). Elle DOIT nommer le chemin du champ en cause, en clés de configuration et avec les index de liste, et ce chemin DOIT être exploitable par un intégrateur sans analyser le texte du message.
- **FR-013**: Une valeur nulle DOIT produire la même entrée qu'avec le moteur par défaut, quel que soit le réglage d'omission des nuls du moteur (règle S3).
- **FR-014**: Un nombre DOIT garder sa nature dans les deux sens : un entier reste un entier (y compris vers une cible non typée), un décimal reste un décimal, sans perte de précision.
- **FR-015**: Les constantes d'énumération DOIVENT être écrites et lues sous leur nom sérialisé personnalisé quand le moteur en définit un ; un nom inconnu à la lecture DOIT donner une erreur au chemin du champ.
- **FR-016**: Les clés d'une section DOIVENT être écrites dans l'ordre de déclaration des champs, propriétés ou composants, comme avec le moteur par défaut, sauf ordre demandé explicitement par une annotation du moteur.
- **FR-017**: Un type que le moteur ne sait pas construire DOIT donner une erreur de conversion qui nomme le chemin du champ et le type, jamais une valeur nulle ni un objet partiellement construit. Les records DOIVENT être pris en charge dans les deux sens par les deux moteurs.
- **FR-018**: La lecture dans un objet existant DOIT être prise en charge par les deux moteurs : les champs dont la clé est présente sont remplacés, les autres gardent leur valeur.
- **FR-019**: Sur une classe convertie par Gson ou Jackson, une annotation du moteur par défaut qui change la clé ou la présence d'un champ (`@SerdeKey`, `@SerdeSkip` et ses variantes conditionnelles, `@SerdeConfig` seulement quand son membre `key` ou un membre `skip…` est renseigné) DOIT provoquer une erreur explicite qui nomme l'équivalent du moteur choisi, ou indique qu'il n'y en a pas (ignorer un champ selon sa valeur, ou à la lecture seulement).

**Accès aux clés**

- **FR-020**: Le fork DOIT offrir un accès qui, pour une classe donnée et un moteur configuré, rend pour chaque champ (propriété, pour Jackson) ou composant de record : la clé écrite, les noms alternatifs acceptés à la lecture, et s'il est ignoré à l'écriture, à la lecture ou dans les deux sens, toujours ou seulement selon sa valeur (un champ ignoré sous condition reste une clé déclarée).
- **FR-021**: Le même accès DOIT indiquer si un type donné est écrit comme une section (dont les clés sont décrites) ou comme une valeur opaque (pris en charge par un adaptateur, un sérialiseur ou un module), y compris pour les adaptateurs enregistrés sur l'instance du moteur. Il DOIT aussi rendre, pour une énumération, le nom écrit de chaque constante.
- **FR-022**: Cet accès DOIT être disponible de la même façon pour le moteur par défaut, Gson et Jackson. Il est ajouté sans modifier de signature existante (vérification de compatibilité de la spec 001).
- **FR-023**: Les réponses de l'accès DOIVENT correspondre exactement à ce que le moteur écrit et lit ; un test DOIT le vérifier pour chaque moteur.
- **FR-024**: Les constructions dont les clés ne se décrivent pas champ par champ (`@JsonUnwrapped`, any-getter et any-setter de Jackson) DOIVENT donner une erreur explicite, à la conversion comme à l'accès aux clés.
- **FR-025**: Interrogé sur un moteur externe qui n'offre pas cet accès, le fork DOIT rendre une réponse explicite « non disponible », distincte d'une classe sans clé.

**Livraison et vérification**

- **FR-030**: Le module Gson DOIT être livré avant le module Jackson ; le module Jackson peut suivre dans une version ultérieure.
- **FR-031**: Une suite d'équivalence DOIT comparer, pour les types courants (scalaires, énumérations, sections imbriquées, records, listes, dictionnaires), la configuration écrite (clés, ordre des clés, valeurs, types) et l'objet relu par chaque moteur alternatif à ceux du moteur par défaut, dans chaque format du fork.
- **FR-032**: Le module Gson DOIT être testé aux deux bornes de sa plage de versions supportée.
- **FR-033**: La documentation utilisateur (README du fork) DOIT décrire, pour chaque moteur : comment construire et attacher le contexte, appliquer une stratégie de nommage du fork, la plage de versions supportée, l'équivalence entre les annotations du moteur par défaut et celles du moteur, et les écarts connus avec le moteur par défaut (clés absentes sans valeur par défaut, types hors équivalence, constructions non prises en charge).

**Métadonnées et nommage du fork**

- **FR-040**: `core` DOIT offrir une couche de métadonnées publique et indépendante du moteur, qui applique les annotations de métadonnées du fork à partir de l'accès aux clés (FR-020) : commentaires (y compris la jonction de plusieurs commentaires sur un champ), valeurs par défaut (fournisseur dans la classe ou dans une autre classe, conditions sur la valeur, phase d'écriture ou de lecture), assertions.
- **FR-041**: Les modules Gson et Jackson DOIVENT appliquer cette couche, de sorte que `@SerdeComment`, `@SerdeDefault`, `@SerdeAssert` et les membres correspondants de `@SerdeConfig` soient appliqués à l'identique avec les trois moteurs : mêmes commentaires, mêmes valeurs par défaut dans les mêmes conditions, mêmes erreurs d'assertion. Le comportement du moteur par défaut NE DOIT PAS changer.
- **FR-042**: Chaque module DOIT permettre d'appliquer une stratégie de nommage du fork à l'instance du moteur, de sorte que les clés produites soient celles du moteur par défaut avec la même stratégie. Un renommage explicite du moteur DOIT l'emporter sur cette stratégie.

### Key Entities

- **Moteur de conversion** : implémentation des contrats d'écriture et de lecture de la spec 001 (défaut, Gson, Jackson), portée par le contexte de conversion attaché aux configurations.
- **Instance du moteur** : objet Gson ou Jackson configuré par le développeur (annotations prises en compte, adaptateurs, modules, stratégie de nommage) ; il fait foi pour la conversion.
- **Description des clés d'un type** : section ou valeur opaque ; pour une section, pour chaque champ, propriété ou composant, la clé écrite, les noms alternatifs et le sens dans lequel il est ignoré ; pour une énumération, le nom écrit de chaque constante. « Non disponible » pour un moteur qui ne sait pas la fournir.
- **Couche de métadonnées** : application, indépendante du moteur, des commentaires, valeurs par défaut et assertions du fork, sur les clés décrites par l'accès aux clés.
- **Pont de nommage** : application d'une stratégie de nommage du fork à l'instance d'un moteur.
- **Chemin d'erreur** : suite de clés de configuration et d'index de liste qui mène à la valeur en cause.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100 % des cas de la suite d'équivalence passent avec Gson dans chaque format du fork, ordre des clés compris ; puis 100 % avec Jackson.
- **SC-002**: Un projet qui dépend de `core` et d'un module de format, sans module de moteur, a exactement les mêmes dépendances qu'avant cette fonctionnalité.
- **SC-003**: Sur l'ensemble des cas d'erreur testés (type non constructible, constante inconnue, valeur de mauvais type, annotation du moteur par défaut qui change une clé, construction non prise en charge), 100 % lèvent une erreur du fork qui porte le chemin du champ ; aucune exception propre à Gson ou Jackson ne remonte seule.
- **SC-004**: Pour 100 % des champs, propriétés, composants, types adaptés et constantes des modèles de test, les réponses de l'accès aux clés correspondent à ce que chacun des trois moteurs écrit et lit.
- **SC-005**: Sur le modèle de métadonnées de test, 100 % des commentaires, valeurs par défaut et erreurs d'assertion sont identiques avec les trois moteurs, et un fichier écrit par le moteur par défaut est relu puis réécrit par Gson avec la même stratégie de nommage sans aucune clé non reconnue.
- **SC-006**: 100 % de la suite de tests existante du fork passe sans modification, et la vérification de compatibilité de l'API ne signale aucune rupture.
- **SC-007**: Un développeur qui connaît Gson branche le moteur Gson sur une configuration existante en moins de 10 minutes à partir de la documentation.

## Assumptions

- Le point d'extension de la spec 001 (User Story 1) est livré dans `dev` et ne change pas. Cette spec ajoute à `core` l'accès aux clés et la couche de métadonnées, dans des fichiers propres au fork (constitution, principe I), sauf des ajouts minimaux dans trois fichiers d'origine : `SerdeException` et `SerdeAssertException` pour le chemin des erreurs (FR-012), `ObjectSerializer` pour que l'accès aux clés du moteur par défaut trouve le sérialiseur d'un type (FR-022) ; le moteur par défaut garde son propre traitement des annotations.
- Les modules suivent la convention des modules existants : un module par moteur, publié sous le nom du module (par exemple `serde-gson` et `serde-jackson`, groupe `re.neotamia.night-config`). Le nom définitif est fixé au plan.
- Gson est fourni par l'environnement d'exécution. La plage supportée va de **Gson 2.10.1 à 2.15.0** (relevé le 2026-12-13 dans les manifestes de version de Mojang) :
  - la borne basse est fixée par Java, pas par Gson : le fork exige Java 21, et Minecraft ne passe à Java 21 qu'en 1.20.5. Les versions 1.20 à 1.20.4 (Java 17, Gson 2.10 et 2.10.1) ne peuvent donc pas charger le fork ;
  - Minecraft embarque Gson 2.10.1 de 1.20.5 à 1.21.3, 2.11.0 de 1.21.4 à 1.21.10, 2.13.2 de 1.21.11 à 26.1.2 (Java 25), 2.14.0 en 26.2 et 26.3, et 2.15.0 en 26.4 ;
  - Gson prend en charge les records depuis 2.10, donc sur toute la plage ;
  - la borne haute suit les nouvelles versions de Minecraft ; le plan dit comment la relever.
- Jackson n'est pas fourni par Minecraft : le module Jackson dépend normalement de Jackson, qui n'est transitif que pour les projets qui choisissent ce module.
- Version majeure de Jackson : la 3.x seulement, version courante, compatible avec la version Java du fork. Une instance ou un module Jackson 2.x ne peut pas être utilisé. Les annotations Jackson restent celles de la 2.x, donc les classes annotées des utilisateurs restent valables. Le choix peut être revu en clarification ou au plan si un consommateur a besoin de la 2.x.
- Les formats du fork (JSON, TOML, YAML, HOCON) restent les seuls à lire et écrire le texte : Gson et Jackson ne servent qu'à convertir entre objets et configurations.

### Hors périmètre

- Utiliser Gson ou Jackson comme analyseur ou écrivain du format JSON (le format reste celui du fork).
- Kotlinx.serialization, Moshi ou d'autres moteurs.
- Le polymorphisme (types discriminés).
- Les propriétés « déballées » et dynamiques de Jackson (`@JsonUnwrapped`, any-getter, any-setter) : refusées avec une erreur explicite (FR-024).
- La prise en charge de Jackson 2.x (voir Assumptions).
- Les fonctions de NTConfig : choix du moteur dans son API, contraintes déclaratives, schéma, rapport de validation, détection des clés inconnues, migrations (spec NTConfig `003-serialization-engines`).
- Proposer ces modules au projet d'origine.
