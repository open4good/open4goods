# Dictionnaire des colonnes : datasets impact (GOU-2250)

Un CSV zippé par verticale activée, sauf celles d'`open-data-config.unpublished-verticals` (`laptop`), `impact-{vertical}.zip`, produit par le passage hebdomadaire de `api` et décrit dans `manifest.json` (lignes, sha256, taux de remplissage par colonne). Licence ODbL-1.0. Les critères publiés sont ceux de l'ImpactScore de la verticale (`impactscores/{verticale}.yml`), pas ceux du YAML de verticale. Ce sont d'abord les critères de `availableImpactScoreCriterias` ; quand la méthode V2 est active (`methodologyVersion: 2`), s'y ajoutent, à la fin et par ordre alphabétique, les critères de `v2.criteriasPonderation` que cette liste ne couvre pas, un critère dérivé (`scoreSources`) étant publié par ses sources, sans les scores de marque `BRAND_*` ni les scores composites (GOU-3109). Deux jeux ont en plus, en fin de fichier, une colonne d'information qui **n'entre pas dans le score** : la consommation de l'étiquette énergie, `energy_consumption_annual_*` pour refrigerator et `energy_consumption_100_cycles_*` pour washing-machine, sans conversion ni calcul (GOU-5583). Leur définition le dit. Une colonne publiée n'est jamais retirée ni renommée : une colonne V1 sortie de la matrice V2 reste publiée (`energy_consumption_100_cycles_*` pour dishwasher, `warranty_*` pour oven). Seule exception : `durability_index_*` de dishwasher, toujours vide (indice de durabilité légal pour tv et washing-machine seulement), retiré avec `DURABILITY_INDEX` de la matrice d'attributs (GOU-4668). `MINAVAILABILITYSPAREPARTSYEARS` (dishwasher) et `OVEN_ENERGY_EFFICIENCY_INDEX` (oven) n'entrent pas dans leur ImpactScore : ils restent exclus. Les colonnes des critères sont **brutes**. Tant que la catégorie n'est pas en version 3 de la méthode, son fichier ne contient ni score agrégé (/20), ni sous-score normalisé, ni percentile, ni rang (décision du 15/11, publiés après le lot 1 de l'audit Impact Score). En version 3, les [colonnes de l'ImpactScore](#colonnes-de-limpactscore-catégorie-en-version-3-de-la-méthode) ferment le fichier (décision du 31/12, [`decisions.md`](../impactscore/decisions.md)). `DATA_QUALITY` n'est jamais publié. Une cellule vide signifie " valeur absente " : jamais de valeur par défaut ni d'imputation.

Ce dictionnaire est dérivé des YAML `verticals/` et `attributes/` (ordre des colonnes = ordre du CSV) et un test (`ImpactDictionaryRealVerticalsTest`) le compare aux en-têtes réels de chaque verticale ; le manifest reprend l'unité et le libellé de chaque colonne (`unit`, `description`).

## Colonnes communes

Chaque fichier contient tous les produits connus de la catégorie, y compris ceux sans offre en cours (`offers_count` = 0) : il compte donc plus de lignes que la liste de produits du site (climatiseurs : 1 470 lignes contre 314 produits listés, 01/12/2026). Le manifest porte la définition de `offers_count`, `last_updated` et de chaque `{critere}_source` (`description`, GOU-3369).

| Colonne | Définition |
|---|---|
| `gtin` | Code-barres du produit |
| `brand` | Marque |
| `model` | Modèle |
| `name` | Nom d'offre le plus court, hors noms corrompus (`¿`, `�`) ; vide si tous le sont |
| `vertical` | Identifiant de la verticale Nudger |
| `nudger_url` | URL canonique de la fiche produit (vide si le produit n'a pas de slug) |
| `eprel_registration_number` | Numéro d'enregistrement EPREL, si présent |
| `offers_count` | Nombre d'offres marchandes à la génération (instantané du samedi) ; 0 pour un produit connu sans offre en cours ; peut baisser avant la publication suivante |
| `last_updated` | Date de dernière modification du produit, ISO 8601 UTC (égale au `lastChange` de la fiche) ; pas de date par source |

Pour chaque critère, et pour chaque colonne d'information : une colonne de valeur `{critere}` (suffixée de l'unité quand elle existe, ex. `warranty_year`) et une colonne `{critere}_source` (sources qui confirment la valeur publiée, par ordre alphabétique, séparées par ` | ` ; vide quand aucune source ne porte cette valeur ; la fiche produit liste aussi les sources contraires). Comparaison : texte normalisé ; pour `WARRANTY` (années) et `WEIGHT` (kg), la valeur brute de la source est d'abord convertie dans l'unité publiée ("24 mois" = 2, "52000 g" = 52, "5,20 kg" = 5.2), comparée à 2 décimales. Les parsers d'agrégation sont dans le module `api`, inaccessible d'ici : cette conversion en reprend les unités courantes (GOU-2313). Date de la source : non disponible dans l'index, voir `last_updated`.

### Lire `{critere}` et `{critere}_source`

- `{critere}` porte **la valeur retenue** pour le produit : une seule valeur, même quand plusieurs sources en donnent.
- `{critere}_source` nomme **les sources qui confirment cette valeur**, pas toutes celles qui ont décrit le produit. Une source qui donne une autre valeur n'y figure pas, et aucune valeur propre à une source n'est écrite.
- **Un désaccord entre sources ne se lit donc pas dans ce fichier.** Une source absente de `{critere}_source` peut n'avoir rien déclaré pour ce critère, ou avoir déclaré autre chose : le fichier ne distingue pas les deux cas. La fiche du produit (`nudger_url`) liste aussi les sources contraires.

Exemple, fichier `impact-freezer` du 20/12/2026 : sur 820 lignes avec une garantie, 579 citent EPREL comme source de la classe énergie, et 37 d'entre elles ne le citent pas pour la garantie. Rien dans le fichier ne dit si EPREL n'indique pas de garantie pour ces produits ou en indique une autre.

La valeur d'une colonne d'information peut venir d'Icecat ou d'un marchand, sans étiquette EPREL : la colonne `_source` le dit.

## air-conditioner (`impact-air-conditioner.zip`)

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL, Icecat, marchands) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `power_consumption_typical_w` | W | Consommation électrique (typique/max) | Attribut `POWER_CONSUMPTION_TYPICAL` (EPREL, Icecat, marchands) |
| `power_consumption_typical_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (typique/max), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_TYPICAL` |
| `power_consumption_off_w` | W | Consommation électrique (arrêt/veille) | Attribut `POWER_CONSUMPTION_OFF` (EPREL, Icecat, marchands) |
| `power_consumption_off_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (arrêt/veille), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_OFF` |
| `refrigerant_gwp` | - | PRG du réfrigérant | Attribut `REFRIGERANT_GWP` (EPREL, Icecat, marchands) |
| `refrigerant_gwp_source` | - | Sources qui confirment la valeur publiée de PRG du réfrigérant, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `REFRIGERANT_GWP` |
| `repairability_index` | - | Indice de réparabilité | Attribut `REPAIRABILITY_INDEX` (EPREL, Icecat, marchands) |
| `repairability_index_source` | - | Sources qui confirment la valeur publiée de Indice de réparabilité, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `REPAIRABILITY_INDEX` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (EPREL, Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |

## dishwasher (`impact-dishwasher.zip`)

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `water_consumption_l_cycle` | L/cycle | Consommation d'eau par cycle | Attribut `WATER_CONSUMPTION` (EPREL, Icecat, marchands) |
| `water_consumption_source` | - | Sources qui confirment la valeur publiée de Consommation d'eau par cycle, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WATER_CONSUMPTION` |
| `energy_consumption_100_cycles_kwh_100_cycles` | kWh/100 cycles | Consommation d'énergie pour 100 cycles | Attribut `ENERGY_CONSUMPTION_100_CYCLES` (EPREL, Icecat, marchands) |
| `energy_consumption_100_cycles_source` | - | Sources qui confirment la valeur publiée de Consommation d'énergie pour 100 cycles, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `ENERGY_CONSUMPTION_100_CYCLES` |
| `power_consumption_standby_w` | W | Consommation en veille | Attribut `POWER_CONSUMPTION_STANDBY` (EPREL, Icecat, marchands) |
| `power_consumption_standby_source` | - | Sources qui confirment la valeur publiée de Consommation en veille, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_STANDBY` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `noise_level_db` | dB | Niveau sonore | Attribut `NOISE_LEVEL` (EPREL, Icecat, marchands) |
| `noise_level_source` | - | Sources qui confirment la valeur publiée de Niveau sonore, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `NOISE_LEVEL` |
| `repairability_index` | - | Indice de réparabilité | Attribut `REPAIRABILITY_INDEX` (EPREL, Icecat, marchands) |
| `repairability_index_source` | - | Sources qui confirment la valeur publiée de Indice de réparabilité, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `REPAIRABILITY_INDEX` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (EPREL, Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |
| `power_consumption_off_w` | W | Consommation électrique (arrêt/veille) | Attribut `POWER_CONSUMPTION_OFF` (EPREL, Icecat, marchands) |
| `power_consumption_off_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (arrêt/veille), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_OFF` |
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL, Icecat, marchands) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `energy_efficiency_index` | - | Indice d'efficacité énergétique (EEI de l'étiquette UE, en %) | Attribut `ENERGY_EFFICIENCY_INDEX` (EPREL, Icecat, marchands) |
| `energy_efficiency_index_source` | - | Sources qui confirment la valeur publiée de Indice d'efficacité énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `ENERGY_EFFICIENCY_INDEX` |

## freezer (`impact-freezer.zip`)

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL, Icecat, marchands) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `energy_consumption_annual_kwh_year` | kWh/year | Consommation d'énergie annuelle | Attribut `ENERGY_CONSUMPTION_ANNUAL` (EPREL, Icecat, marchands) |
| `energy_consumption_annual_source` | - | Sources qui confirment la valeur publiée de Consommation d'énergie annuelle, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `ENERGY_CONSUMPTION_ANNUAL` |
| `noise_level_db` | dB | Niveau sonore | Attribut `NOISE_LEVEL` (EPREL, Icecat, marchands) |
| `noise_level_source` | - | Sources qui confirment la valeur publiée de Niveau sonore, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `NOISE_LEVEL` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (EPREL, Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |

## oven (`impact-oven.zip`)

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `oven_energy_consumption_cycle_kwh_cycle` | kWh/cycle | Consommation d'énergie par cycle | Attribut `OVEN_ENERGY_CONSUMPTION_CYCLE` (EPREL : mode le plus efficace, contrôlé par l'indice, GOU-4622) |
| `oven_energy_consumption_cycle_source` | - | Sources qui confirment la valeur publiée de Consommation d'énergie par cycle, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `OVEN_ENERGY_CONSUMPTION_CYCLE` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (EPREL, Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL, Icecat, marchands) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `oven_capacity_l` | L | Capacité du four | Attribut `OVEN_CAPACITY` (EPREL, Icecat, marchands), source du critère V2 `OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT` (GOU-4622) |
| `oven_capacity_source` | - | Sources qui confirment la valeur publiée de Capacité du four, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `OVEN_CAPACITY` |
| `oven_energy_type` | - | Énergie | Attribut `OVEN_ENERGY_TYPE` (EPREL, Icecat, marchands), source du critère V2 `OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT` (GOU-4622) |
| `oven_energy_type_source` | - | Sources qui confirment la valeur publiée de Énergie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `OVEN_ENERGY_TYPE` |

## refrigerator (`impact-refrigerator.zip`)

`energy_consumption_annual_kwh_year` réunit l'ancienne étiquette énergie et la nouvelle, toutes deux en kWh par an ; une `classe_energy` de A+ à A+++ signale l'ancienne.

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL, Icecat, marchands) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `noise_level_db` | dB | Niveau sonore | Attribut `NOISE_LEVEL` (EPREL, Icecat, marchands) |
| `noise_level_source` | - | Sources qui confirment la valeur publiée de Niveau sonore, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `NOISE_LEVEL` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (EPREL, Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |
| `energy_consumption_annual_kwh_year` | kWh/year | Consommation d'énergie annuelle ; colonne d'information, n'entre pas dans l'ImpactScore | Attribut `ENERGY_CONSUMPTION_ANNUAL` (EPREL, Icecat, marchands) |
| `energy_consumption_annual_source` | - | Sources qui confirment la valeur publiée de Consommation d'énergie annuelle, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires ; colonne d'information, n'entre pas dans l'ImpactScore | Sources de l'attribut `ENERGY_CONSUMPTION_ANNUAL` |

## wine-cooler (`impact-wine-cooler.zip`)

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL, Icecat, marchands) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `energy_consumption_annual_kwh_year` | kWh/year | Consommation énergétique annuelle | Attribut `ENERGY_CONSUMPTION_ANNUAL` (EPREL, Icecat, marchands) |
| `energy_consumption_annual_source` | - | Sources qui confirment la valeur publiée de Consommation énergétique annuelle, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `ENERGY_CONSUMPTION_ANNUAL` |
| `noise_level_db` | dB | Niveau sonore | Attribut `NOISE_LEVEL` (EPREL, Icecat, marchands) |
| `noise_level_source` | - | Sources qui confirment la valeur publiée de Niveau sonore, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `NOISE_LEVEL` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (EPREL, Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |

## smartphones (`impact-smartphones.zip`)

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `repairability_index` | - | Indice de réparabilité | Attribut `REPAIRABILITY_INDEX` (EPREL, Icecat, marchands) |
| `repairability_index_source` | - | Sources qui confirment la valeur publiée de Indice de réparabilité, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `REPAIRABILITY_INDEX` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (EPREL, Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL, Icecat, marchands) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `eu_repairability_index_5` | /5 | Indice de réparabilité européen | Attribut `EU_REPAIRABILITY_INDEX` (EPREL, Icecat, marchands) |
| `eu_repairability_index_source` | - | Sources qui confirment la valeur publiée de Indice de réparabilité européen, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `EU_REPAIRABILITY_INDEX` |

## tv (`impact-tv.zip`)

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `minavailabilitysparepartsyears_year` | Year(s) | Disponibilité des pièces détachées | Attribut `MINAVAILABILITYSPAREPARTSYEARS` (EPREL, Icecat, marchands) |
| `minavailabilitysparepartsyears_source` | - | Sources qui confirment la valeur publiée de Disponibilité des pièces détachées, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `MINAVAILABILITYSPAREPARTSYEARS` |
| `power_consumption_hdr_w` | W | Consommation électrique (haute définition) | Attribut `POWER_CONSUMPTION_HDR` (EPREL, Icecat, marchands) |
| `power_consumption_hdr_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (haute définition), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_HDR` |
| `minavailabilitysoftwareupdatesyears_year` | Year(s) | Disponibilité des mises à jour logicielles | Attribut `MINAVAILABILITYSOFTWAREUPDATESYEARS` (EPREL, Icecat, marchands) |
| `minavailabilitysoftwareupdatesyears_source` | - | Sources qui confirment la valeur publiée de Disponibilité des mises à jour logicielles, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `MINAVAILABILITYSOFTWAREUPDATESYEARS` |
| `minguaranteedsupportyears_year` | Year(s) | Durée garantie du support | Attribut `MINGUARANTEEDSUPPORTYEARS` (EPREL, Icecat, marchands) |
| `minguaranteedsupportyears_source` | - | Sources qui confirment la valeur publiée de Durée garantie du support, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `MINGUARANTEEDSUPPORTYEARS` |
| `power_consumption_off_w` | W | Consommation électrique (arrêt/veille) | Attribut `POWER_CONSUMPTION_OFF` (EPREL, Icecat, marchands) |
| `power_consumption_off_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (arrêt/veille), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_OFF` |
| `classe_energy_sdr` | - | Classe énergétique (SDR) | Attribut `CLASSE_ENERGY_SDR` (EPREL, Icecat, marchands) |
| `classe_energy_sdr_source` | - | Sources qui confirment la valeur publiée de Classe énergétique (SDR), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY_SDR` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `power_consumption_standby_networkd_w` | W | Consommation électrique (arrêt/veille/réseau) | Attribut `POWER_CONSUMPTION_STANDBY_NETWORKD` (EPREL, Icecat, marchands) |
| `power_consumption_standby_networkd_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (arrêt/veille/réseau), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_STANDBY_NETWORKD` |
| `repairability_index` | - | Indice de réparabilité | Attribut `REPAIRABILITY_INDEX` (EPREL, Icecat, marchands) |
| `repairability_index_source` | - | Sources qui confirment la valeur publiée de Indice de réparabilité, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `REPAIRABILITY_INDEX` |
| `classe_energy_hdr` | - | Classe énergétique (HDR) | Attribut `CLASSE_ENERGY_HDR` (EPREL, Icecat, marchands) |
| `classe_energy_hdr_source` | - | Sources qui confirment la valeur publiée de Classe énergétique (HDR), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY_HDR` |
| `diagonale_pouces` | " | Diagonale (en pouces) | Attribut `DIAGONALE_POUCES` (EPREL, Icecat, marchands) |
| `diagonale_pouces_source` | - | Sources qui confirment la valeur publiée de Diagonale (en pouces), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `DIAGONALE_POUCES` |
| `power_consumption_sdr_w` | W | Consommation électrique (basse définition) | Attribut `POWER_CONSUMPTION_SDR` (EPREL, Icecat, marchands) |
| `power_consumption_sdr_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (basse définition), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_SDR` |
| `durability_index` | - | Indice de durabilité | Attribut `DURABILITY_INDEX` (EPREL, Icecat, marchands) |
| `durability_index_source` | - | Sources qui confirment la valeur publiée de Indice de durabilité, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `DURABILITY_INDEX` |

## washing-machine (`impact-washing-machine.zip`)

`energy_consumption_100_cycles_kwh_100_cycles` est en kWh pour 100 cycles ; quelques valeurs d'Icecat portent sur un cycle de séchage ou de lavage et séchage. Les lavantes-séchantes restent le plus souvent vides, leur consommation de lavage n'étant pas lue.

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `water_consumption_l_cycle` | L/cycle | Consommation d'eau par cycle | Attribut `WATER_CONSUMPTION` (EPREL, Icecat, marchands) |
| `water_consumption_source` | - | Sources qui confirment la valeur publiée de Consommation d'eau par cycle, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WATER_CONSUMPTION` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, Icecat, marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `power_consumption_typical_w` | W | Consommation électrique (typique/max) | Attribut `POWER_CONSUMPTION_TYPICAL` (EPREL, Icecat, marchands) |
| `power_consumption_typical_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (typique/max), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_TYPICAL` |
| `noise_level_db` | dB | Niveau sonore | Attribut `NOISE_LEVEL` (EPREL, Icecat, marchands) |
| `noise_level_source` | - | Sources qui confirment la valeur publiée de Niveau sonore, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `NOISE_LEVEL` |
| `power_consumption_off_w` | W | Consommation électrique (arrêt/veille) | Attribut `POWER_CONSUMPTION_OFF` (EPREL, Icecat, marchands) |
| `power_consumption_off_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (arrêt/veille), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_OFF` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (EPREL, Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |
| `repairability_index` | - | Indice de réparabilité | Attribut `REPAIRABILITY_INDEX` (EPREL, Icecat, marchands) |
| `repairability_index_source` | - | Sources qui confirment la valeur publiée de Indice de réparabilité, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `REPAIRABILITY_INDEX` |
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL, Icecat, marchands) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `energy_efficiency_index` | - | Indice d'efficacité énergétique (EEI de l'étiquette UE, en %) | Attribut `ENERGY_EFFICIENCY_INDEX` (EPREL, Icecat, marchands) |
| `energy_efficiency_index_source` | - | Sources qui confirment la valeur publiée de Indice d'efficacité énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `ENERGY_EFFICIENCY_INDEX` |
| `durability_index` | - | Indice de durabilité | Attribut `DURABILITY_INDEX` (EPREL, Icecat, marchands) |
| `durability_index_source` | - | Sources qui confirment la valeur publiée de Indice de durabilité, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `DURABILITY_INDEX` |
| `energy_consumption_100_cycles_kwh_100_cycles` | kWh/100 cycles | Consommation d'énergie pour 100 cycles ; colonne d'information, n'entre pas dans l'ImpactScore | Attribut `ENERGY_CONSUMPTION_100_CYCLES` (EPREL, Icecat, marchands) |
| `energy_consumption_100_cycles_source` | - | Sources qui confirment la valeur publiée de Consommation d'énergie pour 100 cycles, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires ; colonne d'information, n'entre pas dans l'ImpactScore | Sources de l'attribut `ENERGY_CONSUMPTION_100_CYCLES` |

Une valeur hors de 15 à 102 kWh pour 100 cycles n'est pas publiée (`parsers.bounds`, GOU-5611) : sèche-linge mal classé,
cycle lavage et séchage, ou kWh d'un seul cycle.

## laptop (`impact-laptop.zip`)

**Fichier non publié, même après l'ouverture de la verticale** (décision du propriétaire du 01/01/2027) : `laptop` est dans `open-data-config.unpublished-verticals` (GOU-5928). Ni zip, ni entrée de manifest, ni part d'`impact-all`. La section décrit les colonnes qu'aurait le fichier, parce que le test compare ce dictionnaire à toutes les verticales. Couche score de GOU-4311.

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `repairability_index` | - | Indice de réparabilité | Attribut `REPAIRABILITY_INDEX` (registre français) |
| `repairability_index_source` | - | Sources qui confirment la valeur publiée de Indice de réparabilité, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `REPAIRABILITY_INDEX` |
| `tco_certified` | - | TCO Certified | Attribut `TCO_CERTIFIED` (registre TCO, génération 9 ou 10) |
| `tco_certified_source` | - | Sources qui confirment la valeur publiée de TCO Certified, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `TCO_CERTIFIED` |
| `ram_upgradeable` | - | Mémoire vive extensible | Attribut `RAM_UPGRADEABLE` (Icecat) |
| `ram_upgradeable_source` | - | Sources qui confirment la valeur publiée de Mémoire vive extensible, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `RAM_UPGRADEABLE` |
| `weight_kg` | kg | Poids | Attribut `WEIGHT` (Icecat, marchands) |
| `weight_source` | - | Sources qui confirment la valeur publiée de Poids, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WEIGHT` |

## monitor (`impact-monitor.zip`)

Verticale masquée (`enabled: false`) : le fichier n'est publié qu'à son ouverture, la publication ne lisant que les verticales activées (GOU-5623). La consommation par surface d'écran, critère noté, se calcule à partir de `power_consumption_sdr_w` et de `diagonale_pouces`.

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `classe_energy_sdr` | - | Classe énergétique (SDR) | Attribut `CLASSE_ENERGY_SDR` (EPREL) |
| `classe_energy_sdr_source` | - | Sources qui confirment la valeur publiée de Classe énergétique (SDR), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY_SDR` |
| `power_consumption_sdr_w` | W | Consommation électrique (SDR) | Attribut `POWER_CONSUMPTION_SDR` (EPREL) |
| `power_consumption_sdr_source` | - | Sources qui confirment la valeur publiée de Consommation électrique (SDR), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `POWER_CONSUMPTION_SDR` |
| `minguaranteedsupportyears_year` | Year(s) | Durée garantie du support | Attribut `MINGUARANTEEDSUPPORTYEARS` (EPREL) |
| `minguaranteedsupportyears_source` | - | Sources qui confirment la valeur publiée de Durée garantie du support, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `MINGUARANTEEDSUPPORTYEARS` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, sinon marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `tco_certified` | - | TCO Certified | Attribut `TCO_CERTIFIED` (registre TCO, génération 9 ou 10, 0 si non certifié) |
| `tco_certified_source` | - | Sources qui confirment la valeur publiée de TCO Certified, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `TCO_CERTIFIED` |
| `diagonale_pouces` | " | Diagonale (en pouces) | Attribut `DIAGONALE_POUCES` (EPREL, Icecat, marchands) |
| `diagonale_pouces_source` | - | Sources qui confirment la valeur publiée de Diagonale (en pouces), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `DIAGONALE_POUCES` |

## tablet (`impact-tablet.zip`)

Verticale masquée (`enabled: false`) : le fichier n'est publié qu'à son ouverture, la publication ne lisant que les verticales activées (GOU-5916).

| Colonne | Unité | Définition | Source |
|---|---|---|---|
| `eu_repairability_index_5` | /5 | Indice de réparabilité européen | Attribut `EU_REPAIRABILITY_INDEX` (EPREL) |
| `eu_repairability_index_source` | - | Sources qui confirment la valeur publiée de Indice de réparabilité européen, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `EU_REPAIRABILITY_INDEX` |
| `classe_energy` | - | Classe énergétique | Attribut `CLASSE_ENERGY` (EPREL) |
| `classe_energy_source` | - | Sources qui confirment la valeur publiée de Classe énergétique, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `CLASSE_ENERGY` |
| `battery_endurance_cycles_cycle` | cycle(s) | Endurance de la batterie (cycles) | Attribut `BATTERY_ENDURANCE_CYCLES` (EPREL) |
| `battery_endurance_cycles_source` | - | Sources qui confirment la valeur publiée de Endurance de la batterie (cycles), par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `BATTERY_ENDURANCE_CYCLES` |
| `warranty_year` | Year(s) | Durée de garantie | Attribut `WARRANTY` (EPREL, sinon marchands) |
| `warranty_source` | - | Sources qui confirment la valeur publiée de Durée de garantie, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `WARRANTY` |
| `free_fall_reliability_class` | - | Classe de fiabilité aux chutes | Attribut `FREE_FALL_RELIABILITY_CLASS` (EPREL) |
| `free_fall_reliability_class_source` | - | Sources qui confirment la valeur publiée de Classe de fiabilité aux chutes, par ordre alphabétique, séparées par une barre verticale ; la fiche produit liste aussi les sources contraires | Sources de l'attribut `FREE_FALL_RELIABILITY_CLASS` |

## Colonnes de l'ImpactScore (catégorie en version 3 de la méthode)

Aucune catégorie n'est en version 3 : aucun fichier publié ne contient ces colonnes. Elles apparaissent quand la catégorie y passe (`methodologyVersion: 3`, [v3-design.md](../impactscore/v3-design.md)), en fin de fichier, après toutes les colonnes décrites plus haut, qui gardent leur nom et leur place. Le `datasetVersion` du jeu augmente alors de 1 et son manifest porte un bloc `impactScore` ([opendata.md](opendata.md#contrat-des-manifests-schemaversion-1)).

Trois groupes, dans cet ordre :

1. la valeur et les sources des critères que la matrice de la version 3 ajoute (aucun pour les matrices livrées) ;
2. les onze colonnes du tableau ci-dessous ;
3. une colonne `{critere}_score` par critère pondéré de la version 3, critère de marque compris, par ordre alphabétique : la note du critère de 0 à 5, 5 pour le meilleur, arrondie à 6 décimales. Elle est vide dans trois cas. La valeur est inconnue : le critère compte alors à sa valeur basse, qui est une règle de la catégorie et non une valeur du produit. Le critère ne s'applique pas au produit : il sort de la somme et du total des poids. La marque n'a pas de note : un critère de marque ne compte jamais à une valeur basse, il sort lui aussi de la somme et du total des poids, et n'entre jamais dans la part connue. Un critère dérivé a sa note sous sa propre clé (`repairability_or_durability_index_score`) ; ses valeurs brutes restent publiées par ses sources.

La note d'un critère peut venir d'une autre fiche du même modèle, autre couleur comprise, quand la catégorie est notée par modèle ([v3-design.md](../impactscore/v3-design.md), § 10) : `{critere}_score` peut donc exister sans valeur brute sur la ligne.

| Colonne | Définition |
|---|---|
| `impact_score` | ImpactScore du produit, de 0 à 20, arrondi à 4 décimales |
| `impact_score_position` | Rang parmi les produits classés de la catégorie, 1 pour le meilleur, les ex aequo au même rang ; vide pour un produit non classé |
| `impact_score_rated_count` | Nombre de produits classés de la catégorie, au moment du calcul ; vide pour un produit non classé |
| `impact_score_coverage` | Part connue, de 0 à 1, arrondie à 4 décimales : poids des critères connus sur poids des critères qui s'appliquent au produit, hors critères de marque |
| `impact_score_status` | `RATED` (noté) ou `NOT_RATED` (non noté) |
| `impact_score_reason` | Raison d'un `NOT_RATED` : `LOW_COVERAGE`, `FEW_CRITERIA` ou `NO_REAL_CRITERIA` |
| `impact_score_not_applicable` | Critères qui ne s'appliquent pas au produit et sortent du total des poids, par ordre alphabétique, séparés par une barre verticale ; produits notés seulement |
| `methodology_version` | Version de la méthode du calcul |
| `methodology_revision` | Empreinte de la méthode du calcul : version, poids, tables de valeurs |
| `scale_revision` | Empreinte de l'échelle figée du calcul : bornes, valeurs basses, règles des critères sans objet, seuils ; produits notés seulement |
| `scored_at` | Date du calcul, ISO 8601 UTC |

Ces colonnes recopient l'évaluation enregistrée sur le produit au dernier calcul : l'export ne calcule aucune note. Selon le produit :

- **noté** : toutes les colonnes, sauf le rang et le nombre de produits classés quand le produit n'est pas classé : c'est le cas d'un produit sans offre au dernier calcul. La note se retrouve par `4 x somme(poids x note du critère) / somme(poids)`, sur les critères qui s'appliquent au produit : un critère inconnu compte à sa valeur basse, sauf un critère de marque sans note, qui sort de la somme ;
- **non noté** : statut, raison, part connue, version, révision de la méthode et date. Ni note, ni rang, ni révision d'échelle, ni note de critère ;
- **exclu de la notation ou jamais évalué** : tout est vide. Le statut d'exclusion et ses causes ne sont pas publiés ;
- **évalué avec une autre révision de la méthode, noté ou non** : tout est vide. C'est le cas d'un produit que le calcul ne reprend pas et qui garde son évaluation d'avant : un produit sans offre, sauf dans une catégorie dont le calcul note aussi les produits sans offre ; et d'un produit venu d'une autre catégorie ;
- **noté, mais dont la note enregistrée n'est pas celle que donne l'échelle en vigueur** : tout est vide aussi, plutôt qu'une note que le fichier n'explique pas. Deux cas : entre un changement d'échelle et le calcul suivant ; un attribut du produit a changé depuis le calcul.

Le manifest donne le nombre de notes du fichier (`impactScore.publishedScores`) et le nombre de produits notés laissés sans note parmi ceux que le calcul suivant reprend (`impactScore.unexplainedScores`), nul juste après un calcul. Quand le calcul d'une catégorie note aussi les produits sans offre, le fichier contient plus de notes que de produits classés, et `impactScore.withoutOffers` dit combien de ces notes sont celles de produits sans offre. Un fichier où trop de ces notes manqueraient, ou sans aucune note, n'est pas publié : le fichier précédent reste en ligne jusqu'au calcul suivant.

Tous les critères bruts du fichier n'entrent pas dans la note : seuls ceux qui ont une colonne `{critere}_score` y entrent.

Une catégorie peut être notée par modèle (réglage `impactscore.score-by-model-verticals`, vide par défaut, règle dans [`v3-design.md`](../impactscore/v3-design.md), § 10). Les fiches prouvées du même produit ont alors la même note et, quand elles ont une offre, la même position ; `impact_score_position` et `impact_score_rated_count` comptent des modèles, pas des lignes. La note d'un critère peut venir d'une autre fiche du modèle : elle peut donc être remplie quand la valeur brute de la ligne est vide, ou ne pas lui correspondre. Le fichier ne dit pas quelles lignes sont du même modèle. La formule et le script restent justes, ligne par ligne.

## Fichier d'échelle et recalcul des notes (catégorie en version 3)

Avec le jeu d'une catégorie en version 3, le même passage publie son fichier d'échelle, `impact-{verticale}-scale.json`, nommé par le manifest du jeu (`impactScore.scaleFile`). Les deux fichiers portent les mêmes révisions. Une catégorie en version 1 ou 2 n'a pas de fichier d'échelle.

| Champ | Définition |
|---|---|
| `vertical`, `methodologyVersion`, `methodologyRevision`, `scaleRevision` | Catégorie, version et empreintes du calcul : celles des colonnes du jeu |
| `source`, `exportDate`, `lowValueRule`, `ratedCount` | Données dont viennent les bornes et les valeurs basses, leur date, la règle des valeurs basses et le nombre de produits notés dont elles sont tirées |
| `thresholds.minRealWeightCoverage`, `thresholds.minRealCriteriaCount` | Seuils d'un produit noté : part connue minimale, nombre minimal de critères connus hors marque |
| `criteria.{CRITERE}.weight` | Poids du critère dans la note |
| `criteria.{CRITERE}.scoreColumn` | Colonne du jeu qui porte la note de 0 à 5 du critère |
| `criteria.{CRITERE}.unknown` | Ce que vaut une note vide : `LOW_VALUE` (le critère compte à `lowValue`) ou `OUT_OF_TOTAL` (critère de marque : il sort de la somme et du total des poids, et n'entre jamais dans la part connue) |
| `criteria.{CRITERE}.lowValue` | Note de 0 à 5 d'un produit dont la valeur est inconnue |
| `criteria.{CRITERE}.betterIs`, `min`, `max` | Sens du critère et bornes de l'échelle, dans l'unité où le critère est noté (pour une classe, le nombre que vaut son libellé) ; une valeur hors bornes compte comme la borne |
| `criteria.{CRITERE}.knownCount` | Produits notés des données d'origine dont la valeur est connue |
| `notApplicable` | Règles qui disent qu'un critère ne s'applique pas à un produit ; leur résultat, produit par produit, est dans `impact_score_not_applicable` |

Les poids et les valeurs basses ne sont pas arrondis. Le fichier ne donne pas les tables de valeurs ni les transformations qui mènent de la valeur brute d'un critère à sa note : elles sont dans les fichiers `impactscores` du dépôt, et la colonne `{critere}_score` en donne le résultat.

Le script `scripts/opendata/impactscore_recompute.py` refait chaque note depuis ces deux fichiers, sans autre dépendance que Python :

```
python3 scripts/opendata/impactscore_recompute.py impact-tv.zip impact-tv-scale.json
```

Pour chaque ligne qui porte une note, il recalcule `4 x somme(poids x note du critère) / somme(poids)` et la part connue, et vérifie les seuils. Son code de sortie :

- **0** : toutes les notes sont retrouvées ;
- **1** : une note, une part connue ou un seuil diffère, ou une ligne se contredit : statut `RATED` sans note, note avec un autre statut, GTIN sur deux lignes, critère sans objet qui porte une note ou que le fichier d'échelle ne connaît pas ;
- **2** : rien n'a été comparé, et la raison est écrite sur la sortie d'erreur : fichiers de deux publications, aucune note, fichier illisible, coupé ou trop gros, valeur qui n'est pas un nombre fini (`nan`, `inf`).

Sa dernière ligne dit ce qu'il n'a pas vérifié : les lignes sans note, qui n'ont pas de note de critère, et un seuil que le fichier d'échelle ne donne pas.

Tolérance : 0,0001. Le jeu arrondit la note d'un critère à 6 décimales et la note à 4. Une moyenne pondérée de notes fausses d'au plus 0,0000005 est fausse d'autant, soit 0,000002 après multiplication par 4 ; la note publiée est fausse d'au plus 0,00005. L'écart entre les deux reste sous 0,000052 : au-delà de 0,0001, c'est une vraie différence.
