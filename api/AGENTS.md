# Api Agents Guide

> **Parent Guide**: [Root AGENTS.md](../AGENTS.md)  
> This guide **extends** the root conventions with API-specific rules.

This module is part of the open4goods multi-module Maven project.

## Technology

- Java 21
- Spring Boot 4

## Directory structure

- `src/main/java` - REST API and batch code
- `src/main/resources` - configuration
- `src/test/java` - unit tests

## Purpose

The `api` module exposes the REST endpoints and orchestrates data ingestion pipelines.

## Build and test this module only

From this directory:

```bash
mvn --offline clean install
```

Run only the tests with:

```bash
mvn --offline test
```

From the repository root you can also execute:

```bash
mvn --offline -pl api -am clean install
```

## Sécurité et accès

`config/WebSecurityConfig` (GOU-1393) : api.nudger.fr est "pur SSO Google" pour les personnes.

- Machines : clé API brute dans l'en-tête ou le paramètre `Authorization`, comparée en temps constant
  (`admin-key` → `ROLE_USER` + `XWIKIADMINGROUP`, `test-keys` → `ROLE_USER` + `ROLE_TESTER`). La clé Metriks
  (`metriks-key`, secret `API_METRIKS_KEY`, GOU-1412) → `ROLE_METRIKS` seul, et seulement sur un chemin
  `/api/metriks/<segment>` (hors context path, segments littéraux) : ailleurs elle n'authentifie rien (401).
  `MetriksController` accepte `XWIKIADMINGROUP` ou `ROLE_METRIKS`. Sans `metriks-key`, aucune clé Metriks.
- Metriks SEO par gabarit et PSI (GOU-2703) : `GET /api/metriks/seo-templates` classe les pages Search Console par
  motif d'URL (`SeoTemplate` : fiche, categorie, sous-categorie, blog, guide, opendata, pdf, autre ; sous-categorie et
  guide par categorie partagent la forme `/<categorie>/<slug>`), sur 35 jours. Alerte `seo.gsc.template.alerts` (valeur =
  nombre de gabarits dont les impressions des 7 derniers jours sont a moins de 50 % de la moyenne des 28 jours
  precedents ramenee a 7 jours ; 0 = pas d'alerte) et KPI site hors billet "taille de TV"
  (`SeoTemplateAnalyzer.DEFAULT_EXCLUDED_PATHS`). `GET /api/metriks/psi` sert le dernier releve PageSpeed Insights
  mobile de 10 URL (`metriks.psi.paths`), calcule chaque lundi 04:15 (`metriks.psi.cron`) ou par
  `POST /api/metriks/psi/refresh` (cle admin seulement) ; cle `API_METRIKS_PSI_API_KEY` (`METRIKS_PSI_API_KEY`), sans cle
  l'evenement est en erreur. Une mesure en echec porte l'adresse de la page (`url`), jamais celle de l'appel PSI
  (GOU-4836). Les deux endpoints sont a ajouter au provider `open4goods-api` de open4goods-config.
- Metriks en direct (GOU-4573, lot 1 de la refonte `/metriks`) : `PlausibleStatsClient` lit la Stats API v2 de Plausible
  en lecture seule (`POST <base-url>/api/v2/query`, `Authorization: Bearer`). `metriks.plausible.base-url` (défaut
  `https://plausible.nudger.fr`, l'instance auto-hébergée : la clé n'est valable que là), `metriks.plausible.site-id`
  (`nudger.fr`) et `metriks.plausible.api-key` (secret `API_METRIKS_PLAUSIBLE_API_KEY`, config tree). Les jours et les
  bornes `date_range` sont ceux du fuseau de rapport du site dans Plausible : il doit être réglé sur Europe/Paris. Une
  clé absente, une erreur HTTP ou une réponse illisible lève `PlausibleException` (message sans clé, ni URL, ni corps) :
  jamais un zéro ; un jour sans événement est un vrai 0, rempli par le client. Toutes ses lectures portent le filtre
  "hors robot" de `PlausibleTrafficFilter`, seule définition du trafic compté (GOU-5230,
  `frontend/docs/analytics-events.md`), sauf `rawAggregate` et `rawDaily`.
- `GET /api/metriks/live` (GOU-4573) : `MetriksLiveService` lit en parallèle Plausible (série par jour, agrégats de
  `1d`, `prev1d`, `7d`, `prev7d`, `28d`, `prev28d`, tops sources et pages), les clics par jour
  (`AffiliationClickStatsService.countByDay`, `date_histogram` au fuseau Europe/Paris) et chaque réseau
  (`AffiliationMetriksService.readDays`, mêmes règles que `/affiliation`), dans un délai global de 60 s : une source
  encore en cours est annulée et passe `error`. Source en erreur : mesures `null`, jamais 0 ; réseau sans bean
  (TimeOne, Materiel.net non activés) : `disabled`. Le calcul ne lève jamais. Cache `metriks.live.cache-ttl`
  (`PT1H`), ou `metriks.live.error-ttl` (`PT10M`) si une source est en erreur, un seul calcul à la fois. "1d" = hier
  à Paris ; Plausible doit rapporter dans le même fuseau (réglage du site). `raw` (`visitors`, `visits`, `pageviews`),
  par jour et par fenêtre : total sans filtre ; une lecture brute en erreur met la source `plausible` en `error`.
  `merchantDays`, `sales` et `originClicks` : clics par jour, marchand et origine (`breakdownByDay`, une requête),
  ventes non refusées de `readDays` (marchand nommé par la même méthode que `affiliation.merchants.sales`), clic de
  chaque vente cherché par `clickRef` dans la tâche de son réseau (même délai). Clics d'un marchand sans aucun clic
  sur 56 jours, ventes d'un réseau non lu ou d'un marchand sans vente ni programme connu : `null`, comme dans
  `/affiliation`. Une lecture de clics en erreur (jours, détail ou recherche par id) met la source `clicks` en
  `error` : tous les clics sont `null`, `sales` et `originClicks` aussi (l'origine d'une vente serait inconnue).
- Personnes : `oauth2Login` Google, câblé seulement si la registration `google` existe
  (`spring.security.oauth2.client.registration.google.*`, rendue depuis `GOOGLE_SSO_CLIENT_ID/SECRET`). E-mail
  vérifié et présent dans `api.security.google-sso.role-allowlist` (`ApiOidcUserService`), sinon 403. Pas de
  formulaire, pas de page `/login`, pas d'utilisateur `user` généré.
- HTTP Basic : uniquement sur `/actuator/**` (chaîne dédiée), pour l'identité moniteur Spring Boot Admin
  `o4g.actuator.monitor.*` (`ActuatorMonitorAuthenticationProvider`, même classe que ui et front-api).
- Anonyme : navigation navigateur (`Accept: text/html`) → redirection vers `/oauth2/authorization/google` ; tout
  autre appel → 401 sans `WWW-Authenticate` (pas de popup, pas de session).

Preuve : `ApiGoogleSsoAccessTest` (contexte complet servi par Tomcat, y compris `redirect_uri` derrière
`X-Forwarded-Proto`/`X-Forwarded-Host` avec `forward-headers-strategy: NATIVE`). Doc :
[Google SSO OAuth clients](../docs/operations/google-sso-oauth-clients.md#role-allowlist-api).

## Mapping de l'index produits

`ProductIndexMappingRunner` (GOU-1835, `ApplicationRunner`) est la seule écriture du mapping de l'index produits
(alias `products` sur un index concret, défaut de `product-index.name` depuis GOU-4677) : index absent → création
avec settings et mapping sous le seul nom `products-moustik` (alias absent = échec, jamais d'index `products`), présent → `index.mapping.total_fields.limit` de
`product-settings.json` posé s'il dépasse celui de l'index (jamais baissé, GOU-4461), puis `putMapping` de
`product-mappings.json`. ES rejette un document qui ajoute un champ au-delà de la limite (le reste du bulk passe) :
une nouvelle clé d'attribut indexé consomme plusieurs champs, surveille la marge. 3 tentatives
(`api.product-index-mapping.retry-delay`, défaut `2s`, doublé), un WARN à pile complète par échec, puis un ERROR et
l'api continue de démarrer. Lot 5 de l'ADR 0026 (GOU-4654) : quand `product-index.vertical-indexes` liste toutes les
verticales, le mapping global est posé avec `dynamic: false` sur `scores` et `attributes.indexed` ; au-delà de
`api.product-index-mapping.max-fields` champs (défaut 1 800), ERROR et l'api ne démarre pas. `Product` garde `createIndex = false` et `alwaysWriteMapping = false` : ne les remets pas à
`true`, le constructeur du repository ferait de nouveau tomber `ui` et `api` sur une panne ES passagère. Doc :
[products index mapping](../docs/operations/product-index-mapping.md).

## Index de verticale (ADR 0026, lot 2a, GOU-4648)

`VerticalIndexManager` (`ApplicationRunner`, `services/productindex`) crée au démarrage un index par verticale de
`product-index.vertical-indexes` (vide : rien n'est créé ; `application.yml` liste toutes les verticales, bêta et prod,
profils `dev` et `local` vides, GOU-4937) : `products-v-<id>-<epochMillis>`, alias
`products-v-<id>` et `products-verticals`. Mapping généré par `VerticalIndexMappingFactory` depuis `VerticalConfig`
(`scores` et `attributes.indexed` en `dynamic: false`). Clé ajoutée : `PUT _mapping` ; clé retirée ou type changé :
reconstruction avec bascule atomique des alias, index précédent gardé. Création et reconstruction copient la
verticale depuis le global (`GlobalVerticalIndexCopier`, exclus compris) avant de poser les alias. Le front-api lit
`products-v-<id>` pour la recherche de catégorie des verticales listées (lot 3, GOU-4651). `ProductRepository` y lit
aussi les comptes et statistiques de verticale, le sitemap (`ui`) et les scores de marque (lot 4a, GOU-4652) : même
valeur dans l'api, le front-api et `ui`, égale aux verticales configurées (`BrandCriteriaVerticalsParityTest` du
front-api) : une nouvelle verticale s'ajoute aux trois `application.yml` dans sa PR.
Doc : [products index mapping](../docs/operations/product-index-mapping.md#vertical-indexes-adr-0026-lot-2a-gou-4648).

## Réindexation propre du global (ADR 0026, lot 6, GOU-4655, GOU-4744 et GOU-4745)

`product-index.reindex-target` (vide par défaut) nomme le nouvel index global ; posé, `ProductIndexWriter` écrit aussi
l'alias `products-next` et enregistre dans `products-next-replay` les ids à rejouer après la copie (lot 6a).
`GlobalReindexService` (`services/productindex`) crée au démarrage cet index avec `product-settings.json`, le codec
`product-index.reindex-codec` s'il est posé et le mapping maigre (`product-mappings.json` recouvert par
`product-mappings-lean.json` : `scores`, `attributes.indexed` et les objets racine hérités de la prod en
`enabled: false`), puis l'alias `products-next` et l'index `products-next-replay`, chacun s'il manque. Un nouvel index
maigre qui existe déjà reçoit à nouveau le mapping maigre (`PUT _mapping`, GOU-4802) : un champ ajouté par une release
déployée pendant la copie y arrive au même redémarrage que sur l'ancien ; en échec, ERROR et l'alias est posé quand
même. Le service est un `SmartInitializingSingleton`, pas un `ApplicationRunner` : il passe avant le serveur web et les
tâches planifiées, donc avant toute double écriture. Si une verticale configurée manque à
`product-index.vertical-indexes`, ERROR qui la nomme, rien n'est créé ni modifié et l'api démarre (GOU-4938) : le mapping
maigre n'indexe ni scores ni attributs, ses filtres et tris casseraient à la bascule. Tant que la
propriété est posée, le batch de nuit ne tourne pas (son nettoyage des scores écrit sans le writer). Après la copie,
`POST /batch/product-index/replay` (clé admin, 202, 409 sans propriété ou si un rejeu tourne) rejoue chaque id
enregistré, par pages de 200 : la fiche lue dans `products` remplace la copie, ou la copie est supprimée ; un
enregistrement n'est supprimé que s'il n'a pas changé depuis sa lecture (`if_seq_no`). Après la bascule,
`ProductIndexMappingRunner` pose le mapping maigre sur un index maigre : `enabled: false` ne revient pas en arrière.
Procédure : [réindexation du global](../docs/operations/product-index-reindex.md) ;
[ADR 0026, section 6](../docs/adr/0026-product-indexes-global-and-per-vertical.md).

## Groupes de fiches en double (GOU-2733)

`BatchService.assignDuplicateGroups`, après le scoring de chaque verticale : groupes de fiches du même produit sous
plusieurs GTIN et fiche maîtresse (`ProductDuplicateGroups`, model), stockés dans `duplicateGroup`, quel que soit le
drapeau `masterCanonical.enabled`. Une erreur garde les groupes du batch précédent et n'empêche pas l'indexation. Le log
`Duplicate groups of vertical ...` donne les comptes par verticale. Règle :
[duplicate product pages](../docs/architecture/duplicate-product-pages.md).

`BatchService.assignSameProductGroups` (ADR 0027, GOU-5502) juge ensuite ces fiches une par une et écrit `modelGroup`
(`SameProductGroups`, model) : certaine, sans preuve ou contredite. Il ne change ni `duplicateGroup` ni une note, et
rien ne l'affiche encore. Compté par verticale dans le log `Same product proof of vertical ...`. Une paire de GTIN se
corrige dans la [table de corrections](../docs/operations/same-product-corrections.md).

Dans une verticale à la vue réunie active, il pose aussi sur chaque fiche réunie les offres de ses jumelles
(`modelGroup.twins`, GOU-5504). `TwinOffersSweepService` les recalcule toutes les 10 min (`api.twin-offers-sweep.*`) :

- Lecture de l'index `products-v-<id>`, jamais de l'index global. Sans verticale active : aucune requête.
- Écriture des seules fiches qui diffèrent, dans les deux index, par un script sur `modelGroup.twins`, sans effet si les
  `gtins` de la fiche ont changé depuis la lecture.
- Un groupe est calculé quand toutes les fiches citées dans `gtins` ont été lues avec la même liste. Sinon, compté à part :
  - une fiche a une autre liste (batch en cours, ou ancienne liste remise par un flux) : groupe sauté, WARN avec un GTIN à
    partir du deuxième passage de suite. Pas de réparation automatique, le batch suivant réécrit le groupe ;
  - une fiche n'est pas lue (batch en cours, fiche supprimée ou passée dans une autre verticale) : groupe sauté une fois,
    puis calculé sans elle si elle manque encore au passage suivant.
- Une jumelle exclue depuis le batch ne donne plus ses offres. Une offre en rupture (`OUTOFSTOCK`) n'est jamais copiée.
- Un log par passage, `Twin offers sweep: ...` : fiches lues, groupes, têtes sans offre propre, écritures, échecs. WARN en
  cas d'échec (écriture refaite au passage suivant), de plafond atteint ou de lecture incomplète d'une verticale
  (laissée au passage suivant), ERROR si une verticale n'est pas lue (les autres continuent).
- Une offre d'une fiche n'a jamais de `gtin` ; seule sa copie sur une jumelle en a un.

Au même moment, donc après la notation, le batch pose dans `modelGroup.twinAttributes` la valeur des jumelles pour les
attributs qui manquent à la fiche (`TwinAttributes`, model, GOU-5506). Seul le batch les calcule. Ne jamais les copier
dans `attributes.indexed` : les notes, les causes d'exclusion, les filtres et l'open data changeraient.

`same-product.enabled-verticals` doit avoir la même valeur dans front-api (`BrandCriteriaVerticalsParityTest`).

**Une note par modèle** (GOU-5878, `docs/impactscore/v3-design.md`, 10) : dans une verticale en version 3 ET listée dans
`impactscore.score-by-model-verticals` (vide, lu par l'api seule), l'ordre du batch change : note fiche par fiche,
groupes et preuve, `ImpactScoreModels`, seconde note complète, contrôles et historique, puis offres et attributs des
jumelles. Hors de la liste, l'ordre et les appels ci-dessus.

- La preuve lit la note propre de chaque fiche (fiche maître jugée en premier) : ne jamais lui donner la note partagée, elle
  changerait les fiches réunies.
- Une valeur de jumelle n'entre dans la note que par `ImpactScoreModels`, jamais par `modelGroup.twins` ni
  `twinAttributes`. Le générateur d'échelles passe par le même code.
- Origine lisible dans `scores.<CRITERE>.metadatas` : `twinGtin` et `twinSource`, absents quand la fiche donne elle-même la
  valeur, à la meilleure source.
- Une fiche que seule la couleur sépare d'une autre (`ProductModelGroup.sameModelInAnotherColor`, GOU-5976) est du même
  modèle pour la note, et pour elle seule : `modelGroup` et les offres réunies ne changent pas.
- L'historique quotidien écrit le modèle dans `modelGroup`, seulement dans ce cas : `ImpactScoreHistoryIndexer` compte une
  fois les lignes d'un même modèle, comme `position` et `ratedCount`. Un `modelGroup` qui change d'un jour à l'autre donne
  la cause `UNKNOWN`.
- Une fiche sans offre que son modèle ne note pas reprend ses propres scores (`BatchService.scoreByModel`) : les batchs
  suivants ne la voient plus. `ratedWithoutOffers` reprend une fois celle qui porte encore une valeur de jumelle.
- Échec de la preuve ou de la seconde note : rien n'est indexé. Échec des jumelles : log, le batch continue.

## Sauvegarde produits

`BackupService.backupProducts()` écrit `products-backup-{N}.gz` dans `api.backup.data-backup-folder`, puis
`products-backup-manifest.json` (champ optionnel `sha256` : nom → empreinte) et enfin `products-backup.sha256` au
format `sha256sum` (`<hex>  <fichier>`, écrit atomiquement, en dernier, en `rw-r--r--` comme les `.gz` et le manifest pour rester lisible par le compte de tirage `backup-pull` : sa présence signale une génération complète).
Les empreintes sont calculées pendant l'écriture (`DigestOutputStream`), jamais en relisant les fichiers. Vérification :
`cd <dossier> && sha256sum -c products-backup.sha256`. Le health check signale `product_backup_checksum_missing` si le
manifest déclare des empreintes mais que le `.sha256` manque ; il ne recalcule rien.

Déclenchement : `checkProductsBackup()` (`@Scheduled`, `api.backup.products-backup-check-initial-delay` défaut `PT15M`,
`api.backup.products-backup-check-interval` défaut `PT1H`) lance `backupProducts()` si aucun export ne tourne et si
`products-backup-manifest.json` est absent, illisible ou plus ancien que `api.backup.products-backup-interval-hours`
(défaut 168). Un redémarrage de l'api ne repousse donc plus la sauvegarde. La décision est loguée en `info`.
`POST /backup/products/export` force toujours la sauvegarde. Elle tient `BatchRunningMarker` jusqu'à sa fin : un
déploiement diffère le redémarrage de l'api (GOU-5700). Le profil local ne lance rien (stub `LocalDevConfig`).
À la première vérification, si aucun export ne tourne, `.tmp/` est vidé (volume libéré logué) ; les fichiers publiés,
le manifest et le `.sha256` ne sont jamais touchés. Pas de reprise d'une sauvegarde interrompue.

## Agrégation des prix

`PriceAggregationService` : un fragment `InStock.OUTOFSTOCK` n'ajoute pas d'offre (#3468) et retire l'offre stockée de
sa ligne (même datasource et même URL, vue au plus tard à sa date), dans `offers` et `feedOffers`, sans toucher aux
historiques (GOU-4896) ; jamais par titre, que deux vendeurs d'une place de marché peuvent partager. L'état du stock de
l'offre est dans `AggregatedPrice.stockStatus` (`null` = lue avant GOU-4896, à lire comme inconnu) : un flux qui ne dit
rien du stock donne `UNKNOWN`, offre gardée ; de même une quantité négative (`-1`), refusée par `StockQuantityParser`
(GOU-4907). `PRESUMED` (GOU-5306, seulement avec `feed.indexation.presumed-stock` à `on`) : son flux dit `en stock` sur
toutes ses lignes ; l'offre est gardée et classée comme `INSTOCK`. Une offre expire
`ProductRepository.VALID_UNTIL_DURATION` (2 jours) après l'indexation de son fragment, ou plus tôt par lecture de son
flux quand `api.offer-expiry.by-feed-read` est `on` (GOU-4803, section dédiée). Une offre dont `expiresAt` est dans
le futur reste valable au-delà des 2 jours (GOU-5705, règle unique `OfferValidity` du module `model`, reprise par les
requêtes Elasticsearch sur `price.minPrice.expiresAt`). Dans l'api, cela ne vaut que si le registre des lignes de flux
saute des lignes (`feed.indexation.line-registry: on`, seul mode qui écrit `expiresAt`, GOU-5708) ; sinon les 2 jours
valent pour toute offre. Par couple (datasource, état),
on garde une offre, prise dans le dernier passage de flux du couple (en `dry-run` et `on`, l'offre courante de chaque
autre flux du couple va dans `price.feedOffers`, jamais affichée) : les offres vues à moins de
`PriceAggregationService.FEED_RUN_WINDOW` (12 h) de la plus récente. Parmi elles, le prix le plus bas (plusieurs
lignes d'un même flux, vendeurs), et à prix égal l'offre la plus récente : une offre renvoyée au même prix rafraîchit
sa date (GOU-1699). Une offre d'un passage antérieur est écartée même moins chère : une hausse de prix s'affiche au
passage suivant, au lieu d'être masquée par l'ancien prix bas jusqu'à son expiration. La fenêtre suppose des flux
indexés une fois par jour (`feed.indexation.cron`) ; elle doit rester sous l'intervalle entre deux passages d'une
datasource. Un flux relu entre deux passes n'ouvre pas de passage (GOU-5438, "Lecture hors passe" plus bas). Avant de retirer les offres expirées, on enregistre par état la date de la dernière offre vue
(`price.lastOfferSeen`, qui ne recule jamais). front-api s'en sert pour dater le dernier prix d'une fiche sans offre.
Une offre qui change d'état d'un passage à l'autre (neuf lu `REFURBISHED` au passage suivant) forme un nouveau couple :
l'offre du nouvel état s'ajoute tout de suite, l'ancienne reste servie jusqu'à son expiration, 2 jours après son dernier
passage. Historiques et tendances vont par groupe d'états (`ProductCondition.bucket()`) : neuf, ou occasion et
reconditionné ensemble. Un groupe qui n'a plus d'offre perd sa tendance (clé retirée de `price.trends`, comme pour une fiche
qui n'en a jamais eu), et son historique est quand même nettoyé : un prix par jour, sans prix à 0 ni entrée de plus
de 2 ans. Une entrée d'historique sans date ou sans prix (données anciennes) est écartée au lieu de faire échouer
l'agrégation (GOU-2277).

Chaque entrée d'historique porte la datasource de l'offre qui a donné le prix (`PriceHistory.datasourceName`,
GOU-3000) : l'historique garde le meilleur prix du jour tous marchands confondus, et ses lecteurs comparent un marchand
avec ses propres prix (variation dans `PriceTrend.of`, prix habituel du MCP dans `ProductViewMapper.usualPrice`). Une
entrée ne s'ajoute toujours qu'à un changement de prix : deux marchands au même prix s'échangent la meilleure offre
d'une agrégation à l'autre, une entrée par échange gonflerait l'historique. L'entrée du jour, rafraîchie, prend la
datasource de la meilleure offre courante. Les entrées enregistrées avant GOU-3000 restent sans datasource (`null` =
marchand inconnu), sans migration. `newPricehistory` et `occasionPricehistory` sont `enabled: false` dans le mapping :
la nouvelle clé n'est pas refusée par le `dynamic: strict` de la racine.

Historique par marchand (GOU-3211, `MerchantPriceHistory`) : `price.newMerchantPricehistory` et
`price.occasionMerchantPricehistory` gardent les prix de **chaque** marchand, meilleur prix ou non, pour qu'un
marchand affiché sans être le moins cher ait un prix habituel à lui. Une entrée (avec `datasourceName`) s'ajoute quand
le prix du marchand change, ou après `REMINDER_INTERVAL` (7 jours) à prix inchangé : un prix stable compte autant de
relevés que de semaines. Un marchand qui a une offre d'occasion et une offre reconditionnée n'a qu'un prix par passage
de flux, le plus bas des deux (GOU-4580). Une entrée par jour et par marchand (le dernier prix du jour remplace le précédent) ; une
offre pas plus récente que la dernière entrée n'ajoute rien (rejeu du balayage des prix expirés). Rétention : 2 ans et
les `MAX_ENTRIES_PER_MERCHANT` (60) dernières entrées par marchand. Seulement pour un produit qui a une verticale
(≈ 32 000 avec offre au 30/11, contre ≈ 80 millions sans verticale) ; un produit sans verticale garde la sienne telle
quelle (le balayage ne lit pas `vertical`). Les deux clés sont `enabled: false`, ajoutées au mapping par `putMapping`
au démarrage (`ProductIndexMappingRunner`), sans réindexation. `newPricehistory` reste le meilleur prix (tendance,
plus bas historique, graphe de la fiche).

Diagnostic en lecture seule des fiches qui ont perdu leurs offres : `scripts/diagnostics/stale_offers_report.py`
(`product <gtin>`, `lost --days N`).

### Recalcul des prix périmés entre deux agrégations (GOU-3099)

`PriceExpirySweepService`, désactivé par défaut. Une offre n'expire qu'à l'agrégation de la fiche : entre deux
agrégations, l'index peut garder un `price.minPrice`, un `offersCount` et des `price.conditions` périmés, jusqu'à
environ 4 jours. Le site et le MCP filtrent et trient alors sur un prix qui n'est plus proposé.

- **Sélection** : `lastChange` dans les 2 derniers jours (`VALID_UNTIL_DURATION`) ou `price.minPrice.expiresAt` futur
  sur un marché (fiche dont les lignes de flux sont sautées, GOU-5705), `offersCount` > 0 et
  `price.minPrice.timeStamp` de plus de 2 jours sur au moins un marché (`price.markets.<PAYS>` hors France).
  `expiresAt` ne compte que si le registre des lignes de flux saute des lignes (`feed.indexation.line-registry: on`,
  `OfferExpiryByFeedRead.honoursExpiresAt`, GOU-5708) : une meilleure offre dont `expiresAt` est futur n'est alors pas
  sélectionnée. Dans les autres modes il est ignoré, toute offre expire à 2 jours : c'est le retour arrière du registre.
  Le réglage `honour-expires-at` n'existe plus.
  Bornes fixées au début de la passe. Le tri commence par la meilleure
  offre la plus ancienne (`search_after`). La passe lit seulement `lastChange`, `price` et `offersCount`, par pages de
  `page-size`, et s'arrête à `max-products-per-pass` fiches. Les suivantes attendent la passe d'après.
- **Calcul** : celui de l'agrégation, `PriceAggregationService.refreshPrices` (tout `onProduct`), sans copie. Il retire
  les offres périmées, garde une offre par (datasource, état), puis calcule la meilleure offre, `offersCount`,
  l'historique, les tendances et les états. Si toutes les offres ont expiré : `offersCount = 0` et plus de `minPrice`.
- **Écriture** : un bulk de scripts painless par page, `retry_on_conflict` 3, sans refresh. Seuls `price` et
  `offersCount` sont remplacés ; `lastChange` ne bouge pas. Si le `lastChange` du document diffère de celui lu par la
  passe (ingestion ou batch passés entre-temps), le script ne fait rien (`noop`). Une fiche supprimée depuis la lecture
  compte aussi en `noop`. Une mise à jour en échec est reprise à la passe suivante. Un bulk refusé (Elasticsearch
  indisponible, 429) compte sa page en échec et termine la passe.
- **Journal** : une ligne par passe, `Expired price sweep: N selected, N updated, N noop, N failed in N ms`, en `INFO`
  (gardé en `INFO` par le `application.yml` du jar), ou en `WARN` avec le premier échec. Aucune ligne par fiche.

Propriétés `api.price-expiry-sweep.*` (`PriceExpirySweepProperties`) :

| Propriété | Défaut | Rôle |
|---|---|---|
| `enabled` | `false` | sans `true`, aucun bean n'est créé et rien n'est écrit |
| `interval` | `PT30M` | délai entre la fin d'une passe et le début de la suivante |
| `initial-delay` | `PT10M` | délai avant la première passe après le démarrage |
| `page-size` | `500` | fiches lues et mises à jour par page |
| `max-products-per-pass` | `20000` | plafond de fiches par passe |

Activé en bêta (GOU-3114) par `application-beta.yml`, chargé avec le profil `beta` que `jvm-launch.sh`
(open4goods-config) pose en bêta (`spring.profiles.active=nudger,beta`), puis en prod (GOU-3125) par
`application-prod.yml`. `PriceExpirySweepProfilesTest` démarre Spring avec ces profils et vérifie `true` en bêta et en
prod.

**Limite connue** : une offre périmée qui n'est pas la meilleure n'est pas sélectionnée. Elle reste dans `price.offers`
et dans `offersCount` jusqu'à la prochaine agrégation : il n'y a pas de `price.oldestOfferAt` (option C1 de GOU-2987,
non retenue). `get_category_stats` n'est pas modifié.

`PriceExpirySweepServiceIT` (Testcontainers, job de PR "Integration tests") se lance avec la commande de sa Javadoc.
Il couvre la meilleure offre périmée remplacée par une offre fraîche plus chère, la fiche dont toutes les offres ont
expiré, le `noop` d'une fiche agrégée entre la lecture et l'écriture, et les fiches saines ou mortes non sélectionnées.

## Plafond d'images par source (GOU-5019)

`resource-completion-config.max-images-per-source` (défaut 50, minimum 1) borne les images qu'une source
(`datasourceName`) garde sur une fiche. Une image pèse 6 à 7 Ko dans l'index, presque tout pour son `embedding`.
Règle dans `SourceImageCap`, appliquée en deux temps :

- **Complétion** (`ResourceCompletionService`), une fois tailles et groupes connus : au-dessus du plafond, la source garde
  exactement ce plafond. Ordre : la couverture en place, les images `PRIMARY` (dans `tags` ou `hardTags`) et celles des modèles d'URL, la meilleure
  de chaque groupe (la plus grande, puis la plus récente), puis les suivantes en commençant par le groupe principal. Le
  surplus est retiré de la fiche. Une fiche au-dessus du plafond est reprise par `shouldProcess`, même sans image
  nouvelle.
- **Ingestion** (`MediaAggregationService`) : une source déjà au plafond en images analysées n'en reçoit plus. Une URL écartée
  n'est donc ni rajoutée, ni téléchargée, ni analysée de nouveau, sans liste des URL écartées. En contrepartie, une source pleine
  ne reçoit plus d'image nouvelle tant qu'une place ne se libère pas. Sous le plafond, tout le fragment entre et la
  complétion choisit. Exception : si une complétion évince ensuite une image de cette source (doublon `md5` par exemple), une
  place se libère et le fragment suivant entre en entier, puis est trié de nouveau. Une image marquée `PRIMARY` entre
  aussi dans une source pleine tant que celle-ci n'en a aucune, puis le tri ramène au plafond ; au-delà, une source qui marque
  toutes ses images ou change l'URL de la principale ferait tout recalculer à chaque passage. Les images jamais téléchargées (fiche sans verticale ou sans offre) cèdent la place à celles du dernier
  fragment.

Une fiche avec une source au plafond garde sa couverture en place ; seule une image `PRIMARY` dans `hardTags`, le champ que
lit l'élection, remplace une couverture qui ne l'est pas. Ne sont ni comptés ni retirés : les ressources sans source, les PDF
et vidéos reconnus (type après téléchargement, extension de l'URL avant) et les documents déclarés par leur source
(`MANUAL`, `LEAFLET`, fiches et étiquettes, dans `tags` ou `hardTags`). Un document sans extension ni marque passe pour une
image avant son téléchargement : une source pleine ne l'apporte donc pas. Aucun fichier n'est supprimé du
disque, mais ceux des images retirées ne sont plus référencés : le nettoyage ci-dessous les classe orphelins.

### Même image Awin sous un autre `feedId` (GOU-5712)

Awin sert le même fichier quel que soit `feedId`, qui change d'une lecture du flux à l'autre. `ImageIdentity.key` donne donc
l'identité d'une image : pour l'hôte `images2.productserve.com` seulement, l'adresse sans `feedId`, `k` compris ; ailleurs,
l'adresse telle quelle. `Resource.equals` compare toujours l'adresse entière.

- **Ingestion** : une image déjà tenue par la même source sous la même clé reçoit les étiquettes du fragment, rien n'est
  ajouté. L'adresse en place reste, jamais la plus récente : `cacheKey`, l'adresse publique et la couverture en dépendent.
- **Copies déjà en place** (`ImageIdentity.dropDuplicates`) : une seule reste par clé et par source. Ordre : la couverture,
  une image analysée, une image avec embedding, une image `PRIMARY`, la plus ancienne. Une image analysée passe avant une
  `PRIMARY` jamais téléchargée : une source au plafond retirerait ensuite celle-ci, et l'image serait perdue. Une image
  sans embedding resterait seule dans son groupe, car une image déjà traitée n'est pas réanalysée. La marque `PRIMARY` d'une
  copie retirée passe à celle qui reste, dans le même champ (`tags` ou `hardTags`), jusqu'au fragment suivant, qui fixe les
  étiquettes. Les ressources sans source ou écartées (`evicted`) ne sont pas touchées.
- **Où** : au début de la complétion, qui précède l'agrégation dans le batch, puis dans `MediaAggregationService` à chaque
  fragment et à chaque `onProduct`, le seul passage des fiches sans offre ou hors catégorie. Une mise à jour partielle
  n'écrit pas les images. Pas de rattrapage en masse.
- **Couverture** : la complétion qui retire des copies garde la couverture en place, y compris entre deux fichiers
  identiques. Cette garde vaut pour cette passe seulement. Sous le plafond, la complétion suivante élit la couverture sur
  les groupes sans ces copies et peut en changer. Il en va de même quand le flux a retiré les copies, ou l'agrégation du
  batch après une complétion sautée (`shouldProcess` faux : copies toutes analysées et groupées), et quand le retrait a
  ramené la source sous le plafond.

## Lire, choisir, puis analyser les images (GOU-5526)

`ResourceCompletionService.processProduct` traite une fiche en trois temps :

1. **Lire** chaque ressource à traiter : fichier (cache ou téléchargement), taille, MD5, type MIME et, pour une image,
   ses dimensions (`buildImageInfo`, reprises d'un fichier identique déjà connu ou lu dans la passe). PDF et vidéos sont
   traités en entier ici, comme avant. Une ressource en échec (téléchargement, fichier vide, taille dépassée, MIME
   refusé, image illisible) est écartée à ce stade : elle n'élimine pas sa jumelle valide.
2. **Choisir** (`filterRetainedResources`, règles inchangées) : exclusions MD5, doublons MD5, images trop petites.
   Entre deux fichiers identiques, le gagnant reste le même qu'avant : la couverture en place puis l'image déclarée
   principale quand une source est au plafond, sinon le premier dans l'ordre du `HashSet`, souvent l'URL que le flux
   vient de rajouter. Une image de marque passe toujours après les autres (GOU-5536).
3. **Analyser** (`analyseImage` : empreinte visuelle, texte ajouté, embedding) seulement les images lues dans la passe
   et choisies. Si une image identique (même MD5) de la fiche a déjà une analyse exploitable (dimensions et embedding),
   le gagnant en reçoit une copie séparée (`ImageInfo` neuf, embedding recopié, `consistencyScore` recalculé ensuite) ;
   un `addedText` absent reste absent, le rattrapage image-text le remplit. Avec `overrideResources`, rien n'est
   repris : une analyse par contenu dans la passe.

Le flux du soir rajoute l'URL écartée comme doublon ; elle est relue (MD5) puis écartée avant l'analyse, ou reçoit
l'analyse de sa jumelle si elle passe devant. La ligne `Completion of vertical ...` de `batch-timings.log` se termine par
`Image outcomes:` : images analysées, analyses recopiées d'un fichier identique, doublons écartés avant l'analyse,
images trop petites écartées avant l'analyse, pour la verticale seule (différence des compteurs entre début et fin).

## Nettoyage des ressources orphelines

`POST /batch/clean-resources?mode=DRY_RUN|MOVE|DELETE` répond `202` immédiatement et exécute le balayage en tâche de
fond (un seul à la fois ; un second appel pendant un run renvoie l'état courant), en tenant `BatchRunningMarker` (GOU-5700). `GET /batch/clean-resources` donne
l'état (`IDLE`, `RUNNING`, `COMPLETED` avec le rapport, `FAILED`). Les clés actives sont stockées par empreinte 64 bits
dans un `long[]` trié (`ActiveKeySet`, ~8 o/clé) : une collision ne peut que conserver un fichier, jamais classer un
fichier référencé comme orphelin. Si le tas ne suffit pas, le run s'abandonne (`aborted`, aucun fichier touché).

## Purge d'une datasource retirée

`POST /batch/purge-datasource?datasource=<nom>&scope=OFFERS|ALL&dryRun=true|false` (GOU-1592, GOU-2101,
`DatasourcePurgeService`) retire de l'index produit les données d'une datasource, selon le `scope` :

- `OFFERS` (défaut, le moins destructif, GOU-2101) : seulement les offres `price.offers` dont `datasourceName` vaut
  `<nom>`. Les données de fiche de la datasource (sources d'attributs, description, catégories, alias de marque,
  clé de `datasourceCodes`) restent : elles sont vraies, et les retirer ferait perdre attributs et verticales. Lecture
  limitée à `price`, `offersCount` et au GTIN référentiel ; écriture par mise à jour partielle
  (`ProductRepository#bulkUpdateDocument`, champs `price` et `offersCount`) : ni les embeddings ni les autres champs
  ne sont relus ou réécrits.
- `ALL` (comportement GOU-1592) : les offres, puis `Product.removeDatasourceData` (clé de `datasourceCodes`, alias de
  marque, catégorie, description, sources d'attributs ; une catégorie encore portée par une autre datasource reste).
  Lecture et écriture (`store`) du produit complet, embeddings compris.

Dans les deux cas, meilleure offre (`price.minPrice`), `offersCount` et `price.conditions` sont recalculés sur les
offres restantes, sans filtre de fraîcheur, y compris quand seul `minPrice` pointait encore vers la datasource : les
offres des autres datasources ne sont jamais retirées. Historique et tendances de prix ne sont pas touchés. La purge
retire les offres dans tous les marchés (GOU-4375).

- `<nom>` est le `name` du YAML de la datasource (valeur exacte de `datasourceName` et des clés de
  `datasourceCodes`), pas le nom du fichier : `rakuten.com` pour `rakuten.com-csv.yml`. `Rakuten FR` est une autre
  datasource.
- `dryRun=true` par défaut : compte produits et offres touchés, donne jusqu'à 20 GTIN d'exemple, n'écrit rien.
- Parcours complet par scroll (pages de `FULL_PRODUCT_PAGE_SIZE`), écriture par bulks de 200. Un produit sans donnée
  de la datasource dans le `scope` n'est jamais réécrit : un second passage ne touche rien. Un bulk en échec est
  compté dans `failedProducts` (documents en échec seulement, par exemple un produit supprimé depuis sa lecture) et
  n'est pas rejoué. À lancer hors de la fenêtre du batch nocturne : un prix mis à jour pendant le run peut être
  recouvert par la version lue par le scroll.
- Asynchrone (un seul run à la fois) : réponse `202` ; `GET /batch/purge-datasource` donne l'état (`IDLE`,
  `RUNNING` avec les compteurs du dernier palier, `COMPLETED` avec le rapport `scope`, `scannedProducts`,
  `touchedProducts`, `removedOffers`, `savedProducts`, `failedProducts`, `sampleGtins`, `FAILED` avec `error`, ou
  `INTERRUPTED`). Statut et rapport portent le `scope` ; un fichier d'état écrit avant GOU-2101 est relu en `ALL`.
- Progression (GOU-1815) : un palier tous les `datasource-purge-progress-interval` produits lus (défaut 50 000) et au
  moins toutes les 5 minutes. Chaque palier écrit une ligne `Purge of datasource <nom> (scope=..., dryRun=...): N
  products scanned, ... touched, ... offers removed, ... saved, ... failed, sample GTINs [...]` dans `nohup-api.log`
  (le `application.yml` du jar garde `DatasourcePurgeService` en `INFO` alors que la config bêta/prod met
  `org.open4goods` en `warn`).
- Rapport persistant : l'état est écrit en JSON au lancement, à chaque palier puis à la fin, dans
  `datasource-purge-status-file` (défaut `<root-folder>/batch-reports/datasource-purge-status.json`, soit
  `/opt/open4goods/batch-reports/datasource-purge-status.json` en bêta et en prod), par fichier temporaire
  `.tmp` renommé. Il se lit sans l'api : `cat` du fichier.
- `INTERRUPTED` : au démarrage, l'api relit ce fichier ; un run resté `RUNNING` (api arrêtée ou redéployée pendant
  le run) devient `INTERRUPTED`, avec les compteurs et `sampleGtins` de son dernier palier (`lastProgressAt`) et sans
  `finishedAt`. Le run n'est pas repris : un nouveau `POST` relance un run complet depuis le début. `COMPLETED` et
  `FAILED` restent lisibles après redémarrage.

Appel Ops (clé `admin-key`, secret `O4G_INTERNAL_API_KEY`, brute dans l'en-tête `Authorization`), dry run (scope
`OFFERS` par défaut), état, puis run réel une fois le rapport du dry run vérifié :

```bash
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/purge-datasource?datasource=rakuten.com"
curl -H "Authorization: $O4G_INTERNAL_API_KEY" https://api.nudger.fr/batch/purge-datasource
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/purge-datasource?datasource=rakuten.com&scope=OFFERS&dryRun=false"
```

## Projection des sources de référence (GOU-3308)

`services/reference/ReferenceProjectionService` projette sur les produits existants les enregistrements des sources
de `services/reference-datasets` (P0-5, P0-10 ; contrat :
[docs/datasources/integration/README.md](../docs/datasources/integration/README.md) section 3.2). Un passage :

- télécharge les fichiers du provider dans `<root-folder>/.work/reference-datasets/<id>/`, lit la source en flux et
  la compare à l'instantané `<root-folder>/reference-datasets/<id>.json` ; `min-rows-ratio` arrête le passage avant
  toute écriture. Un enregistrement inchangé déjà projeté n'est ni lu ni écrit. Le hash de contenu porte la version
  de la méthode de projection (`ReferenceSnapshotService.PROJECTION_VERSION`) : l'incrémenter fait reprojeter tous
  les enregistrements au passage suivant, sans geste manuel ;
- rattache les autres par `ReferenceMatcher.matchGtin` (`multiGetForAggregation` par lots de 500), puis, avec
  `match: GTIN_THEN_BRAND_MODEL`, les enregistrements sans GTIN par `matchBrandModel` sur les produits de leur
  verticale. Un produit déjà rattaché à un autre enregistrement actif de la source est refusé (ambigu) ;
- avec `match: FAMILY` (P0-12, TCO Certified, GOU-4168), relit **tous** les enregistrements à chaque passage, car la
  valeur d'un produit dépend de tous ceux de sa famille : `matchFamily` sur les produits de la verticale de
  l'enregistrement (`exportAllInVerticalsAdaptive`, champs `FAMILY_FIELDS`), la marque d'un enregistrement qui ne nomme
  aucune règle étant lue dans ses modèles comme le fait le rapport de couverture (`ThinkPad`). Un produit relié par
  plusieurs enregistrements ne garde que ceux que son code complet départage (`ReferenceMatcher.decidingRecords`,
  GOU-4181 : un `X1605VAP` garde la ligne ENERGY STAR `X1605VAP`, un `X1605VA` ou un `X1605V` les garde toutes), puis
  prend le premier selon `familyPrecedence()` du provider (TCO : actif, puis génération la
  plus haute, puis le plus récent) ; à égalité avec des attributs différents, il n'a pas de valeur (conflit compté).
  Seul un produit dont l'enregistrement retenu ou son contenu a changé est réécrit, avec la portée `FAMILY` dans
  `SourceAttribution` ; un produit qui porte la source sans plus être retenu est retiré ;
- avec `match: FAMILY` et une entrée `eprel-model.<verticale>` (GOU-5621, TCO Certified des moniteurs), rapproche
  cette verticale **par modèle exact** au lieu de la famille (`EprelModelMatcher`) : la référence EPREL du produit
  (`EPREL_MODEL_FIELDS`), sans la marque en tête ni les noms de gamme, contre le nom entier et les noms entre
  parenthèses de chaque enregistrement. Nom égal : l'enregistrement retenu par `familyPrecedence()` (`MATCHED_EPREL_MODEL`,
  portée `SKU`). Nom proche (inclusion, joker `*`) : rien (`nearModels`). Aucun nom égal ni proche, mise sur le marché
  EPREL l'année `absent-from-year` ou après : l'enregistrement d'absence du provider (`absenceRecord`, portée `SKU`,
  compté `notCertified`) ; date absente ou plus ancienne : rien ;
- retire du produit la contribution précédente de la source (`removeDatasourceData`), pour qu'un attribut que
  l'enregistrement n'émet plus ne garde pas sa valeur périmée face à une autre source (GOU-4166), puis construit un
  `DataFragment` synthétique (`datasourceName = <id>`, `referentielData = true`, GTIN du produit et
  attributs de l'enregistrement, images pour une marque, rien d'autre : ni prix, ni catégorie, ni nom), l'agrège par la chaîne standard,
  écrit `sourceAttributions.<id>` et la clé `<id>` de `datasourceCodes` (donc `sources`) ;
- retire, pour un enregistrement disparu ou `ENDED`, les données de la source du produit qui le porte
  (`exportAllWithSource`, puis `removeDatasourceData` et `onProduct`) ;
- écrit sous `datasourceName()` du provider, égal à son `id()` par défaut. Les marques (`brand-<marque>`, GOU-5535)
  partagent `manufacturer`, avec l'identifiant `<marque>:<référence>` : instantané, rapport, drapeau et cron restent par
  marque. Un produit qui porte déjà l'enregistrement d'une autre marque est ambigu et n'est pas écrit ; un retrait ne
  touche que les enregistrements de la marque (`owns`) ;
- pour une marque désactivée qui a un instantané, ne lit pas le magasin et retire ses valeurs au cron habituel
  (`sourcesToRetract`, `retractsWhenDisabled`). Le magasin reste, les enregistrements repassent en attente
  et la réactivation les restaure sans relire le site. L'instantané n'est supprimé qu'une fois les fiches relues sans la
  marque ; d'ici là, chaque passage recommence. Un registre désactivé, lui, reste refusé et garde ses valeurs ;
- met en file d'indexation complète par pages de 500, après avoir repris l'état d'offre temps réel plus récent que la
  lecture (règle de `BatchOfferMerger` sans offre de batch, GOU-1709). Même fenêtre restante que le batch : à lancer
  hors du batch de 13 h (crons 04:30 et 04:45).

Refus : `projection` autre que `ENRICH_EXISTING` (P0-11), liste `project` sans `attributes`, `resources` hors des sites de marques et passage avec écriture
d'une source non activée arrêtent le passage avant toute lecture. Un produit inconnu laisse l'enregistrement `PENDING`, retenté au passage suivant. Rapport par
passage (`ReferenceProjectionReport`) : compteurs d'import, inchangés, rattachés par GTIN, par marque/modèle et par
famille, devancés par un autre enregistrement de la famille (`OUTRANKED`), rattachés par modèle EPREL (`MATCHED_EPREL_MODEL`), non certifiés (`notCertified`), modèles proches sans valeur (`nearModels`), conflits de famille, ambigus, conflits de catégorie, en attente (total et par verticale), verticale incohérente (rattaché par GTIN alors
qu'un seul côté, source ou produit, a une verticale : projeté et compté), terminés, produits retirés, produits
modifiés, durée ; une ligne `WARN` par passage.

Passages un par un, sur un seul thread (deux sources enrichissent les mêmes produits). `ReferenceDatasetScheduler`
planifie les sources `enabled` qui ont un `cron`. Endpoints (clé admin, comme `BatchController`) :
`POST /reference-datasets/{id}/project?dryRun=true` (202 ; `dryRun=false` exige une source activée, 400 sinon ; 409
si un passage de la source est déjà en file ou en cours) et `GET /reference-datasets` (réglages, état, 5 derniers
rapports en mémoire ; en bêta et en prod, lisible sans détenir la clé par le workflow `referenceDatasetsSnapshot.yml`,
voir `docs/operations/reference-datasets-snapshot.md`). Configuration : bloc `reference-datasets` de `application.yml`, les sources à
`enabled: false` (`tco-certified` et `energy-star-computers` : `match: FAMILY`, le lundi à 05:15 et 05:30 ;
`tco-certified` activée en bêta, GOU-4170, puis en prod, GOU-5598 ; `energy-star-computers` en bêta seulement pour son
contrôle QA, GOU-4171, `enabled: false` explicite en prod) ; `application-beta.yml` les active en bêta (GOU-3309), puis `application-prod.yml` en prod (GOU-3710),
vérifié par `ReferenceDatasetsProfilesTest` (classpath seulement : il ne voit pas le dépôt de config). Preuve :
`ReferenceProjectionServiceTest`, `ReferenceProjectionFamilyTest` (paire G9/G10, source désactivée), `ReferenceProjectionEnergyStarTest` (famille
`X1605V`/`X1605VAP`, source désactivée),
`ReferenceProjectionServiceIT` (projection, retrait, puis réécriture par le batch de la verticale avec la chaîne
standard complète, GOU-3419 ; projection par famille, GOU-4168 et GOU-4181).

Retour arrière en prod (GOU-3907) :

- le dépôt de config prime : `configs/prod/api/application-active.yml` (open4goods-config) l'emporte sur
  `application-prod.yml` ;
- arrêter les passages sans release : `reference-datasets.<source>.enabled: false` dans ce fichier du dépôt de config,
  puis redémarrage de l'api. Les valeurs déjà projetées restent sur les produits ;
- retirer les valeurs déjà projetées : `POST /batch/purge-datasource?datasource=<source>&scope=ALL`, en dry run
  d'abord (voir "Purge d'une datasource retirée"). `Product.removeDatasourceData` retire les sources d'attributs, la
  clé de `datasourceCodes` et `sourceAttributions.<source>`. C'est une suppression en prod : approbation board avant le
  run réel. Sans arrêt préalable des passages, le passage suivant reprojette la source.

### Clé de famille des portables (P0-12, GOU-3858)

`ModelFamilyResolver` tire une clé de famille de la marque, du modèle et des titres d'une fiche, ou du modèle d'un
registre (ENERGY STAR, EPEAT, TCO), avec la même normalisation des deux côtés. Une règle par marque dans
`ModelFamilyRules` : ASUS `X1605VA`, `TUF` lu `FA` devant une lettre de processeur AMD, `FX` devant une lettre Intel ;
HP, Dell, Lenovo : série, numéro, variante, génération et plateforme (`THINKBOOK 16 G7 QOY`), à travers la taille des
noms HP G9+ ; MSI, Thomson, Medion ; Samsung, code complet sans suffixe pays (`NP764BJG` pour `NP764BJG-KG1FR`) ; Acer,
code, modèle, génération et édition TCO (`TMP216 71 G3 TCO`, `A14 52M`, GOU-4312). Le modèle réglementaire (`HSN-Q38C-4`, `P192G`) reste à part. Apple, marque
générique, textes vides, plateforme écrite mais non lue : un `Outcome` explicite, jamais d'exception. L'appariement
passe par `ModelFamilyResolver.compatible` : préfixe sur un code (`FA608` et `FA608UP`), égalité sur une clé de
plusieurs mots (`THINKPAD T14` ne va ni avec `THINKPAD T14 GEN 3` ni avec `THINKPAD T14S`). Entre les titres d'une
même fiche seulement, une clé complétée mot à mot par une autre (`ELITEBOOK 840`, `ELITEBOOK 840 G6`) lui donne ses
voix. Le `E` des anciennes Latitude reste dans la clé. Pour le lien (GOU-3860) : `compatible` exige une lettre après
le préfixe (`S410` ne va pas avec `S4100VA`), `variants` donne les mots de variante que la clé laisse (processeur
des ThinkPad et des ZBook à taille, taille des séries HP à un chiffre), `processorKnown` refuse un processeur inconnu
ou contradictoire (un nom sans processeur n'est pas lu Intel), règle HP : seule la première vague de l'OMEN Transcend 14 a une clé (`14 FB`, titre `OMEN 14-fb0xxx` ou texte entier `14t-fb`, GOU-4326), `14-fb1xxx` (vague 2025, plateforme `14-ga` côté ENERGY STAR) et les autres gammes grand public n'en ont pas ; `resolveDeclared` ne lit que la règle de la marque
déclarée, sans emprunt de marqueurs. Preuve : `ModelFamilyResolverTest` sur les 2 x 50 portables de GOU-3273
(`src/test/resources/model-family/`).

`ReferenceMatcher.matchFamily` (GOU-3860) relie un enregistrement de registre à tous les produits d'une population
(`familyPopulation`) : marque déclarée lue par sa propre règle, clé `compatible`, code de fiche sans lettre de
processeur relié au même code seulement, mêmes `variants` des deux côtés (seule tolérance, GOU-4326 : pour une clé de série HP, la taille que donne l'enregistrement et que les titres du produit n'écrivent pas après la génération est acceptée si ces titres écrivent exactement cette taille avec son unité, `14"`, décimales comprises, hors titres d'accessoire ; aucune taille déduite, et en cas de valeurs différentes l'enregistrement de la taille écrite décide), processeur de l'enregistrement connu
(`processorKnown`). `matchFamilies` garde la valeur commune des enregistrements d'un produit ; entre valeurs
différentes, le code complet du produit départage (`decidingRecords` : l'enregistrement de même clé, quand les autres ont
une clé plus courte ; `X1605VAP` prend sa ligne, `X1605VA` rien, GOU-4169), sinon le conflit est listé ;
une règle `listed` (Samsung, Acer, GOU-4312) lit un enregistrement dont une valeur liste des modèles séparés par des
virgules (TCO `NP760XJG, ..., NP764BJG`) modèle par modèle (`ModelFamilyResolver.listedModels`) : il relie les produits de
chacun, et les autres règles gardent le premier code d'une valeur ; un enregistrement qui nomme un type machine Lenovo
(`21U2`, lu aussi au début d'une référence `21U2002SFR` ; ni `20GB` ni `21H2`) ne relie pas un produit d'un autre type
de sa clé (`21T9` est aussi un `THINKPAD E14 GEN 7`), un produit sans type reste relié (GOU-4327,
`ReferenceProjectionMachineTypeTest`) ; il refuse un identifiant d'enregistrement en double et ignore un enregistrement sans valeur. Rien n'est écrit sur
`Product` : la projection lève une exception sur `MATCHED_FAMILY` tant que la portée famille n'est pas projetée.
Preuve : `ReferenceMatcherFamilyTest`.

Briques du rapport de couverture (GOU-3861, partie A ; le rapport et son endpoint suivent). `LaptopRegistry` lit un
fichier de registre (tableau JSON, lu en flux) en `FamilyRecord`, un par identifiant (doublons comptés), sans rien
écrire. Les règles par registre :

- TCO (`certificates.json`) : certificats `N`, `model_name` gardé entier, plus `sales_name`. La marque est le premier
  mot du nom commercial s'il nomme une règle, sinon celle des séries citées. La valeur est la génération.
- ENERGY STAR (JSON Socrata de `rxdj-2c88`) : les 4 types portables, `model_name`, `model_number` et
  `processor_brand`. La valeur est la TEC.
- EPEAT (mesure interne seulement) : enregistrements de type notebook, `mfr` et `name`. La valeur est le tier et
  Climate+. La forme est supposée.

`ReferenceMatcher.productFamily` donne la clé d'une fiche ou son issue ; `familyPopulation` s'en sert.
`matchFamilies` accepte un observateur du lien de chaque enregistrement. Preuve : `LaptopRegistryTest`.

### Rapport de couverture des registres portables (GOU-3861)

`POST /reference-datasets/laptop-coverage` (clé admin) lance le rapport : 202, ou 409 si un run tourne.
`GET /reference-datasets/laptop-coverage` donne `running` et le dernier rapport, gardé en mémoire jusqu'au
redémarrage. Le workflow `referenceDatasetsSnapshot.yml` ne lit que `GET /reference-datasets` et
`GET /feeds/line-registry` (entrée `route`) : il ne publie pas ce rapport.

- **Population** : fiches de la verticale `laptop` (masquée, GOU-3834 ; son batch classe le stock des catégories
  marchandes, GOU-3413) avec `offersCount > 0`. Le repli par catégories prévu par la carte n'est pas codé : la
  verticale existe. Aucune fiche lue (`productsRead == 0`, aucun batch `laptop` sur l'index) pose `error` ; les
  registres ne sont alors pas lus.
- **Fichiers**, déposés par Ops dans `<root-folder>/reference-datasets/laptop-coverage/` avant le run (noms fixés par
  `LaptopRegistry`). Un fichier absent donne un registre `present: false`.
  - `tco-certificates.json` : copie de `https://tcocertified.com/product-finder-app/storage/certificates.json`.
  - `energy-star-computers.json` : `https://data.energystar.gov/resource/rxdj-2c88.json?$limit=50000` (sans
    `$limit`, Socrata rend 1 000 lignes).
  - `epeat-registry.json`, pour la mesure interne seulement, retiré après le run. Source : index Algolia `prod_Product_Combined_Registry` du product finder EPEAT (plan 16 § 2 :
    identifiant d'application et clé de recherche publique dans le composant `app-algolia-search` de la page).
    Contenu : un tableau JSON des résultats (`hits`) bruts. Champs lus : `productId` (sinon `objectID`), `name`,
    `mfr`, `type` (gardé s'il contient `notebook`), `tier`, `climate`. Algolia rend 1 000 résultats au plus par
    requête : l'extraction se découpe par filtres (fabricant, statut, année d'enregistrement) jusqu'à ce que chaque
    requête en rende moins de 1 000, puis les tableaux se concatènent. Le plan 16 tient ce découpage pour **non
    vérifié** à l'échelle. Volume attendu : environ 34 453 portables (12 662 actifs, 21 791 archivés) ; `records`
    nettement plus bas signale une extraction incomplète. Un `productId` répété (une ligne par pays) compte en
    `duplicates` : la première ligne est gardée, son tier peut venir d'un autre pays que la France, ce qui ne touche
    que les conflits.
- **Comptes par registre** : lignes, enregistrements portables, doublons, sans valeur, enregistrements qui relient,
  enregistrements ambigus, fiches reliées, conflits. S'y ajoutent 20 liens tirés au hasard (graine 3861), sans valeur
  de registre. Un lien EPEAT ne garde que l'identifiant EPEAT, la fiche et son titre : le contrôle se fait sur le site
  du registre. `linkedByAny` compte les fiches reliées par au moins un registre.
- **Comptes par marque** (celle de la règle qui lit la clé, sinon la marque du catalogue) : fiches, avec clé, clé
  ambiguë, reliées par au moins un registre, clé sans lien. Par registre présent : reliées, conflits, enregistrements
  ambigus, clé sans lien (`keyWithoutLink`). Un ThinkPad TCO sans processeur ne relie rien (`processorKnown`,
  GOU-3860) : la couverture TCO des ThinkPad reste basse, c'est un résultat de mesure.
- **Lecture des comptes** : une fiche reliée l'est par un lien, pas par sa clé seule. Un conflit (famille certifiée
  G9 puis G10, deux lignes de TEC) ne donne pas de valeur. La règle de choix est celle du lot du registre (plan 17
  pour TCO).
- **Durée et charge ES** : une seule lecture, point in time et `search_after` sur `laptop`, par pages de 500 fiches
  réduites à 6 champs (`LaptopCoverageService.FIELDS`). Au-delà du tampon de 100 Mo, la page est divisée par deux
  (`pageReductions`, `skippedProducts`). Aucun comptage, aucune agrégation, aucune écriture : ni produit, ni
  instantané, ni file d'indexation. Les registres sont lus depuis le disque, sans appel réseau. Le rapport donne
  `readMs` (lecture ES) et `matchMs` (registres et liens) ; la durée réelle se mesure au premier run en bêta. Un seul
  run à la fois, sur son propre thread ; une exception ou une `Error` finit dans `error`.
- **Mémoire** : une entrée par fiche avec clé (identifiant, clé, variantes, un titre), plus les enregistrements des
  registres (environ 35 000 pour EPEAT), libérés en fin de run.
- **Marques** : chaque marque est résolue une fois par run (`BrandService.resolve` et les alias de `laptop`). Les
  marques des registres inconnues du référentiel passent dans le compteur des marques manquées de `BrandService`
  (`/brands/suggestions`), en mémoire seulement, comme pour un `dryRun`.

Preuves : `LaptopCoverageServiceTest` (fixtures, dépôt simulé : une lecture et aucun autre appel, dossier inchangé ;
registre absent ; population vide ; second run refusé), `ReferenceDatasetControllerLaptopCoverageTest` (202, 409,
état) et `ProductRepositoryAdaptiveExportIT` (la projection garde ce que lit la clé, sur un vrai Elasticsearch).

## Lecture des sites des marques (GOU-5534)

`services/brandsites/BrandSiteSessionService` lance les sessions de lecture de `services/brand-sites` (ADR 0028), dans
l'api et hors du batch, une à la fois sur un seul fil : un cron par marque activée (`brand-sites.<marque>.cron`) et,
deux minutes après le démarrage, la reprise d'une session coupée par un arrêt de l'api. Le magasin est
`<root-folder>/brand-sites/<marque>/` ; une session ne change aucune fiche.

`BrandSiteReferenceProvider` (GOU-5535), un par fichier de marque, lit ce magasin pour `ReferenceProjectionService` :
pages prouvées par leur GTIN (une page disparue garde ses valeurs), libellés listés seulement, attribut absent de la
verticale écarté, valeur illisible ou hors des bornes de la verticale ou de la marque (`ranges`) comptée en rejet.
Réglages `reference-datasets.brand-<marque>.*`, `enabled: false` par défaut et en production, `true` en bêta, crons
11:00 et 11:30, après les sessions de 8 h et avant le batch de 13 h.

- Drapeau `brand-sites.<marque>.enabled` : `false` par défaut et en production, `true` en bêta. Une marque désactivée
  n'est jamais lue, même à la main.
- `POST /brand-sites/{marque}/read` (202 ; 400 si la marque est désactivée ; 409 si une session est déjà en file ou en
  cours), `POST /brand-sites/{marque}/enable` (lève la suspension après vérification par une personne) et
  `GET /brand-sites` (réglages, état, dernier rapport). Rôle `ADMIN`.
- Chaque session écrit `_report.json` et la ligne `Brand site session: ...` dans le journal de l'api.

### Images des marques (GOU-5536)

`reference-datasets.brand-<marque>.project: [attributes, resources]`, en bêta seulement, ajoute à une fiche jusqu'à six
images de la page de la marque. Désactiver la marque les retire au passage suivant. Retirer `resources` aussi, sauf si
plus de 20 % des pages retenues ne donnaient que des images : `min-rows-ratio` arrête alors le passage, et le rapport le
dit. Si la couverture part avec elles, la complétion des images en élit une autre au batch suivant ; une fiche sans offre
en cours n'est pas complétée et reste sans couverture.

- **Téléchargement** : par la session de lecture, jamais par le batch, sur les `image-hosts` du fichier de la marque.
  `BrandImageCache` donne au lecteur les pages voulues (rattachées à un produit dans l'instantané de la source, ou
  absentes de lui) et le fichier du cache des ressources. Il faut donc un premier passage de projection : les images
  arrivent sur les fiches le lendemain de la première lecture.
- **Projection** : `ReferenceRecord.images` ne porte que les images dont le fichier est en cache. Une image encore listée
  garde son analyse et reste couverture (`Product.removeDatasourceData` avec les adresses gardées). Les images des
  autres sources ne partent jamais par cette méthode, ni à la purge ni avec EPREL. Une adresse qu'une autre source envoie,
  avant ou après la marque, est à cette source (`MediaAggregationService`). Jamais `PRIMARY` ; le rang dans la page est
  le tag `brand-image-<rang>`.
- **Complétion** (`ResourceCompletionService`) : une image de marque sans fichier est écartée sans requête. Entre deux
  fichiers identiques, celui de l'autre source reste. Une image dont le fichier disparaît entre la projection et le
  batch ne revient sur la fiche que si l'enregistrement de la page change. Sur une fiche qui avait des images de marque,
  même toutes écartées, la couverture en place reste si son `addedText` ne vaut pas `true` (sauf arrivée d'une image
  `PRIMARY`) ; sinon elle est élue sans les images de marque. La première
  image de marque dont `addedText` vaut `false` ne la remplace que si elle manque ou si son `addedText` vaut `true`.
  Un verdict inconnu ne change rien.
- **Site** : l'adresse d'origine n'est jamais donnée (`Product.unprocessedimages`), la légende est "Site de <marque>".
- **Disque** : au plus six fichiers par fiche rattachée, 0,2 à 0,3 Mo chacun chez Bosch. Les fichiers des images retirées
  restent jusqu'au nettoyage du cache (`POST /batch/clean-resources`) ; un fichier nettoyé est téléchargé à nouveau.

## Reprises de l'index produits par lots (backfill)

GOU-2266. Le paquet `services/backfill` réécrit quelques champs de beaucoup de produits sans relire ni réécrire les
documents complets. Il sert à la purge Decitre (GOU-2266) et servira à la reprise de `nature` (GOU-2234).
`BackfillEngine` exécute une `BackfillOperation`, qui fournit :

- la requête des produits ;
- les champs `_source` à lire ;
- pour chaque produit, le changement à faire : un script painless, ses paramètres, la sauvegarde et les libellés
  comptés.

Une opération doit être idempotente : un produit déjà traité ne reçoit plus de changement.

- **Parcours** : point in time (PIT), puis `search_after` sur `_shard_doc`, par pages de `batchSize` (1 à 5 000). Seuls
  les champs de l'opération sont lus.
  - Les résultats partiels sont refusés : un shard en échec fait échouer la page au lieu de laisser ses produits de
    côté.
  - Le débit est plafonné par `maxProductsPerSecond` (produits lus par seconde, 0 = sans plafond). Chaque page dure au
    moins `taille / débit`, ce qui évite qu'un retard accumulé ne se rattrape à pleine vitesse. Une page ne peut pas
    durer plus de la moitié de la durée de vie du PIT : au-delà, le run est refusé (400).
- **Écriture** (`dryRun=false`) :
  - la ligne de sauvegarde de chaque changement (`{"id":...,"data":...}`) est ajoutée au fichier JSONL et forcée sur
    disque **avant** l'envoi du bulk ;
  - le bulk envoie un script par produit, avec `retry_on_conflict` 3 et sans refresh ;
  - un produit qui n'a plus besoin du changement donne un `noop`, compté dans `unchangedProducts` et non dans
    `writtenProducts`. Un produit supprimé depuis la lecture (404) compte aussi dans `unchangedProducts`.
- **`dryRun=true`** (défaut) : n'écrit rien, pas même la sauvegarde. Il compte les produits lus (`scannedProducts`),
  les produits concernés (`matchedProducts`) et chaque libellé (`labelCounts`, par exemple les occurrences de chaque
  clé), et donne 20 ids d'exemple.
- **Arrêt propre** : il a lieu entre deux pages, sur `POST /batch/backfill/stop` (`stopReason=STOP_REQUESTED`) ou dès
  qu'Elasticsearch répond 429 (`BACKPRESSURE`), sur la recherche, sur un shard ou sur un élément de bulk. L'état passe à `STOPPED`,
  avec le `cursor` de la dernière page entièrement traitée. Le PIT reste ouvert 30 minutes après la dernière page
  (`ApiConfig.BACKFILL_KEEP_ALIVE`). À l'arrêt de l'api (déploiement), le run en cours est arrêté entre deux pages,
  avec un délai d'attente maximal de 20 s.
- **Reprise** (`resume=true`) : elle continue le dernier run `STOPPED`, `INTERRUPTED` ou `FAILED` de la même
  opération, du même mode et des mêmes paramètres (`status.parameters`, par exemple `keys`), depuis son curseur et avec le
  même fichier de sauvegarde. Les compteurs du statut ne couvrent alors que la partie reprise.
  - Si le PIT a expiré, le parcours repart du début. Les produits déjà traités ne sont pas réécrits, mais ils sont
    relus.
  - Une page dont un élément a été rejeté est relue.
- **Statut** : `GET /batch/backfill`. Il est écrit en JSON au lancement, après chaque page et à la fin, dans
  `backfill-status-file` (défaut `<root-folder>/batch-reports/backfill-status.json`). Il est relu au démarrage : un run
  resté `RUNNING` devient `INTERRUPTED`, avec son curseur.
- **Journal** : une ligne `INFO` par page dans `nohup-api.log`, de la forme `Backfill <op> (dryRun=...) batch N: ...
  scanned, ... matched, ... written, ... failed, labels {...}`, puis le rapport final. Le paquet reste en `INFO` dans
  le `application.yml` du jar.
- **Sauvegardes** : `backfill-backup-folder` (défaut `<root-folder>/batch-reports/backfill`), un fichier
  `<opération>-<horodatage UTC>.jsonl` par run d'écriture. Son chemin est dans `report.backupFile`. Une opération sans
  script de restauration n'en écrit pas, sauf si elle le demande (`BackfillOperation.writesBackup()`, GOU-5309) : la
  sauvegarde est alors une trace, sans retour arrière.
- **Retour arrière** : `POST /batch/backfill/<opération>/restore?backupFile=<nom du fichier>`.
  - Le nom est relatif au dossier des sauvegardes et doit être une sauvegarde de cette opération
    (`<opération>-...jsonl`) ; aucun autre chemin n'est accepté.
  - Le script de restauration de l'opération remet le contenu de `data` de chaque ligne.
  - Le débit est plafonné par `maxProductsPerSecond`.
  - Une ligne illisible est sautée et comptée dans `failedProducts` ; les autres sont restaurées.
  - Une ligne partielle, laissée par un run tué pendant l'écriture, est retirée avant qu'une reprise n'ajoute la
    suite.

### Purge Decitre (GOU-2266)

`POST /batch/backfill/decitre-purge` parcourt les produits dont `gtinInfos.upcType` vaut `ISBN_13` (environ
10 M). Pour chacun, il retire de `attributes.all` les clés suivantes, et seulement celles-là :
`CLASSIFICATION DECITRE 1`, `2`, `3`, `ATTRIBUTS`, `LIVRES ORIGINE`, `PROPRIETAIRE`, `PROPRIÉTAIRE`.

- Ces 7 clés sont celles que GOU-2264 exclut à l'ingestion. `DecitrePurgeOperationTest` vérifie qu'elles figurent dans
  `exclusions` de `matrices/_default.yml` (ADR 0024). Le paramètre `keys` permet d'en donner d'autres.
- `attributes.all` est `enabled:false` : aucune requête ne compte ces clés, c'est le dry-run qui sert de comptage
  " avant " et " après " (après = 0 `matchedProducts`).
- Seules les clés visées sont lues (`attributes.all.<clé>`).
- Le script ne touche à aucun autre champ, `lastChange` compris : aucun autre traitement ne se déclenche.
- Chaque attribut retiré est sauvegardé entier. La restauration le remet dans `attributes.all`.
- Une restauration ne tient que si l'exclusion de GOU-2264 est aussi retirée de `matrices/_default.yml`. Sinon, l'ingestion
  retire de nouveau ces clés au passage suivant, et front-api les masque de toute façon.

Appel Ops, hors de la fenêtre du batch : dry-run, état, écriture une fois le dry-run vérifié, arrêt, reprise et
retour arrière.

```bash
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/backfill/decitre-purge"
curl -H "Authorization: $O4G_INTERNAL_API_KEY" https://api.nudger.fr/batch/backfill
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/backfill/decitre-purge?dryRun=false&batchSize=1000&maxProductsPerSecond=2000"
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" https://api.nudger.fr/batch/backfill/stop
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/backfill/decitre-purge?dryRun=false&resume=true"
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/backfill/decitre-purge/restore?backupFile=decitre-purge-20261116T220000Z.jsonl"
```

Le test d'intégration `BackfillEngineIT` (Testcontainers, job de PR "Integration tests") se lance avec la commande de
sa Javadoc. Il couvre le dry-run, l'écriture (le reste du `_source` est identique), la restauration,
l'arrêt suivi de la reprise et le PIT expiré.

### Reprise de `nature` (GOU-2234)

`POST /batch/backfill/nature` pose ou retire `nature` (lot CSS 4e.2 de GOU-2226) sur les produits vivants sans
verticale.

**Pourquoi.** Une ligne de flux inchangée ne fait qu'une mise à jour partielle, et le batch ne charge que les produits
des verticales. Sans cette reprise, les produits sans verticale n'auraient jamais la `nature` calculée par
l'agrégation (GOU-2233).

**Périmètre.** Pas de `vertical`, `lastChange` dans les `lastChangeDays` derniers jours (défaut 2), `offersCount` > 0,
et `datasourceCategories` présent. La borne de `lastChange` est fixée au lancement et sert à tout le run ; une reprise
la recalcule. Le parcours ne lit que `datasourceCategories`, `nature` et `offerNames`.

**Calcul.** C'est celui de l'agrégation, `VerticalsConfigService.getNatureForCategories(categories, threshold)`, sans
copie. `threshold` est le `natureMinMarkedCategoryShare` ; sa valeur par défaut est celle de `_default.yml`.
- Un autre seuil n'est accepté qu'en dry-run.
- En écriture, il est refusé (400) : l'agrégation recalcule la nature avec la valeur de `_default.yml`, et les natures
  écrites avec un autre seuil changeraient de nouveau à l'agrégation suivante.

**Écriture.**
- Seul `nature` est écrit, et seulement quand il diffère : la reprise peut se relancer.
- Le script ne touche pas un produit qui a reçu une verticale entre-temps, ni un produit dont les
  `datasourceCategories` ont changé depuis la lecture : l'agrégation a alors calculé sa nature sur les nouvelles.
- Si au moins 10 mises à jour d'un bulk échouent sans 429, et plus de la moitié du bulk (mapping absent, erreur de
  script), le run passe à `FAILED` avec son curseur. Un produit supprimé depuis la lecture (404) n'est pas un échec :
  il compte dans `unchangedProducts`. Seules les 5 premières erreurs d'un bulk sont journalisées une à une, les autres sont comptées par type.
- La valeur précédente se recalcule : il n'y a ni sauvegarde ni restauration.

**Rapport du dry-run** (mesure 7.4 de GOU-2226). `report.labelCounts` donne les écritures prévues par valeur
(`nature=SPARE_PART`, `nature=ACCESSORY`, `nature=absent`). `report.details` donne :
- `markedByThreshold` : les produits marqués par valeur, pour chaque seuil de `reportThresholds` (défaut 0 et 0,5) ;
- `examplesMarkedOnlyAtLowestThreshold` : 20 exemples (GTIN, nom, `datasourceCategories`) marqués au seuil le plus
  bas mais pas au plus haut.

Après une reprise du run, ces compteurs ne couvrent que la partie reprise.

**Exécution en prod** (Ops), dans l'ordre :

1. Vérifier que le champ existe dans l'index : `GET products/_mapping/field/nature` doit renvoyer `keyword`.
2. Lancer le dry-run et publier son résultat sur GOU-2234.
3. `natureMinMarkedCategoryShare` est fixé à 0,5 dans `_default.yml` (GOU-2430) ; l'écriture attend le déploiement de ce changement.
4. Lancer l'écriture, sans `threshold`, après le premier batch de 13 h qui suit le déploiement de #3649, hors des
   fenêtres de 13 h et de 23 h.

```bash
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/backfill/nature"
curl -H "Authorization: $O4G_INTERNAL_API_KEY" https://api.nudger.fr/batch/backfill
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/backfill/nature?dryRun=false"
```

`NatureBackfillIT` (Testcontainers, job de PR "Integration tests") couvre :
- le dry-run (comptes par seuil et exemple) ;
- l'écriture (seul `nature` change, et seulement sur les produits du périmètre) ;
- le second passage, qui n'écrit rien ;
- le seuil 0,5 ;
- les gardes du script (verticale reçue, catégories changées).

### Suppression des fiches aux codes-barres inventés (GOU-5309)

`POST /batch/backfill/invented-barcode-purge` supprime les fiches créées par les flux maxxess.fr et moto-axxe.fr, qui
ont donné un nouveau code-barres par article à chaque passe (GOU-5307).

**Conditions, toutes requises :**
- `gtinInfos.gs1Prefix` = `300` ;
- `datasourceCodes` non vide, avec seulement ces deux marchands comme clés ;
- aucune offre d'un autre marchand dans `price.offers` ni `price.feedOffers` ;
- `vertical` absent et `excluded` = `true` ;
- `creationDate` au 1er décembre 2025 (UTC) ou après (GOU-5477) : avant cette date, la fiche est gardée
  (`CREATED_BEFORE`). Au passage à blanc du 28/12/2026 en prod, 36 de ces fiches anciennes sur 2 228 lues gardaient
  dans `attributes.all.*.source` la trace d'un autre marchand ; aucune sur les 1 788 créées depuis.

Un champ absent ou d'une forme inattendue garde la fiche (`UNEXPECTED_SHAPE`), sauf `price.feedOffers`, absent des
fiches écrites avant GOU-4803. Le script de suppression revérifie ces conditions sur le document courant : une fiche
modifiée depuis la lecture et qui ne les remplit plus est gardée (`unchangedProducts`).

**Rapport.** `datasourceCodes` n'est pas interrogeable : le passage à blanc lit toutes les fiches du préfixe et donne le
compte.
- `matchedProducts` : fiches à supprimer ; `labelCounts` : les mêmes par mois de création (`created=2026-12`, UTC) ;
  `sampleIds` : 20 GTIN.
- `details.kept` : fiches gardées par motif. `MIXED` compte les fiches de l'un de ces marchands et d'une autre source,
  jamais touchées ; `details.mixedExamples` en donne 20. Le premier motif rencontré compte ; `CREATED_BEFORE` vient en
  dernier, pour que les autres motifs restent comparables au passage à blanc du 28/12/2026.
- En suppression, `writtenProducts` compte les fiches supprimées.

**La suppression est irréversible** : elle demande l'approbation de Goulven, avec le compte du passage à blanc, une fois
les deux flux arrêtés. La sauvegarde JSONL ne garde que l'id, la date de création, les SKU et les URL des offres : il n'y
a pas de restauration.

```bash
curl -X POST -H "Authorization: $O4G_INTERNAL_API_KEY" "https://api.nudger.fr/batch/backfill/invented-barcode-purge"
curl -H "Authorization: $O4G_INTERNAL_API_KEY" https://api.nudger.fr/batch/backfill
```

`InventedBarcodePurgeIT` (Testcontainers, job de PR "Integration tests") couvre le passage à blanc, la suppression, le
second passage, l'arrêt suivi de la reprise, la borne de création (fiche créée à la borne supprimée, 1 ms avant gardée)
et les gardes du script (dont `creationDate` absente, non numérique ou avant la borne).

### Texte ajouté sur les images (GOU-4567)

`resources.imageInfo.addedText` dit si un texte a été ajouté autour du produit (accroche, pastille, étiquette énergie).
Seul le flux Google CSS de front-api le lit, pour retirer l'image de `additionalImageLinks`. La couverture, les groupes
d'images et le site ne changent pas.

**Valeurs.** `true`, `false`, ou absent tant que l'image n'est pas analysée. Un échec (modèle absent, image illisible)
laisse la valeur absente et n'évince jamais l'image.

**Calcul.** `AddedTextDetector` (paquet `services/imagetext`) lit le texte avec les modèles PP-OCRv4 exportés en ONNX par
RapidOCR (licence Apache-2.0), dans la JVM, sans appel externe. `AddedTextRule` décide ensuite :
- un caractère de plus de 28 % de la hauteur est un pictogramme (classe énergie, indice de réparabilité) ;
- pour les verticales de `image-text.screen-verticals`, ce que l'écran affiche ne compte pas : seul un texte hors du
  produit compte. Un visuel plein cadre suit la règle générale ;
- sinon, il faut deux lignes d'au moins 3 % de la hauteur, ou une d'au moins 5 %. Le marquage du produit est plus petit.

**Configuration** (`image-text`, `enabled: false` par défaut). Les deux modèles (15 Mo) sont téléchargés une fois dans
`.models/image-text` sous le dossier racine, depuis une révision fixe, et refusés si leur SHA-256 diffère. Un échec de
chargement est retenté au bout de 10 minutes.

**Quand.** À l'ingestion d'une nouvelle image, dans `ResourceCompletionService.analyseImage`, seulement pour une image choisie dont aucun fichier identique n'a déjà d'analyse (voir la section Lire, choisir, puis analyser les images). Pour les images déjà en
index, `POST /batch/backfill/image-text` :
- lit les produits avec offres des verticales activées (ou de `verticals`) et analyse le fichier en cache de chaque
  image sans valeur. Il ne lit que les fiches avec offres : une fiche qui retrouve une offre revient avec des images
  sans valeur, donc `toAnalyse` remonte après un rattrapage complet. C'est normal, un passage court suffit ;
- laisse dans `toAnalyse` une image dont le fichier manque dans le cache ;
- n'écrit que `addedText`, image par image, retrouvée par sa clé de cache : ni agrégation, ni nouvelle couverture ;
- compte en dry-run (défaut) les images à analyser (`toAnalyse`) sans lancer les modèles ;
- analyse `parallelism` images à la fois (défaut 2, plafond 8, un coeur chacune), environ 0,6 s par image. Mémoire
  native mesurée en plus du tas : 0,8 Go à 2 images à la fois, 1,7 Go à 10 (mesure faite avant le plafond de 8, que
  l'opération refuse maintenant au-delà) ;
- garde `batchSize` petit (défaut 20) : une page doit finir dans les 30 minutes du point in time ;
- échoue si les modèles manquent. Attendre 10 minutes (délai avant un nouvel essai de chargement), puis relancer, avec
  `resume=true` si au moins une page était passée ;
- n'a ni sauvegarde ni restauration : la valeur se recalcule.

À lancer hors des fenêtres de 13 h et de 23 h : le batch réécrit les fiches entières et efface les valeurs écrites
pendant qu'il tourne. Relancer tant que `toAnalyse` baisse.

**Mesure.** `AddedTextMeasureTest` compare le détecteur à des images étiquetées à la main. Il ne tourne que si
`IMAGE_TEXT_LABELS` et `IMAGE_TEXT_MODELS` sont définis ; ni les images ni les modèles ne sont dans le dépôt. Mesure du
20/12/2026 : 5,7 % d'erreurs sur 176 couvertures, 7,6 % sur 341 autres images. Les seuils ont été réglés sur ces mêmes
images. Relancer la mesure avant de changer un seuil. `AddedTextBackfillIT` couvre l'écriture sur un vrai Elasticsearch.

## Génération open data

GOU-2248. `api` est le seul module qui génère les jeux GTIN et ISBN (`services/opendata`) : `ui` et `front-api` gardent
`open-data-config.generation-enabled: false`, et `OpenDataService` n'a pas de `@Scheduled`.

- `OpenDataGenerationScheduler` : cron `open-data-config.generation-cron` (samedi 20:00 Europe/Paris par défaut,
  GOU-3237). Un passage dure ~17 h (29-30/11) : il finit le dimanche vers 13:00, hors du train de release (lundi à
  vendredi).
- `OpenDataController` (rôle admin) : `POST /opendata/generate` (202, ou 409 si un passage tourne ou si la génération
  est désactivée) et `GET /opendata/generation` (état du processus, non persisté).
- Lecture ES projetée en deux passes, avec `page-pause` (GOU-2556) : passe principale GTIN/ISBN sur tout le catalogue
  (`OpenDataService.EXPORT_SOURCE_FIELDS` seuls, pages de `export-page-size`, 2000), puis passe impact limitée aux
  verticales impact (`ProductRepository.exportAllInVerticals`, `terms` sur `vertical` ; colonnes communes et
  `ImpactDataset.sourceFields()`, pages de `impact-export-page-size`, 500). N'ajoute aucun critère impact à la passe
  principale, ni l'objet `attributes` complet ni une clé Decitre à une projection, et ne relève pas le buffer du client
  ES (GOU-2249).
- Progression : une ligne INFO par passe au plus toutes les `progress-log-interval` (5 min) avec produits lus, total
  attendu, %, débit et durée (`Open data main pass: ...`, `Open data impact pass: ...`). `application.yml` garde
  `org.open4goods.services.opendata` en INFO : beta et prod passent `org.open4goods` en WARN.
- Durée (GOU-3237) : une seule ligne WARN quand un passage (lectures et publication) dépasse
  `open-data-config.expected-max-duration` (`PT20H`), avec la durée écoulée et la dernière progression ; jamais d'arrêt.
  En fin de passage, une ligne INFO donne l'issue, la durée totale et celle de chaque passe et de la publication.
- Un échec ne touche pas aux fichiers publiés et se voit : log `ERROR`, health `openData` DOWN, métrique
  `opendata_generation_failed`.
- Publication sur R2 (GOU-2289, `OpenDataPublisher`) après un passage réussi, si
  `open-data-config.publication.enabled` (faux par défaut et en bêta ; vrai en prod, dans `application-prod.yml`).
  N'écris jamais un zip directement sur sa clé publique : clé `.staging/`, relecture et sha256, copie, manifests par jeu,
  `manifest.json` en dernier, suppression des anciens objets ensuite. Le garde-fou `max-bucket-size` (9 Go) reste sous
  les 10 Go-mois gratuits : ne le relève pas, réduis les jeux (GOU-2616 : `url` et `categories` retirées,
  `last_updated` en date, guillemets au besoin, compression maximale). `WARN` et gauge
  `opendata.publication.bucket.projected.ratio` au-delà de 80 %. Une colonne ajoutée se mesure d'abord en octets
  compressés ; aucun filtrage de lignes sans décision. Identifiants `R2_*` : config tree rendu par `render-service-secrets.sh`, jamais en YAML.

Doc : [architecture](../docs/architecture/opendata.md), [exploitation](../docs/operations/opendata-generation.md).

## Date de la dernière offre par datasource

GOU-2037. `price.offers` n'est pas indexé : pour savoir quels marchands ont encore une offre active sans parcourir
l'index produits, `DataFragmentStoreService` appelle `DatasourceOfferActivityService.record` pour chaque fragment
agrégé qui devient une offre (`PriceAggregationService.isOffer` : prix non nul, pas en rupture), dans les deux
chemins (mise à jour partielle et agrégation complète ; rien si l'agrégation est sautée).

- État : date de la dernière offre (timestamp du fragment) par nom de datasource et marché (GOU-4370), en mémoire, écrit toutes les
  5 minutes s'il a bougé et à l'arrêt dans `datasource-offer-activity-file` (défaut
  `<root-folder>/batch-reports/datasource-offer-activity.json`), par fichier `.tmp` renommé, relu au démarrage.
- `trackedSince` : début de l'enregistrement qui a écrit le fichier (écrit à la première offre agrégée). Une datasource dont la dernière offre est antérieure n'y figure pas.
- `GET /merchants/offer-activity` (rôle admin, comme `/partners`) renvoie `{ trackedSince, datasources: [{
  datasourceName, market, lastOfferSeen }] }` ; une entrée sans `market` se lit `FR`. front-api le lit toutes les heures pour compter les domaines marchands actifs
  (`MerchantDomainsService`, voir `front-api/README.md`). Ne pas renommer ce chemin sans mettre à jour ce client.

## Journal des lectures de flux (GOU-4801)

Lot 1 de GOU-4800. `FeedReadJournalService` garde, par flux, la dernière lecture et les dernières lectures `OK`. Les
workers de lecture le nourrissent par `FeedReadListener` (enregistré sur `FeedIndexingService` dans `ApiConfig`).

- **Clé de flux** : `FeedKeys` (feedservice), soit `datasourceConfigName`, ` | `, puis le libellé de l'URL
  (`loggableFeedUrl` : schéma, hôte, port et 12 caractères du SHA-256 de l'URL). Jamais l'URL, qui peut porter une
  clé d'API, ni le nom affiché (`darty.com` peut venir de plusieurs flux). Une `DataSourceProperties` lit ses URL à la
  suite : une entrée par URL. Ne pas confondre avec `DataSourceProperties.getFeedKey()` (clé catalogue d'un réseau).
- **Par flux** : `lastRead` (début, fin, issue, lignes lues, offres indexées ; issue `null` pendant la lecture) et
  `okReads`, les 5 dernières lectures `OK`, la plus récente d'abord : chacune des deux dernières a ainsi les 3
  lectures `OK` d'avant, dont la médiane juge son volume (GOU-4803), même quand le balayage est reporté. Les 5
  dernières lectures de passes et, entre elles, les 5 dernières hors passe (GOU-5439) : une relecture ne chasse jamais
  une lecture de passe du journal. Chaque lecture
  terminée porte aussi `stockValues` (GOU-5306), le résumé de ses valeurs brutes de stock (`filledLines`,
  `distinctValues`, `topShare`), `null` pour une lecture interrompue ou antérieure. `lastOkStockValues(clé)` donne celui
  de la dernière lecture `OK` : la référence du stock présumé (`services/feedservice/README.md`).
- **Issues** (`FeedReadOutcome`) :
  - `OK` : fichier téléchargé et lu jusqu'au bout sans erreur du lecteur, avec au moins une offre.
  - `FAILED` : téléchargement en échec, après 3 tentatives au plus si la cause est passagère, une seule tant que
    l'hôte reste en panne (GOU-5870, `remote-file-caching.*`, `services/remotefilecaching/README.md`) ; fichier absent ou vide ; erreur du lecteur lui-même, par exemple un
    guillemet jamais fermé qui arrête la lecture d'un CSV avant sa fin ; exception ou `Error` qui arrête la lecture
    (décompression, ouverture, flux XML) ; aucune offre (en-tête seul, page d'erreur servie en HTTP 200, clé
    refusée), sans quoi la lecture ferait tomber la médiane du lot 3 à 0. Une erreur sur une ligne (validation,
    mapping) n'en fait pas un échec. Le log du flux dit pourquoi (`Read FAILED in the feed read journal: ...`).
  - `INTERRUPTED` : l'api s'arrête pendant la lecture. Le worker quitte son fichier dès le début de l'arrêt, ou
    `FeedIndexingService.destroy` le déclare s'il télécharge encore. La fin que le worker atteint ensuite est ignorée :
    une lecture se termine une fois. Une lecture qui se termine une fois l'arrêt lancé est aussi `INTERRUPTED`.
    Les workers ne prennent plus de flux : ceux encore en file sont retirés et terminés sans lecture (ils relâchent
    le marqueur de déploiement, GOU-3118), et aucun flux n'est plus mis en file. Une lecture encore en cours dans le fichier relu au démarrage (JVM tuée sans arrêt propre) est relue `INTERRUPTED`.
- **Fichier** : `feed-read-journal-file` (défaut `<root-folder>/batch-reports/feed-read-journal.json`), écrit à
  chaque début et fin de lecture par un `.tmp` renommé, relu au démarrage. Un fichier illisible est renommé
  `<nom>.corrupt-<epoch ms>` (log `ERROR`) et le journal repart vide. Pas de purge : une clé qui n'est plus lue reste
  dans le fichier.
- **Début d'une lecture** (`startedAt`) : le début du téléchargement du fichier, donc la date de l'image du flux. Avec
  `feed.indexation.download-ahead` (GOU-5247 : `false` par défaut, `true` en bêta et en prod), le fichier suivant se
  télécharge pendant le traitement du fichier en cours : `startedAt` reste le début de ce téléchargement (sa première tentative), mais la
  lecture n'est notée au journal que quand le worker prend le flux. Les offres sont datées au traitement, donc après `startedAt` :
  aucune offre du fichier n'expire par sa propre lecture. Détail : `services/feedservice/README.md`.
- **Passes** (GOU-4952) : une passe est un appel de `BatchService.fetchFeeds`. `startPass`, appelé avant la mise en
  file, garde par `datasourceConfigName` (le groupe : tous les fichiers d'un marchand) le début de la passe et les clés
  attendues, les 5 dernières passes, dans le même fichier (`passes`, absent d'un ancien fichier : lu sans passe). Le
  début de la passe voyage avec la datasource en file (`FeedIndexingService.start(ds, nom, passStartedAt)`) jusqu'à
  `FeedRead.passStartedAt` : une lecture lancée à la main (`fetchFeedsByKey`...) n'en a pas, et un flux encore en file
  d'une passe précédente reste une lecture de celle-ci. Une passe limitée à un fournisseur attend aussi les fichiers du
  groupe chez les autres ; une URL absente compte comme un fichier jamais lu (`no URL`).
- **Lecture par GOU-4803** : `lastRead(clé)`, `okReads(clé)`, `previousOkReads(clé)` (au plus 3 lectures `OK`
  commencées avant la dernière lecture) et `okReadsBefore(clé, début)` (au plus 3 lectures `OK` commencées avant un
  début donné : une lecture jugée plus tard n'entre jamais dans sa propre médiane). Dès qu'une lecture de passe existe
  avant, elles seules servent de référence (GOU-5439) : deux relectures d'un même fichier tronqué abaisseraient la
  médiane, et la passe de la nuit ferait expirer les offres manquantes.
- **Limites pour GOU-4803** : `OK` est posé à la fin du parsing, alors que des fragments de la lecture peuvent encore
  attendre dans la file mémoire de `DataFragmentStoreService` ; un redémarrage à ce moment les perd, la lecture restant
  `OK`. D'où `settledAt` (GOU-4803) : posé par `settleReads()` une fois agrégés tous les fragments mis en file avant la
  fin de la lecture (`FragmentProgress`, compteurs de `DataFragmentStoreService`), jamais après un redémarrage qui les
  a perdus (l'attente n'est pas écrite dans le fichier ; avec `resume-pass`, un arrêt sans perte règle les lectures `OK`
  en attente, GOU-5539), ni quand un lot contenant un de ses fragments a échoué
  (`FragmentProgress.lostSince`, GOU-4953). Ici, agrégé veut dire remis aux files d'indexation de
  `ProductRepository`, pas écrit dans l'index : une lecture réglée ne prouve pas que ses offres sont dans l'index.
  `offersIndexed` compte les fragments passés à `queueDataFragment`, qui écarte ensuite sans bruit les GTIN non
  numériques et les fragments de marque : c'est un indicateur d'une nuit à l'autre, pas le compte exact des offres
  écrites dans l'index.
- `GET /feeds/reads` (rôle admin, comme les autres routes de `FeedController`) renvoie `{ generatedAt, maxOkGapMs,
  maxOkGapFeedKey, maxLastOkAgeMs, maxLastOkAgeFeedKey, feeds: [{ feedKey, datasourceConfigName, lastRead, okReads,
  okGapMs, maxOkGapMs, lastOkAgeMs }] }`, dates et durées en ms. Chaque lecture (`lastRead`, `okReads`) porte
  `startedAt`, `endedAt`, `outcome`, `linesRead`, `offersIndexed`, `settledAt` (GOU-4803, `null` tant qu'elle n'est
  pas réglée), `passStartedAt` (GOU-4952, `null` hors passe) et `stockValues` (GOU-5306). `passes` liste les dernières passes de chaque
  configuration de datasource : `[{ datasourceConfigName, startedAt, feedKeys, incompleteBy }]`, `incompleteBy` étant
  la première cause qui rend la passe incomplète (`PassIncompleteCause`, GOU-4953). Par flux : `okGapMs`, l'écart
  entre les débuts des deux dernières lectures `OK` ; `maxOkGapMs`, le plus grand écart entre deux lectures `OK` gardées successives ;
  `lastOkAgeMs`, le temps depuis le début de la dernière lecture `OK` (un flux qui n'est plus lu `OK` s'y voit). Au
  niveau du journal, le plus grand de chacun. `maxOkGapMs` est la mesure de GOU-4800 (avant : environ 35 h ; cible :
  26 h au plus) ; les lectures hors passe y comptent, donc un flux relu (GOU-5439) montre un écart plus court que celui
  de ses lectures de passes.
- `GET /feed/queue` (rôle admin, GOU-4819) renvoie les datasources en file, dans l'ordre de la file (celles en lecture
  n'y sont plus) : `[{ datasourceConfigName, feedKeys, queuedAt }]`, `feedKeys` étant les clés `FeedKeys` de ses URL
  (triées, comme dans `GET /feeds/reads`) et `queuedAt` la date de mise en file en ms. Jamais la datasource ni ses URL,
  qui portent les clés d'API Awin et Effinity.
- **Ordre de lecture** : `BatchService.fetchFeeds` (cron `feed.indexation.cron`, ou `POST /feeds`) ne mélange plus
  les flux (`Collections.shuffle` retiré). `FeedReadJournalService.readOrder` met en file les datasources de la plus
  ancienne dernière lecture `OK` à la plus récente ; une datasource lit ses URL à la suite et prend la plus ancienne
  de ses URL. Une URL jamais lue `OK`, ou une datasource sans URL utilisable (URL nulle ou blanche, pas de jeu d'URL),
  met sa datasource en tête. Départage par clé de flux : l'ordre ne dépend plus du `HashSet` de
  `FeedService.getFeedsUrl`. Il converge vers un ordre fixe d'une nuit à l'autre (écart entre deux lectures d'un flux
  proche de 24 h) et remet en tête un flux sauté, en échec ou interrompu. Si le tri lève, la passe met tout en file
  sans ordre (log `ERROR`). Seules les lectures de passes comptent, dès qu'il y en a une (GOU-5439) : un flux relu à
  18:30 garde sa place dans la passe de 23:13 au lieu de partir en fin de file.
- **Relecture entre deux passes** (GOU-5439, `FeedRereadService`) : aux heures de `feed.indexation.reread.cron` (Paris),
  la liste Awin est téléchargée de nouveau, puis chaque flux de `feed.indexation.reread.feed-ids` importé par Awin depuis
  sa dernière lecture `OK` est mis en file **hors passe** : il ne fait expirer aucune offre par absence. Éteint par
  défaut et en prod ; bêta : 7 flux Darty et 6 Cdiscount à 11:30 et 18:30. Créneau sauté si un flux est en file ou en
  lecture, pendant une réindexation (`product-index.reindex-target`), si `api.offer-expiry.by-feed-read` est `off`, ou
  si la liste ne se recharge pas (l'ancienne reste en mémoire). Flux sauté : absent de la liste, date d'import inconnue,
  ou marchand à un seul flux (toute lecture valide y fait expirer les offres). Un seul `WARN` par créneau, avec le
  `Feed ID` et l'empreinte `#...` de la clé de flux. Retour arrière : vider la liste.
- **Reprise d'une passe coupée** (GOU-5539, `FeedPassResumeService`, `feed.indexation.resume-pass`) : éteinte par défaut
  et en prod, allumée en bêta. Au démarrage, hors du fil de démarrage, l'api remet en file les fichiers non terminés de
  la dernière passe **complète** (`fetchFeeds(null)` : cron ou `POST /feeds`), dans l'ordre de lecture habituel, donc le
  fichier coupé d'abord. Une passe limitée à un fournisseur n'est jamais reprise.
  - **Début de passe** : celui d'origine, jamais celui du redémarrage. Une offre vue avant la coupure n'expire donc pas,
    et le groupe devient complet au début d'origine.
  - **Fichier terminé**, donc pas relu : lecture `FAILED`, ou `OK` et réglée. Une lecture réglée n'est pas encore écrite
    dans l'index : après un arrêt sans perte (`stoppedWithoutLoss`, posé par `IndexationShutdown`) elle est crue ; après
    un arrêt brutal, seulement si elle a été réglée au moins 10 min avant la dernière écriture du journal
    (`writtenAt`). Sinon elle est relue. Avec `by-feed-read` à `off`, rien n'est jamais réglé : `OK` suffit. Une
    datasource à plusieurs URL ne relit que ses URL non terminées.
  - **Refus** : pas de passe complète dans le journal (ancien fichier compris), passe finie, passe plus récente, plus de
    `max-age` (16 h), `max-resumes` reprises déjà faites (3, comptées et écrites avant la mise en file),
    `product-index.reindex-target` posé, journal impossible à écrire.
  - **`RESTART`** n'est retirée qu'aux groupes dont tous les fichiers non terminés sont remis en file ; un groupe avec un
    fichier absent de la liste des flux la garde. Les autres causes restent, et un échec d'avant la coupure redevient
    `READ_FAILED`.
  - **Batch de 13 h** : la passe reprise continue pendant le batch, comme une passe en retard. `BatchOfferMerger` garde
    les offres écrites pendant le batch.
  - **Limites acceptées** : un produit qui passe, pendant l'arrêt, d'un fichier pas encore lu à un fichier déjà lu manque
    aux deux et son offre expire ; une passe ordinaire a ce risque, l'arrêt l'allonge, de 16 h au plus. Au-delà de 12 h
    entre deux fichiers (`PriceAggregationService.FEED_RUN_WINDOW`), l'offre lue avant la coupure passe pour celle d'une
    lecture précédente du même marchand, même moins chère, jusqu'à la passe suivante.
  - **Trace** : un seul `WARN` par démarrage (`Feed pass resumed: ...` ou `Feed pass not resumed: <raison>`), sans URL ;
    rien quand le réglage est éteint.
  - **Arrêter une passe pour de bon** (un fichier fait tomber l'api, par exemple) : `feed.indexation.resume-pass.enabled`
    à `false`, puis redémarrer. Le retour arrière est le même.
- **Pas de doublon en file** : `FeedIndexingService.start` ne remet pas en file une datasource déjà en file ou en
  lecture (log `INFO`, `false` rendu ; la ligne `Feeds queued: N of M` résume la passe). Clé de file : nom de
  configuration et clés `FeedKeys` de ses URL, car un réseau donne une datasource par flux d'un marchand sous le même
  nom. Vaut aussi pour les déclenchements manuels (`POST /feeds/by-key`...).
- **Limite** : la clé change avec l'URL ou le nom de configuration. Une rotation de la clé Awin ou Effinity (portée
  par l'URL) ou un programme renommé par le réseau ouvrent une nouvelle entrée, lue comme jamais lue.

## Marchands avec offre par verticale (GOU-4686)

`price.datasources` (`keyword`) porte les noms des datasources des offres courantes de la fiche. Recalculé avec
`price.conditions` (`AggregatedPrices.refreshDatasources`) par `PriceAggregationService.refreshPrices` (agrégation
et `PriceExpirySweepService`) et par la purge d'une datasource. Les fiches l'ont à leur prochaine agrégation : une
fiche dont les offres ont plus de 2 jours (`VALID_UNTIL_DURATION`) est réagrégée ou balayée, donc toutes les fiches
avec offre l'ont au plus tard un cycle de flux après le déploiement, sans réindexation.

Recette (connecteur ES, `aggregate` sur `products`, filtre `offersCount` > 0) : `terms` sur `vertical`, sous-agrégation
`cardinality` sur `price.datasources` (marchands avec au moins une offre) et `terms` sur `price.datasources` (fiches
avec offre par marchand). Testée sur ES réel par `ProductRepositoryOfferDatasourcesIT`.

## Marché des offres (GOU-4370, ADR 0025)

Une offre (`AggregatedPrice`) porte `market`, le marché de sa source (`DataSourceProperties#getMarket`, `FR` par
défaut), jamais déduit de l'offre. Il passe par `DataFragment#getMarket` ; absent (fiche indexée avant), il se lit `FR`.
`price.minPrice.market` est dans le mapping, non indexé. Le relevé des commissions TradeTracker suit
`metriks.affiliation.tradetracker.market` (défaut `FR`, locale du compte).

Une source déclarée pour un second marché (`DataSourceProperties#getSecondMarkets`, réglage Awin `second-markets`, vide
par défaut, GOU-5237) donne une deuxième offre, `AggregatedPrice.forSecondMarket` : sans frais ni délai de livraison,
stock `UNKNOWN`, avec `homeMarket` (marché de la source) et `declaredVerticals`. `homeMarket` est `null` sur toute autre
offre. La verticale est vérifiée à chaque calcul de prix (`isDeclaredFor`) : toute projection qui recalcule des prix lit
aussi `vertical`. Sur un marché à deux langues, `currentOffer` préfère l'offre dans la langue principale, quel que soit
le prix.

## Prix par marché (GOU-4375, ADR 0025 § 4)

`offersCount` et `price.*` sont ceux de la France ; tout autre marché a les siens sous `price.markets.<PAYS>`
(`MarketPrices`, son `offersCount` compris). `FR` n'y est jamais une clé et `price.markets` n'est écrit que s'il n'est
pas vide. Aucune migration : l'existant est la France par définition.

- **Écrire** : `AggregatedPrices.addOffer` range l'offre dans son marché. `PriceAggregationService.refreshPrices` sépare
  les marchés avant tout calcul, puis calcule chacun seul : doublons par marchand et état, valeurs aberrantes, meilleure
  offre, `offersCount`, états, historique, tendances. `BatchOfferMerger` fusionne et copie chaque marché.
- **Lire** : `AggregatedPrices.forMarket(Market)` et `Product.offersCount(Market)`. Un code qui retire ou compte les
  offres d'une source parcourt `everyMarket()` ou `offersOfEveryMarket()` : `getOffers()` seul ne voit que la France.
  `offersOfEveryMarket()` laisse de côté les offres d'un second marché, déjà comptées sur celui de leur source.
- **Requêter** : `MarketPriceFields.path(marché, champ)`, jamais le chemin à la main. Un marché absent veut dire "aucune
  offre". `price.offerFeedKeys` et `price.datasources` couvrent tous les marchés.
- **Nouveau marché** dans l'enum `Market` : ajouter son bloc sous `price.markets` de `product-mappings.json`
  (`MarketPricesTest` échoue sinon).
- **Cohorte ImpactScore** : `impactScoreCohortMarkets` (`verticals/_default.yml`), `FR` seul. Le batch ne note pas une
  fiche offerte seulement hors de la cohorte.
- **Avant la mise en production de ce lot**, n'activer aucune source d'un autre marché.

Testé sur ES réel par `ProductIndexOfferFeedKeysIT`, `PriceExpirySweepServiceIT`, `FeedReadSweepServiceIT` et
`DatasourcePurgeServiceIT`.

## Registre des lignes de flux (GOU-5704, ADR 0030)

Lots 1, 3a et 3b de GOU-5542. En `measure`, aucune offre ne change. `FeedLineRegistryService` garde, par
`datasourceConfigName` (le groupe), le GTIN normalisé, l'empreinte 64 bits de chacune de ses lignes et la date de vue.
Le worker de `feedservice` le nourrit par `FeedLineRegistry` (empreinte `FeedLineFingerprint`, prise avant
`parseCsvLine`). Une ligne refusée ou sans GTIN valide n'a pas d'entrée.

- **Réglage** `feed.indexation.line-registry` : `off` (défaut, ni fichier ni empreinte), `measure` (bêta seule, posée
  dans `application-beta.yml`), `on` (lignes sautées et offres suivies par le registre, éteint partout). Retour
  arrière : `off` ou `measure` puis redémarrage ; les fichiers de `measure` restent jusqu'à une remise à zéro, ceux de
  `on` sont supprimés au démarrage. Mode d'emploi : `docs/operations/feed-line-registry.md`.
- **Fichiers** sous `feed-line-registry/` du dossier de travail (`ApiProperties.getFeedLineRegistryFolder()`) :
  `<groupe>.reg` (état trié, enregistrements de 24 octets, en-tête avec version et CRC32C), `<groupe>.<run>.obs`
  (lignes du run en cours), `<groupe>.samples.json` (échantillon de 1 000 GTIN pour les colonnes), `reports.json`,
  et en `on` `<groupe>.<run>.<fusion>.absent` (GTIN que le registre ne tient plus, dont les offres restent à réécrire).
  Écriture dans un fichier temporaire puis déplacement. Un état absent, illisible, tronqué ou d'une autre version
  repart de zéro (`startedFrom` du rapport dit pourquoi).
- **Run et retrait** : un run est la passe d'un groupe, ou une lecture hors passe. Il est fusionné quand
  `FeedReadJournalService.passEnded` dit la passe finie. Passe complète : les entrées non vues sont retirées. Passe
  incomplète (lecture `FAILED`, passe reprise après un arrêt) : gardées 48 h après leur dernière vue. Hors passe : rien
  n'est retiré. Un run coupé par un arrêt est fusionné comme incomplet par la passe suivante.
- **Routes admin** : `GET /feeds/line-registry` (5 derniers runs par groupe, le plus récent d'abord,
  `LineRegistryPassReport`) et `DELETE /feeds/line-registry/{datasourceConfigName}` (remise à zéro d'un groupe).
  `DatasourcePurgeService` remet à zéro les groupes de la source purgée. Chaque fusion est aussi journalisée en
  `INFO` (`Feed line registry of <groupe>: ...`), niveau que la bêta et la prod ne gardent pas (`org.open4goods` à
  `warn`, GOU-1815) : lire les rapports par le workflow `referenceDatasetsSnapshot.yml`, `route=feeds/line-registry`
  (GOU-5715, `docs/operations/reference-datasets-snapshot.md`).
- **Changements volatils (GOU-5714)** : `feedservice` donne à chaque colonne un type (`FeedLineColumns` : prix,
  stock, URL, date, image, autre), d'après la configuration CSV du flux puis les colonnes par défaut du parsing ; une
  image `images2.productserve.com` garde un second hash sans `feedId`. L'empreinte ne change pas. Dans l'échantillon,
  parmi les lignes changées d'un GTIN à une ligne : `volatileOnly` (seuls prix, stock, URL ou date diffèrent, le
  `feedId` d'une image mis à part) et `awinImageFeedIdOnly` (seul ce `feedId` diffère). Sur toutes les lignes :
  `singleLineChanged` et `multiLineChangedLines` (lignes changées ou nouvelles d'un GTIN connu à plusieurs lignes).
  Chaque compteur a sa version `...InCategory`, `null` si les catégories sont inconnues. Part estimée
  `volatileShareInCategory` et `volatileShareOutOfCategory` : `(multi + volatileOnly / sampledChanged × single) /
  (multi + single)`, les lignes des GTIN à plusieurs lignes comptées comme volatiles (borne haute pour elles). Seuil
  de décision : 30 % (rang 11 du backlog 1.1.1, mesure GOU-5706). Un échantillon écrit avant GOU-5714 n'a pas le hash
  sans `feedId` : à la première passe après le déploiement, une image Awin changée par son seul `feedId` compte comme
  un vrai changement (le type d'une colonne se lit dans la lecture la plus récente).
- **Mémoire** : le tas ne grandit pas avec le nombre de lignes (tri par morceaux de 262 144 enregistrements puis
  fusion). Mesure : `mvn -q --offline -pl api test -Dtest='FeedLineRegistryServiceTest#theHeapDoesNotGrowWithTheEntries'
  -Dfeed.line.registry.entries=5000000 -DargLine=-Xmx48m`. Le 30/12/2026, pour 5 M de lignes : tas de 30 Mo après GC
  (comme pour 10 000), état de 114 Mo, fusion de 6,6 s ; jusqu'à 4 fois l'état sur disque pendant la fusion.
- **Mode `on` (GOU-5707, éteint partout)** : une ligne identique hors de nos catégories est sautée avant
  `parseCsvLine`, et compte comme lue. Son empreinte n'est valide qu'une fois sa fiche écrite dans Elasticsearch, et si
  l'offre que la fiche montre est la sienne (`PriceAggregationService.showsFragment`, après le dernier fragment du lot) :
  `DataFragment.onWritten` suit l'écriture complète ou partielle jusqu'à `IndexationQueue.done`, qui ne confirme que les
  éléments écrits. Le run est fusionné quand ces écritures sont finies (`WriteProgress`, contrôle chaque minute). Toute
  nouvelle voie d'écriture des fragments doit transmettre `onWritten`, sinon ses lignes repassent à chaque fois. Règles :
  ADR 0030, décision 9.
- **Retrait des offres absentes (`on`, GOU-5708)** : une offre garde son `expiresAt` tant que le registre tient son GTIN
  dans son groupe. Quand il le lâche, l'offre perd `expiresAt` et retrouve les règles de toute offre (2 jours, lecture de
  flux si `by-feed-read` est `on`) : tant que le registre est `on`, aucune offre n'est retirée plus vite que sans lui.
  Une offre peut en revanche être masquée le temps d'une passe : celle d'une ligne sautée, quand une seconde ligne du
  même état apparaît sur sa fiche (voir plus bas). Au retour à `off` avec `by-feed-read: on`, une offre sautée par la
  dernière passe complète part à la prochaine agrégation de sa fiche : une passe doit suivre le redémarrage aussitôt.
  - Le registre lâche un GTIN absent d'une passe **prouvée** complète et valide (`OfferExpiryByFeedRead.verdict`,
    `by-feed-read: on` seulement, attendu 15 minutes au plus après la fin des écritures), sinon 48 h après sa dernière
    vue : flux coupé, en chute de volume, en panne, run qui n'a pas noté toutes ses lignes, run qui n'a pas lu lui-même
    chaque flux de sa passe (rouvert sous le même id après sa fusion, une remise à zéro ou la perte de ses fichiers).
    Un groupe qui n'est plus lu est fusionné par l'horloge (`NO_READ`, un seul rapport gardé). Une fusion faite pendant
    qu'un autre run du groupe est ouvert ne retire rien.
  - `FeedLineAbsentOffers` (chaque minute, 20 000 fiches au plus) retire `expiresAt` aux offres du groupe vues avant la
    fusion, recalcule les prix et écrit par le script de `PriceExpirySweepService`, gardé par `lastChange` ; une fiche
    changée entre-temps est reprise à la minute suivante.
  - **Pendant un batch** (GOU-5871), complet ou d'une verticale, `FeedLineAbsentOffers` ne lit ni n'écrit aucune fiche :
    la minute est sautée, pas tenue (`BatchPause.awaitNoBatch` occuperait un des cinq fils du planificateur partagé).
    `BatchService.runningBatch()` est lu au début de chaque minute puis avant chaque page, jamais entre la lecture
    d'une page et son écriture ; un batch qui démarre en cours de minute l'arrête avant la page suivante. Après un
    batch, l'index des produits est rafraîchi avant la première lecture : une précaution, les fiches étant lues par
    identifiant, en temps réel, et non par une recherche (un batch fini entre deux minutes est donc lu à jour). Le
    temps sauté ne compte pas dans les 24 h de l'abandon (pauses gardées en mémoire, perdues au redémarrage).
    `ApiConfig` passe un `ObjectProvider<BatchService>`,
    demandé à chaque contrôle seulement et jamais hors `on` : `BatchService` dépend du registre par
    `FeedIndexingService`, une injection directe ferait un cycle. Deux lignes `INFO` par pause (`... paused`,
    `... resumed after a pause of N s`).
  - Un fragment agrégé ramène l'`expiresAt` des offres plus anciennes de son groupe sur la fiche à 2 jours après sa
    lecture (`PriceAggregationService.shortenFormerOffers`) : ligne en rupture avec un autre lien, changée d'état ou de
    langue, ou dont le prix a disparu sur le même lien sans rupture annoncée. Il ne le retire pas : le fragment peut
    être une seconde ligne du produit, la première, sautée, étant encore en vente.
  - Connu, non corrigé : une seconde ligne du **même état** que la ligne sautée (neuf à 20 EUR sautée, neuf à 30 EUR
    lue) masque la première jusqu'à la passe suivante, qui écrit les deux. `currentOffer` garde une offre par
    (datasource, état) parmi celles du dernier run (`FEED_RUN_WINDOW`), et l'offre sautée est plus ancienne. Tests
    `FeedLineSkippingTest.aSecondLineOfTheSameCondition...`.
  - En `by-feed-read: on`, `isExpired` et `FeedReadSweepService` demandent au registre, pas à la date, pour une offre qui
    porte `expiresAt` : expirée si son GTIN n'est plus dans l'état et qu'elle date d'avant la dernière passe complète
    fusionnée. Registre perdu : rien n'expire avant la première passe complète qui suit.
  - Toute nouvelle règle qui lit `expiresAt` passe par `OfferExpiryByFeedRead.honoursExpiresAt`, posé par `ApiConfig`
    en `on` seulement (`follow`). Limites connues : ADR 0030, section "Left open after lot 3b".
- **Une erreur du registre n'arrête jamais une lecture** : `FeedIndexingService` journalise la première et ignore les
  appels suivants de cette lecture.

## Clé de flux des offres (GOU-4802)

Une offre (`AggregatedPrice`) porte `feedKey`, la clé du flux qui l'a lue : nom de la configuration de datasource et
libellé de l'URL du flux (`FeedKeys.fromLabel`, feedservice), jamais l'URL ni sa clé d'API. `datasourceName` est le nom
affiché (`darty.com`), que plusieurs flux peuvent donner. Ce n'est pas `DataSourceProperties#getFeedKey()` (clé
catalogue d'un réseau d'affiliation). `FeedIndexingWorker.parseCsvLine` la pose sur le `DataFragment`, qui va en
mémoire jusqu'à l'agrégation (file de `DataFragmentStoreService`, sans sérialisation) ; le constructeur
`AggregatedPrice(DataFragment)` la recopie. Une offre hors flux (crawl, microdata, complétion) n'en a pas.

`price.offerFeedKeys` (`keyword`) liste les `feedKey` des offres retenues de la fiche : une offre par (nom de
datasource, état), donc de deux flux du même nom seul celui de l'offre gardée compte, sauf quand GOU-4803 garde une
offre par flux (`price.feedOffers`, ci-dessous), dont les clés comptent aussi. Recalculé avec
`price.datasources` (`AggregatedPrices.refreshDatasources`), par les mêmes chemins (agrégation, balayage des prix
périmés, purge). `price.offers` est `enabled: false` (clé dans `_source` seulement) ; `price.minPrice.feedKey` est
mappé sans index, sinon le `strict` hérité refuserait la meilleure offre. Ajout additif posé au démarrage de l'api sur
le global, sur chaque index de verticale et sur le nouvel index d'une réindexation en cours, sans réindexation ; une fiche l'a à sa prochaine agrégation, au plus tard
un cycle de flux après le déploiement (offres de plus de 2 jours expirées). Pas de `@JsonIgnore` sur ces champs : les
mises à jour partielles et le balayage écrivent `price` par Jackson et le perdraient ; l'API publique ne sérialise
jamais `AggregatedPrice` (DTO du front-api). Testé sur ES réel par `ProductIndexOfferFeedKeysIT`.

Recette (connecteur ES, `count` sur `products`) : `term` sur `price.offerFeedKeys` avec la clé d'un flux donne les
fiches qui ont une offre de ce flux (lot 3 de GOU-4800, GOU-4803).

## Expiration des offres par lecture de flux (GOU-4803, GOU-4952, GOU-4953)

Lots 3 et 4 de GOU-4800. Une offre expire quand tous les fichiers de son groupe (même `datasourceConfigName`) ont été
relus validement sans elle, dans une même passe commencée après elle : `offre.timeStamp` < début de la dernière passe
complète du groupe (`expiredBefore`). ManoMano répartit son catalogue sur 36 fichiers et y déplace ses produits d'une
nuit à l'autre : un fichier qui ne donne plus une offre ne prouve rien tant que les autres ne sont pas relus. Le
plafond de 2 jours (`VALID_UNTIL_DURATION`) reste. `OfferExpiryByFeedRead` (bean de `OfferExpiryConfig`)
la porte ; `PriceAggregationService` l'applique sur ses trois chemins : agrégation temps réel
(`AggregationFacadeService`), offres fusionnées du batch (`BatchService`, `BatchOfferMerger`) et balayage des prix
périmés (`PriceExpirySweepService`).

- **Passe complète** : chaque fichier attendu par la passe (configuré à son début) a une lecture valide mise en file par
  cette passe. Un fichier retiré de la configuration ne bloque donc pas le groupe, et ses offres expirent avec les
  autres. Fichier en échec, interrompu, non réglé, en chute de volume ou jamais lu (api redémarrée, flux déjà en file
  d'une passe précédente) : la passe reste incomplète, rien n'expire, la passe complète d'avant s'applique toujours. Une
  lecture lancée à la main ne complète aucune passe : un produit déplacé entre-temps pourrait manquer à tous les
  fichiers. La première cause est écrite sur la passe dans le journal (`FeedPass.incompleteBy`) : `RESTART` (file,
  lecture en cours ou lecture en attente de réglage perdues par un redémarrage ; retirée quand la passe reprend,
  GOU-5539), `READ_FAILED`, `BATCH_FAILED` (lot
  d'agrégation en échec), `SETTLE_TIMEOUT`, `VOLUME_DROP`, `NO_REFERENCE`, `NOT_EXHAUSTIVE`, `NO_URL`. `NOT_READ`
  (passe remplacée par une plus récente alors qu'un fichier n'avait pas de lecture réglée) est déduite au moment du
  compte.
- **Date d'import du flux (GOU-5190)** : `FeedRead.importedAt` et `AggregatedPrice.importedAt` disent quand le réseau (Awin,
  colonne `Last Imported`, UTC) a importé le fichier. Seconde date, pour l'affichage et le diagnostic : aucune règle
  d'expiration ne la lit, `timeStamp` reste la date de lecture. La liste Awin en mémoire date de son dernier chargement (01:43, ou un créneau de relecture, GOU-5439), donc cette
  date peut être plus ancienne que celle du fichier lu. Un flux figé, écarté par `max-import-age` (`30d` en bêta et en prod,
  voir `services/feedservice/README.md`), ou un flux écarté par son `Feed ID` (`exclude-feed-ids`, GOU-5257), n'est
  pas attendu par la passe de son marchand, comme un fichier retiré.
- **Groupe d'un seul fichier** : pas de déplacement possible. Règle par fichier de GOU-4803 : toute lecture valide depuis
  le début de la passe, même lancée à la main, fait expirer les offres vues avant le début de cette lecture, sauf si
  la passe est marquée `NOT_EXHAUSTIVE`.
- **Limite** : un groupe dont les fichiers viennent de plusieurs réseaux, avec un réseau dont le catalogue n'a pas pu
  être chargé, n'attend que les fichiers des autres : ceux du réseau absent passent pour retirés.
- **Lecture valide** : une des `okReads` du journal, réglée (`settledAt`, ci-dessus) et dont
  `offersIndexed` atteint `min-volume-ratio` fois la médiane des lectures `OK` d'avant (`okReadsBefore`, au plus 3).
  Une lecture sans lecture `OK` avant elle n'a pas de volume de référence : elle n'est pas valide. Une lecture
  `FAILED`, `INTERRUPTED`, non réglée (lot en échec compris) ou en chute de volume ne fait rien expirer. Un `WARN` par lecture écartée (`makes
  no offer expire`). Un groupe sans passe complète, ou une offre sans `feedKey` (crawl, microdata), garde la règle des
  2 jours.
- **Fichier non exhaustif** (GOU-5035) : un réseau coupe un gros catalogue à un nombre rond de lignes, toujours le même,
  donc sans chute de volume. Une lecture est plafonnée (`FeedRead.capped()`) quand `linesRead` ≥ 10 000 et que
  `linesRead % 10 000` vaut 0 ou 9 999, ou quand `linesRead` va de 999 900 à 1 000 000 (plafond probable, à un nombre
  variable juste sous le million : 999 913, 999 995). Une lecture plafonnée, ou précédée d'une lecture `OK` plafonnée encore gardée au
  journal (5 de passes par fichier, et 5 hors passe), n'est pas valide : la passe du groupe est incomplète (`NOT_EXHAUSTIVE`), un groupe d'un seul
  fichier n'expire rien non plus, et leurs offres gardent la règle des 2 jours. Une passe marquée ainsi le reste, même
  quand le journal a oublié la lecture plafonnée. Ni liste de marchands ni réglage.
- **Affichage** : `price.offers` garde une offre par (nom de datasource, état), par la règle d'avant (`currentOffer` :
  ancre sur l'offre la plus récente, fenêtre de 12 h, prix le plus bas).
  - `off` et `dry-run` : calculée depuis `price.offers` seul, exactement comme avant GOU-4803 ; `minPrice`,
    `offersCount` et les historiques aussi. Exception en `dry-run` : un couple relu hors passe (ci-dessous).
  - `on` : un seul `currentOffer` sur toutes les offres valides du couple, celles de `price.feedOffers` comprises.
    Quand la passe d'un groupe expire son offre, celle d'un autre flux du même nom peut prendre sa place.
- **Offres des autres flux** (`price.feedOffers`, `enabled: false`, jamais servi par front-api) : en `dry-run` et
  `on`, par (nom, état), l'offre courante de chaque flux autre que celui de l'offre affichée, parmi les offres
  valides (2 jours ; plus l'expiration par lecture en `on`). En `dry-run`, stockage pour la mesure de la PR 2,
  candidat à l'affichage seulement pour un couple relu hors passe ; en `on`, candidates à l'agrégation suivante. `price.offerFeedKeys` compte aussi
  leurs clés (dans les deux modes). En `off`, rien n'y est gardé : celles d'un ancien `dry-run` sont ignorées et le
  champ est vidé à la prochaine agrégation, pour que leurs clés ne restent pas dans `offerFeedKeys`.
- **Lecture hors passe** (GOU-5438 ; `passStartedAt` nul : `POST /feeds/by-key`..., relecture ciblée) : **exige au moins
  `dry-run`**. En `off`, les offres des autres flux ne sont pas connues : l'offre relue compte comme une nouvelle passe,
  à moins de 12 h l'ancien prix bas masque une hausse, au-delà les offres des autres flux du marchand sortent de la
  fenêtre. En `dry-run` et `on` (`PriceAggregationService.addReadOffer`) :
  - l'offre relue remplace, pour son couple, celle de **son flux** (`feedKey`), en hausse comme en baisse ; les lignes
    d'une même lecture restent en concurrence (`DataFragment.offPassReadStartedAt`, début de la lecture) ;
  - elle porte `AggregatedPrice.lastPassSeenAt`, la date de la dernière offre du couple lue par une passe (0 : aucune),
    et se place à cette date dans la fenêtre de 12 h (`runAt`), sans déplacer celle des autres flux. Le moins cher de
    l'offre relue et des offres des autres flux dans la fenêtre s'affiche. Son `timeStamp` reste sa vraie date : la
    règle des 2 jours, l'expiration par lecture et l'historique ne changent pas ;
  - à la passe suivante, l'offre relue part avec la fenêtre de la passe d'avant, ou est remplacée par celle que la passe
    lit dans son flux ;
  - `lastPassSeenAt` n'est que dans le `_source` de `price.offers` et `price.feedOffers` (`enabled: false`) :
    `setMinPrice` l'enlève de `price.minPrice`, au mapping strict. Aucun changement de mapping. Une offre sans
    `feedKey` (crawl, complétion) n'est pas concernée.
- **Écart de catégorie** : une offre d'une ligne d'une autre nature (GOU-4682) est aussi retirée de
  `price.feedOffers`, sans toucher l'historique.
- **Purge** : `DatasourcePurgeService` retire aussi de `price.feedOffers` les offres de la datasource purgée.

Propriétés `api.offer-expiry.*` (`OfferExpiryProperties`) :

| Propriété | Défaut | Rôle |
|---|---|---|
| `by-feed-read` | `off` | `off` : comportement d'avant (une offre par nom et état, 2 jours) ; `dry-run` : affichage d'avant, offres des autres flux stockées à part, un flux relu hors passe remplace son offre, rien n'expire par lecture ; `on` : offres de tous les flux candidates et expiration par lecture |
| `min-volume-ratio` | `0.7` | part de la médiane des lectures `OK` d'avant qu'une lecture valide atteint |
| `settle-timeout` | `PT6H` | attente maximale, après la fin d'une lecture `OK`, de l'agrégation de ses fragments ; au-delà, la lecture n'est jamais réglée (`WARN` `deferred to the next read`), sa passe reste incomplète et le balayage attend la passe suivante |
| `sweep-interval` | `PT5M` | délai entre deux passages du balayage par lecture (et avant le premier) |
| `sweep-delay` | `PT5M` | attente entre la dernière lecture réglée (`settledAt`) d'une passe complète et le balayage de son groupe ; à garder au-dessus du `refresh_interval` de l'index produits (80 s) (GOU-5311) |
| `sweep-page-size` | `500` | fiches lues, et écrites en `on`, par page du balayage d'un groupe |

### Balayage par lecture et mesure (PR 2)

`FeedReadSweepService`, bean de `OfferExpiryConfig` en `dry-run` et `on` seulement (condition `SweepEnabled` sur la
valeur liée : `off`, et le booléen YAML `off`, ne créent pas le bean ; rien ne tourne en `off`). Il tourne sur son
propre exécuteur à un fil (`feedReadSweepScheduler`, GOU-4953), hors du `TaskScheduler` partagé ; ce bean n'est pas
candidat à l'injection, pour que les autres `@Scheduled` gardent le partagé. À l'arrêt de l'api, le balayage en cours
s'arrête à la page suivante, ou à son écriture si elle échoue, sans rien enregistrer (GOU-4970). Toutes les
`sweep-interval` :

1. `settleReads()`, seul endroit qui règle les lectures (aussi à chaque page d'un balayage, qui peut être long).
2. Pour chaque groupe dont la dernière passe complète (`expiredBefore`) est plus récente que son dernier balayage, **un**
   balayage du groupe, quel que soit son nombre de fichiers. Le dernier balayage est lu dans le fichier de la mesure :
   une passe complétée, ou un balayage coupé, juste avant un redémarrage est donc balayé après. Un balayage en échec
   (Elasticsearch indisponible) est loggé en `ERROR` ; le groupe attend sa passe complète suivante, les autres groupes
   passent. Un groupe dont la dernière lecture de la passe est réglée depuis moins de `sweep-delay` est laissé à un
   contrôle suivant, sans retarder les autres (GOU-5311) : ses dernières fiches, sorties des files et écrites, ne sont
   visibles à la recherche qu'après le `refresh_interval` (80 s), et leurs offres fraîches seraient comptées expirées.
   **Ordre** (GOU-5871) : du groupe qui avait le moins d'`offers` à son dernier balayage à celui qui en avait le plus,
   puis les groupes jamais balayés ; à égalité, par nom. L'ordre ne vaut qu'entre les groupes prêts au même contrôle :
   un groupe prêt une fois un gros balayage commencé attend sa fin.
3. Balayage d'un groupe, à l'heure courante : `prefix` `<datasourceConfigName> | ` sur `price.offerFeedKeys` (fichiers
   retirés compris), pages `search_after` (tri `stableSortTieBreak`), mêmes champs lus que `PriceExpirySweepService`.
   Chaque page prend ensuite l'état d'offres plus récent encore dans les files d'indexation (`applyNewerOfferStates`,
   GOU-1709, avec son `lastChange`) : une lecture est réglée quand ses fiches sont remises à ces files (jusqu'à 5 000
   chacune), pas écrites. Sans cela, une fiche dont l'offre fraîche attend dans la file serait lue avec celle de la
   veille. La précondition de la méthode tient : rien ne change la fiche entre sa lecture et l'appel. En mémoire, les
   offres du groupe dans `price.offers` et `price.feedOffers` encore dans les 2 jours, et parmi elles celles vues avant
   le début de la passe (expirées).
4. En `on`, une fiche qui a une offre expirée la perd (sur une copie des prix : ceux d'un état en file sont partagés
   avec la fiche en file), `refreshPrices` recalcule ses prix (règle `on` complète) et le script de
   `PriceExpirySweepService` (`UPDATE_SCRIPT`, garde sur `lastChange`) écrit `price` et `offersCount`. `noop` si la
   fiche a changé depuis la lecture, ou si son état vient de la file : la mise à jour porte le `lastChange` de la file,
   que l'index n'a pas tant que la file n'a pas écrit ; l'agrégation suivante applique la même règle. En `dry-run`,
   rien n'est écrit.

Mesure, en `dry-run` comme en `on` : une ligne `INFO` par groupe (`Sweep of group ... : N products, N offers (N shown),
N expired (N shown), N moved shown, N updated, N noop, N failed, N of N previously expired came back`) et `GET
/feeds/expiry` (rôle admin, `FeedController`), la dernière mesure de chaque groupe, triée par nom :
`[{ datasourceConfigName, incompletePasses, expiredBefore, mode, products, offers, offersShown, expired, expiredShown, movedShown, updated,
noop, failed, previousExpired, cameBack, sweptAt, durationMs }]`, liste vide en `off`. `incompletePasses` compte par
cause les passes incomplètes parmi les 5 dernières du groupe ; un groupe jamais balayé n'a que ce champ. `offers` compte les offres du
groupe de `price.offers` et `price.feedOffers`, `offersShown` celles de `price.offers` seules (affichées) ;
`expiredShown` les expirées de `price.offers`. La part des offres affichées qui expirent est `expiredShown /
offersShown`. `movedShown` compte les offres affichées que la règle par fichier aurait fait disparaître et que la règle
par groupe garde : l'offre d'un autre fichier du groupe, même nom et même état, n'était plus dans la dernière lecture
valide de ce fichier, terminée avant que l'offre affichée soit vue (ou l'offre affichée elle-même, relue à la main sans
elle). Un produit passé dans un fichier lu avant l'ancien n'y compte pas : il n'aurait pas disparu. `cameBack` compte
les fiches que le balayage d'avant du groupe laissait sans offre fraîche du groupe (`previousExpired`, au plus 10 000
gardées par groupe) et auxquelles la passe en a redonné une : une borne haute des expirations à tort, toutes causes
confondues (lot en échec, `product lookup failed`, fiches rejetées par Elasticsearch, mise à jour perdue, offre retirée
puis remise par le marchand). Le dernier balayage de chaque groupe et les fiches retenues pour `cameBack` sont écrits
après chaque balayage dans `offer-expiry-measure.json`, à côté du journal (`JsonStateFile`, écriture atomique) : un
redémarrage les garde. Fichier absent ou illisible (alors renommé `.corrupt-<ms>`) : mesure vide, l'api démarre. Lecture et décision : [runbook](../docs/operations/offer-expiry-by-feed-read.md).

**Pause pendant un batch** (`BatchPause`, GOU-5871), complet ou d'une verticale, en `dry-run` comme en `on` :
- Signal : `BatchService.runningBatch()`, la place de `BatchSlot`, libérée même si le batch échoue. Pas
  `BatchRunningMarker`, que tiennent aussi les lectures de flux, les sauvegardes, l'open data et le nettoyage. Un batch
  en attente compte : rien ne passe entre deux batchs qui s'enchaînent.
- Le contrôle se fait avant chaque groupe, avant de lire sa dernière passe complète et l'heure, puis avant la recherche
  de chaque page, jamais entre la lecture d'une page et son écriture. Le balayage reprend à la même page avec ses
  compteurs. `settleReads()` continue chaque seconde. L'arrêt de l'api met fin à la pause : rien n'est enregistré, le
  balayage est refait après le redémarrage.
- Après la pause, l'index des produits est rafraîchi (`_refresh`). Le batch écrit des prix sans toujours avancer
  `lastChange` : une fiche lue dans sa version d'avant passerait la garde du script et écraserait ces prix.
- En `on`, l'index est rafraîchi avant la première page de **chaque groupe balayé**, batch vu ou non (GOU-5892) : un batch
  commencé et fini entre deux contrôles ne provoque pas de pause. Un seul rafraîchissement par groupe (la pause d'avant
  le groupe n'en fait pas en plus), sauf si un batch démarre pendant celui-ci. S'il échoue (shard en échec compris),
  `WARN` `Sweep of group ... not started, index ... not refreshed` : rien n'est lu ni noté, le contrôle suivant reprend
  le groupe. En `dry-run`, seule une pause rafraîchit l'index.
- Les offres restent comptées à l'heure du début du balayage. Les prix écrits en `on` sont calculés à cette heure plus la
  durée des pauses, pour ne pas garder une offre qui a dépassé les 2 jours entre-temps. `durationMs` ne compte pas les pauses.
- Journal : une ligne `INFO` au début (`... paused: <batch> in progress`) et une à la fin (`... resumed after a pause of
  N s`), logger `BatchPause`. `BatchPause` sert à tout traitement long qui doit laisser passer le batch ; le bean
  (`OfferExpiryConfig`) ne demande `BatchService` qu'à chaque contrôle, donc sans dépendance circulaire.

Pas de plafond de fiches par passage, contrairement à `PriceExpirySweepService` : le balayage d'un gros groupe occupe
son fil le temps de lire toutes ses fiches, les autres groupes attendent.

`isExpired`, appelé pour chaque offre à chaque agrégation, ne prend aucun verrou tant que le journal n'a pas changé : le
seuil du groupe est mémorisé avec la version du journal (`FeedReadJournalService.version`), et le réglage des lectures
revient au balayage (GOU-4953).

Avant de passer en `on` :
- Mesure : au moins deux passes complètes (trois nuits si le journal n'a pas encore de lecture `OK` d'un fichier : la
  première sert de référence de volume), pour que `cameBack` ait un balayage d'avant par groupe (`previousExpired` à 0
  veut dire rien à comparer, pas un flux sans risque).
- Changer de mode demande un redémarrage, qui perd les lectures en attente de réglage (passe comptée `RESTART`). Une
  passe déjà balayée ne l'est pas une seconde fois dans le nouveau mode. Les lectures réglées avant restent dans le fichier
  du journal avec leur `settledAt` : `dry-run` règle et écrit les lectures comme `on`, `off` jamais. De `dry-run` à
  `on`, l'agrégation applique donc tout de suite la dernière passe complète de `dry-run` à chaque fiche qu'elle
  agrège, sans balayage pour elle ; de `off` à `on`, l'expiration part de la première passe complète après le
  redémarrage.
- Mise à jour perdue, antérieure à GOU-4803 : `multiGetForAggregation` ne lit que l'index, pas les files d'indexation.
  Deux agrégations d'une fiche avant l'écriture de la première laissent une offre avec sa date d'avant. Aujourd'hui elle
  reste 48 h ; en `on`, la passe complète de son groupe la fait expirer jusqu'à la lecture suivante. En `dry-run`,
  `cameBack` de `GET /feeds/expiry` en donne une borne haute (avec les autres causes).
- Fragment ignoré parce que la lecture de sa fiche a échoué (`product lookup failed`) : la lecture du flux est réglée
  quand même, contrairement à un lot en échec. Une fiche toujours illisible empêcherait sinon toute expiration de son
  marchand. `cameBack` compte ces fiches.

## Agrégation temps réel des fragments

`DataFragmentStoreService.aggregateAndstore` (GOU-1700) lit les produits du lot par identifiant numérique
(`ProductRepository.multiGetForAggregation`), jamais par la chaîne GTIN brute. Cet identifiant est
`BarcodeValidationService.toProductId(gtin)`, la valeur du GTIN assaini, celle sous laquelle
`IdentityAggregationService` indexe le produit (GOU-1841) : `07333394145372` et `7333394145372`, un UPC-A avec ou sans
zéros de tête, un ISBN-10 (`2726862217`) et son ISBN-13 (`9782726862216`) désignent le même document. Un fragment au
code-barres invalide est ignoré. Un produit n'est créé que si Elasticsearch le déclare absent ; un fragment dont la
lecture a échoué est ignoré (log `error`), il ne recrée jamais le produit. Le GTIN référentiel du produit reste le
GTIN assaini : `AttributeRealtimeAggregationService` ne l'écrase plus avec la forme brute d'un fragment (ISBN-10), qui
reste seulement dans `gtinInfos`.

Deux offres d'un même produit ne se perdent pas l'une l'autre (GOU-5665). La garantie a deux parties.
- **Même fil.** La file des fragments a une partition par worker (`dataFragmentworkers`). Le partitionnement se fait
  par `toProductId(gtin)`, jamais par la chaîne brute : `07333394145372` et `7333394145372` vont au même worker, qui
  agrège un produit après l'autre. La capacité (`datafragmentQueueMaxSize`) est partagée entre les partitions. Les
  positions restent globales : `aggregatedThrough` et `lostSince` gardent leur sens, et l'arrêt (GOU-5092) vide toutes
  les partitions. Avec un seul worker, qui est la configuration de la prod, il y a une seule partition et aucun calcul
  d'id à la mise en file.
- **Relire ses écritures.** `ProductRepository.pendingWrites` suit les id dont une écriture, complète ou partielle,
  attend encore dans une file produits. Le suivi commence à la mise en file et s'arrête au `done` du lot, que
  l'écriture ait été faite, refusée ou en échec, ou au `drain`. Un produit refusé à l'entrée de la file n'est pas suivi.
  Les fragments d'un tel id sont agrégés après le reste du lot, une fois l'écriture finie
  (`ProductRepository.awaitWritten`). Ils relisent alors la fiche écrite, jamais l'objet encore en file. Les autres
  GTIN du lot n'attendent pas. Au-delà de `WRITE_WAIT` (5 min), ces fragments sont perdus et comptés comme tels
  (`FragmentProgress.lostSince`).
- **Un seul partiel par produit et par lot.** Un lot n'envoie qu'une mise à jour partielle par produit, avec son état
  final. Il n'en envoie aucune pour un produit qu'il écrit aussi en complet : passée par l'autre file, cette mise à
  jour partielle pourrait être écrite après l'écriture complète et remettre un prix plus ancien.
- **Limites.** Les écritures du batch et de `ReferenceProjectionService` passent par la même file complète. Elles sont
  donc suivies : une offre attend qu'elles soient écrites. En revanche, elles écrivent une version lue bien avant, et ce
  risque reste hors de cette garantie. `forceIndex` écrit en direct et n'est pas suivi.
- **Test.** `DataFragmentStoreServiceIT` force la course sur un vrai Elasticsearch : la première lecture ou la première
  écriture est retenue jusqu'à la seconde lecture.

`TaxonomyRealTimeAggregationService` garde la verticale courante quand le groupe EPREL du produit
(`eprelDatas.productGroup`) figure dans ses `eprelGroupNames` : ni un jeton `excludingTokensFromCategoriesMatching`
porté par une autre datasource, ni une catégorie qui ne correspond plus ne la retirent. EPREL n'attribue jamais seul
une verticale. Dénombrement et reprise des produits touchés :
[runbook](../docs/operations/product-recreation-recovery.md).

Avec `categoryVoteEnabled: true` dans `verticals/_default.yml` (GOU-2256, désactivé par défaut), la verticale sort
d'un vote entre datasources au lieu de "première catégorie trouvée, un seul jeton d'exclusion suffit" : une
verticale gagne si ses voix pour dépassent strictement ses voix contre, et le groupe EPREL garde la priorité. Règle,
choix ouverts et populations touchées : [verticals/README.md](../verticals/README.md). La `nature` est calculée
après, sans changement.

Puis les titres (GOU-3313) : `VerticalsConfigService.getVerticalForProduct` retire la verticale des catégories quand plus
de la moitié des `offerNames` distincts (normalisés comme les catégories) contiennent un `excludingPatternsFromTitles`
de la verticale sans `keepingPatternsFromTitles`, sauf si le groupe EPREL la confirme. Le titre d'un fragment entrant
est ajouté par `NamesAggregationService`, après ce service : il compte à l'agrégation suivante.

Puis la catégorie Icecat (GOU-3919) : une verticale à `icecatCategoryRequired: true` (`laptop`) est retirée quand
`externalIds.icecatCategoryId` diffère de l'`icecatCategoryId` de sa matrice ; EPREL ne la garde pas. Sans catégorie
Icecat (produit absent d'Icecat ou pas encore complété), la règle des catégories s'applique seule.
`IcecatCompletionService` écrit cet identifiant avec `externalIds.icecat`, avant l'agrégation du fragment.

Après la verticale, `onProduct` calcule `nature` (`ProductNature`, GOU-2233) avec
`VerticalsConfigService.getNatureForCategories`, à partir des `datasourceCategories` normalisées. Clés de
`verticals/_default.yml` : `natureNeutralCategoryFragments`, fragments retirés de chaque catégorie avant la recherche ;
`sparePartCategoryMarkers` donne `SPARE_PART`, qui l'emporte ; `accessoryCategoryMarkers` donne `ACCESSORY`. Aucun
marqueur : champ absent. Les marqueurs de composant PC (`BOITIER PC`, `COMPOSANT PC`, `COMPOSANTS PC`,
`INFORMATIQUE | COMPOSANTS |`, GOU-2317) ne servent qu'au vote des verticales : ils sont aussi des fragments neutres,
donc la nature ne change pas (`PcComponentMarkersTest` dans `verticals`). `natureMinMarkedCategoryShare` (0,5 par défaut, GOU-2284) est la part minimale des catégories distinctes
normalisées qui doivent porter un marqueur ; en dessous, champ absent. Il a été fixé d'après le dry-run de la reprise
(GOU-2234, GOU-2284 : 0 marquait 5,8 % de produits en plus, presque tous des faux positifs), qui le passe en paramètre de `getNatureForCategories(categories, minMarkedShare)`. Un produit qui a une verticale n'a jamais de `nature`, même si EPREL l'y garde malgré une
catégorie "accessoire". La nature est recalculée, donc effacée au besoin, à chaque agrégation complète. La mise à
jour partielle d'une ligne de flux inchangée n'envoie que `lastChange`, `price` et `offersCount` : elle ne touche pas
à `nature`. Ce champ ne change ni la verticale ni le score.

Un attribut `NUMERIC` de suffixe `W` (`POWER_CONSUMPTION_*`, `OVEN_POWER`) est indexé en watts : `parseValue`
convertit d'abord les kW, mW et les énergies par heure (`0,85 kWh/h` donne 850). Une énergie (`0,5 kWh`, `84 kWh/an`)
n'est pas une puissance : la valeur est refusée, donc absente. Une valeur sans unité est lue en watts, sauf si
`parser.sourceUnits` donne l'unité de son attribut brut : `POWER_CONSUMPTION_TYPICAL` lit en kWh/h la consommation
horaire EPREL des climatiseurs (`COOLINGCHARACTERISTICS-HOURLYELECTRICITYCONSUMPTION`, GOU-2315). Retirer l'entrée
rend l'ancienne lecture. Une source qui ne se lit plus ne vote pas : sa `cleanedValue` est vidée, l'ancienne ne reste
pas. Les valeurs déjà indexées sont relues au batch de 13 h, qui réagrège chaque verticale.

Un attribut peut lire des drapeaux oui/non (`parser.flagValues`, GOU-3031) : nom de l'attribut brut vers la valeur
qu'il donne quand il vaut "true". `withCombinedFlags` remplace ces attributs bruts par un seul attribut, nommé
d'après la clé, avec une source par datasource : les valeurs de ses drapeaux à "true", jointes par "-" dans l'ordre
de la map, puis lues par le parser de l'attribut. Sans lui, chaque drapeau était lu seul ("true" rejeté) et l'attribut
indexé ne gardait qu'une source par datasource (égalité par nom de datasource). Des drapeaux tous à "false" ne donnent
aucune valeur. La `cleanedValue` de chaque drapeau brut devient sa valeur, ou "" s'il est faux. `CLIMATE_CLASS`
l'utilise pour les drapeaux EPREL (`CLIMATECLASSST` et `CLIMATECLASST` à "true" donnent "ST-T", lu ST).

Un attribut `NUMERIC` peut borner ses valeurs (`parser.minValue`, `parser.maxValue`) : une source hors bornes ne vote
pas (comme une valeur illisible). `parser.unitFactors` convertit une valeur écrite avec unité (`165 cm` donne 64.96
avec `cm: 0.3937`). `DIAGONALE_POUCES` les utilise (1 à 120 pouces) : un identifiant poussé sous la clé `DIAGONALE`
(Rakuten `PRD_PM255575188`) ou des cm sans unité ne sont plus indexés (GOU-2377).

Un attribut `NUMERIC` qu'aucune source ne donne (aucune valeur lue, ou toutes hors bornes) peut être lu dans les
titres d'offres (`offerNames`) si son YAML a un bloc `titleExtraction` (GOU-3033) : `patterns` (expressions
insensibles à la casse, groupe nommé `value`, groupe `unit` facultatif), `ignoredWordsBefore`, `ignoredWordsAfter`,
`linkingWords`, `selection` (`LARGEST` par défaut, ou `FIRST`) et `minVotes`. Chaque titre distinct (sans tenir compte
de la casse) vote pour une valeur, lue par le parser de l'attribut (`unitFactors`, bornes) : "1 To" donne 1024 comme
dans une source. Un mot ignoré juste avant ou juste après un motif l'écarte ("RAM 6 Go", "8 Go RAM", "SD 1 To"), les
séparateurs et les `linkingWords` (DE, D, OF) entre eux étant sautés ("6 Go de RAM"). Un mot des deux listes placé
entre deux valeurs qualifie la plus petite, la plus grande vote : 128 dans "6 Go RAM 128 Go", 512 dans
"512Go RAM 12 Go" et "12 Go de RAM + 512 Go" (GOU-3206). Avec `alternativeMaxRatio`, deux valeurs différentes
séparées par une seule barre oblique, la plus grande au plus ce nombre de fois la plus petite, sont des capacités au
choix : le titre ne donne alors aucune valeur, ni pour le vote ni pour `excludeMismatchedOffers` (GOU-4059, 4 pour
`STORAGE_CAPACITY`). Le titre joom.com "12 Go RAM + 256 Go/512 Go ... 12+256GB" ne vote donc plus 512, et
"6Go/128Go" (rapport 21, RAM puis stockage) donne toujours 128. Les valeurs écartées par un mot ignoré ou par le
parser n'en font pas partie, et "12/128GB" ne lit que 128. La valeur retenue doit avoir la majorité stricte des titres qui ont
voté, sinon l'attribut reste absent. Quand les offres en cours (`price.offers`) donnent une valeur, chaque marchand
vote une fois, avec la majorité stricte de ses propres titres, et `minVotes` compte des marchands (GOU-4036) : un
marchand qui donne le GTIN d'un produit à des lignes d'autres modèles (Certideal, iPhone 17 sur l'iPhone 16
195949821967) ne pèse plus un vote par titre. Les titres de `offerNames` ne votent que si aucune offre en cours ne
vote. Sa source unique s'appelle `offerNames` (`dataSourcename`), avec le texte lu
dans le premier titre qui l'a donnée. `STORAGE_CAPACITY` (smartphones) l'utilise, avec des bornes de 2 à 4096 Go et
les To convertis en Go.

Avec `excludeMismatchedOffers: true` dans son bloc `titleExtraction` (GOU-4045, `false` par défaut, activé sur
`STORAGE_CAPACITY` par GOU-4057),
l'agrégation des prix (`PriceAggregationService.dropMismatchedOffers`) écarte une offre dont le titre, lu par les mêmes
règles, donne une autre valeur que celle indexée sur la fiche (comparée en nombre : "1 To" vaut 1024) : l'offre
Certideal "iPhone 17 Pro 256 Go" sur l'iPhone 16 128 Go 195949821967. L'attribut est élu avant (le service
d'attributs précède celui des prix dans la chaîne). Une offre sans valeur lisible et toutes les offres d'une fiche sans
valeur indexée restent. Contre la circularité, une offre n'est écartée que si une autre datasource que son marchand
porte la valeur : une source de l'attribut qui la donne (EPREL, un flux), ou, pour une valeur lue dans les titres, un
marchand des offres en cours dont la majorité des titres la donne. Les anciens titres d'`offerNames` ne portent aucun
marchand. Chaque offre écartée donne une ligne INFO du logger d'agrégation (datasource, GTIN, valeur lue, valeur de la
fiche). La mise à jour partielle d'un fragment inchangé passe par `AggregationFacadeService.updatePrices`, avec la
verticale ; le balayage des prix périmés et la fusion des offres du batch (sans verticale) n'écartent rien.

Sur une fiche de verticale, l'agrégation des prix ne retient pas non plus l'offre d'un fragment dont **sa propre
catégorie** (`DataFragment#getCategory`) porte un `sparePartCategoryMarkers` ou un `accessoryCategoryMarkers`
(`PriceAggregationService.dropOfferOfAnotherNature`, GOU-4682) : la batterie Certideal ("APPAREILS ELECTRONIQUES |
TELEPHONIE | BATTERIES NEUVES", 44,99 €) sur l'iPhone 15 0195949036781. La catégorie est lue comme pour la `nature`
(`VerticalConfig#offerCategoryNature` : normalisée, `natureNeutralCategoryFragments` retirés), avec en plus les
`offerNeutralCategoryFragments` de `_default.yml` (`& ACCESSOIRES` : JPG range de vrais smartphones sous "SMARTPHONES |
TELEPHONES PORTABLES & ACCESSOIRES"), qui ne changent pas la nature. L'offre déjà stockée de la même ligne (même
datasource, même URL ou même titre) part avec elle ; une ligne INFO par offre écartée. Une fiche sans verticale garde
l'offre. La règle s'applique quand la ligne revient du flux (agrégation complète ou mise à jour partielle) : le batch
seul ne la rejoue pas, l'offre stockée n'ayant pas de catégorie.

Pour chaque offre écartée, par cette règle ou par `excludeMismatchedOffers`, `PriceAggregationService.purgeHistory`
retire de `newPricehistory`, `occasionPricehistory`, `newMerchantPricehistory` et `occasionMerchantPricehistory` les
points de même datasource et de même prix : l'historique se répare à l'agrégation suivante, sans purge manuelle. Un
point sans datasource (antérieur à GOU-3000) reste.

Sur une fiche de verticale, après la réduction à une offre par (marchand, condition), `refreshPrices` écarte aussi les
offres **aberrantes** par rapport à la médiane des **autres** offres de la même condition (neuf, ou occasion et
reconditionné ensemble) (`PriceAggregationService.dropOutlierOffers`, GOU-4683), seuils `priceOutliers` de
`_default.yml`, surchargeables par verticale (`PriceOutliersConfig`, tout éteint par défaut en Java) : d'abord un prix de
façade (valeur exacte de `facadePrices`, 9 999 €, au-dessus de `highRatio` fois la médiane d'au moins une autre offre
qui n'est pas un prix de façade : deux offres à 9 999 € ne se gardent pas l'une l'autre),
puis un prix haut (> `highRatio` fois la médiane d'au moins `highMinOtherOffers` autres), puis, sur les offres
restantes, un prix bas (< `lowRatio` fois la médiane d'au moins `lowMinOtherOffers` autres). L'offre sort des offres (donc
du meilleur prix, de l'offre mise en avant, de la fourchette et du JSON-LD), ses points d'historique sont purgés
(`purgeHistory`), une ligne INFO donne la raison ; elle revient avec sa prochaine ligne de flux et repasse la règle. Entre
deux offres seules, le prix ne dit pas laquelle est fausse : les deux restent (le miroir à 59,99 € sur le mini-frigo
`09331194927325`). Le balayage des prix périmés (sans verticale) n'écarte rien. Mesure et choix des seuils : commentaire
de `priceOutliers` dans `_default.yml`.

Un attribut qu'aucune source ne donne, ni ses titres (`titleExtraction`), peut prendre une valeur fixe dérivée d'autres
signaux si son YAML a un bloc `valueDerivation` (GOU-3349, `AttributeValueDerivation`) : `value` (la valeur donnée,
le code `YES`), `attributes` (clés de configuration ou noms bruts) lus avec `attributePatterns` sur la valeur brute de chaque
datasource, même si le parser de leur propre attribut la rejette ; `categoryPatterns` sur la catégorie marchande de
chaque datasource ; `titlePatterns` sur les titres d'offres, qui comptent seulement à partir de `minTitles` titres
distincts (2 par défaut, comparés sans casse). Les expressions sont insensibles à la casse et essayées sur le texte sans
accents ; le texte trouvé par une `excludedPatterns` est retiré avant ("nettoyage vapeur" n'est pas une cuisson). Une
source par signal : la datasource de l'attribut ou de la catégorie (nom `CATEGORY`), ou `offerNames`. Sans signal,
l'attribut reste absent : la valeur contraire n'est jamais déduite. `OVEN_STEAM_COOKING` (fours) l'utilise.
Une liste `valueDerivations` de ces blocs dérive l'un de plusieurs codes (GOU-4440) : chaque entrée qui trouve un
signal est candidate et écarte les codes de ses `overrides` ; la valeur n'est donnée que s'il reste un seul code, sinon
aucune (deux marchands en désaccord ne donnent rien). Une entrée `value: "NC"` ne donne aucune valeur et écarte
seulement ses `overrides` (un titre "combiné" peut écarter "1 porte") ; un code ainsi écarté n'écarte plus rien
lui-même (GOU-4939). Avec `categoryNeedsTitle: true` (GOU-4936, `false`
par défaut), la catégorie marchande d'une entrée ne compte que si au moins un titre répond à ses `titlePatterns`. Exemples : `LOADING_TYPE`,
`WASHING_MACHINE_TYPE`, `FREEZER_TYPE`, `REFRIGERATOR_TYPE`, `OVEN_INSTALLATION_TYPE` (GOU-4443).
Une entrée peut lister des datasources dans `overridesSources` (GOU-4448, vide par défaut) : un passage séparé, après
la dérivation, remplace la valeur indexée par la valeur dérivée seulement si la dérivation laisse ce seul code, si une
entrée de ce code avec `overridesSources` l'a trouvé dans une **catégorie marchande** (pas un titre ni un attribut),
si **toutes** les sources de la valeur indexée sont listées (une valeur portée aussi par EPREL ou Icecat reste) et si
la matrice admet `COMPUTED`. La provenance devient `COMPUTED` ; le log dédié garde la valeur remplacée
(`{KEY} of {gtin} overrides {valeur} from [datasource=brut]`), et la valeur brute reste dans `attributes.all`.
`overridesValues` (GOU-4462, vide par défaut : toute valeur) limite le remplacement aux valeurs indexées listées,
comparées sans casse. `OVEN_INSTALLATION_TYPE` : sur une valeur de `rakuten.com` seul, `BUILT_IN` et
`FREE_STANDING` (catégorie "cuisinière") se remplacent l'un l'autre ; "Intégré" y vaut `BUILT_IN` (GOU-5911).
Un signal numérique `numericRange` (GOU-4505) : `attribute` (clé d'un attribut indexé dans le même passage, `WIDTH`),
`sources` (datasources lues, `eprel` ; vide : la valeur élue), `min` et `max` inclus. Les valeurs nettoyées des
datasources listées, dans l'unité stockée (cm), doivent toutes être dans l'intervalle ; une source par signal, nommée
d'après l'attribut lu. Un tel signal remplace aussi la valeur indexée, comme une catégorie, pour une entrée qui liste
`overridesSources` ou `overridesSourceClasses` (classes de sources : `MERCHANT`, toutes les sources de la valeur doivent
en être). `LOADING_TYPE` et `WASHING_MACHINE_TYPE` : largeur EPREL ≥ 55 cm, hublot qui écarte le top ; ≤ 45 cm, top qui
écarte le hublot ; entre les deux, rien. Sur `LOADING_TYPE`, elle remplace le "Top" (ou "Frontal") d'un marchand
seul ; une valeur portée aussi par EPREL reste. Exception (GOU-4625) : le "Top-load" d'Icecat, seul ou avec un
marchand, est remplacé à 55 cm ou plus (`overridesSources: [icecat.biz]` et `overridesSourceClasses: [MERCHANT]` se
combinent : chaque source de la valeur doit figurer dans l'une ou l'autre liste). Le séchant de `WASHING_MACHINE_TYPE`
garde sa priorité ; il se lit aussi dans les attributs bruts EPREL `ENERGYCLASSWASHANDDRY`,
`RATEDCAPACITYWASHANDDRY`, `ENERGYANNUALWASHANDDRY` et `WATERANNUALWASHANDDRY` (ces deux derniers : ancien règlement,
GOU-4939), que seule une lavante-séchante porte.
`eprelGroups` (GOU-4939, vide par défaut : tout produit) est une condition, pas un signal : l'entrée ne compte que si
`eprelDatas.productGroup` du produit est listé, comparé sans casse ; un produit sans fiche EPREL n'y répond jamais.
`WASHING_MACHINE_TYPE` : une entrée `NC` limitée à `washingmachines` et `washingmachines2019`, avec une hauteur EPREL ou
Icecat de 100 cm au plus, écarte le séchant d'une catégorie ou d'un titre marchand. Une colonne lavage + séchage, dans
le même groupe EPREL, dépasse les bornes `HEIGHT` de la verticale : sans hauteur indexée, elle reste séchante.

### Slug produit figé

`NamesAggregationService` (GOU-1708) ne génère le slug (`names.url`, base du `fullSlug` de front-api) que s'il
manque pour une langue, ou si la verticale du produit diffère de `names.urlVertical`, la verticale mémorisée à sa
génération (`_none` pour un slug généré sans verticale). Un changement de nom ou d'attributs, ou
`forceNameGeneration`, ne change plus l'URL publique : ce flag ne régénère que titres et méta. `urlVertical` absent
(slug antérieur à GOU-1708) = inconnu : le slug existant est figé et la verticale courante est mémorisée au passage
suivant, sans migration. Un produit qui perd sa verticale garde son slug ; la lui rendre ne change pas l'URL. Les
anciennes URL continuent de rediriger en 301 par GTIN vers le slug canonique.

### Lots exclus

`ExclusionRules` exclut, cause `bundle`, un produit dont plus de la moitié (strictement) des `offerNames` distincts
vendent un autre appareil avec lui : four et plaque, cuisinière et hotte (GOU-5910). Le prix est celui du lot, la note
celle du four seul. La règle ne joue que dans une verticale qui déclare `bundleExclusionTerms` (`oven`), et une fiche
EPREL ne la lève pas. `ProductBundles` (`model`) lit les titres avec `SameProductProof` ; la preuve "même produit" et ses
`sameProduct.bundleTerms` ne changent pas (ADR 0027), mais une fiche exclue sort des groupes de doublons comme toute
autre. Le batch de la verticale applique la règle aux fiches déjà stockées. Retour arrière : retirer la liste, puis un
batch.

### Marques exclues

`brandsExclusion` (`_default.yml`, hérité par les verticales) est comparé sans casse ni accent
(`Product.isExcludedBrand`). Il s'applique aussi aux marques déjà stockées : `AttributeRealtimeAggregationService.onProduct`
vide la marque et les `akaBrands` puis les repropose avec les exclusions courantes, à chaque fragment modifié et au batch.
Les noms (`displayName`, `cardName`, `pageTitle`, `seoName`) qui commencent par une marque exclue sont régénérés,
même figés ; le slug, lui, reste figé. Les noms d'annonceurs Awin (`MANOMANO FR`, `FNAC FR`...) y figurent depuis
GOU-3006 : `merchant_name` a servi de marque jusqu'à GOU-2991.

Ni la mise à jour partielle d'un fragment inchangé (`DataFragmentStoreService` : prix, nombre d'offres et
`lastChange` seulement), ni le batch d'une verticale n'atteignent une fiche **sans verticale** : une exclusion ajoutée
après sa dernière agrégation complète y restait, avec un `lastChange` récent (GOU-4179 : 5 549 fiches SUPERMERCHANTEU,
SUPERMERCHANTPL, MULAN COSMETIC en bêta le 13/12, toutes sans verticale). Après les verticales,
`BatchService.sanitizeExcludedBrandsOutsideVerticals()` les réagrège par la chaîne standard
(`AggregationFacadeService.sanitizeExcludedBrandsOutsideVerticals`) : pour chaque marque de `brandsExclusion` de
`_default.yml`, les fiches sans verticale qui la portent en `attributes.referentielAttributes.BRAND`, la marque qui en
compte le moins d'abord, écrites par pages comme `sanitizeVertical`. `excluded-brand-cleanup.enabled` vaut `false` dans
le code et `application.yml` (comptage seul), `true` dans `application-beta.yml` et `application-prod.yml` (GOU-4187, après la
recette bêta GOU-4186) ; au plus `excluded-brand-cleanup.max-products` fiches lues par
run (200 000), la suite au run suivant (environ 9 M en bêta et 8,6 M en prod, surtout MANOMANO FR). Ligne
`Excluded brands outside verticals : ...` du logger `BatchService.timings` ; le `done : ...` d'`AggregationFacadeService` compte
les fiches lues, mises en file et rejetées. Une fiche que la chaîne rejette (`AggregationSkipException`, GTIN invalide)
garde sa marque et sera relue au run suivant ; son rejet n'est journalisé qu'en DEBUG, sans trace. Preuves : `AggregationFacadeServiceExcludedBrandsTest`
(chaîne réelle, fiches bêta), `ProductRepositoryExcludedBrandIT` (requête sur vrai Elasticsearch).

Une marque élue inconnue du référentiel de marques (`BrandService.reviewedCanonicalName` vide) cède la place à une
marque revue proposée par une autre source (`akaBrands`, première source par ordre de nom), sauf si elle vient d'EPREL
(GOU-4052) : un vendeur joom.com proposé en premier (`MULAN COSMETIC`, `SUPERMERCHANTPL`) gardait sinon la marque face au
fabricant nommé par les autres sources. Sans marque revue en face, la marque élue reste.

## Batch des verticales et indexation temps réel

Un seul batch à la fois, complet ou d'une verticale (`BatchSlot`, en mémoire, GOU-5091) :

- `POST /batch` et `POST /batch/{vertical}` répondent `409` pendant un batch ; `detail` nomme le batch en cours.
- `POST /batch/{vertical}` lance le batch en tâche de fond et répond `202` (GOU-5867) ; voir "Batch d'une verticale à
  la demande" ci-dessous. `POST /batch` (complet) dure autant que le batch et répond `200`.
- Le batch quotidien (`BatchService.scheduledBatch`, `batch.cron`, 13 h par défaut) n'est pas sauté : il attend la fin
  du batch en cours, avec un WARN dans les timings (`Batch waiting: ...`), et passe avant toute demande suivante. Il
  occupe pendant l'attente le fil du pool `@Scheduled` (5 fils) qu'il occupe ensuite pour tourner.
- Un second départ du même batch, `batch.evening-cron`, est éteint par défaut (`-`) ; en bêta, il part à 20 h du
  dimanche au jeudi (GOU-5869).
- Les entrées publiques (`batch()`, `batch(vertical)`, `scheduledBatch()`) prennent la place et le marqueur de
  déploiement, `startBatch(vertical, eprelReplay)` aussi ; `runAllVerticals()` et `runVertical(vertical)` font le
  travail, sans verrou. Un traitement interne n'appelle jamais une entrée publique.
- Le batch quotidien pose le marqueur dès l'attente : un redémarrage différé ne passe pas entre les deux batchs.
- Le marqueur et la place sont gardés jusqu'à l'écriture des produits que le batch a mis en file, échec compris
  (`ProductRepository.awaitQueuedProductsWritten`, GOU-5092). La borne est `indexation-config.batch-write-timeout`
  (10 min), avec un WARN dans les timings quand elle est atteinte. La file n'a pas besoin d'être vide : les flux
  l'alimentent en continu. La place est rendue après l'attente, sinon le batch suivant chargerait la version d'avant.

Batch d'une verticale à la demande (GOU-5867), clé admin :

- `POST /batch/{vertical}?eprelReplay=false` (`BatchService.startBatch`) : la place et le marqueur sont pris avant la
  réponse `202`, dont le corps donne l'état du lancement et son `runId`. Verticale inconnue (`404`) et batch en cours
  (`409`) restent synchrones et ne changent pas l'état du dernier lancement.
- `GET /batch/status` : `commit` (SHA complet de `git.properties`), `startedAt` (démarrage de l'api), `running` (nom du
  batch en cours, complet compris) et `lastRun`, le dernier lancement à la demande (`OnDemandBatchStatus`). Les champs
  nuls et les listes vides sont absents.
- Un batch à la demande relit ce qui était dans la file complète à son lancement : avant tout chargement, il attend
  l'écriture de ces produits, puis appelle `ProductRepository.refreshVertical`, qui rafraîchit l'index global, où un
  batch charge toutes ses fiches, et l'index de la verticale. Une projection des références, ou un batch précédent dont
  une fiche passe dans cette verticale, finit sans attendre `refresh_interval` (80 s) : sans cela, le batch chargerait
  la version d'avant et effacerait cette écriture en réécrivant la fiche entière. Écriture hors `batch-write-timeout` ou
  refresh en échec : `FAILED`, et le batch ne part pas. Le batch complet n'a pas cette attente.
- `lastRun.state` : `IDLE`, `RUNNING`, `COMPLETED`, `NOT_INDEXED` (notation en échec ou contrôle ImpactScore bloquant,
  cause dans `error` et `alerts`), `FAILED` (exception, file du lancement non relue, rejeu EPREL raté, ou produits non
  écrits dans `batch-write-timeout`). L'état final est publié après la libération de la place et du marqueur, rendus
  même si le compte rendu de l'échec échoue : l'appelant peut lancer la verticale suivante aussitôt.
- `rejected` est compté une fois les produits écrits, depuis le lancement, rejeu EPREL et refus des flux compris. Il
  peut dépasser le `rejected=` de la ligne `end in` (`endLine`), écrite dès la mise en file.
- `alerts` : contrôles de `ImpactScoreBatchGuard` pour ce batch ; `CHECKS_NOT_RUN` quand ils n'ont pas pu tourner.
- L'état est en mémoire, et un nouveau lancement le remplace : un `runId` absent vaut un échec. À l'arrêt de l'api, le
  batch n'est pas attendu.
- `eprelReplay=true` : avant le batch, sous la même place et le même marqueur, toutes les fiches de la verticale avec
  une offre sur un marché de la cohorte (`offersCount` > 0), exclues comprises, sont cherchées de nouveau dans EPREL
  (`CompletionFacadeService.replayEprel`, `api.completion-concurrency` threads), sans condition de fraîcheur. Un
  appariement repasse par l'agrégation et remet `lastChange` à maintenant. Chaque page reçoit les offres temps réel
  récentes, comme dans le batch, puis passe par la file complète ; le batch attend l'écriture et le refresh, comme au
  lancement.
- Une recherche EPREL en échec, une écriture hors délai ou un refresh en échec pendant le rejeu donne `FAILED`, et le
  batch ne part pas ; les pages déjà écrites le restent. Un refus d'Elasticsearch ne l'arrête pas : le compteur est
  commun aux flux et à toutes les verticales, il est compté dans `rejected` avec un WARN dans les timings.
- Préférer ce rejeu à `POST /completion/eprel/{vertical}`, qui ne prend ni la place ni le marqueur et peut recouvrir les
  offres écrites pendant son passage.

Arrêt de l'api (`IndexationShutdown`, GOU-5092) : après le serveur web puis les tâches planifiées, avant la destruction
des beans (client Elasticsearch, lecteurs de flux), la file des fragments se ferme et se vide, puis les deux files de
produits. La borne pour l'ensemble est `indexation-config.shutdown-timeout` (25 s), dont le dernier tiers est réservé
aux produits. Elle doit rester sous le délai de SIGKILL du déploiement, qui couvre aussi les phases d'avant et la
destruction des beans. Une ERROR
par file donne ce qui est perdu : non traité à temps, ou en erreur depuis le début de l'arrêt. Une file fermée refuse tout
ajout. Le lecteur de flux quitte son fichier dès le début de l'arrêt, et sa lecture finit `INTERRUPTED`. Avec
`feed.indexation.resume-pass`, un arrêt sans aucune perte est écrit dans le journal des lectures (GOU-5539).

La phase d'`IndexationShutdown` est juste sous celle des exécuteurs de Spring : un exécuteur Spring qui alimente ces files
garde sa phase par défaut. L'attente des tâches en cours est bornée par `spring.lifecycle.timeout-per-shutdown-phase`
(30 s par défaut). Au-delà, par exemple pendant un batch, les produits qu'elles ajoutent sont refusés, avec une ERROR. Les
threads créés hors de Spring ne sont pas attendus : la projection des références et le batch d'une verticale à la demande
alimentent ainsi la file complète.

`BatchService.batch(vertical)` (13 h) charge les produits de la verticale, les complète, les agrège et les note, puis
les met en file d'indexation complète. L'indexation temps réel continue pendant ce temps (GOU-1709) :

- La file complète n'est jamais vidée : une mise à jour temps réel en file avant les produits du batch est indexée
  avant eux (les workers gardent l'ordre de la file dans un bulk).
- Le batch avance `lastChange` : les complétions (EPREL, Icecat, Wikidata) agrègent leurs fragments par la
  chaîne standard, dont `IdentityAggregationService.onDataFragment` met `lastChange` à l'heure courante. C'est voulu :
  `lastChange` date la dernière donnée reçue, publiée comme `last_updated` par l'open data. La classification,
  l'agrégation (`onProduct`) et la notation ne le touchent pas.
- Le batch relève donc le `lastChange` de chaque produit au chargement. Par pages de `INDEXATION_PAGE_SIZE` (500),
  juste avant la mise en file, `BatchOfferMerger` demande à `ProductRepository.newerOfferStates` l'état temps réel le
  plus récent (index, file complète, file partielle) dont le `lastChange` est plus récent que ce relevé, jamais que
  celui qu'une complétion a réécrit :
  - sans offre ajoutée par le batch, cet état remplace `price` et `offersCount` ;
  - avec des offres ajoutées par le batch (par une complétion, aucune aujourd'hui, datées après le chargement), elles sont
    réunies avec une copie des offres temps réel, puis `PriceAggregationService.onProduct` recalcule la meilleure offre
    par (datasource, état) selon la règle du dernier passage de flux, le prix minimal, le nombre d'offres, les états
    et l'historique. Si ce calcul échoue, les offres temps réel sont gardées.
  - le `lastChange` écrit est le plus récent des deux (celui du batch, celui de l'état temps réel).
  Garantie : une offre écrite en temps réel après le chargement n'est perdue ni par les offres chargées, ni par une
  complétion ; une offre ajoutée par le batch n'est pas perdue non plus. Un état plus ancien ou égal au relevé ne
  change rien.
- Les empreintes `datasourceCodes` restent celles du chargement : un fragment dont le contenu a changé pendant le batch
  sera réagrégé en entier à sa prochaine ingestion.
- Fenêtre restante : une mise à jour temps réel écrite entre la mise en file d'une page et son indexation (le temps de
  vider la file, 5 000 produits au plus) peut encore être recouverte, et une mise à jour complète lue avant
  l'indexation de la page peut recouvrir les champs calculés par le batch.

Cohorte et isolation (GOU-2273) :

- Le chargement lit **tous** les produits de la verticale, avec ou sans offre (GOU-3417) : point in time et
  `search_after` par pages de 500 (`ProductRepository.getProductsMatchingVerticalId`, `CompleteProductReader`). Une
  page dont un shard échoue (Elasticsearch répond 200 avec moins de produits) est relue au même curseur jusqu'à 3 fois,
  puis la verticale échoue ; elle échoue aussi si le nombre lu diffère du total du point in time. L'ancien scroll
  ignorait ces échecs et pouvait rendre une partie de la verticale sans le signaler : un produit non chargé n'était
  jamais reclassé. La ligne `Batch of vertical <id> : N products loaded, M counted in the index before the load` de
  `batch-timings.log` montre un écart éventuel.
- Seuls les produits avec offres encore dans la verticale après la classification sont complétés, et seuls ceux qui y
  sont encore après l'agrégation (qui rejoue la taxonomie après EPREL) sont notés avec sa configuration et sa cohorte.
  Un produit reclassé ailleurs est indexé sans être noté ni nettoyé : le batch de sa nouvelle verticale le notera.
- Une verticale qui lève une exception (chargement, complétion, agrégation) est journalisée en `ERROR` et par une
  ligne `Batch of vertical <id> : failed` ; les verticales suivantes et `clearScoresOutsideVerticals()` passent
  quand même.
- Une exception de notation sur un produit arrête la notation de toute la verticale (rien n'est indexé, les scores
  ont été vidés au début) ; le log donne le produit et le service. En complétion, un service qui échoue n'empêche
  plus les suivants pour ce produit.

Durées (GOU-2099) : le logger `org.open4goods.api.services.BatchService.timings`, à INFO dans `application.yml` malgré
le `warn` de la bêta et de la prod, journalise le début et la fin de chaque verticale avec la durée de chaque phase
(chargement et classification, complétion, agrégation, notation, mise en file), et pour la complétion, tous les
1 000 produits puis à la fin, le nombre de produits traités et sautés et le temps passé par service de complétion.
Fichier dédié (GOU-2174) : ces lignes (`Start of batch`, `End of batch in N s`) sont aussi écrites en ajout dans
`batch-timings.log` (`BatchTimingsLogFile`, appender Logback ajouté au logger, la sortie standard et la configuration
de logging existante restent inchangées). Chemin : propriété `api.batch.timings-log-file`, sinon `logging.file.path`
ou le dossier de `logging.file.name`, sinon `/opt/open4goods/logs` s'il existe (bêta/prod) ; absent en dev et tests.
Rétention : 10 Mo par fichier, 10 archives `.gz` au plus, 100 Mo au total. `nohup-api.log` ne garde qu'un
redémarrage, ce fichier survit aux redémarrages.
Écritures refusées (GOU-4535) : un document refusé par Elasticsearch dans un bulk de la file complète
(`FullProductIndexationWorker`, par exemple `400 Limit of total fields [1500] has been exceeded`) n'est pas réessayé ;
`ProductRepository.getFullIndexationRejections()` le compte par cause (statut et début de la raison, 80 caractères).
La ligne `Batch of vertical <id> : end in ...` finit par `rejected=N`, les refus comptés depuis le début de la
verticale (file asynchrone : la fin d'une verticale peut tomber sur la suivante), et chaque batch, une fois
ses produits écrits, écrit un `WARN` `Batch : N products rejected by Elasticsearch ...` avec les causes si N > 0.
Requête ou réponse au-dessus de 100 Mo (GOU-4852) : un bulk refusé en 413 (`http.max_content_length`) est renvoyé en
deux moitiés, dans l'ordre et sans séparer les opérations d'une fiche, avec un `WARN` `Bulk of N products ...` qui nomme
les 3 fiches les plus lourdes ; une fiche refusée seule est comptée sous la cause `413 product alone above ...`. Quelques
Mo au-dessus de la limite, Elasticsearch coupe la connexion avant que le client lise le 413 : un lot de plusieurs fiches
en `Broken pipe` ou `Connection reset` est coupé de même (`cut while sent` dans le `WARN`, GOU-4860), une fiche seule
fait remonter l'erreur et le reste du lot n'est pas écrit. En lecture, `multiGetForAggregation` relit par moitiés une
réponse au-dessus du tampon du client ; un id trop lourd seul va dans `failedIds`, son fragment est écarté et la fiche
n'est pas recréée. Toute autre erreur (500, connexion refusée, délai dépassé) n'est ni coupée ni réessayée :
`Error while dequeing DataFragments ... up to N ...` donne les pertes au plus, comptées aussi par cause côté écriture.
Taux d'appariement EPREL (GOU-3418) : les lignes `eprel_match vertical=... byGtin=... byModel=...` d'`EprelMatchMetrics`
(une par verticale en fin de batch) sont à INFO dans `application.yml` et écrites de même dans `eprel-match.log`
(`EprelMatchLogFile`, propriété `api.batch.eprel-match-log-file`, mêmes chemin par défaut et rétention, classe
commune `DedicatedLogFile`). Les équivalences de marque acceptées sur modèle égal (GOU-3280) y vont aussi
(GOU-3629) : ligne `EPREL supplier ... of <n° EPREL> accepted for brand ... on an equal model, vertical ...`, écrite
par le logger enfant `EprelMatchMetrics.BRAND_EQUIVALENCE_LOGGER`, qui hérite du niveau INFO et du fichier. Les fiches
que la garde `plus-sign-guard` refuse ou remplace (GOU-5954) y vont de même, par `EprelMatchMetrics.PLUS_SIGN_LOGGER` : ligne
`EPREL <n° EPREL> (<modèle>) not kept for ...: its labels read ..., replaced by <n° EPREL>` ou `no match`, puis `, vertical ...`.
Dernier import réussi du catalogue EPREL (GOU-5092) : jauge `eprel.catalogue.last.success.timestamp`
(`/actuator/metrics`), en secondes depuis 1970, NaN tant qu'aucun import n'a réussi depuis le démarrage de l'api. Elle
n'avance que si au moins un produit a été lu et qu'aucun groupe ni aucune écriture Elasticsearch n'a échoué ; un groupe
au catalogue vide parmi d'autres ne laisse qu'un WARN. L'import tourne tous les 2 jours (`eprel.refresh-cron`).
Appariement EPREL : les règles de précision de GOU-3278 (seuil de 7 caractères sur le mot entier, `promoteModel`
sur preuve forte seulement, variante sœur nommée par tous les titres), l'équivalence de marque sur modèle égal de
GOU-3280 (alias, groupes industriels, marques de vendeur), les systèmes split de GOU-3279 (toutes les parties
connues du produit dans la fiche, ex æquo sans partie identique rejeté, unité vendue seule non rattachée, sauf si
un titre nomme toutes les unités de la fiche, GOU-5430 ; groupes dans `split-system-groups`), GOU-3281 (référence numérique d'au moins 5 chiffres à marque identique, modèle EPREL
contenu dans `A01_EU01_117901`) et GOU-3282 (suffixes de couleur, de marché ou de finition retirés selon la liste
fermée `brand-reference-suffixes`, fournisseur nommant la marque catalogue en mots entiers sans groupe, ex æquo de
plusieurs modèles rejetés, jamais après un rejet pour ambiguïté, `-FR` préféré), GOU-3639 (code produit PNC AEG ou
Electrolux, 12NC Whirlpool, retiré des deux côtés par la liste `product-codes` de la même table, modèle suivi d'un
code cherché par regexp, marque équivalente acceptée sur modèle égal sans code), GOU-3640 (produit encore sans fiche
cherché à nouveau avec le point et les parenthèses comme séparateurs, un point entre deux chiffres seulement face à un
séparateur de la référence, puis, pour une marque à suffixes EPREL, modèle suivi d'un bloc qui doit être un suffixe
de la marque : Sharp, Comfee, Teka) et GOU-3283 (`title-references`, dernier repli après GOU-3640 : seul modèle
EPREL de la marque catalogue lu en mots entiers dans une majorité de titres ou dans un MODEL long qui n'est pas un
titre, modèle court comme `G7` seulement à côté de la marque, variante sœur nommée par un titre = rejet ; dans le
groupe smartphone, modèle suivi de la même fin de nom que GOU-4047, GOU-4056 : `Note 56 Plus` ne donne pas
`Note 56` ; modèles de
la marque lus par `EprelSearchService.searchModelsBySupplier`, gardés 12 h en mémoire ; GOU-5622 : modèle EPREL
comparé aux titres sans son suffixe EPREL de la liste fermée, `E24 G4` pour `E24 G4 HSD-0054-W` chez HP,
`L27-45` pour `L27-45(A24270FL0)` chez Lenovo, et fournisseurs EPREL d'une marque lus par `brand-suppliers` :
`HP, Inc.` pour HP) et GOU-4047
(`smartphone-references`, après GOU-3283, groupe `smartphonestablets20231669` seulement : code Samsung `SM-XnnnL` lu
dans le modèle, les références ou les titres, région `B` par défaut, vers `SM-XnnnL/DS` puis `SM-XnnnL`, marque
catalogue nommant Samsung, plusieurs codes = rejet ; sinon nom commercial lu juste après une marque de
`commercial-name-brands` (Ulefone, Doogee, Cubot) dans un titre, suivi de la fin, d'une ponctuation, d'un mot
générique ou d'une quantité, plusieurs noms = rejet) ont chacune leur interrupteur
sous `eprel-matching` (ADR 0001). Garde `conflicting-code-guard` (GOU-4178, avant la table curée) : un
rattachement qui ne vient pas du GTIN est en conflit quand un autre code de la fiche (modèle, `akaModels`, MPN, coupés
aux virgules) est le modèle exact d'un EPREL d'un autre modèle et d'une marque compatible (Redmi `2510ERA8BG` à côté du
code marchand erroné `24115RA8EG`). Les titres d'offres choisissent (`settleConflictingCodes`, GOU-5939) : le modèle
nommé par strictement plus de titres que chaque autre est retenu, celui du rattachement (`F84B15WHS` à côté de
`F84B15MBS`) ou celui d'un autre code (`RB440N4BWE` à côté de `RB440N4BCE`) ; un modèle contenu dans un autre nommé
par le même titre ne compte pas. Égalité ou aucun modèle nommé : rattachement retiré, seule la table curée tranche
alors. Une unité de l'EPREL retenu (modèle coupé
aux ` / `, virgules et points-virgules) n'est pas un conflit : l'unité extérieure `1U25S2SM1FA` d'un split Haier, aussi
enregistrée seule (60698), garde `AS25S2SF1FA-BH / 1U25S2SM1FA` (GOU-4229). Coupée en prod (`application-prod.yml`)
jusqu'à la preuve bêta de GOU-5939. Garde `shared-code-guard` (GOU-4943, `SharedModelCodes`) : un code que
plusieurs modèles EPREL de la marque portent après des textes différents (`W566C` de Valberg) ne prouve aucun modèle ;
le titre doit nommer un seul de ces modèles en entier, sans son numéro d'article, sinon pas de rattachement, et le
modèle appris d'un ancien rattachement est oublié (`unprovenModels`), sauf si une MPN le porte, même écrite pareil : une
MPN vient toujours d'une source. Active partout, prod comprise, depuis GOU-4964. Quel que soit l'interrupteur, chaque
recherche retire toute la contribution `eprel` du produit avant
d'appliquer la fiche retenue : un attribut qu'elle ne publie pas ne garde pas la valeur de l'ancien appareil.
Garde `plus-sign-guard` (GOU-5914, `PlusSignMatcher`, juste avant la table curée, active en bêta, coupée en prod
jusqu'à la preuve bêta) : `compactModel` retire le `+`, donc `Tab A9` et `Tab A9+` sont égaux pour toutes les règles.
Une fiche EPREL qui ne vient pas du GTIN est gardée seulement si la majorité stricte des titres, sinon une référence
écrite avec `+`, la lit avec (ou sans) le `+` ou `Plus` final ; sinon la fiche sœur du même fournisseur est prise,
et si rien ne tranche entre deux modèles enregistrés, aucune. `8+256 Go` et `+ étui` ne comptent pas. Le MODEL stocké
a perdu son `+` final : son absence n'est pas une preuve. Trois limites (GOU-5957) : un `A+` à `A+++` qui finit le modèle
EPREL, collé à un chiffre ou séparé (`CUBECV40A++`), est une classe énergie et la fiche est gardée, sauf dans
`smartphone-reference-group` ; `Active P` se lit `Active Plus` si le fournisseur enregistre ce nom avec `Plus` en
toutes lettres ; une fiche `+` dont aucun titre ni aucune référence ne porte le nom est gardée, sauf si le fournisseur
enregistre aussi le modèle sans `+`.
Référence écrite dans le GTIN (GOU-5071, `gtin-references`, `false` par défaut Java, `true` en prod et en bêta depuis
GOU-5134) : dernier repli avant la garde `conflicting-code-guard` et la table curée ; les chiffres entre un préfixe de `gtin-reference-prefixes` et la clé
(Cecotec `8435484 02142 5`) sont le modèle EPREL exact de la marque catalogue, sauf si le modèle, le MPN ou un titre
porte un autre numéro de la marque. Elle donne son modèle à une fiche qui n'en a pas ; trace
`datasourceCodes["eprel.gtinReference"]` ; coupée, le batch suivant retire le rattachement et ce modèle.
Effacer une marque de `gtin-reference-prefixes` dans le YAML ne la retire pas : le défaut Java de
`EprelMatchingProperties` la contient aussi. Coupe l'interrupteur, ou retire-la aussi du défaut Java. Table curée du levier 9 (GOU-4048, `EprelCuratedMatchTable`,
`src/main/resources/eprel/eprel-curated-matches-v2.csv`) : GTIN ou marque et modèle vers un numéro EPREL vérifié ;
ligne refusée sans vérificateur distinct du proposeur ni URL de preuve, et `EprelCuratedMatchTableTest` échoue sur
toute ligne refusée de la table livrée. Interrupteur `curated-matches` (`false` par défaut Java, `true` en prod et en bêta depuis GOU-4439), en dernier après toutes les règles ; trace
`datasourceCodes["eprel.curatedMatch"]` et `byTable=` dans `eprel-match.log` ; coupée, le batch suivant retire ces
rattachements seulement. Le modèle et la marque d'un enregistrement de la table ne servent pas de preuve (GOU-4195) :
l'agrégation n'ajoute pas ce modèle, et la recherche oublie ceux qu'un rattachement de la table a appris. La colonne `displayModel` (GOU-5429) donne un modèle affiché à une fiche
qui n'en a pas, posé et retiré avec le rattachement (`datasourceCodes["model.curated"]`) : une règle d'appariement lit
`Product.provenModel()`, jamais `Product.model()`. Format et procédure d'ajout :
[EPREL curated matches](../docs/operations/eprel-curated-matches.md). Référence donnée par un marchand (GOU-5915,
`merchant-references`, `false` par défaut et en prod, `true` en bêta) : tout dernier repli, après la table curée et
même après une ambiguïté, pour une fiche encore sans rattachement. Le numéro EPREL des attributs bruts
`merchant-code-attributes` d'abord, puis le numéro de modèle de `merchant-model-attributes` ; fiche EPREL d'un groupe de
la verticale, de la marque catalogue, sans autre GTIN ni autre diagonale (`merchant-screen-size-attributes`) ; plusieurs modèles = pas de rattachement ; gardes "unité vendue
seule" et `conflicting-code-guard` appliquées (les titres peuvent confirmer la fiche du
marchand, pas la remplacer). Un rattachement existant n'est jamais remplacé, la divergence est
journalisée. Trace `datasourceCodes["eprel.merchantReference"]`, lignes `eprel_merchant_reference` et `byMerchant=` dans
`eprel-match.log` ; le modèle EPREL n'est pas appris ; coupée, le batch suivant retire ces rattachements seulement.
Tables d'alias : un code de la fiche que tous
les titres votants contredisent (2 au moins) est oublié avant la recherche, `contradictedModels` (GOU-4854,
[EPREL smartphones](../docs/datasources/integration/05-eprel-smartphones.md)). Tout levier
d'appariement rejoue `EprelMatchingRegressionTest` : 70 rattachements
contrôlés, données figées sans Elasticsearch (`src/test/resources/eprel-matching-regression/README.md`).
La sélection elle-même est `services/reference/ReferenceMatcher.selectUnique` (GOU-3303) : GTIN, marque, modèle
contenu dans un libellé entier, variantes sœurs rejetées (`AMBIGUOUS`). Ce qui est propre à EPREL reste dans
`EprelCompletionService` et passe par sa `CandidateView` : compatibilité et équivalence de marque, préférence entre
fiches, interrupteur `short-word-evidence-guard`, réduction des systèmes split et rejet de leurs ex æquo
(`narrowing`, `unresolvedTie`, sous `split-system-references`) ; `preferTitledSibling` et le repli numérique de
GOU-3281 (recherche exacte après une sélection vide, GTIN contrôlé par `ReferenceMatcher.hasConflictingGtin`) restent
hors du matcher. Les journaux de sélection sortent sous le logger `ReferenceMatcher`, préfixés `EPREL` et avec le numéro d'enregistrement.
Le même matcher rattache les enregistrements des sources de référence (GOU-3342) : `matchGtin` (GTIN exact, rejet
`CATEGORY_CONFLICT` si la verticale de la source contredit celle du produit) et `matchBrandModel` sur un `catalogue` de
verticale, marque résolue des deux côtés par `brandResolver` (`BrandService` et alias de la verticale). Contrat :
[docs/datasources/integration/README.md](../docs/datasources/integration/README.md) section 3.2.
Une complétion qui ne trouve rien a sa propre fenêtre : `api.eprelMissRefreshDays` (7 jours, ou recherche immédiate
si le GTIN ou les modèles changent) pour EPREL (un produit rattaché : `api.eprelRefreshDays`, 2 jours étalés par GTIN ;
tous les seuils EPREL moins `api.eprelRefreshMarginHours`, 2 h, GOU-3421), `wikidata.miss-refresh-in-days` (7 jours) pour Wikidata.
Les deux fenêtres Wikidata (`miss-refresh-in-days`, `refresh-in-days`) sont allongées d'un décalage stable par produit,
tiré de son GTIN et inférieur à la période (7 à 14 jours, 30 à 60 jours) : sans lui, toute une verticale cherchée au
même batch revenait au même batch, comme smartphones les 20 et 28/11 (plus de 11 000 produits et 6 h de complétion,
GOU-3238).
Wikidata indisponible (5xx, 429, délai `wikidata.read-timeout-ms` dépassé) ne vaut pas "non trouvé" : le produit
reste sans date et sera recherché au batch suivant. Après `wikidata.circuit-breaker-failure-threshold` (20) échecs
consécutifs, la complétion saute les produits sans appel HTTP pendant `wikidata.circuit-breaker-open-duration-ms`
(10 min), avec un WARN à l'ouverture et à la fermeture du disjoncteur (GOU-3232).
La recherche par GTIN n'interroge plus Wikidata produit par produit (GOU-4862) : une seule requête SPARQL charge tous
ses GTIN en mémoire (environ 3 200) au premier produit, puis toutes les `wikidata.gtin-index-refresh-in-hours` (24 h).
Un chargement en échec, ou sans aucun GTIN exploitable, garde l'ancienne table ; sans table, les produits comptent en
échec, sans date, et la requête n'est retentée qu'après `wikidata.circuit-breaker-open-duration-ms`.
Le repli libellé + marque (`wikidata.brand-model-fallback-enabled`) est désactivé par défaut : 0 produit trouvé pour
25 995 recherches en bêta, du 12 au 22/12. Le réactiver ramène le risque de lenteur : jusqu'à 5 requêtes par produit, et
le disjoncteur ne s'ouvre pas tant que des réponses "non trouvé" s'intercalent entre les échecs.
Au plus `wikidata.sparql-max-concurrent-queries` (4) requêtes SPARQL sont en vol, tous threads confondus : la
complétion tourne sur 10 threads et WDQS n'accepte que 5 requêtes parallèles par client (GOU-3242). La ligne
`Completion of vertical <vertical> : N products in T s` se termine par `Wikidata outcomes:` : produits rafraîchis par Q-id,
trouvés par GTIN, trouvés par libellé + marque, non trouvés, en échec (dont ceux en échec dans le repli libellé +
marque) et sautés disjoncteur ouvert, pour juger le rendement du repli `brand-model-fallback-enabled`.

## Agrégation à la demande d'une verticale

`POST /aggregate/verticals/{vertical}`, et `POST /aggregate/verticals` pour toutes les verticales l'une après l'autre,
appellent `AggregationFacadeService.sanitizeVertical` (GOU-2274). Le runbook
[product-recreation-recovery](../docs/operations/product-recreation-recovery.md) s'en sert pour rendre leur verticale
à des produits qui l'ont perdue.

- **Chargement** (scroll) : les produits dont une `datasourceCategories` figure dans les `matchingCategories` de la
  verticale, ou dont la verticale est déjà celle-ci. `BatchService.batch(vertical)` ne charge que les seconds. Le
  scroll lit 100 produits par requête et reste ouvert 5 minutes entre deux requêtes
  (`ProductRepository.CATEGORY_MATCH_SCROLL_*`) : la mise en file d'une page bloque tant que la file complète est
  pleine, et le défaut d'une minute pouvait expirer.
- **Traitement** : la chaîne d'agrégation standard seule (`StandardAggregator.onProduct`), qui rattache ou détache la
  verticale. Ni complétion ni notation : les scores sont recalculés par le batch de 13 h ou par `POST /batch/{vertical}`
  (réponse `202`, issue dans `GET /batch/status`), seule notation à la demande.
- **Écriture** (GOU-1709) : par pages de `BatchService.INDEXATION_PAGE_SIZE` (500),
  `applyNewerOfferStates(page)` puis `addToFullindexationQueue(page)`. Une offre indexée ou mise en file pendant le run
  n'est donc pas recouverte par celle lue au départ. Sans complétion, `lastChange` ne bouge pas pendant le run
  (`onProduct` ne le touche jamais, seul un fragment le fait) : la comparaison se fait sur le `lastChange` du produit,
  sans la fusion d'offres du batch. La fenêtre restante est celle du batch.
- Un produit qui lève `AggregationSkipException` est journalisé et n'est pas réécrit.
- L'appel rend la main une fois les produits mis en file, pas une fois indexés : attendre que la file se vide avant
  de vérifier ou d'enchaîner sur `POST /batch/{vertical}` (voir le runbook). À lancer hors du batch de 13 h.
- Un id de verticale inconnu donne un 404 (`ResourceNotFoundException`), ici comme sur `POST /batch/{vertical}`
  (GOU-2280).
- `POST /aggregate/verticals` isole les verticales comme le batch : une verticale qui lève une exception est journalisée
  en `ERROR` (`Sanitisation of vertical <id> failed`), les suivantes passent, et une dernière ligne `ERROR` liste les
  verticales en échec (GOU-2280).

Preuve : `AggregationFacadeServiceSanitizeVerticalTest`, `AggregationControllerTest`,
`BatchControllerBatchVerticalTest`.

## Chaîne d'agrégation standard partagée

GOU-2280. `AggregationFacadeService` construit **une seule** `StandardAggregator` avec les 7 services temps réel
(identité, taxonomie, attributs, coût d'usage, noms, prix, médias), et une chaîne réduite identité + taxonomie pour la
classification du batch. `getStandardAggregator()` renvoie cette instance à l'ingestion temps réel (`updateOne`), aux
3 complétions (Icecat, EPREL, Wikidata), au batch (`aggregateProducts`) et à `sanitizeVertical`.

- Elle est appelée en parallèle (worker de fragments, `api.completion-concurrency` threads de complétion, batch) :
  un service de cette chaîne ne doit garder **aucun état modifiable** (champs `final` vers des collaborateurs
  singletons sûrs entre threads, constantes immuables). Un état propre à un run va dans la chaîne de notation.
- La chaîne de notation (`getScoringAggregator()`) reste construite à chaque run : ses services gardent un état
  (`init`, `done`). Une exception dans `init` ou `done` arrête la notation, et le log nomme le service et la verticale.
- Ni injection Spring ni cycle de vie dans les agrégateurs : chaque service reçoit ses collaborateurs par son
  constructeur (pas d'`autowireBean`, pas de `close`).
- Journaux dédiés (`<logs>/aggregation/`) : la chaîne partagée écrit dans `realtime.log`, quel que soit l'appelant
  (`sanitisation.log` et les `*-aggregation.log` des complétions ne sont plus écrits), la classification dans
  `categores_classif.log`, la notation dans `score.log`.
- `IcecatFeatureResolver` et `IcecatIndexService` gardent leurs caches LRU bornés (`BoundedLruCache`), mais la requête
  Elasticsearch d'un défaut de cache se fait hors du verrou : les threads de complétion ne s'attendent plus les uns les
  autres. Deux défauts simultanés sur le même nom font deux lectures, et la première valeur stockée gagne.

Conception : [ADR 0004](../docs/adr/0004-aggregation-service-design.md).

## Critère BRAND_RELIABILITY (GOU-4405, GOU-4406)

`BrandReliabilityResolver` donne la valeur `BRAND_RELIABILITY` d'un produit : la note de **fiabilité** (0-200) de sa
marque commerciale dans le Baromètre SAV Fnac Darty, pour la famille de sa verticale (étude GOU-3874, sections 3 à 5,
décision de Goulven du 07/12). Jamais dérivée de l'ImpactScore ; ni la réparabilité ni la durabilité du baromètre.
`BrandReliabilityAggregationService`, dans la chaîne de notation juste après `BrandScoresAggregationService`, pose ce
score sur les produits des verticales du drapeau.

- **Drapeau** : `impactscore.brand-reliability-verticals`, ids de verticales séparés par des virgules (vide ou `none` :
  aucune), lu par l'api, front-api et `ui` avec la même valeur (GOU-4408 : sinon front-api expose une autre matrice et
  un autre `methodologyRevision` que ceux du score stocké, et le sitemap de `ui` se trompe de fiches, GOU-5922 ; `ImpactScoreMethodology.parseBrandCriteriaVerticals`,
  `BrandCriteriaVerticalsParityTest` de front-api compare les trois modules par profil). Déclaré vide dans
  `application.yml` : aucun produit n'a de valeur, le document ES ne change pas, la matrice active et son
  `methodologyRevision` sont ceux du fichier. Une verticale inconnue arrête le démarrage (`BrandReliabilityFlag`,
  `VerticalsConfigService`). Pas de variable d'environnement : l'activation en bêta est sa propre PR sur
  `application-beta.yml` de l'api et le même profil de front-api et de `ui`, celle en prod sa propre PR, avec approbation board
  (décision du CTO du 18/12, GOU-4426). **Bêta, vague 1** (GOU-4442) : `tv,smartphones,dishwasher` dans
  `application-beta.yml` des trois modules ; prod vide (`BrandReliabilityVerticalsProfilesTest`). Marques propres de Fnac Darty : `impactscore.brand-reliability-excluded-brands`
  (`application.yml` : `PROLINE`).
- Jamais imputé, V1 compris (`imputesMissingScores`), et hors du compte V1 de `DATA_QUALITY` : actif sans poids, le
  drapeau n'ajoute que ce score et ne change aucun ImpactScore. Métadonnées du score : `edition`, `publishedAt`,
  `family`, `url`, `retrievedAt`.
- **Matrice** (GOU-4406) : poids dans `v2.brandCriteriasPonderation` de `impactscores/<verticale>.yml` (0,05 dans les
  8 verticales grand public, 0 en climatiseurs, aucun en laptop), et dans `v3.brandCriteriasPonderation` pour la
  version 3. Dans les verticales du drapeau, à partir de la version 2,
  `ImpactScoreConfig.activeCriteriasPonderation()` l'ajoute et multiplie les autres poids par 0,95 ; le
  `methodologyRevision` change donc avec le drapeau. `relativ` : `MINMAX_FIXED` 0-200 vers 0-5, échelle de la source
  (`BrandReliabilityAggregationService.SCORING`, le score n'a pas d'attribut).
- **Hors couverture** (règle R1) : `ImpactScoreConfig.isOutOfCoverage` le sort de C, de `minRealCriteriaCount`, des
  comptes et de `realCriteria` (`ImpactScoreBreakdown`, `ImpactScoreCoverage`). Il n'entre que dans la
  note d'un produit déjà noté, avec la répartition V2 : `S' = ((1 - w) C S + w R) / ((1 - w) C + w)`, soit
  `(1 - w) S + w R` à C = 1. Sans valeur : note inchangée. front-api ne lit pas encore le drapeau (GOU-4408).
- Journal `score.log` : une ligne par verticale active, `BRAND_RELIABILITY of vertical <id>: {...}`, nombre de
  produits par `outcome`. Une seconde ligne compte les produits sans offre ni note que le batch note dans les
  verticales de `impactscore.score-without-offers-verticals` (GOU-5820, `docs/impactscore/v3-design.md`, 9).

- **Marque** : `referentielAttributes.BRAND` cherchée dans l'index des noms revus et des synonymes de `BrandService`
  (`reviewedCanonicalName`, l'index de `resolve`, sans compter d'absence). Marque inconnue : pas de valeur.
- **Exclusions** : les `publisherBrands` des éditions (Proline) et les marques propres de Fnac Darty du drapeau,
  résolues par les synonymes des deux côtés.
- **Édition en vigueur** : la dernière publiée (`publishedAt` au plus tard le jour du run), jusqu'à la suivante et
  24 mois au plus ; au-delà, aucune valeur. Une note d'une édition remplacée ne sert plus, même si la suivante ne note
  pas la marque.
- **Famille** : celles de l'édition dont `verticalIds` contient la verticale. Une seule, sans `routing` : toute la
  verticale. Sinon l'attribut indexé du produit (comparé sans casse) doit choisir exactement une famille par son
  `routing` ; une famille sans `routing` ne reçoit aucun produit et ne bloque pas les familles routées (GOU-4428 :
  le référentiel ne route qu'une partie des familles de `washing-machine`, `refrigerator` et `oven`). Attribut
  absent, valeur non routée ou valeur routée vers deux familles : pas de valeur. Jamais de moyenne entre familles.
- **Valeur** : `reliability` ; note absente : pas de valeur, jamais 0 ; deux notes différentes pour la même marque et
  la même famille : pas de valeur. Sans valeur, `outcome` donne la raison (`unknown brand`, `excluded brand`,
  `no family`, `no note`, `conflicting notes`, `no edition in force`).
- Preuves : `BrandReliabilityResolverTest`, sur un référentiel chargé par le vrai `BrandService` ;
  `BrandReliabilityAggregationServiceTest` ;
  `ImpactScoreRealVerticalsTest.brandReliabilityFlagOffChangesNoDocumentAndOnOnlyAddsTheScore` (toutes les verticales
  réelles, V1 et V2 : drapeau vide, document identique ; actif, seul le score s'ajoute) ;
  `ImpactScoreRealVerticalsTest.brandReliabilityEntersTheV2ScoreOutOfTheCoverage` (note avec et sans valeur, statuts,
  C et prédiction de l'exclusion inchangés) ; `ImpactScoreMethodologyOverrideTest` (matrice et révision du fichier,
  drapeau vide).
- **Simulation avant activation** (GOU-4410) : `BrandReliabilitySimulationTest` (hors CI, activé par
  `-Dbrand-reliability.simulation.input`) rejoue `BrandReliabilityAggregationService` puis
  `EcoScoreAggregationService`, drapeau vide puis allumé, sur les sous-scores stockés d'un export prod du connecteur ;
  rapport `scripts/impactscore/brand_reliability_report.py`. Commandes et résultats du 18/12 :
  `docs/impactscore/simulation-part-marque-2026-12-18.md`.

## Questions des visiteurs (ADR 0023, GOU-2817)

`services/question` orchestre les runs d'agent. Désactivé par défaut : `questions.orchestrator.enabled=true`
(beta seulement, la prod attend la décision de l'owner, `AGENTS.md` racine 6.3). Réglages dans
`QuestionsOrchestratorProperties` (`questions.orchestrator.*`).

- `QuestionOrchestrator.tick()` (planifié par `QuestionOrchestratorScheduler`, `poll-interval`) ne bloque jamais sur
  un run. Il réserve la demande par un **bail** (`leaseOwner`, `leaseExpiresAt`, version `seq_no`/`primary_term`),
  puis soit **reprend** le `runId` déjà stocké (après un redémarrage, aucun nouveau run, rien n'est payé deux fois),
  soit démarre un run si les plafonds le permettent.
- Plafonds : `daily-grill-runs` (30), `daily-article-runs` (10), `monthly-budget-usd`. `RunLedger` (index
  `question-runs`) compte les runs réservés ; le coût est estimé puis corrigé quand la CLI le rapporte. Plafond
  atteint : la demande reste en file, `queuedReason` vaut `daily_cap` ou `budget` (à exposer au suivi visiteur).
- Runs : grill (Haiku 5.5) et article (Sonnet 5.5), modèles réglables ; MCP `nudger` seul. Schémas et prompts
  versionnés dans `src/main/resources/questions/<version>/` (`promptVersion`). Le texte du visiteur est entre
  `<donnee_visiteur_non_fiable>`, présenté comme donnée ; l'article ne reçoit que la reformulation.
- Grill hors périmètre : `rejected` avec `rejectionReason`, refus journalisé sans texte du visiteur.
- `ArticleValidator` : schéma, chiffres datés avec outil MCP, GTIN existant + offre active + ImpactScore noté,
  classement `impact_score` ou `price`, aucune URL ni montant en euros dans le texte, aucune source marchande,
  liens vers catégories et sous-catégories existantes. Sortie invalide ou run en échec : **une seule** nouvelle
  tentative (erreurs dans le prompt), puis statut `failed` (`failureReason`), régénérable par l'éditeur.
- Un grill sans réponse depuis `grill-expiry` (7 jours) passe en `expired`. La régénération relit `regenerationNote`.
- Tests : `QuestionTestSupport` (runner, stockage, registre et catalogue factices), sans Elasticsearch.
