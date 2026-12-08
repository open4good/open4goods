# Contraste des textes et puces sur le dégradé de catégorie, par arrêt (GOU-3853)

Généré par `docs/design/outils/contraste-degrade.mjs` depuis `couleurs-roles.json` (formule WCAG 2.x, même calcul que `contraste-roles.mjs`). Seuils : texte 4,5:1 ; grand texte et composant (puce, anneau de focus) 3:1.
Milieu : moyenne sRGB des deux arrêts, arrondie à l'entier par canal (un dégradé CSS en hexadécimal s'interpole en sRGB). Minimum : pire valeur sur un balayage de 101 points du dégradé, avec sa position (0 = début, 100 = fin).
`v0` : maquette `categorie-haut` du 04/12 telle quelle. `v1` : bandeau retenu, correction comprise ; le script sort en code 1 si un couple `v1` passe sous son seuil.

## Clair : #00DE9F → #00A1C2

| Élément | Version | Type (seuil) | Couleur | Début #00DE9F | Milieu #00C0B1 | Fin #00A1C2 | Minimum (position) | Résultat |
|---|---|---|---|---|---|---|---|---|
| Titre h1 (28 à 40 px, 700) | v0 et v1 | grand-texte (3,00) | #002B38 | 8,52 | 6,54 | 4,90 | 4,90 (100) | ok |
| Fil d'Ariane : liens soulignés et page courante (14 px) | v1 | texte (4,50) | #002B38 | 8,52 | 6,54 | 4,90 | 4,90 (100) | ok |
| Ligne de méta (14 px) | v1 | texte (4,50) | #002B38 | 8,52 | 6,54 | 4,90 | 4,90 (100) | ok |
| Intro, sous-titre (15 à 16 px) | v0 et v1 | texte (4,50) | #002B38 | 8,52 | 6,54 | 4,90 | 4,90 (100) | ok |
| Puce v0 : forme de la puce contre le dégradé | v0 | composant (3,00) | #EBFCF7, #EBFAF9, #EBF7FA | 1,66 | 2,13 | 2,79 | 1,66 (0) | **ÉCHEC** |
| Puce v0 : texte de la puce | v0 | texte (4,50) | #004A63 | 9,17 (sur #EBFCF7) | 9,06 (sur #EBFAF9) | 8,90 (sur #EBF7FA) | 8,90 (100) | ok |
| Puce v1 : contour 1 px `text.on-gradient` contre le dégradé | v1 | composant (3,00) | #002B38 | 8,52 | 6,54 | 4,90 | 4,90 (100) | ok |
| Puce v1 : texte `text.primary` sur `surface.card` | v1 | texte (4,50) | #004A63 | 9,72 (sur #FFFFFF) | 9,72 (sur #FFFFFF) | 9,72 (sur #FFFFFF) | 9,72 (0) | ok |
| Puce active v1 : fond `text.on-gradient` contre le dégradé | v1 | composant (3,00) | #002B38 | 8,52 | 6,54 | 4,90 | 4,90 (100) | ok |
| Puce active v1 : texte `surface.card` sur `text.on-gradient` | v1 | texte (4,50) | #FFFFFF | 14,97 (sur #002B38) | 14,97 (sur #002B38) | 14,97 (sur #002B38) | 14,97 (0) | ok |
| Anneau de focus v0 : `focus.ring` contre le dégradé | v0 | composant (3,00) | #006A86 | 3,51 | 2,69 | 2,02 | 2,02 (100) | **ÉCHEC** |
| Anneau de focus v1 : `text.on-gradient` contre le dégradé | v1 | composant (3,00) | #002B38 | 8,52 | 6,54 | 4,90 | 4,90 (100) | ok |
| Carte de sous-catégorie : contour 1 px `text.on-gradient` contre le dégradé | v1 | composant (3,00) | #002B38 | 8,52 | 6,54 | 4,90 | 4,90 (100) | ok |
| Carte de sous-catégorie : titre `text.primary` sur `surface.card` | v1 | texte (4,50) | #004A63 | 9,72 (sur #FFFFFF) | 9,72 (sur #FFFFFF) | 9,72 (sur #FFFFFF) | 9,72 (0) | ok |
| Carte de sous-catégorie : corps `text.secondary` sur `surface.card` | v1 | texte (4,50) | #3B5A65 | 7,40 (sur #FFFFFF) | 7,40 (sur #FFFFFF) | 7,40 (sur #FFFFFF) | 7,40 (0) | ok |
| Carte de sous-catégorie : icône `text.accent` sur `surface.card` | v1 | composant (3,00) | #00785F | 5,45 (sur #FFFFFF) | 5,45 (sur #FFFFFF) | 5,45 (sur #FFFFFF) | 5,45 (0) | ok |

## Sombre A (gris-bleu pétrole) : #00624C → #005670

| Élément | Version | Type (seuil) | Couleur | Début #00624C | Milieu #005C5E | Fin #005670 | Minimum (position) | Résultat |
|---|---|---|---|---|---|---|---|---|
| Titre h1 (28 à 40 px, 700) | v0 et v1 | grand-texte (3,00) | #FFFFFF | 7,36 | 7,80 | 8,19 | 7,36 (2) | ok |
| Fil d'Ariane : liens soulignés et page courante (14 px) | v1 | texte (4,50) | #FFFFFF | 7,36 | 7,80 | 8,19 | 7,36 (2) | ok |
| Ligne de méta (14 px) | v1 | texte (4,50) | #FFFFFF | 7,36 | 7,80 | 8,19 | 7,36 (2) | ok |
| Intro, sous-titre (15 à 16 px) | v0 et v1 | texte (4,50) | #FFFFFF | 7,36 | 7,80 | 8,19 | 7,36 (2) | ok |
| Puce v0 : forme de la puce contre le dégradé | v0 | composant (3,00) | #16232A | 2,18 | 2,06 | 1,96 | 1,96 (96) | **ÉCHEC** |
| Puce v0 : texte de la puce | v0 | texte (4,50) | #E9F0F2 | 13,92 (sur #16232A) | 13,92 (sur #16232A) | 13,92 (sur #16232A) | 13,92 (0) | ok |
| Puce v1 : contour 1 px `text.on-gradient` contre le dégradé | v1 | composant (3,00) | #FFFFFF | 7,36 | 7,80 | 8,19 | 7,36 (2) | ok |
| Puce v1 : texte `text.primary` sur `surface.card` | v1 | texte (4,50) | #E9F0F2 | 13,92 (sur #16232A) | 13,92 (sur #16232A) | 13,92 (sur #16232A) | 13,92 (0) | ok |
| Puce active v1 : fond `text.on-gradient` contre le dégradé | v1 | composant (3,00) | #FFFFFF | 7,36 | 7,80 | 8,19 | 7,36 (2) | ok |
| Puce active v1 : texte `surface.card` sur `text.on-gradient` | v1 | texte (4,50) | #16232A | 16,06 (sur #FFFFFF) | 16,06 (sur #FFFFFF) | 16,06 (sur #FFFFFF) | 16,06 (0) | ok |
| Anneau de focus v0 : `focus.ring` contre le dégradé | v0 | composant (3,00) | #67D2EC | 4,21 | 4,46 | 4,68 | 4,21 (2) | ok |
| Anneau de focus v1 : `text.on-gradient` contre le dégradé | v1 | composant (3,00) | #FFFFFF | 7,36 | 7,80 | 8,19 | 7,36 (2) | ok |
| Carte de sous-catégorie : contour 1 px `text.on-gradient` contre le dégradé | v1 | composant (3,00) | #FFFFFF | 7,36 | 7,80 | 8,19 | 7,36 (2) | ok |
| Carte de sous-catégorie : titre `text.primary` sur `surface.card` | v1 | texte (4,50) | #E9F0F2 | 13,92 (sur #16232A) | 13,92 (sur #16232A) | 13,92 (sur #16232A) | 13,92 (0) | ok |
| Carte de sous-catégorie : corps `text.secondary` sur `surface.card` | v1 | texte (4,50) | #B4C4CA | 8,94 (sur #16232A) | 8,94 (sur #16232A) | 8,94 (sur #16232A) | 8,94 (0) | ok |
| Carte de sous-catégorie : icône `text.accent` sur `surface.card` | v1 | composant (3,00) | #00DE9F | 9,14 (sur #16232A) | 9,14 (sur #16232A) | 9,14 (sur #16232A) | 9,14 (0) | ok |

Couples mesurés : 32 (élément × thème), chacun aux 3 arrêts (96 mesures) et sur 101 points. Sous le seuil : 3 sur 10 en v0, 0 sur 26 en v1.
Le minimum du balayage tombe sur un arrêt d'extrémité, à l'arrondi 8 bits près (positions 2 et 96 en sombre : même valeur que l'arrêt au centième).
