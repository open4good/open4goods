# Envoi des fichiers open data vers R2

Les zips open data (`gtin.zip`, `isbn.zip`) sont servis depuis un bucket Cloudflare R2 (`nudger-opendata`, domaine
`data.nudger.fr`) pour permettre la reprise de téléchargement sans passer par `ui` (GOU-2237, lot 0a GOU-2245).

La racine `https://data.nudger.fr/` (404 d'un bucket public) répond 301 vers `https://nudger.fr/opendata` : règle Single
Redirect de la zone `nudger.fr`, `http.host eq "data.nudger.fr" and http.request.uri.path eq "/"`, sans chaîne de
requête ; les autres chemins ne sont pas touchés (GOU-3654).

## Interrupteurs (vides par défaut)

| Propriété | Module | Effet quand renseignée |
|---|---|---|
| `open-data-config.public-base-url` (`OPEN_DATA_PUBLIC_BASE_URL`) | front-api | `downloadUrl` = `{base}/{nom}`, ex. `https://data.nudger.fr/gtin-open-data.zip` ; lignes, date, taille et sha256 lus dans `{base}/manifest.json` |
| `open-data-config.redirect-base-url` (`OPEN_DATA_REDIRECT_BASE_URL`) | ui | `GET`/`HEAD` sur `/opendata/{gtin,isbn}-open-data.zip` répondent 301 vers `{base}/{nom}` |

Activation en prod (lot 0c, GOU-2247) : variables d'environnement GitHub `OPEN_DATA_PUBLIC_BASE_URL` et
`OPEN_DATA_REDIRECT_BASE_URL` = `https://data.nudger.fr`, rendues par `serviceSecrets.yml` (voir
`prod-service-secrets.md`) ; beta vide.

Depuis GOU-2290, `ui` ne sert plus aucun fichier (le flux bridé est retiré) : il n'y a plus de retour au comportement
d'avant. Vides, ces propriétés donnent :
- front-api : `downloadUrl` à `null` (bouton de téléchargement désactivé), aucun manifest lu, lignes, date, taille et
  sha256 à `null`, health `openDataManifest` `UNKNOWN` ;
- ui : 404 sur `/opendata/{gtin,isbn}-open-data.zip`.

Retirer en prod le fichier rendu de l'une de ces propriétés coupe donc le téléchargement depuis nudger.fr ; les
miroirs (data.gouv.fr, Zenodo, Kaggle) restent.

## Workflow `📤 Open data → R2` (`opendataR2Upload.yml`)

Lancement manuel, environnement `prod`. Entrées : `dataset` (`gtin`, `isbn`, `all`), `mode`, `upload_limit`.

Prérequis dans l'environnement GitHub `prod` :
- variable `R2_ACCOUNT_ID` ; secrets `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` (jeton R2 limité au bucket) ;
- `rclone` en binaire local sur l'hôte de prod : `~/bin/rclone` (sans installation système).

1. **`mode: test`** : liste chaque zip, affiche taille et sha256 locaux et l'objet distant actuel. Rien n'est écrit.
   Le job échoue si le bucket ne peut pas être lu (identifiants, endpoint, réseau) : un objet absent n'est pas une
   erreur.
2. **`mode: apply`** : envoie `/opt/open4goods/opendata/{gtin,isbn}.zip` d'abord vers la clé temporaire
   `s3://nudger-opendata/.staging/{gtin,isbn}-open-data.zip`, avec `Content-Type: application/zip`,
   `Content-Disposition: attachment`, `Cache-Control: public, max-age=300` et la métadonnée `sha256`
   (`--header-upload "X-Amz-Meta-Sha256: {sha256}"` ; les métadonnées système du fichier de prod, uid, gid, mode et dates,
   ne sont jamais copiées). Le processus tourne en `nice -n 19` / `ionice -c3`, débit montant limité par `upload_limit`
   (défaut 2 Mio/s).
3. **Vérification puis renommage** : l'objet temporaire est relu en entier (sans limite de débit) et son sha256
   comparé au sha256 local. Écart : l'objet temporaire est supprimé, le job échoue, **l'objet public n'a pas été
   touché**. Sinon `rclone moveto` (copie serveur R2) vers la clé publique, avec les mêmes en-têtes reposés ; un dernier
   `lsjson --metadata` contrôle `sha256` et le type MIME sur l'objet public.
4. **Délai** : chaque envoi et chaque relecture sont sous `timeout`, avec un budget global de 165 min
   (`TOTAL_TIMEOUT_S`, 9900 s) sous les 180 min du job : un job annulé ne laisse pas d'envoi orphelin sur la prod. Un
   délai dépassé échoue sans toucher l'objet public ; l'objet temporaire est supprimé.

Test du script distant (faux `rclone`, sans réseau) : `bash scripts/deploy/tests/opendata-r2-upload.test.sh`.

Durée : environ 51 min pour 6 Gio à 2 Mio/s, plus le calcul des sommes et la relecture. Le job s'arrête à 180 min :
avec `dataset: all`, ne descends pas sous `2M`.

Les identifiants passent en variables d'environnement (configuration rclone `RCLONE_CONFIG_R2_*`), envoyés par l'entrée
standard SSH (`bash -s`, script `scripts/deploy/opendata-r2-upload.sh`) : ils n'apparaissent dans aucune ligne de
commande (ni runner ni hôte), ne sont pas écrits sur disque et sont masqués dans les logs par GitHub.

Depuis GOU-2289, `api` publie lui-même zips et manifests après chaque passage quand
`open-data-config.publication.enabled` est vrai ([opendata-generation.md](opendata-generation.md#publication-sur-r2)).
Ce workflow reste un secours manuel pour les seuls zips.

## Coût

R2 : 10 Go-mois de stockage et 1 M d'opérations de classe A / 10 M de classe B gratuits par mois, sortie réseau
gratuite. Les deux zips tiennent largement sous 10 Go : coût 0 €. Surveiller la taille cumulée dans le tableau de bord
Cloudflare si les fichiers grossissent.

## Jeux impact (GOU-2250)

Le choix `impact` du workflow envoie tous les `impact-*.zip` (7 verticales et `impact-all.zip`) et les
`impact-*-manifest.json` du dossier source, sous le même nom. `all` envoie GTIN, ISBN et impact. Le fichier d'échelle
d'une catégorie en version 3 de l'ImpactScore (`impact-*-scale.json`, GOU-5828) part avec eux, après les zips et avant
les manifests ; une catégorie en version 1 ou 2 n'en a pas.
