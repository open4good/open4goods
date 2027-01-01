# Échelles : espacements, arrondis, ombres, animations, icônes (v1)

> **v1 : choix de Goulven du 07/12/2026, à coder au lot Fondations.**

Source : lot D de la phase 3 de la DA (GOU-3625) ; décisions de Goulven du 07/12/2026 (document `decisions` de GOU-3618), reportées par GOU-3853. Planche et inventaires : [`maquettes/echelles/`](maquettes/echelles/). Le bandeau d'en-tête est dans [`bandeau-en-tete.md`](bandeau-en-tete.md), la règle de lint dans [`lint.md`](lint.md).

## Décisions de Goulven (07/12/2026)

Numérotation du document `fondations-v0` de GOU-3618 (entre parenthèses, celle du lot D).

| N° | Choix | Décision | Écarté, pour mémoire |
|---|---|---|---|
| 10 (D2) | Arrondis | **A, doux** : contrôle 8 px, carte 16 px, pilule 999 px. Même rayon que la fiche v3, un seul rayon de carte sur tout le site. | B, net : contrôle 4 px, carte 8 px (deux rayons de carte, la fiche v3 n'étant pas rouverte). |
| 11 (D3) | Ombres | **A** : carte à plat avec un filet ; ombre au survol et pour ce qui passe au-dessus (barre collante, menu, dialogue). Suit la fiche v3, même rendu en clair et en sombre. | B : carte ombrée au repos (rendu différent entre clair et sombre). |
| 12 (D4) | Icônes | **Garder MDI**, ramenée à 4 tailles. Aucune migration. | Passer à Lucide ou Phosphor (180 icônes à reprendre). |

Hors décision (justifié par la mesure) :
- **Base 4 px** des espacements (la carte disait " 4 ou 8 ") : 87 % des valeurs sont déjà sur cette grille, et `$spacer` de Vuetify vaut 4 px.
- **3 durées et 3 courbes** d'animation, avec une règle globale `prefers-reduced-motion`.

## Valeurs retenues

Détail et inventaires : [`maquettes/echelles/README.md`](maquettes/echelles/README.md).

**Espacements : 8 crans**
- Valeurs : 4, 8, 12, 16, 24, 32, 48 et 64 px. Ce sont les classes Vuetify 1, 2, 3, 4, 6, 8, 12 et 16.
- Crans retirés : 20, 40 et 56 px (122 usages), ramenés au cran voisin au lot Fondations.
  - Règle appliquée (GOU-3943) : cran le plus proche, à égalité le cran inférieur (20 → 16, 40 → 32, 56 → 48 px, `pa-5` → `pa-4`). Hors grille aussi : `0.35rem` → 4 px, `0.9rem` → 16 px. Les espacements fluides (`clamp()`) restent tels quels : l'échelle n'a pas encore de règle fluide.
- Existant : 168 valeurs distinctes, 87 % sur la grille de 4 px.
- Hors grille : surtout `0.35rem` (5,6 px, 50 usages) et `0.6rem`.

**Arrondis : 4, 8, 16 et 999 px (choix 10 A)**
- Existant : 41 valeurs ; `rounded="xl"` (24 px) sert 59 fois.

**Ombres : 3 niveaux (choix 11 A)**
- Niveau 1 : filet seul. Niveau 2 : `0 4px 12px` à 10 %. Niveau 3 : `0 12px 32px` à 18 %.
- Teinte : #002B38 en clair. En sombre : `surface.raised` et une ombre noire plus dense.
- Existant : 133 ombres distinctes ; 168 déclarations écrites en dur.

**Animations : 3 durées et 3 courbes**
- Durées : 120, 200 et 300 ms.
- Courbes : standard, entrée et sortie.
- Interdits : `transition: all`, parallaxe, animation d'entrée des bandeaux.
- Existant : 18 durées et 8 courbes. 10 fichiers sur 68 respectent `prefers-reduced-motion`.

**Icônes : MDI gardée, 4 tailles (choix 12)**
- Tailles : 16, 20, 24 et 32 px.
- Règles : `currentColor`, contour par défaut et plein pour l'état actif, `aria-hidden` si l'icône est décorative.
- Existant : 180 icônes, 22 tailles différentes, 115 imports directs de `@mdi/js` hors du registre.

## Largeur de lecture (01/01/2027, GOU-5963)

**Un texte suivi a une seule largeur : 600 px au plus**, par `var(--layout-reading-max-width)`, jamais par une valeur en `ch` propre à la page. Accord de Goulven du 01/01/2027, pour tout le site et pas seulement le bas des catégories.

- **Pourquoi 600 px** : environ 77 caractères par ligne sur le blog et les guides, 84 à 86 sur la page Impact Score et le bas des catégories (médianes mesurées le 01/01/2027 à 1536 px). À 660 px, la largeur d'abord retenue, c'était 85 à 96.
- **Limite connue** : un texte à 16 px dépasse encore un peu les 80 caractères conseillés. Ne pas élargir ; 560 px donneraient 70 à 78 caractères.
- **Une page large ne reste pas à moitié vide à côté d'un texte étroit.** À partir de 960 px, remplir la place au lieu d'allonger les lignes :

| Page | Mise en page |
|---|---|
| Bas des catégories | introduction sur deux colonnes, alignées sur le Top 5 et la FAQ |
| Article, guide | sommaire et texte centrés ensemble |
| Page Impact Score | titre à gauche, texte à droite, à partir de 1280 px |
| Fiche produit, description | une colonne par paragraphe, 320 px au moins |

- **Hors règle** : tableaux, grilles et cartes, qui suivent la colonne de page ; légendes courtes ; phrase du bandeau de page (`PageBanner`, 648 px), coupée après deux lignes : plus étroite, elle perdrait sa fin ; mentions légales et politique de confidentialité, limitées à 72 caractères par ligne (GOU-5341, vérifié par `page-matrix.spec.ts`).
- **Reste à faire** : les phrases de la section Impact Score de la fiche (" pourquoi cette note ", historique, avertissement), jusqu'à 136 caractères par ligne, à reprendre avec la fiche de la version 3 (GOU-5826).

## Exception : l'accueil seul (GOU-5943)

L'accueil " Vitrine " ([maquette](maquettes/accueil/README.md), `frontend/app/components/home/vitrine/`) s'écarte des règles ci-dessus. Aucune autre page ne reprend ces écarts.

- **Parallaxe** permise, par `useHomeParallax` à partir de 960 px et par `animation-timeline: view()` en dessous. Avec `prefers-reduced-motion`, rien ne bouge et tout est visible.
- **Aplats vifs et formes découpées** (fond en biais, bandes), toujours par les rôles du thème. Les textes posés dessus gardent le contraste AA au point le plus défavorable, en clair et en sombre.
- **Ombres au repos** sur les tuiles, le champ de recherche et les produits détourés (niveaux 2 et 3).
- **Tailles de titre** au-dessus de l'échelle : jusqu'à 67 px sur ordinateur et 46 px sur mobile. Les trois grands chiffres vont de 56 à 96 px.

Les arrondis ne changent pas : 8 et 16 px.

## Notes pour le lot Fondations

- **Nommage des espacements.** `--space-5` vaut 24 px, alors que la classe Vuetify `pa-5` vaut 20 px. Deux options : nommer les jetons en px (`--space-24`), ou réduire `$spacers` aux 8 crans en les renumérotant. À trancher au lot Fondations.
- **Défauts trouvés pendant l'inventaire, hors de ce lot** : GOU-3642 (CTO).
  - 4 icônes absentes du registre, donc affichées vides. L'une d'elles est l'" icône manquante sur la carte Consommer mieux " de l'audit.
  - 23 `elevation` au-dessus de 5, qui ne dessinent aucune ombre.
- **Lave-vaisselle.** Les maquettes de ce lot montrent des TV et des lave-linge, avec une bonne et une mauvaise note. Les lave-vaisselle sont dans les maquettes du lot A.
- **Pas de collision.** Les scripts `docs/design/outils/` des lots A et D n'ont aucun chemin en commun.

