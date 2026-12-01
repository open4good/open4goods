# Instantané des sources de référence (`GET /reference-datasets`)

GOU-3356. `GET /reference-datasets` de l'api (clé `admin-key`) renvoie, pour chaque source de référence, ses réglages
(`enabled`, `cron`, `projection`, `project`), son état (`IDLE`, `QUEUED`, `RUNNING`) et ses 5 derniers rapports de
passage, gardés en mémoire jusqu'au redémarrage de l'api (voir `api/AGENTS.md`, "Projection des sources de
référence"). Le workflow `📸 Reference datasets snapshot` (`.github/workflows/referenceDatasetsSnapshot.yml`) lit
cette réponse sans que personne ne détienne la clé et la garde en artefact.

## Ce que fait le workflow

- Déclenchement manuel seulement (`workflow_dispatch`), entrée `env` limitée à `beta`.
- Environnement GitHub `beta`, secret `O4G_INTERNAL_API_KEY` (= `admin-key` de l'api, voir
  [prod-service-secrets.md](prod-service-secrets.md)), envoyé brut dans l'en-tête `Authorization`, comme dans
  [opendata-generation.md](opendata-generation.md).
- Appel HTTPS direct de `https://beta.api.nudger.fr/reference-datasets` : ni SSH, ni checkout.
- Lecture seule : un seul `GET`, aucun `POST`, aucun redémarrage, pas de groupe de concurrence de déploiement.
- La clé passe à `curl` par l'entrée standard (`-H @-`), jamais en argument ni en log, et GitHub masque le secret.
- Échec explicite si le secret manque, si la réponse n'est pas HTTP 200, si elle n'est pas un tableau JSON ou si elle
  est vide.
- Artefact `reference-datasets-<env>-<horodatage UTC>` (rétention 30 jours) contenant
  `reference-datasets-<horodatage UTC>.json`. Le résumé du run donne, par source, `enabled`, l'état, le nombre de
  rapports et le dernier (`dryRun`, `finishedAt`, `error`).

## Lancer et récupérer

```bash
gh workflow run referenceDatasetsSnapshot.yml -R open4good/open4goods -f env=beta
gh run list -R open4good/open4goods --workflow referenceDatasetsSnapshot.yml -L 1
gh run watch <run-id> -R open4good/open4goods --exit-status
gh run download <run-id> -R open4good/open4goods -D reference-datasets
```

`gh run download` écrit le JSON dans `reference-datasets/reference-datasets-<env>-<horodatage>/`.

## Quand le lancer

Les rapports sont perdus au redémarrage de l'api : lancer le workflow après le passage planifié des sources (après le
batch) et avant le déploiement bêta suivant. Un merge sur `main` qui touche le backend ou `docs/**` redéploie l'api
bêta (voir [ci-workflows-status.md](ci-workflows-status.md)) ; pendant un batch, ce redémarrage est différé à la fin
du batch.
