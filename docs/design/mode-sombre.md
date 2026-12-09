# Mode sombre et logo (v1)

> **v1 : choix de Goulven du 07/12/2026, à coder au lot Fondations.**

Source : lot A de la phase 3 de la DA (GOU-3622) ; décisions de Goulven du 07/12/2026 (document `decisions` de GOU-3618), reportées par GOU-3853. Les rôles de couleur (clair et sombre A) sont dans [`couleurs.md`](couleurs.md) ; maquettes dans [`maquettes/couleurs/`](maquettes/couleurs/).

## 1. Mode sombre et logo

**Existant** (captures `existant-sombre-*`, prod v1.0.98, préférence système sombre) : logo corail et pêche, en-tête clair, filtres et liste restent clairs, cartes bleu marine : palette générique (#90CAF9) sans lien avec la marque.

**Sombre retenu : A, gris-bleu pétrole (choix 2 A).**

| | Sombre A : gris-bleu pétrole |
|---|---|
| Teinte | neutre froid dérivé de #004A63 (teinte ≈ 200°, peu saturé) |
| Surfaces page / carte / surélevée | #0F1A1F / #16232A / #1E2D35 |
| Texte 1 / 2 / 3 | #E9F0F2 / #B4C4CA / #93A7AE |
| Action, liens | #00DE9F texte #004A63 ; liens #67D2EC |
| Dégradé (accueil, bandeau de catégorie et de sous-catégorie) | #00624C → #005670, texte, contour de puce et anneau de focus #FFFFFF ([`couleurs.md`](couleurs.md) § 4) |
| Note | teintes de la fiche v3 en sombre : 7,18 à 8,64:1 ; pastille du composant de note ([`note-et-score.md`](note-et-score.md) § 5) : 5,50 à 10,64:1 sur les surfaces page, carte et surélevée |

Pourquoi A : les couleurs de marque (bouton, accent, logo) ressortent sur un neutre ; les teintes de note vert / orange / rouge restent lues sans biais ; aspect plus " expert ".

Écarté, pour mémoire : B, vert-cyan profond (surfaces #0A1F1D / #102A27 / #173632, liens #72D7EE) : plus immédiatement " Nudger ", mais la surface verte brouille la note verte, et ses contrastes sont un peu plus faibles (`text.tertiary` 5,30 contre 5,54). Ses valeurs restent dans `couleurs-roles.json`.

Maquettes `carte-produit.html`, `entete-barre-mobile.html`, `etats.html` (clair, sombre A et sombre B écarté, côte à côte) et `categorie-haut.html` (clair et sombre A).

**Logo** (`logo-sombre.html` + captures). Contraste minimal entre les arrêts du dégradé et la surface (objet graphique, 3:1 ; un logo est exempté par le WCAG, mesuré ici pour sa lisibilité) :

| Fichier | Clair #FFFFFF | Sombre A en-tête / page | Sombre B (écarté) en-tête / page | Avis |
|---|---|---|---|---|
| `light/logo.svg` (actuel) | 1,98 | 3,67 / 4,04 | 3,47 / 3,91 | logo du thème clair ; en sombre, le vert foncé #008879 l'éteint |
| `light/logo-inversed.svg` | 1,76 | 5,26 / 5,79 | 4,97 / 5,61 | bonnes couleurs, mais c'est un **miroir** du picto (feuille retournée) : à ne pas employer |
| `dark/logo.svg` et `dark/picto logo variante -sombre.svg` | 1,46 | 6,75 / 7,43 | 6,39 / 7,20 | corail et pêche : hors marque, à retirer |
| **retenu (choix 3)** : forme de `logo.svg`, dégradé #00DE9F → #00A1C2 | 1,76 | **5,26 / 5,79** | 4,97 / 5,61 | logo du thème sombre |

Le logo sombre est un fichier à créer au lot de code (même tracé que `light/logo.svg`, dégradé de `logo-inversed.svg`) ; la maquette le génère à la volée.

## 2. Décisions de Goulven (07/12/2026)

Numérotation du document `fondations-v0` de GOU-3618 : la décision 1 (périmètre du dégradé) est dans [`couleurs.md`](couleurs.md) § 4.

2. **Teinte du mode sombre : A, gris-bleu pétrole.** La marque ressort et la note reste lisible sans biais.
   Écarté, pour mémoire : B, vert-cyan profond (plus " marqué ", mais la surface verte brouille la note verte).
3. **Logo en sombre : nouveau fichier**, forme actuelle avec le dégradé de marque #00DE9F → #00A1C2 (5,26:1 sur l'en-tête sombre A). Un asset de plus au lot de code ; les logos corail et pêche (`dark/logo.svg`, `dark/picto logo variante -sombre.svg`) sont retirés.
   Écartés, pour mémoire : `light/logo.svg` actuel en sombre (3,67 à 4,04:1, terne) ; `logo-inversed.svg` (picto en miroir).
4. **Mode sombre automatique : gardé, sombre livré complet.** Un système réglé en sombre continue de recevoir le thème sombre. Le lot Fondations ne part en production qu'avec un sombre qui couvre la fiche, les listes et les filtres ; d'ici là, chaque morceau sombre se merge désactivé ou recetté.
   Écarté, pour mémoire : désactiver l'automatique jusqu'à couverture complète (choix manuel seulement).

## 3. Mise en œuvre : sombre A complet (GOU-3893)

Relevé sur le build de production, drapeau `designV1Enabled` allumé, cookie sombre, à 390 et 1440 px : accueil, `/televiseurs` (filtres ouverts), une sous-catégorie, une fiche, la recherche, le comparateur, `/impact-score` et un article, plus les menus, le tiroir de filtres et la barre collante. Avant : 30 textes sous AA (accueil 14, sous-catégorie 16), infobulles et puces plates en #C8C8C8 (défauts sombres de Vuetify). Après : 0 texte sous AA, aucune surface claire hors celles gardées exprès.

- Surfaces Vuetify du thème `dark-v1` (`surface-variant`, `surface-bright`, `surface-light`) : `surface.raised`, texte `text.primary`.
- En-tête : `surface.header` au lieu de la surface de page.
- `secondary` (fin du dégradé) n'est jamais du texte : puces de catégorie et " Lire l'article " de l'accueil en `text.link`.
- Boutons à dégradé de l'accueil : couleur d'action (règles 2, 3 et 7 de [`couleurs.md`](couleurs.md)).
- Sous-titres translucides (liste des sous-catégories) et bouton " Ajouté " de la comparaison : opaques.

Clair gardé exprès en sombre : couleur d'action, cadre blanc des photos produit (comme la maquette `carte-produit.html`), classes énergie, pastilles et barres de note, puce active sur le dégradé ([`couleurs.md`](couleurs.md) § 4.2). Garde-fou : `frontend/tests/ci/dark-theme-v1.spec.ts`.

### Fiche produit, clair et sombre (GOU-4090)

Recette bêta GOU-3894 : textes encore sous AA sur la fiche avec les thèmes v1. Corrigé par rôle, sous `nudger-v1` et `dark-v1` seulement :

- carte " Verdict prix " : gris Material → `text.secondary` (surtitre, prix, séparateur), `text.primary` (phrase) ;
- puce " Occasion " des offres (`secondary`) et lien " Comment est calculée cette note ? " (`primary`) : `text.link` ;
- fil d'Ariane, mention " Liens affiliés... " et bloc " Non noté " à 0,72 d'opacité : `text.secondary` opaque ;
- bloc " Pas d'offres neuves " (#FAFAFA, resté clair en sombre) : `surface.sunken`, bord `border.subtle`, textes `text.secondary`.

Garde-fou : `frontend/tests/ci/product-page-aa-v1.spec.ts` (deux fiches enregistrées, clair et sombre, 390 et 1440 px, fond dégradé mesuré à son arrêt le plus défavorable).
