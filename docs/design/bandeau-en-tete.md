# Bandeau d'en-tête (v1)

> **v1 : choix de Goulven du 07/12/2026, à coder au lot Fondations.**

Source : lot D de la phase 3 de la DA (GOU-3625) ; décisions de Goulven du 07/12/2026 (document `decisions` de GOU-3618), reportées par GOU-3853. Maquettes, captures et mesures : [`maquettes/bandeau/`](maquettes/bandeau/) (`index.html` : l'existant, A et B côte à côte). Données : prod nudger.fr v1.0.98 du 04/12/2026, code au commit `289040c0b3`.

## Décision de Goulven (07/12/2026)

**Choix 9 A (D1 du lot D) : fond blanc et filet**, sur toutes les pages hors accueil, catégories et sous-catégories, et fiche produit. Avec le choix 1 A, le bandeau de catégorie garde le dégradé cyan ([`couleurs.md`](couleurs.md) § 4) ; le produit en tête peut devenir le premier élément de la liste.

Écartée, pour mémoire : B, aplat menthe `surface.band`, avec en catégorie sur ordinateur la carte du produit en tête du classement (première offre à 227 px au lieu de 522, mais une image produit revient dans le premier écran, candidate LCP). L'aplat menthe reste disponible pour les encarts.

## Règle de périmètre (choix 1 A et 9 A)

| Page | Haut de page |
|---|---|
| Accueil | dégradé cyan |
| Catégorie et sous-catégorie | **bandeau de catégorie sur le dégradé** : modèle commun ci-dessous, couleurs de [`couleurs.md`](couleurs.md) § 4.2 (texte `text.on-gradient`, puces à contour 1 px `text.on-gradient`, exigé) |
| Comparateur, recherche, pages ImpactScore (y compris la page ImpactScore d'une catégorie, `/{catégorie}/ecoscore`), contenus (articles, guides, pages éditoriales) | **bandeau blanc à filet** (A) |
| Toute autre page, hors fiche produit | bandeau blanc à filet (A) |
| Fiche produit v3 | inchangée (gel), sauf deux exceptions acceptées par Goulven : le bloc de note de l'en-tête, remplacé par la pastille ronde (choix 14), et le titre de la fiche en 700 au lieu de 800 (choix 6) ; voir [`note-et-score.md`](note-et-score.md) § 2 |

Le bandeau de catégorie est aujourd'hui un seul composant, `CategoryHero`. `frontend/app/components/pages/CategoryPage.vue` l'affiche pour une catégorie et pour ses sous-catégories : les deux prennent le dégradé (réponse de Goulven du 07/12/2026). `frontend/app/pages/[categorySlug]/ecoscore.vue` l'affiche aussi, pour la page ImpactScore d'une catégorie, qui garde le bandeau blanc à filet (pages ImpactScore, choix 9 A). Le dégradé se choisit donc par page (prop ou variante de `CategoryHero`), jamais dans le composant pour tous ses usages.

Depuis GOU-5129, avec la colonne " Affiner votre choix " (`categoryRefineColumnEnabled`, allumé par défaut depuis GOU-5272), le bandeau d'une catégorie tient en trois éléments : fil d'Ariane, titre, une phrase (nombre de produits et critères comparés). Les puces disparaissent : la colonne et le pied de page portent les liens.

Sur une sous-catégorie, le bandeau n'a pas de puces, comme aujourd'hui (`CategoryPage.vue` ne les passe pas) ; le fil d'Ariane ramène à la catégorie. La carte d'information d'une sous-catégorie (`heroBlock`, passée à `CategoryHero` en `right-info-card`) tombe en revanche sur le dégradé : elle n'est ni maquettée ni mesurée ici. Le lot Fondations (GOU-3854) la mesure avant de la livrer, avec la même règle que la puce (fond `surface.card` opaque, contour 1 px `text.on-gradient`). **Mesurée par GOU-3886** (`contraste-degrade.mjs`, [`matrice-degrade.md`](maquettes/couleurs/matrice-degrade.md)) : contour 1 px `text.on-gradient` au plus faible 4,90:1 en clair et 7,36:1 en sombre A ; titre `text.primary` 9,72:1 et 13,92:1, corps `text.secondary` 7,40:1 et 8,94:1, icône `text.accent` 5,45:1 et 9,14:1 sur `surface.card` ; 0 échec.

## Constat et modèle

**Constat.** Une dizaine de styles d'en-tête :
- `PageHeader`, avec 3 variantes (`hero-standard` ×13, `orbit` ×4, `halo` ×3) et 2 fonds (`image` ×9, `surface-variant` ×4) ;
- `HeroSurface`, `CategoryHero`, `CategoryNavigationHero`, `HomeHeroSection`, `ImpactScoreHero` ;
- des bandeaux propres aux articles, aux guides, aux pages CMS et à la page d'erreur.

**Modèle commun** (bandeau blanc à filet et bandeau de catégorie sur le dégradé) :
- fil d'Ariane, puis un h1 aligné à gauche qui nomme le sujet de la page ;
- une ligne de méta, qui ne passe jamais sur deux lignes à 390 px ;
- une intro de 2 lignes au plus ;
- une seule action : puces de sous-catégories défilantes, champ de recherche, ou lien vers les produits de l'article ;
- ni image de fond, ni sur-titre en capitales, ni titre centré, ni animation d'entrée ; seul fond décoratif : le dégradé de l'accueil et du bandeau de catégorie ;
- le premier lien vers une offre reste dans le premier écran à 390 × 844.

**Bandeau blanc à filet (A)** : fond `surface.card`, filet `border.subtle` en bas ; fil d'Ariane, méta et intro en `text.secondary`, titre et page courante du fil en `text.primary` ; puces `surface.card` à contour `border.control`, puce active pleine en `text.primary`.

| Gabarit | Largeur | Bandeau prod | A | B | 1er lien prod | A | B |
|---|---|---|---|---|---|---|---|
| Catégorie /televiseurs | 390 | 226 px | 233 px | 232 px | 1 153 px | 484 px | 483 px |
| Catégorie /televiseurs | 1440 | 206 px | 263 px | 262 px | 666 px | 522 px | 227 px |
| Recherche " lave-linge " | 390 | 585 px | 183 px | 182 px | 1 035 px | 390 px | 389 px |
| Recherche " lave-linge " | 1440 | 589 px | 213 px | 212 px | 976 px | 428 px | 427 px |
| Article " Quelle taille de TV " | 390 | n/a | 361 px | 172 px | 2 675 px | 357 px (*) | 389 px (*) |
| Article " Quelle taille de TV " | 1440 | n/a | 349 px | 216 px | 2 659 px | 345 px (*) | 385 px (*) |

(*) Lien vers les produits de l'article. Le bloc produits lui-même relève du lot article.

Les lignes " Catégorie " ont été mesurées sur les maquettes du 04/12, avec le bandeau blanc (A) ou menthe (B), pas avec le dégradé retenu depuis : le bandeau de catégorie sur le dégradé reprend la même structure, mais sa hauteur et la position de la première offre ne sont pas remesurées ici.

Mesures :
- Contraste : 0 texte du bandeau sous le seuil AA dans les 12 maquettes (formule WCAG 2.x, script `captures-bandeau.mjs`). Bandeau de catégorie sur le dégradé : contraste calculé à chaque arrêt, 0 échec avec la correction retenue ([`couleurs.md`](couleurs.md) § 4.3).
- Premier lien de la prod : méthode de GOU-3579. Dans les maquettes : haut du premier bouton " Voir les offres ".

**À lire avec prudence :**
- Le bandeau ne raccourcit vraiment que sur la recherche. En catégorie, sa hauteur ne bouge presque pas.
- Le gain sur le premier lien vient aussi de la barre de liste ramenée à une ligne et des blocs retirés entre le bandeau et la liste, qui relèvent des lots catégories et recherche.
- La hauteur du bandeau de la prod est mesurée par heuristique : non donnée pour l'article.

## Limites

- Les maquettes ne montrent que 2 produits, avec une barre d'outils de liste réduite à une ligne.
- Le bandeau blanc à filet n'est pas maquetté en sombre : il reprend les rôles du sombre A de [`couleurs.md`](couleurs.md). Le bandeau de catégorie sur le dégradé est maquetté en clair et en sombre A : [`maquettes/couleurs/categorie-haut.html`](maquettes/couleurs/categorie-haut.html).
