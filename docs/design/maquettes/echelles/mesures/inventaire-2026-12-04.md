# Inventaire des échelles du frontend (2026-12-04)

Carte GOU-3625, DA phase 3, lot D. Généré par `node docs/design/outils/inventaire-echelles.mjs` sur `frontend` (commit `289040c0b3`).
Données complètes : `docs/design/maquettes/echelles/mesures/inventaire-2026-12-04.json`.

Fichiers lus : 263 .vue, 2 .scss, 8 .sass, 0 .css, 152 .ts. Blocs `<style>` des .vue : 126 sass, 82 css, 20 scss.

Fichiers de variables autorisés (valeurs comptées à part, jamais en dur) :

- `frontend/config/theme/`
- `frontend/app/assets/sass/vuetify-settings.scss`
- `frontend/app/assets/sass/base/_variables.sass`
- `frontend/app/assets/sass/base/_vuetify-colors.scss`

"En dur" : Valeur littérale hors fichier de variables : longueur px/rem/em/pt non nulle (espacements, arrondis, tailles de police), ombre CSS non tokenisée, durée ou courbe littérale, couleur hex/rgb()/hsl()/nom CSS. Les classes et props Vuetify ne sont pas comptées en dur : elles suivent les échelles Vuetify.

## Synthèse

| Catégorie | Occurrences | Valeurs distinctes | Remarque |
| --- | --- | --- | --- |
| Espacements (CSS) | 2358 | 168 | 87.2 % des jetons px/rem/0 sur l'échelle 4 px |
| Espacements (classes Vuetify) | 591 | 83 | 0 classes sans style généré (carte $spacers, familles et variantes désactivées dans vuetify-settings.scss) |
| Arrondis (CSS) | 361 | 41 | 45.9 % sur l'échelle Vuetify (0, 2, 4, 8, 24 px, pilule, 50 %) |
| Arrondis (props et classes) | 129 | 11 |  |
| Ombres (CSS) | 197 | 133 | 168 en dur |
| Ombres (elevation) | 77 | 14 | 23 occurrences au-dessus de 5 (sans effet) |
| Animations (déclarations) | 139 | 83 | 18 durées, 8 courbes, 10 @keyframes |
| Icônes MDI | 382 | 180 | registre : 301 entrées |
| Tailles de police | 538 | 104 |  |
| Couleurs en dur (styles et templates) | 143 | 66 | hors fichiers de variables |
| Couleurs dans les scripts | 61 | 41 | chaînes des .ts et <script> |

## Espacements

`$spacer` : 4 px (défaut Vuetify 4, non surchargé dans `vuetify-settings.scss`). Crans de la carte `$spacers` du projet (seuls générés) : 0 = 0px, 1 = 4px, 2 = 8px, 3 = 12px, 4 = 16px, 5 = 20px, 6 = 24px, 8 = 32px, 10 = 40px, 12 = 48px, 14 = 56px, 16 = 64px ; négatifs : n2. `app/assets/sass/base/_variables.sass` déclare aussi `$spacer: 4px`, variable du projet que Vuetify ne reçoit pas.

Part sur l'échelle 4 px. Dénominateur : jetons CSS en px, rem ou nuls (hors var(), $variables, calc(), em, %, mots-clés).

| Périmètre | Jetons | Sur échelle 4 px | Part |
| --- | --- | --- | --- |
| CSS, zéros compris | 2134 | 1860 | 87.2 % |
| CSS, hors zéros | 1468 | 1194 | 81.3 % |
| CSS et classes Vuetify | 2707 | 2433 | 89.9 % |

Jetons CSS par type : rem 1186, zero 666, px 282, calculee 161, mot-cle 57, variable-css 5, em 1.

Top 15 par équivalent px (CSS et classes) :

| px | Échelle 4 px | Occurrences CSS | Occurrences classes | Total | Fichiers |
| --- | --- | --- | --- | --- | --- |
| 0 | oui | 666 | 58 | 724 | 179 |
| 16 | oui | 258 | 170 | 428 | 151 |
| 8 | oui | 227 | 129 | 356 | 146 |
| 12 | oui | 261 | 34 | 295 | 132 |
| 24 | oui | 142 | 75 | 217 | 109 |
| 4 | oui | 114 | 48 | 162 | 91 |
| 20 | oui | 81 | 2 | 83 | 57 |
| 32 | oui | 51 | 20 | 71 | 49 |
| 5.6 | non | 50 | 0 | 50 | 32 |
| 6 | non | 28 | 0 | 28 | 13 |
| 40 | oui | 13 | 15 | 28 | 23 |
| 10 | non | 22 | 0 | 22 | 10 |
| 9.6 | non | 20 | 0 | 20 | 16 |
| 48 | oui | 10 | 10 | 20 | 18 |
| 6.4 | non | 17 | 0 | 17 | 17 |

Top 15 des valeurs CSS brutes :

| Valeur | Type | Équivalent px | Occurrences | Fichiers |
| --- | --- | --- | --- | --- |
| `0` | zero | 0 | 663 | 165 |
| `1rem` | rem | 16 | 224 | 93 |
| `0.75rem` | rem | 12 | 216 | 96 |
| `0.5rem` | rem | 8 | 184 | 96 |
| `1.5rem` | rem | 24 | 127 | 71 |
| `0.25rem` | rem | 4 | 76 | 47 |
| `1.25rem` | rem | 20 | 73 | 50 |
| `auto` | mot-cle |  | 57 | 40 |
| `0.35rem` | rem | 5.6 | 50 | 32 |
| `12px` | px | 12 | 45 | 20 |
| `8px` | px | 8 | 43 | 23 |
| `2rem` | rem | 32 | 40 | 32 |
| `4px` | px | 4 | 38 | 25 |
| `16px` | px | 16 | 34 | 19 |
| `6px` | px | 6 | 24 | 10 |

Top 15 des classes utilitaires :

| Classe | px | Occurrences | Fichiers |
| --- | --- | --- | --- |
| `mb-4` | 16 | 62 | 33 |
| `mb-2` | 8 | 38 | 24 |
| `mb-6` | 24 | 25 | 15 |
| `mb-0` | 0 | 24 | 17 |
| `mt-4` | 16 | 24 | 14 |
| `ga-2` | 8 | 21 | 12 |
| `me-2` | 8 | 19 | 8 |
| `px-4` | 16 | 19 | 15 |
| `ma-0` | 0 | 18 | 9 |
| `pa-4` | 16 | 18 | 15 |
| `mt-2` | 8 | 17 | 13 |
| `mx-auto` | auto | 16 | 14 |
| `mb-3` | 12 | 15 | 11 |
| `py-6` | 24 | 14 | 12 |
| `mb-1` | 4 | 13 | 10 |

## Arrondis

Échelle Vuetify 4 (`$border-radius-root` = 4px) : sm 2px, défaut et md 4px, lg 8px, xl 24px, pill 9999px, circle 50 %. Directions de classes désactivées dans `vuetify-settings.scss` : e, b, s, ts, te, be, bs.

Part des jetons CSS sur cette échelle : 156 / 340 (45.9 %).

| Valeur CSS | Équivalent px | Échelle Vuetify | Occurrences | Fichiers |
| --- | --- | --- | --- | --- |
| `999px` | 999 | oui | 48 | 31 |
| `16px` | 16 | non | 43 | 33 |
| `12px` | 12 | non | 35 | 30 |
| `0` | 0 | oui | 32 | 13 |
| `8px` | 8 | oui | 25 | 18 |
| `18px` | 18 | non | 22 | 16 |
| `20px` | 20 | non | 20 | 18 |
| `24px` | 24 | oui | 19 | 16 |
| `50%` |  | oui | 16 | 13 |
| `1rem` | 16 | non | 11 | 8 |
| `14px` | 14 | non | 9 | 6 |
| `0.75rem` | 12 | non | 8 | 7 |
| `10px` | 10 | non | 7 | 4 |
| `inherit` |  | non | 7 | 6 |
| `1.25rem` | 20 | non | 6 | 3 |

| Prop rounded | Rayon | Occurrences | Fichiers |
| --- | --- | --- | --- |
| `xl` | 24px | 59 | 42 |
| `lg` | 8px | 35 | 26 |
| `pill` | 9999px | 9 | 7 |
| `0` | 0 | 6 | 5 |
| `rounded (booléen)` | 4px | 3 | 3 |
| `rounded` | dynamique | 1 | 1 |

| Classe | Rayon | Générée | Occurrences | Fichiers |
| --- | --- | --- | --- | --- |
| `rounded-xl` | 24px | oui | 9 | 5 |
| `rounded-lg` | 8px | oui | 4 | 4 |
| `rounded` | 4px | oui | 1 | 1 |
| `rounded-circle` | 50% | oui | 1 | 1 |
| `rounded-pill` | 9999px | oui | 1 | 1 |

## Ombres

Valeurs CSS par type : en-dur 168, aucune 29. Vuetify 4 ne génère `.elevation-N` que de 0 à 5.

| Valeur | Propriété | Type | Occurrences | Fichiers |
| --- | --- | --- | --- | --- |
| `none` | box-shadow | aucune | 29 | 20 |
| `inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.08)` | box-shadow | en-dur | 6 | 5 |
| `0 0 0 3px rgba(var(--v-theme-accent-primary-highlight), 0.35)` | box-shadow | en-dur | 4 | 2 |
| `0 0 0 3px rgba(var(--v-theme-accent-supporting), 0.25)` | box-shadow | en-dur | 3 | 3 |
| `0 2px 4px rgba(0, 0, 0, 0.7), 0 6px 16px rgba(0, 0, 0, 0.5), 0 0 30px rgba(0, 0, 0, 0.3)` | text-shadow | en-dur | 3 | 1 |
| `0 4px 12px rgba(0, 0, 0, 0.1)` | box-shadow | en-dur | 3 | 3 |
| `inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.05)` | box-shadow | en-dur | 3 | 2 |
| `0 0 40px rgba(var(--v-theme-accent-supporting), 0.22)` | box-shadow | en-dur | 2 | 2 |
| `0 0 60px rgba(var(--v-theme-accent-primary-highlight), 0.25)` | box-shadow | en-dur | 2 | 2 |
| `0 10px 20px rgba(var(--v-theme-shadow-primary-600), 0.15)` | box-shadow | en-dur | 2 | 2 |
| `0 10px 24px -18px rgba(var(--v-theme-shadow-primary-600), 0.55)` | box-shadow | en-dur | 2 | 2 |
| `0 10px 25px -12px rgba(15, 23, 42, 0.15)` | box-shadow | en-dur | 2 | 2 |
| `0 10px 26px rgba(var(--v-theme-shadow-primary-600), 0.18)` | box-shadow | en-dur | 2 | 1 |
| `0 10px 28px rgba(15, 23, 42, 0.12)` | box-shadow | en-dur | 2 | 2 |
| `0 10px 30px rgba(var(--v-theme-shadow-primary-600), 0.2)` | box-shadow | en-dur | 2 | 1 |

| Prop ou classe elevation | Sans effet (> 5) | Occurrences | Fichiers |
| --- | --- | --- | --- |
| `elevation=0` | non | 24 | 14 |
| `elevation=4` | non | 11 | 11 |
| `elevation=6` | oui | 10 | 9 |
| `elevation=2` | non | 8 | 8 |
| `elevation=8` | oui | 7 | 5 |
| `elevation=1` | non | 4 | 4 |
| `elevation (dynamique)` | non | 3 | 3 |
| `elevation=10` | oui | 2 | 2 |
| `elevation=12` | oui | 2 | 2 |
| `elevation=3` | non | 2 | 2 |
| `elevation=16` | oui | 1 | 1 |
| `hover-elevation=0` | non | 1 | 1 |
| `hover-elevation=14` | oui | 1 | 1 |
| `hover-elevation=3` | non | 1 | 1 |

## Animations

10 `@keyframes` (10 noms) dans 6 fichiers. `prefers-reduced-motion` géré dans 10 fichiers ; classe globale `.accessibility-reduced-motion` dans `app/assets/sass/components/home-animations.sass`, `app/assets/sass/main.sass`. 58 fichiers animés (durée de transition ou d'animation de plus de 1 ms, ou @keyframes) sans `prefers-reduced-motion` local. La classe `.accessibility-reduced-motion` est posée par le réglage d'accessibilité du site (`utils/accessibilityLayout.ts`, avec l'agrandissement), pas par la préférence du système.

| Durée | Occurrences | Fichiers |
| --- | --- | --- |
| 200ms | 97 | 40 |
| 300ms | 27 | 14 |
| 160ms | 25 | 5 |
| 250ms | 13 | 9 |
| 220ms | 6 | 2 |
| 140ms | 5 | 4 |
| 150ms | 5 | 4 |
| 240ms | 5 | 1 |
| 0.01ms | 4 | 2 |
| 180ms | 4 | 2 |
| 450ms | 4 | 2 |
| 2000ms | 2 | 2 |
| 280ms | 2 | 1 |
| 260ms | 1 | 1 |
| 350ms | 1 | 1 |

| Courbe | Occurrences | Fichiers |
| --- | --- | --- |
| `ease` | 171 | 56 |
| `cubic-bezier(0.4, 0, 0.2, 1)` | 10 | 4 |
| `ease-in-out` | 5 | 4 |
| `ease-out` | 4 | 4 |
| `cubic-bezier(0.22, 1, 0.36, 1)` | 2 | 2 |
| `cubic-bezier(0.34, 1.56, 0.64, 1)` | 2 | 2 |
| `cubic-bezier(0.2, 0.7, 0.2, 1)` | 1 | 1 |
| `cubic-bezier(0.3, 0, 0.2, 1)` | 1 | 1 |

| Déclaration | Occurrences | Fichiers |
| --- | --- | --- |
| `transition: none` | 12 | 7 |
| `transition: background-color 0.2s ease` | 8 | 7 |
| `transition: background-color 0.2s ease, transform 0.2s ease` | 6 | 6 |
| `transition: opacity 0.2s ease` | 6 | 6 |
| `animation: none` | 4 | 4 |
| `transition: transform 0.2s ease, box-shadow 0.2s ease` | 4 | 4 |
| `transition: all 0.25s ease` | 3 | 3 |
| `transition: color 0.2s ease` | 3 | 3 |
| `transition: transform 0.25s ease, box-shadow 0.25s ease` | 3 | 3 |
| `transition: transform 0.2s ease, box-shadow 0.2s ease, background-color 0.2s ease` | 3 | 3 |
| `transition: transform 0.3s ease` | 3 | 3 |
| `transition: transform 140ms ease, border-color 160ms ease, box-shadow 160ms ease, background-color 160ms ease` | 3 | 3 |
| `animation-duration: 0.01ms` | 2 | 2 |
| `transition-duration: 0.01ms` | 2 | 2 |
| `transition: all 0.2s ease` | 2 | 2 |

| Transition Vue ou Vuetify | Occurrences | Fichiers |
| --- | --- | --- |
| `<v-expand-transition>` | 8 | 4 |
| `<v-fade-transition>` | 5 | 5 |
| `<Transition name="fade">` | 4 | 2 |
| `<v-slide-y-transition>` | 4 | 2 |
| `<VExpandTransition>` | 2 | 1 |
| `<Transition name="fade-scale">` | 1 | 1 |
| `<transition name="rapid-fade">` | 1 | 1 |
| `<Transition name="slide-up">` | 1 | 1 |
| `<v-expand-x-transition>` | 1 | 1 |

## Icônes

180 icônes MDI distinctes, 382 occurrences (templates, scripts, .ts). Registre `app/utils/mdi-icons.ts` : 301 entrées, 125 sans usage trouvé, 4 noms utilisés absents du registre. Autres familles : 1 `<svg>` en ligne, 115 identifiants `@mdi/js` importés hors registre, 0 alias Vuetify (`$...`). Icônes dynamiques (nom calculé) : 197.

| Icône | Occurrences | Fichiers |
| --- | --- | --- |
| `mdi-arrow-right` | 20 | 18 |
| `mdi-tag` | 15 | 4 |
| `mdi-chevron-down` | 13 | 9 |
| `mdi-magnify` | 10 | 10 |
| `mdi-open-in-new` | 10 | 10 |
| `mdi-information-outline` | 9 | 8 |
| `mdi-chevron-up` | 7 | 3 |
| `mdi-chevron-left` | 6 | 6 |
| `mdi-chevron-right` | 6 | 6 |
| `mdi-close` | 6 | 4 |
| `mdi-refresh` | 6 | 4 |
| `mdi-shield-check-outline` | 6 | 6 |
| `mdi-calendar-clock` | 5 | 5 |
| `mdi-database-outline` | 5 | 5 |
| `mdi-leaf` | 5 | 5 |

| Taille de v-icon | Occurrences | Fichiers |
| --- | --- | --- |
| `18` | 51 | 26 |
| `20` | 35 | 15 |
| `small` | 32 | 23 |
| `28` | 23 | 12 |
| `16` | 14 | 12 |
| `24` | 11 | 9 |
| `32` | 11 | 10 |
| `36` | 10 | 8 |
| `40` | 9 | 6 |
| `22` | 8 | 6 |
| `26` | 6 | 6 |
| `56` | 6 | 3 |
| `14` | 4 | 4 |
| `48` | 4 | 4 |
| `(dynamique)` | 3 | 3 |

Noms absents du registre (rendus vides, ou noms partiels construits par concaténation) : `mdi-sparkles` (app/components/home/sections/HomeHeroHighlights.vue:514), `mdi-emoticon-thought` (app/components/domains/feedback/FeedbackIssueList.vue:54), `mdi-leaf-outline` (app/pages/index.vue:353), `mdi-navigation-private` (app/components/shared/menus/The-mobile-menu.vue:362).

## Tailles de police

Par type : rem 458, calculee-avec-unites 72, em 5, px 2, variable-css 1.

| Valeur | Type | Équivalent px | Occurrences | Fichiers |
| --- | --- | --- | --- | --- |
| `0.95rem` | rem | 15.2 | 67 | 53 |
| `0.85rem` | rem | 13.6 | 53 | 42 |
| `1rem` | rem | 16 | 46 | 40 |
| `0.9rem` | rem | 14.4 | 43 | 33 |
| `0.875rem` | rem | 14 | 32 | 24 |
| `1.05rem` | rem | 16.8 | 30 | 29 |
| `0.75rem` | rem | 12 | 27 | 20 |
| `1.1rem` | rem | 17.6 | 24 | 21 |
| `0.8rem` | rem | 12.8 | 15 | 14 |
| `1.5rem` | rem | 24 | 14 | 14 |
| `1.25rem` | rem | 20 | 13 | 13 |
| `0.82rem` | rem | 13.12 | 11 | 7 |
| `0.88rem` | rem | 14.08 | 9 | 7 |
| `1.15rem` | rem | 18.4 | 9 | 9 |
| `1.2rem` | rem | 19.2 | 9 | 9 |

## Couleurs

En dur hors fichiers de variables : 143 occurrences, 66 valeurs (rgb 102, hex 35, nom 6). Déjà tokenisées : 1605 `rgb(var(--...))` ou `rgba(var(--...), a)`. Fichiers de variables : 171 occurrences, 62 valeurs.

Props et classes Vuetify : 333 couleurs de thème, 17 couleurs Material hors thème (`grey` 5, `white` 5, `grey-lighten-1` 3, `grey-darken-1` 2, `grey-darken-3` 1, `grey-lighten-5` 1), 0 valeurs hex ou rgb().

| Couleur | Type | Occurrences | Fichiers |
| --- | --- | --- | --- |
| `#ffffff` | hex | 8 | 6 |
| `#fff` | hex | 7 | 3 |
| `rgba(0, 0, 0, 0.1)` | rgb | 7 | 6 |
| `rgba(0, 0, 0, 0.08)` | rgb | 6 | 6 |
| `rgba(15, 23, 42, 0.12)` | rgb | 6 | 5 |
| `white` | nom | 6 | 4 |
| `rgba(0, 0, 0, 0.05)` | rgb | 5 | 4 |
| `rgba(0, 0, 0, 0.12)` | rgb | 5 | 5 |
| `rgba(0, 0, 0, 0.5)` | rgb | 5 | 2 |
| `rgba(15, 23, 42, 0.08)` | rgb | 5 | 5 |
| `#000` | hex | 4 | 3 |
| `rgba(15, 23, 42, 0.18)` | rgb | 4 | 4 |
| `rgba(255, 255, 255, 0.9)` | rgb | 4 | 3 |
| `#e2e8f0` | hex | 3 | 1 |
| `rgba(0, 0, 0, 0.3)` | rgb | 3 | 1 |

Couleurs dans les scripts : 61 occurrences, 41 valeurs (top : `#2563eb` 5, `#1976d2` 4, `#43a047` 3, `#ffffff` 3, `#00bcd4` 2).

## Répertoires

Valeurs en dur par répertoire (2 niveaux sous app/), hors fichiers de variables. Icônes : occurrences mdi-*.

| Répertoire | Fichiers | Espacements | Arrondis | Ombres | Animations | Polices | Couleurs | Total en dur | Icônes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `components/product` | 45 | 396 | 97 | 48 | 21 | 147 | 77 | 786 | 1 |
| `components/shared` | 23 | 179 | 50 | 30 | 27 | 72 | 16 | 374 | 31 |
| `components/domains` | 41 | 198 | 36 | 16 | 5 | 86 | 2 | 343 | 54 |
| `components/category` | 30 | 175 | 29 | 12 | 11 | 53 | 6 | 286 | 58 |
| `components/nudge-tool` | 11 | 76 | 18 | 15 | 17 | 18 | 4 | 148 | 28 |
| `components/pages` | 2 | 51 | 12 | 11 | 9 | 8 | 4 | 95 | 9 |
| `pages/compare` | 1 | 43 | 8 | 3 | 3 | 9 | 0 | 66 | 12 |
| `components/home` | 9 | 18 | 1 | 9 | 5 | 16 | 16 | 65 | 16 |
| `assets/sass` | 4 | 26 | 4 | 4 | 5 | 8 | 5 | 52 | 0 |
| `pages/search` | 1 | 28 | 7 | 2 | 1 | 9 | 1 | 48 | 6 |
| `components/search` | 2 | 22 | 4 | 1 | 4 | 10 | 3 | 44 | 1 |
| `components/docs` | 7 | 25 | 6 | 1 | 0 | 9 | 1 | 42 | 11 |
| `(racine app)` | 1 | 19 | 5 | 2 | 0 | 14 | 0 | 40 | 4 |
| `components/content` | 5 | 28 | 4 | 0 | 0 | 8 | 0 | 40 | 0 |
| `components/pwa` | 4 | 18 | 4 | 4 | 3 | 6 | 4 | 39 | 11 |
| `pages/[categorySlug]` | 2 | 20 | 4 | 2 | 2 | 7 | 1 | 36 | 14 |
| `components/impact-score` | 5 | 22 | 2 | 1 | 1 | 9 | 0 | 35 | 1 |
| `components/share` | 3 | 12 | 4 | 1 | 0 | 9 | 1 | 27 | 3 |
| `pages/opendata` | 5 | 13 | 3 | 3 | 0 | 8 | 0 | 27 | 40 |
| `components/questions` | 4 | 11 | 1 | 0 | 0 | 8 | 0 | 20 | 2 |

## Limites

- Lecture par motifs, pas par un vrai analyseur : une construction rare peut échapper au comptage ou être mal classée.
- Valeurs calculées (calc(), clamp(), min(), max(), v-bind() en CSS, expressions Sass avec $variables, interpolations #{}) : comptées comme "calculée", "variable-sass" ou "interpolee", jamais décomposées. Une valeur Sass mêlant variable et longueur (ex. $spacer 16px) compte pour un seul jeton.
- Liaisons :style dont la valeur n'est pas une chaîne littérale (computed, ternaire sans chaîne, gabarit avec ${}) : comptées à part (40 propriétés), leurs valeurs ne sont pas lues. Les objets de style construits dans le script et passés par nom ne sont pas lus non plus.
- Classes : seules les classes écrites dans class et :class (chaînes) sont lues ; une classe construite par concaténation ou passée par prop échappe au comptage.
- Rayons et ombres par défaut des composants Vuetify (variables Sass internes) et props globales (defaults) ne sont pas comptés.
- Noms de couleurs CSS : cherchés seulement dans les propriétés de couleur, les propriétés personnalisées (--x) et les variables Sass. Les couleurs hex dans les chaînes de script peuvent inclure de faux positifs (ancre #add, #cafe).
- Icônes : les noms mdi-* sont cherchés dans tout le texte (templates, scripts, .ts). Un nom construit par concaténation donne un nom partiel. Les icônes venues des données (API, YAML des verticales, contenus) ne sont pas vues.
- Animations : dans une transition raccourcie, le premier temps est la durée, le second le délai. Les transitions JS (GSAP, Web Animations) ne sont pas lues.
- Équivalent px des rem à base 16 ; em et % ne sont pas convertis. Les espacements sont comptés par jeton (padding: 8px 16px donne deux valeurs) ; le lint compte par déclaration.
- Arrondis : une valeur de 999px ou plus est rangée avec la pilule (9999px) de Vuetify.
- Registre d'icônes : "sans usage trouvé" est une borne haute, car les noms venus des données ne sont pas vus.
- Faits Vuetify ($spacer, $rounded, élévations 0 à 5) relevés dans vuetify 4.1.5 (node_modules du dépôt principal) et 4.2.3 (version de frontend/package.json, paquet npm) : identiques.

## Vérification manuelle

Section ajoutée à la main après la génération (elle disparaît si on relance le script). Contrôle par `grep` le 2026-12-04, sur 10 valeurs prises dans des catégories et des sources différentes.

| Valeur contrôlée | Inventaire (occurrences, fichiers) | grep | Écart |
| --- | --- | --- | --- |
| `0.35rem` dans `margin*`, `padding*`, `gap` (blocs sass, scss, css) | 50, 32 | 50, 32 | aucun |
| Équivalent px de `0.35rem` | 5.6 px, hors échelle 4 px | 0.35 x 16 = 5.6 | aucun |
| `mdi-arrow-right` (templates et scripts) | 20, 18 | 20, 18 | aucun |
| Classe utilitaire `mb-4` | 62, 33 | 62 | aucun |
| Prop `elevation` à 6 (`elevation="6"`, `:elevation="6"`) | 10, 9 | 10 | aucun |
| Prop `rounded="xl"` | 59, 42 | 59, 42 | aucun |
| `font-size: 0.95rem` | 67, 53 | 68, 54 | grep compte aussi `--v-list-item-title-font-size: 0.95rem` (`components/docs/DocsTreeItem.vue:64`), une propriété personnalisée : l'inventaire a raison |
| `#ffffff` dans les styles | 8, 6 | 11 lignes | les 3 lignes en plus sont dans des `<script>` (`ProductPriceSection.vue:1380` et `:1512`, `NudgerCard.vue:49`), comptées dans "couleurs dans les scripts" |
| `@keyframes` | 10, 6 fichiers | 10, 6 fichiers | aucun |
| `<v-icon size="small">` | 32 | 17 ligne à ligne, 32 en lisant les balises sur plusieurs lignes | grep rate les balises sur plusieurs lignes |

Contrôles croisés avec le lint (`docs/design/outils/lint/README.md`) : 35 hex, 6 noms de couleur et 102 `rgb()`/`rgba()` littéraux des deux côtés ; 61 couleurs dans les scripts des deux côtés. Le premier passage ESLint en trouvait 62 : `'&#039;'` (entité HTML, `TextContent.vue:42`) passait pour un hex. Le motif exclut maintenant `&#`, dans l'inventaire comme dans le lint.

## Constats à transmettre

- 23 props `elevation` ou `hover-elevation` au-dessus de 5 (6, 8, 10, 12, 14, 16) : Vuetify 4 ne génère `.elevation-N` que de 0 à 5 et le projet n'en définit pas d'autre. Ces ombres ne s'affichent pas.
- 4 icônes utilisées sont absentes du registre `app/utils/mdi-icons.ts`, donc rendues vides : `mdi-sparkles` (`HomeHeroHighlights.vue:514`), `mdi-emoticon-thought` (`FeedbackIssueList.vue:54`), `mdi-leaf-outline` (`pages/index.vue:353`), `mdi-navigation-private` (`The-mobile-menu.vue:362`).
- Tailles d'icônes : 18 tailles en px (de 12 à 84, 18 et 20 en tête) plus `small` (32) et `large` (2) : pas d'échelle d'icônes.
- 58 fichiers animés (durée de plus de 1 ms ou `@keyframes`) sans `prefers-reduced-motion` local ; 10 fichiers le gèrent. La classe `.accessibility-reduced-motion` coupe les animations, mais `utils/accessibilityLayout.ts` la pose avec le réglage d'agrandissement du site, pas selon la préférence du système.
- Tailles de police : 104 valeurs distinctes, presque toutes en rem (0.95rem, 0.85rem, 0.9rem, 0.875rem, 1.05rem en tête) : pas d'échelle typographique.
- Ombres : 133 valeurs CSS distinctes pour 197 occurrences.
