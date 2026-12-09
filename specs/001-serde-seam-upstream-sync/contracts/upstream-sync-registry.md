# Contrat : registre de synchronisation, script de reprise et vérification périodique

**Exigences** : FR-030 à FR-032, SC-005, SC-006 · **Décisions** : [research.md](../research.md) R8 et R9

## 1. Registre `UPSTREAM-SYNC.md` (racine du dépôt)

### Format

````markdown
# Synchronisation avec night-config d'origine

- Origine : https://github.com/TheElectronWill/night-config (branche `master`)
- Base du fork : `a3f403b26eb8cfd8a87ab4d49418798b6e8efe3b` (2025-08-08, tag d'origine `v3.8.3`)
- Procédure de reprise : voir « Reprendre une modification » plus bas.
- Les commits de fusion ne sont pas listés : leur contenu est celui des commits qu'ils fusionnent.

| SHA | Date | Sujet d'origine | Lot | Statut | Détail |
|---|---|---|---|---|---|
| `71da4cc` | 2026-03-22 | toml: fix serialization of literal multiline strings | TOML 1.1 | reprise | hunk de version `buildSrc` retiré (le pied `Upstream-Commit` prouve la reprise) |
| … | | | | | |

## Reprendre une modification
(procédure, voir § 2)
````

### Règles lues par `check.sh`

- R1. La ligne de base contient `Base du fork : \`<sha>\`` ; le SHA a au moins 7 caractères.
- R2. Une ligne de commit est une ligne de tableau dont la première cellule est un SHA entre
  backquotes : `` ^\| `[0-9a-f]{7,40}` \| ``. Elle correspond au commit d'origine dont le SHA commence
  par cette valeur.
- R3. Statut (5ᵉ cellule) : `reprise`, `à reprendre` ou `écartée`.
- R4. Pour `reprise`, l'historique du fork contient un pied `Upstream-Commit: <sha d'origine>` dont
  la valeur commence par le SHA de la ligne (c'est le pied écrit par `port.sh`). Rien d'autre ne
  prouve une reprise, pas même un numéro de PR dans la colonne Détail. La colonne Détail ne cite pas
  de SHA du fork (voir la règle du § 2).
- R5. Pour `écartée`, la colonne Détail contient une raison non vide. Quand c'est vérifiable, elle
  cite aussi le test qui prouve que le fork n'est pas concerné (constitution II).
- R6. Pour `à reprendre`, la colonne Détail peut contenir une note de conflit.
- R7. Chaque SHA n'apparaît qu'une fois.

### Contenu initial prévu (12 commits hors merges, `a3f403b..upstream/master` au 2026-12-01)

| SHA | Date | Sujet | Lot | Statut visé à la fin de la spec | Détail prévu |
|---|---|---|---|---|---|
| `71da4cc` | 2026-03-22 | toml: fix serialization of literal multiline strings | TOML 1.1 | reprise | hunk de version `buildSrc` retiré |
| `8e767c2` | 2026-03-22 | Implement TOML v1.1 | TOML 1.1 | reprise | conflits `StringParser`, `TableParser` ; défaut `v1_0` conservé |
| `d47ee2a` | 2026-03-22 | toml: update the test suite and fix bugs for TOML v1.1 | TOML 1.1 | reprise | pointeur du sous-module `toml-test` mis à jour |
| `4279e15` | 2026-03-22 | Bump version | — | écartée | version du fork gérée par release-please |
| `77d6684` | 2026-05-02 | Check SerdeKey annotation when deserializing records | records | reprise | clé du composant résolue par `configKey` (`@SerdeKey` puis stratégie de nommage) |
| `311c857` | 2026-05-02 | Deserialize config objects when deserializing records | records | reprise | |
| `bd97c85` | 2026-05-02 | Fix helpful error message | records | reprise | |
| `6c02403` | 2026-06-06 | update the readme | docs | reprise | ligne TOML du README adaptée à la main |
| `9e61e56` | 2026-06-06 | upgrade foojay gradle plugin to fix IBM_SEMERU error | build | reprise | s'applique proprement (même Gradle 8.8 que l'origine) |
| `9d2c956` | 2026-06-06 | fix some javadoc issues | docs | reprise | hunks `toml/` ; hunk `YamlFormat` sans objet (fichier réécrit pour SnakeYAML Engine) |
| `9c3631b` | 2026-07-14 | yaml: Use a safe constructor by default | YAML | écartée | vise SnakeYAML 1.x ; le fork utilise SnakeYAML Engine v2 ; preuve : test YAML des deux chemins (contrat `yaml-unknown-tags.md`) |
| `7d4b04f` | 2026-11-20 | Fix parsing hex integers ending in E/e | TOML 1.1 | reprise | ajouté par clarification Q2 |

Les merges `afff983`, `d91d791`, `8f47687` et `a971a95` ne sont pas listés (règle de format).

## 2. Script de reprise `scripts/upstream/port.sh`

```text
Usage: scripts/upstream/port.sh --type <type(scope)> <sha>...

  --type    conventional commit prefix of the ported commit, e.g. 'fix(toml)', 'feat(toml)'
  <sha>     upstream commits, in chronological order

Requires a clean worktree and every <sha> present locally (run: git fetch upstream).
Exit codes: 0 all applied, 1 conflict (git am stopped), 2 usage error, unknown or already ported sha.
```

Pour chaque SHA, dans l'ordre :
1. Refus (code 2, message `already ported`) si le SHA figure déjà dans un trailer `Upstream-Commit:` de l'historique de `HEAD` (idempotence), ou s'il est absent localement.
2. `git format-patch -1 --full-index --stdout <sha>`. `--full-index` donne des identifiants de blob
   complets, pour que la reconstruction du point de fusion ne travaille jamais sur un identifiant
   court ambigu.
3. Réécriture : `com/electronwill/nightconfig` → `re/neotamia/nightconfig` ;
   `com.electronwill.nightconfig` → `re.neotamia.nightconfig` ; `src/main/java17/` →
   `src/main/java/` ; `src/test/java11/` et `src/test/java17/` → `src/test/java/`. Après réécriture,
   le script refuse (code 2, rien n'est appliqué) un commit que ces règles feraient porter sur une
   seule et même destination (les deux variantes d'un fichier, par exemple) : `git am` appliquerait
   deux diffs sur un chemin.
4. Sujet : `<type>: <sujet d'origine>`. Si le sujet d'origine commence déjà par `<portée> : `, cette
   portée est retirée (`toml: fix` porté en `fix(toml)` donne `fix(toml): fix`, pas
   `fix(toml): toml: fix`). `git format-patch` replie un sujet long sur des lignes de continuation :
   elles sont supprimées, sinon la fin du sujet apparaît deux fois. Trailer :
   `Upstream-Commit: <sha complet>`.
5. `git am -3`. En cas de conflit : arrêt (code 1). Le script affiche les fichiers en conflit et la
   suite à faire (résoudre, `git add`, `git am --continue`, puis mettre à jour le registre). Le
   fichier en conflit garde de vrais marqueurs de conflit et aucun commit n'est créé.
6. Une fois tous les SHA appliqués, le script rappelle de passer leur ligne à `reprise` dans le
   registre ; c'est le pied `Upstream-Commit` qui la prouve, pas un SHA du fork.

La colonne Détail ne cite **pas** de SHA du fork : une fusion squash (T034) réécrit tous les SHA de
la branche, alors qu'elle conserve le corps du commit fusionné, pieds compris. `check.sh` vérifie donc
le statut `reprise` par ces pieds (R4), et une PR squashée doit garder les lignes
`Upstream-Commit:` dans son corps (entre `BEGIN_COMMIT_OVERRIDE` et `END_COMMIT_OVERRIDE`).

Les règles de réécriture vivent dans un seul fichier, `scripts/upstream/rewrite.sed`, partagé et
testé sur un patch d'exemple.

## 3. Script de vérification `scripts/upstream/check.sh`

```text
Usage: scripts/upstream/check.sh [--registry UPSTREAM-SYNC.md] [--ref upstream/master] [--format text|issue]

Exit codes: 0 registry valid and complete
            1 registry valid, upstream commits missing from it
            2 registry invalid (format rules R1-R7)
```

- Liste `git rev-list --no-merges --reverse <base>..<ref>`.
- Lit les pieds `Upstream-Commit:` de `git log --format=%B` pour vérifier R4.
- Un commit est répertorié si une ligne du registre a un SHA qui en est un préfixe.
- `--format issue` écrit sur la sortie standard le corps Markdown de l'issue : base, nombre de commits
  manquants, et un tableau SHA / date / auteur / sujet / lien vers le commit d'origine.

## 4. Workflow `.github/workflows/upstream-sync.yml`

| Élément | Valeur |
|---|---|
| Déclencheurs | `schedule: cron '0 6 * * 1'` (lundi 06:00 UTC) ; `workflow_dispatch` |
| Permissions | `contents: read`, `issues: write` |
| Extraction | `actions/checkout` avec `ref: dev` et `fetch-depth: 0` : le fichier vit sur la branche par défaut, mais les reprises et leurs pieds sont sur `dev` |
| Concurrence | groupe `upstream-sync`, `cancel-in-progress: false` : une exécution manuelle et l'exécution hebdomadaire font la queue au lieu de créer deux issues |
| Source d'origine | `git fetch --no-tags https://github.com/TheElectronWill/night-config.git master` → `FETCH_HEAD` |
| Clé d'unicité | issue **ouverte** portant le label `upstream-sync` (au plus une) |
| Titre | `Synchronisation : <n> modification(s) d'origine non répertoriée(s)` |

La logique de l'issue vit dans `scripts/upstream/sync-issue.sh`, pas dans le YAML du workflow, pour
pouvoir la tester sans GitHub :

```text
Usage: scripts/upstream/sync-issue.sh <check-exit-code> <issue-body-file> <origin-sha>
Env:   GH (default: gh), the GitHub CLI to call; tests set it to a fake script.
Exit:  0 action done or nothing to do, 2 check-exit-code 2 (invalid registry) or usage error.
```

Le workflow lance `check.sh`, en garde le code de sortie, puis appelle `sync-issue.sh`.

Comportement selon le code de sortie de `check.sh` :

| `check.sh` | Issue `upstream-sync` ouverte | Action |
|---|---|---|
| 1 (manquants) | aucune | crée le label s'il manque, puis crée l'issue avec le corps `--format issue` |
| 1 (manquants) | une | remplace le titre et le corps (pas de nouvelle issue, pas de commentaire) |
| 0 (à jour) | une | commente « registre à jour (<SHA de origin>) » puis ferme l'issue |
| 0 (à jour) | aucune | rien |
| 2 (registre invalide) | — | le job échoue ; GitHub notifie le mainteneur de l'échec |

Contrainte : `schedule` et `workflow_dispatch` ne s'exécutent que si le fichier existe sur la branche
par défaut (`main`). Le workflow y arrive avec la prochaine release ; aucune fusion anticipée de `dev`
dans `main` n'est prévue. Le travail se fait ensuite sur `dev`, d'où l'extraction explicite.
