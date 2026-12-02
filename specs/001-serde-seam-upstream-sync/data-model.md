# Modèle de données : moteur de conversion remplaçable et synchronisation

**Spec** : [spec.md](spec.md) · **Contrats** : [contracts/](contracts/)

Cette feature ne stocke aucune donnée. Les entités sont des types d'API et un document versionné.

## 1. Contrat d'écriture : `ConfigSerializer`

| Élément | Description |
|---|---|
| Rôle | Convertit un objet Java en valeur de configuration (scalaire, `List` ou `Config`) |
| Opérations | `serialize(value, configSupplier)` ; `serializeFields(source, destination)` ; par défaut : `serializeFields(source, configSupplier)` |
| Implémentations | `ObjectSerializer` (défaut) ; moteurs externes (NTConfig 003 : Gson, Jackson) |
| Invariants | sortie composée uniquement de types de configuration (S1) ; erreurs en `SerdeException` (S2) |

## 2. Contrat de lecture : `ConfigDeserializer`

| Élément | Description |
|---|---|
| Rôle | Convertit une valeur de configuration en objet Java |
| Opérations | `deserialize(configValue, Type)` → nouvel objet ; `deserializeFields(source, destination)` → objet existant ; par défaut : `deserializeFields(source, supplier)` → nouvel objet, `deserializeToRecord(source, recordClass)` → record |
| Implémentations | `ObjectDeserializer` (défaut) ; moteurs externes |
| Invariants | entrée jamais `null` (D2) ; résultat assignable au type demandé (D3) ; erreurs en `SerdeException` / `SerdeAssertException` (D1) |

## 3. Contexte de conversion : `SerdeContext`

| Champ | Type | Règle |
|---|---|---|
| `serializer` | `ConfigSerializer` | non null |
| `deserializer` | `ConfigDeserializer` | non null |

- Il est attaché à une configuration par `Config.setSerdeContext` (existant) et lu par
  `getSerdeContext`.
- « Moteur par défaut » veut dire `serializer instanceof ObjectSerializer` (et de même pour la
  lecture). Les opérations propres au moteur par défaut (`getSerializer`, `getDeserializer`,
  `registerTypeAdapter`) n'existent que dans ce cas ; sinon elles lèvent `IllegalStateException`.
- Immuable quant au choix du moteur : aucun setter. Pour changer de moteur, on crée un nouveau
  contexte.

## 4. Erreurs de conversion

| Type | Parent | Création externe |
|---|---|---|
| `SerdeException` | `RuntimeException` | `new SerdeException(message)` et `new SerdeException(message, cause)` |
| `SerdeAssertException` (final) | `SerdeException` | `new SerdeAssertException(message)` et `new SerdeAssertException(message, cause)` |

## 5. Politique d'étiquettes YAML : `UnknownTagPolicy`

| Valeur | Effet |
|---|---|
| `REJECT` (défaut) | étiquette inconnue → `ParsingException` (étiquette et position) |
| `KEEP_RAW` | étiquette ignorée ; scalaire → `String`, séquence → `List`, table → `Config` |

Elle est portée par `YamlFormat` (immuable) et appliquée de la même façon par les deux chemins de
`YamlParser`.

## 6. Version TOML acceptée : `TomlVersion` (repris de l'origine)

| Valeur | Effet |
|---|---|
| `v1_0` (défaut) | grammaire TOML 1.0, comportement actuel |
| `v1_1` | ajoute les nouveautés de TOML 1.1 reprises de l'origine |

Elle est portée par `TomlParser` (`getTomlVersion` / `setTomlVersion`).

## 7. Registre de synchronisation (`UPSTREAM-SYNC.md`)

| Élément | Champs | Règles |
|---|---|---|
| En-tête | origine (URL, branche), base du fork (SHA complet, date) | une seule base |
| Entrée | SHA d'origine (≥ 7 car.), date, sujet, lot, statut, détail | une entrée par commit d'origine hors merges postérieur à la base ; SHA unique |

Cycle de vie d'une entrée :

```text
(absente) ──check.sh──▶ signalée dans l'issue upstream-sync
    │ ajout manuel au registre
    ▼
à reprendre ──port.sh + revue──▶ reprise (détail : SHA ou PR du fork)
    │
    └──décision motivée──▶ écartée (détail : raison [+ test])
```

`reprise` et `écartée` sont des états finaux. Revenir sur une décision se fait en modifiant la ligne,
avec une explication dans la PR.

## 8. Notification de suivi (issue GitHub)

| Élément | Valeur |
|---|---|
| Clé | label `upstream-sync`, état ouvert ; au plus une issue |
| Contenu | liste complète des commits d'origine absents du registre, réécrite à chaque exécution |
| Fermeture | automatique, à la première exécution où `check.sh` rend 0 |

## 9. Introspection du sérialiseur par défaut : `SerializedFields` (FR-040 à FR-042)

| Opération | Entrée | Sortie | Règles |
|---|---|---|---|
| `of` | `ObjectSerializer`, `Class<?>` | `Map<String, Field>` non modifiable et ordonnée | mêmes exclusions et même calcul de clé que l'écriture ; annotations de saut non appliquées ; en cas de clé en double, le champ de la classe la plus dérivée ; aucun `setAccessible` |
| `serializesTransientFields` | `ObjectSerializer` | `boolean` | `true` seulement si le sérialiseur a été construit avec `serializeTransientFields()` |

Classe utilitaire `final`, sans état, avec un constructeur privé.
