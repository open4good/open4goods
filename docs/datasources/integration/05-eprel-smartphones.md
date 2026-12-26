---
title: "Plan d'intégration : EPREL smartphones et tablettes (Règl. 2023/1669)"
normative: false
audience: PROJECT_SCOPED
lang: fr
---

# Plan d'intégration : EPREL smartphones et tablettes (Règl. 2023/1669)

> **Remplacé par [ADR 0024](../../adr/0024-governed-attribute-matrices.md)** pour les attributs : les
> `preferredSources`, `referentials.icecat` et la liste des attributs d'une verticale
> (`attributesConfig.configs`) vivent désormais dans la matrice `verticals/src/main/resources/matrices/<id>.yml`
> (`sources[]`). Les passages qui les placent dans le YAML d'attribut ou de verticale sont historiques.

> Socle commun : [README](README.md). Fiche source :
> section 4.1 de l'inventaire interne des sources candidates (non publié).
> Mesures du 2026-11-08 sur l'API publique EPREL (sans clé), sur 4 fiches du groupe
> `smartphonestablets20231669` : 2339793 (Samsung, smartphone), 2284539 et 2472907 (Samsung,
> tablettes), 2251145 (Apple, smartphone). Lecture du code de `main` (c6ed39707).

## 0. Fiche

| Champ | Valeur |
|---|---|
| Identifiant | `eprel` (existant), groupe `smartphonestablets20231669` |
| Mode | E : extension du pipeline EPREL (`EprelCatalogueService`, `EprelSearchService`, `EprelCompletionService`). Pas d'index `ref-<id>` : `eprel-products` en tient lieu |
| Priorité | P1 |
| Effort | S pour la configuration et le mapping. M si l'hypothèse `productGroup` de la section 3.3 se confirme, ou si l'on traite l'appariement Apple (section 3.4) |
| Verticales | `smartphones`. Le groupe contient aussi les tablettes (`deviceType = TABLET`), sans verticale nudger |
| Volume | 48 759 produits dans la verticale (README). Nombre de fiches du groupe **non vérifié** (export soumis à clé) |
| Dépend de | P0-4 (attribution). P0-2 et P0-3 ne bloquent pas : les synonymes EPREL sont sans accent, et `eprel` est déjà en tête de `SourcableAttribute.DEFAULT_TRUSTED_SOURCE_PRIORITY` |

## 1. Apport

Le règlement délégué (UE) 2023/1669 impose une étiquette énergie aux smartphones et tablettes
depuis le 20 juin 2025 (article 8, lu sur EUR-Lex le 2026-11-08). Les fiches EPREL du groupe
portent, en plus de la classe énergie :

- la classe de réparabilité A-E et l'indice de réparabilité européen (1,00 à 5,00) ;
- la classe de fiabilité aux chutes répétées A-E et le nombre de chutes sans défaut ;
- l'endurance de la batterie par cycle et en nombre de cycles ;
- l'indice de protection IP ;
- la durée minimale des mises à jour logicielles, la garantie, la batterie remplaçable par
  l'utilisateur, le système d'exploitation, les sous-notes de réparabilité.

Situation actuelle de nudger :

- `smartphones.yml` déclare `eprelGroupNames: [smartphonestablets20231669]`.
- Les critères propres au groupe ne sont mappés sur aucun attribut. Ils arrivent dans
  `EprelProduct.categorySpecificAttributes` (`@JsonAnySetter`), puis
  `EprelCompletionService.addCategoryAttributes` les émet sous leur nom brut. Sans synonyme, ils
  restent hors de `attributes.indexed`.
- Couverture relevée dans les commentaires des YAML (2026-05-21, **non remesurée**) :
  `CLASSE_ENERGY` 589 produits (1,3 %), `REPAIRABILITY_INDEX` 1 983 produits.
- **Enjeu sous-estimé** : `AttributeRealtimeAggregationService.updateExcludeStatus` ajoute
  `missing_eprel` et passe `excluded = true` pour tout produit sans `eprelDatas`, quelle que soit
  la verticale. En ImpactScore V1, un smartphone non rattaché à EPREL n'est donc ni noté ni
  classé. Le taux de rattachement EPREL fixe le nombre de smartphones notés.
- **Enjeu SEO** : `ProductRepository.exportVerticalForSitemap` exige `excluded = false` (vérifié
  dans le code). Un smartphone sans EPREL sort donc aussi du sitemap de la verticale. Le chantier
  ImpactScore V2 prévoit de lever ce filtre par verticale (`eprelRequired`, GOU-1881) : l'enjeu
  diminuerait alors, mais les données resteraient utiles.

C'est la plus grosse verticale, et la seule source réglementaire de réparabilité pour les
smartphones mis sur le marché depuis juin 2025.

## 2. Accès

| Élément | Valeur | Statut |
|---|---|---|
| Liste des groupes | `GET https://eprel.ec.europa.eu/api/product-groups`, sans clé : `{"code":"SMARTPHONE_TABLET_2023_1669","url_code":"smartphonestablets20231669","name":"Smartphones and slate tablets","regulation":"Regulation (EU) 2023/1669"}` | vérifié |
| Export complet du groupe | `GET /api/exportProducts/smartphonestablets20231669`, en-tête `x-api-key` (`RestEprelApiClient.downloadCatalogueZip`) | clé requise ; taille **non vérifiée** |
| Liste paginée | `GET /api/products/smartphonestablets20231669?_page=1&_limit=5` : HTTP 403 sans clé | vérifié |
| Fiche d'un produit | `GET /api/products/smartphonestablets20231669/{numéro}` : JSON complet sans clé | vérifié sur 4 fiches |
| Étiquette | `GET /api/products/smartphonestablets20231669/{numéro}/labels?format=SVG` : SVG sans clé, environ 830 000 caractères | vérifié (2339793) |
| Fiche d'information PDF | `https://eprel.ec.europa.eu/fiches/smartphonestablets20231669/Fiche_{numéro}_{LANGUE}.pdf` | vérifié (2339793, EN) |
| Lien QR | `https://eprel.ec.europa.eu/qr/{numéro}`, présent dans la fiche PDF | vérifié |
| Fréquence chez nous | catalogue : `EprelCatalogueScheduler`, cron `${eprel.refresh-cron:0 0 3 */2 * *}` ; rattachement : batch de 13 h, `api.eprelRefreshDays` = 2 jours, étalés par GTIN (7 jours sans fiche, `api.eprelMissRefreshDays`), seuils moins `api.eprelRefreshMarginHours` = 2 h (GOU-3421) | vérifié (code) |
| Filtre de groupes en prod | bloc `eprel:` de `open4goods-config/configs/prod/api/application-active.yml` sans `groups-to-index`, donc tous les groupes | vérifié (lecture) |
| Filtre de groupes en devsec | `api/src/main/resources/application-devsec.yml` : `televisions`, `electronicdisplays`, `ovens`, `washingmachines2019`, `washerdriers2019`. Fichier **non suivi par git** et exclu du jar | vérifié |

Clés JSON du groupe, relevées en entier sur la fiche 2339793 (Samsung `SM-S936B/DS`) et sur la
fiche 2284539 (aucune clé supplémentaire), puis retrouvées sur les deux autres pour les clés
interrogées :

| Clé JSON | Exemple | Type | Remarque |
|---|---|---|---|
| `deviceType` | `SMARTPHONE` / `TABLET` | texte | à filtrer : le groupe mélange les deux |
| `energyClass` | `B` | texte | déjà lu comme champ typé d'`EprelProduct` |
| `energyClassRange` | `A_G` | texte | |
| `energyClassImage`, `energyClassImageWithScale` | `B-Left-MediumGreen-WithAGScale.svg` | texte | nom de fichier, pas une URL |
| `repairabilityClass` | `C` | texte | A-E |
| `repairabilityIndex` | `3.23` | nombre | échelle européenne 1,00-5,00, **pas** l'indice français sur 10 |
| `repeatedFreeFallReliabilityClass` | `A` | texte | A-E |
| `fallsWithoutDefect`, `fallsWithoutDefectFullyExtended` | `270`, `null` | nombre | le second pour les pliables |
| `batteryEnduranceInCycles` | `20` | nombre | **en centaines de cycles** : la fiche PDF affiche "2 000" |
| `batteryEndurancePerCycle` | `2618` | nombre | **en minutes** (43 h 38) |
| `batteryEndurancePerCycleInHours` | `43.63` | nombre | heures décimales : à préférer |
| `ingressProtectionRating` | `IP68` | texte | |
| `ingressProtectionRatingSolid`, `ingressProtectionRatingWater` | `DUST_TIGHT`, `CONT_IMMERSION` | texte | |
| `ingressProtectionRatingSolidNumber`, `ingressProtectionRatingWaterNumber`, `immersionDepthWater` | `6`, `8`, `1.5` | nombre | |
| `batteryUserReplaceable` | `false` | booléen | |
| `ratedBatteryCapacity` | `4755` | nombre | mAh |
| `minYearsSoftwareUpdates` | `5` | nombre | années |
| `guaranteeDuration` | `24` | nombre | mois |
| `operatingSystem` | `ANDROID` | texte | |
| `isFoldable`, `shippedWithProtectiveCover`, `chargerReceptacleType`, `chargerRequiredOutputPower` | `false`, `false`, `USB_C`, `10` | divers | |
| `sparePartScore`, `softwareUpdatesScore`, `repairInfoScore` | `PRIORITY`, `MINIMUM_YEARS_5`, `NO_COST` | énumération | sous-critères de l'indice |
| `toolsScore`, `fastenersScore`, `disassemblyDepthScore` | `2.65`, `3.1`, `2.9` | nombre | sous-critères de l'indice |
| `webLinkRepairInstructions`, `webLinkInfoSparePartsAvailability`, `webLinkPretaxPrices` | URL fabricant | texte | |
| `modelIdentifier`, `supplierOrTrademark`, `productModelCoreId`, `versionNumber`, `onMarketStartDate`, `implementingAct` | `SM-S936B/DS`, `Samsung`, ..., `[2024,12,24]`, `EU_2023_1669` | divers | champs communs |

Absents : `gtinIdentifier` dans les quatre réponses publiques ; `productGroup` dans les deux
réponses dont la liste complète des clés a été relevée (2339793, 2284539). Les noms de clés de
l'export ZIP sont supposés identiques : le parseur (`JsonZipEprelCatalogueParser`) lit la même
classe `EprelProduct`, et les synonymes existants (`ENERGYCLASS`, `MINGUARANTEEDSUPPORTYEARS`)
reprennent la casse de l'API. Ce point reste **non vérifié** pour ce groupe.

## 3. Identifiants et appariement

### 3.1 GTIN

Aucune des 4 fiches ne porte de clé `gtinIdentifier` dans l'API publique (mesure du 2026-11-08).
On ignore si l'export ZIP la contient quand le fournisseur l'a déclarée. L'appariement passera
donc surtout par marque et modèle, avec la chaîne existante :
`EprelSearchService.search(gtin, models, groups)` (GTIN, modèle exact, modèle sans espaces,
préfixe, meilleur préfixe, "contient"), puis `EprelCompletionService.selectUniqueResult`
(marque, preuve de modèle par score, rejet des variantes ambiguës, ADR 0001).

Revendeurs (GOU-3106) : "iPhone 15 128 GB" est aussi enregistré par Telcos s. r. o. (2704402) sous
son propre GTIN. Sans marque catalogue, une fiche dont le GTIN est connu et diffère de celui du
produit est rejetée ; une marque reprise d'un appariement EPREL antérieur
(`Product.isBrandOnlyFromEprel`) ne compte pas comme marque catalogue, sauf si un titre d'offre la nomme
(références smartphones et titres, GOU-4964 : fiche d'un seul marchand). Le fournisseur EPREL ne
nomme la marque que si la fiche ne porte pas un autre GTIN (`Product.isEprelGtinConflicting`), et
le retrait de la source `eprel` emporte la marque qu'elle seule portait.

### 3.2 Formes de `modelIdentifier`

| Marque | `modelIdentifier` EPREL | Forme probable côté flux marchands |
|---|---|---|
| Samsung (smartphone) | `SM-S936B/DS` | `SM-S936BZKDEUB` (code couleur et région), ou "Galaxy S25+" |
| Samsung (tablettes) | `SM-X920`, `SM-X230` | idem |
| Apple | `A3094` (iPhone 15 Plus) | "iPhone 15 Plus", ou MPN `MU0D3ZD/A` |

Le suffixe `/DS` (double SIM) casse la preuve par inclusion : la forme compacte `SMS936BDS` n'est
pas contenue dans `SMS936BZKDEUB`. Le numéro réglementaire Apple (`A3094`) n'apparaît presque
jamais dans les titres marchands, et il couvre toutes les capacités et couleurs d'un modèle.
Ces deux marques dominent probablement la verticale : sans traitement dédié, une grande part des
smartphones resterait sans EPREL, donc exclue de l'ImpactScore V1.

### 3.3 Hypothèse à vérifier en premier : `productGroup`

> **Tranché le 2026-11-10 (GOU-2042) : hypothèse infirmée, aucun correctif.** Sur `eprel-products`
> (prod, rôle en lecture seule), l'agrégation `terms` sur `productGroup` renvoie
> `smartphonestablets20231669` pour 2 815 fiches (2 804 d'acte `EU_2023_1669`, dont 77 avec GTIN), et
> l'agrégation `missing` sur `productGroup` renvoie 0 fiche, tous groupes confondus. Le mapping réel pose
> `productGroup` en `keyword` cherchable ; un filtre `terms` `{"productGroup": ["smartphonestablets20231669"]}`
> renvoie bien les 2 815 fiches. Le faible taux d'appariement vient donc des identifiants (section 3.4),
> pas du filtre. Le texte ci-dessous est conservé pour mémoire.

`EprelSearchService.execute` filtre sur `productGroup` avec les valeurs de
`vertical.getEprelGroupNames()` (ici `smartphonestablets20231669`).
`EprelCatalogueService.processGroup` n'écrit jamais `group.urlCode()` dans les produits lus : il
s'en remet au champ `productGroup` du JSON exporté. Or ce champ est absent des deux réponses
publiques relevées en entier (2339793, 2284539). Les fixtures de test (`JsonZipEprelCatalogueParserTest`) et `tv.yml` (qui déclare à la
fois `televisions` et `Televisions`) laissent penser que l'export ZIP le contient pour les
anciens groupes, avec une casse variable.

Si l'export du groupe smartphones ne le contient pas, ou sous une autre forme
(`SMARTPHONE_TABLET_2023_1669` par exemple), **aucune recherche smartphone ne renvoie de résultat,
même avec tous les groupes indexés en prod**. Les 1,3 % de `CLASSE_ENERGY` relevés en mai sont
compatibles avec cette hypothèse.

Correctif si elle se confirme : dans `processGroup`, écrire `group.urlCode()` dans
`productGroup` quand il est vide, puis relancer `POST /eprel/index`. C'est une ligne, avec un
test sur une fixture sans `productGroup`.

Second point à vérifier au même moment : `EprelProduct.productGroup` est déclaré
`@Field(type = FieldType.Keyword, index = false)` (`model/.../eprel/EprelProduct.java`). Un
filtre `terms` sur un keyword non indexé ne peut s'appuyer que sur les doc values, selon la
version d'Elasticsearch et le mapping réellement posé. `GET eprel-products/_mapping` tranche :
si le champ n'est pas cherchable, le filtre échoue ou ne renvoie rien pour **tous** les groupes,
pas seulement les smartphones.

### 3.4 Règles proposées

1. Filtrer sur `deviceType = SMARTPHONE` pour la verticale `smartphones`, dans
   `selectUniqueResult` (la méthode `categoryPreference` existe déjà pour départager les groupes).
2. Samsung : comparer les racines de modèle. Côté EPREL, retirer `/DS`, `/DSN` ; côté produit,
   réduire `SM-XNNNNx` suivi de trois lettres de couleur et de région à `SM-XNNNNx`. À mesurer
   avant d'élargir à d'autres marques.
3. Apple : table de correspondance "nom commercial vers numéro A", puis
   rattachement de la fiche EPREL. **Faite (GOU-2042)** :
   `verticals/src/main/resources/eprel-model-aliases/smartphones/apple.yml`, chargée dans
   `VerticalConfig.eprelModelAliases` (`EprelModelAliasTable`). Source : page Apple
   <https://support.apple.com/en-us/108044> (publiée le 2026-10-22) ; le numéro enregistré dans EPREL
   est celui des "autres pays et régions". Les 15 smartphones Apple d'EPREL (A3090 à A3720) y sont,
   ainsi que les iPhone 15 Pro et 15 Pro Max (sans fiche EPREL) pour que leur nom ne retombe pas sur
   l'iPhone 15. Chaque libellé du produit (titres d'offres, modèle, modèles alternatifs, MPN) vote :
   numéro A exact, base de référence Apple (`MU163` pour `MU163ZD/A`), ou nom commercial le plus long
   trouvé en mots entiers, sauf après "pour", "for", "compatible"... Il faut une majorité stricte des
   votes. `EprelCompletionService` ajoute le numéro trouvé en dernier candidat de modèle : un code
   fourni par un flux reste prioritaire. Le modèle résolu par une table prouve la fiche, pas une référence du
   produit : il ne remplace pas le modèle du catalogue, seul un GTIN ou un modèle du catalogue égal le fait
   (GOU-4692). Maintenance annuelle décrite en tête du fichier.
   **Titres contre code (GOU-4854)** : quand au moins 2 titres d'offres votent et nomment tous le même modèle d'une
   table, un `MODEL` ou un modèle alternatif qui est le code exact d'un autre modèle de cette table est oublié avant
   la recherche, et la fiche est recherchée dès le batch suivant, sans attendre son jour de rafraîchissement. Sans
   cela, un Galaxy A16 5G qui portait `SM-A165F/DSB` retrouvait à chaque passage la fiche du A16 4G. Un titre
   divergent ou ambigu, un code partagé par deux entrées (`Gen.6` et `Gen.6+` de Fairphone), une référence
   commerciale Apple (`MU163ZD/A`) ou une fiche EPREL prouvée par le GTIN ne changent rien.
   **Table Samsung (GOU-4685)** : `eprel-model-aliases/smartphones/samsung.yml`, les 30 smartphones Samsung
   d'EPREL (`SM-A`, `SM-F`, `SM-G`, `SM-S`, lus le 2026-12-20), nom lu sur la page support Samsung France de
   chaque code. Un nom vendu en 4G et en 5G (Galaxy A16, A17) n'est reconnu qu'avec le réseau ; les Galaxy S24
   Plus et S24 Ultra, sans fiche EPREL, y sont pour ne pas retomber sur le S24. Un `+` collé au modèle (`S25+`)
   se lit "Plus", pas un `+` entre capacités (`12+256`) ; un marqueur d'accessoire compte dans les 3 mots avant
   le nom ("Coque pour Samsung Galaxy S25 Ultra"). Une table qui déclare `enabled: false` est livrée sans être
   chargée ; la table Samsung, livrée ainsi, est activée par GOU-4692 (retour arrière : `enabled: false`). Gain attendu : 375 smartphones avec offres
   (prod, 20/12/2026), diagnostic sur GOU-4685.
   **Table Xiaomi (GOU-4693)** : `eprel-model-aliases/smartphones/xiaomi.yml`, les 54 smartphones Xiaomi,
   Redmi et POCO d'EPREL (lus le 2026-12-20 ; les 9 tablettes du groupe restent hors verticale), nom lu sur
   une page publique qui cite le code (GSMArena, GSMchoice, phonedb, certification GCF), URL en commentaire
   de chaque code. Elle vaut pour la marque `brand` et ses `otherBrands` (XIAOMI, REDMI, POCO, XIAOMI REDMI :
   le catalogue range la plupart des Redmi et POCO sous XIAOMI). Une entrée sans `eprelModel` liste des noms
   ambigus (vendus en 4G et en 5G, ou sans fiche EPREL, gammes d'avant le 2025-06-20) : leur vote compte dans
   le total mais ne gagne jamais, si bien que "Redmi Note 14 Pro" sans réseau ne résout rien et qu'un titre
   marchand faux ("Xiaomi 15" sur des offres de Redmi 15C) n'emporte pas seul la majorité. Un `+` après un mot
   (`Pro+`, `Pro +`, `＋` pleine chasse) se lit aussi "Plus" : un "Note 14 Pro+ 5G" n'est jamais le
   "Note 14 Pro 5G". Gain mesuré sur l'export prod du
   2026-12-20 (1 471 smartphones XIAOMI, REDMI, POCO avec offres et sans classe EPREL) : la table donne un code
   EPREL à 633 d'entre elles (simulation hors ligne des règles de la table).
   **Table Motorola (GOU-4694)** : `eprel-model-aliases/smartphones/motorola.yml`. Motorola enregistre le nom
   commercial suivi du code (`edge 60 fusion (XT2503-4)`) : la table recopie l'identifiant tel quel, espaces compris,
   et le nom est la partie avant la parenthèse. La recherche EPREL essaie un candidat de plus de 2 espaces
   (`excludeIfSpaces`) par modèle exact seulement, après les autres candidats, jamais par préfixe ni par
   "contient". Deux fiches sous un même nom : attributs identiques, le plus petit numéro (g06, g06 power) ;
   attributs différents (g05, edge 70 fusion, razr 60, signature 27), une entrée sans `eprelModel`, dont le vote
   ambigu compte dans le total sans jamais gagner, comme pour Xiaomi : le nom ne résout rien et ne retombe pas sur un
   nom plus court. Même entrée pour un nom vendu sans fiche qui en contient un enregistré (edge 50 pro, edge 50
   ultra). Gain attendu : jusqu'à 175
   smartphones avec offres (prod, 20/12/2026).
   **Table Google (GOU-4694)** : `eprel-model-aliases/smartphones/google.yml`, les 14 Pixel d'EPREL (Pixel 8a à
   Pixel 11 Pro Fold). Google enregistre le modèle matériel de la version européenne (`GUR25` pour le Pixel 9), lu
   sur la page Google "Pixel phone hardware tech specs" ; les codes US et JP sont d'autres matériels et ne sont pas
   repris. `GZC4K` et `GEC77` sont enregistrés avec une espace finale : la recherche sans séparateurs les trouve.
   Pixel 9 Pro Fold, Pixel 8 et Pixel 8 Pro, sans fiche, ont une entrée sans `eprelModel` : le premier ne retombe
   pas sur le Pixel 9 Pro, et tous empêchent une fusion d'offres de plusieurs Pixel (même GTIN) de donner la fiche
   d'un seul. Gain mesuré sur l'export prod du 2026-12-20 (225 smartphones GOOGLE avec
   offres et sans EPREL) : la table donne un code EPREL à 100 d'entre eux (simulation hors ligne des règles).
   **Table HONOR (GOU-4694)** : `eprel-model-aliases/smartphones/honor.yml`, les 16 smartphones HONOR d'EPREL
   (lus le 2026-12-20 ; les 14 tablettes du groupe restent hors verticale). HONOR enregistre le code réglementaire
   (`DNY-NX9` pour le HONOR 400), lu sur la fiche Global Certification Forum de chaque code (URL en commentaire).
   Les offres omettent souvent la marque ("400 Pro", "Magic7 Lite") : les noms figurent avec et sans HONOR, jamais
   un nombre seul. Le HONOR 400 Smart, vendu en 4G (`LGN-LX1`) et en 5G (`LGN-NX1`), n'est reconnu qu'avec le
   réseau ; sans réseau, son entrée sans `eprelModel` l'empêche de retomber sur le HONOR 400. Gain
   mesuré sur l'export prod du 2026-12-20 (187 smartphones HONOR avec offres et sans
   classe EPREL) : la table donne un code EPREL à 95 d'entre eux (simulation hors ligne des règles).
   **Tables OPPO et OnePlus (GOU-4694)** : `eprel-model-aliases/smartphones/oppo.yml` et `oneplus.yml`, les 29
   smartphones OPPO et les 8 smartphones OnePlus d'EPREL (lus le 2026-12-20 ; les tablettes `OPD` restent hors
   verticale). Les deux marques enregistrent le code `CPH` de la version européenne : nom OPPO lu sur la page de
   caractéristiques OPPO de chaque code ("OPPO Reno13 5G (CPH2689)"), radio 4G ou 5G sur le Global Certification
   Forum ; nom OnePlus lu sur une page publique qui cite le code (URL en commentaire). OPPO nomme ses versions 4G sans
   "4G" (A5, A6, A6x, A5 Pro, A6 Pro, Reno13 F) : sans réseau, ces noms ont une entrée sans `eprelModel` et ne
   résolvent rien. Même entrée pour un autre téléphone dont le nom en contient un enregistré, sans fiche EPREL
   (Reno14 Pro, Reno15 Pro Max, Find X9s, OnePlus 13s, et "Nord 5G" / "Nord CE 5G", les premiers Nord, qui se lisent
   "nord 5 g"). OnePlus Nord 6 et Nord CE 6 sont enregistrés sous leur nom commercial, recopié tel quel. Gain
   mesuré sur l'export prod du 2026-12-20 (160 smartphones OPPO et 127 OnePlus avec offres et
   sans classe EPREL) : les tables donnent un code EPREL à 32 OPPO et 42 OnePlus (simulation hors ligne des règles) ;
   le reste est surtout d'avant le 2025-06-20, sans fiche.
   **Tables realme, Nothing et Fairphone (GOU-4694)** : `eprel-model-aliases/smartphones/realme.yml`,
   `nothing.yml` et `fairphone.yml` (lues le 2026-12-20). realme enregistre le code `RMX` et Nothing son numéro de
   modèle (`A059`) : nom lu sur une page publique qui cite le code (liste des appareils Google Play, bulletins de
   sécurité realme, Global Certification Forum, DeviceAtlas, fiches Rakuten Mobile), source en commentaire. Les paires
   de codes realme d'un même nom ont des batteries différentes (14 Pro, 14 Pro+, 14T, P3 5G, C75 5G), et `RMX5253`
   (C85 5G) a deux fiches aux classes différentes : ces noms ont une entrée sans `eprelModel`, comme "C65" et "C100"
   sans réseau ni suffixe, et les téléphones sans fiche dont le nom en contient un enregistré (Note 60x, C63 5G, C75x,
   CMF by Nothing Phone 3 Pro). Un nom realme fait d'un nombre et du réseau garde la marque (`realme 14 5G`) : les
   titres Icecat portent "Android 14 5G". Fairphone enregistre un identifiant qui contient le nom, une fiche par système
   d'exploitation (`The Fairphone (Gen.6) Model: FP6`, `... FP6 /e/OS`) : recopié tel quel, cherché par modèle exact ;
   un titre sans "/e/OS" désigne la fiche Android, la seule vendue par les revendeurs généralistes. Le Gen. 6+ est un
   autre téléphone : un `+` collé à un nombre et non suivi d'un chiffre se lit aussi "Plus" (`Fairphone 6+`,
   `(Gen. 6+)`, `realme 12+`), un `+` entre capacités (`12+256`) reste un séparateur. Cette lecture vaut aussi pour
   les tables actives Apple et Samsung (`iPhone 15+` = A3094, `Galaxy S 24+` = SM-S926B/DS). Gain
   mesuré sur l'export prod du 2026-12-20 (143 realme, 38 Nothing et 8 Fairphone avec offres et sans classe EPREL) :
   84 realme (simulation hors ligne des règles), 30 Nothing et 7 Fairphone (titres relus un à un) ; le reste est
   ambigu ou d'avant le 2025-06-20.
   **Activation (GOU-4694)** : les neuf tables ci-dessus sont actives, retour arrière table par table avec
   `enabled: false`. Rejeu de la vraie `EprelModelAliasTable` sur l'export prod du 2026-12-22 (3 218 smartphones de ces
   marques avec offres) : un code EPREL pour 1 263 des 2 722 fiches sans EPREL (Xiaomi, Redmi et POCO 618, Motorola 186,
   HONOR 100, Google 96, OPPO 85, realme 84, OnePlus 57, Nothing 30, Fairphone 7). Contrôle : sur les 462 fiches déjà
   rattachées par une autre voie et reconnues par une table, 458 donnent le même modèle. Un téléphone chinois que les
   marchands présentent comme son équivalent européen a une autre batterie (Redmi K80 et K90 Pro Max, moto g100 pro) :
   son nom a une entrée sans `eprelModel`. Un téléphone chinois vendu sous le nom exact de l'européen est écarté par son
   GTIN (`excludedGtins` dans `xiaomi.yml`) : la table ne le résout jamais. EPREL enregistre les Redmi et les POCO sous
   leur propre marque, alors que le catalogue les range souvent sous XIAOMI : le groupe `Xiaomi`, `Redmi`, `POCO` de
   `eprel-matching.brand-groups` accepte la fiche sur un modèle égal. Sans lui, les 113 fiches de ce type lues en bêta le
   2026-12-23 avaient un code résolu, mais aucune fiche EPREL. Une table active donne aussi le nom affiché d'un modèle technique
   (front-api, `ProductCommercialNameService`).
4. Garder le rejet des ambiguïtés : un faux rattachement donnerait une classe de réparabilité
   fausse à un produit.

### 3.5 Mesures à faire lancer sur la prod (pas d'accès ES ici)

> **Mesure avant la table Apple (2026-11-10, GOU-2042)**, `products-moustik`, verticale `smartphones`,
> `offersCount > 0` : 14 767 produits, dont 928 appariés à EPREL (6,3 %, sans `missing_eprel`), tous notés.
> Réparabilité réelle (`REPAIRABILITY_INDEX` ou `EU_REPAIRABILITY_CLASS` dans `attributes.indexed`) : 126
> des 928 notés (13,6 %), dont 0 avec la classe européenne. Apple : 11 appariés sur 1 730, tous par un flux
> qui donnait déjà le numéro A comme modèle ; Samsung : 391 sur 3 750. Environ 420 smartphones Apple avec
> offres nomment dans leurs titres un modèle présent dans EPREL (`match_phrase` sur `offerNames`). La mesure
> après le premier batch bêta suivant le déploiement est publiée sur GOU-2042 et GOU-1891.

À lancer avec le rôle en lecture seule `agents_readonly` (GOU-1870) ou par un humain.

```json
GET eprel-products/_search
{ "size": 0,
  "aggs": {
    "groupes": { "terms": { "field": "productGroup", "size": 60, "missing": "(absent)" } },
    "actes":   { "terms": { "field": "implementingAct", "size": 60, "missing": "(absent)" },
                 "aggs": { "avec_gtin": { "filter": { "exists": { "field": "numericGtin" } } } } } } }
```

```json
GET products-moustik/_search
{ "size": 0,
  "query": { "bool": { "filter": [ { "term": { "vertical": "smartphones" } },
                                   { "range": { "offersCount": { "gt": 0 } } } ] } },
  "aggs": { "exclusions": { "terms": { "field": "excludedCauses", "size": 20 } } } }
```

Lecture attendue : nombre de fiches `EU_2023_1669`, valeur réelle de `productGroup` pour ces
fiches, part avec GTIN, et nombre de smartphones avec offres exclus pour `missing_eprel`. En
complément, `GET /eprel/search?gtin=0&model=A3094` (`EprelController`) montre la fiche stockée,
`productGroup` compris.

## 4. Modèle cible

Le mapping se fait par synonymes. `AttributesConfig.resolveFromProductAttribute` consulte les
identifiants Icecat, puis `synonyms[<datasourceName>]`, puis `synonyms.all`. Les blocs
`referentials.eprel.featureName` ne sont pas lus par la résolution : ils documentent sans mapper
(l'index `byEprelFeatureGroup`, construit mais jamais lu, a été supprimé par GOU-2279). Les noms
entrants passent par `IdHelper.normalizeAttributeName` (majuscules, sans accent, séparateurs
conservés). Les synonymes vont sous `synonyms.eprel`, pas sous `all`, pour éviter les collisions
avec les marchands.

Nouveaux attributs dans `verticals/src/main/resources/attributes/` :

| Clé (à créer) | Synonyme `eprel` | Type | Score |
|---|---|---|---|
| `EU_REPAIRABILITY_CLASS` | `REPAIRABILITYCLASS` | TEXT A-E, `numericMapping` (A 100, B 80, C 60, D 40, E 20) | `asScore: true`, `participateInScores: [REPARABILITY]` |
| `EU_REPAIRABILITY_INDEX` | `REPAIRABILITYINDEX` | NUMERIC 1,00-5,00 | `asScore: true`, `MINMAX_FIXED` 1 à 5, critère V2 à la place de la classe depuis GOU-3098 |
| `FREE_FALL_RELIABILITY_CLASS` | `REPEATEDFREEFALLRELIABILITYCLASS` | TEXT A-E, `numericMapping` | `asScore: true`, `participateInScores: [DURABILITY]` |
| `BATTERY_ENDURANCE_CYCLES` | `BATTERYENDURANCEINCYCLES` (valeur x 100, section 5) | NUMERIC, cycles | `asScore: true`, `participateInScores: [DURABILITY]` |
| `BATTERY_ENDURANCE_PER_CYCLE` | `BATTERYENDURANCEPERCYCLEINHOURS` | NUMERIC, heures | non |
| `IP_RATING` | `INGRESSPROTECTIONRATING` | TEXT (`IP68`) | non |
| `BATTERY_USER_REPLACEABLE` | `BATTERYUSERREPLACEABLE` | TEXT oui/non | non |

Seuils de la classe de réparabilité (annexe II, point C, tableau 4 ; l'indice se calcule selon l'annexe IV,
point 5) : A pour R ≥ 4,00, B pour 4,00 > R ≥ 3,35, C pour 3,35 > R ≥ 2,55, D pour 2,55 > R ≥ 1,75, E pour
1,75 > R ≥ 1,00. Texte relu au JO L 214 du 31/08/2023 le 29/11/2026 (GOU-3098) ; le seul acte modificatif,
le règlement délégué (UE) 2026/879, corrige l'annexe III de neuf versions linguistiques et ne touche pas ce
tableau. En prod le 29/11/2026, 90 smartphones notés sur 1 312 ont une classe EPREL qui ne suit pas ce tableau,
pour 10 enregistrements EPREL dont la classe et l'indice sont déclarés tels quels par le fournisseur (66 Samsung
en B à 3,16, 16 iPhone 15 en C à 3,35). L'ImpactScore V2 lit donc l'indice, pas la classe.

Attributs existants :

- `CLASSE_ENERGY` : déjà alimenté par `addCoreEprelAttributes` (`energyClass`) et le synonyme
  `ENERGYCLASS`. Ajouter une entrée `referentials.eprel` pour ce groupe (documentation).
- `WARRANTY` : `guaranteeDuration` est déjà couvert par le synonyme `GUARANTEEDURATION`.
  `WarrantyParser` lit 24 hors de [0, 10] ans et le convertit en 2 ans (lecture du code ; à
  confirmer par un test).
- `MINAVAILABILITYSOFTWAREUPDATESYEARS` : ajouter `MINYEARSSOFTWAREUPDATES` (la clé smartphone
  diffère du `featureName` actuel `minAvailabilitySoftwareUpdatesYears`).
- `OPERATING_SYSTEM` : ajouter `OPERATINGSYSTEM` sous `synonyms.eprel` (le synonyme actuel porte
  un tiret bas).
- `REPAIRABILITY_INDEX` (indice français sur 10) : **ne pas** y mapper `REPAIRABILITYINDEX`.
  Mélanger deux échelles casserait `MINMAX_OBSERVED`.

Relation avec l'indice de réparabilité français : un arrêté du 26 juin 2025 abroge l'arrêté du
29 décembre 2020 fixant les critères de l'indice des téléphones mobiles, en s'appuyant sur le
règlement 2023/1669 (source AIDA/INERIS, version Légifrance **non vérifiée**). Pour les
smartphones, `EU_REPAIRABILITY_CLASS` remplace donc `REPAIRABILITY_INDEX`. EPREL couvre aussi
des modèles plus anciens encore vendus : la fiche Apple 2251145 indique une mise sur le marché
le 19 septembre 2023. La classe européenne couvrira donc une partie des modèles qui n'ont que
l'indice français.

Verticale `smartphones.yml` : ajouter les sept clés à `attributesConfig.configs`, à
`commonAttributes`, et `EU_REPAIRABILITY_CLASS`, `FREE_FALL_RELIABILITY_CLASS` à `ecoFilters`.
ImpactScore : `impactscores/smartphones.yml` pondère `REPAIRABILITY_INDEX` à 0,375 (indice
obsolète pour les modèles récents). D'après [`v2-design.md`](../../impactscore/v2-design.md)
section 9, les nouveaux critères n'entrent que dans les matrices V2, jamais dans la V1 gelée.
L'ajout à `availableImpactScoreCriterias` et la pondération relèvent de GOU-1880.

Champs `Product` : aucun nouveau, hors `sourceAttributions` (P0-4). `eprelDatas` et
`externalIds.eprel` existent déjà.

## 5. Pipeline

1. **Mesures** (section 3.5). Elles décident du point 2.
2. **Correctif `productGroup`** si nécessaire (section 3.3), puis réindexation du catalogue.
3. **Normalisation EPREL** dans `EprelCompletionService.getEprelAttributesFragments`, pour ce
   groupe uniquement :
   - `batteryEnduranceInCycles` multiplié par 100 avant émission (aucun multiplicateur
     n'existe dans `AttributeParserConfig`) ;
   - `batteryEndurancePerCycle` (minutes) ignoré au profit de `batteryEndurancePerCycleInHours` ;
   - sous-critères (`toolsScore`, `fastenersScore`...) et liens laissés dans `eprelDatas`, non
     projetés en attributs indexés.
4. **Appariement** : règles 3.4 dans `selectUniqueResult` et la table Apple.
5. **Attributs YAML** et verticale (section 4).
6. **Scores** : batch de 13 h. Aucun effet sur la V1 hors `CLASSE_ENERGY`, déjà pondéré, et hors
   la levée de `missing_eprel` pour les produits nouvellement rattachés. Ce second effet change
   le nombre de smartphones notés : le prévoir dans le suivi.
7. **Étiquette (média)** :
   - le front n'affiche que la lettre de la classe (`ProductImpactSubscoreGenericCard.vue`) :
     l'image `/images/eprel/{energyClassImage}`, jamais versionnée, répondait 404 et a été
     retirée (GOU-5213) ;
   - proposition : garder la lettre, et ajouter un lien vers l'étiquette
     complète (`.../labels?format=SVG` ou la fiche PDF) plutôt que d'embarquer un SVG de
     830 000 caractères. Le format PNG de l'endpoint est **non vérifié**.
8. **Front** : `ProductEprelDto.from` met `categorySpecificAttributes` à `null`, alors que
   `EprelDetailsTable.vue` (`getAttribute`) et `ProductPage.vue`
   (`resolveCategorySpecificAttribute`) le lisent. Par lecture du code, ces valeurs sont toujours
   vides côté front (à confirmer dans le navigateur). Les nouveaux critères passent donc par les
   attributs indexés et les scores, pas par ce DTO.
9. **Export ouvert** : colonnes `eu_energy_class` et `eu_repairability_class` dans
   `OpenDataService.GTIN_HEADER`, avec les quatre modifications habituelles (en-tête, champs
   requis, `toGtinEntry`, libellés i18n).
10. **devsec** : le fichier n'est pas suivi par git, donc l'alignement est une consigne locale,
    pas une PR. Liste à mettre (union des `eprelGroupNames` des verticales) : `televisions`,
    `electronicdisplays`, `ovens`, `washingmachines2019`, `washingmachines`, `washerdriers2019`,
    `dishwashers2019`, `dishwashers`, `refrigeratingappliances`, `refrigeratingappliances2019`,
    `airconditioners`, `smartphonestablets20231669`.
    Ou laisser la liste vide, comme en prod.

## 6. Planification et volumétrie

- Aucune nouvelle tâche planifiée : catalogue tous les deux jours à 3 h, rattachement au batch
  de 13 h (`api.eprelRefreshDays` = 2 jours pour un produit rattaché, la moitié des produits chaque
  jour selon leur GTIN ; `api.eprelMissRefreshDays` = 7 jours pour un produit sans fiche, sauf
  changement de GTIN ou de modèles, GOU-2099 ; seuils moins `api.eprelRefreshMarginHours` = 2 h,
  GOU-3421).
- Rattachement : environ 49 000 produits, jusqu'à six stratégies de recherche ES par produit
  (`EprelSearchService.search`), comme pour les autres verticales. Seuls les produits avec offres
  sont visités (`exportVerticalWithValidDate`).
- Taille de l'export ZIP du groupe : **non vérifiée**.

## 7. Sourcing transparent

- `open4goods-config/datasources/eprel.yml` **(à créer)**, sans bloc `csvDatasource` :
  `name: "EPREL (Commission européenne)"`, `portalUrl: https://eprel.ec.europa.eu`,
  `attribution: "Base européenne des produits pour l'étiquetage énergétique (EPREL)"`, licence
  "EPREL API Terms and Conditions" (champ d'attribution seulement).
- `SourceAttribution` par produit : `sourceRecordId = eprelRegistrationNumber`, `recordUrl =
  https://eprel.ec.europa.eu/qr/{numéro}` (redirige vers la fiche publique),
  `sourceUpdatedAt = publishedOnDateTS`, `retrievedAt` = date du rattachement.
- Fiche produit : la classe de réparabilité affiche "Source : EPREL" avec le lien QR et la date.

## 8. Tests et critères d'acceptation

- Fixtures : les 4 JSON publics (2339793, 2284539, 2472907, 2251145), plus une variante sans
  `productGroup`.
- Tests unitaires :
  - désérialisation `EprelProduct` : les clés du groupe arrivent dans
    `categorySpecificAttributes` ;
  - normalisation : 20 donne 2 000 cycles, la valeur en minutes est ignorée ;
  - résolution des synonymes : `REPAIRABILITYCLASS` donne `EU_REPAIRABILITY_CLASS`, et
    `REPAIRABILITYINDEX` ne donne jamais `REPAIRABILITY_INDEX` ;
  - `WarrantyParser` : 24 donne 2 ans ;
  - appariement : Samsung `SM-S936BZKDEUB` contre `SM-S936B/DS`, Apple "iPhone 15 Plus" contre
    `A3094`, tablette rejetée pour la verticale `smartphones` ;
  - import : un produit sans `productGroup` reçoit le code du groupe.
- Critères en beta :
  - part des smartphones avec offres portant `eprelDatas` mesurée avant et après, par marque ;
    seuil fixé après la première mesure ;
  - zéro fiche `TABLET` rattachée à un smartphone ;
  - échantillon de 50 rattachements vérifiés à la main (modèle, capacité sans effet) ;
  - distribution de `EU_REPAIRABILITY_CLASS` non dégénérée dans le rapport de scoring.
- Mesure de l'appariement : les endpoints de dry-run décrits par ADR 0003 sont absents de `main`
  (grep). `POST /completion/eprel/gtin/{gtin}` existe mais écrit le produit : le lancer sur beta
  sur un échantillon de 200 GTIN.

## 9. Découpage

1. Mesures prod de la section 3.5 (XS, humain ou Ops).
2. Correctif `productGroup` et test, si la mesure le justifie (S).
3. Consigne devsec et documentation de la liste des groupes (XS).
4. Attributs YAML, synonymes `eprel`, verticale `smartphones` (S).
5. Normalisation EPREL (cycles, `deviceType`) et tests (S).
6. Appariement Samsung et table Apple, avec mesure par marque (M).
7. Attribution P0-4 et lien vers l'étiquette (S, après P0-4).
8. Critères dans les matrices V2 (dans GOU-1880, pas ici).
9. Colonnes d'export ouvert (S).

## 10. Risques, challenges, questions

- **Le vrai sujet n'est pas le mapping mais le rattachement.** Sans GTIN dans les fiches
  publiques, et avec des numéros réglementaires (Apple) ou suffixés (Samsung), le taux de
  rattachement sera faible sans les règles 3.4. Comme `missing_eprel` exclut de l'ImpactScore V1
  et du sitemap de la verticale, chaque point de rattachement gagné ajoute des smartphones notés
  et des pages proposées aux moteurs. À arbitrer avec GOU-1881 : si le filtre EPREL est levé pour
  les smartphones en V2, ce plan redevient un enrichissement, sans effet sur la visibilité.
- **Hypothèse `productGroup`** : si elle se confirme, le "gain rapide" vient d'abord d'un
  correctif d'une ligne, et le même défaut peut toucher d'autres groupes récents
  (`tumbledryers20232534`).
- **Pièges d'unités** : centaines de cycles et minutes. Une erreur ici fausserait un score de
  durabilité sans alerte visible.
- **Données auto-déclarées** : les classes sont déclarées par le fabricant, sans contrôle
  préalable par un tiers. Afficher la source et la date (section 7) plutôt que présenter la
  classe comme un résultat de test.
- **Deux indices de réparabilité** : proposition, pour les smartphones, masquer
  `REPAIRABILITY_INDEX` dès qu'une `EU_REPAIRABILITY_CLASS` existe, comme pour l'indice de
  durabilité (plan 01).
- **Front muet** : les valeurs lues dans `categorySpecificAttributes` sont probablement vides
  depuis que le DTO les retire. À corriger avec ce plan ou séparément.
- Questions au propriétaire :
  1. Qui lance les deux requêtes de la section 3.5 (Ops avec `agents_readonly`, ou toi) ? Elles
     conditionnent l'effort (S ou M).
  2. Accepte-t-on une table Apple "nom commercial vers numéro A" maintenue à la main dans
     `verticals` (une centaine de lignes, une mise à jour par an) ?
  3. Pour les smartphones, la classe européenne remplace-t-elle l'indice français à l'affichage
     et dans la matrice V2, ou les montre-t-on côte à côte ?
