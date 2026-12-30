# Instantané des sources de référence et du registre des flux (`GET /reference-datasets`, `GET /feeds/line-registry`)

GOU-3356, GOU-5715. `GET /reference-datasets` de l'api (clé `admin-key`) renvoie, pour chaque source de référence, ses réglages
(`enabled`, `cron`, `projection`, `project`), son état (`IDLE`, `QUEUED`, `RUNNING`) et ses 5 derniers rapports de
passage, gardés en mémoire jusqu'au redémarrage de l'api (voir `api/AGENTS.md`, "Projection des sources de
référence"). Le workflow `📸 Reference datasets snapshot` (`.github/workflows/referenceDatasetsSnapshot.yml`) lit
cette réponse sans que personne ne détienne la clé et la garde en artefact.

Avec l'entrée `route=feeds/line-registry` (GOU-5715), il lit de la même façon `GET /feeds/line-registry` : les
5 derniers runs de chaque groupe du registre des lignes de flux ([ADR 0030](../adr/0030-feed-line-registry.md), § 8),
le plus récent d'abord, gardés au redémarrage (`reports.json`, dans un dossier que la lecture serveur des agents ne
lit pas). L'api les journalise en `INFO`, mais la bêta et la prod mettent `org.open4goods` à `warn` (GOU-1815) : ils
ne sont pas dans `nohup-api.log`, ce workflow est la seule lecture sans clé.

## Ce que fait le workflow

- Déclenchement manuel seulement (`workflow_dispatch`), entrée `env` : `beta` ou `prod` (prod ajoutée par GOU-3907
  après l'activation des sources en prod, GOU-3710).
- Entrée `route`, liste fermée : `reference-datasets` (défaut, comportement d'avant GOU-5715) ou
  `feeds/line-registry`. Aucun chemin libre : le script refuse toute autre valeur et l'URL ne reprend jamais
  l'entrée.
- Environnement GitHub `beta` ou `prod`, secret `O4G_INTERNAL_API_KEY` (= `admin-key` de l'api, voir
  [prod-service-secrets.md](prod-service-secrets.md)), envoyé brut dans l'en-tête `Authorization`, comme dans
  [opendata-generation.md](opendata-generation.md).
- Appel sur l'hôte de l'environnement, par SSH (secrets `REMOTE_BETA_HOST` et `REMOTE_BETA_USER` en bêta,
  `REMOTE_HOST` et `REMOTE_USER` en prod, `SSH_PRIVATE_KEY` ; les mêmes que les déploiements), de
  `http://127.0.0.1:8081/<route>` : la boucle locale évite Caddy. Le vhost public `beta.api.nudger.fr` est
  derrière le `basic_auth` de Caddy, qui lit l'en-tête `Authorization` et répond
  `401` avant l'api (GOU-3358). La clé en paramètre d'URL est écartée : elle finirait dans les logs d'accès de Caddy.
- Lecture seule : un seul `GET`, aucun `POST`, aucun redémarrage, pas de groupe de concurrence de déploiement.
- La clé passe par l'entrée standard de `ssh` jusqu'au `curl` distant (`-H @-`), jamais en argument, en URL ni en
  log, et GitHub masque le secret.
- Échec explicite si le secret manque ou si la réponse n'est pas HTTP 200, puis selon la route :
  - `reference-datasets` : réponse qui n'est pas un tableau JSON, ou tableau vide ("answered no source") ;
  - `feeds/line-registry` : réponse qui n'est pas un objet JSON "groupe → liste de rapports" (forme de
    `FeedController`, `Map<String, List<LineRegistryPassReport>>`), ou aucun rapport dans aucun groupe
    ("answered no report" : `feed.indexation.line-registry` à `off`, ou aucun groupe n'a encore fusionné de run).
- Artefact `<route>-<env>-<horodatage UTC>` (`reference-datasets-...` ou `feeds-line-registry-...`, rétention
  30 jours) contenant `<route>-<horodatage UTC>.json`, la réponse complète.
- Résumé du run :
  - `reference-datasets` : par source, `enabled`, l'état, le nombre de rapports et le dernier (`dryRun`,
    `finishedAt`, `error`) ;
  - `feeds/line-registry` : par groupe, son dernier run : `kind`, `committedAt` (UTC), `lines`, `identical`,
    `changed`, `linesInCategory`, `identicalInCategory`, `multiLineLines`, puis une ligne de total sur ces derniers
    runs. Le JSON omet les compteurs nuls (`default-property-inclusion: non-empty`) : un compteur "en catégorie"
    absent s'affiche `unknown` et le total dit combien de groupes il ne compte pas.

## Lancer et récupérer

```bash
gh workflow run referenceDatasetsSnapshot.yml -R open4good/open4goods -f env=beta   # ou env=prod
gh workflow run referenceDatasetsSnapshot.yml -R open4good/open4goods -f env=beta -f route=feeds/line-registry
gh run list -R open4good/open4goods --workflow referenceDatasetsSnapshot.yml -L 1
gh run watch <run-id> -R open4good/open4goods --exit-status
gh run download <run-id> -R open4good/open4goods -D reference-datasets
```

`gh run download` écrit le JSON dans `reference-datasets/<route>-<env>-<horodatage>/`.

### Lire les rapports du registre des flux

Dans le JSON de `feeds/line-registry`, chaque clé est un groupe (configuration de source, par exemple
`darty.com.yml`) et sa valeur la liste de ses derniers runs, le plus récent en premier (`[0]`). Les champs sont ceux
de `LineRegistryPassReport` (javadoc de la classe, et description de la route dans l'OpenAPI de l'api) ; les dates
(`runId`, `committedAt`) sont en millisecondes epoch. Par exemple, la part volatile estimée du dernier run de chaque
groupe :

```bash
jq -r 'to_entries[] | select(.value | length > 0)
  | "\(.key)\t\(.value[0].kind)\t\(.value[0].volatileShareInCategory // "unknown")"' feeds-line-registry-*.json
```

## Quand le lancer

Pour `feeds/line-registry`, après la passe de flux à mesurer : les rapports sont gardés au redémarrage, rien ne
presse. Pour `reference-datasets`, les rapports sont perdus au redémarrage de l'api : lancer le workflow après le
passage planifié des sources (crons 04:30 et 04:45) et avant le déploiement suivant de l'environnement. En prod, c'est le train de release de 10:00
quand `main` a avancé : lancer `env=prod` entre 05:00 et 10:00. Un merge sur `main` qui touche le backend ou `docs/**` redéploie l'api
bêta (voir [ci-workflows-status.md](ci-workflows-status.md)) ; pendant un batch, ce redémarrage est différé à la fin
du batch.

## Contrôler les produits enrichis

Le rapport compte les produits mis en file, pas leur état dans l'index. Le connecteur Elasticsearch en lecture des
agents (`paperclip-es-readonly`, utilisateur `agents_readonly`) lit la bêta ou la prod selon l'argument `target`
de chaque appel (voir [elasticsearch-read-access.md](elasticsearch-read-access.md)). Avec `target: prod`,
`sourceAttributions.<source>` et `sources = <source>` n'y viennent que des passages prod (sources activées en prod
depuis le train du 2026-12-08, GOU-3710), jamais d'un passage bêta (GOU-3419). Le contrôle bêta passe par le
connecteur avec `target: beta` sur l'alias `products` dès que le service l'autorise (GOU-4824), ou par Ops avec
l'utilisateur `ops_readonly` de la bêta, par exemple :
`curl -s -K /etc/open4goods/ops-es-readonly.curlrc 'http://<es>:9200/products/_count?q=sources:fr-indice-durabilite'`.
Repère : la verticale `tv` compte environ 6 300 produits en bêta et 13 600 en prod (02/12/2026).
