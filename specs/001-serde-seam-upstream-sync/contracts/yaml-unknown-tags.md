# Contrat : lecture YAML sûre, étiquettes inconnues et limites

**Module** : `yaml` · **Paquet** : `re.neotamia.nightconfig.yaml`
**Exigences** : FR-010 à FR-012, SC-003 · **Décisions** : [research.md](../research.md) R7

## 1. API publique ajoutée

```java
/** What the YAML parser does with a tag that is not a standard YAML tag. */
public enum UnknownTagPolicy {
    /** Fail with a ParsingException naming the tag and its position. Default. */
    REJECT,
    /** Ignore the tag and keep the data as a plain value: String for a scalar,
     *  List for a sequence, Config for a mapping. */
    KEEP_RAW
}
```

`YamlFormat` :

```java
// new
public static YamlFormat configuredInstance(LoadSettings loadSettings, DumpSettings dumpSettings,
                                            UnknownTagPolicy unknownTagPolicy);
public UnknownTagPolicy getUnknownTagPolicy();
```

Les fabriques existantes (`defaultInstance()`, `configuredInstance(LoadSettings, DumpSettings)`,
`configuredInstance(LoadSettings)`) et le constructeur `YamlParser(LoadSettings)` restent et utilisent
`REJECT`.

« Étiquette standard » : les étiquettes du schéma de base YAML 1.2 reconnues par SnakeYAML Engine
(`!!str`, `!!int`, `!!float`, `!!bool`, `!!null`, `!!seq`, `!!map`), plus les étiquettes implicites
(aucune étiquette écrite). Toute autre étiquette (`!foo`, `!!java.io.File`, `!<tag:…>`, mais aussi
`!!binary`, `!!set`, `!!timestamp`, `!!omap`) est inconnue, même quand SnakeYAML Engine sait la
construire.

La comparaison se fait sur la valeur de l'étiquette : le moteur ne renvoie ses instances partagées
que pour les étiquettes implicites, une étiquette écrite (`!!str`) est une nouvelle instance.

Un constructeur d'étiquette enregistré par l'appelant dans `LoadSettings` (`setTagConstructors`) est
ignoré : son étiquette n'est pas standard, donc elle est refusée (`REJECT`) ou lue comme donnée
brute (`KEEP_RAW`). Cette règle découle de la définition ci-dessus, ce n'est pas une décision
nouvelle.

## 2. Comportement exigé, identique sur les deux chemins

Les deux chemins de lecture sont : destination `CommentedConfig`, qui passe par `Compose` et garde
les commentaires ; et destination `Config`, qui passe par le même `Compose` puis construit l'arbre
avec `StandardConstructor`, après les mêmes contrôles.

| Entrée | `REJECT` (défaut) | `KEEP_RAW` |
|---|---|---|
| Scalaire avec étiquette inconnue (`a: !foo bar`) | `ParsingException` | `a = "bar"` (String) |
| Séquence avec étiquette inconnue (`a: !foo [1, 2]`) | `ParsingException` | `a = [1, 2]` (List) |
| Table avec étiquette inconnue (`a: !foo {b: 1}`) | `ParsingException` | `a` = sous-configuration `{b = 1}` |
| Étiquette de classe Java (`a: !!java.io.File /tmp/x`) | `ParsingException` | `a = "/tmp/x"` ; aucune instance de `File` |
| Étiquette connue du moteur mais non standard (`a: !!binary "aGk="`, `a: !!set {b: null}`, `a: !!java.util.UUID '…'`) | `ParsingException` | donnée brute : `"aGk="`, `{b = null}`, la chaîne de l'UUID |
| Constructeur d'étiquette enregistré par l'appelant (`a: !thing x`) | `ParsingException` | `a = "x"` ; le constructeur n'est pas appelé |
| Étiquette standard écrite (`a: !!str 123`, `a: !!int '7'`) | `a = "123"`, `a = 7` | idem |
| Étiquette standard sur un nœud du mauvais genre (`m: !!str {b: 1}`, `m: !!int [1]`, `m: !!map x`, `m: !!seq {b: 1}`) | `ParsingException` | `ParsingException` |
| Clé dupliquée (`a: 1` puis `a: 2`) | `ParsingException` | `ParsingException` |
| Clé non scalaire (`{x: 1}: 2`) | `ParsingException` | `ParsingException` |
| Clé récursive (`&k [*k]: 1`, limite `setAllowRecursiveKeys(false)`) | `ParsingException` | `ParsingException` |
| Structure auto-référente (`a: &r [*r]`) | `ParsingException` | `ParsingException` |
| Plus de 50 alias de collections (bombe d'alias) | `ParsingException` | `ParsingException` |

Règles :
- Y1. Aucune valeur stockée dans une configuration n'est un objet de SnakeYAML Engine (`Node`,
  `ScalarNode`…).
- Y2. Aucune classe n'est instanciée à partir d'une étiquette, quelle que soit la politique. La
  politique est appliquée sur l'arbre de nœuds, avant toute construction : une étiquette inconnue
  n'atteint jamais un constructeur, même celui que l'appelant a enregistré.
- Y3. Le message de la `ParsingException` (ou de sa cause directe) nomme l'étiquette, avec la ligne
  et la colonne quand SnakeYAML Engine les fournit.
- Y4. Aucun `Error` (dont `StackOverflowError`) ne sort du parseur pour une entrée de la table
  ci-dessus.
- Y5. Les réglages de `LoadSettings` fournis par l'appelant (nombre d'alias, clés dupliquées)
  s'appliquent aux deux chemins : les deux composent le document, donc le composeur applique les
  limites d'alias et de clés récursives, et le fork refuse lui-même une clé non scalaire, contrôle
  que SnakeYAML Engine fait d'habitude dans son constructeur.

## 3. Tests exigés

Une classe de test paramétrée sur les deux chemins couvre chaque ligne du tableau, pour les deux
politiques, et chaque étiquette que le moteur sait construire sans être standard (`!!binary`,
`!!set`, `!!timestamp`, `!!java.util.UUID`). Ce sont des fichiers de test YAML « malveillants ». Pour
chacun, le test vérifie qu'aucune classe n'est chargée ni instanciée, au moyen d'une classe sentinelle
dont le constructeur et l'initialiseur statique incrémentent un compteur (SC-003 : 0 instanciation).
Le test enregistre aussi un constructeur pour l'étiquette de la classe sentinelle dans les
`LoadSettings` de l'appelant : le compteur prouve que ce constructeur n'est jamais appelé. Ces tests
constituent la preuve qui classe `9c3631b` comme « écartée » dans le registre.

## 4. Ce qui ne change pas

L'écriture YAML, les commentaires et la conversion des scalaires standard (`convertScalarValue`
pour `!!bool`, `!!int`, `!!float`, `!!str`, `!!null`) restent inchangés ; la conversion se fait
désormais sur la valeur de l'étiquette, y compris quand elle est écrite explicitement.

Une exception : `'null'` et `"null"` entre guillemets donnent la chaîne `"null"` sur les deux
chemins, alors que `dev` la lisait `null` sur le chemin avec commentaires et perdait la valeur à
l'aller-retour, puisque `YamlWriter` écrit la chaîne `"null"` en `'null'`. Une étiquette `!!null`
écrite reste `null`.
