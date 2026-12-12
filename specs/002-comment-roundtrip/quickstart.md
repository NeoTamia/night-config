# Quickstart : valider la conservation des commentaires

**Spec** : [spec.md](spec.md) · **Plan** : [plan.md](plan.md)

## Prérequis

- JDK 21 (`JAVA_HOME`). Gradle 8.8 ne démarre pas avec un JDK plus récent.
- Branche rebasée sur un `dev` qui contient la spec 001 (research R8), dont la tâche `japicmp`
  réparée.

## 1. Corpus aller-retour (SC-001 à SC-003)

```sh
./gradlew :yaml:test --tests '*CommentRoundTripTest*'
./gradlew :toml:test --tests '*CommentRoundTripTest*'
```

Attendu : pour chaque fichier du corpus ([contrat format-rules](contracts/format-rules.md) § 1), les
quatre assertions du § 2 passent.

## 2. API et intégrateur (US4, SC-005)

```sh
./gradlew :core:test --tests '*CommentLayoutTest*' --tests '*ConfigCommentsTest*'
./gradlew :test-multiple:test --tests '*CommentCopyTest*'
```

`CommentCopyTest` reproduit l'usage de NTConfig : lire un fichier du corpus, reconstruire une
configuration vide de même forme, appeler `ConfigComments.copyAll`, réécrire, puis comparer au
fichier attendu. Le test ne relit jamais le texte du fichier.

## 3. Non-régression et compatibilité (SC-004)

```sh
./gradlew test-everything japicmp
```

## 4. Vérification à la main

```sh
printf '# Fichier de test\n\n# port HTTP\nport: 80 # défaut\nserver:\n  host: x\n  # debug: true\n# fin\n' > /tmp/c.yml
```

Lire `/tmp/c.yml` avec `YamlFormat.defaultInstance().createParser()` dans une `CommentedConfig`,
puis l'écrire avec `createWriter()`. Le texte obtenu doit être identique à l'entrée.
