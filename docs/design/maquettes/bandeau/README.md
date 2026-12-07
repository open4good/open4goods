# Bandeau d'en-tête : modèle unique, variantes A et B (GOU-3625)

> **Archive de la proposition du 04/12. Goulven a choisi le 07/12/2026 : bandeau A, blanc et filet (choix 9), et le dégradé garde le bandeau de catégorie (choix 1 A). Référence v1 : [`../../bandeau-en-tete.md`](../../bandeau-en-tete.md).**

Proposition du lot D de la phase 3 DA (GOU-3618). Rien n'est encore appliqué au site : le lot Fondations code le choix.

Ouvrir `index.html` : captures de la prod et des deux variantes côte à côte, à 390 et 1440 px, et tableau des mesures.

## Constat

Le site a une dizaine de styles de bandeau : `PageHeader` en 3 variantes (`hero-standard` 13 fois, `orbit` 4, `halo` 3) et 2 fonds (`image` 9 fois, `surface-variant` 4), `HeroSurface`, `CategoryHero`, `CategoryNavigationHero`, `HomeHeroSection`, `ImpactScoreHero`, plus des bandeaux propres aux articles, guides, pages CMS et à la page d'erreur. L'audit (GOU-3455) relève sur la plupart des pages un dégradé ou une image de fond, un sur-titre en capitales et un titre centré, et un premier écran mobile occupé par le bandeau. Sur la recherche, le bandeau fait 585 px sur mobile, et son image de fond est l'élément LCP (GOU-3579).

## Le modèle (commun à A et B)

Pour toutes les pages, sauf l'accueil (bandeau propre avec l'outil de nudge) et la fiche produit (v3, référence, non rouverte).

| Emplacement | Règle |
|---|---|
| Fil d'Ariane | 14 px, texte secondaire, au-dessus du titre ; absent seulement sur l'accueil |
| Titre (h1) | aligné à gauche, sujet de la page (pas un slogan) ; 28 px mobile, 40 px ordinateur (échelle provisoire, lot B GOU-3623) |
| Méta | une ligne de 14 px : nombre de produits, date, durée de lecture ; jamais sur deux lignes à 390 px |
| Intro | facultative, 2 lignes au plus (coupée avec ellipse), 72 caractères par ligne au plus |
| Action | une seule : sous-catégories en puces défilantes (catégorie), champ de recherche (recherche), lien vers les produits (article) |
| Fond | aucun fond décoratif (image, SVG, dégradé) ; A : blanc et filet ; B : aplat `surface.band` |
| Visuel | A : aucun ; B : carte du produit en tête du classement, catégories et accueil, ordinateur seulement |
| Hauteur | le premier lien vers une offre ou vers les produits reste dans le premier écran à 390 × 844 |
| Espacements | échelle de 4 px : 16 px de marge interne sur mobile, 24 px sur ordinateur |

Pas de sur-titre en capitales, pas de titre centré, pas d'animation d'entrée.

## Variantes

- **A, compact neutre** (recommandée) : fond blanc, filet `border.subtle`. Aucune image dans le premier écran, ton sobre de la fiche v3.
- **B, teinté** : aplat menthe `surface.band` (rôle proposé par GOU-3622) sur toutes les pages. Sur ordinateur, en catégorie, une carte du produit en tête du classement, masquée sur mobile.

## Mesures (prod v1.0.98 et maquettes, 04/12/2026)

Premier lien vers une offre : haut du premier lien `/contrib/` sur la prod (méthode GOU-3579) ; haut du premier bouton "Voir les offres" dans les maquettes ; pour l'article, haut du lien vers les produits.

| Gabarit | Largeur | Bandeau prod | A | B | 1er lien prod | A | B |
|---|---|---|---|---|---|---|---|
| Catégorie | 390 | 226 px | 233 px | 232 px | 1 153 px | 484 px | 483 px |
| Catégorie | 1440 | 206 px | 263 px | 262 px | 666 px | 522 px | 227 px |
| Recherche | 390 | 585 px | 183 px | 182 px | 1 035 px | 390 px | 389 px |
| Recherche | 1440 | 589 px | 213 px | 212 px | 976 px | 428 px | 427 px |
| Article | 390 | n/a | 361 px | 172 px | 2 675 px | 357 px | 389 px |
| Article | 1440 | n/a | 349 px | 216 px | 2 659 px | 345 px | 385 px |

Contraste : 0 texte sous le seuil AA dans le bandeau des 12 maquettes (script `captures-bandeau.mjs`, formule WCAG 2.x).

Lecture : le bandeau lui-même ne raccourcit que sur la recherche. En catégorie, il garde à peu près sa hauteur. Le gain sur le premier lien vient aussi de la barre de liste simplifiée et des blocs retirés entre le bandeau et la liste, qui relèvent des lots catégories et recherche. En article, A met le chapô dans le bandeau, avec le lien vers les produits juste dessous ; B met le chapô dans le corps.

## Limites

- Maquettes à 2 produits ; barre d'outils de liste réduite à une ligne (filtres, compte, tri).
- Graisses simulées par le navigateur : seule la graisse 400 de Hanken Grotesk existe (lot B, GOU-3623).
- Couleur de note provisoire (lot C, GOU-3624). Couleurs : rôles de GOU-3622 dans leur version du 04/12.
- Hauteur du bandeau de la prod mesurée par heuristique (plus grand ancêtre du h1 qui couvre la largeur) : non donnée pour l'article, où elle ne tombe pas sur le bandeau.
- Mode sombre non maquetté ici : le bandeau reprend les rôles sombres de GOU-3622 (`surface.card` ou `surface.band`).

## Refaire

```bash
export PLAYWRIGHT_CORE=<playwright-core>/index.mjs CHROME=<chromium>
node docs/design/outils/donnees-bandeau.mjs docs/design/maquettes/bandeau     # données de prod, captures de l'existant
node docs/design/outils/maquettes-bandeau.mjs docs/design/maquettes/bandeau   # 6 maquettes
node docs/design/outils/captures-bandeau.mjs docs/design/maquettes/bandeau    # captures et mesures
node docs/design/outils/comparatif-bandeau.mjs docs/design/maquettes/bandeau  # index.html
```
