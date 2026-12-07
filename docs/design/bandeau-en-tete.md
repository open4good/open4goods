# Bandeau d'en-tête (v0)

> **Proposition v0, non validée ; les choix ouverts sont listés dans GOU-3618 `fondations-v0`.**

Source : lot D de la phase 3 de la DA (GOU-3625). Maquettes, captures et mesures : [`maquettes/bandeau/`](maquettes/bandeau/) (`index.html` : l'existant, A et B côte à côte). Données : prod nudger.fr v1.0.98 du 04/12/2026, code au commit `289040c0b3`.

## Décision ouverte

| N° | Question | Options | Conséquence de chaque option | Recommandation |
|---|---|---|---|---|
| D1 | Quel modèle de bandeau d'en-tête pour toutes les pages, hors accueil et fiche produit ? | **A** : fond blanc et filet. **B** : aplat menthe `surface.band` ; en catégorie, sur ordinateur, la carte du produit en tête du classement. | Les deux suppriment les images et les dégradés de fond, dont l'image qui est l'élément LCP actuel de la recherche. Sur mobile, le premier lien vers une offre tombe au même endroit avec A et avec B. A : rien de décoratif au premier écran, ton de la fiche v3. B : plus de couleur de marque ; en catégorie sur ordinateur, la première offre passe à 227 px au lieu de 522, mais une image produit revient dans le premier écran (candidate LCP). | **A**. Le produit en tête peut devenir le premier élément de la liste. |

## Constat et modèle

**Constat.** Une dizaine de styles d'en-tête :
- `PageHeader`, avec 3 variantes (`hero-standard` ×13, `orbit` ×4, `halo` ×3) et 2 fonds (`image` ×9, `surface-variant` ×4) ;
- `HeroSurface`, `CategoryHero`, `CategoryNavigationHero`, `HomeHeroSection`, `ImpactScoreHero` ;
- des bandeaux propres aux articles, aux guides, aux pages CMS et à la page d'erreur.

**Modèle commun** (A et B) :
- fil d'Ariane, puis un h1 aligné à gauche qui nomme le sujet de la page ;
- une ligne de méta, qui ne passe jamais sur deux lignes à 390 px ;
- une intro de 2 lignes au plus ;
- une seule action : puces de sous-catégories défilantes, champ de recherche, ou lien vers les produits de l'article ;
- ni fond décoratif, ni sur-titre en capitales, ni titre centré, ni animation d'entrée ;
- le premier lien vers une offre reste dans le premier écran à 390 × 844.

| Gabarit | Largeur | Bandeau prod | A | B | 1er lien prod | A | B |
|---|---|---|---|---|---|---|---|
| Catégorie /televiseurs | 390 | 226 px | 233 px | 232 px | 1 153 px | 484 px | 483 px |
| Catégorie /televiseurs | 1440 | 206 px | 263 px | 262 px | 666 px | 522 px | 227 px |
| Recherche " lave-linge " | 390 | 585 px | 183 px | 182 px | 1 035 px | 390 px | 389 px |
| Recherche " lave-linge " | 1440 | 589 px | 213 px | 212 px | 976 px | 428 px | 427 px |
| Article " Quelle taille de TV " | 390 | n/a | 361 px | 172 px | 2 675 px | 357 px (*) | 389 px (*) |
| Article " Quelle taille de TV " | 1440 | n/a | 349 px | 216 px | 2 659 px | 345 px (*) | 385 px (*) |

(*) Lien vers les produits de l'article. Le bloc produits lui-même relève du lot article.

Mesures :
- Contraste : 0 texte du bandeau sous le seuil AA dans les 12 maquettes (formule WCAG 2.x, script `captures-bandeau.mjs`).
- Premier lien de la prod : méthode de [GOU-3579](https://paperclip.yamaka.me/GOU/issues/GOU-3579). Dans les maquettes : haut du premier bouton " Voir les offres ".

**À lire avec prudence :**
- Le bandeau ne raccourcit vraiment que sur la recherche. En catégorie, sa hauteur ne bouge presque pas.
- Le gain sur le premier lien vient aussi de la barre de liste ramenée à une ligne et des blocs retirés entre le bandeau et la liste, qui relèvent des lots catégories et recherche.
- La hauteur du bandeau de la prod est mesurée par heuristique : non donnée pour l'article.

## Limites

- Les maquettes ne montrent que 2 produits, avec une barre d'outils de liste réduite à une ligne.
- Le bandeau n'est pas maquetté en sombre : il reprend les rôles sombres de [`mode-sombre.md`](mode-sombre.md).

