# Synchronisation avec night-config d'origine

- Origine : https://github.com/TheElectronWill/night-config (branche `master`)
- Base du fork : `a3f403b26eb8cfd8a87ab4d49418798b6e8efe3b` (2025-08-08, tag d'origine `v3.8.3`)
- Procédure de reprise : voir « Reprendre une modification » plus bas.
- Vérification : `scripts/upstream/check.sh --ref upstream/master` (code 0 quand ce registre couvre
  toutes les modifications d'origine postérieures à la base).
- Les commits de fusion ne sont pas listés : leur contenu est celui des commits qu'ils fusionnent.

| SHA | Date | Sujet d'origine | Lot | Statut | Détail |
|---|---|---|---|---|---|
| `71da4cc` | 2026-03-22 | toml: fix serialization of literal multiline strings | TOML 1.1 | reprise | `a6ce12c` ; hunk de version `buildSrc` retiré (la version vient de release-please) |
| `8e767c2` | 2026-03-22 | Implement TOML v1.1 | TOML 1.1 | reprise | `422999a` ; conflits `StringParser` et `TableParser`, code du fork conservé et branches `getTomlVersion()` ajoutées ; défaut `v1_0` conservé |
| `d47ee2a` | 2026-03-22 | toml: update the test suite and fix bugs for TOML v1.1 | TOML 1.1 | reprise | `fb79f23` ; pointeur du sous-module `toml-test` mis à jour |
| `4279e15` | 2026-03-22 | Bump version | — | écartée | la version du fork est gérée par release-please ; la reprendre écraserait la version calculée |
| `77d6684` | 2026-05-02 | Check SerdeKey annotation when deserializing records | records | reprise | `b92973a` ; clé du composant résolue par `ctx.configKey` (`@SerdeKey` puis stratégie de nommage), pas par la méthode privée de l'origine |
| `311c857` | 2026-05-02 | Deserialize config objects when deserializing records | records | reprise | `86675d1` ; `deserializeToRecord(value, cls, ctx)` et `ctx.deserializeValue(value, typeConstraint)` |
| `bd97c85` | 2026-05-02 | Fix helpful error message | records | reprise | `4ef08f6` ; les clés sont résolues avant la lecture des valeurs, pour lister tous les composants manquants |
| `6c02403` | 2026-06-06 | update the readme | docs | reprise | `200bfbf` ; ligne TOML du README adaptée (`v1.0 and v1.1`), YAML reste `v1.2` |
| `9e61e56` | 2026-06-06 | upgrade foojay gradle plugin to fix IBM_SEMERU error | build | reprise | `799380b` ; s'applique proprement (même Gradle 8.8 que l'origine) |
| `9d2c956` | 2026-06-06 | fix some javadoc issues | docs | reprise | `40c9ce6` ; hunks `toml/` repris, hunk `YamlFormat` sans objet (fichier réécrit pour SnakeYAML Engine) |
| `9c3631b` | 2026-07-14 | yaml: Use a safe constructor by default | YAML | écartée | vise SnakeYAML 1.x ; le fork utilise SnakeYAML Engine v2. Preuve que le fork n'est pas concerné : `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlSafetyTest.java`, qui couvre les deux chemins de lecture, les étiquettes inconnues, les clés dupliquées, non scalaires et récursives, les structures auto-référentes et la bombe d'alias |
| `7d4b04f` | 2026-11-20 | Fix parsing hex integers ending in E/e | TOML 1.1 | reprise | `1d18e25` ; ajouté par la clarification Q2, s'applique proprement |

Les fusions `afff983`, `d91d791`, `8f47687` et `a971a95` ne sont pas listées (règle de format).

## Reprendre une modification

1. Récupérer l'origine : `git fetch upstream --no-tags`.
2. Reprendre le commit, avec son type conventionnel :
   `scripts/upstream/port.sh --type 'fix(toml)' <sha>`. Le script adapte les paquets et les chemins
   (`scripts/upstream/rewrite.sed`), réécrit le sujet en `<type>: <sujet d'origine>` et ajoute le
   pied `Upstream-Commit: <sha complet>`.
3. En cas de conflit, le script s'arrête (code 1) et liste les fichiers. Résoudre en gardant le code
   du fork et en y ajoutant le comportement de l'origine, puis `git add` et `git am --continue`.
4. Prouver le rouge : remettre le fichier concerné dans son état d'avant la reprise
   (`git checkout HEAD~1 -- <fichier>`), lancer le test concerné et vérifier qu'il échoue, puis
   restaurer (`git checkout HEAD -- <fichier>`). Consigner la commande dans la pull request.
5. Mettre à jour la ligne du registre : statut `reprise`, et dans la colonne Détail le SHA court du
   commit du fork (`git log --format=%h --grep "Upstream-Commit: <sha complet>"`).
6. Vérifier le registre : `scripts/upstream/check.sh --ref upstream/master; echo $?` doit afficher
   `0`.

Une modification écartée se justifie dans la colonne Détail, et cite le test qui prouve que le fork
n'est pas concerné quand c'est vérifiable (constitution II).
