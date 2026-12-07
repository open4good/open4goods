---
title: "Plan d'intégration : EPEAT (Global Electronics Council)"
normative: false
audience: PROJECT_SCOPED
lang: fr
---

# Plan d'intégration : EPEAT (Global Electronics Council)

> Socle commun : [README](README.md). Prérequis propre aux portables :
> [P0-12, résolution de famille](README.md#p0-12-résolution-de-famille-portables).
> Mesures du 2026-12-07 (GOU-3827, document `mesure-registres`) : index de recherche du Product
> Finder d'epeat.net, échantillons de portables du POC GOU-3273 (2 x 50 fiches avec offre),
> jeu de référence QA de GOU-3276.

## 0. Fiche

**Verdict : oui, P2**, après P0-12 et le go juridique. C'est le registre qui relie le plus de
fiches de notre stock réel de portables, reconditionnés de 2019 et après compris.

| Champ | Valeur |
|---|---|
| Identifiant | `epeat` |
| Mode | R (référentiel compact), lecture en flux, appariement **par famille** (P0-12), `projection: ENRICH_EXISTING` |
| Priorité | P2 ; activation après le cycle juridique (conditions d'usage) et le go de Goulven |
| Effort | M : 3 à 5 jours une fois P0-12 livré |
| Périmètre | ordinateurs portables (`type: Notebook`) ; tablettes et postes de travail mobiles en option |
| Volume | 34 453 portables enregistrés (12 662 actifs, 21 791 archivés), dont 2 284 déclarés pour la France |
| Recouvrement mesuré | 13 fiches sur 50 au hasard (26 %, IC 95 % 16 à 40 %), soit environ 14 000 des 53 296 fiches portables avec offre ; 24 sur 50 dans la strate "indice FR" |
| Dépend de | P0-5 (socle), P0-4 (attribution), P0-12 (famille), matrice d'attributs `laptop` (GOU-3826) |

## 1. Apport

EPEAT note la conception environnementale des produits électroniques selon des critères publics
(matériaux, énergie, durée de vie, fin de vie, entreprise). Pour chaque produit enregistré :
tier (Bronze, Silver, Gold), indicateur **Climate+** (critères climat de la version 2), statut
(actif ou archivé), pays où le produit est déclaré, date d'enregistrement et critères satisfaits.

Ce qu'Icecat ouvert ne donne pas (document `mesure-icecat` de GOU-3826) :

- Icecat donne parfois "EPEAT Gold" ou "EPEAT Silver" dans "Certificats de durabilité", sur les
  seules fiches qu'il connaît (18 % des portables au hasard). Il ne donne ni Climate+, ni le statut,
  ni le pays, ni la date.
- 10 des 13 liens EPEAT de la strate au hasard portent sur des fiches qu'Icecat ouvert ignore
  (Latitude 5430, 7310, 5480, EliteBook 840 G6 et 850 G6, ThinkPad E14 Gen 3 et T14 Gen 1,
  Precision 3550 et 3571, V15 G4 IRU).

## 2. Accès

| Élément | Valeur | Statut |
|---|---|---|
| Portail | `https://www.epeat.net/product-finder` | vérifié le 2026-12-07 |
| Données | index Algolia `prod_Product_Combined_Registry` ; identifiant d'application et clé de recherche publique dans les attributs du composant `app-algolia-search` de la page | vérifié |
| API documentée | aucune. La page déclare aussi un export (`/api/report/generate`), non essayé | **non vérifié** |
| Format | JSON : `name`, `mfr`, `type`, `category`, `tier`, `climate`, `status`, `country`, `regDate`, `version`, `v1criteria`/`v2criteria`, `productId`, `url` | vérifié |
| Volume | 90 936 produits, dont 77 394 "Computers & Displays" | vérifié |
| Pagination | Algolia limite une requête à 1 000 résultats : l'extraction complète passe par des filtres (fabricant, type, statut, année d'enregistrement) | **non vérifié** à l'échelle |
| Conditions d'usage | `epeatregistrytermsofuse.pdf` (lien du pied de page) | **hors de ce plan** : cycle juridique séparé |

La clé de recherche est publique, mais elle peut changer : le provider la relit dans la page à
chaque exécution et échoue proprement si le composant change.

## 3. Identifiants et appariement

- Pas de GTIN ni de référence constructeur : le `name` porte le nom commercial (" HP EliteBook 840
  G6 Notebook PC ") ou le code de famille ("ASUS X1605V (Series: F1605V, R1605V, A1605V)").
- Appariement **par famille** (P0-12) : la clé de famille du produit doit se retrouver dans le nom
  EPEAT, ou dans la liste `Series:` qu'il contient.
- Règle d'ambiguïté : plusieurs enregistrements pour une même famille avec des tiers différents
  ("Latitude 5430" Gold, "Latitude 5430 Chromebook" Silver) : on prend la correspondance
  exacte du nom de série ; à défaut, pas de valeur.
- Justesse sur le jeu QA (30 fiches) : 11 valeurs identiques, 1 ambiguë (H10, Gold ou Silver),
  1 désaccord (FR15 : la ligne "ASUS FA608 (Series: FA608UP, ...)" est Silver, QA l'avait jugée
  absente ; à vérifier sur la date d'enregistrement), 1 fiche sans titre non reliée.
- Profondeur : les archives remontent à 2019 environ. EliteBook 840 G3, Latitude E5470 et
  ThinkPad T460 (2016) n'y sont pas.

## 4. Modèle cible

Clés à déclarer dans la matrice `laptop` (GOU-3826) ; aucune n'entre dans un score avant la
méthode (N4) :

| Clé | Type | Valeur |
|---|---|---|
| `EPEAT_TIER` | TEXT, valeurs admises `BRONZE`, `SILVER`, `GOLD` | tier de l'enregistrement retenu |
| `EPEAT_CLIMATE_PLUS` | BOOLEAN | `climate = Yes` |
| `EPEAT_STATUS` | TEXT, `ACTIVE`, `ARCHIVED` | statut à la date de lecture |

La portée "famille" est gardée dans la provenance (`SourceAttribution`), comme pour l'indice FR.

## 5. Pipeline

1. **Provider** (à créer) : `EpeatProvider implements ReferenceDatasetProvider`, dans
   `services/reference-datasets`. Il lit la configuration Algolia dans la page, extrait les
   portables par tranches filtrées et émet un `ReferenceRecord` par enregistrement (`brand` =
   `mfr` normalisé, `models` = clés de famille tirées de `name` et de `Series:`).
2. **Projection** : `ReferenceProjectionService` avec `match: FAMILY` (P0-12), sur la population
   portables. `ENRICH_EXISTING` : aucune création de produit.
3. **Scores**, **export ouvert**, **front** : rien dans ce plan.

## 6. Planification et volumétrie

Hebdomadaire (`0 0 5 * * MON`). Environ 35 000 enregistrements, une cinquantaine de requêtes
filtrées par exécution.

## 7. Sourcing transparent

`open4goods-config/datasources/epeat.yml` : `name: "EPEAT (Global Electronics Council)"`,
`portalUrl: "https://www.epeat.net/"`, `attribution: "EPEAT Registry, Global Electronics Council"`.
`SourceAttribution` : `recordUrl` = `https://www.epeat.net` + `url` de l'enregistrement,
`retrievedAt`, portée "famille".

## 8. Tests et critères d'acceptation

- Fixture de 20 enregistrements : nom commercial HP, Dell, Lenovo ; code ASUS avec `Series:` ;
  variantes Chromebook ; enregistrement archivé.
- Test d'appariement : H10 (`LATITUDE 5430`) prend l'enregistrement exact, pas la variante
  Chromebook ; FR15 (`FA608UP`) est relié par la liste `Series:`.
- En bêta : rapport de rattachement (nombre, ambiguïtés rejetées) ; contrôle QA de 50 liens tirés
  au hasard, **95 % justes au moins**.

## 9. Découpage

Après P0-12 (lot 1 de la piste, voir README) et le go juridique :

1. `EpeatProvider` et ses tests (M).
2. Projection `match: FAMILY` vers les trois clés, désactivée par configuration (S).
3. Activation en bêta, contrôle QA de 50 liens (S).

## 10. Risques, challenges, questions

- **Conditions d'usage** : pas d'API documentée ; l'activation attend le cycle juridique.
- **Fragilité** : la clé et l'index Algolia peuvent changer sans préavis.
- **Lecture du tier** : un enregistrement archivé dit ce que valait le modèle à sa sortie, pas
  l'exemplaire reconditionné.
