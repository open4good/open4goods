---
title: 'Démonstration des blocs MDC du blog'
description: 'Brouillon de démonstration des blocs MDC communs au blog et aux guides, visible sur la bêta seulement, pour relecture.'
author: "l'équipe Nudger"
language: fr
tags:
  - 'demonstration'
date: 2026-12-01T00:00:00Z
updatedAt: 2026-12-01T00:00:00Z
draft: true
published: true
---

Ce brouillon montre les blocs MDC communs au blog et aux guides d'achat. Il n'est servi que sur la bêta et n'est jamais publié.

## Graphique en barres

Le graphique est dessiné en SVG pendant le rendu serveur, sans JavaScript. Ses données sont aussi dans un tableau lu par les lecteurs d'écran.

::bar-chart
---

title: Part des fours par volume
unit: '%'
label-header: Volume
source: Catalogue Nudger, 3 068 fours dont le volume est connu
date: '2026-11-30'
data:

- label: Moins de 50 L
  value: 8
- label: 50 à 60 L
  value: 5
- label: 60 à 70 L
  value: 16
- label: 70 à 80 L
  value: 59
- label: 80 L et plus
  value: 12

---

::

## Figure

Une image avec sa légende et son crédit. Ses dimensions sont lues au build : la place est réservée avant le chargement, sans décalage de la page.

::figure{src="/images/blog/black-friday-tv-reperer-fausses-promotions/historique-prix-tv.png" alt="Courbe du prix le plus bas relevé d'une TV 77 pouces, du 29 juin au 13 novembre 2026" caption="Historique du prix le plus bas relevé d'une TV 77 pouces" credit="Nudger, relevés du 29/06 au 13/11/2026"}
::
