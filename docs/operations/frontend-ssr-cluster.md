# Frontend SSR : workers Nitro (`node-cluster`)

Depuis GOU-3590, le bundle `.output/server/index.mjs` est construit avec le preset Nitro `node-cluster`. Un
processus primaire forke `NITRO_CLUSTER_WORKERS` workers, qui écoutent tous le même port : le noyau répartit
les connexions entre eux. Avant, un seul processus Node rendait toutes les pages non cachées ; une fiche coûte
environ 0,3 s de CPU de rendu et les rendus simultanés faisaient la queue sur sa boucle d'événements (8 fiches
froides en parallèle : 0,96 à 3,09 s, document `diagnostic` de GOU-3590).

## `NITRO_CLUSTER_WORKERS` est obligatoire

Sans cette variable, Nitro lance **un worker par CPU vu par le processus** (`os.cpus()`), soit les 12 CPU de
l'hôte dans un conteneur Docker sans limite de CPU. Chaque worker garde son tas (512 Mo) et ses caches : la RSS
mesurée est d'environ 1,2 Go par processus, donc 12 workers dépassent la limite mémoire du conteneur (OOM).

| Environnement | Valeur | Où |
| --- | --- | --- |
| Bêta et prod | `3` | `open4goods-config`, `docker-compose/<env>/docker-compose.frontend.yml` (GOU-3613), avec une limite mémoire prod portée de 3 à 5 Go |
| CI (`check-ssr-render.sh`, `check-standalone-output.sh`, `playwright.ci.config.ts`) | `2` | dans le script ou la config |
| Local (`node .output/server/index.mjs`) | à poser soi-même, par exemple `NITRO_CLUSTER_WORKERS=2` | ligne de commande |

La variable doit être posée **avant** le déploiement d'un bundle `node-cluster`. Pour vérifier un conteneur
actif : `docker exec <conteneur> printenv NITRO_CLUSTER_WORKERS`, puis compter les processus `node` du
conteneur (primaire + N workers). `NODE_OPTIONS` (plafond de tas) est hérité par chaque worker.

`pnpm dev` n'est pas concerné : le serveur de dev reste un seul processus.

## État par processus (audit GOU-3590)

Chaque worker est un processus Node séparé : rien n'est partagé en mémoire entre eux. Le primaire ne charge
pas l'application Nitro (ni plugins, ni routes).

| État | Effet à N workers | Décision |
| --- | --- | --- |
| Base SQLite de Nuxt Content | Par défaut un fichier partagé (`./contents.sqlite`), importé à froid par chaque worker en même temps au premier accès au contenu (blog, guides) après un déploiement : `DROP TABLE` et insertions croisées, contenu partiel pendant l'import. | **Corrigé** : `content.database` en `:memory:` dans `nuxt.config.ts`. Chaque worker importe le dump dans sa propre base en mémoire au premier accès à une collection. |
| Stockage `cache` (LRU, `max: 1000`, 128 Mo) des `cachedEventHandler` (catégories, navigation, configs d'assistant, événements commerciaux, statistiques) ; cache du module sitemap (base `sitemap`, 600 s) | Un cache par worker : jusqu'à 3 × 128 Mo, et chaque worker fait son propre premier appel au backend. | Accepté : quelques appels backend de plus par TTL, compris dans la limite de 5 Go. Ces routes ne sont réellement stockées que depuis GOU-5160 (option `varies`). |
| Caches `Map` de module (`/api/opendata/explore`, index de `/api/docs/search`, notes de version, racine Metriks) | Recalculés par chaque worker. | Accepté. |
| Plugin `releases` (lecture des notes de version au démarrage) | Exécuté une fois par worker. | Accepté : lecture de fichiers, sans écriture. |
| Anti-doublon des logs d'erreur backend (`log-backend-error.ts`, 60 s) | Une même erreur peut être journalisée une fois par worker et par minute. | Accepté. |
| Timers ou tâches périodiques dans `server/` | Aucun. | Rien à faire. |
| Écritures de fichiers dans `server/` | Aucune. Metriks (`METRIKS_DATA_DIR`) et les sitemaps locaux sont lus, jamais écrits. | Rien à faire. |
| Compteurs, quotas ou limites de débit en mémoire | Aucun dans `server/` (le quota IP est lu du backend et gardé dans le `localStorage` du navigateur, `frontend/docs/ip-quota.md`). | Rien à faire. |

Une nouvelle donnée partagée entre requêtes (compteur, limite, cache qui doit être unique) ne peut pas vivre en
mémoire d'un worker : elle va dans le backend ou dans un stockage commun.

## Arrêt

Le primaire ne transmet pas `SIGTERM` à ses workers (Nitro 2.13) : ils continuent de servir jusqu'à
`NITRO_SHUTDOWN_TIMEOUT` (30 s par défaut), puis le primaire sort et les workers avec lui. Sous Docker, le
`SIGKILL` de fin de délai d'arrêt (`stop_grace_period`, 10 s par défaut) arrive avant : l'arrêt d'un
conteneur prend ce délai, et une requête encore en cours à ce moment est coupée. Un conteneur qui ne reçoit
plus de trafic (upstream bleu/vert basculé) n'est pas concerné. Les scripts de CI tuent le primaire puis ses
workers (`pkill -P`).

Un worker qui plante est relancé par le primaire.
