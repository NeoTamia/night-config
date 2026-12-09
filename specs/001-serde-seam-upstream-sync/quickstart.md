# Quickstart : valider la feature

**Spec** : [spec.md](spec.md) · **Plan** : [plan.md](plan.md)

Ce guide liste les vérifications de bout en bout. Le détail des comportements est dans
[contracts/](contracts/), et le code des tests est produit à l'implémentation.

## Prérequis

- JDK 21 : Gradle 8.8 ne démarre pas avec un JDK plus récent. Par exemple :
  `export JAVA_HOME=~/.gradle/jdks/amazon_com_inc_-21-amd64-linux.2`.
- Sous-module `toml-test` initialisé en HTTPS (`.gitmodules` pointe vers
  `https://github.com/toml-lang/toml-test.git` depuis le correctif `fix/toml-test-https`) :
  `git submodule sync && git submodule update --init`.
- Remote `upstream` présent : `git remote -v` affiche
  `upstream https://github.com/TheElectronWill/night-config.git (fetch)`. Sinon :
  `git remote add upstream https://github.com/TheElectronWill/night-config.git && git remote set-url --push upstream DISABLED && git config remote.upstream.tagOpt --no-tags && git fetch upstream`.
- Accès réseau à `https://repo.neotamia.re/snapshots` (référence japicmp).

## 1. Non-régression complète (SC-001, SC-004)

```sh
./gradlew test-everything
```

Résultat attendu : succès. Les tests existants ne sont pas modifiés, à part ceux repris de l'origine
et adaptés par le script.

## 2. Compatibilité de l'API (FR-007, FR-009, SC-007)

```sh
./gradlew japicmp                                   # référence : latest.release
./gradlew japicmp -PjapicmpBaselineVersion=3.10.5   # référence explicite
```

Résultat attendu : succès, rapport dans `build/reports/japicmp.html`. Contre-épreuve à faire une
fois, en local, sans la commiter : rendre `SerdeContext.getSerializer()` package-private ; la tâche
doit alors échouer avec « Detected binary changes ».

En CI : le job Test de la PR exécute `./gradlew test japicmp`.

## 3. Moteur externe (US1)

```sh
./gradlew :core:test --tests '*SerdeEngineContractTest*'
```

Ce test vérifie que le moteur minimal du test est appelé par `setTyped`, `getTyped(Class)` et
`getTyped(Type)` (liste d'objets), qu'un `SerdeException` créé par lui remonte tel quel, et que
`getSerializer()` et `registerTypeAdapter` lèvent `IllegalStateException`. Voir
[contracts/serde-engine-api.md](contracts/serde-engine-api.md) § 8.

## 4. Sûreté YAML (US2, SC-003)

```sh
./gradlew :yaml:test --tests '*YamlSafetyTest*'
```

La matrice du [contrat YAML](contracts/yaml-unknown-tags.md) § 2 doit passer sur les deux chemins et
pour les deux politiques, avec 0 instanciation de la classe sentinelle. Vérification à la main :

```sh
printf 'a: !foo bar\n' > /tmp/t.yml
# Parse with YamlFormat.defaultInstance(), once into Config.inMemory() and once into
# CommentedConfig.inMemory(): both must throw ParsingException mentioning "!foo".
```

## 5. Records et TOML (US3, US4)

```sh
./gradlew :core:test --tests '*SerdeWithRecordTest*'
./gradlew :toml:test :test-multiple:test
```

Les tests repris de l'origine passent : records avec `@SerdeKey`, sous-configurations dans les
records, message d'erreur qui nomme le record et le composant, TOML 1.1 avec
`TomlParser#setTomlVersion(TomlVersion.v1_1)`, `0xBEE` lu comme entier. Un fichier TOML 1.0 relu puis
réécrit reste identique.

## 6. Registre et reprise (US5, SC-005)

```sh
git fetch upstream
scripts/upstream/check.sh --ref upstream/master; echo "exit=$?"
```

Résultat attendu : `exit=0`, ce qui veut dire que les 12 commits hors merges sont répertoriés avec
un statut valide. Les lignes `reprise` sont prouvées par leurs pieds `Upstream-Commit:` dans
l'historique, pas par un SHA du fork (règle R4). Un pied perdu par une fusion squash se rétablit
sans toucher au code : `git commit --allow-empty --trailer "Upstream-Commit: <sha d'origine>"` ; un
numéro de PR dans la colonne Détail ne remplace pas ce pied.

Essai du script de reprise dans un worktree jetable (déjà repris : il doit refuser, par idempotence) :

```sh
git worktree add --detach /tmp/port-try HEAD
(cd /tmp/port-try && scripts/upstream/port.sh --type 'fix(toml)' 7d4b04f); echo "exit=$?"
git worktree remove --force /tmp/port-try
```

## 7. Vérification périodique (FR-032, SC-006)

Elle n'est possible qu'une fois `upstream-sync.yml` sur `main`, c'est-à-dire après la prochaine
release, ou sur une copie de test du dépôt.

1. Retirer une ligne du registre sur une branche de test, puis lancer le workflow
   (`gh workflow run upstream-sync.yml --ref <branche>`, si le fichier existe sur `main`).
   Attendu : une issue `upstream-sync` est ouverte et liste ce commit.
2. Relancer le workflow. Attendu : la même issue est mise à jour, sans nouvelle issue.
3. Remettre la ligne et relancer. Attendu : l'issue est commentée, puis fermée.

Sans `main` : `scripts/upstream/check.sh --format issue` permet de vérifier le corps produit en
local.
