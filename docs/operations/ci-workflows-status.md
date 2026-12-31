# Workflows GitHub Actions de déploiement beta

Décision de Goulven sur GOU-945, mise en oeuvre par GOU-1036 : beta se
redéploie **automatiquement à chaque merge sur `main`**, composant par
composant. Cela remplace le déploiement par dispatch uniquement de GOU-387.
Un gel de recette (`BETA_DEPLOY_FREEZE`) suspend ces déploiements
automatiques sans bloquer un correctif livré à la main.

## Workflows de déploiement beta

| Workflow                           | Fichier                                    | Id        | Déploie sur beta                          |
| ---------------------------------- | ------------------------------------------ | --------- | ----------------------------------------- |
| `🔘 Beta - Build, Test, and Publish` | `.github/workflows/testAndPublishBeta.yml` | 81022703  | JARs `admin`, `api`, `ui`, `front-api` et `mcp-server`. |
| `Frontend CI & Deploy`               | `.github/workflows/frontend-ci.yml`        | 171671519 | Frontend Nuxt SSR (`frontend-ssr`).       |

Les deux workflows sont `active`. Chacun a trois jobs :

1. `build` : build seul (GOU-4807). Maven
   `-T 1C install -DskipTests`, ou `pnpm build` Nuxt avec les budgets (chunk
   d'entrée, feuilles CSS), les contrôles ABI et `.output` et le smoke SSR.
   Les tests ont déjà tourné dans le `PR gate` de la PR, puis sur ce même
   commit dans la merge queue (`merge_group`). La release
   (`releaseDeployProd.yml`) relance les tests unitaires (`mvn clean install`,
   `pnpm test:coverage`), pas les `*IT`, le lint, le typecheck ni Playwright.
   Le job ne lit aucun secret. Il publie le livrable en artefact (archive tar,
   gardée 3 jours).
2. `deploy` (`needs: build`, `environment: beta`) : récupère l'artefact,
   rend les secrets de l'environnement `beta` sur l'hôte et publie.
3. `beta-smoke` (`needs: deploy`, `environment: beta`) : contrôle de fiches
   produit réelles sur beta, décrit dans
   [Contrôle des fiches produit après déploiement](#contrôle-des-fiches-produit-après-déploiement-gou-3083).

### Chemins qui déclenchent un déploiement (`push` sur `main`)

Filtres `paths` de chaque workflow. Un push qui touche les deux périmètres
lance les deux workflows, indépendamment.

| Workflow                 | Chemins déclencheurs                                                                 |
| ------------------------ | ------------------------------------------------------------------------------------ |
| `testAndPublishBeta.yml` | Tout le dépôt sauf `frontend/**` et sauf les autres fichiers de `.github/workflows/` ; son propre fichier déclenche. Inclut donc les modules Maven, `docs/**` (les `.md` sont embarqués dans les JARs), `scripts/**`, `.github/actions/**`. |
| `frontend-ci.yml`        | `frontend/**`, `docs/**` et `verticals/src/main/resources/guides/**` (collection `docs` de `frontend/content.config.ts`), `scripts/deploy/**`, `.github/workflows/frontend-ci.yml`. |

Un changement purement frontend (`frontend/**`) ne redéploie pas le backend,
et un changement purement backend ne redéploie pas le frontend. Les `.md` de
`frontend/` sont aussi embarqués dans les JARs : ils y arrivent au prochain
déploiement backend.

### Gardes

- Les jobs `build` et `deploy` sont gardés par
  `if: github.ref == 'refs/heads/main'`, et les étapes de déploiement de
  `frontend-ci.yml` aussi. Aucun déploiement depuis une PR, un fork ou une
  autre branche : un dispatch sur une autre branche termine en `skipped`.
- Aucun des deux workflows n'a de déclencheur `pull_request`.

### Concurrence

- `deploy` : groupes `deploy-beta-backend` et `deploy-beta-frontend`,
  `cancel-in-progress: false`. Un seul déploiement beta à la fois par
  composant ; un redémarrage en cours n'est jamais interrompu. GitHub ne
  garde qu'un run en attente par groupe (le plus récent remplace l'ancien) :
  le dernier merge finit déployé.
- `build` : groupes `build-beta-backend-<événement>` et
  `build-beta-frontend-<événement>`, `cancel-in-progress: true`. Un push plus
  récent annule le build d'un push plus ancien, pour que beta ne reçoive
  jamais un commit plus ancien après un plus récent. Le groupe est séparé par
  événement : un push pendant un gel n'annule pas un dispatch qui livre un
  correctif.

## Gel de recette : `BETA_DEPLOY_FREEZE`

Variable de dépôt (Settings > Secrets and variables > Actions > Variables),
posée par Ops au besoin :

- `true` : un `push` sur `main` lance toujours `build` (build seul),
  mais le job `deploy` est `skipped`. Une annotation et le résumé du run
  indiquent "Beta deploy freeze".
- absente ou toute autre valeur : déploiement normal au merge.
- pendant le gel, un `workflow_dispatch` sur `main` déploie quand même, pour
  livrer un correctif bloquant de recette (le résumé le signale).

Poser et lever le gel :

```bash
gh variable set BETA_DEPLOY_FREEZE --body true --repo open4good/open4goods
gh variable delete BETA_DEPLOY_FREEZE --repo open4good/open4goods
```

Lever le gel ne redéploie rien : le prochain merge, ou un dispatch, déploie
l'état de `main`.

## Batch en cours : redémarrage de l'api différé (GOU-2106, prod GOU-2928)

Un déploiement bêta ou une release prod ne coupe plus un batch de l'api, complet
(plus de 12 h) ou d'une seule verticale (`POST /batch/{vertical}`, GOU-5091, du
202 jusqu'à l'écriture de ses produits, rejeu EPREL compris, GOU-5867) :

- le passage de génération open data (`OpenDataService`, ~3 h, GOU-2298) pose et
  supprime le même marqueur : il diffère aussi le redémarrage. Le fichier, partagé
  avec le batch, ne disparaît qu'à la fin du dernier des deux ;
- l'import des flux (`FeedIndexingService`, chaque nuit à partir de 23:13) le pose
  aussi, pour chaque flux, de son entrée dans la file à la fin de son import
  (GOU-3118) : la release v1.0.93 du 29/11 avait arrêté l'api à 01:32:20 en plein
  téléchargement du flux Carrefour marketplace, perdu sans erreur dans son log.
  Un arrêt de l'api pendant un import écrit `Feed import interrupted by the api
  shutdown` dans le log principal et dans celui du flux ;
- la sauvegarde produits (`BackupService.backupProducts()`, toutes les 168 h ou à
  la demande) et le nettoyage des ressources orphelines
  (`POST /batch/clean-resources`, tous modes) le posent aussi, du début à la fin,
  échec compris (GOU-5700) : le 30/12, un redémarrage de l'api avait coupé les
  deux en bêta. Un appel ignoré parce qu'un passage tourne n'y touche pas ;
- l'api écrit `/opt/open4goods/run/api-batch.marker` (`pid=`, `started=`) au
  début du batch et le supprime une fois ses produits écrits (GOU-5092), échec
  compris (propriété
  `batch-running-marker` de la configuration de l'environnement dans
  open4goods-config ; sans elle, aucun marqueur et rien n'est différé) ;
- le job `deploy` appelle `publish-jars.sh beta`, et l'étape `🔁 Start Applications`
  de `releaseDeployProd.yml` `publish-jars.sh prod`, avec
  `DEFER_API_RESTART_DURING_BATCH=1`. Si le marqueur désigne une api vivante,
  les JARs sont publiés et `sbadmin`, `front-api`, `mcp-server` et `ui`
  redémarrent, mais pas l'api : le log du step affiche
  `DEFERRED: api restart deferred, batch in progress ...` et une annotation
  "Beta api restart deferred" ou "Prod api restart deferred" avec le contenu
  du marqueur (`pid=`, `started=`) ;
- en prod, la release reste verte : aucune étape suivante ne contrôle la
  version de l'api (la validation des assets Nuxt ne lit que le frontend, qui
  sert toujours, avec l'ancienne api). La preuve du déploiement de l'api vient après le
  redémarrage différé : ligne `Deferred api restart` puis démarrage dans
  `journalctl -u nudger-api-deferred-restart.service` ;
- l'unité transitoire `nudger-api-deferred-restart.service` attend la
  disparition du marqueur sur le serveur, puis redémarre l'api sur le dernier
  JAR (`journalctl -u nudger-api-deferred-restart.service`). Un déploiement suivant (merge ou release) la
  trouve en attente et n'en lance pas une seconde ;
- garde-fous : processus mort, marqueur de plus de 36 h ou 36 h d'attente →
  redémarrage quand même, avec une ligne `WARNING`. L'âge se lit sur le mtime :
  l'api réécrit le marqueur (`started=` compris) à chaque entrée d'un détenteur
  et à chaque sortie qui en laisse un autre actif, donc un lot qui rejoint le
  passage open data de la veille reste protégé (GOU-3328) ;
- un dispatch avec `restart_api_now` coché (bêta ou release prod) redémarre
  l'api tout de suite (le batch est perdu). Une release sur push de tag diffère
  toujours. `serviceSecrets.yml` n'est pas concerné.

Le détail est dans `doc/DEPLOYMENT.md` d'open4goods-config.

`betaBatch.yml` (`🧪 Batch bêta`, dispatch seulement) lance en bêta le batch d'une ou plusieurs verticales et rend son
résultat : [Batch bêta à la demande](beta-batch.md) (GOU-5868).

## Contrôle des fiches produit après déploiement (GOU-3083)

But : attraper avant la prod un défaut comme celui de #3750 (`lowPrice`
absent du JSON-LD sur 31 fiches sur 34). Après chaque déploiement beta, le
job `beta-smoke` des deux workflows lance
`scripts/check_beta_product_pages.py` sur `https://beta.nudger.fr`. Le front
rend le JSON-LD, mais il dépend des données du `front-api` : les deux
déploiements déclenchent donc le contrôle.

- **Fiches** : `scripts/beta-product-pages.json`, 6 produits avec au moins
  3 offres par verticale active (`enabled: true`), soit 54 fiches, chemin
  `/<verticalHomeUrl>/<names.url.fr>`. Un test vérifie que la liste couvre
  exactement les verticales actives : activer une verticale exige d'y
  ajouter ses fiches. Le batch régénère `names.url.fr` : un slug qui dérive
  est suivi (ci-dessous) et signalé dans le rapport ; une fiche qui disparaît
  (404) ou part ailleurs se remplace dans ce fichier.
  Choisir une fiche qui a un enregistrement EPREL : EPREL confirme sa
  verticale, donc un changement de catégorie marchande ne déplace pas son URL
  (GOU-4932).
- **Redirections** (GOU-3604) : une 301 ou 308 est suivie, 3 sauts au plus,
  seulement vers le même site, le même préfixe de verticale
  (`/<verticalHomeUrl>/`) et le même EAN (chiffres en tête du dernier
  segment). La cible est contrôlée comme une fiche ; si elle passe, la fiche
  passe et le rapport la liste avec la note `redirected to <cible>`. Une redirection vers
  un autre EAN, une autre verticale, un chemin sans préfixe de verticale,
  un autre site, une boucle, plus de 3 sauts ou une 302/307 est un échec,
  avec la cible dans le tableau.
- **Contrôles par fiche** : HTTP 200 (après les redirections admises) ; au moins un
  bloc `application/ld+json`, chacun en JSON valide ; un `Product` (à la
  racine, dans une liste ou dans `@graph`) dont `offers` contient un
  `AggregateOffer` avec un `lowPrice` numérique et un `priceCurrency`.
- **Fiche sans offre** (GOU-4294) : une page 200, au JSON-LD valide, sans
  `Product` ou sans `AggregateOffer` est une fiche qui a perdu ses offres en
  beta (dérive de données). Elle passe en avertissement dans le rapport
  (`product without offer, replace it in scripts/beta-product-pages.json`)
  sans faire échouer le job. Le job échoue si plus de la moitié des fiches
  listées d'une verticale sont dans ce cas (régression probable du rendu) :
  une sur deux avertit, deux sur deux échouent.
- **Déroulé** : attente de 10 min au plus que la première fiche réponde 200
  (redémarrage des services), puis les fiches une à une, espacées de 0,5 s.
  Un 401 arrête l'attente tout de suite ; un 403 ou un 429 arrête le run sans
  réessayer. L'autre workflow peut redémarrer les services pendant le contrôle
  (GOU-4973) : une 5xx ou une connexion refusée est réessayée toutes les 10 s,
  dans un délai de 5 min partagé par tout le run (`--retry-timeout 300`). Le
  rapport liste les pages qui n'ont répondu qu'après un nouvel essai ; une
  erreur qui dure plus longtemps fait échouer sa fiche. L'étape
  `Validate published Beta Nuxt assets` de `frontend-ci.yml` réessaie de même
  ses deux pages, toutes les 5 s pendant 5 min au plus. Toutes les fiches sont contrôlées avant le verdict : le tableau
  des échecs et celui des avertissements sont dans le résumé du job
  (`$GITHUB_STEP_SUMMARY`) et le job passe au rouge s'il y a au moins un échec.
- **Accès** : le job lit le secret `BETA_ACCESS_TOKEN` de l'environnement
  `beta`, envoyé dans l'en-tête `X-Nudger-Beta-Access` et jamais journalisé.
  La bêta n'accepte plus l'authentification Basic depuis le passage au SSO du
  site (GOU-3897, lot 7 GOU-3905). S'il n'est pas défini, le
  job échoue tout de suite avec une erreur explicite (`--require-auth`,
  GOU-3902) au lieu de sauter le contrôle.
- **Test** : `scripts/tests/check_beta_product_pages_test.py` (fixtures de
  `scripts/tests/fixtures/beta-product-pages/` : une fiche conforme passe, la
  même sans `lowPrice` échoue ; redirections admises et refusées ; fiche
  sans offre en avertissement, majorité d'une verticale en échec ; 5xx
  passagère réessayée, 5xx durable en échec). Il tourne dans `Lint Suite` sur chaque PR.

Lancement à la main, en lecture seule (la prod est publique) :

```bash
BETA_ACCESS_TOKEN=... python3 scripts/check_beta_product_pages.py --base-url https://beta.nudger.fr
python3 scripts/check_beta_product_pages.py --base-url https://nudger.fr --delay 1
```

## Déployer `main` à la main (dispatch)

1. `gh workflow run testAndPublishBeta.yml --ref main` (backend) et/ou
   `gh workflow run frontend-ci.yml --ref main` (frontend).
2. Suivre le run jusqu'à son résultat (`gh run watch`) et reporter un échec
   sur l'issue.

## Release notes : générées à chaque build depuis les tags (GOU-4821)

Chaque build du frontend écrit lui-même dans
`frontend/app/public/reports/releases/` la note de chaque tag `vX.Y.Z` (casse
indifférente) à partir de v1.0.54 que contient le commit construit
(`git tag --merged HEAD`) :

```bash
node frontend/scripts/release-notes.mjs --all --since v1.0.54 \
  --output-dir frontend/app/public/reports/releases
```

- **Prod** (`releaseDeployProd.yml`, checkout `fetch-depth: 0`) : l'étape
  "📝 Build Release Notes (tag)" lance `--all`, puis
  `--to <tag> --body-output RELEASE-NOTES.md` pour le corps de la GitHub
  Release, inchangé. L'étape de repli (dispatch sur une branche ou un SHA)
  lance aussi `--all`. Le script vient du commit du workflow (`deploy-tools/`),
  `git` tourne sur la ref déployée.
- **Bêta** (`frontend-ci.yml`) : checkout `fetch-depth: 0`,
  `filter: blob:none` et `fetch-tags: true` (historique et tags, sans le
  contenu des fichiers hors de l'arbre extrait), puis `--all` avant
  `pnpm build`. Aucun autre chemin ne construit le frontend
  de la bêta : `testAndPublishBeta.yml` exclut `frontend/**`, et aucun
  Dockerfile ne construit le frontend. Un push de tag ne lance pas
  `frontend-ci.yml` : la bêta affiche un nouveau tag au déploiement frontend
  suivant.
- **PR** (`frontend-pr.yml`, job `build`) : même checkout et même étape que la
  bêta, avant `pnpm build`. En `pull_request`, `HEAD` est le commit de merge
  de la PR et en `merge_group` la tête du groupe : tous deux contiennent `main`,
  donc ses tags. `tests/ci/releases-page.spec.ts` lit le même dossier que le
  build et attend la plus haute version générée.
- Les notes générées (v1.0.54 et après) sont ignorées par
  `frontend/.gitignore` : un `--all` local ne les remet pas sur `main`. Les
  notes plus anciennes restent suivies.

Les notes de v1.0.54 et après ne sont plus committées : régénérées depuis les
tags, elles sortaient identiques à l'octet. Les plus anciennes (v1.0.0 à
v1.0.53) restent committées comme archive : plusieurs diffèrent de ce que
donneraient les tags (tags en `V` majuscule, v1.0.0 retouchée à la main). Le
plancher écarte aussi les tags
`v0.x` (GOU-3542), `v1.0.16` et `v1.0.49`, qui n'ont pas de note. Le filtre
`--merged HEAD` fait qu'un ancien tag redéployé n'affiche aucune version plus
récente. `--all` écrase sans supprimer, et échoue quand le commit ne contient
aucun tag au-dessus du plancher (checkout sans tags ni historique) : un build
ne part jamais sans ses versions récentes. La release n'ouvre plus de PR
`release-notes/<version>` (ancien mécanisme de GOU-3341 et GOU-3449, retiré).

Les notes sont produites par `frontend/scripts/release-notes.mjs` (GOU-3477),
sans API GitHub ni secret : `git log --first-parent` entre le tag `vX.Y.Z`
précédent (par version) et le tag de la release, un squash par PR. En
français : front matter (`version`, `date` du tag, `previous`), résumé dérivé
des PR `feat`, puis les sections Nouveautés (`feat`), Correctifs (`fix` hors
`deps`), Performance (`perf`) et Maintenance (le reste), une ligne par PR liée.
Le même fichier sans front matter est le corps de la GitHub Release. Plus de
`latest.md` : le serveur ignore tout fichier qui n'est pas `vX.Y.Z.md` et prend
la dernière version de la liste. Aperçu local d'une version :
`cd frontend && node scripts/release-notes.mjs --to v1.0.96` ; de toutes,
dans un dossier temporaire :
`node scripts/release-notes.mjs --all --since v1.0.54 --output-dir "$(mktemp -d)"`.

Relancer une release taguée sur le même SHA :
`gh workflow run releaseDeployProd.yml --ref main -f ref=<tag>`. Un `ref` qui
nomme un tag existant (`v1.2.3` ou `refs/tags/v1.2.3`, GOU-3449) garde les
notes et la GitHub Release de ce tag ; le build fait le checkout de ce ref, pas
de `main`.

La dernière étape d'une release taguée pousse les rapports (site Maven,
couverture, notes) sur la branche `reports/<tag>`, une branche orpheline qui ne
contient que `frontend/app/public/reports` (GOU-4924). Aucun service ne lit ces
branches, et la GitHub Release porte la même archive (`reports-<tag>.tgz`) : un
échec de cette étape laisse la release verte, avec l'avertissement "Reports
branch not published" sur le run.

## IndexNow après une release (GOU-4628)

Après la publication du frontend d'une release taguée, l'étape "🔔 Tell IndexNow
about content changes" de `releaseDeployProd.yml` lance
`frontend/scripts/indexnow.mjs`. Le script compare les pages en ligne au tag
déployé et à la GitHub Release `vX.Y.Z` précédente (à défaut, au tag précédent)
et envoie à IndexNow les URL de billets, guides, catégories et sous-catégories :

- **added** et **removed** : la page n'est en ligne qu'à l'un des deux tags.
  Activer une verticale ajoute donc aussi ses guides et ses sous-catégories ;
- **updated** : `updatedAt` (ou `date`) a changé et tombe le jour de la release
  précédente ou après. Une correction typographique n'envoie rien.

IndexNow transmet à Bing et aux autres moteurs du protocole, pas à Google. Cette
étape n'envoie pas les fiches produits : le service `ui` s'en charge après chaque
génération du sitemap, quand il est activé
([IndexNow pour les fiches](indexnow-product-pages.md)).

La clé est publique : `frontend/app/public/<clé>.txt` prouve que le site est à
nous. Pour la changer, remplacer le fichier, `INDEXNOW_KEY` et `IndexNowService.KEY`
(module `ui`) dans la même PR.
Aucun secret n'est nécessaire.

Le résumé du run donne la liste et le code HTTP : 200, ou 202 tant que la clé
est en cours de validation. Un échec laisse un avertissement sans bloquer la
release. Pour renvoyer une liste à la main, ou la voir sans l'envoyer (sans
`--submit`) :

```bash
node frontend/scripts/indexnow.mjs --from v1.0.107 --to v1.0.108 --submit
```

## Graphe de dépendances Maven

`mavenDependencyGraph.yml` envoie à GitHub l'arbre Maven résolu de `main`, à
chaque changement d'un `pom.xml` ou du workflow, ou à la main (dispatch). Ce
graphe alimente les alertes Dependabot, donc les PR de sécurité de Renovate. Garder
`correlator: deploy` : c'est la clé de l'ancien envoi, que GitHub garderait
sinon à côté du nouveau. Le workflow lit le cache Maven de `main` sans jamais
l'écrire.

## Contrôles de PR : `PR gate` (GOU-3081)

Un seul workflow, `.github/workflows/pr-gate.yml`, tourne sur **toute** PR vers
`main`, sans filtre de chemins au déclenchement, et sur chaque groupe de la
merge queue (`merge_group`, GOU-3133). Son job final, nommé
**`PR gate`**, est le check requis de la protection de `main` : ne renomme ni
le workflow ni ce job.

1. Job `changes` : liste les fichiers que la PR change (commit de merge de la
   PR, comparé à son premier parent, le haut de `main`) et en déduit les
   sorties ci-dessous. En `merge_group`, il compare `merge_group.base_sha` à
   `merge_group.head_sha` : un groupe peut empiler plusieurs PR au-dessus de
   sa base.
2. Il appelle sous condition les workflows réutilisables (`workflow_call`),
   qui n'ont plus de déclencheur `pull_request` (aucun check en double) :

| Sortie de `changes` | Chemins                                                                                      | Workflow appelé                  |
| ------------------- | -------------------------------------------------------------------------------------------- | -------------------------------- |
| (toujours)          | toute PR                                                                                     | `lint-suite.yml`                 |
| `backend`           | tout sauf `frontend/**` (`docs/**` compris : un test Maven lit `docs/architecture/`)         | `ci-pr.yml` (`mvn -T 1C install`, tests unitaires) |
| `frontend`          | `frontend/**`, `docs/**` (collection `docs` de Nuxt), `scripts/deploy/**`, `verticals/src/main/resources/guides/**`, `frontend-pr.yml`, `frontend-ci.yml` | `frontend-pr.yml`                |
| `config`            | tout `*.yml`, `*.yaml`, `*.json`, `*.xml`                                                    | `validate-config-files.yml`      |
| `agent_runner`      | `agent-runner/**`, `pom.xml` racine, son workflow                                            | `agent-runner-image.yml`         |
| `integration_tests` | sources et `pom.xml` des modules à `*IT` et de leurs dépendances, `pom.xml` racine, son workflow (détail ci-dessous) | `integration-tests.yml`          |

Une modification de `pr-gate.yml` lance tous les workflows.

Le job `java-todos` tourne aussi sur toute PR (GOU-5093) : il refuse un `TODO`
ou un `FIXME` **ajouté** dans un fichier `.java` et affiche le fichier et la
ligne. Un marqueur déjà présent sur la base ne compte pas, même si sa ligne se
décale ou si le fichier est renommé. En local :
`python3 scripts/github/check_added_java_todos.py origin/main HEAD`.

- Le filtre `frontend` couvre tous les chemins de `frontend-ci.yml`, dont le
  build d'après merge ne passe plus ni lint ni tests (GOU-4807) : `docs/**`
  (Nuxt rend les docs) et `scripts/deploy/**`.
- `scripts/deploy/**` lance donc trois jobs : `lint-suite.yml` (shellcheck,
  `scripts/tests/infra-secrets.test.sh`, `push-remote-file.test.sh`,
  `frontend-assets.test.sh` et `beta_batch_test.py`), le job backend (les
  `RenderedSecretsConfigTreeTest` des services JVM vérifient les lignes `tree`
  de `render-service-secrets.sh`) et le job frontend
  (`frontend/server/utils/rendered-secrets-env.spec.ts` vérifie ses lignes
  `frontend ... env NUXT_*` contre `runtimeConfig`).
- Plus de job `verticals` ni de `vertical-config-validation.yml` (GOU-4807) :
  ils relançaient `VerticalYamlValidationTest`, que le job backend joue déjà,
  et chacun de leurs chemins lance le job backend (tout sauf `frontend/**`).

3. Job `PR gate` (`if: always()`) : rouge si un job est `failure` ou
   `cancelled`, ou `skipped` alors que ses chemins ont changé ; un job sauté
   faute de chemins concernés compte comme passé.

### Parité des traductions (GOU-4374)

`Lint Suite` lance `scripts/translation/parity.py` sur chaque PR. Il compare chaque traduction à son
texte français : clés des catalogues `frontend/i18n/locales/*.json` et des blocs de langue des YAML de
`verticals/src/main/resources`, puis gabarits (`{x}`, `[[...]]`, `||a | b||`, pluriels, `@:clé`). Un écart
bloque la fusion pour les langues listées dans `scripts/translation/managed-locales.yml` ; l'anglais
existant est seulement compté. Détail : [scripts/translation/README.md](../../scripts/translation/README.md).

### Tests d'intégration : `integration-tests.yml` (GOU-3082)

Les classes `*IT` (Testcontainers Elasticsearch 9.5.1) tournent avec failsafe,
dont les goals `integration-test` et `verify` ne sont liés que dans le profil
Maven `it` du `pom.xml` racine : `mvn install` et le Beta Build ne les lancent
pas.

- **Modules à `*IT`** : `test-support`, `services/product-repository`,
  `services/contribution`, `services/icecat`, `api`, `front-api`. Deux jambes
  en parallèle (matrice) : `services` (`test-support` et les trois services)
  et `apps` (`api`, `front-api`). Chacune
  installe ses modules amont sans tests, puis lance
  `mvn -Pit verify -pl <modules> -Dtest=NONE` : seuls les `*IT` de ses
  modules tournent (les tests unitaires tournent dans `ci-pr.yml`).
- **Conteneur Elasticsearch partagé par JVM** (GOU-4811) : le module
  `test-support` fournit `@SharedElasticsearch`, un seul conteneur par JVM de
  test (mêmes image et réglages qu'avant, arrêté par Ryuk) ; la base est vidée
  de ses index (sauf ceux dont le nom commence par un point) avant chaque
  classe. Failsafe garde ses défauts (`forkCount=1`, `reuseForks=true`) : un
  conteneur par module, un par fork si un module en forke plusieurs.
  Migré : tous les modules à `*IT` sur Elasticsearch
  (`services/product-repository`, `services/contribution`, `services/icecat`,
  `api`, `front-api`). Un nouveau `*IT` sur Elasticsearch l'utilise, en suivant
  [test-support/AGENTS.md](../../test-support/AGENTS.md).
- **Chemins** (`integration_tests`) : `src/**` et `pom.xml` des modules à
  `*IT` et de tous les modules dont ils dépendent
  (`mvn -pl <modules à IT> -am`) : `model`, `commons`, `test-support`, `verticals` (hors
  `guides/`), `services/serialisation`, `remotefilecaching`, `evaluation`,
  `product-repository`, `image-processing`, `embedding-djl`, `eprel-service`,
  `wikidata-service`, `opendata`, `brand`, `prompt`, `reference-datasets`, `feedservice`,
  `contribution`, `icecat`, `favicon`, `captcha`, `github-feedback`,
  `api`, `front-api` ; plus le `pom.xml` racine,
  `integration-tests.yml` et `pr-gate.yml`. Hors périmètre : `frontend/**`,
  `docs/**`, les `.md` des modules, `admin`, `ui`, `mcp-server`,
  `agent-runner`.
- **Garde** : une étape fait échouer le job si un module contient une classe
  `*IT` sans être dans une jambe. Une nouvelle dépendance d'un module à IT
  s'ajoute aussi à la liste des chemins de `pr-gate.yml`.
- **Rapports** : le résumé du job donne, par module, le nombre de tests,
  d'échecs, d'erreurs et de tests sautés, puis les tests en échec ; les
  rapports failsafe sont en artefact `failsafe-reports-<jambe>` (7 jours).
  Un IT rouge fait échouer le job, donc `PR gate`.
- **Durée** : effet du conteneur partagé (GOU-4811), lu dans trois runs du
  `PR gate` du 21/12/2026 (un seul run par colonne, donc un ordre de grandeur).
  Les quatre dernières lignes sont le temps cumulé des classes `*IT` ; `api`
  en compte 15 dans le premier run, 17 dans les deux autres. Le run 50904893332
  n'avait pas de cache Maven : ses durées de job (210 s et 798 s) incluent les
  téléchargements.

  | Mesure                                | Aucun module migré (run 50785296763) | `product-repository` migré (run 50904893332) | Tous migrés (run 50922263877) |
  | ------------------------------------- | -----------------------------------: | -------------------------------------------: | ----------------------------: |
  | Job, jambe `services`                 |                                492 s |                                        210 s |                         206 s |
  | Job, jambe `apps`                     |                                692 s |                                        798 s |                         165 s |
  | Classes `services/product-repository` |                                352 s |                                         31 s |                          46 s |
  | Classes `services/contribution`       |                                 56 s |                                         55 s |                          32 s |
  | Classes `api`                         |                                371 s |                                        443 s |                          65 s |
  | Classes `front-api`                   |                                227 s |                                        233 s |                          39 s |

- **Cache Maven** : `setup-java` l'écrit une seule fois par clé (hash des
  `pom.xml`) et par ref, au premier job qui la manque, et ne le complète jamais
  ensuite. Celui de `main` sert à toutes les PR. Une PR ou un groupe de la
  merge queue qui change un `pom.xml` écrit le sien, visible de sa seule ref et
  réduit à ce que le premier job fini a résolu : les autres jobs téléchargent
  le reste au run suivant (run 50922263877 : cache trouvé, 70 téléchargements
  dans `ci-pr`). `integration-tests.yml` retire les SNAPSHOT `org.open4goods`
  du dépôt local en fin de job, avant l'écriture. Le seul workflow sur `push`
  vers `main` qui l'écrit est `testAndPublishBeta.yml` (`vertical-config-validation.yml`, qui pouvait
  écrire le premier un cache réduit à `-pl verticals -am`, est supprimé,
  GOU-4807). À la main, un `workflow_dispatch` sur `main` de
  `integration-tests.yml` écrirait un cache réduit à ses modules s'il passait
  avant le run bêta d'une clé neuve. La release lancée par un push de tag garde
  son cache dans la portée du tag ; relancée par dispatch sur `main`, elle
  écrirait dans celle de `main` si la clé y manquait.
  - Le run bêta construit sans tests (`install -DskipTests`, GOU-4807) : les
    classes de test compilent, donc les dépendances de test entrent dans le
    cache. Quand le cache est créé (`cache-hit` faux), l'étape suivante y
    ajoute ce que seul un run de tests résout :
    - `maven-failsafe-plugin` et ses dépendances (profil `it`, que ce run ne
      lance pas). Sans lui, chaque jambe téléchargeait failsafe sur Maven
      Central et tombait sur des 429 (18 runs du 07/12 au 21/12/2026) ;
    - ce que surefire et failsafe résolvent dans chaque module au moment de
      forker : leur provider JUnit avec ses propres dépendances
      (`junit-platform-launcher` 1.14.4 pour la 3.6.1) et les moteurs que
      demande le classpath de test du module (`junit-vintage-engine` là où
      JUnit 4 arrive par transitivité). Aucune liste fixe ne suit : les deux
      plugins passent donc sur chaque module avec un filtre de tag
      (`-Dgroups`) qu'aucun test ne porte. Chacun forke là où il trouve des
      classes de test, mais aucun test ne tourne, aucun Elasticsearch ne
      démarre, et rien n'est réempaqueté (goals
      `surefire:test failsafe:integration-test` appelés directement).
  - Preuve (GOU-4807) : un dépôt local vide, rempli par les deux étapes du
    run bêta seules, suffit hors ligne (`mvn --offline`) à `ci-pr` (une
    classe de test par module) et aux deux jambes IT. Avec `resolve-plugins`
    seul, les deux échouent sur `junit-platform-launcher:jar:1.14.4` ; avec
    le provider ajouté à la main, `ui` échoue encore sur
    `junit-vintage-engine:jar:6.1.3`.
  - `ci-pr.yml` et `integration-tests.yml` passent
    `show-download-progress: true` à `setup-java` (qui ajoute sinon `-ntp`
    dans `MAVEN_ARGS`) : chaque artefact pris sur Maven Central laisse une
    ligne `Downloading from central` dans le log. Cache complet : aucune de ces
    lignes (`ci-pr` des runs 50917292803 et 50917608969, avec le cache écrit
    par le run bêta 50905488780).
  - Une entrée déjà écrite sans failsafe ne se corrige qu'au changement
    suivant d'un `pom.xml`, ou en la supprimant (`gh cache delete <clé>`)
    avant un run bêta.
- **En local** :
  `mvn -Pit verify -pl services/product-repository -am -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false`
  (Docker requis). Avec `-am`, les `*IT` des modules amont tournent aussi ; pour
  une seule classe, ajouter
  `-Dit.test=<Classe> -Dfailsafe.failIfNoSpecifiedTests=false`.

Notes :

- Autres déclencheurs des workflows appelés : `lint-suite.yml` et
  `validate-config-files.yml` tournent aussi sur `push` vers `main` et par
  `workflow_dispatch`, `integration-tests.yml` par `workflow_dispatch`
  seulement ; `ci-pr.yml`, `frontend-pr.yml` et `agent-runner-image.yml` ne
  tournent que par le `PR gate`. Ils n'ont pas de groupe `concurrency` propre lié à
  `github.workflow` (dans un appel, c'est le nom de l'appelant) : c'est
  `pr-gate.yml` qui annule le run précédent d'une même PR (groupe
  `pr-gate-<numéro de PR>`). Un groupe de la merge queue a son propre groupe
  (`pr-gate-<ref de la queue>`) et n'est jamais annulé par la concurrence.
- Merge queue : aucun workflow appelé ne lit `github.event.pull_request`,
  `github.head_ref`, `github.base_ref` ni ne commente la PR ; tous tournent
  donc à l'identique en `merge_group` (checkout du `github.sha` du groupe).
- `frontend-codeql.yml` reste un workflow séparé, non requis. Il analyse tout le
  dépôt, mais ne se déclenche que sur `frontend/**`, `docs/design/outils/**`
  (outils Node locaux de la DA, GOU-4684) et son propre fichier, plus le passage
  du dimanche.
- `frontend-pr.yml` : trois jobs parallèles dans `frontend/` (`checks` et
  `build` séparés par GOU-4810), avec les mêmes versions pnpm/Node que
  `frontend-ci.yml`. **Aucune étape de déploiement, aucun secret de
  déploiement.** Le job `frontend` du `PR gate` échoue dès que l'un des trois
  échoue.
  - `content-readability` : rapport de lisibilité (résumé et artefact, jamais
    bloquant), puis contrôles bloquants des contenus : widgets des articles,
    HTML brut, images et graphiques.
  - `checks` : `pnpm lint`, `pnpm lint:design` (compteur de la règle de lint
    de la DA dans le résumé du job, avertissements non bloquants, GOU-3880,
    `docs/design/outils/lint/README.md`), `pnpm typecheck`, `pnpm test --run`.
  - Vitest (GOU-4808) : trois projets sur la même config Vite de Nuxt, `node`,
    `happy-dom` et `nuxt`, choisis par dossier ou par suffixe (`*.dom.spec.ts`,
    `*.nuxt.spec.ts`, `frontend/AGENTS.md`). Seul `nuxt` démarre l'app Nuxt
    avant chaque fichier.
  - `build` : notes de version, `pnpm build`, budgets, ABI, bundle `.output`
    (`scripts/check-standalone-output.sh` : blog, `/sitemap_index.xml`,
    `/sitemap/main-pages.xml` et `/sitemap/blog-posts.xml`, 200 et au moins un
    `<loc>`), smoke SSR et Playwright. `frontend-ci.yml` lance les mêmes
    contrôles, sans Playwright.
  - Playwright (`pnpm test:ci:browser`, GOU-4809) : 4 workers sur un seul
    serveur de test, sans `retries` ; un fichier tourne dans un worker, sauf
    `page-matrix.spec.ts`, dont les tests se répartissent. Le navigateur ne
    joint que `127.0.0.1` et `static.nudger.fr`.
  - Plus de `pnpm generate` : il prérendait aussi `200.html`, `404.html` et les
    sitemaps, mais `pnpm build` vide `.output` avant d'écrire, et aucune
    étape ne lisait ces fichiers. Le contrôle du bundle `.output` rend
    maintenant les sitemaps ci-dessus, sans `question-pages.xml` ni
    `brand-pages.xml`.
  - Caches : le store pnpm et Chromium (clé : version de `@playwright/test`)
    ne sont écrits que sur `main`, par `frontend-caches.yml` (push de
    `frontend/pnpm-lock.yaml`, de `frontend/package.json` ou du workflow, lundi
    à 03:17 UTC, dispatch). Les PR et la merge queue les restaurent
    seulement : un cache écrit par une PR reste sur sa ref.
- Node 24 (GOU-394) : `frontend-ci.yml` et `frontend-pr.yml` fixent
  `actions/setup-node` en `node-version: "24"`, la version du conteneur
  `frontend-ssr` (`node:24`, ABI 137). `pnpm install` compile `better-sqlite3`
  (Nuxt Content) pour ce Node ; une étape après `pnpm build` fait échouer le
  run si `.output/server/node_modules/better-sqlite3/build/Release/better_sqlite3.node`
  n'exporte pas `node_register_module_v137`, avant tout déploiement.
