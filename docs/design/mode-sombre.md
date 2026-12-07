# Mode sombre et logo (v0)

> **Proposition v0, non validée ; les choix ouverts sont listés dans GOU-3618 `fondations-v0`.**

Source : lot A de la phase 3 de la DA (GOU-3622). Les rôles de couleur des trois thèmes (clair, sombre A, sombre B) sont dans [`couleurs.md`](couleurs.md) ; maquettes dans [`maquettes/couleurs/`](maquettes/couleurs/).

## 1. Mode sombre (2 variantes) et logo

**Existant** (captures `existant-sombre-*`, prod v1.0.98, préférence système sombre) : logo corail et pêche, en-tête clair, filtres et liste restent clairs, cartes bleu marine : palette générique (#90CAF9) sans lien avec la marque.

| | Sombre A : gris-bleu pétrole | Sombre B : vert-cyan profond |
|---|---|---|
| Teinte | neutre froid dérivé de #004A63 (teinte ≈ 200°, peu saturé) | vert-cyan profond (teinte ≈ 170°) |
| Surfaces page / carte / surélevée | #0F1A1F / #16232A / #1E2D35 | #0A1F1D / #102A27 / #173632 |
| Texte 1 / 2 / 3 | #E9F0F2 / #B4C4CA / #93A7AE | #E6F5F1 / #A9CDC5 / #88AEA6 |
| Action, liens | #00DE9F texte #004A63 ; liens #67D2EC | idem ; liens #72D7EE |
| Note | pastilles fiche v3 sombres, 7,18 à 8,64:1 | idem |

Maquettes `carte-produit.html`, `entete-barre-mobile.html`, `etats.html` (trois thèmes côte à côte) et `categorie-haut.html` (sombre A).

**Recommandation : A.** Les couleurs de marque (bouton, accent, logo) ressortent sur un neutre ; les teintes de note vert / orange / rouge restent lues sans biais (sur B, la surface déjà verte se confond avec la note verte et affaiblit l'écart entre bon et mauvais score) ; aspect plus " expert ". B est plus immédiatement " Nudger " mais plus chargé, et ses contrastes sont un peu plus faibles (`text.tertiary` 5,30 contre 5,54).

**Logo** (`logo-sombre.html` + captures). Contraste minimal entre les arrêts du dégradé et la surface (objet graphique, 3:1 ; un logo est exempté par le WCAG, mesuré ici pour sa lisibilité) :

| Fichier | Clair #FFFFFF | Sombre A en-tête / page | Sombre B en-tête / page | Avis |
|---|---|---|---|---|
| `light/logo.svg` (actuel) | 1,98 | 3,67 / 4,04 | 3,47 / 3,91 | lisible en sombre, mais le vert foncé #008879 éteint le logo |
| `light/logo-inversed.svg` | 1,76 | 5,26 / 5,79 | 4,97 / 5,61 | bonnes couleurs, mais c'est un **miroir** du picto (feuille retournée) : à ne pas employer |
| `dark/logo.svg` et `dark/picto logo variante -sombre.svg` | 1,46 | 6,75 / 7,43 | 6,39 / 7,20 | corail et pêche : hors marque, à retirer |
| **proposé** : forme de `logo.svg`, dégradé #00DE9F → #00A1C2 | 1,76 | **5,26 / 5,79** | 4,97 / 5,61 | recommandé pour le sombre |

Le logo proposé est un fichier à créer au lot de code (même tracé que `light/logo.svg`, dégradé de `logo-inversed.svg`) ; la maquette le génère à la volée.

## 2. Décisions ouvertes

Numérotation de `fondations-v0` : la décision 1 (périmètre du dégradé) est dans [`couleurs.md`](couleurs.md) § 6.

2. **Teinte du mode sombre.** Options : **A** gris-bleu pétrole ; **B** vert-cyan profond. Conséquences : A fait ressortir la marque et garde la note lisible sans biais ; B est plus " marqué " mais la surface verte brouille la note verte. **Recommandation : A.**
3. **Logo en sombre.** Options : **nouveau fichier** (forme actuelle, dégradé #00DE9F → #00A1C2, 5,26:1 sur l'en-tête A) ; **`light/logo.svg` actuel** (3,47 à 4,04:1, plus terne) ; `logo-inversed.svg` (picto en miroir : déconseillé). Conséquences : le nouveau fichier est un asset de plus au lot de code ; les logos corail et pêche sont retirés dans les deux premiers cas. **Recommandation : nouveau fichier.**
4. **Mode sombre automatique.** Aujourd'hui, un système réglé en sombre reçoit d'office le thème sombre, qui laisse des zones claires (fiche, filtres). Options : **garder l'automatique** et livrer le sombre complet en une fois ; **désactiver l'automatique** jusqu'à ce que le sombre couvre toutes les pages (choix manuel seulement). Conséquences : la 1ʳᵉ option demande que le lot de code couvre fiche, liste et filtres avant mise en production ; la 2ᵉ supprime tout de suite le sombre hors marque, au prix d'un réglage à faire par le visiteur. **Recommandation : garder l'automatique, sombre livré complet.**

