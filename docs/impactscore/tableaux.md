# Tableaux de la méthode ImpactScore

La méthode en vigueur (version 2), catégorie par catégorie. Chaque tableau est écrit depuis la configuration du dépôt
(`verticals/src/main/resources`) : un tableau ne se corrige pas à la main, il se régénère. Le texte hors des tableaux
s'écrit à la main. Une valeur changée ici arrive en production avec la release suivante. Le calcul complet est décrit
dans [v2-design.md](v2-design.md), les décisions dans [decisions.md](decisions.md).

## Lire les tableaux

- **Poids** : la part de chaque critère dans la note, sur 100 %. Quand un critère n'est pas connu pour un produit, son
  poids est réparti sur les critères connus, en proportion de leurs poids.
- **Échelles** : la conversion d'une valeur en note de critère. Une valeur au-delà d'une borne reçoit la note de cette
  borne. Quand le sens est "plus bas = mieux", la borne basse reçoit la meilleure note. Les bornes "de la catégorie"
  sont recalculées à chaque calcul des notes, sur les produits de la catégorie qui ont une offre et ne sont pas exclus.
  Si ces deux bornes sont égales, chaque produit reçoit le milieu de l'échelle. Avec les centiles, cela arrive aussi
  quand quelques produits ont une autre valeur.
- **Classes et tables de valeurs** : le nombre retenu pour une donnée qui n'est pas un nombre, comme une classe
  énergétique ou un fluide frigorigène. L'échelle s'applique ensuite à ce nombre (unité "points" pour une classe).
- **Seuils et périmètre** : ce qu'il faut pour qu'un produit soit noté. La marque et le modèle sont toujours exigés. Une
  référence de modèle peut compter deux fois quand elle s'écrit de deux façons.
- **Sources** : d'où vient chaque donnée, et comment une valeur est choisie quand les sources ne sont pas d'accord.
  Là où "le premier rang l'emporte", la valeur donnée par le plus de sources départage deux valeurs de même rang. Pour
  le poids, une lecture est plus sûre quand elle est plausible pour la catégorie et que son unité est écrite. Le rang ne
  dit pas qu'une source couvre la catégorie. Une source listée peut être éteinte par un autre réglage : la lecture des
  sites des fabricants s'active marque par marque.
- **Valeurs écartées** : une source dont la valeur sort de ces bornes ne compte pas ; sans autre source, la donnée
  n'est ni affichée ni notée. Une donnée absente du tableau n'a pas de borne, et un minimum ou un maximum vide veut
  dire qu'il n'y en a pas de ce côté.
- **Valeurs signalées** : un contrôle des produits notés, après le calcul des notes. Une valeur hors de ces bornes lève
  une alerte interne, mais elle compte quand même dans la note. Les cases vides se lisent comme ci-dessus : sans
  minimum ni maximum, seule la source est contrôlée. "Source officielle attendue" : l'alerte est levée seulement si
  une valeur d'EPREL ou d'un registre existe pour le produit et n'a pas été retenue. Un produit sans valeur officielle
  n'est pas signalé.
- **Critères calculés** : les critères tirés d'une ou de plusieurs autres données.

## Régénérer

Depuis la racine du dépôt :

```bash
mvn --offline -pl verticals -am test -Dtest=ImpactScoreTablesTest -Dsurefire.failIfNoSpecifiedTests=false -Dimpactscore.tables.write=true
```

Sans `-Dimpactscore.tables.write=true`, la même commande compare le document et la configuration. La CI le fait à chaque
PR.

## Téléviseurs

### Téléviseurs : poids

<!-- impactscore:poids tv -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Classe énergétique (SDR) | `CLASSE_ENERGY_SDR` | 16,86747 % | plus haut = mieux |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | `REPAIRABILITY_OR_DURABILITY_INDEX` | 16,86747 % | plus haut = mieux |
| Disponibilité pièces détachées | `MINAVAILABILITYSPAREPARTSYEARS` | 9,63855 % | plus haut = mieux |
| Consommation électrique (SDR) | `POWER_CONSUMPTION_SDR` | 9,63855 % | plus bas = mieux |
| Consommation électrique par surface d'écran (SDR) | `POWER_DENSITY_SDR` | 9,63855 % | plus bas = mieux |
| Mises à jour logicielles | `MINAVAILABILITYSOFTWAREUPDATESYEARS` | 8,43373 % | plus haut = mieux |
| Garantie | `WARRANTY` | 8,43373 % | plus haut = mieux |
| Support garanti | `MINGUARANTEEDSUPPORTYEARS` | 6,0241 % | plus haut = mieux |
| Consommation électrique (veille réseau) | `POWER_CONSUMPTION_STANDBY_NETWORKD` | 6,0241 % | plus bas = mieux |
| Classe énergétique (HDR) | `CLASSE_ENERGY_HDR` | 4,81928 % | plus haut = mieux |
| Consommation électrique (arrêt) | `POWER_CONSUMPTION_OFF` | 3,61446 % | plus bas = mieux |

<!-- /impactscore -->

### Téléviseurs : échelles

<!-- impactscore:echelles tv -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Classe énergétique (SDR) | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | bornes fixes | 0 à 10 | sur 10 | plus haut = mieux | 0 à 5 |
| Disponibilité pièces détachées | bornes observées | minimum et maximum de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Consommation électrique (SDR) | centiles | centiles 2 et 98 de la catégorie | W | plus bas = mieux | 0 à 5 |
| Consommation électrique par surface d'écran (SDR) | centiles | centiles 2 et 98 de la catégorie | W/dm² | plus bas = mieux | 0 à 5 |
| Mises à jour logicielles | bornes observées | minimum et maximum de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Garantie | écart-type | moyenne ± 2 écarts-types de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Support garanti | bornes observées | minimum et maximum de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Consommation électrique (veille réseau) | bornes fixes | 0 à 2 | W | plus bas = mieux | 0 à 5 |
| Classe énergétique (HDR) | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Consommation électrique (arrêt) | bornes fixes | 0 à 1 | W | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Téléviseurs : classes et tables de valeurs

<!-- impactscore:classes tv -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique (SDR) | Classe énergétique (SDR) | A = 100, B = 85, C = 70, D = 55, E = 40, F = 25, G = 10 |
| Classe énergétique (HDR) | Classe énergétique (HDR) | A = 100, B = 85, C = 70, D = 55, E = 40, F = 25, G = 10 |

<!-- /impactscore -->

### Téléviseurs : seuils et périmètre

<!-- impactscore:seuils tv -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `b13cdda3` |
| Part connue minimale, en poids des critères | 50 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | oui |
| Caractéristiques exigées | Diagonale (en pouces) |
| Catégories EPREL exclues | `MONITOR`, `OTHER`, `PROFESSIONAL_DISPLAY`, `SIGNAGE` |
| Références de modèles exclues | 194 |

<!-- /impactscore -->

### Téléviseurs : sources

<!-- impactscore:sources tv -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Classe énergétique (SDR) | Classe énergétique (SDR) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | Indice de durabilité | registre `fr-indice-durabilite`, site du fabricant, toute autre source | le premier rang l'emporte |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | Indice de réparabilité | registre `fr-indice-reparabilite`, EPREL, site du fabricant, toute autre source (non lues : Icecat) | le premier rang l'emporte |
| Disponibilité pièces détachées | Disponibilité des pièces détachées | registre `fr-indice-durabilite`, registre `fr-indice-reparabilite`, EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation électrique (SDR) | Consommation électrique (SDR) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation électrique par surface d'écran (SDR) | Consommation électrique (SDR) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation électrique par surface d'écran (SDR) | Diagonale (en pouces) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Mises à jour logicielles | Disponibilité des mises à jour logicielles | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Garantie | Durée de garantie | EPREL, site du fabricant, Icecat, toute autre source | la durée la plus longue l'emporte, quel que soit le rang ; en dernier recours seulement : Icecat, jusqu'à 5 ans |
| Support garanti | Durée garantie du support | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation électrique (veille réseau) | Consommation électrique (arrêt/veille/réseau) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Classe énergétique (HDR) | Classe énergétique (HDR) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation électrique (arrêt) | Consommation électrique (arrêt/veille) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |

<!-- /impactscore -->

### Téléviseurs : valeurs écartées

<!-- impactscore:bornes-ecart tv -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Diagonale (en pouces) | 1 | 120 | pouces |  |
| Durée de garantie | 0,5 | 10 | an(s) | valeur EPREL de 5 ans ou plus écartée si elle égale la durée de support, de mises à jour ou de pièces |
| Durée garantie du support | 0 | 12 | an(s) |  |
| Consommation électrique (arrêt/veille/réseau) |  |  | W | écartée si elle ne dépasse pas : Consommation en veille |
| Consommation électrique (arrêt/veille) | 0 | 3 | W |  |

<!-- /impactscore -->

### Téléviseurs : valeurs signalées

<!-- impactscore:bornes-alerte tv -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Classe énergétique (SDR) |  |  |  | oui |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | 0 | 10 | sur 10 | non |
| Disponibilité pièces détachées |  |  | an(s) | oui |
| Consommation électrique (SDR) | 3 | 600 | W | oui |
| Consommation électrique par surface d'écran (SDR) | 0,1 | 5 | W/dm² | non |
| Mises à jour logicielles |  |  | an(s) | oui |
| Support garanti |  |  | an(s) | oui |
| Consommation électrique (veille réseau) | 0 | 10 | W | oui |
| Classe énergétique (HDR) |  |  |  | oui |
| Consommation électrique (arrêt) | 0 | 3 | W | oui |

<!-- /impactscore -->

### Téléviseurs : critères calculés

<!-- impactscore:calcules tv -->

| Critère | Données lues | Calcul |
| --- | --- | --- |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | Indice de durabilité, Indice de réparabilité | première donnée connue, dans cet ordre, jamais une moyenne |
| Consommation électrique par surface d'écran (SDR) | Consommation électrique (SDR), Diagonale (en pouces) | première donnée divisée par la surface de l'écran en dm², tirée de la diagonale au format 16:9 |

<!-- /impactscore -->

## Smartphones

### Smartphones : poids

<!-- impactscore:poids smartphones -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Indice de réparabilité européen (sur 5) | `EU_REPAIRABILITY_INDEX` | 50 % | plus haut = mieux |
| Garantie | `WARRANTY` | 25 % | plus haut = mieux |
| Classe énergétique | `CLASSE_ENERGY` | 16,66667 % | plus haut = mieux |
| Poids de l'objet | `WEIGHT` | 8,33333 % | plus bas = mieux |

<!-- /impactscore -->

### Smartphones : échelles

<!-- impactscore:echelles smartphones -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Indice de réparabilité européen (sur 5) | bornes fixes | 1 à 5 | sur 5 | plus haut = mieux | 0 à 5 |
| Garantie | écart-type | moyenne ± 2 écarts-types de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Classe énergétique | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Poids de l'objet | bornes observées | minimum et maximum de la catégorie | kg | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Smartphones : classes et tables de valeurs

<!-- impactscore:classes smartphones -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique | Classe énergétique | A = 100, B = 85, C = 70, D = 55, E = 40, F = 25, G = 10 |

<!-- /impactscore -->

### Smartphones : seuils et périmètre

<!-- impactscore:seuils smartphones -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `fc1d7d90` |
| Part connue minimale, en poids des critères | 50 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | oui |
| Caractéristiques exigées | aucune |
| Catégories EPREL exclues | aucune |
| Références de modèles exclues | 0 |

<!-- /impactscore -->

### Smartphones : sources

<!-- impactscore:sources smartphones -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Indice de réparabilité européen (sur 5) | Indice de réparabilité européen | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Garantie | Durée de garantie | EPREL, site du fabricant, Icecat, toute autre source | EPREL seul s'il donne une durée, sinon la durée la plus longue ; en dernier recours seulement : Icecat, jusqu'à 5 ans |
| Classe énergétique | Classe énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Poids de l'objet | Poids | EPREL, site du fabricant, Icecat, toute autre source (non lues : 1 autre source) | la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du fabricant donne une valeur, le rang passe en premier |

<!-- /impactscore -->

### Smartphones : valeurs écartées

<!-- impactscore:bornes-ecart smartphones -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Durée de garantie | 0,5 | 10 | an(s) | valeur EPREL écartée sous 12 mois |
| Poids | 0,08 | 0,6 | kg |  |

<!-- /impactscore -->

### Smartphones : valeurs signalées

<!-- impactscore:bornes-alerte smartphones -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Indice de réparabilité européen (sur 5) |  |  | sur 5 | oui |
| Classe énergétique |  |  |  | oui |

<!-- /impactscore -->

### Smartphones : critères calculés

<!-- impactscore:calcules smartphones -->

Sans objet dans cette catégorie.

<!-- /impactscore -->

## Réfrigérateurs

### Réfrigérateurs : poids

<!-- impactscore:poids refrigerator -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Classe énergétique | `CLASSE_ENERGY` | 64,70588 % | plus haut = mieux |
| Garantie | `WARRANTY` | 14,11765 % | plus haut = mieux |
| Niveau sonore | `NOISE_LEVEL` | 11,76471 % | plus bas = mieux |
| Poids de l'objet | `WEIGHT` | 9,41176 % | plus bas = mieux |

<!-- /impactscore -->

### Réfrigérateurs : échelles

<!-- impactscore:echelles refrigerator -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Classe énergétique | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Garantie | écart-type | moyenne ± 2 écarts-types de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Niveau sonore | bornes observées | minimum et maximum de la catégorie | dB | plus bas = mieux | 0 à 5 |
| Poids de l'objet | bornes observées | minimum et maximum de la catégorie | kg | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Réfrigérateurs : classes et tables de valeurs

<!-- impactscore:classes refrigerator -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique | Classe énergétique | A = 100, B = 85, C = 70, D = 55, E = 40, F = 25, G = 10 |

<!-- /impactscore -->

### Réfrigérateurs : seuils et périmètre

<!-- impactscore:seuils refrigerator -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `11f13b05` |
| Part connue minimale, en poids des critères | 70 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | non, mais sans elle un produit n'entre que s'il atteint les deux minimums ci-dessus |
| Caractéristiques exigées | Classe énergétique |
| Catégories EPREL exclues | aucune |
| Références de modèles exclues | 0 |

<!-- /impactscore -->

### Réfrigérateurs : sources

<!-- impactscore:sources refrigerator -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Classe énergétique | Classe énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Garantie | Durée de garantie | EPREL, site du fabricant, Icecat, toute autre source | la durée la plus longue l'emporte, quel que soit le rang ; en dernier recours seulement : Icecat, jusqu'à 5 ans |
| Niveau sonore | Niveau sonore | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Poids de l'objet | Poids | EPREL, site du fabricant, Icecat, toute autre source | la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du fabricant donne une valeur, le rang passe en premier |

<!-- /impactscore -->

### Réfrigérateurs : valeurs écartées

<!-- impactscore:bornes-ecart refrigerator -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Durée de garantie | 0,5 | 10 | an(s) |  |
| Poids | 10 | 250 | kg |  |

<!-- /impactscore -->

### Réfrigérateurs : valeurs signalées

<!-- impactscore:bornes-alerte refrigerator -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Classe énergétique |  |  |  | oui |
| Niveau sonore |  |  | dB | oui |

<!-- /impactscore -->

### Réfrigérateurs : critères calculés

<!-- impactscore:calcules refrigerator -->

Sans objet dans cette catégorie.

<!-- /impactscore -->

## Congélateurs

### Congélateurs : poids

<!-- impactscore:poids freezer -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Consommation annuelle d'énergie | `ENERGY_CONSUMPTION_ANNUAL` | 47,05882 % | plus bas = mieux |
| Classe énergétique | `CLASSE_ENERGY` | 17,64706 % | plus haut = mieux |
| Garantie | `WARRANTY` | 14,11765 % | plus haut = mieux |
| Niveau sonore | `NOISE_LEVEL` | 11,76471 % | plus bas = mieux |
| Poids de l'objet | `WEIGHT` | 9,41176 % | plus bas = mieux |

<!-- /impactscore -->

### Congélateurs : échelles

<!-- impactscore:echelles freezer -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Consommation annuelle d'énergie | bornes observées | minimum et maximum de la catégorie | kWh/an | plus bas = mieux | 0 à 5 |
| Classe énergétique | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Garantie | écart-type | moyenne ± 2 écarts-types de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Niveau sonore | bornes observées | minimum et maximum de la catégorie | dB | plus bas = mieux | 0 à 5 |
| Poids de l'objet | bornes observées | minimum et maximum de la catégorie | kg | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Congélateurs : classes et tables de valeurs

<!-- impactscore:classes freezer -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique | Classe énergétique | A = 100, B = 85, C = 70, D = 55, E = 40, F = 25, G = 10 |

<!-- /impactscore -->

### Congélateurs : seuils et périmètre

<!-- impactscore:seuils freezer -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `e8ea9bf6` |
| Part connue minimale, en poids des critères | 50 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | oui |
| Caractéristiques exigées | Classe énergétique |
| Catégories EPREL exclues | aucune |
| Références de modèles exclues | 0 |

<!-- /impactscore -->

### Congélateurs : sources

<!-- impactscore:sources freezer -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Consommation annuelle d'énergie | Consommation d'énergie annuelle | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Classe énergétique | Classe énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Garantie | Durée de garantie | EPREL, site du fabricant, Icecat, toute autre source | la durée la plus longue l'emporte, quel que soit le rang ; en dernier recours seulement : Icecat, jusqu'à 5 ans |
| Niveau sonore | Niveau sonore | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Poids de l'objet | Poids | EPREL, site du fabricant, Icecat, toute autre source | la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du fabricant donne une valeur, le rang passe en premier |

<!-- /impactscore -->

### Congélateurs : valeurs écartées

<!-- impactscore:bornes-ecart freezer -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Durée de garantie | 0,5 | 10 | an(s) |  |
| Poids | 10 | 160 | kg |  |

<!-- /impactscore -->

### Congélateurs : valeurs signalées

<!-- impactscore:bornes-alerte freezer -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Consommation annuelle d'énergie | 30 | 1000 | kWh/an | oui |
| Classe énergétique |  |  |  | oui |
| Niveau sonore |  |  | dB | oui |

<!-- /impactscore -->

### Congélateurs : critères calculés

<!-- impactscore:calcules freezer -->

Sans objet dans cette catégorie.

<!-- /impactscore -->

## Caves à vin

### Caves à vin : poids

<!-- impactscore:poids wine-cooler -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Classe énergétique | `CLASSE_ENERGY` | 35,29412 % | plus haut = mieux |
| Consommation annuelle d'énergie | `ENERGY_CONSUMPTION_ANNUAL` | 29,41176 % | plus bas = mieux |
| Garantie | `WARRANTY` | 14,11765 % | plus haut = mieux |
| Niveau sonore | `NOISE_LEVEL` | 11,76471 % | plus bas = mieux |
| Poids de l'objet | `WEIGHT` | 9,41176 % | plus bas = mieux |

<!-- /impactscore -->

### Caves à vin : échelles

<!-- impactscore:echelles wine-cooler -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Classe énergétique | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Consommation annuelle d'énergie | bornes observées | minimum et maximum de la catégorie | kWh/an | plus bas = mieux | 0 à 5 |
| Garantie | écart-type | moyenne ± 2 écarts-types de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Niveau sonore | bornes observées | minimum et maximum de la catégorie | dB | plus bas = mieux | 0 à 5 |
| Poids de l'objet | bornes observées | minimum et maximum de la catégorie | kg | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Caves à vin : classes et tables de valeurs

<!-- impactscore:classes wine-cooler -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique | Classe énergétique | A = 100, B = 85, C = 70, D = 55, E = 40, F = 25, G = 10 |

<!-- /impactscore -->

### Caves à vin : seuils et périmètre

<!-- impactscore:seuils wine-cooler -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `97877a17` |
| Part connue minimale, en poids des critères | 50 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | oui |
| Caractéristiques exigées | aucune |
| Catégories EPREL exclues | aucune |
| Références de modèles exclues | 0 |

<!-- /impactscore -->

### Caves à vin : sources

<!-- impactscore:sources wine-cooler -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Classe énergétique | Classe énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation annuelle d'énergie | Consommation d'énergie annuelle | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Garantie | Durée de garantie | EPREL, site du fabricant, Icecat, toute autre source | la durée la plus longue l'emporte, quel que soit le rang ; en dernier recours seulement : Icecat, jusqu'à 5 ans |
| Niveau sonore | Niveau sonore | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Poids de l'objet | Poids | EPREL, site du fabricant, Icecat, toute autre source | la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du fabricant donne une valeur, le rang passe en premier |

<!-- /impactscore -->

### Caves à vin : valeurs écartées

<!-- impactscore:bornes-ecart wine-cooler -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Durée de garantie | 0,5 | 10 | an(s) |  |
| Poids | 5 | 200 | kg |  |

<!-- /impactscore -->

### Caves à vin : valeurs signalées

<!-- impactscore:bornes-alerte wine-cooler -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Classe énergétique |  |  |  | oui |
| Consommation annuelle d'énergie | 30 | 1000 | kWh/an | oui |
| Niveau sonore |  |  | dB | oui |

<!-- /impactscore -->

### Caves à vin : critères calculés

<!-- impactscore:calcules wine-cooler -->

Sans objet dans cette catégorie.

<!-- /impactscore -->

## Lave-vaisselles

### Lave-vaisselles : poids

<!-- impactscore:poids dishwasher -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Indice d'efficacité énergétique | `ENERGY_EFFICIENCY_INDEX` | 38,63636 % | plus bas = mieux |
| Consommation d'eau | `WATER_CONSUMPTION` | 18,18182 % | plus bas = mieux |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | `REPAIRABILITY_OR_DURABILITY_INDEX` | 13,63636 % | plus haut = mieux |
| Garantie | `WARRANTY` | 11,36364 % | plus haut = mieux |
| Classe énergétique | `CLASSE_ENERGY` | 6,81818 % | plus haut = mieux |
| Niveau sonore | `NOISE_LEVEL` | 5,68182 % | plus bas = mieux |
| Poids de l'objet | `WEIGHT` | 3,40909 % | plus bas = mieux |
| Consommation électrique (arrêt) | `POWER_CONSUMPTION_OFF` | 1,13636 % | plus bas = mieux |
| Consommation électrique (mode veille) | `POWER_CONSUMPTION_STANDBY` | 1,13636 % | plus bas = mieux |

<!-- /impactscore -->

### Lave-vaisselles : échelles

<!-- impactscore:echelles dishwasher -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Indice d'efficacité énergétique | centiles | centiles 2 et 98 de la catégorie |  | plus bas = mieux | 0 à 5 |
| Consommation d'eau | centiles | centiles 2 et 98 de la catégorie | L/cycle | plus bas = mieux | 0 à 5 |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | bornes fixes | 0 à 10 | sur 10 | plus haut = mieux | 0 à 5 |
| Garantie | écart-type | moyenne ± 2 écarts-types de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Classe énergétique | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Niveau sonore | bornes observées | minimum et maximum de la catégorie | dB | plus bas = mieux | 0 à 5 |
| Poids de l'objet | bornes observées | minimum et maximum de la catégorie | kg | plus bas = mieux | 0 à 5 |
| Consommation électrique (arrêt) | bornes fixes | 0 à 1 | W | plus bas = mieux | 0 à 5 |
| Consommation électrique (mode veille) | bornes fixes | 0 à 1 | W | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Lave-vaisselles : classes et tables de valeurs

<!-- impactscore:classes dishwasher -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique | Classe énergétique | A = 100, B = 85, C = 70, D = 55, E = 40, F = 25, G = 10 |

<!-- /impactscore -->

### Lave-vaisselles : seuils et périmètre

<!-- impactscore:seuils dishwasher -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `609e73ed` |
| Part connue minimale, en poids des critères | 60 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | oui |
| Caractéristiques exigées | aucune |
| Catégories EPREL exclues | aucune |
| Références de modèles exclues | 0 |

<!-- /impactscore -->

### Lave-vaisselles : sources

<!-- impactscore:sources dishwasher -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Indice d'efficacité énergétique | Indice d'efficacité énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation d'eau | Consommation d'eau par cycle | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | Indice de réparabilité | registre `fr-indice-reparabilite`, EPREL, site du fabricant, toute autre source (non lues : Icecat) | le premier rang l'emporte |
| Garantie | Durée de garantie | EPREL, site du fabricant, Icecat, toute autre source | la durée la plus longue l'emporte, quel que soit le rang ; en dernier recours seulement : Icecat, jusqu'à 5 ans |
| Classe énergétique | Classe énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Niveau sonore | Niveau sonore | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Poids de l'objet | Poids | EPREL, site du fabricant, Icecat, toute autre source | la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du fabricant donne une valeur, le rang passe en premier |
| Consommation électrique (arrêt) | Consommation électrique (arrêt/veille) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation électrique (mode veille) | Consommation en veille | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |

<!-- /impactscore -->

### Lave-vaisselles : valeurs écartées

<!-- impactscore:bornes-ecart dishwasher -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Consommation d'eau par cycle | 2,5 | 25 | L/cycle |  |
| Durée de garantie | 0,5 | 10 | an(s) |  |
| Poids | 15 | 80 | kg |  |

<!-- /impactscore -->

### Lave-vaisselles : valeurs signalées

<!-- impactscore:bornes-alerte dishwasher -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Indice d'efficacité énergétique | 15 | 120 |  | oui |
| Consommation d'eau | 2,5 | 25 | L/cycle | oui |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | 0 | 10 | sur 10 | oui |
| Classe énergétique |  |  |  | oui |
| Niveau sonore |  |  | dB | oui |
| Consommation électrique (arrêt) | 0 | 3 | W | oui |
| Consommation électrique (mode veille) | 0 | 5 | W | oui |

<!-- /impactscore -->

### Lave-vaisselles : critères calculés

<!-- impactscore:calcules dishwasher -->

| Critère | Données lues | Calcul |
| --- | --- | --- |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | Indice de réparabilité | première donnée connue, dans cet ordre, jamais une moyenne |

<!-- /impactscore -->

## Machines à laver

### Machines à laver : poids

<!-- impactscore:poids washing-machine -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Indice d'efficacité énergétique | `ENERGY_EFFICIENCY_INDEX` | 25 % | plus bas = mieux |
| Classe énergétique | `CLASSE_ENERGY` | 20,45455 % | plus haut = mieux |
| Consommation d'eau | `WATER_CONSUMPTION` | 20,45455 % | plus bas = mieux |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | `REPAIRABILITY_OR_DURABILITY_INDEX` | 13,63636 % | plus haut = mieux |
| Garantie | `WARRANTY` | 11,36364 % | plus haut = mieux |
| Niveau sonore | `NOISE_LEVEL` | 3,40909 % | plus bas = mieux |
| Poids de l'objet | `WEIGHT` | 3,40909 % | plus bas = mieux |
| Consommation électrique (arrêt) | `POWER_CONSUMPTION_OFF` | 2,27273 % | plus bas = mieux |

<!-- /impactscore -->

### Machines à laver : échelles

<!-- impactscore:echelles washing-machine -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Indice d'efficacité énergétique | centiles | centiles 2 et 98 de la catégorie |  | plus bas = mieux | 0 à 5 |
| Classe énergétique | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Consommation d'eau | centiles | centiles 2 et 98 de la catégorie | L/cycle | plus bas = mieux | 0 à 5 |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | bornes fixes | 0 à 10 | sur 10 | plus haut = mieux | 0 à 5 |
| Garantie | écart-type | moyenne ± 2 écarts-types de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Niveau sonore | bornes observées | minimum et maximum de la catégorie | dB | plus bas = mieux | 0 à 5 |
| Poids de l'objet | bornes observées | minimum et maximum de la catégorie | kg | plus bas = mieux | 0 à 5 |
| Consommation électrique (arrêt) | bornes fixes | 0 à 1 | W | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Machines à laver : classes et tables de valeurs

<!-- impactscore:classes washing-machine -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique | Classe énergétique | A = 100, B = 85, C = 70, D = 55, E = 40, F = 25, G = 10 |

<!-- /impactscore -->

### Machines à laver : seuils et périmètre

<!-- impactscore:seuils washing-machine -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `e423dc13` |
| Part connue minimale, en poids des critères | 40 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | oui |
| Caractéristiques exigées | aucune |
| Catégories EPREL exclues | aucune |
| Références de modèles exclues | 0 |

<!-- /impactscore -->

### Machines à laver : sources

<!-- impactscore:sources washing-machine -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Indice d'efficacité énergétique | Indice d'efficacité énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Classe énergétique | Classe énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation d'eau | Consommation d'eau par cycle | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | Indice de durabilité | registre `fr-indice-durabilite`, site du fabricant, toute autre source | le premier rang l'emporte |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | Indice de réparabilité | registre `fr-indice-reparabilite`, EPREL, site du fabricant, toute autre source (non lues : Icecat) | le premier rang l'emporte |
| Garantie | Durée de garantie | EPREL, site du fabricant, Icecat, toute autre source | la durée la plus longue l'emporte, quel que soit le rang ; en dernier recours seulement : Icecat, jusqu'à 5 ans |
| Niveau sonore | Niveau sonore | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Poids de l'objet | Poids | EPREL, site du fabricant, Icecat, toute autre source | la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du fabricant donne une valeur, le rang passe en premier |
| Consommation électrique (arrêt) | Consommation électrique (arrêt/veille) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |

<!-- /impactscore -->

### Machines à laver : valeurs écartées

<!-- impactscore:bornes-ecart washing-machine -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Indice d'efficacité énergétique | 15 | 150 |  |  |
| Consommation d'eau par cycle | 15 | 100 | L/cycle |  |
| Durée de garantie | 0,5 | 10 | an(s) |  |
| Poids | 20 | 130 | kg |  |
| Consommation électrique (arrêt/veille) | 0 | 3 | W |  |

<!-- /impactscore -->

### Machines à laver : valeurs signalées

<!-- impactscore:bornes-alerte washing-machine -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Indice d'efficacité énergétique | 15 | 150 |  | oui |
| Classe énergétique |  |  |  | oui |
| Consommation d'eau | 15 | 100 | L/cycle | oui |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | 0 | 10 | sur 10 | non |
| Niveau sonore |  |  | dB | oui |
| Consommation électrique (arrêt) | 0 | 3 | W | oui |

<!-- /impactscore -->

### Machines à laver : critères calculés

<!-- impactscore:calcules washing-machine -->

| Critère | Données lues | Calcul |
| --- | --- | --- |
| Indice de réparabilité ou de durabilité (note officielle sur 10) | Indice de durabilité, Indice de réparabilité | première donnée connue, dans cet ordre, jamais une moyenne |

<!-- /impactscore -->

## Fours

### Fours : poids

<!-- impactscore:poids oven -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Consommation d'énergie par cycle (équivalent électrique) | `OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT` | 53,84615 % | plus bas = mieux |
| Classe énergétique | `CLASSE_ENERGY` | 30,76923 % | plus haut = mieux |
| Poids de l'objet | `WEIGHT` | 15,38462 % | plus bas = mieux |

<!-- /impactscore -->

### Fours : échelles

<!-- impactscore:echelles oven -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Consommation d'énergie par cycle (équivalent électrique) | centiles | centiles 2 et 98 de la catégorie | kWh/cycle | plus bas = mieux | 0 à 5 |
| Classe énergétique | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Poids de l'objet | bornes observées | minimum et maximum de la catégorie | kg | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Fours : classes et tables de valeurs

<!-- impactscore:classes oven -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique | Classe énergétique | A+++ = 100, A++ = 85, A+ = 70, A = 55, B = 40, C = 25, D = 10 |

<!-- /impactscore -->

### Fours : seuils et périmètre

<!-- impactscore:seuils oven -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `9e9b23f6` |
| Part connue minimale, en poids des critères | 50 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | oui |
| Caractéristiques exigées | aucune |
| Catégories EPREL exclues | aucune |
| Références de modèles exclues | 0 |

<!-- /impactscore -->

### Fours : sources

<!-- impactscore:sources oven -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Consommation d'énergie par cycle (équivalent électrique) | Consommation d'énergie par cycle | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation d'énergie par cycle (équivalent électrique) | Capacité du four | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation d'énergie par cycle (équivalent électrique) | Énergie | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Classe énergétique | Classe énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Poids de l'objet | Poids | EPREL, site du fabricant, Icecat, toute autre source | la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du fabricant donne une valeur, le rang passe en premier |

<!-- /impactscore -->

### Fours : valeurs écartées

<!-- impactscore:bornes-ecart oven -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Consommation d'énergie par cycle | 0,2 | 3 | kWh/cycle |  |
| Poids | 5 | 100 | kg |  |

<!-- /impactscore -->

### Fours : valeurs signalées

<!-- impactscore:bornes-alerte oven -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Consommation d'énergie par cycle (équivalent électrique) | 0,2 | 3 | kWh/cycle | oui |
| Classe énergétique |  |  |  | oui |

<!-- /impactscore -->

### Fours : critères calculés

<!-- impactscore:calcules oven -->

| Critère | Données lues | Calcul |
| --- | --- | --- |
| Consommation d'énergie par cycle (équivalent électrique) | Consommation d'énergie par cycle, Capacité du four, Énergie | four électrique : consommation lue ; four à gaz : consommation d'une cavité électrique de même volume et de même indice d'efficacité (règlement (UE) 65/2014) ; autre énergie : pas de valeur |

<!-- /impactscore -->

## Climatiseurs

### Climatiseurs : poids

<!-- impactscore:poids air-conditioner -->

| Critère | Clé | Poids | Sens |
| --- | --- | --- | --- |
| Classe énergétique | `CLASSE_ENERGY` | 39,76159 % | plus haut = mieux |
| Consommation électrique (en marche) | `POWER_CONSUMPTION_TYPICAL` | 30,11921 % | plus bas = mieux |
| PRG du réfrigérant | `REFRIGERANT_GWP` | 12,05002 % | plus bas = mieux |
| Garantie | `WARRANTY` | 8,43852 % | plus haut = mieux |
| Consommation électrique (arrêt) | `POWER_CONSUMPTION_OFF` | 4,81533 % | plus bas = mieux |
| Poids de l'objet | `WEIGHT` | 4,81533 % | plus bas = mieux |

<!-- /impactscore -->

### Climatiseurs : échelles

<!-- impactscore:echelles air-conditioner -->

| Critère | Méthode | Bornes | Unité | Sens | Note |
| --- | --- | --- | --- | --- | --- |
| Classe énergétique | bornes fixes | 10 à 100 | points | plus haut = mieux | 0 à 5 |
| Consommation électrique (en marche) | bornes observées | minimum et maximum de la catégorie | W | plus bas = mieux | 0 à 5 |
| PRG du réfrigérant | bornes observées | minimum et maximum de la catégorie |  | plus bas = mieux | 0 à 5 |
| Garantie | écart-type | moyenne ± 2 écarts-types de la catégorie | an(s) | plus haut = mieux | 0 à 5 |
| Consommation électrique (arrêt) | bornes observées | minimum et maximum de la catégorie | W | plus bas = mieux | 0 à 5 |
| Poids de l'objet | bornes observées | minimum et maximum de la catégorie | kg | plus bas = mieux | 0 à 5 |

<!-- /impactscore -->

### Climatiseurs : classes et tables de valeurs

<!-- impactscore:classes air-conditioner -->

| Critère | Donnée lue | Valeur retenue |
| --- | --- | --- |
| Classe énergétique | Classe énergétique | A+++ = 100, A++ = 85, A+ = 70, A = 55, B = 40, C = 25, D = 10 |
| PRG du réfrigérant | Fluide réfrigérant | R290 = 3, R32 = 675, R410A = 2088 |

<!-- /impactscore -->

### Climatiseurs : seuils et périmètre

<!-- impactscore:seuils air-conditioner -->

| Règle | Valeur |
| --- | --- |
| Version de la méthode | 2 |
| Empreinte des poids et des tables de valeurs | `abc28708` |
| Part connue minimale, en poids des critères | 50 % |
| Nombre minimal de critères connus | 2 |
| Fiche EPREL exigée | oui |
| Caractéristiques exigées | aucune |
| Catégories EPREL exclues | aucune |
| Références de modèles exclues | 0 |

<!-- /impactscore -->

### Climatiseurs : sources

<!-- impactscore:sources air-conditioner -->

| Critère | Donnée lue | Sources, par rang | Choix entre les sources |
| --- | --- | --- | --- |
| Classe énergétique | Classe énergétique | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Consommation électrique (en marche) | Consommation électrique (typique/max) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| PRG du réfrigérant | Fluide réfrigérant | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Garantie | Durée de garantie | EPREL, site du fabricant, Icecat, toute autre source | la durée la plus longue l'emporte, quel que soit le rang ; en dernier recours seulement : Icecat, jusqu'à 5 ans |
| Consommation électrique (arrêt) | Consommation électrique (arrêt/veille) | EPREL, site du fabricant, Icecat, toute autre source | le premier rang l'emporte |
| Poids de l'objet | Poids | EPREL, site du fabricant, Icecat, toute autre source | la lecture la plus sûre l'emporte ; à égalité, le rang décide ; si le site du fabricant donne une valeur, le rang passe en premier |

<!-- /impactscore -->

### Climatiseurs : valeurs écartées

<!-- impactscore:bornes-ecart air-conditioner -->

| Donnée lue | Minimum | Maximum | Unité | Autre règle |
| --- | --- | --- | --- | --- |
| Durée de garantie | 0,5 | 10 | an(s) |  |
| Poids | 5 | 120 | kg |  |

<!-- /impactscore -->

### Climatiseurs : valeurs signalées

<!-- impactscore:bornes-alerte air-conditioner -->

| Critère | Minimum | Maximum | Unité | Source officielle attendue |
| --- | --- | --- | --- | --- |
| Classe énergétique |  |  |  | oui |
| Consommation électrique (en marche) | 100 | 5000 | W | oui |
| Consommation électrique (arrêt) | 0 | 3 | W | oui |

<!-- /impactscore -->

### Climatiseurs : critères calculés

<!-- impactscore:calcules air-conditioner -->

| Critère | Données lues | Calcul |
| --- | --- | --- |
| PRG du réfrigérant | Fluide réfrigérant | valeur fixée pour chaque donnée lue (table des classes) ; sans correspondance, pas de valeur |

<!-- /impactscore -->
