# Échelles proposées et règle de lint (GOU-3625)

> **Archive de la proposition du 04/12. Goulven a choisi le 07/12/2026 : arrondis A, doux (choix 10) ; ombres A, cartes à plat avec filet (choix 11) ; MDI gardée (choix 12). Référence v1 : [`../../echelles.md`](../../echelles.md).**

Proposition du lot D de la phase 3 DA (GOU-3618). Rien n'est encore appliqué au site : le lot Fondations code les choix.

- `echelles.html` : planche des échelles (espacements, arrondis A/B, ombres A/B en clair et en sombre, animations, icônes) ; captures dans `captures/`.
- `mesures/inventaire-2026-12-04.md` (et `.json`) : valeurs en dur relevées dans `frontend/app` au commit `289040c0b3`.
- `mesures/violations-lint-2026-12-04.json` : violations de la règle de lint proposée, par règle et par répertoire.
- Règle de lint : `docs/design/outils/lint/` (config prête, non branchée, et son README).
- Bandeau d'en-tête : `../bandeau/`.

## 1. Espacements : 8 crans nommés, base 4 px

Existant : 2 358 valeurs CSS, 168 distinctes ; 87 % des valeurs px, rem ou nulles sont déjà sur la grille de 4 px. Hors grille : surtout `0.35rem` (5,6 px, 50 fois), `0.6rem` (9,6 px), `0.4rem` (6,4 px), 6 et 10 px. Vuetify génère 12 crans (`$spacers`, `$spacer` = 4 px).

| Jeton | Valeur | Classe Vuetify | Usage |
|---|---|---|---|
| `--space-1` | 4 px | `*-1` | icône et texte, intérieur d'une pastille |
| `--space-2` | 8 px | `*-2` | éléments liés : puces, boutons groupés, ligne de méta |
| `--space-3` | 12 px | `*-3` | intérieur d'une carte de liste, titre et texte |
| `--space-4` | 16 px | `*-4` | marge de page sur mobile, intérieur d'une carte |
| `--space-5` | 24 px | `*-6` | marge de page sur ordinateur, blocs d'une section |
| `--space-6` | 32 px | `*-8` | entre deux sections, mobile |
| `--space-7` | 48 px | `*-12` | entre deux sections, ordinateur |
| `--space-8` | 64 px | `*-16` | grands vides |

Retirés au lot Fondations : 20 px (`*-5`, 83 usages), 40 px (`*-10`, 28), 56 px (`*-14`, 11), ramenés au cran voisin. Le jeton CSS et la classe Vuetify donnent la même valeur ; les noms de jeton ne suivent pas les numéros de classe Vuetify (`--space-5` = `pa-6`), point à trancher au lot Fondations (renommer les jetons en px, `--space-24`, est l'autre option).

## 2. Arrondis : 3 niveaux plus la pilule

Existant : 41 valeurs ; 999 px (48), 16 px (43), 12 px (35), 8 px (25), 18 et 20 px (42) ; `rounded="xl"` (24 px) 59 fois. 46 % des valeurs CSS sont sur l'échelle de Vuetify.

| Jeton | A, doux (retenu, choix 10) | B, net (écarté) | Usage |
|---|---|---|---|
| `--radius-s` | 4 px | 2 px | étiquettes carrées, barres |
| `--radius-m` | 8 px | 4 px | boutons, champs, pastille de note, vignettes |
| `--radius-l` | 16 px | 8 px | cartes, encarts, dialogues |
| `--radius-full` | 999 px | 999 px | puces, avatars, boutons ronds |

A reprend la fiche v3 (16 px et pilule), la référence. B donne un ton plus "outil". La fiche v3 n'étant pas rouverte, B s'appliquerait hors fiche produit : la fiche garderait 16 px et le site aurait deux rayons de carte, sauf exception accordée par Goulven pour la fiche.

## 3. Ombres : 3 niveaux, version sombre

Existant : 133 ombres distinctes, 168 écrites en dur, teintes variées. 23 props `elevation` valent plus de 5 et ne dessinent rien : Vuetify 4 ne génère que `.elevation-0` à `-5` (vérifié dans `vuetify/lib/styles/settings/_elevations.scss`).

| Niveau | Clair | Sombre | Usage |
|---|---|---|---|
| 1 | filet 1 px `border.subtle`, sans ombre | `surface.card` et filet | carte au repos |
| 2 | `0 4px 12px` #002B38 à 10 % | `surface.raised`, ombre noire 35 % | survol, barre collante, carte active |
| 3 | `0 12px 32px` #002B38 à 18 % | `surface.raised`, ombre noire 63 % | menu, dialogue, tiroir |

Variantes : **A** (retenue, choix 11) carte à plat avec filet, ombre seulement au survol et pour ce qui passe au-dessus ; **B** carte ombrée au repos (niveau 1 = ombre légère). A suit la fiche v3 et se lit mieux en sombre, où les ombres disparaissent.

## 4. Animations : 3 durées, 3 courbes

Existant : 139 déclarations, 18 durées (200 ms 97 fois), 8 courbes (`ease` 171 fois), `transition: all` 5 fois, 10 `@keyframes`. 10 fichiers sur 68 qui animent respectent `prefers-reduced-motion`.

| Jeton | Valeur | Usage |
|---|---|---|
| `--duree-courte` | 120 ms | survol, appui, focus |
| `--duree-moyenne` | 200 ms | accordéon, onglets, fondu |
| `--duree-longue` | 300 ms | dialogue, tiroir, feuille mobile |
| `--courbe-standard` | `cubic-bezier(.2, 0, 0, 1)` | ce qui reste à l'écran |
| `--courbe-entree` | `cubic-bezier(0, 0, 0, 1)` | ce qui entre |
| `--courbe-sortie` | `cubic-bezier(.3, 0, 1, 1)` | ce qui sort |

Règles : propriétés nommées, jamais `transition: all` ; pas d'animation d'entrée des bandeaux, pas de parallaxe, pas d'animation infinie hors chargement ; une règle globale `@media (prefers-reduced-motion: reduce)` ramène tout à 0,01 ms (la classe `.accessibility-reduced-motion` du site s'y ajoute).

## 5. Icônes : MDI gardée, 4 tailles

Existant : 180 icônes MDI, 382 usages, servies en SVG par le registre `app/utils/mdi-icons.ts` (301 entrées, 125 sans usage) ; 115 imports directs de `@mdi/js` hors registre ; 22 tailles (18 px 51 fois, puis 20, `small`, 28...).

- Tailles : 16 px (dans une ligne de 14 px), 20 px (boutons, champs, puces), 24 px (navigation, action seule dans une zone de 44 px), 32 px au plus (en-tête de section, état vide).
- Règles : une seule famille ; contour par défaut, plein pour l'état actif ; `currentColor` ; icône décorative `aria-hidden` ; icône seule avec libellé accessible ; pas d'émoji comme icône d'interface.
- Poids ajouté : 0. Changer de famille (Lucide, Phosphor) toucherait les 180 icônes : non proposé.

Défaut trouvé : 4 icônes utilisées manquent au registre et s'affichent vides : `mdi-sparkles` (`HomeHeroHighlights.vue`), `mdi-emoticon-thought` (`FeedbackIssueList.vue`), `mdi-leaf-outline` (`pages/index.vue`), `mdi-navigation-private` (`The-mobile-menu.vue`).

## 6. Règle de lint (garde-fou)

Config prête sous `docs/design/outils/lint/` : stylelint 16 (`.vue`, `.scss`, `.sass` indenté, `.css`) et un bloc ESLint (attributs `style`, `:style`, props de couleur, chaînes de script). Toutes les règles en avertissement. Mesure au commit `289040c0b3` :

| Règle | Violations |
|---|---|
| espacement non tokenisé (cible finale : `var()` ou `$variable`) | 1 441 |
| taille de police en px ou rem | 616 |
| espacement hors grille de 4 px | 251 |
| `rgb()` littéral | 92 |
| hex | 35 |
| nom de couleur | 6 |
| ESLint : couleur dans un script (options ECharts surtout) | 61 |
| ESLint : longueur dans `style` | 15 |
| ESLint : taille dans un objet de style | 6 |
| ESLint : couleur dans `style` | 1 |

Répertoires les plus touchés : `components/product` 682, `components/domains` 348, `components/shared` 302, `components/category` 261.

Plan d'activation : (1) lot Fondations, en avertissement, sans bloquer la CI, compteur suivi à chaque lot ; (2) un répertoire passé à 0 passe en erreur ; (3) bloquant partout à la fin. Arrondis, ombres et durées entrent dans la règle quand leurs jetons existent.

## Refaire

```bash
node docs/design/outils/inventaire-echelles.mjs frontend docs/design/maquettes/echelles/mesures/inventaire-2026-12-04.json
node docs/design/outils/lint/run-lint.mjs
MDI_JS=frontend/node_modules/@mdi/js/mdi.js node docs/design/outils/maquettes-echelles.mjs docs/design/maquettes/echelles
PLAYWRIGHT_CORE=<playwright-core>/index.mjs CHROME=<chromium> node docs/design/outils/captures-echelles.mjs docs/design/maquettes/echelles
```
