# Instantané des sources de référence (`GET /reference-datasets`)

GOU-3356. `GET /reference-datasets` de l'api (clé `admin-key`) renvoie, pour chaque source de référence, ses réglages
(`enabled`, `cron`, `projection`, `project`), son état (`IDLE`, `QUEUED`, `RUNNING`) et ses 5 derniers rapports de
passage, gardés en mémoire jusqu'au redémarrage de l'api (voir `api/AGENTS.md`, "Projection des sources de
référence"). Le workflow `📸 Reference datasets snapshot` (`.github/workflows/referenceDatasetsSnapshot.yml`) lit
cette réponse sans que personne ne détienne la clé et la garde en artefact.

## Ce que fait le workflow

- Déclenchement manuel seulement (`workflow_dispatch`), entrée `env` : `beta` ou `prod` (prod ajoutée par GOU-3907
  après l'activation des sources en prod, GOU-3710).
- Environnement GitHub `beta` ou `prod`, secret `O4G_INTERNAL_API_KEY` (= `admin-key` de l'api, voir
  [prod-service-secrets.md](prod-service-secrets.md)), envoyé brut dans l'en-tête `Authorization`, comme dans
  [opendata-generation.md](opendata-generation.md).
- Appel sur l'hôte de l'environnement, par SSH (secrets `REMOTE_BETA_HOST` et `REMOTE_BETA_USER` en bêta,
  `REMOTE_HOST` et `REMOTE_USER` en prod, `SSH_PRIVATE_KEY` ; les mêmes que les déploiements), de
  `http://127.0.0.1:8081/reference-datasets` : la boucle locale évite Caddy. Le vhost public `beta.api.nudger.fr` est
  derrière le `basic_auth` de Caddy, qui lit l'en-tête `Authorization` et répond
  `401` avant l'api (GOU-3358). La clé en paramètre d'URL est écartée : elle finirait dans les logs d'accès de Caddy.
- Lecture seule : un seul `GET`, aucun `POST`, aucun redémarrage, pas de groupe de concurrence de déploiement.
- La clé passe par l'entrée standard de `ssh` jusqu'au `curl` distant (`-H @-`), jamais en argument, en URL ni en
  log, et GitHub masque le secret.
- Échec explicite si le secret manque, si la réponse n'est pas HTTP 200, si elle n'est pas un tableau JSON ou si elle
  est vide.
- Artefact `reference-datasets-<env>-<horodatage UTC>` (rétention 30 jours) contenant
  `reference-datasets-<horodatage UTC>.json`. Le résumé du run donne, par source, `enabled`, l'état, le nombre de
  rapports et le dernier (`dryRun`, `finishedAt`, `error`).

## Lancer et récupérer

```bash
gh workflow run referenceDatasetsSnapshot.yml -R open4good/open4goods -f env=beta   # ou env=prod
gh run list -R open4good/open4goods --workflow referenceDatasetsSnapshot.yml -L 1
gh run watch <run-id> -R open4good/open4goods --exit-status
gh run download <run-id> -R open4good/open4goods -D reference-datasets
```

`gh run download` écrit le JSON dans `reference-datasets/reference-datasets-<env>-<horodatage>/`.

## Quand le lancer

Les rapports sont perdus au redémarrage de l'api : lancer le workflow après le passage planifié des sources (crons
04:30 et 04:45) et avant le déploiement suivant de l'environnement. En prod, c'est le train de release de 10:00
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
