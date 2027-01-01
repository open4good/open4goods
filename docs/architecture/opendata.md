# Open data : génération, manifests, diffusion

Jeux de données GTIN et ISBN publiés sous licence ODbL (GOU-2237). Ce document décrit l'architecture et le contrat
des manifests. Exploitation et relance : [opendata-generation.md](../operations/opendata-generation.md). Envoi vers
R2 : [opendata-r2-upload.md](../operations/opendata-r2-upload.md).

## Architecture

```mermaid
flowchart LR
  ES[(Elasticsearch partagé)] -- nuit, projection minimale --> API[api : passage hebdomadaire]
  API -- zips + manifests, manifest.json en dernier --> DISK[/opt/open4goods/opendata]
  API -- après le passage, S3 multipart, si publication.enabled --> R2[(R2 nudger-opendata, data.nudger.fr)]
  DISK -. lot 0, envoi manuel opendataR2Upload.yml .-> R2
  UI[ui : /opendata/*.zip] -- 301 si redirect-base-url, sinon 404 --> R2
  R2 -- manifest.json, cache 5 min --> FAPI[front-api /api/opendata/*]
  FAPI --> FE[pages /opendata]
```

- **Génération dans `api` uniquement** (GOU-2248) : `OpenDataGenerationScheduler` (cron
  `open-data-config.generation-cron`, par défaut samedi 20:00 Europe/Paris, GOU-3237) et `POST /opendata/generate`.
  `front-api` a `generation-enabled: false`, `ui` n'a plus la dépendance `opendata` (GOU-2290) et `OpenDataService`
  n'a plus de `@Scheduled` : seul `api` génère.
- **Rattrapage au démarrage** (GOU-2929) : un redémarrage de l'api pendant le passage hebdomadaire (release du
  29/11, GOU-2898) le perd. À `ApplicationReadyEvent`, après `open-data-config.startup-catch-up-delay` (10 min),
  si `generation-enabled` est vrai et que le `manifest.json` local a plus de `open-data-config.max-age` (7 jours) ou
  n'existe pas, `launchGeneration()` est lancé (INFO ; aucun second passage si un tourne). Manifest illisible : WARN,
  pas de rattrapage, le cron reste la règle. `open-data-config.startup-catch-up-enabled: false` désactive le tout.
  Avant, la génération tournait dans `ui` 8 h après chaque démarrage et échouait depuis juin sur la limite de 100 Mo
  du buffer de réponse Elasticsearch (GOU-2249).
- **Lecture** en deux passes (GOU-2556), pause `page-pause` (50 ms) après chaque page :
  1. passe principale (GTIN, ISBN) : `ProductRepository.exportAllAdaptive(fields, pageSize, report)` (tout le
     catalogue, lecture adaptative ci-dessous),
     `_source` limité à `OpenDataService.EXPORT_SOURCE_FIELDS` (environ 0,7 Ko par produit, 1,6 Ko au plus sur un
     échantillon de prod de 200 produits, contre environ 21 Ko complet), pages de `export-page-size` (2000, environ
     1,5 Mo par réponse). Aucun critère impact n'y est lu ;
  2. passe impact, après elle : `ProductRepository.exportAllInVerticalsAdaptive(verticals, fields, pageSize, report)`
     (`terms` sur
     `vertical`, seulement les verticales des jeux impact), `_source` limité aux colonnes communes
     (`ImpactDataset.COMMON_SOURCE_FIELDS`) et à `value` et `source.{dataSourcename,value,cleanedValue}` de chaque
     critère ou attribut d'information (GOU-2327, GOU-5583), pages de `impact-export-page-size` (500).

  Avant GOU-2556, un seul scroll lisait les critères de toutes les verticales sur tout le catalogue, par pages de 500 :
  plus de 17 h 30 le 22/11. Les seules clés d'attribut lues sont les 5 clés ISBN, les critères et les attributs d'information des jeux impact
  (`attributes.indexed.{CRITERE}`, GOU-2250) ; pas de clé Decitre (GOU-2262). Ne relève jamais le buffer du client.
- **Lecture adaptative** (GOU-2956) : point in time (keep-alive 5 min), tri `_shard_doc`, pages par `search_after`.
  Une réponse au-dessus du buffer de 100 Mo (`entity content is too long ... buffer limit`) relit la même page, depuis
  le même curseur, avec deux fois moins de produits (WARN) ; chaque page lue ensuite double la taille jusqu'à la
  taille nominale. Un produit seul au-dessus du buffer est ignoré : son curseur est lu avec le seul champ `id`, puis la
  lecture continue (WARN, compteur `opendata.export.products.skipped{pass}`, liste des 100 premiers ids en fin de
  passe). Ni doublon ni perte hors produits ignorés. La projection passe par `ProductRepository.customSourceFilter`, qui
  laisse `fetchSource` non renseigné : Spring Data Elasticsearch 6.2 traduit un `fetchSource` renseigné en
  `"_source": true` en ignorant les `includes` (GOU-2960 a corrigé la fabrique pour tous ses appelants). Jusqu'au 29/11, la passe principale lisait donc le produit complet (environ 21 Ko, beaucoup
  plus pour un produit aux milliers d'`offerNames`) et une page de 2000 a dépassé 100 Mo à 49 % (GOU-2898).
- **Progression** : une ligne INFO par passe au plus toutes les `progress-log-interval` (5 min), puis une ligne finale
  (`..., done`) : produits lus, total attendu (compte de l'index au début du passage), %, débit en produits/min, durée
  écoulée et estimation du reste.
- **Durée** (GOU-3237) : au-delà de `expected-max-duration` (`PT20H`), une seule ligne WARN avec la durée écoulée et la
  dernière progression ; le passage n'est jamais arrêté. En fin de passage, une ligne INFO
  (`Open data generation <issue> in ... (main pass ..., impact pass ..., publication ...)`).
- **Écriture** : un passage écrit dans `opendata/tmp/`, sur le même disque. Il échoue avant toute lecture si l'espace
  libre est inférieur à `min-free-space-ratio` (1,5) fois la taille des zips publiés. Le sha256, les lignes et le
  remplissage des colonnes sont calculés pendant l'écriture.
- **Garde-fou de lignes** : un jeu refusé si ses lignes sont inférieures à `min-rows-ratio` (0,9) fois celles du
  manifest publié, ou fois le compte de l'index pris au début du passage (export arrêté en route). Une baisse voulue
  s'accepte jeu par jeu par `accepted-rows` (GOU-3770) : la base devient le minimum du manifest et de la valeur
  acceptée. Même garde-fou pour les notes d'un jeu impact en version 3 de la méthode ImpactScore (GOU-5828) : refusé
  sans aucune note, ou si ses notes (`publishedScores`) sont inférieures à `min-rows-ratio` fois celles qu'il devrait
  porter (`publishedScores` + `unexplainedScores`). Quand le manifest porte `withoutOffers`, cette part est exigée deux
  fois : chez les produits avec offres, puis chez ceux sans offre. C'est le cas entre le passage à la version 3, ou un changement de
  poids ou d'échelle, et le calcul suivant : les produits gardent une note que le fichier n'explique pas. Un jeu *impact*
  refusé est isolé (GOU-2308) : il n'est pas publié, GTIN, ISBN et les autres jeux le sont ; voir
  `operations/opendata-generation.md`.
- **Publication locale** : renommages atomiques dans l'ordre zips, `gtin-manifest.json` et `isbn-manifest.json`,
  puis `manifest.json` en dernier (point de validation). `opendata/tmp/` est supprimé après chaque passage.
- **Échec visible** : toute exception termine le passage en `FAILED`, sans toucher aux fichiers publiés : log
  `ERROR`, health `openData` DOWN, métriques (voir l'exploitation). L'état n'est pas persisté : un redémarrage le remet
  à `IDLE`.

## Copie datée des jeux impact (GOU-5818)

Après un passage réussi ou partiel, avant la publication sur R2, `OpenDataService` appelle le crochet posé par `api`
(`setPublishedHook`) : `ImpactScoreHistoryWriter.copyOpenData` copie les fichiers `impact-*` dans
`<api.impactScoreHistoryFolder>/opendata/<YYYY-MM-DD>/`, sans purge (`docs/impactscore/snapshots.md`). Une exception
du crochet est journalisée et ne change ni l'issue ni la publication du passage.

## Publication sur R2 (GOU-2289)

`OpenDataPublisher`, appelé par `api` après un passage réussi, publie les fichiers locaux sur le bucket R2 par son API
S3 (`S3OpenDataStorage`, AWS SDK for Java v2, client synchrone Apache). Désactivée par défaut et en bêta
(`open-data-config.publication.enabled: false`) ; activée en prod par `application-prod.yml` (GOU-2300). Un passage en échec
ne publie rien.

Les clés publiques sont les mêmes à chaque passage. Un zip n'est donc jamais écrit sur sa clé publique : il passe
par une clé temporaire, comme dans l'envoi manuel de GOU-2285. Ordre :

1. **Contrôles locaux** : chaque zip a la taille et un sha256 valide de son manifest. Un jeu reporté (jeu impact
   refusé) n'est renvoyé que si le zip public n'a pas le sha256 de son manifest local (publication précédente en
   échec, GOU-2314) ; son manifest est toujours réécrit.
2. **Garde-fou budgétaire** : la taille du bucket après la publication (objets conservés, hors clés remplacées et
   temporaires, plus les nouveaux zips et manifests) ne doit pas dépasser `max-bucket-size` (9 Go, unités binaires de
   Spring). Sinon refus, rien n'est envoyé. Au-delà de 80 % de ce plafond, la publication se fait mais un log `WARN`
   l'annonce et la gauge `opendata.publication.bucket.projected.ratio` le montre (GOU-2616). Pendant l'envoi, la copie temporaire s'ajoute à l'ancienne version
   pendant quelques heures : l'effet sur les Go-mois facturés est négligeable.
3. **Envoi multipart** de chaque zip vers `staging-prefix` + clé (`.staging/gtin-open-data.zip`), en parts de
   `part-size` (64 Mo), débit limité à `upload-bandwidth` (2 Mo/s). En-têtes : `Content-Type: application/zip`,
   `Content-Disposition: attachment`, `Cache-Control` de `zip-cache-control` (`public, max-age=300`, comme les manifests : avec des clés fixes, un cache long ferait servir l'ancien zip alors que `manifest.json` annonce déjà le nouveau sha256), métadonnée `sha256`. Un envoi en échec est
   abandonné (`AbortMultipartUpload`).
4. **Relecture** : chaque objet temporaire est relu en entier ; son sha256 et sa taille sont comparés au manifest.
   L'ETag d'un envoi multipart n'est pas un condensé du fichier : seule la relecture prouve le contenu.
5. **Bascule** : copie serveur de chaque zip vers sa clé publique (en-têtes reposés, copie multipart au-delà de
   `copy-part-size`, car une copie simple est limitée à 5 Go), contrôle de la taille et du `sha256` de l'objet public,
   puis `gtin-manifest.json` et `isbn-manifest.json`, puis `manifest.json` en dernier, point de validation
   (`Cache-Control` de `manifest-cache-control`, 5 min).
6. **Nettoyage** : les objets temporaires, de ce passage et d'un passage interrompu, ne sont supprimés qu'après
   l'écriture de `manifest.json`.

Un échec aux étapes 1 à 4 laisse tous les objets publics intacts ; les objets temporaires du passage sont supprimés.
Un échec à l'étape 5 (rare : copies serveur et petits `PUT`) laisse `manifest.json` à l'ancienne version, alors qu'un
zip peut déjà être le nouveau, jusqu'au passage suivant. Tout échec écrit un log `ERROR`, passe la health `openData`
en DOWN et se compte dans `opendata_publication_*`.

Identifiants : `R2_ACCOUNT_ID` (variable), `R2_ACCESS_KEY_ID` et `R2_SECRET_ACCESS_KEY` (secrets) de l'environnement
GitHub `prod`, rendus pour `api` par `scripts/deploy/render-service-secrets.sh` dans son config tree
(`open-data-config.publication.*`). Ils ne sont ni dans le code ni dans `open4goods-config`. L'environnement `beta` ne
les a pas.

## Lecture du manifest par front-api (GOU-2290)

`/api/opendata/*` lit `{open-data-config.public-base-url}/manifest.json` (`OpenDataManifestService`), jamais les
comptes live de l'index : l'index et le fichier divergent (ISBN au 15/11 : 10,1 M dans l'index, 8,7 M dans le fichier).
Seul `manifest.json` est lu (écrit en dernier, ses entrées sont cohérentes entre elles) ; chaque jeu y est cherché par
son `id`. Les champs inconnus sont ignorés (ajout compatible du contrat).

| Champ de l'API | Source dans le manifest |
|---|---|
| `recordCount`, `recordCountValue` | `rows` de l'entrée du jeu |
| `lastUpdated` | `generatedAt` de l'entrée, formaté dans la langue demandée, fuseau Europe/Paris |
| `fileSize` | `bytes` |
| `sha256` | `sha256` |
| `downloadUrl` | `{public-base-url}/{gtin,isbn}-open-data.zip` (configuration, pas le manifest) |
| overview `totalProductCount`, `datasetCount`, `totalDatasetSize` | sommes des entrées `gtin` et `isbn` seulement : les jeux impact décrivent les mêmes produits |

- **Base vide** (bêta, local) : aucun appel HTTP. Les champs issus du manifest valent `null`, `downloadUrl` aussi (`ui`
  ne sert plus les fichiers) ; `headers` reste rempli. Les endpoints répondent 200.
- **Manifest absent (404), illisible ou réseau en échec** : jamais de 500. Les champs valent `null`, ou les valeurs du
  dernier manifest lu avec succès par le processus. Un WARN est écrit quand la cause change, pas à chaque lecture ;
  un INFO au retour.
- **Cache** : une lecture, réussie ou non, sert `front.opendata.manifest-cache-ttl` (5 min, comme le `max-age=300` des
  manifests sur R2). Un seul appelant relit ; les autres reçoivent la lecture précédente pendant ce temps. Délais :
  `connect-timeout` 2 s, `read-timeout` 3 s.
- **Santé** `openDataManifest` : `UNKNOWN` si la base est vide ; `DEGRADED` si le manifest est illisible, si `gtin` ou
  `isbn` manque, ou si un jeu quelconque du manifest (`impact-*` compris) n'a pas de date valide ou a plus de
  `front.opendata.max-age` (8 jours) ; `UP` sinon. Un jeu impact refusé par le contrôle de lignes garde son ancien
  `generatedAt` (isolation GOU-2308) : il passe la santé en `DEGRADED` au bout de 8 jours même si `gtin` et `isbn`
  sont frais. Le détail `problems` dit quel jeu est en cause.
  `DEGRADED` est un statut personnalisé hors de l'ordre d'agrégation : comme `ALERT` et `WARN` de `impactScoreGuard`
  (api), il ne passe jamais la santé globale de front-api en DOWN, ce qui bloquerait ses redémarrages pour un
  fichier en retard. Écart voulu avec le "DOWN" de GOU-2239 point 6.
- **Métrique** `opendata.dataset.age{dataset}` (Prometheus `opendata_dataset_age_seconds`) : maintenant moins le
  `generatedAt` de chaque jeu du manifest (`gtin`, `isbn`, `impact-*`), calculé à la lecture, donc croissant entre
  deux lectures ; NaN si inconnu. Ops branche l'alerte au-delà de 691 200 s (8 jours), sur
  `/actuator/metrics/opendata.dataset.age?tag=dataset:gtin` ou sur le `status` JSON de la santé (le code HTTP reste
  200 en `DEGRADED`).

`ui` ne génère ni ne sert aucun fichier (plus de dépendance `opendata`) : `GET`/`HEAD` sur
`/opendata/{gtin,isbn}-open-data.zip` répondent 301 vers `{open-data-config.redirect-base-url}/{nom}`, ou 404 si la
base est vide (`OpenDataRedirectProperties`). Le flux bridé (`ThrottlingInputStream`, `limitedRateStream`,
`download-speed-kb`, `concurrent-downloads`) et `downloadLimits` de l'overview sont retirés.

## Fichiers publiés

| Fichier local | Objet public | Contenu |
|---|---|---|
| `gtin.zip` | `gtin-open-data.zip` | `open4goods-gtin-dataset.csv` (UTF-8) |
| `isbn.zip` | `isbn-open-data.zip` | `open4goods-isbn-dataset.csv` (UTF-8) |
| `gtin-manifest.json`, `isbn-manifest.json` | idem | manifest d'un jeu (GOU-2239) |
| `manifest.json` | `manifest.json` | tous les jeux (contrat du plan GOU-2237) |
| `impact-{vertical}.zip` | idem | `impact-{vertical}.csv` : critères bruts d'une verticale (GOU-2250) |
| `impact-{vertical}-manifest.json` | idem | manifest d'un jeu impact |

## Contrat des manifests (`schemaVersion` 1)

Contrat public. Ajout de champs : compatible. Retrait ou changement de sens : `schemaVersion` + 1. Les dates sont en
ISO 8601 UTC, à la seconde.

`manifest.json` :

```json
{
  "schemaVersion": 1,
  "generatedAt": "2026-11-22T03:10:00Z",
  "license": "ODbL-1.0",
  "datasets": [ { "...": "entrée identique à gtin-manifest.json" } ]
}
```

`gtin-manifest.json` (et `isbn-manifest.json`, même forme) :

```json
{
  "schemaVersion": 1,
  "id": "gtin",
  "file": "gtin-open-data.zip",
  "url": "https://data.nudger.fr/gtin-open-data.zip",
  "format": "text/csv+zip",
  "license": "ODbL-1.0",
  "bytes": 6400000000,
  "sha256": "...",
  "rows": 115786654,
  "indexCount": 115790000,
  "generatedAt": "2026-11-22T02:55:00Z",
  "columns": [ { "name": "gtin", "fillRate": 1.0 } ],
  "datasetVersion": 2,
  "sample": "gtin-open-data-sample.csv"
}
```

- `bytes`, `sha256` : du zip, tel que publié.
- `rows` : lignes de données du CSV, en-tête exclu.
- `indexCount` : produits du type de code-barres dans l'index au début du passage.
- `fillRate` : part des lignes dont la cellule n'est pas vide, de 0 à 1, arrondie à 4 décimales.
- `datasetVersion` (optionnel, GOU-2745) : version des colonnes du jeu, `2` pour gtin, `impact-refrigerator` et
  `impact-washing-machine`, `1` pour les autres (`OpenDataService.DATASET_VERSIONS`) ; + 1 pour un jeu impact dont la
  catégorie est en version 3 de la méthode ImpactScore (GOU-5828). Distinct de
  `schemaVersion`, qui reste la version du contrat du manifest (`OpenDataManifest.SCHEMA_VERSION` = 1).
- `impactScore` (optionnel, GOU-5828) : seulement pour un jeu impact dont la catégorie est en version 3 de la méthode
  ImpactScore, absent sinon. `methodologyVersion`, `methodologyRevision` et `scaleRevision` sont ceux de la
  configuration au moment du passage : toute ligne du fichier qui porte une note les porte aussi.
  `scaleFile` est le nom public du fichier d'échelle du jeu (`impact-{verticale}-scale.json`), publié par le même
  passage à côté du zip. `publishedScores` compte les lignes qui portent une note. `unexplainedScores` compte les produits notés, que le calcul suivant reprend,
  dont la ligne est laissée sans note, parce que la note enregistrée n'est pas celle que donnent la méthode et
  l'échelle en vigueur ; nul juste après un calcul. Le calcul reprend les produits avec offres. Un produit noté sans
  offre n'est donc pas compté : il garde la note de son dernier calcul. Il l'est quand le calcul de sa catégorie note
  aussi les produits sans offre (`impactscore.score-without-offers-verticals`) : `withoutOffers` donne alors la part de
  ces produits dans les deux comptes, et le garde-fou exige la même part de notes chez les produits avec offres et
  chez ceux sans offre, pris à part. Avec ce réglage, un fichier contient plus de notes que de produits classés : un
  produit sans offre au dernier calcul a une note, sans rang ni nombre de produits classés, et
  `impact_score_rated_count` reste le nombre de produits classés, pas celui des lignes notées. `withoutOffers` compte les
  produits sans offre au moment de l'export : celui qui a perdu ses offres depuis le calcul y est, avec son rang.

  ```json
  "impactScore": { "methodologyVersion": 3, "methodologyRevision": "1a2b3c4d", "scaleRevision": "5e6f7a8b", "publishedScores": 1520, "unexplainedScores": 0, "scaleFile": "impact-tv-scale.json" }
  ```
- `sample` : nom public du CSV d'échantillon (en-tête et 20 premières lignes, colonnes du jeu seulement), publié à côté du zip avec les manifests ; absent pour `impact-all`.
- `url` : absent si `open-data-config.public-base-url` est vide.

## Format des CSV et journal du schéma

Colonnes et formats inchangés au lot 1, pour les réutilisateurs actuels. Les corrections (`last_updated` en ISO 8601,
URL canonique, colonne de catégorie Nudger, `souscategorie` vide) forment une version 2 du format, décidée au lot 3.
GOU-2616 en avance une partie pour tenir le budget R2.

Colonnes publiées (GOU-2616) :

- GTIN : `gtin`, `brand`, `model`, `name`, `last_updated`, `gs1_country`, `gtinType`, `offers_count`, `min_price`,
  `currency`, `sources`, `vertical` (GOU-2745, dernière colonne : identifiant de la verticale Nudger, même valeur que la
  colonne `vertical` des jeux impact, vide hors verticale) ;
- ISBN : `isbn`, `title`, `last_updated`, `offers_count`, `min_price`, `currency`, `editeur`, `format`, `nb_page`,
  `souscategorie`, `souscategorie2`, `sources`.

`last_updated` est une date UTC `AAAA-MM-JJ`, vide si inconnue. `sources` : identifiants des sources séparés par `|`
(GOU-2301). `last_updated` est une date ISO 8601 (`AAAA-MM-JJ`, UTC). La fiche produit se déduit du code : `https://nudger.fr/{gtin}`. CSV RFC 4180 en UTF-8, une cellule n'est
entre guillemets que si elle contient une virgule, un guillemet ou un saut de ligne ; zip en compression Deflate
maximale.

**Règle d'évolution** : une colonne s'ajoute seulement en fin de fichier, avec `datasetVersion` + 1 et une entrée au
journal ci-dessous. Renommer, retirer ou déplacer une colonne exige une décision de Goulven : la double diffusion
(`-v2`) ne tient pas dans le budget R2. Les noms de fichiers ne changent pas.
`ImpactDictionaryRealVerticalsTest` compare les colonnes de chaque jeu publié à la liste figée de sa version
(`services/opendata/src/test/resources/published-dataset-columns.json`) : une colonne ajoutée sans hausse de
`datasetVersion` fait échouer le test. On ajoute une entrée, on ne modifie jamais celle d'une version publiée.

Journal des modifications du schéma :

- **Jeux impact d'une catégorie en version 3 de la méthode ImpactScore (GOU-5828)** : ajout en fin de fichier de la
  note, de son rang, de l'effectif classé, de la part connue, du statut et de sa raison, des critères sans objet, de la
  version et des deux révisions du calcul, de sa date, puis d'une note de 0 à 5 par critère pondéré
  ([dictionnaire](opendata-impact-dictionary.md#colonnes-de-limpactscore-catégorie-en-version-3-de-la-méthode)).
  `datasetVersion` + 1 pour ce jeu : 3 pour `impact-refrigerator` et `impact-washing-machine`, 2 pour les autres. Aucune
  colonne existante ne change de nom ni de place. Aucune catégorie n'est en version 3 : aucun jeu publié ne change.
  Une catégorie qui revient en version 2 reprend au passage suivant ses colonnes et son `datasetVersion` d'avant :
  c'est le seul cas où cette version redescend. Une colonne ajoutée plus tard à un tel jeu, en version 2 ou 3, se place
  après ces colonnes : fige d'abord l'ordre publié, le test des listes figées échoue sinon. Le même passage publie le
  fichier d'échelle du jeu, nommé par `impactScore.scaleFile` du manifest. Tant qu'aucune catégorie
  n'a été publiée en version 3, ces listes de la version suivante (`published-dataset-columns.json`) se modifient
  librement : elles ne décrivent aucun fichier en ligne.

- **`impact-refrigerator` v2 et `impact-washing-machine` v2 (GOU-5583)** : ajout en fin de fichier de la consommation de
  l'étiquette énergie et de ses sources, colonnes d'information qui n'entrent pas dans l'ImpactScore (`datasetVersion` 2
  pour ces deux jeux). Réfrigérateurs : `energy_consumption_annual_kwh_year` et `energy_consumption_annual_source`.
  Lave-linge : `energy_consumption_100_cycles_kwh_100_cycles` et `energy_consumption_100_cycles_source`, en kWh pour 100
  cycles, sans conversion annuelle. Aucune autre colonne ne change ; les huit autres jeux impact ne changent pas.
  `impact-all` reste à 1 : il n'a pas de colonnes propres et contient les CSV des autres jeux.

- **GTIN v2 (GOU-2745, décision GOU-2742)** : ajout de `vertical` en dernière colonne (`datasetVersion` 2). Aucune
  autre colonne ne change. Lue dans le champ `vertical` déjà présent dans le `_source` des produits exportés. Surcoût
  attendu du zip < 1 % (colonne presque toujours vide, une cellule vide coûte une virgule).

- **GOU-2616** (budget R2, décision de Goulven du 23/11 sur GOU-2544 : rester sous 10 Go-mois, plafond 9 GiB
  inchangé) : `gtin.zip` atteignait 9,19 Go et la publication 9,68 Go. Retrait de `url` (GTIN et ISBN, déductible
  du code) et de `categories` (GTIN : 19 % du zip, catégories brutes des marchands, redondantes entre elles) ;
  `last_updated` passe d'epoch millisecondes à la date UTC ; guillemets seulement au besoin, y compris dans les
  jeux impact ; compression maximale. Mesure sur 210 000 lignes contiguës du zip publié : 68 % de la taille
  actuelle, soit environ 6,3 Go pour GTIN et 6,8 Go publiés au catalogue du 22/11.

- **Lot 1 (GOU-2248)**, par rapport à l'ancien fichier encore diffusé par Kaggle (GTIN : 59,7 M lignes, ISBN :
  7,76 M) : les colonnes `min_price_compensation` (héritée, à ne pas utiliser) et `classification_decitre_1`,
  `classification_decitre_2`, `classification_decitre_3` ne figurent plus dans les fichiers. `nb_page` reste dans le
  jeu ISBN, sans changement de nom.

## Datasets impact (lot 2, GOU-2250)

Un CSV zippé par verticale activée de `verticals/`, `impact-{vertical}.zip`, produit dans le même passage que GTIN et
ISBN (une seule lecture de l'index, un produit va dans chaque jeu dont il relève) et listé dans `manifest.json` avec
l'identifiant `impact-{vertical}`. La liste des verticales et des critères vient de `VerticalsConfigService` et de
`availableImpactScoreCriterias`, complété en V2 par les critères de `v2.criteriasPonderation` qu'il ne couvre pas
(ajoutés en fin, un critère dérivé par ses sources, GOU-3109) : une nouvelle verticale donne un nouveau jeu, sans liste
en dur. `DATA_QUALITY` est exclu ; une verticale sans autre critère n'a pas de jeu. Une colonne publiée n'est jamais
retirée ni renommée.

Verticales sans jeu (GOU-5928) : `open-data-config.unpublished-verticals`, `laptop` par défaut, liste celles qui n'ont
pas de jeu impact même activées : ni zip, ni entrée de manifest, ni part d'`impact-all`, ni lecture de l'index. Les pages
`/opendata`, le sitemap et les miroirs suivent, car ils lisent le manifest. Les jeux GTIN et ISBN ne lisent pas cette
liste. N'y mets pas une verticale déjà publiée : ses derniers fichiers resteraient sur le disque et sur R2.

Colonnes d'information (GOU-5583) : une verticale dont la configuration d'attributs déclare
`ENERGY_CONSUMPTION_ANNUAL` ou `ENERGY_CONSUMPTION_100_CYCLES` sans l'avoir comme critère publie quand même l'attribut,
après tous les critères (`ImpactDataset.INFORMATION_ATTRIBUTES`). Sa description dans le manifest dit qu'il n'entre pas
dans l'ImpactScore. Une verticale déjà publiée qui gagne ainsi une colonne passe à `datasetVersion` + 1. Ajouter un
critère à refrigerator ou washing-machine déplacerait ces colonnes : fige d'abord l'ordre publié.

- **Valeurs brutes uniquement** (décision du 15/11), tant que la catégorie n'est pas en version 3 de la méthode :
  valeur de `attributes.indexed.{CRITERE}` telle quelle, jamais de score agrégé, sous-score, percentile ni rang. Valeur
  absente : cellule vide, jamais de défaut.
- **Catégorie en version 3** (décision du 31/12, [`decisions.md`](../impactscore/decisions.md), GOU-5828) : les colonnes
  de l'ImpactScore ferment le fichier, après les colonnes déjà publiées, dont l'ordre reste celui que donnait la matrice
  de la version 2. L'export recopie l'évaluation enregistrée et ne calcule rien : le détail d'une note vient de
  `ImpactScoreBreakdown.ofStored`, seul lecteur d'une note enregistrée. Une évaluation d'une autre révision de la
  méthode que celle en vigueur, notée ou non, et celle d'un produit exclu (`excluded`) laissent la ligne vide. Une note
  que `ofStored` ne retrouve pas n'est pas publiée ; ces produits sont comptés dans le manifest (`impactScore.unexplainedScores`) et dans un log `WARN`, et
  le garde-fou de lignes refuse le jeu quand ils sont trop nombreux.
- **Lignes** : tous les produits de la verticale (`vertical` dans l'index), exclus compris ; `indexCount` du manifest
  est `countItemsByVertical` au début du passage et le garde-fou de lignes (0,9) s'applique.
- **Projection** : les champs ci-dessus plus `vertical`, `names.url`, `externalIds.eprel` et un champ
  `attributes.indexed.{CRITERE}` par critère ou attribut d'information ; aucune clé Decitre (GOU-2262). En version 3
  s'ajoutent `impactScoreMeta` en entier, `excluded`, `ranking.globalPosition`, `ranking.globalCount`, `scores.ECOSCORE`, le score
  de chaque critère du bloc `v3` (`scores.{CRITERE}`, tous, jamais une partie) et `attributes.all.{ATTRIBUT}.value` pour
  chaque règle "sans objet" : sans l'un d'eux, la note enregistrée ne se retrouve pas et la ligne reste vide. S'y ajoute
  le nombre d'offres des autres marchés de la cohorte (`price.markets.{MARCHE}.offersCount`), qui dit si le calcul
  suivant reprend le produit.
- **Fichier d'échelle** (catégorie en version 3, GOU-5828) : `impact-{verticale}-scale.json`, écrit par le passage à
  côté du zip et envoyé sur R2 après lui, avant le manifest qui le nomme. Poids de la matrice active, valeurs basses,
  bornes, seuils et règles "sans objet", lus là où `ImpactScoreBreakdown` les lit. Il suit son zip : un jeu refusé garde
  le fichier d'échelle de son zip publié, et le manifest reporté continue de le nommer ; sur R2, ce fichier est renvoyé
  avec le manifest reporté, pour le cas où une publication aurait échoué entre le zip et lui. Une catégorie en version 1 ou 2
  n'en a pas ; au retour en version 2, le fichier local est supprimé, l'objet R2 reste, sans manifest qui le nomme.
  `impact-all.zip` ne contient que des CSV. Le script public `scripts/opendata/impactscore_recompute.py` refait les
  notes depuis le jeu et ce fichier ; son échantillon de test sort du batch et de l'export réels
  (`ImpactScoreOpenDataSampleTest`).
- **Manifest** : les colonnes d'un jeu impact portent en plus `unit`, `description` et `source` (ajout compatible).
- Colonnes et définitions : [opendata-impact-dictionary.md](opendata-impact-dictionary.md).
- **ZIP global** : `impact-all.zip` contient les CSV de tous les jeux impact, avec son manifest (`impact-all`, lignes =
  somme des jeux). Un jeu refusé par le garde-fou y figure par son zip encore publié (GOU-2314) ; si tous le sont,
  `impact-all` reste celui du passage précédent.
- **Date de la source** : non disponible dans l'index par critère, voir `last_updated` (colonne du jeu).
- **Publication R2** : l'envoi depuis `api` (GOU-2289) publie tous les jeux du passage, `impact-all` compris ; le workflow `opendataR2Upload.yml` (jeu `impact`) envoie `impact-*.zip` et
  `impact-*-manifest.json`.

## Pages `/opendata` (GOU-2251, lot 3)

Les pages servent les réutilisateurs et le SEO. Tous les chiffres viennent du manifest (jamais de l'index) via
front-api :

- `GET /opendata/gtin`, `/opendata/isbn` : `OpenDataDatasetDto` (lignes, `generatedAt` ISO, `sizeBytes`, `sha256`,
  `license`, `columns` = nom, taux de remplissage, unité, description, source) ;
- `GET /opendata/impact` (liste des jeux impact du manifest, sans `impact-all`) et
  `GET /opendata/impact/{vertical}` (404 si le manifest n'a pas ce jeu).

Pages Nuxt : `/opendata`, `/opendata/gtin`, `/opendata/isbn`, `/opendata/impact` (hub) et
`/opendata/impact/{vertical}`. Chacune porte un JSON-LD `Dataset` construit par `app/utils/opendata.ts`
(`dateModified`, `contentSize`, `distribution`, `variableMeasured`, `creator` et `publisher` = Organization, ODbL ;
`sameAs` = miroirs data.gouv.fr, Hugging Face, Kaggle, Figshare pour GTIN et ISBN seulement ;
`spatialCoverage` France pour l'impact, sans `sameAs`). Aucune page ne publie d'`identifier` : le DOI Zenodo désigne
une version de 2024 dont les fichiers sont fermés depuis le 24/12/2026 (GOU-5045). Une valeur absente du manifest est
omise du JSON-LD, jamais remplacée. Un bandeau s'affiche quand le fichier a plus de 8 jours. Les pages impact
`[vertical]` sont ajoutées au sitemap par `server/plugins/sitemap-opendata-impact.ts`. Le score agrégé n'est pas
publié tant que la catégorie n'est pas en version 3 de la méthode (voir le dictionnaire impact) ; les textes de ces
pages le disent encore sans condition, à revoir avant d'y passer une catégorie.

Reste à faire : extrait de 20 lignes rendu en SSR (demande un fichier d'échantillon publié avec le manifest, donc un
changement du générateur), journal des versions du schéma et format v2 (proposition au CTO).

## Miroirs (lot 4, GOU-2241)

Un workflow GitHub Actions aligne les miroirs publics sur le manifest de `data.nudger.fr`, hors de `api`. Chaque
miroir est désactivé par défaut. Procédure : [opendata-mirrors.md](../operations/opendata-mirrors.md).

- data.gouv.fr : une ressource distante par jeu du manifest, mise à jour chaque semaine.
- Zenodo : une nouvelle version mensuelle du record des zips GTIN et ISBN (DOI de concept
  `10.5281/zenodo.14035435`), sous ODbL. Non activé ; l'accès aux fichiers du record est restreint depuis le 24/12/2026.
- Hugging Face : tous les jeux sauf `impact-all`, en Parquet, avec une fiche et sans historique git.

## Règle Cloudflare de reprise des téléchargements (GOU-2237, posée à la main le 29/12/2026)

La reprise des téléchargements (en-tête `Range`) dépend d'une règle posée à la main dans Cloudflare. Rien dans le
dépôt ne la crée : si elle est retirée, le défaut revient sans alerte.

- **Règle** : Cache Rule `opendata-zip-bypass`, zone nudger.fr, action "Bypass cache", expression
  `(http.host eq "data.nudger.fr" and http.request.uri.path.extension eq "zip")`.
- **Raison** : sans elle, Cloudflare retire `Range` de la première requête d'un fichier absent du cache. Le zip GTIN
  (7,4 Go) dépasse la taille maximale du cache : la reprise reçoit `200` et tout le fichier. Source :
  <https://developers.cloudflare.com/cache/reference/range-requests/>.
- **Contrôle** : cinq clés de cache neuves, à froid ; attendu `206` cinq fois et `cf-cache-status: DYNAMIC`.

  ```bash
  for n in 1 2 3 4 5; do
    curl -s --max-time 25 --max-filesize 5000000 -r 1000000-1001023 -o /dev/null \
      -w '%{http_code}\n' "https://data.nudger.fr/gtin-open-data.zip?cold=$(date +%s)-$n"
  done
  ```

  Pour l'en-tête, ajouter `-D -` et lire la ligne `cf-cache-status`.
