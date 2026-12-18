# Part marque (BRAND_RELIABILITY) : simulation avant activation, 18/12/2026

Carte [GOU-4410](/GOU/issues/GOU-4410), chantier GOU-3914. Décision de Goulven du 07/12 sur l'étude GOU-3874 : la
note de **fiabilité** du Baromètre SAV Fnac Darty entre dans la note V2 à w = 0,05 (0 en climatiseurs), hors
couverture (règle R1), Proline exclue. Code : GOU-4405 (règle par produit), GOU-4406 (matrice), GOU-4428
(résolveur) ; référentiel : routage de GOU-4407. **Aucune note n'a bougé en prod** : drapeau allumé en local
seulement. L'activation reste soumise au go séparé de Goulven.

## Écarts à l'étude, à lire d'abord

1. **Statuts noté ↔ non noté : 0 dans les 9 verticales**, comme prévu par R1. C ne change pour aucun produit.
2. **Couverture réelle très en dessous des plafonds de l'étude** (§ 2.1 : 58 à 87 %). Part des produits notés qui
   reçoivent une valeur de marque : TV 79 %, lave-vaisselle 65 %, smartphones 43 %, caves à vin 10 %, lave-linge 7 %,
   réfrigérateurs 7 %, fours 5 %, congélateurs **0 %**, climatiseurs 12 % (poids 0). Cause principale : le routage
   des familles du référentiel (`28c8b5cf`) avec la règle de GOU-4428 (" parmi plusieurs familles, une famille sans
   `routing` ne reçoit aucun produit ") :
   - lave-linge : la famille `lave-linge-hublot` n'a pas de routage ; **1 122 lave-linge notés `LOADING_TYPE =
     FRONTAL`** et 498 sans `LOADING_TYPE` n'ont aucune famille ; seuls les `TOP` (138 notés) ont une valeur ;
   - réfrigérateurs : `REFRIGERATOR_TYPE` absent sur 1 916 notés (65 autres valent `TIROIR`, non routé) ;
   - fours : seule `four-encastrable` est routée (`ENCASTRABLE`) ; 1 134 notés sans `OVEN_INSTALLATION_TYPE`,
     204 `INTÉGRÉ` et 158 `POSE LIBRE` sans famille ;
   - congélateurs : deux familles (`armoire`, `coffre`), aucune routée, donc aucun produit.
   - smartphones : 1 607 notés d'une marque sans note dans l'édition 2026 (marques peu vendues chez Fnac Darty,
     comme l'annonçait l'étude).
3. **Top 10 recomposé là où l'étude l'attendait " faible "** : lave-vaisselle, 4 sortants sur 10 ; TV 1 ; caves à
   vin 1. En lave-vaisselle, la fiabilité moyenne des produits avec valeur vaut **8,4/20** (l'étude supposait
   environ 15/20) pour une note moyenne de 11,1 : la marque **abaisse** la note des grandes marques notées (Bosch
   90/200, Electrolux 79, Miele 101), tandis que les marques sans valeur (Samsung, Cecotec, Hisense) gardent la
   leur et passent devant. C'est l'effet direct de " absence ≠ zéro " quand R < S : être sans note de baromètre
   devient un avantage relatif. La moyenne de la verticale baisse (11,03 → 10,93). **Point à trancher avant
   l'activation** (voir " Points de décision ").
4. **Produits à faible C (revue CTO de GOU-4406)**. Le poids effectif de la marque, `w / ((1 − w) C + w)`, monte à
   0,09-0,095 en moyenne dans la tranche C 0,4-0,6 (contre 0,051-0,057 à C 0,8-1), et l'écart de note moyen y est
   2 à 2,5 fois plus grand (TV + 0,55 contre + 0,22 ; fours − 0,58 contre − 0,25). Mais **aucun produit de la
   tranche 0,4-0,6 n'entre ni ne sort du top 10 ou du p90**, et un poids fixe `(1 − w) S + w R` donnerait
   **exactement le même top 10 dans les 9 verticales** ; l'appartenance au p90 ne diffère que pour 11 produits
   (TV 7, lave-vaisselle 2, réfrigérateurs 2). Le seul changement du top 10 TV (Sony K-98XR5, C = 0,70, entre au
   rang 8 ; TCL 65RP630KX7, C = 0,80, sort) a lieu aussi avec un poids fixe. À mon sens, ce n'est pas un
   changement net : le choix d'un poids fixe n'a pas à remonter à Goulven pour ce motif. La revue CTO tranche.

## Points de décision avant l'activation (pour Goulven, via le CTO)

- **Effet " sans note = avantage "** (écart 3) : l'accepter, comme R1 le prévoit, ou n'activer que dans les
  verticales où il ne recompose pas le top 10 (aujourd'hui : toutes sauf lave-vaisselle, TV et caves à vin).
- **Couverture** (écart 2) : compléter le routage du référentiel (au minimum `lave-linge-hublot` sur `LOADING_TYPE
  = FRONTAL`) et la donnée `REFRIGERATOR_TYPE` / `OVEN_INSTALLATION_TYPE` avant d'activer lave-linge,
  réfrigérateurs, fours et congélateurs ; sinon la part marque ne touche que 0 à 7 % des produits notés de ces
  verticales, et toujours les mêmes sous-familles.

## Méthode reproductible

- **Données** : `products-moustik`, **prod (connecteur)** " Elasticsearch lecture ", lu le 18/12/2026 de 05:22 à
  05:30 UTC par le client `es_export.py` du skill `lecture-elasticsearch` ; 14 052 lignes (14 053 au `count` du même
  filtre juste avant : une fiche a changé ou a été sautée par la pagination). Dernier batch dans l'export :
  `impactScoreMeta.scoredAt` max 2026-12-17T14:13:04Z. Filtre : 9 verticales notées, `offersCount > 0`,
  `excluded = false` (la cohorte du batch). Champs : `id`, GTIN, verticale, offres, exclusion, `lastChange`, marque,
  modèle, les 4 attributs de routage (`DISPLAY_TECHNOLOGY`, `LOADING_TYPE`, `REFRIGERATOR_TYPE`,
  `OVEN_INSTALLATION_TYPE`), `impactScoreMeta.*`, `scores.*`. **L'export n'est pas dans Git**
  (`~paperclip/sim-scratch/gou-4410/products-2026-12-18.jsonl`, SHA-256 `1cabe7985c73456c...`).
- **Référentiel** : `brands-company-mapping.json` de `open4good/brands-company-mapping` au commit `28c8b5cf`
  (`main` du 18/12, routage de GOU-4407), SHA-256 `c460404f55964026...` ; édition 2026 publiée le 08/10/2026.
- **Code** : `open4goods` `fa7c1fe5a` (`main` du 18/12) plus les deux fichiers de cette PR.
- **Pourquoi pas `ImpactScoreSimulationTest`** : il rejoue toute la chaîne depuis les attributs et leurs sources, que
  le connecteur ne sert pas (50 chemins au plus, 20 000 documents par heure) ; le dernier export complet d'Ops date
  du 07/12 et ne couvre que TV et climatiseurs. `BrandReliabilitySimulationTest` rejoue donc la fin de la chaîne
  du batch sur les sous-scores relativisés stockés, avec le vrai code :
  `BrandReliabilityAggregationService` puis `EcoScoreAggregationService`, une fois avec le drapeau vide (" avant ",
  la prod) et une fois avec `impactscore.brand-reliability-verticals` = les 9 verticales et `PROLINE` exclue
  (" après "). La note V2 ne dépend que des sous-scores relativisés et des poids (`4 × Σ w·rel / Σ w`) : le passage
  " avant " reproduit la note stockée à 0,05 près pour **99,8 à 100 %** des produits notés (écarts : 6 produits notés
  par un batch antérieur, avec une autre révision de méthode). Le classement " top 10 " est trié par note
  décroissante, puis par GTIN.

```sh
# Export (quota du connecteur : 20 000 documents par heure)
python3 <skill lecture-elasticsearch>/scripts/es_export.py --target prod --index products-moustik \
  --query @query.json --sort gtinInfos.normalizedGtin14 --max-rows 15000 --format jsonl \
  --out products-2026-12-18.jsonl --source id,gtinInfos.normalizedGtin14,vertical,offersCount,excluded,lastChange,\
attributes.referentielAttributes.BRAND,attributes.referentielAttributes.MODEL,\
attributes.indexed.DISPLAY_TECHNOLOGY.value,attributes.indexed.LOADING_TYPE.value,\
attributes.indexed.REFRIGERATOR_TYPE.value,attributes.indexed.OVEN_INSTALLATION_TYPE.value,impactScoreMeta.*,scores.*
# query.json : {"bool":{"filter":[{"terms":{"vertical":["smartphones","refrigerator","tv","oven","washing-machine",
#   "dishwasher","wine-cooler","freezer","air-conditioner"]}},{"range":{"offersCount":{"gt":0}}},
#   {"term":{"excluded":false}}]}}
gh api -H 'Accept: application/vnd.github.raw' \
  'repos/open4good/brands-company-mapping/contents/brands-company-mapping.json?ref=28c8b5cfe56e045c360ea1c332b782d7dcf57a75' \
  > brands-company-mapping-28c8b5cf.json

# Simulation puis rapport, depuis la racine du dépôt
mvn --offline -q -pl api -am install -DskipTests
mvn --offline -q -pl api surefire:test -Dtest=BrandReliabilitySimulationTest -Dsurefire.failIfNoSpecifiedTests=false \
  -Dbrand-reliability.simulation.input=$W/products-2026-12-18.jsonl \
  -Dbrand-reliability.simulation.referential=$W/brands-company-mapping-28c8b5cf.json \
  -Dbrand-reliability.simulation.output=$W/out
python3 -I scripts/impactscore/brand_reliability_report.py --input $W/out/products.csv \
  --markdown $W/report.md --csv docs/impactscore/simulation/part-marque-2026-12-18-ecarts.csv
```

La suite de ce document est la sortie de `brand_reliability_report.py`. Écarts produit par produit :
[`simulation/part-marque-2026-12-18-ecarts.csv`](simulation/part-marque-2026-12-18-ecarts.csv) (tout produit qui
entre ou sort du top 10 ou du p90, plus les 20 plus grands écarts de note de chaque verticale). Motifs sans valeur :
`unknown brand` (marque hors référentiel revu), `excluded brand` (Proline), `no family` (routage), `no note` (marque
sans note de fiabilité pour la famille dans l'édition 2026).

## Synthèse

| Verticale | Notés avant | Notés après | Statuts changés | Notés avec valeur de marque | Moyenne avant → après | Top 10 recomposé (sortants) | Fidélité |
|---|---|---|---|---|---|---|---|
| Climatiseurs | 52 | 52 | 0 | 6 (11,5 %) | 14,79 → 14,79 | 0 | 100,0 % |
| Lave-vaisselle | 1151 | 1151 | 0 | 752 (65,3 %) | 11,03 → 10,93 | 4 | 99,8 % |
| Congélateurs | 456 | 456 | 0 | 0 (0,0 %) | 10,81 → 10,81 | 0 | 100,0 % |
| Fours | 1874 | 1874 | 0 | 93 (5,0 %) | 13,71 → 13,69 | 0 | 99,9 % |
| Réfrigérateurs | 2528 | 2528 | 0 | 167 (6,6 %) | 8,99 → 9,00 | 0 | 100,0 % |
| Smartphones | 3013 | 3013 | 0 | 1285 (42,6 %) | 11,88 → 11,94 | 0 | 100,0 % |
| TV | 2138 | 2138 | 0 | 1694 (79,2 %) | 9,00 → 9,18 | 1 | 100,0 % |
| Lave-linge | 1897 | 1897 | 0 | 138 (7,3 %) | 12,88 → 12,87 | 0 | 99,9 % |
| Caves à vin | 493 | 493 | 0 | 49 (9,9 %) | 6,74 → 6,75 | 1 | 100,0 % |

## Par tranche de couverture C

Par tranche : notés (dont avec valeur de marque) ; poids effectif moyen de la marque `w / ((1 − w) C + w)` ; écart de note moyen dû à la marque (produits avec valeur) ; entrées ou sorties du top 10 et du p90.

| Verticale | C 0,4-0,6 | C 0,6-0,8 | C 0,8-1 |
|---|---|---|---|
| Climatiseurs | 25 (0) ; w eff. - ; Δ - ; top 10 0, p90 0 | 3 (0) ; w eff. - ; Δ - ; top 10 0, p90 0 | 24 (6) ; w eff. 0,000 ; Δ 0,00 ; top 10 0, p90 0 |
| Lave-vaisselle | - | 30 (19) ; w eff. 0,067 ; Δ -0,05 ; top 10 0, p90 0 | 1121 (733) ; w eff. 0,055 ; Δ -0,15 ; top 10 8, p90 18 |
| Congélateurs | - | 4 (0) ; w eff. - ; Δ - ; top 10 0, p90 0 | 452 (0) ; w eff. - ; Δ - ; top 10 0, p90 0 |
| Fours | 197 (11) ; w eff. 0,090 ; Δ -0,58 ; top 10 0, p90 0 | 900 (75) ; w eff. 0,068 ; Δ -0,27 ; top 10 0, p90 2 | 777 (7) ; w eff. 0,052 ; Δ -0,25 ; top 10 0, p90 0 |
| Réfrigérateurs | - | 33 (0) ; w eff. - ; Δ - ; top 10 0, p90 0 | 2495 (167) ; w eff. 0,051 ; Δ 0,16 ; top 10 0, p90 3 |
| Smartphones | 3 (3) ; w eff. 0,095 ; Δ 0,15 ; top 10 0, p90 0 | - | 3010 (1282) ; w eff. 0,052 ; Δ 0,15 ; top 10 0, p90 0 |
| TV | 23 (16) ; w eff. 0,089 ; Δ 0,55 ; top 10 0, p90 0 | 554 (323) ; w eff. 0,063 ; Δ 0,26 ; top 10 2, p90 15 | 1561 (1355) ; w eff. 0,057 ; Δ 0,22 ; top 10 0, p90 14 |
| Lave-linge | 10 (0) ; w eff. - ; Δ - ; top 10 0, p90 0 | 215 (3) ; w eff. 0,070 ; Δ 0,14 ; top 10 0, p90 0 | 1672 (135) ; w eff. 0,053 ; Δ -0,11 ; top 10 0, p90 0 |
| Caves à vin | - | 1 (0) ; w eff. - ; Δ - ; top 10 0, p90 0 | 492 (49) ; w eff. 0,051 ; Δ 0,09 ; top 10 2, p90 4 |

## Règle V2 contre poids fixe

Produits dont l'appartenance au top 10 ou au p90 diffère entre la règle V2 (poids effectif `w / ((1 − w) C + w)`) et un poids fixe `(1 − w) S + w R`.

| Verticale | Top 10 | p90 |
|---|---|---|
| Climatiseurs | 0 | 0 |
| Lave-vaisselle | 0 | 2 |
| Congélateurs | 0 | 0 |
| Fours | 0 | 0 |
| Réfrigérateurs | 0 | 2 |
| Smartphones | 0 | 0 |
| TV | 0 | 7 |
| Lave-linge | 0 | 0 |
| Caves à vin | 0 | 0 |

## Par verticale

### Climatiseurs (`air-conditioner`, w = 0,00)

- Cohorte de l'export (offre, non exclu) : 52 ; notés drapeau éteint : 52, allumé : 52 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 52/52 (100,0 %).
- Notés avec une valeur de marque : **6** (11,5 %), par famille : climatiseur 6.
- Notés sans valeur, par motif : no note 20, unknown brand 26.
- Proline : 0 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 14,79 | 11,16 | 15,22 | 18,50 |
| Après (drapeau allumé) | 14,79 | 11,16 | 15,22 | 18,50 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | HAIER AS35PBPHRA-PRE / 1U35MEPFRA-PRE | 18,50 | HAIER AS35PBPHRA-PRE / 1U35MEPFRA-PRE | 18,50 | 0,52 | - |
| 2 | TOSHIBA CARRIER CORPORATION RAS-10J2AVSG-E1+RAS-B10G3KVSG-E | 18,50 | TOSHIBA CARRIER CORPORATION RAS-10J2AVSG-E1+RAS-B10G3KVSG-E | 18,50 | 0,52 | - |
| 3 | HAIER AS25S2SF1FA-BH / 1U25S2SM1FA | 18,50 | HAIER AS25S2SF1FA-BH / 1U25S2SM1FA | 18,50 | 0,52 | - |
| 4 | MIDEA MSFAAU-09HRFN8-ME SET | 18,50 | MIDEA MSFAAU-09HRFN8-ME SET | 18,50 | 0,52 | - |
| 5 | MITSUBISHI ELECTRIC MSZ-EF25VGKB / MUZ-EF25VGH | 18,50 | MITSUBISHI ELECTRIC MSZ-EF25VGKB / MUZ-EF25VGH | 18,50 | 0,52 | - |
| 6 | MITSUBISHI ELECTRIC MSZ-EF35VGKB / MUZ-EF35VGH | 18,50 | MITSUBISHI ELECTRIC MSZ-EF35VGKB / MUZ-EF35VGH | 18,50 | 0,52 | - |
| 7 | TOSHIBA CARRIER CORPORATION RAS-10J2AVSG-E1+RAS-B10N4KVRG-E | 18,50 | TOSHIBA CARRIER CORPORATION RAS-10J2AVSG-E1+RAS-B10N4KVRG-E | 18,50 | 0,52 | - |
| 8 | TOSHIBA CARRIER CORPORATION RAS-13J2AVSG-E1+RAS-B13N4KVRG-E | 18,50 | TOSHIBA CARRIER CORPORATION RAS-13J2AVSG-E1+RAS-B13N4KVRG-E | 18,50 | 0,52 | - |
| 9 | TOSHIBA CARRIER CORPORATION RAS-10J2AVSG-E1+RAS-B10N4KVRG-E | 18,50 | TOSHIBA CARRIER CORPORATION RAS-10J2AVSG-E1+RAS-B10N4KVRG-E | 18,50 | 0,52 | - |
| 10 | MITSUBISHI ELECTRIC MXZ-2F42VF-E1 / MSZ-LN18VG + MSZ-LN25VG | 18,50 | MITSUBISHI ELECTRIC MXZ-2F42VF-E1 / MSZ-LN18VG + MSZ-LN25VG | 18,50 | 0,52 | - |

- Top 10 : 0 entrant(s), 0 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 0.
- Fiabilité des produits avec valeur, sur 20 : moyenne 13,78 ; note moyenne avant de ces produits : 13,55.

### Lave-vaisselle (`dishwasher`, w = 0,05)

- Cohorte de l'export (offre, non exclu) : 1179 ; notés drapeau éteint : 1151, allumé : 1151 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 1151/1153 (99,8 %).
- Notés avec une valeur de marque : **752** (65,3 %), par famille : lave-vaisselle 752.
- Notés sans valeur, par motif : excluded brand 7, no note 330, unknown brand 62.
- Proline : 7 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 11,03 | 6,61 | 11,10 | 15,63 |
| Après (drapeau allumé) | 10,93 | 6,67 | 10,93 | 15,51 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | HOTPOINT ARISTON HA3ITA14B1N6W | 17,46 | HOTPOINT ARISTON HA3ITA14B1N6W | 17,46 | 0,85 | - |
| 2 | HOTPOINT ARISTON H3FTD861W | 17,33 | HOTPOINT ARISTON H3FTD861W | 17,33 | 0,85 | - |
| 3 | ELECTROLUX E82LX520T 911474020 | 16,96 | ESSENTIELB 8012090 ELVF40A | 16,89 | 0,99 | - |
| 4 | ESSENTIELB 8012090 ELVF40A | 16,89 | SAMSUNG DW60CG880B00ET | 16,63 | 0,85 | - |
| 5 | BOSCH SMS6TBW00F | 16,86 | CECOTEC EU01_107136 | 16,60 | 0,82 | - |
| 6 | Miele G 7760 SCVI AUTODOS | 16,85 | CECOTEC EU01_107138 | 16,60 | 0,82 | - |
| 7 | Miele G 7765 SCVI XXL AUTODOS | 16,85 | Miele G 7760 SCVI AUTODOS | 16,51 | 0,97 | Miele (101) |
| 8 | Miele G 7600 SCU AUTODOS | 16,80 | Miele G 7765 SCVI XXL AUTODOS | 16,51 | 0,97 | Miele (101) |
| 9 | Miele G 5811 SC ACTIVE PLUS | 16,79 | HISENSE HV662A65 | 16,50 | 0,95 | - |
| 10 | ELECTROLUX GI8210X2TN 911473055 | 16,75 | ELECTROLUX E82LX520T 911474020 | 16,49 | 0,97 | ELECTROLUX (79) |

- Top 10 : 4 entrant(s), 4 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 2.
- Fiabilité des produits avec valeur, sur 20 : moyenne 8,39 ; note moyenne avant de ces produits : 11,14.

### Congélateurs (`freezer`, w = 0,05)

- Cohorte de l'export (offre, non exclu) : 456 ; notés drapeau éteint : 456, allumé : 456 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 456/456 (100,0 %).
- Notés avec une valeur de marque : **0** (0,0 %), par famille : aucune.
- Notés sans valeur, par motif : excluded brand 7, no family 383, unknown brand 66.
- Proline : 7 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 10,81 | 8,37 | 11,02 | 13,31 |
| Après (drapeau allumé) | 10,81 | 8,37 | 11,02 | 13,31 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | COMFEE RCC201WH6(E | 16,98 | COMFEE RCC201WH6(E | 16,98 | 0,91 | - |
| 2 | LIEBHERR FNA 6635_997208551 | 16,04 | LIEBHERR FNA 6635_997208551 | 16,04 | 1,00 | - |
| 3 | MEDION MD 370018 | 15,26 | MEDION MD 370018 | 15,26 | 1,00 | - |
| 4 | ESSENTIEL B ECT85-55MIB6 - 8011606 | 15,23 | ESSENTIEL B ECT85-55MIB6 - 8011606 | 15,23 | 1,00 | - |
| 5 | DOMO DO91130F | 15,15 | DOMO DO91130F | 15,15 | 0,91 | - |
| 6 | FAURE FAUCFS88AW11 | 15,13 | FAURE FAUCFS88AW11 | 15,13 | 0,91 | - |
| 7 | SEVERIN ELEKTROGRATE GMBH GS 8865 | 15,11 | SEVERIN ELEKTROGRATE GMBH GS 8865 | 15,11 | 0,91 | - |
| 8 | LIEBHERR FNXA 522I_994796251 | 15,10 | LIEBHERR FNXA 522I_994796251 | 15,10 | 1,00 | - |
| 9 | BOMANN GS 7253 | 14,96 | BOMANN GS 7253 | 14,96 | 0,91 | - |
| 10 | BOMANN GS 7253 | 14,96 | BOMANN GS 7253 | 14,96 | 0,91 | - |

- Top 10 : 0 entrant(s), 0 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 0.
- Fiabilité des produits avec valeur, sur 20 : moyenne - ; note moyenne avant de ces produits : -.

### Fours (`oven`, w = 0,05)

- Cohorte de l'export (offre, non exclu) : 2033 ; notés drapeau éteint : 1874, allumé : 1874 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 1871/1872 (99,9 %).
- Notés avec une valeur de marque : **93** (5,0 %), par famille : four-encastrable 93.
- Notés sans valeur, par motif : excluded brand 17, no family 1496, no note 78, unknown brand 190.
- Proline : 17 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 13,71 | 10,60 | 13,66 | 16,75 |
| Après (drapeau allumé) | 13,69 | 10,60 | 13,63 | 16,75 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | NIKKEI SN554WE | 20,00 | NIKKEI SN554WE | 20,00 | 0,65 | - |
| 2 | ESSENTIEL B 8011174_ECI502N | 19,28 | ESSENTIEL B 8011174_ECI502N | 19,28 | 0,88 | - |
| 3 | HOTPOINT ARISTON HAO3 K78PSU1Z B | 19,08 | HOTPOINT ARISTON HAO3 K78PSU1Z B | 19,08 | 0,53 | - |
| 4 | ELECTROLUX OU5PB41WSB 949498354 | 18,96 | ELECTROLUX OU5PB41WSB 949498354 | 18,96 | 0,53 | - |
| 5 | ELECTROLUX OU5PB40NSK 949498344 | 18,94 | ELECTROLUX OU5PB40NSK 949498344 | 18,94 | 0,53 | - |
| 6 | ELECTROLUX TU5PB41FSK 949498346 | 18,93 | ELECTROLUX TU5PB41FSK 949498346 | 18,93 | 0,53 | - |
| 7 | KAISER EH 4747 | 18,92 | KAISER EH 4747 | 18,92 | 0,65 | - |
| 8 | CONTINENTAL EDISON CECV50FCW | 18,92 | CONTINENTAL EDISON CECV50FCW | 18,92 | 0,65 | - |
| 9 | ELECTROLUX GU5PB43FSM 949498348 | 18,89 | ELECTROLUX GU5PB43FSM 949498348 | 18,89 | 0,53 | - |
| 10 | CANDY CA6 N5B3LYTB | 18,83 | CANDY CA6 N5B3LYTB | 18,83 | 0,53 | - |

- Top 10 : 0 entrant(s), 0 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 0.
- Fiabilité des produits avec valeur, sur 20 : moyenne 9,51 ; note moyenne avant de ces produits : 13,86.

### Réfrigérateurs (`refrigerator`, w = 0,05)

- Cohorte de l'export (offre, non exclu) : 2558 ; notés drapeau éteint : 2528, allumé : 2528 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 2526/2526 (100,0 %).
- Notés avec une valeur de marque : **167** (6,6 %), par famille : refrigerateur-americain 7, refrigerateur-congelateur-en-bas 151, refrigerateur-congelateur-en-haut 1, refrigerateur-multi-portes 8.
- Notés sans valeur, par motif : excluded brand 23, no family 1981, no note 102, unknown brand 255.
- Proline : 23 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 8,99 | 6,94 | 8,11 | 12,22 |
| Après (drapeau allumé) | 9,00 | 6,94 | 8,16 | 12,22 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | SIEMENS KG49NVIAG | 17,04 | SIEMENS KG49NVIAG | 17,04 | 0,91 | - |
| 2 | BOSCH KGN392I1F | 17,04 | BOSCH KGN392I1F | 17,04 | 0,91 | - |
| 3 | BOSCH KGN49OCAF | 17,04 | BOSCH KGN49OCAF | 17,04 | 0,91 | - |
| 4 | LG GBBS322APY | 17,04 | LG GBBS322APY | 17,04 | 0,91 | - |
| 5 | BOSCH KGN362LAF | 16,99 | BOSCH KGN362LAF | 16,99 | 0,91 | - |
| 6 | BOSCH KGN362I1F | 16,99 | BOSCH KGN362I1F | 16,99 | 0,91 | - |
| 7 | BOSCH KGN492IAF | 16,85 | BOSCH KGN492IAF | 16,85 | 1,00 | - |
| 8 | LIEBHERR RBA30 425I_091624051 | 16,80 | LIEBHERR RBA30 425I_091624051 | 16,80 | 1,00 | - |
| 9 | WHIRLPOOL WHK 22374 X8EA | 16,79 | WHIRLPOOL WHK 22374 X8EA | 16,79 | 1,00 | - |
| 10 | LIEBHERR ICBA 5123_997211251 | 16,71 | LIEBHERR ICBA 5123_997211251 | 16,71 | 1,00 | - |

- Top 10 : 0 entrant(s), 0 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 2.
- Fiabilité des produits avec valeur, sur 20 : moyenne 12,35 ; note moyenne avant de ces produits : 9,23.

### Smartphones (`smartphones`, w = 0,05)

- Cohorte de l'export (offre, non exclu) : 3014 ; notés drapeau éteint : 3013, allumé : 3013 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 3011/3012 (100,0 %).
- Notés avec une valeur de marque : **1285** (42,6 %), par famille : smartphone 1285.
- Notés sans valeur, par motif : no note 1607, unknown brand 121.
- Proline : 0 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 11,88 | 9,92 | 11,91 | 13,86 |
| Après (drapeau allumé) | 11,94 | 10,23 | 11,93 | 13,86 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | ONEPLUS ONEPLUS NORD 6 | 18,86 | ONEPLUS ONEPLUS NORD 6 | 18,86 | 0,92 | - |
| 2 | ONEPLUS ONEPLUS NORD 6 | 18,86 | ONEPLUS ONEPLUS NORD 6 | 18,86 | 0,92 | - |
| 3 | ONEPLUS ONEPLUS NORD 6 | 18,86 | ONEPLUS ONEPLUS NORD 6 | 18,86 | 0,92 | - |
| 4 | CROSSCALL STELLAR-M6 | 17,65 | CROSSCALL STELLAR-M6 | 17,65 | 0,92 | - |
| 5 | CROSSCALL STELLAR-M6 | 17,65 | CROSSCALL STELLAR-M6 | 17,65 | 0,92 | - |
| 6 | CROSSCALL CORE-X5 | 17,60 | CROSSCALL CORE-X5 | 17,60 | 0,92 | - |
| 7 | CROSSCALL CORE-X5 | 17,60 | CROSSCALL CORE-X5 | 17,60 | 0,92 | - |
| 8 | CROSSCALL STELLAR-M6E | 17,56 | CROSSCALL STELLAR-M6E | 17,56 | 1,00 | - |
| 9 | CROSSCALL CORE-X5 | 17,44 | CROSSCALL CORE-X5 | 17,44 | 1,00 | - |
| 10 | CROSSCALL CORE-X5 | 17,44 | CROSSCALL CORE-X5 | 17,44 | 1,00 | - |

- Top 10 : 0 entrant(s), 0 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 0.
- Fiabilité des produits avec valeur, sur 20 : moyenne 14,71 ; note moyenne avant de ces produits : 11,93.

### TV (`tv`, w = 0,05)

- Cohorte de l'export (offre, non exclu) : 2243 ; notés drapeau éteint : 2138, allumé : 2138 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 2136/2136 (100,0 %).
- Notés avec une valeur de marque : **1694** (79,2 %), par famille : tv-led 1426, tv-oled 268.
- Notés sans valeur, par motif : excluded brand 10, no family 23, no note 188, unknown brand 223.
- Proline : 10 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 9,00 | 7,34 | 8,96 | 10,77 |
| Après (drapeau allumé) | 9,18 | 7,57 | 9,15 | 10,85 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | THOMSON Thomson TV 40FD2S13W | 14,16 | THOMSON Thomson TV 40FD2S13W | 14,09 | 0,86 | THOMSON (130) |
| 2 | HAIER H65M92FUX | 14,06 | HAIER H65M92FUX | 14,06 | 0,83 | - |
| 3 | THOMSON Thomson TV 32HD2S13W | 14,03 | THOMSON Thomson TV 32HD2S13W | 13,97 | 0,86 | THOMSON (130) |
| 4 | CONTINENTAL EDISON CELED32HD26B7 | 13,89 | CONTINENTAL EDISON CELED32HD26B7 | 13,89 | 0,92 | - |
| 5 | EDENWOOD 10017053_ED32V01HD-MM | 13,58 | EDENWOOD 10017053_ED32V01HD-MM | 13,58 | 0,92 | - |
| 6 | PHILIPS 43HFL3014/12 | 13,53 | PHILIPS 43HFL3014/12 | 13,42 | 0,72 | PHILIPS (119) |
| 7 | CONTINENTAL EDISON CELED32SGHD24B6 | 13,25 | CONTINENTAL EDISON CELED32SGHD24B6 | 13,25 | 0,92 | - |
| 8 | HIGH ONE 10017052_HI3232HD-MM | 12,98 | SONY K-98XR5 | 13,00 | 0,70 | SONY (156) |
| 9 | EKLYPS EK24HX101A | 12,97 | HIGH ONE 10017052_HI3232HD-MM | 12,98 | 0,89 | - |
| 10 | TCL 65RP630KX7 | 12,81 | EKLYPS EK24HX101A | 12,97 | 0,86 | - |

- Top 10 : 1 entrant(s), 1 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 7.
- Fiabilité des produits avec valeur, sur 20 : moyenne 12,72 ; note moyenne avant de ces produits : 8,82.

### Lave-linge (`washing-machine`, w = 0,05)

- Cohorte de l'export (offre, non exclu) : 2024 ; notés drapeau éteint : 1897, allumé : 1897 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 1892/1894 (99,9 %).
- Notés avec une valeur de marque : **138** (7,3 %), par famille : lave-linge-top 138.
- Notés sans valeur, par motif : excluded brand 6, no family 1620, no note 32, unknown brand 101.
- Proline : 6 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 12,88 | 9,69 | 13,31 | 15,41 |
| Après (drapeau allumé) | 12,87 | 9,70 | 13,30 | 15,41 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | ASPES AL8202AIDV | 17,34 | ASPES AL8202AIDV | 17,34 | 0,86 | - |
| 2 | ASPES AL8203AIDV | 17,28 | ASPES AL8203AIDV | 17,28 | 0,83 | - |
| 3 | EVVO TERRA K7 | 17,24 | EVVO TERRA K7 | 17,24 | 0,83 | - |
| 4 | ASKO W7096XG | 17,19 | ASKO W7096XG | 17,19 | 0,86 | - |
| 5 | EVVO TERRA K8 | 17,18 | EVVO TERRA K8 | 17,18 | 0,83 | - |
| 6 | ASKO W7124XXLW | 17,12 | ASKO W7124XXLW | 17,12 | 0,86 | - |
| 7 | SVAN SL6203AIDV | 17,07 | SVAN SL6203AIDV | 17,07 | 0,83 | - |
| 8 | CECOTEC EU01_103801 | 17,07 | CECOTEC EU01_103801 | 17,07 | 0,83 | - |
| 9 | HISENSE WF3S8043BW3 | 17,05 | HISENSE WF3S8043BW3 | 17,05 | 1,00 | - |
| 10 | HISENSE WF3S8043BB3 | 17,05 | HISENSE WF3S8043BB3 | 17,05 | 1,00 | - |

- Top 10 : 0 entrant(s), 0 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 0.
- Fiabilité des produits avec valeur, sur 20 : moyenne 9,89 ; note moyenne avant de ces produits : 11,99.

### Caves à vin (`wine-cooler`, w = 0,05)

- Cohorte de l'export (offre, non exclu) : 493 ; notés drapeau éteint : 493, allumé : 493 ; changements de statut : **0** ; C modifié : 0.
- Fidélité (drapeau éteint contre la note stockée, à 0,05) : 493/493 (100,0 %).
- Notés avec une valeur de marque : **49** (9,9 %), par famille : cave-de-service 49.
- Notés sans valeur, par motif : no note 88, unknown brand 356.
- Proline : 0 produit(s) de la cohorte, 0 avec une valeur.

| | Moyenne | p10 | p50 | p90 |
|---|---|---|---|---|
| Avant (drapeau éteint) | 6,74 | 4,04 | 6,46 | 9,52 |
| Après (drapeau allumé) | 6,75 | 4,04 | 6,48 | 9,55 |

| Rang | Avant | Note | Après | Note | C | Marque (fiabilité) |
|---|---|---|---|---|---|---|
| 1 | CLIMADIFF RESERVE200A | 16,27 | CLIMADIFF RESERVE200A | 16,27 | 1,00 | - |
| 2 | HAIER HWS247FAH1 | 16,17 | HAIER HWS247FAH1 | 16,01 | 1,00 | HAIER (131) |
| 3 | GOGUETTE GESL1TSD | 12,69 | GOGUETTE GESL1TSD | 12,69 | 1,00 | - |
| 4 | LIEBHERR UWPRI 3672_994897051 | 12,64 | LIEBHERR UWPRI 3672_994897051 | 12,34 | 1,00 | LIEBHERR (66) |
| 5 | GOGUETTE GMSS1TGD | 11,91 | GOGUETTE GMSS1TGD | 11,91 | 1,00 | - |
| 6 | CLIMADIFF CUVEE12 | 11,90 | CLIMADIFF CUVEE12 | 11,90 | 0,91 | - |
| 7 | CLIMADIFF CUVEE18 | 11,86 | CLIMADIFF CUVEE18 | 11,86 | 0,91 | - |
| 8 | CLIMADIFF CUVEE28 | 11,83 | CLIMADIFF CUVEE28 | 11,83 | 0,91 | - |
| 9 | LIEBHERR WKP 142_090746051 | 11,77 | GOGUETTE GMSS1TGD | 11,69 | 1,00 | - |
| 10 | GOGUETTE GMSS1TGD | 11,69 | CLIMADIFF GARDE200D | 11,54 | 1,00 | - |

- Top 10 : 1 entrant(s), 1 sortant(s).

- Poids fixe (`(1 − w) S + w R`, quel que soit C) au lieu de la règle V2 : top 10 différent pour 0 produit(s), appartenance au p90 différente pour 0.
- Fiabilité des produits avec valeur, sur 20 : moyenne 9,83 ; note moyenne avant de ces produits : 8,07.

