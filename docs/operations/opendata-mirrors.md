# Miroirs open data (lot 4, GOU-2241)

Le passage hebdomadaire de `api` publie les zips et `manifest.json` sur `data.nudger.fr` (voir
[opendata-generation.md](opendata-generation.md) et [architecture/opendata.md](../architecture/opendata.md)). Le
workflow `🪞 Open data → miroirs` (`.github/workflows/opendataMirrors.yml`) aligne ensuite les miroirs publics sur ce
manifest. Il ne tourne pas dans `api` et n'ajoute donc aucune charge au passage hebdomadaire.

## Fonctionnement

- Le script `scripts/opendata/mirrors.py` lit le manifest public, compare chaque miroir et n'écrit que ce qui diffère.
  Un manifest inchangé n'écrit rien : le workflow peut donc tourner chaque jour (06:17 UTC).
- Sans `--apply`, il affiche seulement le plan, sans aucun identifiant.
- Garde-fou Decitre : un manifest qui annonce une colonne `classification_decitre_*` arrête le script avant toute
  écriture (décision du 15/11/2026, export nettoyé depuis le commit `3596c0632`).
- Un miroir n'écrit rien tant que sa variable de dépôt ne vaut pas `enabled`. Le planning l'ignore, et `mode: apply`
  échoue.
- Le secret d'un miroir n'atteint que l'étape qui écrit, et seulement en mode `apply` ou planifié. Le script masque la
  valeur des variables `DATAGOUV_API_KEY`, `ZENODO_TOKEN`, `HF_TOKEN` et des deux secrets d'alerte dans ses messages
  d'erreur.
- `mirror: all` lance les trois miroirs et le contrôle de fraîcheur, chacun dans son job, avec ses propres
  garde-fous.

## Contrôle de fraîcheur du manifest (GOU-4789)

Le job `freshness` tourne à chaque passage planifié, sans variable d'activation, et au dispatch (`mirror: freshness`
ou `all`). Il n'écrit sur aucun miroir et ne les bloque pas. `mirrors.py check` lit `manifest.json` et échoue (un
`::error::` par problème, résumé du job) si :

- le `generatedAt` du manifest ou d'un jeu a plus de 8 jours (`--max-age-days`, même seuil que
  `front.opendata.max-age`), ou manque ;
- un fichier encore listé sur data.gouv.fr a disparu du manifest (il est nommé) ; un jeu ajouté n'est qu'une ligne
  d'info ;
- le manifest est illisible.

La référence est la liste des ressources du jeu data.gouv.fr servies par `data.nudger.fr` (GOU-5226), lue sur l'API
publique. Le miroir data.gouv.fr y ajoute les nouveaux jeux et n'en retire jamais : un jeu perdu y reste, et le contrôle
échoue chaque jour tant qu'il manque. `nudger-manifest.json` de Hugging Face ne convient pas : le miroir le réécrit dès
qu'un jeu manque, et il ne liste pas `impact-all`.

- **Retrait voulu d'un jeu** : supprimer sa ressource à la main sur data.gouv.fr, le contrôle repasse au vert.
- **Référence illisible** (API en panne, aucune ressource `data.nudger.fr`) : un `::warning::` et une ligne ⚠️ dans le
  résumé du job disent que la liste n'a pas été comparée. Le job n'échoue pas pour cela et n'alerte pas Ops ; le
  passage du lendemain refait la comparaison.
- Si le miroir data.gouv.fr est coupé, les jeux ajoutés ensuite ne sont pas surveillés.

En échec planifié, `apply` ou `alert-test`, l'étape `🚨 Alert Ops` envoie `{"message": "<problèmes>", "runUrl": "<run>"}` au webhook
d'une routine Paperclip assignée à Ops, signé comme l'attend son déclencheur en mode HMAC : en-têtes
`X-Paperclip-Timestamp` (secondes Unix) et `X-Paperclip-Signature: sha256=<HMAC-SHA256 de "<timestamp>.<corps>">`.
Sans les secrets `OPENDATA_ALERT_WEBHOOK_URL` et `OPENDATA_ALERT_WEBHOOK_SECRET`, l'étape écrit un `::warning::` et
n'envoie rien. Elle seule reçoit ces secrets.

Essai sans alerte (`mode: test`) :

- manifest périmé : `mirror: freshness`, `mode: test`, `test_now: 2030-01-01T00:00:00Z`, ou `test_manifest_url` vers
  un manifest daté de plus de 8 jours → job rouge ;
- jeu disparu : `test_manifest_url` vers une copie du manifest sans ce jeu → job rouge ;
- manifest réel : `mirror: freshness`, `mode: test`, sans autre entrée → job vert.

Essai avec alerte (`mode: alert-test`, depuis `main` seulement : l'environnement `opendata-mirrors` refuse les
branches) : `mirror: freshness`, `mode: alert-test`. Le contrôle échoue exprès et l'alerte part vraiment chez Ops, avec
un message préfixé `[ESSAI] ` → job rouge et une issue chez Ops, à fermer après l'essai.

- `test_now` et `test_manifest_url` sont acceptés comme en `test`. Sans aucune des deux, `test_now` vaut
  `2030-01-01T00:00:00Z`. Avec une valeur qui laisse le contrôle au vert, rien n'est envoyé.
- Les autres miroirs traitent ce mode comme `test` : plan seul, sans jeton ni écriture.

En local : `python3 scripts/opendata/mirrors.py --manifest-url file:///chemin/manifest.json check --now
2026-12-30T00:00:00Z`.

## data.gouv.fr

Jeu `base-de-codes-barres-noms-et-categories-produits` (id `61a770901d3bb2a227b5a6d3`, organisation open4good).

- Chaque jeu du manifest devient une ressource distante (`filetype: remote`). Elle pointe vers son URL
  `data.nudger.fr`, avec sa taille (`filesize`) et son sha256 (`checksum`). Les ressources GTIN et ISBN de 2025 sont
  reprises (même nom de fichier), et les jeux impact du lot 2 sont créés.
- Une ressource qui n'est pas au manifest est laissée telle quelle, et le plan la signale. Une ressource en double d'un
  fichier du manifest garde son ancienne URL : le job la signale par un avertissement GitHub, à supprimer à la main.
- La mise à jour du jeu renvoie ses mots-clés et sa couverture temporelle tels que lus : udata efface ces deux champs
  quand un PUT les omet.
- La description du jeu est remplacée par un texte qui donne les liens vers `/opendata`, `/opendata/gtin`,
  `/opendata/isbn` et `/opendata/impact`. La fréquence reste `weekly`.
- data.europa.eu moissonne ce jeu : ses distributions et ses descriptions suivent au moissonnage suivant.

## Zenodo

Record "Products and books datasets" (version `14035436` du 04/11/2024, concept `14035435`, DOI de concept
`10.5281/zenodo.14035435`). Le DOI ne couvre que les jeux GTIN et ISBN.

**Miroir non activé.** L'accès aux fichiers du record `14035436` est restreint depuis le 24/12/2026 (GOU-4857), et les
pages `/opendata` ne citent plus Zenodo ni son DOI (GOU-5045).

- Environ une nouvelle version par mois, 13 par an au plus. Le script n'en crée pas si la dernière version publiée a
  moins de 28 jours
  (date de publication), ni si son champ `version` porte déjà le `generatedAt` du manifest. Le planning journalier ne
  fait donc qu'une lecture publique les autres jours.
- Fichiers : `gtin-open-data.zip` et `isbn-open-data.zip`, téléchargés depuis `data.nudger.fr`. Avant toute écriture
  sur Zenodo, le script contrôle leur taille et leur sha256 contre le manifest, et l'en-tête du CSV de chaque zip
  (aucune colonne `classification_decitre_*`). Un contrôle en échec arrête le job sans ouvrir de brouillon.
- Brouillon : Zenodo n'accepte qu'un brouillon de nouvelle version par concept. Le script le cherche d'abord avec le
  jeton (dépôts non publiés du concept). S'il en trouve un, il le reprend : un fichier déjà envoyé avec le même md5
  reste, un fichier différent est remplacé, un fichier en trop est supprimé. Sinon, il appelle `actions/newversion`.
  Si un brouillon n'est pas trouvé et que `newversion` répond `Please remove all files first`, supprimer ce brouillon
  dans l'interface Zenodo, puis relancer.
- Envoi : PUT streamé dans le `links.bucket` du brouillon, puis contrôle du md5 rendu par Zenodo avant la publication.
- Métadonnées : le PUT de l'API historique remplace toutes les métadonnées. Le script renvoie celles du brouillon
  (copiées de la version précédente : titre, créateurs, mots-clés, langue, champs `code:*`), avec la licence
  `odbl-1.0`, la `version` (le `generatedAt` du manifest), la date de publication du jour (UTC) et la description.
  Les dates viennent de la lecture publique complète (`application/vnd.inveniordm.v1+json`), car l'API historique perd
  les dates simples. Cette API ne porte pas le rôle des créateurs : après ce PUT, le script relit le brouillon par l'API RDM
  (`GET /api/records/{id}/draft`), y recopie les `role` des créateurs de la dernière version publiée (rapprochés par
  nom, rôle "Data manager" conservé) et fait un `PUT` du brouillon avant la publication.
- Description (en anglais, comme le record) : elle garde les trois liens de 2024 (`https://nudger.fr/`,
  `https://nudger.fr/opendata/gtin`, `https://nudger.fr/opendata/isbn`), sans `nofollow`, et ajoute
  `https://nudger.fr/opendata/impact` et le manifest de `data.nudger.fr`.
- `ZENODO_API` (par défaut `https://zenodo.org/api`) et `ZENODO_RECORD` permettent un essai sur
  `https://sandbox.zenodo.org/api`, avec un jeton et un record du bac à sable.
- La suppression d'anciennes versions est hors du script (voir plus bas). Chaque version ajoute environ 6,7 Go chez
  Zenodo.

### Activation de Zenodo

1. Créer un jeton personnel Zenodo avec les portées `deposit:write` et `deposit:actions`, sur le compte propriétaire
   du record. Le déposer comme secret `ZENODO_TOKEN` de l'environnement `opendata-mirrors` (voir la section Activation).
2. Lancer le workflow avec `mirror: zenodo` et `mode: test`. Le plan doit annoncer une nouvelle version du record
   `14035436`.
3. Poser la variable de dépôt `OPENDATA_MIRROR_ZENODO` = `enabled`, puis lancer `mode: apply`.
4. Contrôler la nouvelle version sur Zenodo : licence ODbL, deux fichiers, description et liens, puis relancer
   `mode: test` : le plan doit annoncer que la dernière version porte déjà le manifest.
5. Remettre ensuite Zenodo sur les pages `/opendata` (retiré par GOU-5045) : `OpendataMirrors.vue`, `OPENDATA_SAME_AS`
   et les libellés `opendata.mirrors.items`, sous ODbL.

## Hugging Face

Dépôt de dataset public nommé par la variable `HF_DATASET_REPO` (`open4good/open-data` en service, sans valeur par
défaut). Le script le crée s'il n'existe pas.

- Contenu : tous les jeux du manifest sauf `impact-all`, qui regroupe les CSV par catégorie déjà publiés un par un.
  La constante `HF_DATASETS` du script restreint la liste. Chaque jeu devient des fichiers Parquet (zstd, environ
  256 Mo chacun) sous `data/<jeu>/`, et une `config` de la fiche, pour que la visionneuse fonctionne. La config
  `gtin` est celle par défaut.
- Conversion : le zip est téléchargé et contrôlé comme pour Zenodo (taille, sha256, en-tête sans colonne Decitre), puis
  son CSV passe par un tube nommé vers DuckDB. Le CSV décompressé n'est jamais écrit sur le disque. DuckDB lit le
  format de `DatasetWriter` (RFC 4180, virgule, guillemet double, ligne d'en-tête) sans deviner les types : toutes les
  colonnes restent du texte, comme dans le CSV (un GTIN garde son zéro de tête, `nb_page` contient du texte libre),
  sauf `offers_count` (int64) et `min_price` (double). Le nombre de lignes converties doit égaler celui du manifest.
- Fiche `README.md` : en-tête YAML (licence `odbl`, une `config` par jeu), liens vers `/opendata`, `/opendata/gtin`,
  `/opendata/isbn` et `/opendata/impact`, puis une table des colonnes par jeu (type, description, taux de
  remplissage du manifest).
- Envoi : un seul commit (`create_commit` avec `CommitOperationAdd` et `CommitOperationDelete`, pas
  `upload_folder` qui peut découper en plusieurs commits) avec les Parquet, la fiche et `nudger-manifest.json`. Les
  anciens Parquet (`data/`), s'il y en a, sont supprimés dans ce même commit (supprimer un dossier absent fait refuser
  tout le commit), puis `super_squash_history` ramène l'historique à un commit : le stockage ne garde que la
  dernière version.
- Squash relancé : si le marqueur correspond mais que l'historique compte plus d'un commit (squash précédent en
  échec), le plan ne prévoit que `super_squash_history`, sans conversion ni commit.
- Idempotence : `nudger-manifest.json` porte le sha256 de chaque jeu publié. Le plan le relit sur la route publique et
  n'écrit rien s'il correspond au manifest. Changer la conversion ou la fiche impose d'incrémenter `HF_LAYOUT`.
- Le job lance d'abord le plan, sans dépendance ni jeton. Les étapes lourdes (disque, installation, conversion) ne
  tournent qu'en mode `apply` quand le plan annonce une écriture (`needed=true`).
- `duckdb` et `huggingface_hub` sont épinglés dans `scripts/opendata/requirements-huggingface.txt`, installés dans un
  venv par le job. Les tests n'en dépendent pas.

### Activation de Hugging Face

1. Créer l'organisation Hugging Face qui portera le dépôt, puis un jeton avec le droit d'écriture sur ses dépôts.
   Le déposer comme secret `HF_TOKEN` de l'environnement `opendata-mirrors` (voir la section Activation).
2. Poser la variable de dépôt `HF_DATASET_REPO` (`open4good/open-data` ; le nom `nudger` est pris par un compte tiers).
3. Lancer le workflow avec `mirror: huggingface` et `mode: test`. Relire le plan.
4. Poser la variable de dépôt `OPENDATA_MIRROR_HUGGINGFACE` = `enabled`, puis lancer `mode: apply`.
5. Contrôler sur Hugging Face la visionneuse de chaque config, la fiche et l'historique (un seul commit), puis
   relancer `mode: test` : le plan doit afficher `nothing to write`.

## Estimations (GTIN de 118 M lignes, manifest du 25/11/2026)

Mesures locales : le zip ISBN entier (370,6 Mo, 10,3 M lignes, 1,08 Go de CSV) donne 330 Mo de Parquet en 13 s,
avec moins de 0,8 Go de mémoire. Les 315 premiers Mo du zip GTIN donnent 788 Mo de CSV et 269 Mo de Parquet. Par
extrapolation, le zip GTIN de 6,3 Go donne environ 16 Go de CSV et 5,4 Go de Parquet. La lecture par le tube est
limitée à un coeur, soit environ 80 Mo de CSV par seconde sur le poste de mesure.

| | Zenodo | Hugging Face |
| --- | --- | --- |
| Disque | 6,7 Go (les deux zips à la fois) dans `runner.temp` | environ 12 Go au pic : zip GTIN, ses Parquet et les fichiers de débordement de DuckDB. Le job prend `/mnt`, ou libère environ 20 Go sur `/` si `/mnt` a moins de 20 Go libres. Le script vérifie l'espace libre avant chaque téléchargement (deux fois la taille du zip, plus 1 Go). |
| Mémoire | quelques Mo (envoi en flux) | DuckDB plafonné à 4 Go (`memory_limit`), moins de 1 Go mesuré sur ISBN. Le runner en a 16. |
| Durée | 10 à 50 minutes, selon le débit d'envoi vers Zenodo (timeout 120 minutes) | 15 à 40 minutes : téléchargement, conversion GTIN estimée à 7 à 10 minutes sur un runner, envoi d'environ 5,8 Go (timeout 180 minutes) |
| Stockage chez le miroir | environ 6,7 Go de plus par version mensuelle | environ 5,8 Go, sans historique |

## Secrets et variables

Secrets de l'environnement GitHub `opendata-mirrors` :

| Secret | Miroir | Contenu |
| --- | --- | --- |
| `DATAGOUV_API_KEY` | data.gouv.fr | clé API d'un compte membre de l'organisation open4good |
| `ZENODO_TOKEN` | Zenodo | jeton personnel du compte propriétaire du record, portées `deposit:write` et `deposit:actions` |
| `HF_TOKEN` | Hugging Face | jeton avec le droit d'écriture sur les dépôts de l'organisation |
| `OPENDATA_ALERT_WEBHOOK_URL` | contrôle de fraîcheur | URL du déclencheur webhook de la routine Ops |
| `OPENDATA_ALERT_WEBHOOK_SECRET` | contrôle de fraîcheur | secret de signature HMAC de ce déclencheur |

Variables de dépôt :

| Variable | Rôle |
| --- | --- |
| `OPENDATA_MIRROR_DATAGOUV`, `OPENDATA_MIRROR_ZENODO`, `OPENDATA_MIRROR_HUGGINGFACE` | `enabled` autorise l'écriture du miroir (planning et `mode: apply`) |
| `HF_DATASET_REPO` | dépôt Hugging Face, `open4good/open-data` en service. Obligatoire pour le job `huggingface`, même en test. |
| `ZENODO_API`, `ZENODO_RECORD` | facultatives, pour un essai sur `https://sandbox.zenodo.org/api` |

## Activation

1. Créer l'environnement GitHub `opendata-mirrors` sur `open4good/open4goods`, limité à la branche `main`.
2. Y déposer le secret `DATAGOUV_API_KEY` : la clé API d'un compte membre de l'organisation open4good sur
   data.gouv.fr. Elle ne va dans aucun dépôt.
3. Lancer le workflow avec `mirror: datagouv` et `mode: test`. Relire le plan dans le journal.
4. Poser la variable de dépôt `OPENDATA_MIRROR_DATAGOUV` = `enabled`.
5. Lancer le workflow avec `mode: apply`, puis relancer `mode: test` : le plan doit afficher `nothing to write`.
6. Attendre le passage du robot de data.gouv.fr (hydra), qui relit chaque URL. La date affichée d'une ressource
   distante vient de son analyse (`extras.analysis:last-modified-at`, lue dans le `Last-Modified` de R2), et l'alerte
   de fichier inaccessible vient de `extras.check:*`. Les deux ne changent qu'après ce passage. Contrôler ensuite la
   date des ressources, l'absence d'alerte de fréquence et de fichier inaccessible, les mots-clés et la couverture
   temporelle du jeu (renvoyés tels quels par le script), et l'en-tête du fichier ISBN, sans colonne
   `classification_decitre_*`.

Pour couper le miroir, retirer la variable : le planning l'ignore dès le jour suivant.

## Hors du workflow

- Kaggle se met à jour seul depuis l'URL `data.nudger.fr` (lot 0, GOU-2238).
- Figshare se met à jour à la main.
- La suppression d'anciennes versions Zenodo passe par le support Zenodo, après une approbation board.
