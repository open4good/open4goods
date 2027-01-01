# Instantané mensuel de l'ImpactScore (GOU-1896)

Un document agrégé par verticale et par mois, pour l'historique de la méthode, le baromètre trimestriel et l'open data.

- **Stockage** : index Elasticsearch `impactscore-snapshots` (créé au premier écrit), id `<verticalId>_<yyyy-MM>`. Réécrire le même mois remplace le document : pas de doublon.
- **Écriture** : `BatchService.batch(vertical)`, après le scoring réussi. Le 1er du mois (UTC) l'instantané est (ré)écrit ; les autres jours, seulement s'il manque pour le mois en cours (batch raté le 1er). Un échec d'écriture est journalisé et n'arrête pas le batch.
- **Contenu** (`ImpactScoreSnapshot`) : date, version et révision de méthode, effectifs (cohorte avec offres, notés, non notés par raison, exclus par cause), percentiles p0/10/25/50/75/90/100 de la note sur 20, couverture moyenne et par critère, correspondance EPREL, top 10 des GTIN. Une donnée absente reste absente (`null`, map vide), jamais zéro.
- **Pas de donnée personnelle** : agrégats, plus les GTIN du top.
- **Lecture** : `GET /impactscore/snapshots?verticalId=&from=yyyy-MM&to=yyyy-MM` (front-api), du plus ancien au plus récent.
- **Open data (décision CTO, objectif 2.2)** : licence **Licence Ouverte Etalab 2.0** (licence de référence de l'État, compatible CC-BY, sans partage à l'identique) ; format **JSON**, les documents tels qu'exposés par `GET /impactscore/snapshots`. Le CSV à plat et la publication (data.gouv.fr ou fichier statique) se décident au lot 4. Les GTIN du top ne sont pas des données personnelles.

# Historique quotidien : une ligne par produit, une fiche d'échelle par calcul (GOU-5818)

Le batch garde la note de chaque produit à chaque calcul, et l'échelle qui l'a produite. On peut ainsi suivre la note d'un produit dans le temps et expliquer un changement (produit, méthode ou échelle).

- **Dossier** : `api.impactScoreHistoryFolder`, par défaut `<rootFolder>/impactscore-history` (en prod et en bêta `/opt/open4goods/impactscore-history`). Rien n'en est écrit dans le document produit ni dans le mapping Elasticsearch.
- **Écriture** : `BatchService.batch(vertical)`, après les contrôles de l'ImpactScore et l'instantané mensuel (`ImpactScoreHistoryWriter`). Le jour est celui de Paris (`YYYY-MM-DD`). Chaque fichier est écrit dans un fichier temporaire du même dossier puis renommé : un second batch le même jour remplace les fichiers du jour. Un échec est journalisé (`ERROR`) et n'arrête jamais le batch. Chaque écriture journalise en `INFO` la taille des deux fichiers, le nombre de lignes et le `scaleId`.
- **Aucune purge** : ces fichiers sont l'historique de la méthode. Volume attendu : environ 74 Mo par an pour les notes, 450 Mo par an pour les copies d'open data. Le dossier doit être compris dans les sauvegardes : les fichiers sont écrits en `rw-r--r--`, pour que le compte de sauvegarde en lecture seule puisse les copier hors du serveur (open4good/fleet, `roles/nudger_backup`).

## `<vertical>/<YYYY-MM-DD>.csv.gz`

CSV UTF-8 compressé, séparateur virgule, une ligne par produit de la cohorte (produits avec offre), triées par GTIN. Une valeur absente est un champ vide ; un champ n'est entre guillemets que s'il contient une virgule, un guillemet ou un saut de ligne.

| Colonne | Contenu |
|---|---|
| `gtin` | GTIN du produit |
| `status` | `RATED`, `NOT_RATED`, ou `EXCLUDED` pour un produit exclu de la verticale |
| `notRatedReason` | raison du `NOT_RATED` ; pour `EXCLUDED`, les causes d'exclusion triées, séparées par `\|` |
| `score` | note sur 20 (4 décimales), produits notés seulement |
| `position`, `ratedCount` | rang et nombre de produits classés (`ranking.globalPosition`, `globalCount`), produits notés seulement ; ils comptent des modèles dans une verticale notée par modèle |
| `coverage` | part du poids couverte par des critères réels (0 à 1, 4 décimales) |
| `methodologyVersion`, `methodologyRevision` | version et révision de la méthode (`impactScoreMeta`) |
| `scaleId` | empreinte de l'échelle appliquée, voir ci-dessous |
| `modelGroup` | dans une verticale notée par modèle ([`v3-design.md`](v3-design.md), § 10), le plus petit GTIN des fiches du modèle, autres couleurs comprises, le même sur toutes ses lignes : elles ont la même position et comptent une fois dans `ratedCount`. Vide pour une fiche seule, et sur toutes les lignes quand la verticale est notée fiche par fiche |

## `<vertical>/<YYYY-MM-DD>.scale.json`

L'échelle appliquée par ce calcul : `vertical`, `date`, `generatedAt`, `applicationVersion` (tag git le plus proche du build) et `applicationCommit`, `methodologyVersion`, `methodologyRevision`, `scaleId`, `cohortCount`, `excludedCount`, `ratedCount`, `medianScore` (sur 20 ; ces quatre valeurs comptent toujours des fiches, pas des modèles), `thresholds` (`minRealWeightCoverage`, `minRealCriteriaCount`, `minRatedForPositionLabel`, `positionLabels`) et `criteria`. Pour chaque critère actif : `weight`, `method` (`MINMAX_FIXED`, `MINMAX_QUANTILE`, `SIGMA_LEGACY`, `PERCENTILE_LEGACY`...), `betterIs`, `lowerBound` et `upperBound` réellement appliquées (valeur absolue ramenée à 0 et à 5 ; absentes pour une méthode sans bornes linéaires), `count`, `mean`, `stdDev` des valeurs observées, et `p25Relative`, premier quartile de la note relative (0 à 5) des produits notés, valeurs réelles seulement (par fiche, même dans une verticale notée par modèle, où `count`, `mean` et `stdDev` comptent des modèles).

- **`scaleId` en versions 1 et 2** : 8 premiers caractères hexadécimaux du SHA-256 de la version de méthode, des seuils (libellés de position compris) et, par critère, du poids, de la méthode, des bornes et du p25. Distinct de `methodologyRevision`, qui ne change qu'avec le YAML : à méthode égale, l'échelle bouge avec la distribution des produits.
- **`scaleId` en version 3** : la révision de l'échelle figée (`scaleRevision`, [`v3-design.md`](v3-design.md), § 5), la même chaque jour tant que l'échelle ne change pas. Elle couvre, par critère, les bornes, la valeur basse et les réglages d'attribut qui transforment une valeur en note, plus les règles "sans objet" et les seuils "Non noté". Elle ne couvre ni les poids (ils sont dans `methodologyRevision`), ni les libellés de position, ni la distribution du jour. Ces valeurs restent écrites dans le fichier. Chaque critère a en plus `lowValue`, la valeur basse donnée à une valeur inconnue (`null` pour un critère de marque).

## Copie datée de l'open data

Après chaque génération réussie (ou partielle) de l'open data, les fichiers `impact-*` du dossier de l'open data sont copiés dans `<dossier>/opendata/<YYYY-MM-DD>/`, chacun de façon atomique (`OpenDataService.setPublishedHook`). Un échec est journalisé et ne change rien à la passe.

Le sens inverse n'existe pas : les fichiers quotidiens ne sont pas publiés, et l'open data n'a pas `modelGroup`. Pour une catégorie en version 3, il publie la position et le nombre de classés enregistrés sur le produit (GOU-5828) : ils comptent des modèles quand la catégorie est notée par modèle, des fiches sinon.

## Reprise d'un export Elasticsearch

`scripts/impactscore/convert_history_jsonl.py` convertit un export JSONL de notes (une ligne par hit : `_id`, `vertical`, `scores.ECOSCORE`, `ranking`, `impactScoreMeta`) au même format, avec `scaleId` et `modelGroup` vides (l'export n'a ni l'échelle, ni les modèles : ne pas reprendre ainsi un jour où la verticale est notée par modèle). Pour la note de prod du 30/12/2026 :

```bash
python3 scripts/impactscore/convert_history_jsonl.py \
  --input ~/data/impactscore-history/2026-12-30/notes-prod.jsonl.gz --output <dossier>
```

La date est `--date`, ou le nom du dossier de l'export.

# Historique d'un produit, pour sa fiche (GOU-5827)

Les fichiers quotidiens restent la seule source. Un index à part en tire un document par GTIN ; rien n'est ajouté au document produit.

- **Stockage** : index Elasticsearch `impactscore-history` (créé au premier écrit), id = GTIN sans zéros de tête (`ImpactScoreHistory`). Seul `verticalId` est interrogeable, les points et la cause sont stockés sans être indexés.
- **Contenu** : **un point par semaine** ISO (le dernier jour noté) avec la note, le nombre de produits classés derrière (de modèles, dans une verticale notée par modèle), l'effectif, la version et le `scaleId` ; le premier jour de la note affichée ; le dernier changement et sa cause.
- **Écriture** : `BatchService.batch(vertical)`, juste après l'écriture des fichiers du jour (`ImpactScoreHistoryIndexer`). Tous les fichiers de la verticale sont relus à chaque fois : un fichier corrigé ou repris est pris en compte au batch suivant. Un échec est journalisé (`ERROR`) et n'arrête jamais le batch.
- **Reconstruction complète** : `POST /batch/impactscore-history/rebuild` (api, clé d'administration) supprime l'index et le réécrit depuis tous les fichiers. La fiche n'affiche plus d'historique pendant l'opération.
- **Lecture** : `GET /products/{gtin}/impact-score-history` (front-api). Un produit sans historique reçoit une liste vide, jamais une 404.

## Cause du dernier changement

Un changement se lit sur la note affichée, à une décimale.

| Cause | Quand | Phrase sur la fiche |
|---|---|---|
| `NEW_VERSION` | la version de la méthode a changé | la méthode est passée en version N, le produit n'a pas changé |
| `PRODUCT_DATA` | même version, même révision, même `scaleId` et même `modelGroup` | une donnée du produit a été corrigée |
| `UNKNOWN` | l'échelle a bougé ou n'est pas connue, ou la fiche est entrée dans un modèle ou en est sortie (`modelGroup` change, par exemple quand le réglage de la notation par modèle est vidé) | aucune : le produit n'a peut-être pas changé |

En version 2, le `scaleId` change presque chaque jour : la cause y est donc le plus souvent `UNKNOWN`.

## Sur la fiche

La phrase est dans le HTML du serveur. La courbe est repliée ; ses points et ECharts se chargent à l'ouverture. Elle n'est proposée qu'à partir de trois points depuis le dernier changement de version, et ouvre une ligne à chaque changement, même si une version revient (2, 3, puis 2 : trois lignes), jamais de trait de l'une à l'autre.

Le bloc n'apparaît, et la route n'est appelée, que pour un produit noté en **version 3 ou suivante** (`HISTORY_MIN_VERSION`, `ProductImpactSection.vue`). L'index et l'API accumulent déjà les points de la version 2 : ils apparaîtront avant la coupure. L'API et l'index se vérifient donc après un batch, le bloc seulement quand la version 3 est active.
