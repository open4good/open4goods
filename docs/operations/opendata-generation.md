# Génération open data (api)

Exploitation du passage hebdomadaire qui produit `gtin.zip`, `isbn.zip` et leurs manifests dans
`/opt/open4goods/opendata/` (GOU-2248). Architecture et contrat : [opendata.md](../architecture/opendata.md).

## Planification

- `api` seul, `open-data-config.generation-cron` (`OPEN_DATA_GENERATION_CRON`), par défaut `0 0 20 * * SAT`,
  fuseau `Europe/Paris` (samedi 20:00, GOU-3237). Mesure du 29-30/11 (prod, v1.0.94) : passe principale 15 h 55
  (131 M produits, ~137 000/min), passe impact 2 min 53, publication 59 min 32, total 16 h 58. Le passage finit donc
  le dimanche vers 13:00 Paris, hors du train de release (lundi à vendredi) ; il chevauche le batch du dimanche
  (12:00Z), ce qui ne coûte qu'environ 10 % de débit. Le rattrapage au démarrage (`max-age`, 7 jours) reste cohérent :
  le manifest est écrit vers le dimanche midi, il a ~6 j 8 h au cron suivant.
  `-` désactive le cron sans désactiver le déclencheur manuel.
- `open-data-config.generation-enabled` (`OPEN_DATA_GENERATION_ENABLED`, `true` par défaut dans `api`, `false` en
  `local` et `dev`) coupe toute génération.
- Un seul passage à la fois ; il tourne sur le thread `opendata-generation`, hors du planificateur.

## Suivre un passage en cours

Deux lectures successives (GOU-2556) : la passe principale (GTIN, ISBN, tout le catalogue), puis la passe impact
(verticales impact seulement). Chacune écrit dans `nohup-api.log`, au niveau INFO (logger
`org.open4goods.services.opendata`, gardé en INFO par `application.yml` malgré le WARN de `org.open4goods`), une ligne
au plus toutes les 5 minutes (`progress-log-interval`) :

```text
Open data main pass: 1200000 / 4800000 products read (25.0 %), 40000 products/min, 0h30m00s elapsed, about 1h30m00s left
```

```bash
grep "Open data .* pass:" /opt/open4goods/logs/nohup-api.log | tail -n 3
```

Durée (GOU-3237) : au-delà de `expected-max-duration` (`PT20H`), une seule ligne WARN, le passage continue :

```text
Open data generation still running after 20h00m59s (bound 20h00m00s, not stopped): Open data main pass: ...
```

En fin de passage, une ligne INFO avec l'issue, la durée totale et celle de chaque étape :

```text
Open data generation succeeded in 16h58m00s (main pass 15h55m00s, impact pass 0h02m53s, publication 0h59m32s)
```

```bash
grep -E "Open data generation (still running|succeeded in|failed in|partial in)" /opt/open4goods/logs/nohup-api.log | tail -n 3
```

## Relance manuelle

Clé `admin-key` (secret `O4G_INTERNAL_API_KEY`), brute dans l'en-tête `Authorization`, hors de la fenêtre batch :

```bash
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" https://api.nudger.fr/opendata/generate
curl -H "Authorization: $O4G_INTERNAL_API_KEY" https://api.nudger.fr/opendata/generation
```

`POST` répond 202 (passage lancé) ou 409 (passage en cours, ou génération désactivée), avec l'état courant. Le `GET`
renvoie `state` (`IDLE`, `RUNNING`, `SUCCEEDED`, `FAILED`), `startedAt`, `finishedAt`, `lastSuccessAt`, `error` et
`rows` par jeu.

L'ancien `GET /opendata/generate` de `ui` est retiré.

## Redéploiement différé, bêta et prod (GOU-2298, GOU-2928)

Un passage (~17 h) pose le même marqueur que le batch, `api-batch.marker` (propriété `batch-running-marker`), du
début à la fin du passage, publication R2 comprise, échec ou interruption compris. Tant qu'il désigne une api vivante,
ni le Beta Build ni la release prod ne redémarrent l'api (`DEFERRED: api restart deferred`) : une release taguée
pendant le passage du week-end ne le coupe plus (29/11, GOU-2898). Le marqueur est partagé avec le batch : le
fichier ne disparaît qu'à la fin du dernier des deux, et chaque entrée ou sortie non finale le réécrit : son mtime
reste récent, la limite de 36 h du déploiement ne court pas depuis le début du passage (GOU-3328). Voir `ci-workflows-status.md`.

## Jeu impact refusé (GOU-2308)

Le garde-fou de lignes (`min-rows-ratio`, 0,9) s'applique jeu par jeu. Un jeu **impact** sous le seuil est isolé : son
zip et son manifest publiés restent ceux du passage précédent (le manifest précédent reste listé dans `manifest.json`),
et GTIN, ISBN et les autres jeux impact sont rafraîchis et publiés. `impact-all.zip` est reconstruit avec le CSV du
zip encore publié pour chaque jeu refusé, et ses lignes comptent celles du manifest reporté (GOU-2314) : il reste
cohérent avec les zips par verticale. Si tous les jeux impact sont refusés, `impact-all.zip` et son manifest restent
ceux du passage précédent, toujours listés dans `manifest.json`. Le log `ERROR` `Open data impact dataset not published, the previous version stays` donne la cause, le passage
est en `FAILED` (`error` : `Datasets not published: <jeux et causes>`), la health `openDataService` passe DOWN et la métrique
`outcome="partial"` est incrémentée. Un jeu GTIN ou ISBN sous le seuil fait toujours échouer tout le passage.

Pour une catégorie en version 3 de la méthode ImpactScore, le même garde-fou porte aussi sur les notes (GOU-5828).
Entre le passage à la version 3, ou un changement de poids ou d'échelle, et le batch de scores suivant, les produits
gardent une note que le fichier n'explique pas : le jeu est refusé s'il n'a aucune note, ou si plus de
`1 - min-rows-ratio` des produits notés avec offres sont dans ce cas. Dans une catégorie dont le batch note aussi les
produits sans offre (`impactscore.score-without-offers-verticals`), la même part est exigée une seconde fois, chez les
produits sans offre pris à part : leurs notes, plus nombreuses, ne cachent pas celles qui manquent avec offres. Quand
ces produits sont peu nombreux, une seule note manquante suffit : en dessous de dix, elle fait refuser tout le jeu. Le
batch suivant la recalcule. Si elle manque encore après lui, ouvrir une carte : `accepted-rows` ne lève pas ce refus.
Relancer la génération après le batch : c'est un
passage complet, d'environ 17 h (`POST /opendata/generate`), pas celui du seul jeu refusé. La health `openDataService`
reste DOWN jusqu'à la fin de ce passage, ou du passage du samedi. Pour l'éviter, passer une catégorie en version 3 en
semaine : son batch de scores tourne avant le passage du samedi 20:00, qui publie alors le jeu sans refus.

Le seuil se compare au **manifest publié**, qui reste celui du dernier passage accepté tant que le jeu est refusé : une
baisse voulue (nettoyage du périmètre d'une verticale, produits déplacés vers une nouvelle verticale) serait refusée à
chaque passe et le jeu vieillirait. Pour l'accepter (GOU-3770), jeu par jeu et sans baisser `min-rows-ratio` :

1. vérifier que la baisse est voulue : le compte de l'index (alias `products`, agrégation `vertical`) égale les
   lignes du log de refus, et la baisse s'explique par des changements mergés ;
2. ajouter le jeu dans `open-data-config.accepted-rows` de `application-prod.yml`, avec les lignes attendues ; le log
   de refus donne la ligne à écrire (`if the drop is wanted, set open-data-config.accepted-rows.<id>: <lignes>`) ;
3. au passage suivant, le seuil se compare au minimum des lignes du manifest publié et de la valeur acceptée, toujours
   avec le ratio 0,9 : une baisse plus forte que prévu reste refusée (`...; accepted rows <valeur>`) ;
4. une fois le jeu publié, son manifest devient la nouvelle base et l'entrée est sans effet : la retirer par une PR de
   nettoyage.

GTIN et ISBN suivent la même règle (clés `gtin`, `isbn`). La garde sur le compte de l'index (export arrêté en route)
n'est pas concernée.

Sur R2, la publication du passage compare chaque jeu reporté au zip public (taille et métadonnée `sha256`). Si R2 sert
une autre version (une publication précédente a échoué), la version locale reportée est renvoyée avec les nouveaux
jeux : `manifest.json` sur R2 n'annonce jamais un zip que R2 ne sert pas. Sinon seul son manifest est réécrit.

## Surveillance

- Log `ERROR` `Open data generation failed, the published files and manifests are unchanged`, avec la cause.
- Health `openDataService` de `api` : DOWN après un passage en échec (détails `state`, `error`, `lastSuccessAt`) ou une
  publication R2 en échec (`publicationError`, affiché aussi quand le passage a échoué), UNKNOWN si un zip publié
  manque, UP sinon.
- Métriques Micrometer (noms Prometheus) :
  - `opendata_generation_runs_total{outcome="success|partial|failure"}` (`partial` : jeux impact refusés, les autres
    publiés) ;
  - `opendata_generation_duration_seconds{outcome}` ;
  - `opendata_generation_failed` (1 si le dernier passage du processus a échoué) ;
  - `opendata_generation_running` ;
  - `opendata_generation_last_success_timestamp_seconds` (NaN sans succès depuis le démarrage) ;
  - `opendata_dataset_rows{dataset}` (`gtin`, `isbn`, `impact-{verticale}`, `impact-all` ; un jeu refusé garde la
    valeur de son dernier passage publié par le processus).
- Publication sur R2 (GOU-2289, si `open-data-config.publication.enabled`) :
  - `opendata_publication_runs_total{outcome="success|failure"}` ;
  - `opendata_publication_duration_seconds{outcome}` ;
  - `opendata_publication_failed` (1 si la dernière publication du processus a échoué) ;
  - `opendata_publication_last_success_timestamp_seconds` ;
  - `opendata_publication_bucket_size_bytes` (taille du bucket après la dernière publication réussie) ;
  - `opendata_publication_bucket_projected_ratio` (taille prévue par le garde-fou budgétaire à la dernière publication,
    acceptée ou refusée, rapportée à `max-bucket-size` ; log `WARN` au-delà de 0,8, GOU-2616) ;
  - `opendata_publication_enabled`.
  La health `openDataService` passe en DOWN après une publication en échec (détails `publication`, `publicationError`). Log
  `ERROR` `Open data publication on R2 failed`, avec la cause.
- Âge des fichiers publiés, côté front-api (lecture de `https://data.nudger.fr/manifest.json`, GOU-2290, détail dans
  l'[architecture](../architecture/opendata.md#lecture-du-manifest-par-front-api-gou-2290)) :
  - `opendata_dataset_age_seconds{dataset="gtin|isbn|impact-..."}` (Micrometer `opendata.dataset.age`) : maintenant
    moins le `generatedAt` du jeu, NaN si inconnu. **Alerte Ops : au-delà de 691 200 s (8 jours).**
  - Health `openDataManifest` de front-api : `DEGRADED` si le manifest est illisible (404, réseau, JSON invalide), si
    `gtin` ou `isbn` manque, ou si un jeu (`impact-*` compris) n'a pas de date valide ou a plus de 8 jours
    (`front.opendata.max-age`), par exemple un jeu impact refusé et reporté ; lire `problems` ; détails `state`,
    `datasetAgeSeconds`, `problems`. `UNKNOWN` tant que `open-data-config.public-base-url` est vide (bêta). Ce statut
    ne change pas la santé globale de front-api, et `/actuator/health/openDataManifest` répond **200** même en
    `DEGRADED` : une alerte sur ce point doit lire le champ JSON `status`, pas le code HTTP.
  - Sans registre Prometheus dans le dépôt, la jauge se lit sur
    `/actuator/metrics/opendata.dataset.age?tag=dataset:gtin` (idem `isbn`), valeur en secondes.
  - Log WARN `Open data manifest ... unavailable (...)` au changement de cause, INFO `... is readable again` au retour.
- Contrôle quotidien du manifest public (GOU-4789) : le job `freshness` du workflow `🪞 Open data → miroirs`
  échoue chaque jour à 06:17 UTC si `manifest.json` ou un jeu a plus de 8 jours, ou si un jeu encore listé
  sur data.gouv.fr en a disparu, et ouvre alors une issue chez Ops par le webhook de sa routine. Détail, seuil et essai :
  [opendata-mirrors.md](opendata-mirrors.md#contrôle-de-fraîcheur-du-manifest-gou-4789).

## Échecs et reprise

| Cause | Message | Action |
|---|---|---|
| Disque | `Not enough free disk space ... required` | libérer de l'espace (1,5 fois les zips publiés), relancer |
| Lignes perdues | `Dataset gtin refused: ... the published manifest has ...` ou `... the index counted ...` | vérifier l'index (réindexation, purge), relancer ; une baisse voulue d'un jeu s'accepte par `accepted-rows` (voir [Jeu impact refusé](#jeu-impact-refusé-gou-2308)), sans baisser `min-rows-ratio` |
| Elasticsearch | exception ES (timeout, 429, PIT expiré) | vérifier l'ES, relancer ; une réponse trop grosse n'échoue plus le passage (GOU-2956) : la page est divisée par deux, WARN `Export page of ... above the Elasticsearch response buffer`. Des réductions à chaque page se corrigent par `export-page-size`, jamais par le buffer du client |
| Produit ignoré | WARN `Product ... skipped from the export`, puis `Open data ... pass: ... products skipped` | le passage publie sans ce produit (`opendata_export_products_skipped_total`) ; ouvrir une issue sur la donnée du produit (champ de plusieurs Mo) |
| Notes d'une autre version (catégorie en version 3 de la méthode ImpactScore, GOU-5828) | `Dataset impact-... refused: ... ImpactScores published, ... rated products with offers store a score of another version ...` ; si le batch note aussi les produits sans offre, leurs deux comptes suivent (`; without offers, ... weighed apart`), et la cause peut n'être que là | attendre le batch de scores de la catégorie, puis le passage du samedi, ou relancer un passage complet (~17 h, `POST /opendata/generate`) ; la health reste DOWN d'ici là ; rien à accepter par `accepted-rows` |
| Notes sans détail, sous le seuil | WARN `impact-...: ... ImpactScores published, ... rated products with offers have none in the file`, suivi des mêmes comptes sans offre | le passage publie ; ces lignes sont sans note et comptées dans le manifest du jeu (`impactScore.unexplainedScores`). Après un batch, le nombre doit être nul : sinon, ouvrir une carte (un attribut d'une règle "sans objet" a changé hors batch, ou l'export ne lit plus tout ce que lit `ImpactScoreBreakdown.ofStored`) |

Un échec laisse en place les zips et les manifests publiés ; `opendata/tmp/` est supprimé. Un dossier `tmp/` laissé
par un arrêt brutal de `api` est supprimé au passage suivant.

## Publication sur R2

Ordre et garanties : [architecture](../architecture/opendata.md#publication-sur-r2-gou-2289). Désactivée par défaut
et en bêta ; activée en prod par `application-prod.yml` (`open-data-config.publication.enabled: true`, GOU-2300). Prérequis : `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` dans l'environnement `prod`, rendus par
un déploiement ou par `serviceSecrets.yml` (`service=api`) ; la publication lit les identifiants au moment de l'envoi.

Durée : environ 55 min pour 6,4 Go à 2 Mo/s (`upload-bandwidth`), plus la relecture sans limite de débit. Le passage
garde le verrou de génération pendant la publication : `POST /opendata/generate` répond 409 jusqu'à la fin.

| Cause | Message | Action |
|---|---|---|
| Identifiants | `no endpoint and no account id (R2_ACCOUNT_ID)`, `access key id or secret access key missing` | rendre les secrets `R2_*` pour `api`, redémarrer `api` hors fenêtre batch |
| Budget | `Budget guard: the bucket would hold ... bytes after the publication` | regarder les objets du bucket (tableau de bord Cloudflare) ; ne relever `max-bucket-size` qu'en restant sous 10 Go-mois |
| Budget à plus de 80 % (`WARN`, publication faite) | `the bucket will hold ... bytes after the publication, ... % of open-data-config.publication.max-bucket-size` | ouvrir une issue de réduction des jeux avant le refus (GOU-2616 : colonnes, compression) ; pas de filtrage de lignes sans décision |
| Envoi, relecture | `Upload or read back failed, public objects untouched` ou `read back has sha256 ...` | objets publics intacts ; vérifier le réseau et R2, attendre le passage suivant ou relancer la génération |
| Bascule | `Switch to the new version failed: manifest.json not written` | un zip peut déjà être le nouveau ; relancer la génération dès que possible |
| Nettoyage | `New version published, but the temporary objects ... were not all deleted` | version publiée ; le passage suivant supprime les objets `.staging/` restants |

### Bascule en échec (étape 4 ou 5)

Un zip peut être le nouveau alors que `manifest.json` décrit encore l'ancien : le sha256 annoncé ne correspond plus au
zip téléchargé. Réponse retenue pour le lot 1, sans déclencheur "publier seulement" :

1. Le health `openData` passe DOWN (`publication: FAILED`) et un log ERROR `Switch to the new version failed` est écrit.
2. Relancer un passage de génération à la main (`POST /opendata/generate`, 409 si un passage tourne) : il régénère,
   renvoie `.staging/`, rebascule et écrit `manifest.json` en dernier.
3. Vérifier ensuite : health UP avec `publication: SUCCEEDED`, plus rien sous `.staging/`, sha256 d'un zip téléchargé
   depuis `https://data.nudger.fr` égal à celui de `manifest.json`.

Le cache des zips et des manifests est de 5 min : l'écart visible côté public dure au plus ce délai après la reprise.

L'envoi manuel `opendataR2Upload.yml` ([opendata-r2-upload.md](opendata-r2-upload.md)) reste un secours : il publie les zips, les fichiers d'échelle des catégories en version 3 de l'ImpactScore (`impact-*-scale.json`) et les manifests impact (`impact-*-manifest.json`), mais pas `manifest.json`.

## Mesures en bêta (critère d'acceptation)

Pour le compte rendu d'un passage complet :

- durée : `finishedAt - startedAt` du `GET /opendata/generation`, ou `opendata_generation_duration_seconds` ;
- lignes : `rows` du statut et des manifests ;
- durée de chaque passe : dernière ligne `Open data main pass: ... done` et `Open data impact pass: ... done` de
  `nohup-api.log` ;
- taille maximale d'une réponse ES : `export-page-size` (passe principale) ou `impact-export-page-size` (passe impact)
  fois le poids du plus gros document projeté. Le mesurer sur un
  échantillon (`_source` limité à `EXPORT_SOURCE_FIELDS`, tri par taille d'`offerNames`) ;
- latence p95 de la recherche du site pendant le passage, comparée à une nuit sans passage (métriques de front-api).
