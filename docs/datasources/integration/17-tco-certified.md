---
title: "Plan d'intégration : TCO Certified (portables et écrans)"
normative: false
audience: PROJECT_SCOPED
lang: fr
---

# Plan d'intégration : TCO Certified (portables et écrans)

> Socle commun : [README](README.md). Prérequis propre aux portables :
> [P0-12, résolution de famille](README.md#p0-12-résolution-de-famille-portables).
> Mesures du 2026-12-07 (GOU-3827, document `mesure-registres`) sur le fichier
> `certificates.json` du Product Finder TCO.

## 0. Fiche

**Verdict : oui, P2**, après P0-12. C'est le registre le moins cher : un seul fichier JSON.

| Champ | Valeur |
|---|---|
| Identifiant | `tco-certified` |
| Mode | R (référentiel compact), lecture en flux, appariement **par famille** (P0-12), `projection: ENRICH_EXISTING` |
| Priorité | P2 |
| Effort | S : 2 à 3 jours une fois P0-12 livré |
| Périmètre | portables (numéro de certificat en `N`) et écrans (`D`, section 11, GOU-5621) ; ordinateurs de bureau (`C`) hors de ce plan |
| Volume | 3 252 certificats, dont 1 002 portables (502 actifs : 443 génération 10, 59 génération 9), certifiés du 2021-12-01 au 2026-11-29 |
| Recouvrement mesuré | 6 fiches sur 50 au hasard (12 %, IC 95 % 6 à 24 %), soit environ 6 400 fiches ; 3 sur 50 dans la strate "indice FR" (ASUS grand public, peu certifié) |
| Dépend de | P0-5, P0-4, P0-12, matrice `laptop` (GOU-3826) |

## 1. Apport

TCO Certified est une certification tierce (TCO Development) qui couvre la durabilité sociale et
environnementale (conditions de travail, substances, durée de vie, reprise). La certification est
vérifiée par un organisme indépendant.

Ce qu'Icecat ouvert ne donne pas : la **génération** (9 ou 10) et les **dates** de validité.
Icecat écrit seulement "TCO" dans "Certificats de durabilité".

Couverture : gammes professionnelles (HP 131 certificats actifs, ASUS ExpertBook et Chromebook
102, Dell 67, Lenovo ThinkPad et ThinkBook 118, Acer TravelMate). Notre stock de reconditionnés
professionnels (ThinkPad, Latitude) en profite ; les portables grand public presque pas.

## 2. Accès

| Élément | Valeur | Statut |
|---|---|---|
| Portail | `https://tcocertified.com/product-finder/` | vérifié le 2026-12-07 |
| Fichier | `https://tcocertified.com/product-finder-app/storage/certificates.json` (609 ko) | vérifié |
| Champs | `status`, `number`, `model_name`, `sales_name` (liste), `certified_on`, `expiry_date` | vérifié |
| Authentification | aucune | vérifié |
| Génération | préfixe du numéro : `N10...` génération 10, `N92...` génération 9 (pas de champ dédié) | vérifié sur 1 002 certificats ; lecture confirmée par QA (GOU-3276) |
| Conditions d'usage | cycle juridique séparé | hors de ce plan |

## 3. Identifiants et appariement

- Pas de GTIN. `model_name` porte le modèle réglementaire (`HSN-Q38C-4`, `P192G`) ou les codes
  de famille ASUS (`CX5403CMA, CB5403CMA, ...`) ; `sales_name` porte le nom commercial
  ("HP ProBook 4 G1iR 14 inch Notebook PC", "ThinkBook 16 G8 IRL").
- Appariement par famille (P0-12) sur `sales_name`, puis sur `model_name` pour les codes ASUS.
- Une famille peut avoir un certificat G9 et un G10 : on retient le certificat actif de plus
  haute génération, sinon le plus récent.
- Un certificat archivé ne porte plus de génération, seulement sa date de fin (GOU-5644, § 12).
- Justesse sur le jeu QA : 3 valeurs sur 3 (H1 G10, H10 G9, H13 G10).

## 4. Modèle cible

| Clé | Type | Valeur |
|---|---|---|
| `TCO_CERTIFIED_GENERATION` | NUMERIC (9, 10) | génération du certificat retenu, s'il est actif (`status` `Active`) |
| `TCO_CERTIFIED_VALID_UNTIL` | DATE ou TEXT ISO | `expiry_date` |

Aucune n'entre dans un score avant la méthode (N4).

## 5. Pipeline

1. `TcoCertifiedProvider implements ReferenceDatasetProvider` (à créer) : un téléchargement, un
   `ReferenceRecord` par certificat portable, `models` = `model_name` entier et noms de
   `sales_name`. Découpé sur ses virgules, `model_name` rend 50 des 1 001 certificats portables
   ambigus, contre 13 entier (mesure GOU-3861 du 09/12/2026). Dans le rapport de couverture, les
   paires G9/G10 (un certificat archivé, un actif) comptent en conflit par construction : ses
   conflits TCO surestiment ceux du lot, qui choisit la génération.
2. Projection `match: FAMILY` (P0-12), `ENRICH_EXISTING`.
3. Scores, export, front : rien.

## 6. Planification et volumétrie

Hebdomadaire. Un fichier de 609 ko, 1 002 certificats portables.

## 7. Sourcing transparent

`open4goods-config/datasources/tco-certified.yml` : `name: "TCO Certified"`,
`portalUrl: "https://tcocertified.com/product-finder/"`,
`attribution: "TCO Certified, TCO Development"`. `SourceAttribution` : numéro de certificat,
`retrievedAt`, portée "famille".

## 8. Tests et critères d'acceptation

- Fixture de 12 certificats : HP (modèle réglementaire), Lenovo (nom commercial), ASUS (codes),
  même famille en G9 et G10, certificat archivé.
- En bêta : rapport de rattachement ; contrôle QA de 30 liens, 95 % justes au moins.

## 9. Découpage

Après P0-12 : provider et tests (S), projection désactivée par configuration (S), activation
en bêta avec contrôle QA (S).

Provider et tests : livrés par GOU-4168 (`TcoCertifiedProvider`, `services/reference-datasets`).

Projection désactivée par configuration : livrée par GOU-4177 (`match: FAMILY`, `tco-certified`
`enabled: false` dans `api/src/main/resources/application.yml`, `ReferenceProjectionService`).

## 10. Risques, challenges, questions

- Le chemin du fichier vient du code de l'application du Product Finder : il peut changer.
- Le préfixe de génération est une convention lue, pas un champ documenté.

Activation en bêta : GOU-4170, `tco-certified` `enabled: true` dans `application-beta.yml`.
Activation en prod : GOU-5598, même clé dans `application-prod.yml`, accord de Goulven du
29/12/2026 ; la verticale `laptop` reste masquée. Retour arrière : `api/AGENTS.md`, section
Projection des sources de référence. La matrice `laptop` (version 3) porte
`TCO_CERTIFIED` (ENUM `9`, `10`, source `REGISTRY:tco-certified` seule, Icecat 42513 exclu) ;
le catalogue `attributes/TCO_CERTIFIED.yml` lit `TCO_CERTIFIED_GENERATION` de la source
`tco-certified`. `TCO_CERTIFIED_VALID_UNTIL` a une clé au catalogue depuis GOU-5623, déclarée par la
seule matrice `monitor` : `laptop` ne l'indexe pas. Preuve :
`LaptopTcoCertifiedTest`. Contrôle QA de 30 liens : document `controle-liens` de GOU-4170.

Premier passage en bêta (13/12, GOU-4212) : 3 728 fiches, dont 1 314 avec offre, 81 conflits
sans valeur. Contrôle QA (GOU-4213) : 28 liens justes sur 30, sous le seuil de 95 %. Les deux
erreurs, et une troisième hors échantillon, venaient du rapprochement par famille : `G4+` lu
comme `G4`, `Elite x360 1040 G9` lu comme `EliteBook 1040 G9`, série `(B1503)` reliant un
`B1503CVA` au certificat du `B1503CTA`. Corrigé par GOU-4170 (README, P0-12) ; nouveau passage
et nouveau contrôle de 30 liens après déploiement.

## 11. Écrans (GOU-5621)

Décision de Goulven du 29/12/2026 (GOU-5572, n° 11), règle complète dans
[`docs/impactscore/decisions.md`](../../impactscore/decisions.md) ("Moniteurs : TCO Certified ...").

- Registre du 29/12 : 3 285 certificats, dont 1 760 écrans (`D9...` génération 9, `D10...` génération 10 ; 931 actifs).
  `TcoCertifiedProvider` en fait un `ReferenceRecord` de catégorie `monitor`. Un certificat d'écran archivé ne porte que
  `TCO_CERTIFIED_VALID_UNTIL` ("certifié jusqu'au ..."), sans génération. Les autres certificats (`C`) comptent
  `OTHER_TYPE`.
- **Rapprochement par modèle exact** : pour `monitor`, la projection ne passe pas par la famille. Elle lit la référence
  EPREL de la fiche (`eprelDatas.modelIdentifier`, `supplierOrTrademark`, dates de mise sur le marché), retire la marque
  en tête et les noms de gamme (`ProLite`, `FlexScan`, `ColorEdge`, `MultiSync`), et compare au nom entier et aux noms
  entre parenthèses (ViewSonic : `VS18981(VG2748a-2)`). Un nom égal : le certificat retenu par la précédence (actif,
  génération, plus récent). Un nom proche (`GW2790` et `GW2790TC`) : rien. Aucun nom égal ni proche, mise sur le marché
  en 2022 ou après : "non certifié" (`TCO_CERTIFIED_GENERATION` = `0`, enregistrement `not-certified`, portée SKU).
- Configuration : `reference-datasets.sources.tco-certified.eprel-model.monitor.absent-from-year: 2022`
  (`api/src/main/resources/application.yml`). Sans cette entrée, `monitor` passe par la famille comme les portables,
  et rien n'est "non certifié".
- Rapport : `MATCHED_EPREL_MODEL` par certificat ou absence écrits, `notCertified`, `nearModels`.
- Simulation prod (connecteur), 29/12 : 9 000 écrans EPREL mis sur le marché depuis 2022 ; environ 6 900 sans nom
  égal ni proche, 1 080 proches (sans valeur), 630 certificats actifs, 390 expirés seulement (avant le retrait de la
  marque en tête du nom).
- Verticale `monitor` (GOU-5623, masquée) : sa matrice admet `0`, `9` et `10`, et
  `numericMappingByVertical.monitor` de `attributes/TCO_CERTIFIED.yml` donne 0 à `0` ("Non certifié"). Les autres
  verticales gardent `9` et `10`. `TCO_CERTIFIED_VALID_UNTIL` s'affiche sans être noté. Preuve : `LaptopTcoCertifiedTest`.
- Preuve : `TcoCertifiedProviderTest`, `ReferenceProjectionEprelModelTest` (chaque ligne de la règle, iiyama certifié,
  `GW2790`/`GW2790TC`), `ReferenceProjectionServiceIT` (lecture des champs EPREL sur un vrai Elasticsearch).

## 12. Portables : certificat archivé (GOU-5644)

Décidé par le CTO le 29/12/2026, même règle que les écrans (§ 11) ; règle datée dans
[`docs/impactscore/decisions.md`](../../impactscore/decisions.md) ("Portables : un certificat TCO expiré ne compte plus").

- Un certificat portable archivé ne porte que `TCO_CERTIFIED_VALID_UNTIL`, sans `TCO_CERTIFIED_GENERATION` : il ne
  donne plus de points. Le reste ne change pas : rapprochement par famille, certificat actif retenu d'abord, portable
  absent du registre sans valeur (jamais "non certifié").
- Une famille aux seuls certificats archivés garde le plus récent, sans génération.
- Valeur déjà écrite : l'enregistrement change, donc son empreinte ; la passe suivante réécrit toute la contribution
  de la source sur la fiche (`removeDatasourceData`, GOU-4166) et la génération disparaît.
- 651 portables neufs notés attendus en prod (simulation du 29/12), au-dessus du seuil de 300 ; la bêta en notait 695
  le 29/12 avec la génération des certificats archivés.
- Preuve : `TcoCertifiedProviderTest` (actif seul, archivé seul, précédence), `ReferenceProjectionFamilyTest` (actif et
  archivé dans une famille : l'actif), `ReferenceProjectionServiceIT` (génération écrite, puis retirée à la passe
  suivante, sur un vrai Elasticsearch).
- Retour arrière : revert de la PR ; la passe suivante réécrit la génération des certificats archivés.
