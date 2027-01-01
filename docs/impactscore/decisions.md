# Décisions de méthode de l'ImpactScore

Registre des décisions de Goulven sur la méthode, les seuils et la publication. Une ligne par décision ; le détail chiffré est dans les mesures citées. Les valeurs vivent dans les blocs `v2` de `verticals/src/main/resources/verticals/impactscores/<verticale>.yml` : ce document en donne la source.

## Porte n° 2 : seuils V2 et levée du filtre EPREL (13/11/2026)

- **Décision** : approuvée en entier, sans réserve (approbation board `c81ef147`, 13/11/2026 ; GOU-1877).
- **Mesures** : [`lot1-mesures-2026-11.md`](lot1-mesures-2026-11.md) (GOU-1875, ES prod du 10/11), [`lot1b-distribution-2026-11.md`](lot1b-distribution-2026-11.md) (GOU-1876, ES prod du 13/11), la mesure smartphones de GOU-2048 (12/11) et deux comptages ES prod du 13/11 (lave-linge, climatiseurs).
- **Portée** : matrices V2 seulement. Rien ne change en prod avant la porte n° 3 (simulation GOU-1887, publication GOU-1888) : les verticales restent en `methodologyVersion: 1`.

### Filtre EPREL et seuil de couverture

C = part du poids V2 des critères réellement renseignés (`v2.minRealWeightCoverage`, seuil inclusif). "Exclus EPREL" = fiches avec offre exclues seulement faute d'EPREL.

| Verticale | Notés (13/11) | Exclus EPREL | `v2.eprelRequired` | `v2.minRealWeightCoverage` | Fiches ajoutées (estimation) |
|---|---:|---:|---|---:|---:|
| Réfrigérateurs | 2 354 | 128 | `false` (filtre levé) | 0,50 | +128 |
| Lave-vaisselle | 1 011 | 305 | `false` (filtre levé) | 0,60 | +51 |
| Smartphones | 952 | 8 661 | `true` | 0,50 | 0 |
| Fours | 1 446 | 6 819 | `true` | 0,50 | 0 |
| TV | 2 151 | 176 | `true` | 0,50 | 0 |
| Lave-linge | 1 480 | 779 | `true` | 0,50 | 0 |
| Climatiseurs | 81 | 211 | `true` | 0,50 | 0 |

Les verticales qui gardent le filtre sont en "V2 sans levée du filtre" : leurs exclus sont surtout hors sujet (fours : petit électroménager ; smartphones : 20 % de claviers ou jumelles ; TV : aucune fiche n'atteint C = 0,50). Pour les smartphones, la voie retenue est l'appariement EPREL (GOU-2042).

**Périmètre des fiches ajoutées (décision CTO, GOU-2163, 13/11/2026, exécution du mandat de la porte n° 2 ; GOU-2165)** : quand `v2.eprelRequired` vaut `false`, une fiche sans EPREL entre seulement si sa couverture C atteint `v2.minRealWeightCoverage` (cause sinon : `missing_eprel_low_coverage`) : "fiches ajoutées" = fiches notées. TV : `v2.excludedEprelCategories: [MONITOR, PROFESSIONAL_DISPLAY, SIGNAGE, OTHER]` (cause `eprel_category_<CATÉGORIE>`), appliqué aussi en V1 : règle de périmètre, pas de notation (GOU-3461, GOU-3490 ; `OTHER` ajouté par GOU-3536 : 13 fiches TV, écrans pro, interactifs et mobiles, aucun téléviseur grand public). Simulation du 13/11 : 65 lave-vaisselle et 133 réfrigérateurs entrent, tous notés ; 75 TV sortent. Chiffres : [`v2-simulation-2026-11-13.md`](v2-simulation-2026-11-13.md#relance-gou-2165).

**Garde-fou** : si la simulation fait passer plus de 10 % des notés actuels d'une verticale en "Non noté", le seuil de cette verticale revient à Goulven avant la porte n° 3. QA relit dans la simulation la liste des 51 lave-vaisselle entrants (modèles professionnels).

### Libellés de position

`v2.positionLabels`, sur la part de la cohorte notée que le produit dépasse (ex æquo au même rang, design § 2.4) :

| Libellé | `minBetterThan` |
|---|---:|
| "Parmi les mieux classés" | 0,90 |
| "Au-dessus de la médiane" | 0,50 |
| "En dessous de la médiane" | 0,10 |
| "Parmi les moins bien classés" | 0,00 |

Remplace les bornes provisoires 0,90 / 0,67 / 0,33 : avec 0,67, un produit mieux classé que 60 % de sa catégorie aurait été affiché "En dessous de la médiane". **Aucun libellé sous 100 produits notés** dans la verticale (climatiseurs aujourd'hui : note et position seules).

### Bornes robustes (`v2.criteriaScoring`)

- `MINMAX_QUANTILE`, centiles **0,02 et 0,98**, sur les valeurs réelles : consommation SDR et HDR des TV (rapportée à la surface, GOU-1884), énergie par cycle des fours, eau des lave-linge et des lave-vaisselle, énergie pour 100 cycles. Exemple TV SDR : 16,6 à 172,7 W au lieu de 7,4 à 360 W.
- `MINMAX_FIXED` : consommation à l'arrêt et en veille **0 à 1 W** ; veille réseau des TV **0 à 2 W** (le centile 98 y vaut la médiane).
- Climatiseurs : bornes inchangées (13 et 2 valeurs réelles).

### Critères remplacés ou retirés (V2 ; la V1 reste gelée)

| Verticale | Changement | Raison mesurée |
|---|---|---|
| Smartphones | `REPAIRABILITY_INDEX` → `EU_REPAIRABILITY_CLASS`, même poids | classe UE sur 939/939 notés, indice français sur 123 (abrogé pour les téléphones) |
| Lave-linge | `POWER_CONSUMPTION_TYPICAL` → `ENERGY_CONSUMPTION_100_CYCLES`, même poids | 19/1 480 valeurs aux unités mélangées, contre 1 169/1 480 kWh/100 cycles d'EPREL |
| Climatiseurs | `REPAIRABILITY_INDEX` retiré, poids redistribué au prorata ; `CLASSE_ENERGY` lu sur l'échelle A+++ à D | réparabilité absente de tous les documents ; A+ à A+++ ignorés aujourd'hui (70/81 imputés) et "A" noté au maximum |
| TV | `DIAGONALE_POUCES` retirée, consommation rapportée à la surface | GOU-1884 |

## Porte n° 3 : publication de la V2 (14/11/2026)

- **Décision** : approuvée sans note, donc selon les six recommandations du dossier (approbation board `5f2236b6`, 14/11/2026 ; GOU-1888).
- **Sources** : simulation sur l'export prod du 13/11 ([`v2-simulation-2026-11-13.md`](v2-simulation-2026-11-13.md), GOU-1887) relue par QA (GOU-2162) ; analyse juridique GOU-1886 ; rendu bêta de la TV en V2 (GOU-2166, page méthode corrigée et recontrôlée dans GOU-2167).
- **Portée** : chaque vague passe `methodologyVersion: 2` par sa propre PR, livrée par le train de release (GOU-1889). Retour arrière sans release : surcharge `IMPACTSCORE_METHODOLOGY_OVERRIDES=<verticale>:1` de l'environnement de prod.

### Vagues

| Vague | Verticales | Préalable |
|---|---|---|
| 1 | Réfrigérateurs, lave-vaisselle | aucun : conseil juridique abandonné (décision 6 modifiée, GOU-2187) |
| 2 | Lave-linge, fours, smartphones | une semaine après la vague 1, suivi SEO sans alerte ; seuil lave-linge appliqué (GOU-2186) |
| 3 | TV, climatiseurs | bloc énergie TV et nouvelle simulation TV (GOU-2186) |

**Vague 3 lancée** (GOU-3799, 07/12/2026) : TV en `methodologyVersion: 2`, en prod avec le train de release qui porte la PR. Préalables levés : simulation TV relue (GOU-2186), relevé SEO J+7 de la vague 2 sans alerte (07/12), recomptage sur la prod après le batch du 05/12 : 105 TV notées sur 2 134 passent en "Non noté" (4,9 %, sous le garde-fou de 10 % ; GOU-3791, [`v2-simulation-2026-11-13.md`](v2-simulation-2026-11-13.md#relance-vague-3-après-le-batch-du-0512-gou-3791)). Valeurs du bloc `v2` de `tv.yml` inchangées (option B, `eprelRequired: true`). Climatiseurs déjà en V2 depuis GOU-3096 (décision du 29/11/2026). Retour arrière sans release : `IMPACTSCORE_METHODOLOGY_OVERRIDES=tv:1`.

### Décisions

| # | Objet | Décision |
|---|---|---|
| 1 | Lave-linge, seuil de couverture | `v2.minRealWeightCoverage` 0,50 → **0,40** : 9,5 % des notés passent en "Non noté" au lieu de 15,8 % (garde-fou de 10 %). |
| 2 | TV, bloc énergie | **Option B** : `POWER_DENSITY_SDR` 0,08 et `POWER_CONSUMPTION_SDR` (watts bruts) 0,08 au lieu de la densité seule à 0,16 ; classes SDR 0,14 et HDR 0,04 inchangées. Avec la densité seule, 15 des 20 premiers TV font 65" ou plus. Nouvelle simulation TV avant la vague 3 ; au-delà de 10 % en "Non noté", retour à Goulven. |
| 3 | Climatiseurs | V2 au seuil 0,50, sans libellé de position (moins de 100 notés) ; la note affiche "x critères sur y". |
| 4 | Lave-vaisselle, filtre EPREL | **Gardé** (`v2.eprelRequired: true`), contrairement à la porte n° 2. Sa levée reviendra à Goulven après le tri des fiches hors périmètre (GOU-2163, GOU-2165). |
| 5 | Niveaux affichés | Option A, formulés sur la position (section "Libellés de position" ci-dessus). |
| 6 | Conseil juridique | ~~Consultation d'un conseil externe avant la vague 1 sur les questions 1 ("label de développement durable" ?) et 4 (méthode et hypothèses communes) du § 6 de l'analyse GOU-1886.~~ **Modifiée le 14/11/2026** : Goulven renonce à la consultation et lance la vague 1 sans avis externe (réponse à la demande de GOU-2187 ; brief non transmis, aucune réponse de conseil). Les mesures de l'analyse GOU-1886 restent appliquées : niveaux formulés sur la position, sans pictogramme ; "x critères sur y" et date près de la note ; seuil de couverture ; mention "ni label ni certification" ; page méthode publique par catégorie. |

**Sitemap** : 7 265 fiches sans offre récente sortent du sitemap sur les sept verticales ; elles reviennent dès qu'elles ont une offre (design § 4.2). Suivi Search Console avant chaque vague puis à J+2, J+7 et J+14 ; une baisse nette des clics imputable à la bascule déclenche le retour arrière.

## Caves à vin, lancement masqué (24/11/2026)

Approbation board `bd50d2b9-b5e3-4fd8-a16b-51dd75b69808` (GOU-2629), mise en œuvre GOU-2632. La verticale `wine-cooler` est
créée avec `enabled: false` ; ces seuils s'appliquent dès le premier batch.

| Verticale | `v2.eprelRequired` | `v2.minRealWeightCoverage` | `minRatedForPositionLabel` |
|---|---|---|---|
| `wine-cooler` | `true` | 0,50 | 100 |

Ouverture (`enabled: true`, GOU-3690) : seuils inchangés, soumis à l'approbation board d'ouverture sur le SHA de la PR.

## Congélateurs (`freezer`) : lancement masqué (24/11/2026)

- **Décision** : seuils approuvés par Goulven le 24/11/2026 (approbation board `a4a2ec0a` ; GOU-2628, GOU-2631). Fiche : document `qualification-freezer` de GOU-2628.

| Verticale | `v2.eprelRequired` | `v2.minRealWeightCoverage` | `minRatedForPositionLabel` | Remarque |
|---|---|---|---|---|
| `freezer` | `true` (écarte les mini-congélateurs de marketplace sans fiche EPREL, 11 sur 30 dans l'échantillon) | 0,50 | 100 | `enabled: false` ; seuils approuvés, mais la répartition des poids est proposée en PR 1 et reste à confirmer par le CTO : matrice V1 de `refrigerator`, le poids de `CLASSE_ENERGY` (0,55) réparti entre `ENERGY_CONSUMPTION_ANNUAL` (0,40) et `CLASSE_ENERGY` (0,15) ; seuils de prix et techniques provisoires, recalcul en PR 2 |

## Compacts, climatiseurs, garantie des smartphones (29/11/2026)

- **Décision** : Goulven retient les trois recommandations (réponse à la carte de questions de GOU-3039, 29/11/2026 ; GOU-2986).
- **Source** : mesures et simulations sur l'export prod du 13/11 et la prod du 29/11, document `resultats` de GOU-3039. Aucune note n'a changé avant cette décision.
- **Portée** : une PR par sujet, livrée par le train de release. Les notes changent au batch suivant le déploiement ; retour arrière par revert.

| # | Objet | Décision |
|---|---|---|
| 1 | Lave-vaisselle et lave-linge, bloc énergie | **Option A** : `ENERGY_EFFICIENCY_INDEX` (EEI UE, synonyme `ENERGYEFFICIENCYINDEXWASH` pour les lavantes-séchantes) prend le poids V2 du kWh par cycle, qui sort de la matrice V2. Simulation lave-vaisselle : compacts dans le top 20 de 9 à 0, Spearman note/couverts de +0,09 à +0,41. Les 17 lave-vaisselle à l'étiquette de 2010 passent en "Non noté", sans repli. Poids de l'eau inchangé. **Fours : rien ne change.** Mise en œuvre : GOU-3095 (`v2-design.md`, § 2.10). |
| 2 | Climatiseurs, publication de la V2 | **V2 maintenant**, sans attendre le préalable TV de la vague 3 (porte n° 3), avec **un PRG unique par fluide** (R32 675, R290 3, R410A 2088 : valeurs de l'annexe I du règlement 517/2014) au lieu du PRG déclaré. Décision 3 de la porte n° 3 inchangée (seuil 0,50, sans libellé de position). |
| 3 | Smartphones, garantie et réparabilité | **Garantie EPREL seule** quand elle est renseignée, limitée aux smartphones (275 GTIN baissent en prod le 29/11, plus aucune divergence dans un modèle). **`EU_REPAIRABILITY_INDEX` continu** (1 à 5) à la place de `EU_REPAIRABILITY_CLASS`, au même poids, dans une PR distincte, après relecture des seuils de classe du règlement 2023/1669 et tri des 90 GTIN dont la classe ne correspond pas à l'indice. |

- **Mise en œuvre de la décision 2, climatiseurs** (GOU-3096) : `methodologyVersion: 2` dans `impactscores/air-conditioner.yml`, PRG lu
  dans la table `v2.criteriaValueTables.REFRIGERANT_GWP` par le fluide `REFRIGERANT_NAME` (conception :
  [v2-design.md](v2-design.md), § 2.9). Un fluide absent de la table n'a pas de PRG, rien n'est imputé. La V1 et
  l'attribut affiché gardent le PRG déclaré. Retour arrière sans release : `IMPACTSCORE_METHODOLOGY_OVERRIDES=air-conditioner:1`.
- **Mise en œuvre de la décision 3, garantie** (GOU-3097) : `parsers.warranty.eprelOnlyWhenPresent`, à `false` dans `_default.yml`, à `true` dans `smartphones.yml`. Une garantie EPREL lisible est la seule source ; sans elle, la plus longue des sources reste retenue. Simulation sur l'export du 13/11 avec le vrai parser (`-Dimpactscore.simulation.reparse=WARRANTY`) : mêmes indicateurs que `resultats` (modèles divergents 7 à 0, 16 GTIN de −1,42 à −1,55).
- **Mise en œuvre de la décision 3, réparabilité** (GOU-3098) : `EU_REPAIRABILITY_INDEX` en `asScore: true`, `MINMAX_FIXED` de 1 à 5, prend le poids V2 de `EU_REPAIRABILITY_CLASS` (0,5), qui sort de la matrice. Seuils relus sur le texte (annexe II, point C, tableau 4, inchangé par le règlement 2026/879) : ce sont ceux de la simulation. Les 90 GTIN incohérents en prod le 29/11 (10 enregistrements EPREL) le sont dans EPREL même, classe et indice déclarés par le fournisseur : aucune erreur de lecture de notre côté. Simulation sur l'export du 13/11, garantie EPREL comprise : 68 valeurs distinctes, 243 GTIN sur un plateau de 50 ou plus (26 %, contre 60 %), mêmes indicateurs que `resultats`.

## Réfrigérateurs, seuil de couverture (30/11/2026)

- **Décision** : approbation board `71edfb4b` (GOU-3059), sur délégation de Goulven du 30/11/2026. Mise en œuvre : GOU-3258.
- **Source** : document `mesures` de GOU-3059 (ES `products-moustik`, 29/11/2026).
- **Motif** : `CLASSE_ENERGY` pèse 0,647 et dépasse seule le seuil de 0,50 ; 113 fiches avec offre sont notées sur ce seul critère (A = 20/20), dont les 10 premières du classement, 112 en froid professionnel CHR.
- **Décision** : `refrigerator`, `v2.minRealWeightCoverage` 0,50 → **0,70** (poids, `eprelRequired`, `minRatedForPositionLabel` inchangés).
- **Effet attendu** : ces 113 fiches passent "Non noté" (4,7 % des 2 412 notées, sous le garde-fou de 10 %) ; aucune autre verticale ne change ; tête du classement à 18,4 puis vers 17,4.
- **Suites** : mesure après le premier batch (GOU-3059), puis proposition de sortie du froid professionnel (option E) et carte "au moins 2 critères réels" (option A).
- **Retour arrière** : revert de la PR.

## Réfrigérateurs, sortie du froid professionnel (02/12/2026)

- **Décision** : option E de GOU-3059, approbation board `ba8b2337` du 02/12/2026 (décision de Goulven relayée). Mise en œuvre : GOU-3468.
- **Motif** : l'étiquette du froid professionnel (CHR : armoires et tables réfrigérées, saladettes, vitrines, arrière-bars) relève du règlement (UE) 2015/1094, pas du 2019/2016 que la notation des réfrigérateurs suppose.
- **Cause du maintien** : les catégories CHR votent déjà contre la verticale (GOU-3285), mais d'autres marchands rangent les mêmes fiches sous un "REFRIGERATEUR" générique et l'emportent au vote ; jusqu'au 01/12, le groupe EPREL `professionalrefrigeratedstoragecabinets` les confirmait en plus (GOU-3313).
- **Mise en œuvre** : règle de titre de `refrigerator.yml` (`excludingPatternsFromTitles`) : types de matériel CHR et format gastronorme (GN 1/1, 2/1), puis trois marques en appoint (Polar, Combisteel, Virtus) pour les fiches dont aucun titre ne nomme le type. Aucune catégorie ajoutée : `ARMOIRE REFRIGEREE` de Cdiscount porte aussi des réfrigérateurs grand public (Brandt, Indesit, Whirlpool). Aucun nouveau mécanisme.
- **Effet mesuré** (`products-moustik`, 03/12/2026, 4 955 fiches `refrigerator` non exclues, vrai code) : 54 fiches sortent avec cette règle, 62 autres sortent déjà avec la config de `main` au prochain batch ; 3 fiches de marques CHR restent, enregistrées dans EPREL sous le règlement 2019/2016 (deux mini-bars, une cave à vin). Aucune fiche grand public touchée, aucune ne passe en `freezer` : les congélateurs armoires Tefcold sont du froid professionnel, hors du périmètre de `freezer`. Liste : document `liste-chr` de GOU-3468.
- **Contrôle après le batch** : CTO, sur GOU-3059.
- **Retour arrière** : revert de la PR.

## Nombre minimal de critères réels (02/12/2026)

- **Décision** : approbation board `4f28d022` (GOU-3059, option A). Mise en œuvre : GOU-3467.
- **Motif** : la règle ne regardait que le poids couvert (`v2.minRealWeightCoverage`) ; un critère seul pouvait
  atteindre le seuil. Cas des réfrigérateurs avant le seuil de 0,70 (`CLASSE_ENERGY` à 0,647), et des smartphones en
  théorie.
- **Décision** : `v2.minRealCriteriaCount` à **2** dans les 9 matrices V2 (`impactscores/*.yml`, le défaut n'a pas de
  bloc `v2`). Une fiche avec un seul critère réel est "Non noté", raison `FEW_CRITERIA`. Ordre des règles :
  `NO_REAL_CRITERIA` (aucun critère), puis `FEW_CRITERIA` (nombre), puis `LOW_COVERAGE` (poids). Clé absente : pas de
  minimum.
- **Effet mesuré** : 0 fiche. ES `products-moustik`, 03/12/2026, V2, `status = RATED` et `realCriteriaCount = 1` :
  une seule fiche, un réfrigérateur sans offre noté le 26/11, avant le seuil de 0,70, donc hors de la cohorte notée ;
  0 dans les 8 autres verticales.
- **Retour arrière** : revert de la PR.

## Part marque : `BRAND_RELIABILITY` (07/12/2026)

- **Décision** : Goulven retient les six recommandations de l'étude GOU-3874 (document `etude`) ; document `decisions`
  de GOU-3433, 07/12/2026. Mise en œuvre : GOU-4405 et GOU-4426 (score par produit, drapeau), GOU-4406 (matrice).
- **Intrant** : la seule note de fiabilité (0-200) du Baromètre SAV Fnac Darty, par marque commerciale et famille.
  Jamais l'ImpactScore ; ni la réparabilité ni la durabilité du baromètre. Proline et les marques propres de Fnac Darty
  sont exclues.
- **Poids** : `v2.brandCriteriasPonderation.BRAND_RELIABILITY` à **0,05** dans les 8 verticales grand public
  (réfrigérateurs, TV, lave-linge, smartphones, fours, lave-vaisselle, caves à vin, congélateurs), les autres poids V2
  multipliés par 0,95 ; **0** en climatiseurs tant que la famille n'est pas vérifiée. Normalisation `MINMAX_FIXED`
  0-200.
- **Couverture (R1)** : hors de `minRealWeightCoverage` et de `minRealCriteriaCount`. Sans valeur, son poids va aux
  critères réels, sans imputation. Statut noté ou non noté : 0 fiche change (étude, ES prod du 07/12).
- **Activation** : désactivé au merge de GOU-4406 (`impactscore.brand-reliability-verticals` vide) : matrice, notes et
  `methodologyRevision` inchangés. Par verticale, par sa propre PR : bêta sur `application-beta.yml`, prod avec
  approbation board (go séparé de Goulven), après la simulation publiée sur GOU-1889 (GOU-4410).
- **Bêta, vague 1 (18/12/2026)** : décision du CTO après la simulation (GOU-4410, PR #4355) : `tv`, `smartphones` et
  `dishwasher` dans `application-beta.yml` de l'api et de front-api (GOU-4442). Prod inchangée (drapeau vide). Vague 2
  après GOU-4440 et une nouvelle simulation.
- **Retour arrière** : retirer la verticale du drapeau (PR), puis le batch suivant.

## Cohorte européenne unique (17/12/2026)

- **Décision** : D5 du registre de l'internationalisation (décisions de Goulven du 17/12/2026 ; GOU-4363). Règle d'architecture : [ADR 0025](../adr/0025-market-and-edition.md), § 9. Inscription : GOU-4365.
- **Cohorte** : une seule par verticale pour tous les marchés, les produits avec une offre active dans un marché inclus dans la cohorte. La note, la position "meilleur que X %" et les libellés de position sont **les mêmes dans toutes les éditions**. Ni pondération ni cohorte par marché.
- **Critère manquant** : un critère propre à un pays (par exemple un indice français pour un produit absent de France) est absent pour les autres produits et s'affiche "non renseigné" dans la langue de l'édition. La méthode de la verticale le traite comme tout critère manquant, sans pénalité : en méthode 2, son poids est réparti sur les critères renseignés, sans imputation ([`v2-design.md`](v2-design.md), § 2.1) ; en méthode 1, il reçoit la moyenne de la cohorte (`missingValuePolicy: NEUTRAL`). Seuils de couverture (`minRealWeightCoverage`, `minRealCriteriaCount`) inchangés. D5 parlait d'imputer la moyenne ; l'ADR garde la méthode en vigueur, écart soumis à Goulven (GOU-4365).
- **Ouverture d'un pays** : le marché entre dans la cohorte par un réglage, basculé avec l'ouverture de son indexation. Cette bascule déplace les rangs : chaque entrée d'un marché dans la cohorte est **une nouvelle version publiée** sur `/impact-score/versions`, datée du batch qui inclut le marché pour la première fois. Ce n'est pas une nouvelle `methodologyVersion`, sauf si la méthode change. L'effet sur les rangs des produits déjà notés est mesuré avant la bascule, sur la carte d'ouverture. Un pays ouvert avec les seules offres de sources françaises (Belgique, GOU-5233) ne déplace aucun rang et ne publie aucune version : le réglage reste coupé, puis il est basculé, avec sa mesure et sa version, à la première source active dont le marché d'origine est ce pays.
- **Réglage** (GOU-4375) : `impactScoreCohortMarkets` dans `verticals/src/main/resources/verticals/_default.yml`, commun à toutes les verticales ; `FR` seul au départ, ni Autriche ni Belgique. Une fiche offerte seulement hors de ces marchés est traitée comme une fiche sans offre : ni note ni rang calculés. Le réglage n'entre pas dans `methodologyRevision`.
- **Retour arrière** : retirer le marché de la cohorte (réglage), puis le batch suivant.

## Fours : consommation aberrante et échelle A+++ à D (19/12/2026)

- **Décision** : go de Goulven du 19/12/2026 pour merger la PR #4423 telle quelle (GOU-4589, analyse sur la carte).
- **Consommation par cycle** : `parsers.bounds` de `oven.yml`, de 0,2 à 3,0 kWh pour `OVEN_ENERGY_CONSUMPTION_CYCLE` et de 30 à 200 pour `OVEN_ENERGY_EFFICIENCY_INDEX`. Une valeur hors bornes est écartée, pas ramenée à la borne. Ces bornes écartent les 0,01 kWh d'EPREL de deux cuisinières (erreur du fournisseur, notées 20/20 et 18,78) et un 5,65 qui est la valeur en MJ d'un four gaz.
- **Classe énergie** : les fours sont lus sur leur étiquette A+++ à D (règlement délégué 65/2014), comme les climatiseurs : A+++ 100, A++ 85, A+ 70, A 55, B 40, C 25, D 10 (`numericMappingByVertical.oven` de `CLASSE_ENERGY.yml`). A++ et A+ n'avaient pas de note, et A était noté au maximum.
- **Effets acceptés** :
  - la classe A passe de 18,67 à 15,04 ;
  - des fours A+ et A++ aujourd'hui "Non noté" deviennent notés ;
  - les fours gaz perdent environ la moitié de leur note ;
  - les classes E à G ne sont plus notées pour les fours.

  `methodologyRevision` est inchangée : elle ne hache ni les bornes ni `numericMapping`, comme pour GOU-2137.
- **Reste ouvert (GOU-4589)** :
  - quelle consommation EPREL retenir, la conventionnelle ou la ventilée ;
  - faut-il une nouvelle version de méthode ;
  - faut-il comparer les fours gaz aux fours électriques sur la même échelle.
- **Retour arrière** : revert de la PR, puis le batch suivant.

## Fours : une seule consommation EPREL, contrôlée par l'indice (19/12/2026)

- **Décision** : Goulven, 19/12/2026 (GOU-4613) : garder la consommation du mode le plus efficace déclaré et écarter
  une grandeur incohérente avec l'indice. Tolérance chiffrée par l'analyse de GOU-4622 (document `analyse`). Le
  merge suit le go de Goulven sur le tableau avant/après de cette analyse.
- **Règle** : de la cavité 0 de la fiche EPREL, le plus bas de `energyConsumptionCycle` et
  `energyConsumptionCycleFanForced` (kWh), gardé seulement si `|EC - EEI x SEC / 100| <= 15 %` de
  `EEI x SEC / 100`, avec `SEC = 0,0042 V + 0,55` kWh (cavité électrique) ou `(0,044 V + 3,53) / 3,6` kWh
  (cavité gaz), V en litres. Sinon, pas de valeur : le critère est absent, l'autre mode n'est pas repris.
- **Tolérance de 15 %** : écart médian 0,32 %, 1,5 % au 95e percentile, aucun écart entre 12,4 % et 28,6 % sur les
  2 002 fours notés du 19/12. 19 GTIN écartés, tous des erreurs de saisie : 0,01 kWh (NIKKEI SN554WE, BEKO
  CSS42014 x3), consommations de cavité gaz déclarées électriques (KAISER EG 6345 ELFEM, EG 6372, EG 6374 : 13
  GTIN), KKT KOLBE x2, ORBEGOZO HO 985 (indice 0,8). Le plus bas des deux modes est le plus proche de l'indice pour
  1 595 des 1 623 fours qui en déclarent deux différents. KAISER EG 9346 (MJ dans le champ kWh du mode
  conventionnel) est lu à 1,58 kWh, cohérent.
- **Mise en oeuvre** : `EprelCompletionService` émet la valeur sous `ovenEnergyConsumptionCycle`, seul synonyme EPREL
  de `OVEN_ENERGY_CONSUMPTION_CYCLE` (les deux champs bruts avaient la même datasource et le premier lu gagnait :
  0,52 kWh pour HOTPOINT, 0,73 pour INDESIT sur la même fiche). Recalculée à chaque batch depuis la fiche stockée.
  Les bornes de 0,2 à 3,0 kWh de GOU-4589 restent un second garde-fou.
- **Retour arrière** : revert de la PR, puis le batch suivant.

## Fours : gaz et électrique sur la référence du règlement (19/12/2026)

- **Décision** : Goulven, 19/12/2026 (GOU-4613) : un four gaz n'est plus comparé à un four électrique sur ses kWh.
  Option C de l'analyse de GOU-4622, merge après le go de Goulven sur le tableau avant/après.
- **Règle** : le critère V2 de consommation devient `OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT`, dérivé de la
  consommation, du volume et de la source d'énergie : un four électrique garde sa consommation, un four gaz prend
  `EC x SEC_élec(V) / SEC_gaz(V)`, la consommation d'une cavité électrique de même volume et de même indice. Même
  poids V2 (0,4117647) et mêmes bornes (quantiles 0,02 / 0,98) que `OVEN_ENERGY_CONSUMPTION_CYCLE`, qui reste affiché
  et reste dans la V1. Sans volume ou sans source d'énergie connue, pas de valeur.
- **Options écartées** : deux cohortes (41 fours gaz : retirer un seul modèle déplace la note de consommation de
  tous les fours gaz de 1,09 sur 5 en médiane) ; l'indice pour tous (Spearman 0,47 avec le classement des fours
  électriques, médiane -5 points, et la classe est déjà l'indice en paliers).
- **Effets** (prod du 19/12, avec la règle de consommation ci-dessus, par rapport à `main` après GOU-4589) : 19 fours
  sortent de la cohorte notée, aucun n'entre ; médiane des fours électriques de 12,00 à 9,72 (les bornes de la
  consommation passent de 0,54 / 1,48 à 0,52 / 0,98 kWh) ; fours gaz de 5,33 à 10,05 en médiane.
- **Version de méthode** : pas de V3. La clé du critère change, donc `methodologyRevision` passe de `8c729d5e` à
  `49ab9e22`.
- **Retour arrière** : revert de la PR, puis le batch suivant.

## TV : garantie EPREL égale à une durée de support (24/12/2026)

- **Décision** : approbation board `00975e75-7038-4dde-99a2-bbf77ebf3bfc`, Goulven, 24/12/2026. Mesure : document
  `mesure` de GOU-5111. Mise en œuvre : GOU-5122.
- **Motif** : des fournisseurs saisissent la durée de support dans le champ garantie d'EPREL. HAIER H65M92FUX était
  premier du classement avec 8 ans de garantie, pour 8 ans de support, 8 de mises à jour et 7 de pièces.
- **Règle, TV seulement** : une garantie EPREL de 5 ans ou plus, égale à la durée de support, de mises à jour ou de
  pièces déclarée par EPREL pour le même produit, est écartée. La garantie vient alors des autres sources, sinon elle
  est absente. Ce n'est pas un plafond : 8 ans avec 7/7/7 reste.
- **Clé** : `parsers.warranty.eprelIgnoredFromYearsWhenEqualToSupport`, à `5.0` dans `tv.yml`, absente ailleurs (règle
  inactive). Des smartphones ont une vraie garantie de 5 ans. La déclaration EPREL brute reste dans la fiche.
- **Effets** (export prod du 24/12, `ImpactScoreSimulationTest` avec `-Dimpactscore.simulation.reparse=WARRANTY`) :
  21 TV concernées, dont 20 notées ; 18 n'ont plus de garantie, 3 PANASONIC reprennent les 2 ans de la Fnac. 2 112 TV
  notées avant et après. H65M92FUX de 14,20 à 13,55 (rang 1 à 3), CELED32SGHD24B6 de 13,31 à 12,63 (4 à 15). La
  cohorte bouge : une garantie de 1 an perd 0,26 à 0,48 point, 3 ans en gagne 0,22 à 0,36.
- **Limite** : un fabricant qui offre vraiment 5 ans, avec 5 ans de support, serait écarté à tort. Aucun cas trouvé.
- **Version de méthode** : pas de V3, `methodologyRevision` inchangée (critères, poids et bornes ne changent pas).
- **Retour arrière** : retirer la clé de `tv.yml`, puis le batch suivant.

## TV, lave-linge, lave-vaisselle : valeurs impossibles écartées avant le calcul (28/12/2026)

- **Décision** : carte GOU-5385, demandée après les alertes du garde-fou de GOU-4773. Poids, critères et formule ne
  changent pas.
- **Règle** : `parsers.bounds`, comme pour les fours (GOU-4589). Une source hors bornes ne vote pas ; sans autre
  source plausible, le critère est absent.
  - Puissance à l'arrêt (TV, lave-linge) : de 0 à 3 W. Écarte 20 et 110 W (veille Icecat de TV LG et Samsung),
    5 W (Salora, une vraie veille mais pas un arrêt) et 72 W (Gorenje, le bruit saisi au mauvais endroit).
  - Eau du lave-vaisselle : de 2,5 à 25 L. Écarte 1,9 L pour 16 couverts (Cecotec).
  - Eau du lave-linge : de 15 à 200 L. Indice d'efficacité du lave-linge : de 15 à 150. Écarte un indice 9 (Cecotec,
    sa capacité en kg).
- **Valeurs vraies, plage du garde-fou élargie** : 130 à 180 L (cycle lavage et séchage de lavantes-séchantes) et
  l'indice 18,2 des Samsung WF90H09C4S/W (0,173 kWh par cycle pour 9 kg). Notes inchangées.
- **Indice de durabilité marchand avant l'indice de réparabilité officiel** (deux Sharp) : ordre gardé par GOU-4614,
  sans `officialSource` sur TV et lave-linge. Le garde-fou ne le signale plus.
- **Effets** (export prod du 28/12, produits avec offres, `ImpactScoreSimulationTest`) : 10 produits changent de note,
  de +0,30 à +0,46 point, et de -0,83 pour le Cecotec (3e à 51e). Aucun autre produit ne bouge. Notés avant et après :
  2 079 TV, 2 043 lave-linge, 1 281 lave-vaisselle.
- **Version de méthode** : pas de V3, `methodologyRevision` inchangée.
- **Retour arrière** : retirer les bornes des trois YAML et remettre `officialSource`, puis le batch suivant.

## Lavantes-séchantes : eau du lavage seul (28/12/2026)

- **Décision** : approbation board `2fd9edf2-6fb0-44c9-a2bc-c7e3f33a1e4d`, Goulven, 28/12/2026. Simulation et mise en
  œuvre : GOU-5390. Poids, critères et formule ne changent pas.
- **Motif** : EPREL déclare deux eaux pour une lavante-séchante, le lavage seul et le cycle lavage et séchage. Aucune
  n'était lue : 230 des 315 fiches avec offres n'avaient pas d'eau, et des marchands donnaient le cycle complet
  (Candy 8059019005980 : 115 L, pour 44 L au lavage).
- **Règle** : `WATERCONSUMPTIONWASH` d'EPREL est un synonyme de `WATER_CONSUMPTION`. EPREL passe avant les marchands,
  comme pour les autres lave-linge. Même principe que l'indice d'efficacité du lavage seul (GOU-3095).
- **Borne** : le maximum passe de 200 à 100 L, dans `parsers.bounds` et dans `v2.criteriaChecks`. Il remplace celui de
  l'entrée précédente : au-delà de 100 L, c'est un cycle lavage et séchage.
- **Non retenu** : la classe énergie reste celle du cycle complet. L'eau annuelle de l'ancienne étiquette n'est pas
  convertie en litres par cycle.
- **Effets** (export prod du 28/12, produits avec offres, `ImpactScoreSimulationTest` avec
  `-Dimpactscore.simulation.reparse=WATER_CONSUMPTION,POWER_CONSUMPTION_OFF,ENERGY_EFFICIENCY_INDEX`) :
  - 2 043 lave-linge notés avant, 2 039 après. Quatre lavantes-séchantes de l'ancienne étiquette n'ont plus d'eau
    plausible et passent en "Non noté" : 7332543610914, 8806087867909, 8806098241880, 8806098430895.
  - 315 lavantes-séchantes : de -3,73 à +3,05 points, médiane de 10,93 à 10,39.
  - 1 722 lave-linge : leur eau ne change pas, mais les bornes de la catégorie bougent avec la cohorte. De -1,10 à
    0,00 point, médiane de 13,77 à 13,20.
- **Version de méthode** : pas de V3, `methodologyRevision` inchangée (`e423dc13`).
- **Retour arrière** : retirer le synonyme et remettre 200 L dans les deux YAML, puis le batch suivant.

## Fours : la garantie sort de la note (28/12/2026)

- **Décision** : Goulven, 28/12/2026 (GOU-5422). Mesure : document `mesure` de la carte.
- **Motif** : la garantie pesait 23,5 % de la note sans départager les fours. 98,4 % des garanties connues sont de 2 ans
  et 51 % seulement des 2 323 fours publiables en ont une ; EPREL n'en donne aucune pour les fours. Comme presque tous
  ont 2 ans, 2 ans valait 2,51 sur 5 : un bon four perdait des points parce que sa garantie était connue.
- **Règle, fours seulement** : `WARRANTY` sort de `v2.criteriasPonderation`, son poids va aux autres critères au prorata.
  `OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT` passe de 0,4117647 à 0,5384615, `CLASSE_ENERGY` de 0,2352941 à 0,3076923,
  `WEIGHT` de 0,1176471 à 0,1538462. La part marque, les seuils et la règle des critères absents ne changent pas.
- **Ce qui reste** : la durée de garantie est toujours lue, indexée, affichée sur la fiche et publiée en open data. La V1
  la garde.
- **Conséquence** : `WARRANTY` était le seul critère du score composé `DURABILITY` des fours, qui n'est plus calculé.
  L'assistant de choix ne propose plus "Durabilité" pour les fours (règle commune depuis GOU-5454 : `v2-design.md`, 2.5).
- **Effets** (calcul hors ligne de la carte sur la prod du 28/12, notes de prod reproduites à 0,01 près sauf une ;
  `ImpactScoreSimulationTest` n'a pas été rejoué, faute d'export) :
  - 2 282 fours notés avant, 2 281 après ; poids couvert moyen de 0,835 à 0,932 ;
  - 1 177 notes bougent, 733 baissent et 444 montent, 839 de plus de 0,5 point ;
  - garantie de 2 ans : de -1,71 à +2,76 points, -0,10 en moyenne ; 1 an : +2,50 en moyenne ; 3 ans : -1,85 en
    moyenne ; sans garantie : inchangé ;
  - 24 fours à la note la plus haute (18,79), contre 13.
- **Contrepartie acceptée** : l'énergie (consommation et classe) porte 85 % du poids des critères.
- **Version de méthode** : pas de V3. La matrice change, donc `methodologyRevision` passe de `49ab9e22` à `9e9b23f6` : un
  four sans offre, noté avec l'ancienne révision, n'affiche plus sa note (GOU-4734).
- **Retour arrière** : revert de la PR, puis le batch suivant.

## Moniteurs : TCO Certified, valeurs estimées, empreinte carbone (29/12/2026)

- **Décision** : Goulven, 29/12/2026 (GOU-5572, décisions 4, 5 et 11). Mise en œuvre du registre et de la règle :
  GOU-5621. La verticale `monitor` et sa matrice viennent avec GOU-5623.
- **TCO Certified sur les moniteurs** : l'absence de certificat s'affiche "non certifié" et compte dans la note,
  seulement pour un modèle identifié avec certitude et vendu depuis 2022. Le rapprochement se fait par modèle exact, à
  partir de la référence EPREL de la fiche, jamais par famille.

  | Cas | Valeur |
  |---|---|
  | Certificat actif au nom exact du modèle | certifié, génération du certificat (9 ou 10) |
  | Aucun nom égal ni proche, fiche EPREL reliée, mise sur le marché EPREL en 2022 ou après | "non certifié", `TCO_CERTIFIED_GENERATION` = `0` |
  | Certificat expiré seulement | "certifié jusqu'au ..." (`TCO_CERTIFIED_VALID_UNTIL`), sans génération |
  | Nom proche mais pas égal (`GW2790` et `GW2790TC`) | rien |
  | Mise sur le marché avant 2022, ou date absente | rien |
  | Registre absent ou vide | rien |

  Les noms de gamme sont retirés des deux côtés (`ProLite`, `FlexScan`, `ColorEdge`, `MultiSync`), ainsi que la marque
  en tête du nom ; un nom entre parenthèses (ViewSonic dans EPREL) compte comme un nom. "Proche" : l'un des noms
  contient l'autre (4 caractères au moins) ou le joker `*` d'un nom du registre le couvre.
- **Portables** : un portable sans certificat reste sans valeur (rapprochement par famille, GOU-4168). Le
  certificat expiré suit la règle des moniteurs depuis GOU-5644 (entrée suivante).
- **Aucune valeur estimée dans la note** : une valeur estimée (déduite d'une autre fiche, d'une famille ou d'un modèle)
  peut s'afficher, jamais entrer dans un score. Sans trois critères réels, la fiche est "Non notée" (entrée
  "Nombre minimal de critères réels" ci-dessus).
- **Empreinte carbone déclarée** : affichée, jamais notée. Cette règle remplace la réponse de Goulven du 30/11/2026.
- **Version de méthode** : rien ne change pour les verticales notées ; la note des moniteurs naît avec leur verticale.
- **Retour arrière** : revert de la PR ; la passe suivante ne lit plus les certificats d'écran et retire les valeurs
  écrites. Ne pas retirer `eprel-model.monitor` seul : les moniteurs passeraient au rapprochement par famille, que la
  décision exclut.

## Portables : un certificat TCO expiré ne compte plus (29/12/2026)

- **Décision** : le CTO, 29/12/2026 (GOU-5644), avant la demande d'ouverture de `laptop` (GOU-5598), où Goulven la
  verra. `laptop` est masquée : rien ne change pour le public.
- **Règle** : un certificat portable archivé (`status` différent de `Active`) n'atteste plus rien. Il ne porte que
  `TCO_CERTIFIED_VALID_UNTIL`, sans `TCO_CERTIFIED_GENERATION`, et ne donne plus de points à `TCO_CERTIFIED`. Même
  règle que les moniteurs (entrée précédente).
- **Inchangé** : rapprochement par famille, certificat actif préféré dans une famille, portable absent du registre
  sans valeur (jamais "non certifié").
- **Effet attendu** : 651 portables neufs notés en prod (simulation du 29/12), au-dessus du seuil de 300 ; la bêta en
  notait 695 le 29/12 avec la génération des certificats archivés.
- **Retour arrière** : revert de la PR ; la projection suivante réécrit la génération des certificats archivés.

## Smartphones : poids de Boulanger et garantie EPREL sous 12 écartés (30/12/2026)

- **Décision** : Goulven, 30/12/2026. Mesures : GOU-5594 et GOU-5647. Mise en œuvre : GOU-5666. Smartphones seulement ;
  poids des critères, bornes et formule ne changent pas.
- **Motif, poids** : Boulanger donne le plus souvent un poids emballé, 1,82 fois celui d'Icecat (médiane de 110
  smartphones), contre 1,03 à 1,08 dans les autres catégories comparées.
- **Motif, garantie** : le champ EPREL est en mois. Une valeur de 3, 5 ou 6 peut être en mois ou en années, et elle était
  lue en années (6 donnait 6 ans).
- **Règle, poids** : la source `Boulanger` ne compte plus. Le poids vient d'une autre source, sinon il est absent.
- **Règle, garantie** : une garantie EPREL dont la valeur brute est sous 12 est écartée. La garantie vient alors d'un
  marchand, sinon elle est absente. 12 est gardé (1 an). Les garanties marchandes ne changent pas.
- **Clés** : `excludedSourcesByVertical.smartphones` dans `attributes/WEIGHT.yml` ;
  `parsers.warranty.eprelIgnoredBelowRawValue`, à `12.0` dans `smartphones.yml`, absente ailleurs (règle inactive). Les
  valeurs brutes restent dans la fiche.
- **Effets** (export prod du 30/12, `ImpactScoreSimulationTest` avec
  `-Dimpactscore.simulation.reparse=WEIGHT,WARRANTY`, les deux règles ensemble) : 5 047 smartphones notés avant et après.
  Poids changé sur 164, dont 148 sans autre poids. Garantie retirée sur 16 (7 Hotwav, 6 Motorola, 3 OnePlus Nord 6).
  245 notes bougent de plus de 0,05 point, 36 de plus de 0,5, au plus -1,76 (Hotwav, de 15,31 à 13,55). OnePlus Nord 6
  reste premier (18,89 à 19,17) ; trois Crosscall sans autre poids entrent dans les 10 premiers (Core-X7, Core-M6,
  Core-X5).
- **Limite** : sans garantie ni poids, le critère est absent et la note se calcule sur les autres. Un téléphone peut
  donc monter en perdant une donnée, comme OnePlus Nord 6 et les trois Crosscall.
- **Version de méthode** : pas de V3, `methodologyRevision` inchangée (critères, poids et bornes ne changent pas).
- **Retour arrière** : retirer la ligne `smartphones` de `WEIGHT.yml` ou la clé de `smartphones.yml`, chacune seule,
  puis le calcul suivant.

## Garantie : "Période de garantie" d'Icecat, en dernier recours (30/12/2026)

- **Décision** : carte GOU-5747 (mesure GOU-5744). Toutes les catégories ; poids des critères, bornes et formule ne
  changent pas.
- **Motif** : Icecat donne la garantie dans le champ "Période de garantie", qui n'était pas lu. 20 produits notés avec
  offres n'avaient aucune garantie alors qu'Icecat en donne une, dont trois téléviseurs Haier M92 dans les 10 premiers.
- **Règle** : la valeur d'Icecat compte seulement quand aucune autre source (EPREL, marchands) ne donne une garantie
  lisible. Elle ne change jamais la garantie des autres sources, plus courte ou plus longue. Au-dessus de 5 ans, elle est
  écartée : sur le lave-linge Beko BMWEU10147DA, les 10 ans d'Icecat sont la garantie du moteur.
- **Pourquoi pas la plus longue des sources** : Icecat donne aussi ce champ sur des produits déjà garantis. Mesuré sur
  les téléviseurs, il en aurait changé 80 (EPREL à 1 an, Icecat à 2 ; 5 ans sur des LG OLED, sans doute la dalle seule)
  et 77 notes de plus de 0,5 point, jusqu'à +2,03 (LG OLED48C51LA) ; 18 garanties de réfrigérateurs.
- **Clés** : synonyme `icecat.biz` `PERIODE DE GARANTIE` dans `attributes/WARRANTY.yml` ;
  `parsers.warranty.fallbackDatasources` (`icecat.biz`) et `parsers.warranty.fallbackMaxYears` (`5.0`) dans
  `_default.yml`. Une garantie EPREL écartée (GOU-5122, GOU-5666) ne compte pas comme une autre source.
- **Effets** (export prod du 30/12 des produits avec offres ou notés, `ImpactScoreSimulationTest` avec
  `-Dimpactscore.simulation.reparse=WARRANTY` avant et après ; fours, smartphones et portables non simulés : la mesure
  GOU-5744 n'y trouvait aucun produit noté sans garantie avec ce champ) : 21 garanties ajoutées, toutes à 2 ans (téléviseurs 3,
  réfrigérateurs 7, congélateurs 5, lave-linge 3, lave-vaisselle 2, climatiseurs 1). Aucune garantie existante ne change,
  aucune note perdue. 20 notes bougent de plus de 0,05 point, 5 de plus de 0,5, de -0,78 (Beko BMX7126DB, de 14,75 à
  13,97) à +0,23. Téléviseurs : 3 notes, H65M92FUX de 13,55 à 13,31, H75M92FUX de 13,27 à 13,07, H85M92FUX de 13,05 à
  12,87 et sort des 10 premiers. Aucun nouveau premier.
- **Limite** : une valeur d'Icecat de 5 ans ou moins qui ne couvre qu'une pièce n'est pas reconnue. La durée ajoutée est
  presque toujours 2 ans, sous la moyenne : la note de ces produits baisse en général.
- **Version de méthode** : pas de V3, `methodologyRevision` inchangée (critères, poids et bornes ne changent pas).
- **Retour arrière** : retirer le synonyme de `WARRANTY.yml`, puis le calcul suivant. Retirer seulement
  `fallbackDatasources` ferait compter Icecat comme les autres sources (la plus longue l'emporte).

## TV : veille réseau incohérente, support de plus de 12 ans, téléviseurs d'hôtel (30/12/2026)

- **Décision** : accord de Goulven du 30/12/2026 (GOU-5744), sur la mesure du CTO du même jour. Téléviseurs seulement ;
  critères, poids et formule ne changent pas. La règle des premières places, du même accord, est traitée à part.
- **Motif** : le premier du classement devait ses deux 20/20 à une veille réseau de 0 W, sous sa veille simple de 0,5 W,
  et à un support garanti de 15 ans. Le deuxième était un téléviseur d'hôtel, vendu aux professionnels.
- **Règle, veille réseau** : une veille réseau inférieure ou égale à la veille simple est écartée. Sans veille simple,
  elle est gardée. La comparaison porte sur les deux valeurs retenues. L'égalité est un second accord de Goulven du
  30/12/2026 : le Smart Tech 24HN01V3CA, vendu comme non connecté, restait 8e avec 0,3 W pour les deux veilles.
- **Règle, support** : un support garanti de plus de 12 ans est écarté ; 12 est gardé. Le seuil tombe entre les deux
  plus hautes valeurs mesurées, 11 et 15 ans.
- **Règle, hôtel** : les téléviseurs d'hôtel sortent du classement, comme les écrans professionnels. EPREL les classe
  `TELEVISION` : la liste donne donc 194 références (LG 75, Samsung 78, Philips 41). Chaque référence, ou sa
  série, a une page du fabricant sous "Hotel TV", "Hospitality TV" ou "Professional TV", relevée le 30/12/2026 (liste
  des pages dans la PR #4975). Ni préfixe ni finale : un H dans une référence LG ne prouve rien (43UH610V est un modèle
  grand public).
- **Clés** : `parsers.ignoredUnlessAbove` et `parsers.bounds.MINGUARANTEEDSUPPORTYEARS` dans `verticals/tv.yml` ;
  `v2.excludedModels` dans `verticals/impactscores/tv.yml`, cause `excluded_model`.
- **Affichage** : une valeur écartée n'est plus un critère de la note ni une ligne de la fiche technique. La valeur
  brute reste dans le détail des sources, et le tableau EPREL de la fiche garde la déclaration EPREL. La frise de vie du
  produit suit la durée retenue par la note (GOU-5757).
- **Téléviseurs d'hôtel** : ils gardent leur page, sans note ni rang. Ils sortent des listes et aussi du flux Google
  CSS, qui écarte les fiches exclues (`CssEligibilityService`).
- **Téléviseurs sans offre** : à la date de cette décision, le calcul ne les renotait pas et ils gardaient leur ancienne
  note jusqu'au retour d'une offre. Depuis GOU-5912, le batch les renote sur les échelles du jour, sans rang. Un
  téléviseur d'hôtel sans offre perd sa note, comme toute fiche exclue.
- **Effets** (mesure du CTO, export prod du 30/12, valeurs retirées de l'export) : les deux premières règles corrigent 27
  des 2 117 téléviseurs notés. 1 986 notes bougent de plus de 0,05 point, parce que 15 ans servait de maximum à toute la
  catégorie ; 20 bougent de plus de 0,5. Une centaine de téléviseurs d'hôtel perdent leur note, et les autres notes
  bougent alors de 0,02 point au plus. Mesure faite sans l'égalité ni la garantie d'Icecat (GOU-5747, entrée
  précédente).
- **Effet de l'égalité** (simulation finale du 30/12, export prod) : 25 téléviseurs de plus, 25 notes en baisse, de 0,72
  point au plus. Aucune note perdue.
- **Avec la garantie (GOU-5747)** : les règles ne se gênent pas. Un support écarté reste lu dans EPREL quand la règle de
  GOU-5122 cherche une garantie égale à une durée de support.
- **Limites** : la règle ne dit pas laquelle des deux veilles est fausse. Pour le Hisense 85E7S (0,5 W en réseau, 2 W en
  veille simple), c'est peut-être la veille simple ; la veille réseau est écartée quand même. Des téléviseurs connectés
  déclarent la même valeur pour les deux veilles (Haier H65S900UX) : ils perdent ce critère sans preuve que leur valeur
  est fausse. Un nouveau téléviseur d'hôtel entre au classement tant que sa référence n'est pas dans la liste.
- **Version de méthode** : pas de V3, `methodologyRevision` inchangée.
- **Retour arrière** : retirer les clés des deux YAML, chacune seule, puis le calcul suivant.

## Dix premières places réservées aux produits assez renseignés (30/12/2026)

- **Abandonnée** : Goulven, 01/01/2027 (GOU-5961). Éteinte en bêta (GOU-5965), jamais allumée en prod. Le reste de cette
  entrée décrit la règle telle qu'elle avait été décidée ; son code est retiré ensuite (GOU-5966).
- **Décision** : Goulven, 30/12/2026 (approbation b4eb9aad, règle 4). Mesure et mise en œuvre : GOU-5744. Livrée éteinte :
  l'allumage attend que la phrase qui l'explique soit au-dessus de la liste et dans le HTML du serveur, et que le temps de
  réponse du tri soit mesuré.
- **Motif** : un produit dont peu de critères sont connus peut prendre la tête sur ce peu.
- **Règle** : dans une catégorie, les 10 premières places vont aux mieux notés des produits dont les critères renseignés
  pèsent au moins 80 % du total (valeur exacte, 79,5 % ne suffit pas). L'ordre des notes reprend ensuite, produits écartés
  compris. Aucune note ne change. Moins de 10 produits éligibles : aucun trou.
- **Portée** : toutes les verticales sauf les climatiseurs, dont EPREL ne donne pas la consommation horaire.
- **Filtres** : les dix places sont celles de la catégorie entière. Une liste filtrée garde cet ordre et n'en réserve pas
  d'autres : le rang de la fiche reste celui de la liste.
- **Clés** : `v2.reservedPlaces` (`places`, `minRealWeightCoverage`) dans `impactscores/<verticale>.yml` ;
  `impactscore.reserved-places-verticals` dans les `application.yml` de api et front-api, vide par défaut et en prod.
- **Bêta** : allumée le temps d'un essai (GOU-5766), éteinte le 01/01/2027 (GOU-5965) dans api et front-api, par la même
  PR. Au redémarrage, les listes reprennent l'ordre des notes et les phrases disparaissent ; les rangs des fiches suivent
  au calcul suivant. L'alerte "Qualité de la donnée faible", dont le seuil vient de cette règle, disparaît aussi, comme en
  prod.
- **Limite** : les doublons que les listes masquent font partie du classement du batch et peuvent occuper une place.
- **Version de méthode** : pas de V3, `methodologyRevision` inchangée.
- **Allumage** : api d'abord, puis front-api une fois un calcul passé. Dans l'autre ordre, la liste, la page de méthode et
  le MCP annoncent la règle avant qu'elle soit appliquée. Entre les deux, les listes gardent l'ordre des notes, alors que
  la fiche (rang, pourcentage, niveau, couleur, phrase factuelle) suit déjà la règle, sans l'expliquer : enchaîner les
  deux étapes.
- **Retour arrière** : l'ordre inverse. Vider la propriété de front-api (listes et phrases suivent au redémarrage), puis
  celle de api (les rangs suivent au calcul suivant).

## Version 3 du calcul : valeur basse publiée, échelles figées, fin des places réservées (31/12/2026)

- **Décision** : Goulven, 31/12/2026. Mise en œuvre : GOU-5820. Livrée éteinte : toutes les verticales restent en version
  2, et leurs notes, rangs et révisions ne changent pas.
- **Motif, valeur manquante** : en version 2, le poids d'un critère inconnu est réparti sur les critères connus. Ne pas
  donner une valeur moyenne ou mauvaise peut donc faire monter la note.
- **Motif, échelles** : la note d'un produit dépendait des autres produits du jour. Un seul produit extrême, ajouté ou
  retiré, déplaçait les notes de toute la catégorie.
- **Formule** : `note = 4 x somme(poids x valeur) / somme(poids)`, sur les critères qui s'appliquent au produit. La valeur
  va de 0 à 5. Connue, c'est sa place entre deux bornes figées ; inconnue, c'est la valeur basse publiée du critère.
- **Valeur basse** : le premier quart des valeurs connues du critère, parmi les produits notés (`P25`). C'est une règle
  publiée, la même pour tous les produits de la catégorie, et non une estimation de la valeur du produit : elle n'est
  jamais affichée comme sa valeur et ne compte pas parmi les critères connus.
- **Échelles figées** : bornes et valeurs basses sont calculées une fois, écrites dans un fichier par catégorie et publiées
  avec la version. Une valeur hors des bornes compte comme la borne la plus proche. Ajouter ou retirer un produit ne change
  plus aucune autre note ; les rangs, eux, bougent toujours.
- **"Sans objet" n'est pas "inconnu"** : un critère qui n'existe pas pour un type de produit sort du total des poids et de
  la couverture. Un seul cas : la consommation horaire des climatiseurs, non déclarée quand le registre EPREL donne le type
  `OTHER` (surtout des split). Une classe HDR absente sur un téléviseur est inconnue.
- **Places réservées** : la version 3 n'en a pas. La valeur basse répond au même motif, un produit peu renseigné en tête.
- **Inchangé** : seuils "Non noté", calculés sur les seules valeurs connues ; critère de marque, compté s'il est connu et
  jamais à la valeur basse.
- **Garantie** : 0 an vaut 0, 5 ans valent 5, au-delà rien de plus. Les smartphones et les climatiseurs suivent la même
  règle à titre provisoire : c'est un choix de mise en œuvre, à confirmer avec les poids de la version 3.
- **Froid** : pour les réfrigérateurs, congélateurs et caves à vin, les bornes du bruit et du poids sont prises aux
  centiles 2 et 98, et non au minimum et au maximum. Même règle pour la consommation annuelle des congélateurs et des
  caves à vin.
- **Remplace, en version 3 seulement** (la version 2, seule active, garde ces règles) :
  - le principe de la version 2, décidé le 08/11/2026 : un critère inconnu sort du calcul
    ([`v2-design.md`](v2-design.md)) ;
  - le "critère manquant" de l'entrée du 17/12 (Cohorte européenne unique) : poids réparti, sans valeur de remplacement ;
  - "Aucune valeur estimée dans la note" du 29/12 (Moniteurs), pour la valeur basse seulement. Une valeur déduite d'une
    autre fiche, d'une famille ou d'un modèle n'entre toujours pas dans la note, sauf entre fiches prouvées du même
    produit (entrée suivante) ;
  - les dix premières places du 30/12.
- **Limite** : quand le premier quart égale la meilleure valeur connue, ne rien déclarer vaut autant que la meilleure
  valeur. C'est le cas de la garantie des climatiseurs (données ouvertes du 27/12/2026 : 17 valeurs connues, toutes de 2
  ans). Le générateur d'échelles liste ces critères.
- **Limite des échelles livrées** : elles viennent des données ouvertes du 27/12/2026, pas d'un export de production. Elles
  sont marquées `provisional` et une verticale en version 3 les refuse.
- **Climatiseurs** : la consommation à l'arrêt n'est pas dans la matrice `v3`. C'est un choix de mise en œuvre, provisoire
  lui aussi. Sur ces données, 3
  climatiseurs sur 111 la donnent ; 111 sont notés avec comme sans elle.
- **Produits sans offre** : ceux qui ont déjà une note sont renotés sur la même échelle, sans rang, comme en version 2
  depuis GOU-5912 ([`v3-design.md`](v3-design.md), § 6). Les autres ne sont pas notés, sauf dans les verticales du réglage
  `impactscore.score-without-offers-verticals`, vide et lu par `api` seul (§ 9). Un retour en version 2 doit aussi vider
  ce réglage. La note v2 d'un produit sans offre que la version 3 ne note plus est perdue (§ 8).
- **Du déploiement au calcul** (CTO, 31/12/2026, GOU-5967) : une fiche sans offre garde sa note de version 2, sans rang,
  comme une fiche avec offres, que sa verticale soit ou non dans ce réglage. Sinon 3 543 fiches notées (prod, 31/12, hors
  portables) passeraient "Non noté" et sortiraient de l'index Google pour quelques heures, alors que le calcul les renote
  de toute façon. Limite acceptée : après un changement de poids en version 3, une fiche sans offre montre son ancienne
  note jusqu'au calcul suivant. Retour arrière : `ImpactScoreConfig.requiredRevisionWithoutOffers()` rend de nouveau la
  révision en vigueur hors réglage, que `front-api` et `ui` doivent alors relire.
- **Clés** : bloc `v3` de `impactscores/<verticale>.yml` et `impactscores/scales/<verticale>.v3.yml`.
- **Version de méthode** : `methodologyVersion: 3`, une verticale à la fois.
- **Retour arrière** : revenir à `methodologyVersion: 2`, puis le calcul suivant.

## Version 3 du calcul : une seule note par modèle (31/12/2026)

- **Décision** : Goulven, 31/12/2026 (GOU-5809). Mise en œuvre : GOU-5878, livrée éteinte.
- **Règle** : les fiches prouvées du même produit (ADR 0027, `SAME_PRODUCT` et `CERTAIN`) ont une seule valeur par critère,
  une seule note et une seule position. Une fiche sans offre donne ses valeurs, une fiche exclue n'en donne pas, une
  fiche incertaine est notée seule.
- **Couleurs** (GOU-5976, livré éteint) : deux fiches que seule la couleur sépare comptent comme un seul modèle pour la
  note. Elles restent deux articles : offres, listes et encart "Modèle proche" inchangés. Une autre différence, une paire
  `SEPARATE` de la table des corrections ou une fiche non prouvée les laisse à part.
- **Historique public** (GOU-5976) : une fiche qui entre dans un modèle ou en sort change de note sans que ses données
  aient changé. La cause est alors `UNKNOWN`, jamais "une donnée du produit a été corrigée".
- **Choix de la valeur** : ordre des sources de la matrice, garantie comprise, puis la valeur la plus fréquente, puis celle
  qui a le plus de sources, puis la moins favorable au produit. Détail : [`v3-design.md`](v3-design.md), § 10.
- **Valeur d'une jumelle** : elle passe avant la valeur basse. Elle sert à la note seulement, aucun attribut ne change.
- **Places** : un modèle compte une fois, dans le classement comme dans les échelles figées.
- **Périmètre** : version 3 et réglage `impactscore.score-by-model-verticals`, vide. Liste prévue : TV, fours,
  lave-vaisselle, lave-linge, réfrigérateurs ; congélateurs et caves à vin après contrôle. Climatiseurs, smartphones et
  portables hors périmètre : le démarrage les refuse.
- **Avant l'allumage** : produire de nouvelles échelles, qui comptent chaque modèle une fois.
- **Version de méthode** : `methodologyRevision` inchangée, les critères et les poids ne bougent pas.
- **Retour arrière** : vider le réglage, puis le calcul suivant. Un retour en version 2 suffit aussi.

## Open data : la note et son détail publiés avec la version 3 (31/12/2026)

- **Décision** : Goulven, 31/12/2026 : la note, la position, la part connue, les échelles et la version sont publiées en
  open data, avec la nouvelle version de la méthode.
- **Remplace, pour les catégories en version 3 seulement** : "valeurs brutes uniquement" du 15/11/2026 (ni score agrégé,
  ni sous-score, ni percentile, ni rang). Cette règle n'est pas dans ce registre : elle est dans
  [`opendata-impact-dictionary.md`](../architecture/opendata-impact-dictionary.md) et
  [`opendata.md`](../architecture/opendata.md). Le jeu d'une catégorie en version 1 ou 2 reste aux valeurs brutes.
- **Mise en œuvre (GOU-5828)**, livrée éteinte : aucune catégorie n'est en version 3, et aucun fichier publié ne change.
  - **Motif** : en version 3, la note d'un produit ne dépend plus des autres produits. Elle se refait depuis le fichier
    et l'échelle de sa catégorie, ce qui n'était pas possible avant.
  - **Colonnes** : avec la note, son rang et la part connue, le jeu `impact-<catégorie>` donne l'effectif classé, le
    statut et sa raison, les critères sans objet, la version et les deux révisions du calcul, sa date, et la note de 0 à
    5 de chaque critère. Les colonnes existantes gardent nom et place ; celles de la note ferment le fichier, avec un
    `datasetVersion` de plus.
  - **Échelles** : poids, bornes, valeurs basses, règles "sans objet" et seuils, dans un fichier par catégorie
    (`impact-<catégorie>-scale.json`), publié avec le jeu et seulement en version 3. Un script public
    (`scripts/opendata/impactscore_recompute.py`) refait chaque note depuis ces deux fichiers.
  - **Ce qui est publié est ce qui est enregistré** : l'export recopie l'évaluation du dernier calcul, il ne calcule
    aucune note. Une évaluation qui n'est pas de la révision de méthode en vigueur, notée ou non, n'est pas publiée, ni
    une note que l'échelle en vigueur ne redonne pas, ni celle d'un produit exclu depuis : la ligne reste vide.
  - **Refus du jeu** : le manifest compte les produits notés laissés sans note, parmi ceux que le calcul suivant
    reprend : les produits avec offres, et ceux sans offre quand le calcul de la catégorie les note aussi, pesés à part. Quand ils sont trop
    nombreux, ou qu'il n'y a aucune note à publier, le jeu n'est pas publié et le fichier précédent reste en ligne :
    c'est le cas entre le passage d'une catégorie à la version 3, ou un changement de poids ou d'échelle, et le calcul
    suivant.
  - **Jamais publié** : la valeur basse comme valeur d'un produit (elle est dans l'échelle, pas dans la colonne d'un
    critère) ; la note d'une autre version de la méthode ; `DATA_QUALITY`.
- **Clés** : `methodologyVersion: 3` de la catégorie. Rien d'autre à activer.
- **Retour arrière** : revenir à `methodologyVersion: 2`. Au passage suivant, le jeu reprend ses colonnes et son
  `datasetVersion` d'avant.

## Portables : seuils définitifs (01/01/2027)

- **Décision** : Goulven, 01/01/2027 (approbation ad23b6af). Mesure : GOU-5598. Mise en œuvre : GOU-5928. La catégorie
  ouvre avec les seuls portables notés.
- **Règle** : un portable est noté à partir de 3 critères réels et de 50 % du poids. Les valeurs ne changent pas : elles
  étaient provisoires depuis GOU-4311. Sous ces seuils, il est exclu (`missing_eprel_low_coverage`) : ni liste, ni
  recherche, ni classement.
- **Ordre** : la règle s'applique pendant que la catégorie est masquée. L'ouverture vient après le calcul de production,
  pour qu'aucun portable non noté ne soit indexable.
- **Effet** (production, 31/12/2026) : sur 13 347 portables visibles avec offre, 12 686 ne sont pas notés et sortent.
  Aucune note ne change.
- **Données ouvertes** : pas de fichier `impact-laptop`, même après l'ouverture
  (`open-data-config.unpublished-verticals`).
- **Version de méthode** : pas de V3, `methodologyRevision` inchangée.
- **Retour arrière** : `lowCoverageExclusion: false` dans `verticals/laptop.yml`, puis le calcul suivant.

## Moniteurs : note (30/12/2026)

- **Décision** : CTO, 29/12/2026, sur les mesures de GOU-5576 : poids, seuils, catégories EPREL et lancement masqué. La
  règle TCO Certified vient de Goulven (GOU-5572). Mise en œuvre : GOU-5623. L'ouverture de `monitor`
  (`enabled: false`) est une décision à part ; les poids sont à revoir après le premier batch. Aucune autre verticale ne
  change de note.
- **Critères et poids** : classe énergie SDR 0,20 ; consommation SDR 0,15 ; consommation par surface d'écran 0,10 ;
  durée de support garantie 0,15 ; garantie 0,15 ; TCO Certified 0,25. L'énergie pèse 0,45 : seule, elle ne note jamais
  un écran.
- **Seuils** : fiche EPREL obligatoire, au moins 0,5 du poids et 3 critères réels, libellé de position à partir de
  100 écrans notés.
- **TCO Certified** : génération 10 donne 2, génération 9 donne 1, "non certifié" 0. Un certificat expiré s'affiche
  ("certifié jusqu'au ...") sans entrer dans la note. Règle d'attribution : "Moniteurs : TCO Certified ..." plus haut.
- **Garantie** : la valeur EPREL passe avant celle des marchands, comme pour les smartphones.
- **Catégories EPREL exclues** : `TELEVISION`, `SIGNAGE`, `OTHER`. `PROFESSIONAL_DISPLAY` reste admise : des écrans de
  jeu y sont déclarés.
- **Affichés, non notés** : pièces détachées, mises à jour, classe HDR, arrêt, veille, diagonale, dalle, fréquence.
- **Matrice V1** : les poids V2 multipliés par 0,90 et `DATA_QUALITY` à 0,10, demandée par
  `VerticalYamlValidationTest` ; la verticale démarre en V2 et ne lit pas cette matrice.
- **Périmètre** : `monitor` ne prend que des produits sans verticale (`unclassifiedProductsOnly`,
  `verticals/README.md`). Aucun produit de `tv` ne change. Un produit de `monitor` confirmé par EPREL y reste, sauf si
  sa catégorie EPREL est `TELEVISION` et que ses lignes marchandes donnent `tv`.
- **Effet sur les fiches prises** : elles étaient sans verticale, donc déjà en `noindex, follow` ; elles passent en
  `noindex, nofollow` et sortent de la recherche du site et des suggestions tant que `monitor` est masquée. Leur adresse
  change (préfixe `/ecrans-pc/`), l'ancienne redirige en 301.
- **Retour arrière** : revert de la PR. Aucun batch ne lit plus ces fiches : chacune perd sa verticale à sa prochaine
  agrégation complète, pas à une simple mise à jour d'offre. Le nettoyage des notes hors verticale retire leur note.
  L'index `products-v-monitor` reste à supprimer à la main.

## Tablettes : note (01/01/2027)

- **Décision** : CTO, 01/01/2027, sur les mesures de GOU-5902 et la fiche de GOU-2618 : poids, seuils, tri des
  appareils et lancement masqué. Mise en œuvre : GOU-5916. L'ouverture de `tablet` (`enabled: false`) est une décision
  à part ; les poids sont à revoir après le premier batch. Aucune autre verticale ne change de note.
- **Critères et poids** : indice de réparabilité européen 0,35 ; classe énergie 0,25 ; endurance de la batterie en
  cycles 0,15 ; garantie 0,15 ; résistance aux chutes 0,10. L'indice européen compte déjà la durée des mises à jour :
  elle s'affiche, sans être notée une deuxième fois.
- **Seuils** : fiche EPREL obligatoire, au moins 0,5 du poids et 3 critères réels, libellé de position à partir de
  100 tablettes notées.
- **Garantie** : mêmes règles que les smartphones. La valeur EPREL, en mois, passe avant celle des marchands ; une
  valeur sous 12 est écartée.
- **Type d'appareil** : le groupe EPREL `smartphonestablets20231669` contient aussi les téléphones, et ses fiches n'ont
  pas de catégorie. Seule une fiche `deviceType = TABLET` confirme `tablet`. Deux tablettes déclarées `SMARTPHONE` par
  leur fabricant (Doogee T40 Pro, Tab G6 Pro) ne sont donc pas notées : accepté.
- **Affichés, non notés** : mises à jour, autonomie par cycle, batterie remplaçable, indice IP, système, diagonale,
  stockage, mémoire vive, réseau mobile, couleur, poids et dimensions.
- **Matrice V1** : les poids V2 multipliés par 0,90 et `DATA_QUALITY` à 0,10, demandée par
  `VerticalYamlValidationTest` ; la verticale démarre en V2 et ne lit pas cette matrice.
- **Périmètre** : `tablet` ne prend que des produits sans verticale (`unclassifiedProductsOnly`,
  `verticals/README.md`). Aucun produit de `smartphones`, `laptop` ou `tv` ne change.
- **Effet sur les fiches prises** : comme `monitor`, elles passent de `noindex, follow` à `noindex, nofollow` et sortent
  de la recherche du site et des suggestions tant que `tablet` est masquée. Leur adresse change (préfixe
  `/tablettes/`), l'ancienne redirige en 301.
- **Retour arrière** : revert de la PR, avec les mêmes suites que pour `monitor`. L'index `products-v-tablet` reste à
  supprimer à la main.
