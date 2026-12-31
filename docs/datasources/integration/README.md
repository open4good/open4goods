---
title: "Intégration des sources de données externes à GTIN/ISBN : socle commun"
normative: false
audience: PROJECT_SCOPED
lang: fr
---

# Intégration des sources de données externes à GTIN/ISBN : socle commun

> Rédigé le 2026-11-08 à partir de
> l'inventaire interne des sources candidates (non publié) et d'une lecture du code
> de `main` (c6ed39707).
> Consigne de cadrage : **agrégation maximale, sourcing transparent, questions juridiques
> traitées dans un second temps**. Les licences ne figurent ici que comme un champ de
> l'attribution (section 4.4) ; aucun plan ne conditionne son intégration à une analyse
> juridique.
> Les classes marquées **(à créer)** n'existent pas encore. Toutes les autres ont été
> vérifiées dans le code.
>
> **Décisions du 2026-11-09** (section 6) : la projection crée les produits inconnus (`CREATE`
> par défaut) ; ADR 0010 est remplacé par [ADR 0021](../../adr/0021-reference-datasets-and-projection.md) ;
> les livres sont en attente ; l'ordre de priorité de Q4 est validé ; pas de carte Paperclip par
> plan.
>
> **Décisions du 2026-11-15** (section 6, Q6 à Q8) : lecture en flux par défaut, index
> `ref-<id>` seulement si une recherche à grande échelle l'exige (amendement d'ADR 0021) ;
> filtre d'identifiants à deux niveaux dans `BarcodeValidationService` (P0-9) ; les mesures de
> la section 9 sont confiées à Ops.
> Les plans 01 à 15 décrivent encore un "import dans `ref-<id>`". Depuis le 2026-11-15, lire
> "lecture en flux et instantané d'état" (section 3), sauf si le plan justifie un index. Chaque
> plan est corrigé au démarrage de son lot.

## 0. État d'avancement (2026-11-15)

| Élément | État |
|---|---|
| Plan 05 (EPREL smartphones) | avancé par le programme ImpactScore : hypothèse `productGroup` infirmée (GOU-2042), champs EPREL mappés dont les cycles de batterie x100 (GOU-1891, #3596), table Apple (#3606). Appariement au 2026-11-12 : 939 smartphones sur 14 589 (6,4 %), Apple 27 sur 1 689, Samsung 382 sur 3 668 ; mesure complète après le batch du 2026-11-17 (GOU-2048). Restent : règle Samsung `/DS`, filtre `deviceType`, attribution (P0-4), colonnes d'export. |
| Lot 1 (GOU-3296) | livré (GOU-3296 `done`) : plans 01 et 02, P0-5, P0-10 minimal (`project: [attributes]`), `ENRICH_EXISTING` pour 01 et 02 ; les deux sources activées en bêta et la matrice V2 lave-vaisselle passée à `REPAIRABILITY_OR_DURABILITY_INDEX` (GOU-3309), puis les deux sources activées en prod (GOU-3710, train du 2026-12-08). |
| Plan 01 (indice de durabilité) | livré avec le lot 1 : lecture en flux du fichier data.gouv et projection `ENRICH_EXISTING` sur l'attribut `DURABILITY_INDEX` (GOU-1892), critère V2 `REPAIRABILITY_OR_DURABILITY_INDEX` (GOU-2041) ; activé en bêta (GOU-3309) puis en prod (GOU-3710). |
| P0-1 | livré (GOU-2296) : `BatchService.clean()` supprimé ; `POST /batch/tweak` et `cleanAiData()` supprimés ensuite. |
| P0-4 | livré (GOU-2301, GOU-2302) : champ `sources`, licence des datasources, source des scores, licence et attribution affichées sur la fiche produit. Rien n'est affiché tant qu'aucune source ne déclare `license` ou `attribution` dans son YAML, ce qui est le cas aujourd'hui : l'affichage apparaîtra avec les sources de référence (EPREL, RappelConso...) qui les déclareront. `sourceAttributions` (lien et date de l'enregistrement) livré avec P0-5 (GOU-3302), vide tant que la projection ne l'écrit pas. |
| P0-2, P0-3, P0-5 à P0-11 | aucun prérequis livré. P0-9 confirmé en exécutant le code (section 4). |
| Plans 03 et 04, 06 à 15 | non démarrés (plan 02 livré avec le lot 1) ; 09 et 10 en attente (Q2). |

Recouvrements avec les lots d'agrégation en cours (GOU-2272) :

| Prérequis | Lot qui touche les mêmes fichiers | Ordre |
|---|---|---|
| P0-2, P0-3 (`AttributesConfig`, `AttributeConfig`) | lot G (GOU-2279, #3666, fusionné le 2026-11-15 ; réécrit l'index des synonymes sans les normaliser) | **livrés** par GOU-2295 (PR en revue) ; aucun attribut YAML n'utilise encore `preferredSources` |
| P0-5, projection (chaîne d'agrégation) | S1 (GOU-2280) | après S1 |

## 1. Sommaire des plans

| # | Source | Identifiant | Mode (section 3) | Verticales / périmètre | Priorité | Effort |
|---|---|---|---|---|---|---|
| 01 | [Indice de durabilité (TV, lave-linge)](01-indice-durabilite.md) | GTIN partiel (TV 43 %, LL 82 %) + marque/modèle | R | tv, washing-machine | P1 | M |
| 02 | [Indice de réparabilité](02-indice-reparabilite.md) | GTIN (95,9 % valides, 2 822 distincts) | R | dishwasher, washing-machine ; hors verticale : portables (ASUS à 99 %), aspirateurs ; smartphones négligeables (6) | P1 | S (réutilise 01) |
| 03 | [RappelConso V2](03-rappelconso.md) | GTIN (13 652 distincts dont 3 670 non alimentaires) | R + bloc `recalls` | quasi rien dans les verticales ; masse hors verticale | P1 import + mesure go/no-go, P2 bloc et front | M |
| 04 | [Safety Gate (UE)](04-safety-gate.md) | GTIN valide sur 44 % des alertes récentes (22 882 sur l'historique) + marque/modèle | R + bloc `recalls` | masse hors verticale | P2 | M (hors P0-6) |
| 05 | [EPREL smartphones et tablettes](05-eprel-smartphones.md) | pas de GTIN dans les fiches lues ; modèle réglementaire | E | smartphones | P1 (conditionne ImpactScore et sitemap) | S à M |
| 06 | [EU Ecolabel](06-eu-ecolabel.md) | GTIN valide sur 30,6 % des lignes, pas de marque ni de modèle | R + bloc `labels` | 0 ligne dans les verticales | P3 | S |
| 07 | [Open Products Facts](07-open-products-facts.md) | GTIN (44 056 exploitables sur 48 924) | R | masse ; 155 smartphones, 4 TV, 4 lave-linge | P3 | M (S sans les images) |
| 08 | [Open Prices](08-open-prices.md) | GTIN (87 % de prix alimentaires) | R (observations, jamais des offres) | 2 398 produits non alimentaires | non recommandé en l'état | S (import) à M |
| 09 | [data.bnf.fr](09-data-bnf.md) | ISBN (3,4 M distincts ; 19,6 % de nos ISBN, 50 % des ISBN français) | R+ par moisson SPARQL + complément SRU | livres | en attente (Q2) | M ; +L pour une verticale |
| 10 | [Open Library](10-open-library.md) | ISBN (50 % de nos ISBN ; 61 % en union avec la BnF) | R+ (dump mensuel de 12,6 Go filtré) | livres | en attente (Q2), après 09 | M |
| 11 | [eBay Browse API](11-ebay-browse.md) | GTIN/ePID partiel | C + offres éphémères (P0-8) | smartphones (occasion) ; environ 1 250 produits frais au quota par défaut | P3 (P2 si alertes occasion) | M |
| 12 | [Reconditionné via affiliation](12-reconditionne-affiliation.md) | GTIN 14 % | F + état `REFURBISHED` (P0-8) | smartphones | P2, après mesure état x stock x GTIN | M |
| 13 | [Verified by GS1](13-verified-by-gs1.md) | GTIN | C (contrôle) | toutes ; 30 requêtes par jour en accès public | non recommandé | S |
| 14 | [ENERGY STAR (US)](14-energy-star.md) | UPC (98 % de préfixes US/Canada) ; portables : famille | R + bloc `labels` ; portables : appariement par famille (P0-12) | 6 verticales, recouvrement quasi nul ; portables : TEC de 64 % des modèles récents, 6 % du stock | non recommandé ; **P2 pour les portables** (section 11) | S ; portables S à M |
| 15 | [Web Data Commons](15-web-data-commons.md) | GTIN schema.org (9 % des 570 M entités) | R+ hors ligne | masse ; crawl d'octobre 2024 | non recommandé en l'état | L (S pour la seule découverte de marchands) |
| 16 | [EPEAT](16-epeat.md) | aucun GTIN ; nom commercial ou code de famille | R, appariement par famille (P0-12) | portables : 26 % des fiches au hasard | P2, après le cycle juridique | M |
| 17 | [TCO Certified](17-tco-certified.md) | aucun GTIN ; nom commercial ou modèle réglementaire | R, appariement par famille (P0-12) | portables professionnels : 12 % des fiches au hasard | P2 | S |
| 18 | [PCF fabricant](18-pcf-fabricant.md) | aucun ; PDF par famille et par marque | R, un provider par marque | portables | non pour l'instant (P3) | L |

Hors périmètre de cette série (pas de GTIN ni d'ISBN dans la source) :

- endoflife.date : jointure par famille de modèles, à traiter avec le matcher marque/modèle de
  la section 3.2 une fois celui-ci généralisé.
- Boavizta : jointure fabricant + nom de modèle, 50 smartphones.
- iFixit : jointure par modèle, pas d'identifiant commercial.
- Open Repair Alliance : statistiques par catégorie, sans produit.
- Registre DPP (ESPR) : non accessible aux tiers avant les actes délégués.

Sources déjà branchées et non replanifiées ici : Open Icecat, flux d'affiliation,
EPREL (groupes actuels), Wikidata.

## 2. Ce qui existe aujourd'hui (et ne convient pas tel quel)

### 2.1 Les trois voies d'entrée existantes

| Voie | Classes | Ce qu'elle fait | Limite pour les nouvelles sources |
|---|---|---|---|
| Flux CSV | `FeedIndexingService`, `FeedIndexingWorker` (`services/feedservice`), `DataFragmentStoreService.queueDataFragment` (`api/.../services/store/`) | télécharge, parse, crée un `DataFragment` par ligne, agrège en temps réel | `DataFragment.validate()` exige une `url` : une ligne sans URL est rejetée. Chaque GTIN inconnu **crée un produit**. CSV uniquement (XML, JSON, RDF, API : rien de générique). |
| Completion | `AbstractCompletionService` (`commons/.../services/`), `EprelCompletionService`, `IcecatCompletionService`, `WikidataCompletionService` (`api/.../services/completion/`) | parcourt les produits **d'une verticale ayant des offres**, appelle la source, construit un `DataFragment` synthétique passé à `StandardAggregator.onDatafragment(df, product)` | ne visite jamais les produits hors verticale : livres, alimentaire, produits non classés. Câblage manuel dans `ApiConfig.completionFacadeService`. |
| Catalogue de référence | `EprelCatalogueService`, `EprelSearchService` (`services/eprel-service`), index ES `eprel-products` | télécharge un catalogue complet dans un index dédié, puis la completion apparie par GTIN, puis par marque et modèle | spécifique à EPREL, upserts sans suppression des fiches disparues ni bascule d'alias. |

Point vérifié : la voie completion appelle `aggregator.onDatafragment(df, data)` directement
(`EprelCompletionService.java:131`, `WikidataCompletionService.java:106`). La validation d'URL
n'a lieu que dans `DataFragmentStoreService` (ligne 160). Un `DataFragment` synthétique sans URL
est donc accepté par cette voie. Le socle ci-dessous s'appuie sur ce fait.

### 2.2 Briques réutilisables

- Téléchargement : `RemoteFileCachingService` (`services/remotefilecaching`) :
  `getResource(url, refreshInDays)`, `downloadToTmpFile`, `decompressGzipAndDeleteSource`,
  `unzipFileAndDeleteSource`.
- Index versionné avec bascule d'alias : `IcecatIndexVersionManager` (`services/icecat`) :
  `reimport(documentClass, docs)` retourne un `IndexSwitchResult`, plus `rollback` et
  `currentIndexesForAlias`.
- Appariement GTIN puis marque/modèle : `EprelSearchService.search(gtin, models, groups)` et
  `EprelCompletionService.selectUniqueResult` (unicité, rejet des ambiguïtés).
- Résolution des marques : `BrandService.resolve(brandName)` (`services/brand`).
- Lecture par lots des produits : `ProductRepository.multiGetForAggregation(Collection<Long>)`.
  Réindexation : `ProductRepository.addToFullindexationQueue(Collection<Product>)`.
  Export projeté : `ProductRepository.exportAll(String[] includeFields)`.
- Agrégation : `AggregationFacadeService.getStandardAggregator()`, la chaîne partagée (sans état) qui enchaîne
  Identity, Taxonomy, Attribute, UsageCost, Names, Price et Media.
- Provenance des attributs : `SourcableAttribute` et `SourcedAttribute` (`model/.../attribute/`).
  `AttributeRealtimeAggregationService` enregistre le `datasourceName` du fragment comme source.
- Retrait d'une source : `POST /batch/purge-datasource` (offres seules par défaut, `scope=ALL` pour appeler aussi
  `Product.removeDatasourceData(name)`).
- Export ouvert : `OpenDataService` (`services/opendata`), `GTIN_HEADER` et `ISBN_HEADER`.

## 3. Socle proposé : un mécanisme unique, plusieurs modes

L'idée centrale : **chaque source est lue en entier, en flux, à chaque passage**, depuis le
fichier téléchargé (`RemoteFileCachingService`) ou l'API de la source. Chaque enregistrement
part directement vers la projection sur `Product`, configurable par source. Elle peut
seulement enrichir les produits existants, ou en créer : la création est le mode par défaut
depuis le 2026-11-09 (Q1, section 6).

Un petit **instantané d'état** par source, sur disque, garde pour chaque enregistrement son
identifiant, son hash de contenu et son état (projeté, en attente, terminé), plus le nombre de
lignes. Le passage suivant calcule le diff contre cet instantané : seuls les enregistrements
nouveaux, modifiés ou disparus sont projetés.

**Un index Elasticsearch `ref-<id>` n'est créé que si la source doit être interrogée à grande
échelle**, comme EPREL (`eprel-products` : recherche par marque et modèle dans un gros
catalogue). Le plan de la source le justifie. Décidé le 2026-11-15 (Q6), amendement d'ADR 0021.
Aucun des plans 01 à 15 n'en a besoin à ce jour.

### 3.1 Modes d'intégration

| Mode | Usage | Étapes |
|---|---|---|
| **R** (référentiel compact, moins de 1 M lignes) | data.gouv, RappelConso, Safety Gate, Ecolabel, ENERGY STAR, Open Products Facts, Open Prices | lecture en flux, diff contre l'instantané, puis projection en **itérant le jeu de données**, par lots de GTIN |
| **R+** (référentiel volumineux) | Open Library, data.bnf.fr (moisson SPARQL), Web Data Commons | export de notre ensemble de GTIN, filtrage du dump en flux contre cet ensemble, projection des seules lignes utiles (ou de tout, en mode `CREATE`, sous plafond `max-created-per-run`), comme R |
| **C** (completion par appel API) | eBay, Verified by GS1 | `AbstractCompletionService` existant, quotas, sélection des produits prioritaires |
| **E** (extension d'un pipeline existant) | EPREL smartphones | configuration et mapping dans le pipeline EPREL |
| **F** (flux marchand) | reconditionné via affiliation | chaîne des flux existante, avec l'état `productState` |

Pourquoi itérer le jeu de données plutôt que les produits : `AbstractCompletionService`
parcourt `exportVerticalWithValidDate`, soit les produits classés ayant un prix récent. Les
rappels alimentaires, les produits Ecolabel ou les livres n'y passent jamais. Un jeu de
1 000 à 20 000 lignes se projette en quelques dizaines de `multiGet`, contre un parcours
complet de l'index produits.

### 3.2 Composants (à créer)

Nouveau module `services/reference-datasets`, package
`org.open4goods.services.referencedatasets`. Il est détecté automatiquement par l'api
(`scanBasePackages="org.open4goods.services"`). Il suit la frontière d'ADR 0007 : le module
possède le téléchargement, le parsing et l'instantané d'état ; il ne dépend jamais de `api`.

```text
services/reference-datasets
├─ ReferenceDatasetProvider     interface, une implémentation par source
│    String id()                         ex. "fr-indice-durabilite"
│    Stream<ReferenceRecord> read(Path)  parse le fichier téléchargé
│    List<URI> resolveDownloadUrls()     ex. via l'API data.gouv
├─ ReferenceRecord              record neutre (voir ci-dessous)
├─ ReferenceSnapshotService     instantané d'état par source (identifiant, hash, état), diff,
│                               garde min-rows-ratio avant toute écriture
├─ ReferenceImportReport        lignes lues, rejetées, GTIN valides, créés, disparus depuis le passage précédent
└─ config.yml.ReferenceDatasetsProperties   préfixe reference-datasets.<id>.*
   (index ref-<id> optionnel, seulement si le plan le justifie : même logique
   qu'IcecatIndexVersionManager)

api
├─ services/reference/ReferenceProjectionService   lit le flux du provider, multiGet par lots de 500,
│                                                  DataFragment synthétique, StandardAggregator,
│                                                  attribution, réindexation
├─ services/reference/ReferenceMatcher             GTIN exact, puis marque (BrandService) + modèle,
│                                                  logique extraite d'EprelCompletionService.selectUniqueResult
├─ services/reference/ReferenceDatasetScheduler    une tâche par source déclarée, via ThreadPoolTaskScheduler
└─ controller/ReferenceDatasetController           POST /reference-datasets/{id}/project[?dryRun=true]
                                                   GET  /reference-datasets (statut, derniers rapports)
```

`ReferenceRecord` :

```java
public record ReferenceRecord(
        String sourceRecordId,        // id stable dans la source
        Set<String> gtins,            // GTIN normalisés (BarcodeValidationService), vide si absent
        String brand,                 // brut, résolu à la projection
        Set<String> models,           // candidats de modèle bruts
        Map<String, String> attributes, // nom brut de la source -> valeur brute
        Map<String, Object> payload,  // bloc métier non attributaire (rappel, prix observé...)
        String recordUrl,             // fiche publique de l'enregistrement, si elle existe
        Instant sourceUpdatedAt,      // date de mise à jour déclarée par la source
        RecordState state) {}         // ACTIVE, ENDED
```

Déroulé de la projection pour un produit trouvé :

1. Construire un `DataFragment` avec `datasourceName = <id>`, `datasourceConfigName = <id>`, le
   GTIN en `referentielAttributes`, les `attributes` de l'enregistrement et des dates. Gabarit :
   `EprelCompletionService.initDataFragment`.
2. Si l'instantané porte déjà le même hash de contenu pour cet enregistrement, et qu'il est
   projeté, ne rien lire ni écrire. Ce saut est **obligatoire** : une projection réécrit le
   document produit entier (section 9). Seule exception : un rappel dont l'état `active` change
   avec la date du jour (P0-6).
3. Sinon, retirer la contribution précédente de la source (`product.removeDatasourceData(<id>)`),
   pour qu'un attribut que l'enregistrement n'émet plus ne garde pas sa valeur périmée (GOU-4166),
   puis appeler `StandardAggregator.onDatafragment(df, product)`, écrire l'attribution (P0-4) et
   le hash, et réindexer par lots. Le hash porte la version de la méthode de projection
   (`ReferenceSnapshotService.PROJECTION_VERSION`) : l'incrémenter reprojette tout au passage suivant.
4. Pour un enregistrement présent dans l'instantané précédent et absent du nouveau passage, ou
   passé à `ENDED` : `product.removeDatasourceData(<id>)`, retrait de l'attribution, réindexation.
   Exception : les rappels terminés restent en historique (P0-6).

Garde-fous de `ReferenceMatcher` :

- **Contrôle de catégorie** : même sur un GTIN exact, on refuse le rattachement si la catégorie
  de la source contredit celle du produit. Cas mesuré : `8698902064415` est un lave-linge
  Finlux chez ENERGY STAR et un téléviseur Daewoo chez nous.
- La recherche marque + modèle ne vaut que dans une verticale. Hors verticale (rappels, labels),
  on apparie au GTIN seul.

État (GOU-3303, GOU-3342) : `org.open4goods.api.services.reference.ReferenceMatcher` porte trois
appariements, au résultat typé (`MATCHED_GTIN`, `MATCHED_BRAND_MODEL`, `AMBIGUOUS`, `NO_MATCH`,
`CATEGORY_CONFLICT`) ; seuls les deux `MATCHED_*` rattachent.

- `matchGtin(ReferenceMatchRequest, Product)` : GTIN exact, `CATEGORY_CONFLICT` si la verticale de
  la source (`ReferenceMatchRequest.vertical`) et celle du produit sont connues et diffèrent. Sans
  verticale de source : GTIN seul.
- `catalogue(verticalId, produits, résolveur)` puis `matchBrandModel` : recherche inverse pour un
  enregistrement sans GTIN, parmi les produits de la verticale. Le même résolveur de marque
  s'applique aux deux côtés : `ReferenceMatcher.brandResolver(BrandService, alias de la verticale)`,
  la résolution de l'agrégation. Le modèle est comparé par `modelEvidenceScore`, avec la garde des
  mots courts. Plusieurs produits au meilleur score, dont les variantes sœurs nommées à égalité :
  `AMBIGUOUS`.
- `selectUnique` : la sélection d'EPREL, extraite sans changement de comportement.

Contrat de `ReferenceDatasetProvider` : il doit accepter des milliers d'URL (Safety Gate :
1 123 rapports hebdomadaires pour l'historique) et des appels d'API pendant `read` (Safety Gate :
une fiche JSON par alerte). Le cache par URL de `RemoteFileCachingService` suffit.

Les deux consolidations data.gouv (01 et 02) partagent environ 160 colonnes. Une base commune
`AbstractDataGouvConsolidationProvider` **(à créer)** résout la ressource et lit le CSV.

En mode `CREATE`, un GTIN inconnu part par `DataFragmentStoreService.queueDataFragment`, avec
`url = recordUrl`, ce qui crée le produit par la voie standard et le soumet au filtre
d'identifiants (P0-9). En mode `ENRICH_EXISTING`, l'instantané le marque "en attente" ; chaque
passage retente les enregistrements en attente, et la projection le rattrape dès qu'un flux
marchand a créé le produit.

Les enregistrements sans identifiant exploitable (marque et modèle seuls : 57 % des lignes TV
de l'indice de durabilité) sont chargés en mémoire à chaque passage et appariés aux produits de
la verticale, comme le font les completions.

Les scores ne sont pas recalculés par la projection. Le batch quotidien
(`BatchService.batch()`, 13 h) les recalcule, ou `POST /batch/{vertical}` à la demande (réponse 202, issue dans
`GET /batch/status`).

### 3.3 Configuration

```yaml
# api, application.yml (valeurs par défaut) ; surcharges dans open4goods-config
reference-datasets:
  fr-indice-durabilite:
    enabled: true
    cron: "0 30 4 * * *"          # après la consolidation data.gouv du matin
    projection: ENRICH_EXISTING   # défaut global CREATE (décision du 2026-11-09, Q1) ; ENRICH_EXISTING pour fr-indice-durabilite et fr-indice-reparabilite (GOU-3296)
    project: [attributes]         # P0-10, version minimale du lot 1
    min-rows-ratio: 0.8           # arrête le passage, avant toute écriture, s'il perd plus de 20 % des lignes
    match: GTIN_THEN_BRAND_MODEL  # ou GTIN_ONLY
    max-created-per-run: 5000     # plafond de créations par passage (P0-11)
    search-index: false           # true seulement si le plan justifie un index ref-<id>
```

Chaque source a aussi un fichier `open4goods-config/datasources/<id>.yml` sans bloc
`csvDatasource`, comme `amazon.fr.yml`. Il porte `name`, `favico`, `logo`, `portalUrl` et les
nouveaux champs d'attribution (section 4.4). Sans bloc `csvDatasource`, `FeedService` ne le
traite pas comme un flux orphelin.

Convention de nommage des identifiants : kebab-case court, stable, qui ne contient jamais la
chaîne `openfoodfacts` (prérequis P0-1). Liste : `fr-indice-durabilite`,
`fr-indice-reparabilite`, `rappelconso`, `safety-gate`, `eprel` (existant), `eu-ecolabel`,
`open-products-facts`, `open-prices`, `data-bnf`, `open-library`, `ebay`, `gs1-verified`,
`energy-star`, `web-data-commons`.

## 4. Prérequis transverses (à faire une fois, avant les plans)

### P0-1 Supprimer le nettoyage "openfoodfacts" de `BatchService.clean()`

`BatchService.clean()` (`api/.../services/BatchService.java`, marqué `TODO(p3,design) :
remove`) sérialise chaque produit et **supprime tout produit dont le JSON contient
"openfoodfacts"**. Il est déclenché par `POST /batch/tweak`. Mesuré le 2026-11-08 : les URL d'images Open Products
Facts (`images.openproductsfacts.org`) ne contiennent pas la chaîne, mais 45 % des fiches OPF la
contiennent dans des noms de contributeurs (`openfoodfacts-contributors`), et toutes les URL
Open Prices (`prices.openfoodfacts.org`) la contiennent. Ce bloc est à supprimer avant les
plans 07 et 08.

### P0-2 Corriger l'appariement des synonymes accentués

`DataFragment` normalise les noms d'attributs entrants avec `IdHelper.normalizeAttributeName`
(accents retirés, majuscules). `AttributesConfig.synonyms()` enregistre en revanche les
synonymes bruts ; la PR #3666 (lot G de GOU-2272, fusionnée le 2026-11-15) a réécrit cet
index sans les normaliser. Un synonyme accentué,
comme `"INDICE DE RÉPARABILITÉ"` dans `REPAIRABILITY_INDEX.yml`, ne peut donc jamais
correspondre (constat par lecture du code). Correctif : normaliser **les deux côtés** de la comparaison avec
la même fonction (les synonymes au chargement, et le nom de l'attribut au moment de la
résolution, car des fiches anciennes gardent des clés accentuées comme `CONTRIBUTEUR : ÉDITEUR`),
et écrire d'abord un test unitaire qui échoue.

### P0-3 Rendre la priorité des sources configurable

`SourcableAttribute.DEFAULT_TRUSTED_SOURCE_PRIORITY` vaut en dur `["eprel", "icecat.biz"]`.
Toute autre source ne gagne qu'au nombre de votes : un indice de durabilité réglementaire
perdrait contre trois marchands qui recopient une ancienne valeur. Proposition : un champ
`preferredSources` par `AttributeConfig` (YAML d'attribut), avec repli sur la liste actuelle.
Remplacé depuis par [ADR 0024](../../adr/0024-governed-attribute-matrices.md) : la priorité des
sources se déclare dans la matrice de la verticale (`matrices/<id>.yml`, `sources[]`), plus dans le
YAML d'attribut.

### P0-4 Attribution de source (sourcing transparent)

Revu le 2026-11-15 : **P0-4 étend trois couches existantes** ; seule l'information propre à
un enregistrement est nouvelle.

| Couche | Existant | Ajout |
|---|---|---|
| Attribut | `SourcedAttribute` (source, valeur, nom, langue), exposé par `ProductAttributeSourceDto` et affiché par l'infobulle `ProductAttributeSourcingLabel.vue` | rien côté modèle ; l'infobulle montre en plus la licence et le lien de l'enregistrement |
| Source | `DataSourceProperties` (`name`, `favico`, `logo`, `portalUrl`), fichiers YAML de datasource | `license`, `licenseUrl`, `attribution` |
| Score | `Score.metadatas` | la source et la date de l'attribut gagnant |
| Produit | `datasourceCodes` (`Map<String, Long>`) : horodatage ou hash par source, mais aussi clés techniques (signature de recherche EPREL, cache négatif Wikidata) | `sourceAttributions`, pour l'enregistrement seulement ; `datasourceCodes` n'est pas surchargé |

Deux constats du 2026-11-15, à confirmer sur le `_mapping` réel :

- `datasourceCodes` est mappé `"enabled": false`, alors que `FilterRequestDto` expose un filtre
  "datasource" dessus et que `DatavizStatsService` l'agrège : ces deux usages ne renvoient
  probablement rien. Un champ `sources` (`keyword`, liste des sources d'un produit) sert trois
  fois : ce filtre, la colonne `sources` de l'export, et la recherche des produits qui portent
  une source (retrait d'une source, contrôle des disparitions).
- Le drapeau `referentiel` de `DataSourceProperties` est recopié dans
  `DataFragment.referentielData` mais jamais lu : il marque les sources non marchandes (P0-10).

Détail :

- **Livré par GOU-2301 (P0-4, 1/2)** : confirmé le 2026-11-15 sur `products-moustik`, `datasourceCodes`
  est `disabled` (lisible dans `_source` seulement) : le filtre "datasource" et les agrégations de
  `DatavizStatsService` ne renvoyaient rien. Le champ `Product.sources` (`keyword`, liste) en
  est la correction : clés de `datasourceCodes` moins `Product.TECHNICAL_DATASOURCE_CODES`, recalculé par
  `ProductRepository` avant toute écriture complète (`store`, `forceIndex`). Le filtre, `DatavizStatsService`
  et la colonne `sources` de l'export ouvert (`|`) le lisent. `DataSourceProperties` porte `license`,
  `licenseUrl`, `attribution` (vides tant que la source ne les renseigne pas) ; `Score.metadatas.source`
  nomme les datasources de la valeur retenue.
- **Livré par GOU-2302 (P0-4, 2/2)** : `ProductDatasourcesDto.sources` décrit une fois chaque source
  du produit (`name`, `portalUrl`, `license`, `licenseUrl`, `attribution`, `null` quand la source ne
  le dit pas). front-api lit ces champs par `GET /datasources` de l'api (`DatasourceAttributionService`,
  rafraîchi toutes les heures). Seules les sources dont le YAML déclare une `license` ou une
  `attribution` sont créditées, et la règle est appliquée par front-api : les autres, marchands
  compris (le `portalUrl` d'`amazon.fr.yml` est un lien d'affiliation), sortent avec leur nom seul,
  et aucun lien n'est pris chez un partenaire d'affiliation. L'infobulle
  `ProductAttributeSourcingLabel` (retrouvée par `datasourceName`) montre leur lien et leur
  licence, et la fiche produit les liste en bas de page (rendu SSR). Les autres gardent leur nom
  seul dans l'infobulle et le bloc n'est pas rendu sans source créditée.
  Aucune source n'en déclare aujourd'hui (`amazon.fr.yml`, `icecat.biz.yml`) : l'affichage
  apparaîtra quand les YAML des sources de référence (EPREL, RappelConso...) déclareront
  `license`/`attribution`. Dans la vue réunie, `sources` cite aussi les sources des valeurs de jumelles montrées
  (`attributes.twinAttributes`), sans lien d'enregistrement ni date (GOU-5506). `icecat.biz.miss` rejoint `Product.TECHNICAL_DATASOURCE_CODES`. Le lien
  vers l'enregistrement et sa date attendent `sourceAttributions` (P0-5).
- **Livré par GOU-3302 (P0-5, partie "Produit")** : `sourceAttributions` est le modèle, le mapping et
  l'affichage ; la projection (issue H de GOU-3296) est la seule à l'écrire. Rien n'apparaît avant.
- **Produit** (livré, GOU-3302) : `Map<String, SourceAttribution> Product.sourceAttributions`, indexé par
  identifiant de source. Les dates sont en millisecondes epoch (`Long`), comme `lastChange` et
  `impactScoreMeta.scoredAt` : un `Instant` sans `@Field` serait écrit en objet complexe par Spring Data
  Elasticsearch. `removeDatasourceData(id)` retire aussi l'attribution.

  ```java
  public record SourceAttribution(String sourceRecordId, String recordUrl,
          Long sourceUpdatedAt, Long retrievedAt, String contentHash, Scope scope) {}
  ```

  `scope` (GOU-3859, P0-12) vaut `SKU` (l'enregistrement décrit ce produit) ou `FAMILY` (il décrit
  sa famille). Un document écrit avant le champ le relit `SKU`, et le constructeur à cinq
  arguments donne `SKU`. Le champ est stocké dans `_source` sans changement de mapping, et
  `ProductSourceDto` (front-api) ne le recopie pas.

  L'index produits est en **`"dynamic": "strict"`** à la racine de
  `model/src/main/resources/product-mappings.json` : un champ non mappé fait rejeter tout le
  document. `sourceAttributions` (et `recalls`, `labels`) doivent donc être déclarés dans le
  mapping, par exemple en objet `"dynamic": false` pour ne pas indexer leur contenu, avec les
  seuls sous-champs filtrables mappés explicitement (`recalls.active`, `recalls.source`).
  `sourceAttributions` est déclaré ainsi (objet `"dynamic": false`, aucun sous-champ). Constaté le
  2026-12-01 : absent du mapping de `products-moustik` ; il y arrive par la mise à jour additive
  du mapping au démarrage de l'api, sans réindexation
  ([product-index-mapping.md](../../operations/product-index-mapping.md)).
  `ProductRepositorySourceAttributionsIT` le vérifie sur un vrai Elasticsearch.
- **Source** (`DataSourceProperties`, livré) : `license`, `licenseUrl`, `attribution`
  (texte affiché, par exemple "Producteurs, via data.gouv.fr").
- **Scores** : `Attribute2ScoreAggregationService` recopie la source gagnante de l'attribut dans
  `Score.metadatas` (`source` livré ; `sourceUpdatedAt`, date ISO-8601 de l'enregistrement de la source
  gagnante, livré par GOU-3302 quand l'attribution existe).
- **Front** : front-api expose déjà `ProductDatasourcesDto` et `ProductSourcedAttributeDto`
  (`ProductMappingService`). On y ajoute l'attribution. L'infobulle existante par attribut
  montre la licence et le lien ; la fiche produit liste les sources : nom, lien vers
  l'enregistrement, date de mise à jour, licence. Livré par GOU-3302 :
  `ProductSourceDto.recordUrl`, `sourceUpdatedAt` et `retrievedAt` (millisecondes epoch), exposés
  pour les seules sources créditées.
- **Recherche** : le champ `sources` (`keyword`) ci-dessus.
- **Export ouvert** : une colonne `sources` (identifiants séparés par `|`) dans `GTIN_HEADER`
  et `ISBN_HEADER`, alimentée par le même champ.

### P0-5 Module `services/reference-datasets` et projection (section 3.2)

Livré avec le plan 01 comme première implémentation, puis réutilisé par tous les modes R et R+.

**Socle livré (GOU-3301)** : module `services/reference-datasets`, sans dépendance vers `api`.
Il porte `ReferenceDatasetProvider` (`read(Path, ReferenceImportReport)`), `ReferenceRecord`
(avec `category`, catégorie de la source ou verticale cible), l'instantané d'état
`<dossier>/<id>.json` et son diff (nouveau, modifié, en attente retenté, inchangé, disparu), la
garde `min-rows-ratio` levée avant toute écriture, l'écriture atomique, le rapport d'import et
`reference-datasets.<id>.*` (`enabled` à `false` par défaut ; `CREATE` refusé au démarrage sur
une source activée tant que P0-11 n'est pas livré). Les codes passent par
`BarcodeValidationService` (`ReferenceGtinService`). Providers (GOU-3306, GOU-3307),
`sourceAttributions` (GOU-3302) et `ReferenceMatcher` (GOU-3303, GOU-3342) ont suivi.

**Projection livrée (GOU-3308)** : `ReferenceProjectionService`, `ReferenceDatasetScheduler` et
`ReferenceDatasetController` dans `api` ([api/AGENTS.md](../../../api/AGENTS.md), section
"Projection des sources de référence"). `ENRICH_EXISTING` seul ; le fragment synthétique ne porte
que les attributs de l'enregistrement (P0-10). Pas de `POST /reference-datasets/{id}/import` :
la lecture fait partie de chaque passage de projection.

### P0-6 Bloc `recalls` sur `Product` (pour 03 et 04)

Les rappels ne sont pas des attributs. Ils ont un cycle de vie (actif jusqu'à la date de fin)
et un contenu textuel (motif, risque, conduite à tenir).

Définition unique, qui fusionne les besoins des plans 03 et 04. Ces deux plans renvoient ici.

- À créer : `List<ProductRecall> Product.recalls`. C'est un vrai champ Java : la chaîne
  d'agrégation relit et réécrit le document entier, donc un champ inconnu serait perdu.
- Champs communs :
  - identité : `source`, `recallId`, `version`, `url`, `language` ;
  - dates : `publishedAt`, `endsAt` (nullable) ;
  - texte : `title`, `reason`, `productCategory`, `legalNature`, `compensation` (liste) ;
  - risque : `riskLevel` (nullable), `risks` (liste), `measures` (liste), `measureCategories`
    (liste, Safety Gate) ;
  - portée : `batchNumbers` (liste ; vide = toute la production du GTIN), `models` (liste) ;
  - origine : `notifyingCountry`, `reactingCountries` (liste) ;
  - liens : `relatedRecallIds` (liste), `posterUrl`, `imageUrls` (liens seuls, aucune copie) ;
  - état : `active` (calculé).
- Mapping ES : objet `recalls` en `"dynamic": false`, avec `recalls.active` (boolean) et
  `recalls.source` (keyword) mappés pour filtrer et compter. Ajouter
  `ProductPartialUpdateField.RECALLS`.
- Le bloc est écrit par `ReferenceProjectionService` à partir de `ReferenceRecord.payload`, et
  non par la chaîne d'agrégation d'attributs. `removeDatasourceData` ne le touche pas : le
  retrait d'une entrée est explicite.
- Cycle de vie : un rappel terminé **reste** sur le produit avec `active = false` (historique).
  Seule une fiche retirée par la source supprime l'entrée. L'exception à l'étape 4 de la
  section 3.2 est donc voulue.
- `active` dépend de la date du jour. La projection le recalcule à chaque passage à partir des
  dates de l'instantané, même quand le hash de contenu n'a pas changé, et ne réécrit que les
  produits dont l'état change.
- Règles propres à chaque source : 90 jours sans date de fin pour RappelConso (plan 03, à
  valider), à décider pour Safety Gate, qui n'a jamais de date de fin (plan 04).
- Export ouvert, pour toutes les sources : `recall_active` (au moins un rappel actif) et
  `recall_urls` (URL des fiches, actives d'abord, séparées par `|`).

### P0-7 Bloc `labels` sur `Product` (pour 06 et 14)

Un attribut booléen `EU_ECOLABEL` ne porte ni le numéro de licence ni la date d'expiration. On
crée `List<ProductLabel> Product.labels` **(à créer)** : `source`, `labelId`
(`eu-ecolabel`, `energy-star`), `licenseNumber`, `validUntil`, `url`. Même règle de mapping
que `recalls`. Un attribut dérivé peut rester utile pour les filtres.

### P0-8 Offres éphémères et état reconditionné (pour 11 et 12)

- État `REFURBISHED` : fait (GOU-4578, GOU-4580), sans troisième historique de prix. Le grade de
  l'offre n'est pas gardé (plan 12, question 2).
- Le prix minimum (`bestPrice`, colonne `min_price` de l'export) mélange aujourd'hui tous les
  états. Il faut un minimum par état.
- Offres éphémères (eBay, fraîcheur de 6 h) : à créer `expiresAt` et `ephemeral` sur l'offre
  agrégée. Ces offres sont exclues du prix minimum, de l'historique et du nombre d'offres, et
  filtrées à la lecture (`ProductMappingService`). Le TTL actuel de 2 jours ne convient pas.

### P0-9 Filtre GTIN : renforcer `BarcodeValidationService`

Constaté sur plusieurs sources : GTIN `0`, codes de moins de 8 chiffres, suites factices
(`1234567890128`), codes internes de magasin (préfixes 20-29), GTIN tronqués par Excel
(`4711640000000`), colonnes typées entières qui perdent les zéros de tête (RappelConso).

Décidé le 2026-11-15 (Q7) : **pas de filtre à part dans les providers**. Le filtre est le
service existant, renforcé. Toutes les voies d'entrée passent déjà par lui :

| Étape | Code | Comportement actuel |
|---|---|---|
| Lecture | `DataFragment.addReferentielAttribute` | chiffres seuls, suffixe `.00` retiré |
| Mise en file | `DataFragmentStoreService` | `toProductId` renvoie `null` : fragment ignoré, offres comprises |
| Identité | `IdentityAggregationService.onProduct` | `sanitize` renvoie `UNKNOWN` : produit ignoré (`AggregationSkipException`) |
| Classification | `BarcodeForensicsService` | calcule `gtinInfos.gs1Class` (`RESTRICTED_INTERNAL` pour les préfixes 20-29, 040-049, 200-299 ; `COUPON` ; `ISSN`...), mappé en `keyword`, jamais utilisé pour décider |

Les zéros de tête perdus sont déjà gérés : `sanitize` complète le code à 13 chiffres.

**Le trou, vérifié en exécutant le service le 2026-11-15.** Le complément à 13 chiffres a lieu
avant la somme de contrôle, donc la garde `length() < 8` de `isValidGtinCheckDigit` ne voit
jamais un code court : `"0"` et `"00000000"` donnent le produit 0, `"17"` donne le produit 17
(`0000000000017`, somme de contrôle juste), `1234567890128` est accepté. Tout nombre court dont
le dernier chiffre tombe juste devient un produit.

Correctif, dans `BarcodeValidationService` :

1. Rejeter les codes dégénérés : moins de N chiffres significatifs une fois les zéros de tête
   retirés (N = 8 proposé, fixé après la mesure de la section 9), un seul chiffre répété, liste
   configurable de codes factices connus.
2. Rapatrier le calcul de `Gs1Class` (arithmétique de préfixe) dans ce service ;
   `BarcodeForensicsService` lui délègue.
3. Rendre un verdict à deux niveaux :
   - **invalide** (somme de contrôle fausse, code dégénéré, code factice) : rejeté partout,
     comme `UNKNOWN` aujourd'hui ;
   - **restreint** (`RESTRICTED_INTERNAL`, `COUPON`) : aucune création de produit, mais un
     produit existant continue d'être agrégé. Sans ce second niveau, un rejet dans
     `onProduct` gèlerait la fiche : elle resterait indexée sans plus jamais être mise à jour.
4. GTIN tronqués par Excel (zéros de fin) : pas de règle fiable, la somme de contrôle en
   attrape 9 sur 10. Ils restent au provider, avec un log.
5. Test qui échoue d'abord : `"0"`, `"00000000"`, `"17"`, `1234567890128`, un code 2xx, un
   GTIN-8 valide ; garder les tests UPC-A et ISBN-10 existants.

**Livré (GOU-2294).** Seuil N = 8 chiffres significatifs, retenu d'après la mesure GOU-2293 :
seuls 1 514 produits ont moins de 8 chiffres significatifs, alors que les codes à 8-10 chiffres
sont presque tous des codes à offres actives. Les produits existants ne sont pas touchés.

Hors de ce lot : front-api a deux autres contrôles de somme (`CssEligibilityService.isValidGtin`,
`AmazonSearchLinkService.hasValidCheckDigit`), faute de dépendre de `commons`. À unifier plus
tard.

Avant d'activer le rejet, la mesure de la section 9 dit quoi faire des produits existants
dans ces classes (garder, exclure, purger).

### P0-10 Liste blanche de projection par source

Lot 1 (GOU-3296) : version minimale, `project: [attributes]` seulement, pour les plans 01 et 02.

Ce que chaque source a le droit d'écrire sur `Product` se déclare dans
`reference-datasets.<id>.project` : `attributes`, `names`, `brand`, `resources`, `recalls`,
`labels`, ou `NONE`. Deux interdits par défaut :

- `price` pour toute source non marchande. Une observation projetée deviendrait une offre dans
  `PriceAggregationService` et fausserait `offersCount`, le prix minimum et l'export (plan 08).
  Une source non marchande se déclare avec le drapeau existant `referentiel: true` de
  `DataSourceProperties`, recopié dans `DataFragment.referentielData` et jamais lu aujourd'hui.
- `category`. `excludingTokensFromCategoriesMatching` (CABLE, ACCESSOIRE...) s'applique aux
  catégories de toutes les sources : une catégorie externe peut sortir un produit de sa
  verticale, changer son URL et déclencher une redirection 301. 65 fiches Open Products Facts
  portent un tel jeton.

Limites connexes, à traiter avec les plans à médias (07, 10) :

- `Product.removeDatasourceData` ne retire ni les `resources` ni les `offerNames`, sauf les `resources` des sites de
  marques (`manufacturer`, GOU-5536).
- `MediaAggregationService` déduplique par URL seulement : une image remplacée par la source
  reste sur le produit, dans la limite de 50 images par source par défaut
  (`resource-completion-config.max-images-per-source`, GOU-5019). À ce plafond, la complétion trie et la
  source n'apporte plus d'image nouvelle : l'image de remplacement n'entre donc pas, sauf si elle est
  marquée `PRIMARY` et que la source n'en a pas encore.
- Aucune attribution par image n'existe (`Resource` n'a ni auteur ni licence) : il faut des champs `author` et
  `license` à `Resource`. `ReferenceRecord.images` porte les adresses des images, pour les sites de marques seulement
  (`resources`, ADR 0028, GOU-5536).
- Le contrat de `ReferenceDatasetProvider` doit aussi couvrir :
  - un répertoire de travail plutôt qu'un fichier (Open Prices joint quatre fichiers) ;
  - un provider sans téléchargement, qui moissonne une API (SPARQL et SRU de la BnF) ;
  - une lecture en flux HTTP reprenable par `Range`, sans fichier temporaire (dump Open
    Library de 12,6 Go) ;
  - un filtre par ensemble de clés pendant la lecture (mode R+). Ce filtre s'appuie sur un
    export de nos identifiants par type de code-barres (`exportAll(String[])` n'a pas ce
    filtre aujourd'hui) ;
  - un `dryRun` sur l'import ;
  - l'import d'un fichier produit hors de l'api (job Web Data Commons, dépôt manuel).
- P0-3 n'agit que sur `attributes.indexed`. Un produit hors verticale prend la configuration
  par défaut : les attributs utiles hors verticale (livres, rappels) doivent être déclarés dans
  `_default.yml`.

### P0-11 Prérequis du mode `CREATE` (décision du 2026-11-09)

La création est le mode par défaut (Q1). Elle ne change pas la décision, mais rend obligatoires
avant la première source en `CREATE` :

- **P0-9 bloquant** : aucun produit créé sur un code rejeté par le filtre GTIN/ISBN. Sans ce
  filtre, `toProductId("0")` donne le produit 0, et chaque code factice ou tronqué crée une
  fiche.
- **Fiches hors verticale visibles** : elles sortent aujourd'hui du sitemap
  (`exportVerticalForSitemap` exige `excluded = false`), et front-api expose leurs attributs
  sous leur clé brute, sans libellé. Il faut un critère d'entrée au sitemap pour ces fiches, et
  des libellés pour les attributs déclarés dans `_default.yml` (note de P0-10).
- **Titre** : une fiche créée n'a pas d'offre, donc pas de nom marchand. Le provider doit
  projeter un nom exploitable (titre, ou marque et modèle), sinon la ligne n'est pas créée.
- **P0-10 renforcé** : les interdits `price` et `category` comptent encore plus, puisqu'une
  fiche créée n'a aucune offre pour les corriger.
- **Mesure** : nombre de produits créés par source et par import, dans le rapport de la
  projection, avec un plafond configurable par source (`max-created-per-run`) pour les
  sources volumineuses (mode R+, voir Q2 pour Open Library).

### P0-12 Résolution de famille (portables)

Mesure du 2026-12-07 (GOU-3827, document `mesure-registres`). Les registres des portables
(ENERGY STAR, EPEAT, TCO, PCF fabricant) n'ont pas de GTIN utilisable : 1 GTIN avec offre sur 800
UPC ENERGY STAR tirés au hasard, aucun des 100 GTIN des échantillons du POC GOU-3273. Ils
désignent une **famille** : code ASUS (`X1605V`), série et génération (`EliteBook 840 G6`,
`ThinkBook 16 G8 IRL`), code Dell (`MC16250`) ou modèle réglementaire (`HSN-Q38C-4`, `P192G`).

`ReferenceMatcher.matchBrandModel` ne convient pas : il cherche un produit unique et rend
`AMBIGUOUS` dès que plusieurs produits ont le même score, alors qu'une famille couvre par
construction plusieurs SKU. À créer :

- `ModelFamilyResolver` (dans `api`, paquet `services.reference`) : une règle par marque qui
  tire la clé de famille du modèle du référentiel et des titres d'offres. ASUS : lettres + 3 ou 4
  chiffres + lettre du processeur, `TUF` lu `FA` devant une lettre AMD et `FX` devant une lettre
  Intel, sans clé sinon (`TUF607`) ; le part number `90NB...` ne donne pas la
  famille. HP, Dell, Lenovo : série + numéro + variante + génération (`EliteBook 840 14 inch G11`
  donne `ELITEBOOK 840 G11`, `Latitude 7310 2-in-1` donne `LATITUDE 7310 2IN1`) et plateforme
  Lenovo (`ThinkBook 16 G7 QOY`) ; une plateforme écrite mais non lue ne donne aucune clé. Code
  Dell des gammes 2025 et 2026 : `MC16250`, `PR514260`, `D15261`.
- `ReferenceMatcher.matchFamily` (livré, GOU-3860, sans écriture) : un enregistrement rattache
  **tous** les produits de la population dont la marque et la clé de famille correspondent
  (résultat `MATCHED_FAMILY`).
  - Marque comparée : la marque déclarée de chaque côté, résolue par `BrandService`, puis lue par
    la règle qui la nomme (`ModelFamilyResolver.resolveDeclared`). Une fiche dont la marque ne
    nomme aucune règle (marchand comme `FNAC FR`, autre fabricant) n'est pas reliée, même si ses
    titres citent une série connue.
  - Clé du registre lue sur toutes ses colonnes de modèle : pour Dell, ENERGY STAR met le nom
    commercial dans `model_number` et le modèle réglementaire dans `model_name`.
  - Règle stricte, `ModelFamilyResolver.compatible` : sur un code, le jeton du registre est un
    préfixe du code complet du produit, ou l'inverse, suivi d'une lettre (`FA608UMI` ne se relie
    pas à `FA608UP`, `S410` pas à `S4100VA`) ; un code de fiche sans lettre de processeur
    (`UX3407`) ne se relie qu'au même code. Une clé de plusieurs mots ne se relie qu'à la même
    clé (`THINKPAD T14` ne se relie ni à `THINKPAD T14 GEN 3` ni à `THINKPAD T14S`,
    `LATITUDE 7310` pas à `LATITUDE 7310 2IN1`).
  - Codes les plus précis de l'enregistrement (GOU-4170) : la clé élue peut être sa série
    (`B1503` pour "ExpertBook B1 (B1503)" à côté de `B1503CTA`) ; une fiche n'est reliée que si
    sa clé va aussi avec l'un des codes que l'enregistrement nomme (`B1503CVA` ne prend pas le
    certificat du `B1503CTA`). Le `+` collé à un nombre reste (`ThinkBook 14 G4+ IAP` donne
    `THINKBOOK 14 G4PLUS IAP`, autre modèle que le G4) ; `Elite x360 1040 G9` donne
    `ELITEBOOK X360 1040 G9`, jamais `ELITEBOOK 1040 G9`.
  - Variantes que la clé ne lit pas (`ModelFamilyResolver.variants`) : processeur des ThinkPad
    et des ZBook dont le numéro est une taille (`AMD`, `Ryzen`, ou `G11 A` sur une clé HP
    seulement, car "G4 A+" note un ThinkPad reconditionné ; `Snapdragon`, `X Elite`, `X1E` ;
    `Intel`, `Core i5`, `Core Ultra 7`), taille des séries HP à un chiffre
    (`EliteBook 8 G1i 14 inch`). Les deux côtés doivent écrire les mêmes : un seul enregistrement
    d'une autre variante ne relie rien.
  - Processeur inconnu ou contradictoire d'un côté (`ModelFamilyResolver.processorKnown`) : pas
    de lien. Un nom sans processeur n'est pas lu Intel : 25 des 31 ThinkPad AMD d'ENERGY STAR
    (relevé du 08/12/2026) n'écrivent pas "AMD". Le fournisseur du lot 4/4 passe dans `models`
    `model_name`, `model_number` et la colonne processeur du registre (Intel, AMD, Qualcomm), pas
    `Additional Model Information`, qui cite d'autres familles.
  - Deux enregistrements aux valeurs différentes pour un même produit (`matchFamilies`) : la
    valeur de l'enregistrement qui porte le code complet du produit, quand les autres nomment une
    famille plus large (`decidingRecords`, GOU-4169) ; sinon pas de valeur, conflit listé avec la
    valeur de chaque enregistrement. Un identifiant d'enregistrement
    en double est refusé, un enregistrement sans valeur ignoré.
- La portée "famille" est écrite dans `SourceAttribution.scope` (`FAMILY`, livré par GOU-3859).
- Population : la verticale `laptop` quand elle existe (GOU-3826), même masquée ; sinon les 20
  catégories marchandes du document `qualification-laptop` de GOU-3273 (53 296 fiches avec offre
  le 2026-11-30).

Mesure sur les échantillons : une clé pour 50 fiches sur 50 de la strate "indice FR" (ASUS) et
32 sur 50 au hasard. Les fiches sans clé sont des Apple (10 : les registres parlent en numéros
`A2179`, nos titres en "MacBook Pro 15 (2019)"), des génériques, des fiches sans titre et des
fiches hors portable.

Effort : 8 à 12 jours (document `integration` de GOU-3273), N3. Premier livrable : un **rapport
de couverture sans écriture** sur les 53 296 fiches (clé obtenue, liens par registre,
ambiguïtés), qui décide du go des plans 14 (portables), 16 et 17. Livré par GOU-3861 et GOU-4106 :
`POST /reference-datasets/laptop-coverage` ([api/AGENTS.md](../../../api/AGENTS.md)).

## 5. Gabarit d'un plan par source

Chaque plan suit ces sections, dans cet ordre. [01-indice-durabilite.md](01-indice-durabilite.md)
sert d'exemple.

0. **Fiche** : identifiant, mode, priorité, effort, verticales, volume attendu, dépendances P0.
1. **Apport** : ce que la source ajoute et pourquoi.
2. **Accès** : URL, format, taille, fréquence, authentification, quotas. Faits mesurés avec
   leur date ; tout fait non mesuré porte la mention **non vérifié**.
3. **Identifiants et appariement** : taux réel de GTIN valides (somme de contrôle), repli
   marque/modèle, normalisation.
4. **Modèle cible** : attributs canoniques à créer ou réutiliser (`verticals/.../attributes/`),
   champs `Product`, mapping ES.
5. **Pipeline** : provider, parsing, import, projection, scores, export ouvert, front.
6. **Planification et volumétrie**.
7. **Sourcing transparent** : texte d'attribution, URL d'enregistrement, date.
8. **Tests et critères d'acceptation** : fixtures, taux d'appariement attendu, métriques.
9. **Découpage** : tickets ordonnés, avec leur effort.
10. **Risques, challenges, questions**.

## 6. Questions qui changent le travail

**Q1. Créer des produits ou seulement enrichir ? Et à quoi servent les fiches hors
verticale ?** L'agrégation maximale plaide pour `CREATE`. Mais les mesures montrent que les
nouvelles sources tombent surtout **hors de nos 7 verticales** :

- RappelConso : 0 TV, lave-linge, lave-vaisselle, réfrigérateur ou smartphone.
- Ecolabel : 0 ligne dans les verticales.
- Safety Gate : 8 % des GTIN sondés existent chez nous, tous hors verticale et sans offre.
- Indice de réparabilité : portables (ASUS à 99 %) et aspirateurs.

Une fiche hors verticale est servie (`product-uncategorized.spec.ts`), mais elle sort du
sitemap (`exportVerticalForSitemap` exige `excluded = false`), et front-api y expose les
attributs sous leur clé brute, sans libellé. Créer en masse des pages sans prix ni contenu
propre, c'est un risque de "thin content" et un coût d'index.

**Décidé le 2026-11-09 : `CREATE`.** La projection crée les produits inconnus par défaut ;
`ENRICH_EXISTING` reste possible source par source. Les risques ci-dessus deviennent des
prérequis : voir P0-11 (filtre GTIN bloquant, sitemap et libellés des fiches hors verticale,
titre, plafond par import).

**Q2. Les livres : pour quoi faire ?** Aucune verticale livres, aucun scoring, et le batch
ne visite pas les ISBN. data.bnf.fr et Open Library ne servent aujourd'hui qu'à enrichir
l'export ISBN. Faut-il une verticale livres sur nudger.fr ? Ou seulement un export ISBN
enrichi ? Ou rien pour l'instant ? Mesuré, le scénario minimal (export ISBN et fiches
existantes enrichis) coûte déjà M par plan. Une verticale livres ajoute L. Notons que l'export
ISBN public est figé au 2026-06-04 alors qu'il devrait être hebdomadaire.

**En attente depuis le 2026-11-09.** Les plans 09 et 10 restent valables mais ne démarrent pas
avant une décision sur une verticale livres (surcoût L, plan 09 section 5.8) et sur le
périmètre de la création pour Open Library (38 M éditions à ISBN ; le plan 10 n'indexe
aujourd'hui que les éditions appariées).

**Q3. ADR 0010 et `data-reference`.** ADR 0010 (statut `accepted`) attribue l'ingestion à
`services/data-reference`, dont le code a été écarté lors du reset d'octobre 2026 : il ne reste
que des branches distantes non fusionnées. Le document candidat raisonne pourtant en
`surfaceGrants` ADR 0010. Ces plans ciblent la chaîne réelle de `main` (`DataFragment`,
agrégation, completion). Proposition : passer ADR 0010 en `superseded` et écrire un ADR court
"sources de référence : index `ref-<id>` et projection".

**Décidé le 2026-11-09 :** ADR 0010 passe en `superseded`, remplacé par
[ADR 0021](../../adr/0021-reference-datasets-and-projection.md).

**Q4. Ordre de priorité.** Validé le 2026-11-09 :

1. P0-1, P0-2, P0-3, P0-9, puis P0-4 et P0-5, livrés avec le plan 01. Le plan 01 complète la
   carte Paperclip GOU-1892 (attribut `DURABILITY_INDEX` lu dans les flux marchands).
2. Plan 05 (EPREL smartphones). C'est le plus rentable : sans `eprelDatas`, un smartphone est
   exclu de l'ImpactScore V1 (`missing_eprel`) et du sitemap. L'hypothèse `productGroup`
   (plan 05, section 3.3) a été infirmée le 2026-11-10 (GOU-2042) : le faible appariement vient
   des identifiants. Ce plan sert de spécification à la carte GOU-1891 ; GOU-1875, GOU-1893 et
   GOU-2048 mesurent l'appariement EPREL.
3. Plan 02.
4. Mesure go/no-go du plan 03, et mesure état x stock x GTIN du plan 12.
5. Le reste, avec P0-11 avant la première création. Les plans 09 et 10 attendent la décision
   sur les livres (Q2).

**Q5. Suivi.** Décidé le 2026-11-09 : pas de carte Paperclip par plan ni par prérequis. Ces
documents restent la source ; le travail est découpé au moment où un lot démarre, pour ce lot
seulement.

**Q6. Index de référence par source ?** Décidé le 2026-11-15 : lecture en flux par défaut,
avec un instantané d'état par source ; un index `ref-<id>` seulement si une recherche à grande
échelle l'exige, justifié dans le plan (section 3). ADR 0021 est amendé en conséquence.

**Q7. Filtre d'identifiants.** Décidé le 2026-11-15 : renforcer `BarcodeValidationService`,
avec un verdict à deux niveaux, invalide (rejeté partout) ou restreint (jamais créé, conservé
s'il existe). Seuil de chiffres significatifs fixé après la mesure de la section 9 (P0-9).

**Q8. Mesures.** Décidé le 2026-11-15 : Ops lance les mesures de la section 9 (taille des
index et identifiants).

## 7. Constats qui corrigent le document candidat

- **Indice de durabilité TV : 529 lignes sur 1 233 ont un GTIN valide** (mesure du 2026-11-08,
  fichier consolidé du 2026-11-07), et non 1 232. La colonne `referentiel_id_modele = GTIN_EAN`
  déclare un GTIN, mais `id_modele` contient souvent une référence commerciale (`TKW32HD26BH`,
  `40FHD036`). Lave-linge : 1 304 sur 1 588. L'appariement marque + modèle est indispensable
  (plan 01).
- Le document candidat raisonne en surfaces `NUDGER_WEB` / `B2B_API` / `ODBL_EXPORT`. La brique
  B2B étant supprimée, la surface `B2B_API` disparaît, et ADR 0017 (EPREL "zero-rated") devient
  sans objet.
- **Le document candidat compte des GTIN déclarés, pas des GTIN valides.** Mesures du
  2026-11-08, avec la somme de contrôle :
  - indice de réparabilité : 4 695 valides sur 4 896 lignes, soit 2 822 GTIN distincts (le
    candidat annonce 4 880). Beaucoup de doublons republiés par des distributeurs (TD SYNNEX,
    Boulanger, Fnac Darty) ;
  - Safety Gate : 135 alertes sur 308 avec un GTIN valide (le candidat annonce 146) ;
  - Ecolabel : 28 035 lignes sur 91 497, soit 30,6 %.
- **EPREL** : une fiche produit se lit sans clé API (`GET /api/products/{groupe}/{numéro}`) ;
  seuls l'export et la liste paginée en exigent une. Aucune des fiches smartphones lues ne
  porte de GTIN. Attention aux unités : `batteryEnduranceInCycles = 20` signifie 2 000 cycles.
- **Safety Gate** : il existe une API JSON publique par alerte (`barcodes[]`, `brands[]`,
  `modelTypes[]`, textes en français), plus fiable que le XML hebdomadaire, qui concatène les
  codes-barres sans séparateur.
- **Back Market** : les 14 % de lignes avec GTIN ne disent rien des offres en stock. Seules
  732 lignes `used` sont en stock, et 39 103 lignes ont un état inconnu.
- **Open Products Facts** recopie en partie d'autres sources : 7 452 fiches viennent de
  l'import Ecolabel et 1 498 de l'indice de réparabilité. Les 22 fiches `en:dishwashers` sont
  des détergents.

## 8. Anomalies relevées dans le code de `main`

Trouvées en préparant ces plans, et indépendantes des nouvelles sources :

- Synonymes accentués jamais appariés (P0-2).
- `BatchService.clean()` supprime tout produit contenant "openfoodfacts" (P0-1).
- `BarcodeValidationService.toProductId` accepte tout code court dont le dernier chiffre tombe
  juste : `"0"` donne `0L`, `"17"` donne `17L` (vérifié en exécutant le service le 2026-11-15,
  P0-9).
- `gtinInfos.gs1Class` est calculé et indexé, mais jamais utilisé pour décider (P0-9).
- ~~`datasourceCodes` est mappé `"enabled": false`~~ : confirmé le 2026-11-15, corrigé par le champ
  `sources` (GOU-2301).
- Le drapeau `referentiel` des datasources est recopié dans `DataFragment` mais jamais lu
  (P0-10).
- `ProductEprelDto.from` met à `null` `categorySpecificAttributes`, que lisent
  `EprelDetailsTable.vue` et `ProductPage.vue` : ces valeurs sont probablement toujours vides en
  front (plan 05, non revérifié le 2026-11-15).
- ~~`EprelSearchService` filtre sur `productGroup`~~ : hypothèse infirmée le 2026-11-10
  (GOU-2042), le champ est porté et cherchable.
- `AttributesConfig.byEprelFeatureGroup` était construit mais jamais lu (supprimé par GOU-2279).
- Les endpoints de dry-run EPREL décrits par ADR 0003 n'existent pas sur `main`.
- `min_price` mélange neuf et occasion (P0-8).
- `REPAIRABILITY_INDEX` normalise en `MINMAX_OBSERVED` une note sur 10 (plan 02).
- L'export ISBN public (`isbn-open-data.zip`) date du 2026-06-04, alors qu'il devrait être
  régénéré chaque semaine, et sa colonne `souscategorie` est toujours vide (plan 09).
- `ProductMappingService.toWebpUrl` réécrit les URL d'images externes en `.webp`, ce qui donne
  une 404 (couvertures Open Library, plan 10).

## 9. Taille des index et mesures confiées à Ops (2026-11-15)

### 9.1 Où est le risque

Avec la lecture en flux (Q6), les sources compactes n'ajoutent aucun index. Même avec un index
par source, elles ne pesaient qu'environ 200 000 documents (indice de durabilité 2,8 k,
réparabilité 4,9 k, RappelConso environ 14 k, Safety Gate environ 23 k, Open Products Facts
49 k, Ecolabel 91 k). Le risque de taille est ailleurs :

1. **L'index produits grossit avec `CREATE`.** Sources compactes : jusqu'à environ 100 000
   fiches (Ecolabel 28 k GTIN valides, Open Products Facts 44 k, RappelConso 13,6 k dont
   environ 10 k alimentaires, Safety Gate). Sources volumineuses : BnF 3,4 M ISBN, Open Library
   38 M éditions, Web Data Commons environ 51 M entités à GTIN. D'où `max-created-per-run`
   (P0-11) et l'attente sur les livres (Q2).
2. **Chaque produit s'alourdit et se réécrit.** Une source ajoute des valeurs d'attributs,
   une attribution, des rappels ; la projection réécrit le document entier. Le saut par hash de
   contenu (section 3.2, étape 2) est donc obligatoire.
3. **Le budget de champs.** `product-settings.json` limite l'index produits à 2 000 champs (1 500
   avant GOU-4461, atteints en prod le 18/12/2026), et `attributes.indexed` est dynamique : chaque
   attribut configuré en consomme plusieurs.
4. **`eprel-products` existe déjà et grossit.** La prod importe tous les groupes EPREL (pas de
   `groups-to-index`) et ne supprime jamais une fiche. Nos verticales n'utilisent que 14
   groupes : `ovens`, `smartphonestablets20231669`, `airconditioners`, `dishwashers2019`,
   `dishwashers`, `washingmachines2019`, `washingmachines`, `washerdriers2019`, `washerdriers`,
   `refrigeratingappliances`, `refrigeratingappliances2019`, `televisions`, `Televisions`,
   `electronicdisplays`. Restreindre l'import à ces groupes est un levier direct.

### 9.2 Mesures (Ops, lecture seule, prod)

A. Taille des index :

```text
GET _cat/indices?v&s=store.size:desc&h=index,docs.count,store.size,pri.store.size
GET _cat/allocation?v
GET products-moustik/_settings/index.mapping.total_fields.limit?include_defaults=true
GET products-moustik/_mapping      -> nombre de champs feuilles (avec un "type"), à comparer à 1 500
GET eprel-products/_search
{ "size": 0, "track_total_hits": true,
  "aggs": { "g": { "terms": { "field": "productGroup", "size": 200 } } } }
```

Attendu : le classement des index par taille, la taille moyenne d'un document produit
(`pri.store.size` / `docs.count`), la marge de champs restante, la part d'`eprel-products`
hors des 14 groupes de la section 9.1 (`professionalrefrigeratedstoragecabinets` retiré de
`refrigerator` par GOU-3313).

B. Identifiants (P0-9) :

```text
GET products-moustik/_doc/0
GET products-moustik/_mget  { "ids": ["0", "17", "1234567890128"] }
GET products-moustik/_search
{ "size": 0, "track_total_hits": true,
  "aggs": { "cls": { "terms": { "field": "gtinInfos.gs1Class", "missing": "NONE", "size": 20 },
    "aggs": {
      "withOffers": { "filter": { "range": { "offersCount": { "gt": 0 } } } },
      "inVertical": { "filter": { "exists": { "field": "vertical" } } } } } } }
```

Codes courts : l'`id` n'est pas indexé. Parcourir (scroll, `_source: false`) les produits dont
`gtinInfos.gs1Prefix` vaut `000`, puis compter les identifiants par nombre de chiffres
significatifs (moins de 8, 8 à 10, 11 et plus), avec et sans offre, et en donner 20 exemples.

Attendu : le nombre de produits par classe GS1, avec offres et dans une verticale ; l'existence
du produit 0 ; la distribution des codes courts. Ces chiffres fixent le seuil de P0-9 et le
sort des produits existants (garder, exclure, purger).
