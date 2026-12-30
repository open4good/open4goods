---
title: "Téléviseurs : ce que l'étiquette énergie déclare, et ce que cela coûte par an"
description: 'Puissance déclarée en SDR et en HDR par diagonale, pour 35 333 modèles de la base EPREL, puis traduite en kWh et en euros par an. Tableau CSV et méthode.'
author: "l'équipe Nudger"
language: fr
tags:
  - 'tv'
  - 'Étiquette énergie'
  - 'Données Nudger'
date: 2026-12-30T09:00:00Z
updatedAt: 2026-12-30T09:00:00Z
draft: false
published: true
image: /images/blog/etiquette-energie-televiseurs-consommation-declaree/cover.png
cover:
  kicker: 'Étude de données'
  title: "Téléviseurs : ce que l'étiquette énergie déclare"
  caption: 'Puissance en SDR et en HDR, et coût par an selon la diagonale'
  source: 'EPREL, lecture Nudger des 29 et 30/12/2026'
  icon: tv
---

**Au 30/12/2026, un téléviseur de 65 pouces déclare en médiane 100 W en SDR et 159 W en HDR, soit environ 22 € et 35 € d'électricité par an à 3 h par jour.** Ces chiffres sont des valeurs déclarées par les fabricants dans la base européenne EPREL, pas des mesures chez des particuliers.

## À retenir

- La puissance déclarée monte avec la diagonale : la médiane passe de 51 W (40 à 44 pouces) à 150 W (85 à 89 pouces) en SDR, pour les modèles avec HDR.
- À modèle égal, le HDR déclare 1,56 fois la puissance du SDR (médiane), de 1,4 à 2,1 selon la taille.
- À 3 h par jour, l'écart SDR/HDR va de 3 € par an (30 à 34 pouces) à 33 € (85 à 89 pouces).
- 96 % des modèles déclarés sont classés E, F ou G.

## Que contient la base EPREL pour les téléviseurs ?

EPREL est le registre européen des étiquettes énergie. Nous avons lu, en production Nudger les 29 et 30/12/2026, les 35 457 lignes de la catégorie téléviseur. Après retrait de 124 doublons de marque et de modèle, il reste 35 333 modèles déclarés.

Ce sont des modèles déclarés, pas des ventes : 10 125 ne sont plus mis sur le marché. Beaucoup sont des variantes d'un même téléviseur (taille d'écran, couleur, distributeur) : on ne compte que 12 844 combinaisons techniques différentes.

Les moniteurs n'y figurent pas, EPREL les classe à part.

## Quelle puissance l'étiquette déclare-t-elle selon la diagonale ?

Depuis mars 2021, l'étiquette indique la consommation en kWh pour 1 000 heures d'allumage, en SDR et en HDR (règlement UE 2019/2013). Une puissance de 100 W équivaut donc à 100 kWh pour 1 000 h.

Le SDR est rempli sur 100 % des modèles, le HDR sur 80,3 %. Les petits écrans n'ont souvent pas de HDR : le tableau compare donc le SDR et le HDR des seuls modèles qui déclarent les deux.

| Diagonale      | SDR   | HDR   | HDR / SDR |
| -------------- | ----- | ----- | --------- |
| 30 à 34 pouces | 27 W  | 42 W  | 1,41      |
| 40 à 44 pouces | 51 W  | 73 W  | 1,51      |
| 55 à 59 pouces | 77 W  | 123 W | 1,53      |
| 65 à 69 pouces | 100 W | 159 W | 1,64      |
| 75 à 79 pouces | 126 W | 220 W | 1,73      |
| 85 à 89 pouces | 150 W | 300 W | 2,08      |

_Médianes de la puissance déclarée, modèles avec HDR. Source : EPREL, lecture Nudger du 29 et 30/12/2026._

Plus l'écran est grand, plus le HDR coûte cher en puissance : la médiane du rapport passe de 1,41 à 2,08. Le détail de chaque tranche est dans le fichier CSV, avec les 10e et 90e centiles.

![Barres groupées : la puissance médiane déclarée passe de 27 W en SDR et 42 W en HDR (30 à 34 pouces) à 150 W et 300 W (85 à 89 pouces).](/images/blog/etiquette-energie-televiseurs-consommation-declaree/puissance-par-diagonale.webp)

_Puissance déclarée en watts, médiane par tranche de diagonale. Source : EPREL, 29 et 30/12/2026._

## Combien cela coûte-t-il par an ?

Nous avons converti ces watts en euros avec trois hypothèses écrites. Durée : 3 h par jour, soit 1 095 h par an. Prix : 0,2001 € le kWh TTC, tarif réglementé Base à 3 et 6 kVA en vigueur depuis le 01/08/2026 (CRE). Usage : toujours en SDR, ou toujours en HDR.

Ce sont deux bornes, pas une prévision : personne ne regarde du HDR en continu. La durée de 3 h est un scénario. Médiamétrie mesure 4 h 14 par jour de vidéo en 2025, tous écrans confondus, ce qui n'est pas la télévision seule.

| Diagonale      | SDR par an | HDR par an | Écart  |
| -------------- | ---------- | ---------- | ------ |
| 30 à 34 pouces | 5,9 €      | 9,2 €      | 3,3 €  |
| 40 à 44 pouces | 11,2 €     | 16,0 €     | 4,8 €  |
| 55 à 59 pouces | 16,9 €     | 27,0 €     | 10,1 € |
| 65 à 69 pouces | 21,9 €     | 34,8 €     | 12,9 € |
| 75 à 79 pouces | 27,6 €     | 48,2 €     | 20,6 € |
| 85 à 89 pouces | 32,9 €     | 65,7 €     | 32,9 € |

_Calcul : puissance médiane x 1,095 kWh par watt et par an (3 h par jour) x 0,2001 €. Tarif relevé le 29/12/2026._

Lecture : le passage de 55 à 85 pouces double presque la facture en SDR (16,9 € à 32,9 €) et la fait plus que doubler en HDR.

**Pour un 65 pouces, l'écart entre un usage 100 % SDR et 100 % HDR est d'environ 13 € par an.**

Cela reste modeste face au prix d'achat d'un téléviseur. L'étiquette sert surtout à comparer deux modèles de même taille, ou à mesurer ce que coûte un écran de plus.

![Barres groupées : de 5,9 € (SDR) et 9,2 € (HDR) par an pour 30 à 34 pouces à 32,9 € et 65,7 € pour 85 à 89 pouces.](/images/blog/etiquette-energie-televiseurs-consommation-declaree/cout-annuel.webp)

_Coût annuel à 3 h par jour et 0,2001 € le kWh. Source : EPREL, CRE._

## Que dit la classe énergie des téléviseurs ?

Sur les 35 457 lignes, la classe SDR se répartit ainsi : F 33,8 %, G 31,3 %, E 31,1 %, D 3,0 %, C 0,5 %, B et A 0,2 % chacune. L'échelle a été resserrée en 2021 : une classe E ou F n'est donc pas un mauvais téléviseur, c'est la norme du marché.

Pour comparer deux modèles, regardez d'abord les watts à diagonale égale. Notre guide sur la [taille de téléviseur](/blog/quelle-taille-de-tv-choisir-pour-son-salon) aide à choisir la diagonale selon la pièce.

## Limites de cette étude

- Ce sont des puissances déclarées, mesurées par les fabricants selon la norme, pas à l'usage.
- 223 modèles (0,6 %) aux valeurs aberrantes sont exclus des médianes : diagonale hors 10 à 120 pouces, puissance sous 5 W, rapport HDR/SDR hors de 0,5 à 5, pouces et centimètres incohérents de plus de 2 pouces (76 modèles). Ces seuils sont les nôtres.
- Les lignes d'EPREL n'ont pas toutes été exportées à la même date : 21 732 modèles datent de mars 2026, 1 523 de décembre 2026.
- Le rapport HDR/SDR dépend de la base : 1,56 sur tous les modèles, 1,40 avec une ligne par combinaison technique, 1,71 sur les modèles lancés depuis 2023.
- Les durées d'usage sont des scénarios. Nous ne connaissons pas la part de HDR réellement regardée.

## Télécharger les données et refaire le calcul

Le tableau complet par diagonale (CSV) et la liste des 35 457 lignes sont téléchargeables ci-dessous. La méthode pour tout recalculer est décrite dans la page.

[Télécharger le tableau par diagonale (CSV)](/data/etiquette-energie-televiseurs/eprel-tv-diagonales.csv)

[Télécharger les 35 457 lignes (CSV zippé)](/data/etiquette-energie-televiseurs/eprel-tv.csv.zip)

Pour aller plus loin, nos articles sur la [veille des téléviseurs](/blog/la-consommation-electrique-en-veille-d-un-televiseur) et sur leur [impact écologique](/blog/impact-ecologique-des-televiseurs).

Écrit par l'équipe Nudger, avec l'aide d'une IA, à partir des données EPREL lues le 30/12/2026.
