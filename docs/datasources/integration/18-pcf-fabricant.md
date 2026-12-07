---
title: "Plan d'intégration : empreinte carbone déclarée par le fabricant (PCF, portables)"
normative: false
audience: PROJECT_SCOPED
lang: fr
---

# Plan d'intégration : empreinte carbone déclarée par le fabricant (PCF, portables)

> Socle commun : [README](README.md). Prérequis propre aux portables :
> [P0-12, résolution de famille](README.md#p0-12-résolution-de-famille-portables).
> Sources : étude PCF du POC GOU-3273 (document `pcf`, 06/12/2026), jeu de référence QA de
> GOU-3276 (11 fiches PCF lues à la main), mesure du 2026-12-07 (GOU-3827, document
> `mesure-registres`).

## 0. Fiche

**Verdict : non pour l'instant (P3).** La donnée existe, mais il n'y a ni registre ni fichier
ouvert : chaque marque publie des PDF, par famille. Le plan se rouvre quand trois conditions sont
réunies : la règle PCF du document `pcf` de GOU-3273 est tranchée, P0-12 est livré, et les
lots ENERGY STAR, TCO et EPEAT ont montré que la résolution de famille tient à l'échelle.

| Champ | Valeur |
|---|---|
| Identifiant | `pcf-fabricant` |
| Mode | R, un provider par marque (ASUS, Dell, HP, Lenovo, Apple), appariement par famille (P0-12), `ENRICH_EXISTING` |
| Priorité | P3 (en attente des trois conditions ci-dessus) |
| Effort | L : 5 à 8 jours pour quatre marques, plus la maintenance des lecteurs de PDF |
| Recouvrement mesuré | à la main par QA : 7 fiches sur 15 "indice FR" (familles ASUS récentes), 4 sur 15 au hasard (MacBook de 2015 à 2019, Latitude E5470) ; aucune mesure automatique |
| Dépend de | P0-12, règle PCF (décision de Goulven), matrice `laptop` (GOU-3826) |

## 1. Apport

La fiche PCF (Product Carbon Footprint) donne l'empreinte totale en kg CO2e sur le cycle de vie,
la part de fabrication, la part d'usage, et souvent l'incertitude (ASUS, Dell : outil PAIA).
Icecat ouvert ne la donne jamais.

Constats de l'étude `pcf` (GOU-3273) :
- la portée est toujours la famille, jamais le SKU ;
- l'incertitude est forte (P95 = 1,9 à 2,4 fois P5 chez ASUS) ;
- la part fabrication (plus de 70 % du total) est la seule valeur comparable d'une marque à
  l'autre ; la part d'usage dépend du lieu d'usage choisi par le fabricant.

## 2. Accès

| Marque | Forme | Statut |
|---|---|---|
| ASUS | PDF par famille (site ESG), flux compressés | lu par QA, **non vérifié** à l'échelle |
| Dell | PDF par modèle (PAIA) | lu par QA |
| HP | fiches par série | **non vérifié** |
| Lenovo | fiches PCF par modèle | **non vérifié** |
| Apple | "Product Environmental Report" par modèle et année | lu par QA (MacBook) |

Aucune liste d'index n'a été mesurée : la première tâche d'un lot serait de trouver, pour chaque
marque, une page ou un fichier qui liste les fiches.

## 3. Identifiants et appariement

Le nom de famille est dans le titre de la fiche ("Zenbook 14 UX3405C", "Latitude E5470").
Même appariement que les autres registres (P0-12). Les reconditionnés renvoient à des fiches
anciennes, souvent hors de la limite de 5 ans proposée par la règle PCF.

## 4. Modèle cible

À fixer avec la règle PCF (document `pcf` de GOU-3273, § 4) : au moins `PCF_MANUFACTURING_KGCO2E`
(part fabrication), avec l'incertitude et la date de la fiche en provenance. Pas de score tant
que la règle n'est pas décidée.

## 5. à 8.

Sans objet tant que le verdict est non. Les fixtures du jeu QA de GOU-3276 (11 fiches, valeurs
relevées à la main) serviront de tests au lot.

## 9. Découpage

Aucun lot. À la réouverture : un lot par marque, ASUS d'abord (le plus de familles récentes dans
notre stock neuf).

## 10. Risques, challenges, questions

- Lecture de PDF hétérogènes, formats changeants d'une année à l'autre.
- Les déclarations varient selon le lieu d'usage retenu (États-Unis, monde, UE) : seule la part
  fabrication est comparable.
- Question à Goulven, déjà ouverte par GOU-3273 : la règle PCF du document `pcf`.
