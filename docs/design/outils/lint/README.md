# Garde-fou de lint de la DA (GOU-3625, GOU-3880)

Lot D de la DA phase 3 ; aucun des 14 choix de Goulven du 07/12/2026 ne porte sur le lint ([`../../lint.md`](../../lint.md)). Le lot Fondations l'a branché en avertissement (GOU-3880, étape 1 du plan d'activation) : la config vit dans `frontend/`, ce dossier en garde la documentation, les mesures et le plan d'activation.

## Fichiers

| Fichier | Rôle |
| --- | --- |
| `frontend/stylelint.config.mjs` | Config stylelint 16 : couleurs, tailles de police et espacements en dur dans `.vue`, `.scss`, `.sass`, `.css`. |
| `frontend/config/lint/syntaxe-vue.mjs` | Syntaxe des `.vue` : postcss-html, avec `syntaxe-sass.mjs` pour `lang="sass"` et postcss-scss pour `lang="scss"`. |
| `frontend/config/lint/syntaxe-sass.mjs` | Syntaxe du Sass indenté : conversion en SCSS ligne à ligne, puis postcss-scss. |
| `frontend/config/lint/eslint-design.mjs` | Bloc ESLint (config plate) : couleurs et longueurs en dur dans `style`, `:style`, props `*color` et scripts. Ajouté à la fin de `sharedOverrides` dans `frontend/eslint.config.mjs`. |
| `frontend/scripts/lint-design.mjs` | Compteur (`pnpm lint:design`) : lance les deux linters sur `frontend/app`, compte les avertissements. |

Mesure du 2026-12-04 : `docs/design/maquettes/echelles/mesures/violations-lint-2026-12-04.json`. Inventaire des valeurs en dur : `docs/design/maquettes/echelles/mesures/inventaire-2026-12-04.md`.

## Lancer

Depuis `frontend/`, outils en devDependencies (versions figées dans `package.json`) :

- `pnpm lint` : ESLint du projet, avertissements `[design/...]` compris. Il n'échoue que sur ses erreurs.
- `pnpm lint:style` : stylelint sur `app/**/*.{vue,scss,sass,css}`, un avertissement par ligne, sans `--max-warnings` : code de sortie 0 tant qu'il n'y a que des avertissements.
- `pnpm lint:design` : le compteur. Il lance stylelint, puis ESLint avec la config du projet réduite aux deux règles du bloc (`ruleFilter`). Il imprime les tableaux par famille, par étiquette et par répertoire, et les ajoute au résumé du job CI (`$GITHUB_STEP_SUMMARY`). `--json <fichier>` écrit aussi le JSON des comptes (mesure datée), `--summary <fichier>` choisit le fichier de résumé.

`pnpm lint` ne lance pas stylelint : 2 500 avertissements à chaque lint noieraient les erreurs. Le compteur n'échoue jamais sur des avertissements. Il échoue si un outil plante, si une option stylelint est invalide ou si aucun fichier n'est lu. Une erreur d'analyse est listée dans le résumé et annoncée en `::warning::`, sans échec.

CI : l'étape "Design lint counter" du job `build` de `.github/workflows/frontend-pr.yml` lance `pnpm lint:design` après `pnpm lint`, à chaque PR qui touche le frontend.

Avec la config du projet, un commentaire `eslint-disable` qui cite `no-restricted-syntax` ou `vue/no-restricted-syntax` masque l'avertissement : il sort alors du compteur.

## Ce que la config couvre

Toutes les règles sont en avertissement (`warning` pour stylelint, `warn` pour ESLint). Chaque message commence par une étiquette entre crochets : le comptage se fait par étiquette.

| Étiquette | Outil, règle | Ce qui est signalé |
| --- | --- | --- |
| `couleur-hex` | stylelint, `color-no-hex` | `#fff`, `#00a1c2`... |
| `couleur-nom` | stylelint, `color-named` | `white`, `black`, `red`... (`transparent` et `currentColor` restent permis) |
| `couleur-fonction` | stylelint, `declaration-property-value-disallowed-list` | `rgb()`, `rgba()`, `hsl()`, `hsla()` dont le premier canal est un nombre. `rgb(var(--v-theme-x))` et `rgba(var(--v-theme-x), 0.5)` restent permis. |
| `police-taille` | stylelint, `declaration-property-unit-disallowed-list` | `font-size` et `font` en `px`, `rem` ou `pt`, y compris dans `clamp()` (une violation par unité). |
| `espacement-hors-echelle` | stylelint, `declaration-property-value-disallowed-list` | `margin*`, `padding*`, `gap`, `row-gap`, `column-gap` avec une longueur px ou rem qui n'est pas un multiple de 4 px (6px, 0.35rem, 1.125rem). |
| `espacement-non-tokenise` | stylelint, `scale-unlimited/declaration-strict-value` | Les mêmes propriétés avec une valeur qui n'est pas faite que de `0`, `auto`, `var(--...)` ou `$variable`. C'est la cible finale. |
| `design/couleur-style` | ESLint, `vue/no-restricted-syntax` | Couleur hex, `rgb()`, `hsl()` ou nom évident dans `style="..."` ou dans une chaîne de `:style`. |
| `design/taille-style` | ESLint, `vue/no-restricted-syntax` | Longueur px ou rem non nulle dans `style="..."` ou dans une chaîne de `:style` (toutes propriétés : `width`, `max-width` compris). |
| `design/couleur-prop` | ESLint, `vue/no-restricted-syntax` | Hex ou `rgb()` dans une prop `color`, `bg-color`, `base-color`... |
| `design/couleur-script` | ESLint, `no-restricted-syntax` | Chaîne de `.ts` ou de `<script>` qui contient une couleur hex, `rgb()` ou `hsl()` (options ECharts, couleurs de graphiques). |
| `design/taille-script` | ESLint, `no-restricted-syntax` | Longueur en dur sous une clé de style (`fontSize`, `padding*`, `margin*`, `gap`, `borderRadius`), nombres compris (`fontSize: 11` des options ECharts). |

Choix des règles :

- `function-disallowed-list` n'est pas utilisée : elle interdirait aussi `rgb(var(--v-theme-x))`, la forme normale des couleurs du thème (1605 occurrences dans l'inventaire). Le motif de `couleur-fonction` ne vise que les canaux littéraux.
- `vue/no-restricted-static-attribute` est déjà prise dans `frontend/eslint.config.mjs` (règle `appear` des transitions). En config plate, une seconde entrée remplacerait la première : le bloc passe par `vue/no-restricted-syntax` et `no-restricted-syntax`, que le projet n'utilise pas encore.
- Cette même entrée porte aussi, en erreur, la garde des couleurs de thème `text-*` (GOU-4144) : Vuetify retire le préfixe `text-` d'une prop `color`, donc la clé `text-neutral-secondary` s'écrit `color="text-text-neutral-secondary"` ; `color="text-neutral-secondary"` échoue au lint (test : `frontend/config/lint/vuetify-text-color.spec.ts`). Les liaisons `:color` ne sont pas lues.
- stylelint 16 comme demandé ; la version 18 est sortie, le plugin `stylelint-declaration-strict-value` 1.13 la prend en charge (`>=16 <=18`).

Fichiers lus par stylelint :

- `.vue` : blocs `<style>` (css, scss, postcss, sass indenté) et attributs `style="..."` statiques, via postcss-html ;
- `.scss` : postcss-scss ;
- `.sass` et `<style lang="sass">` : `syntaxe-sass.mjs` ;
- `.css` : analyseur par défaut (aucun fichier aujourd'hui).

Le Sass indenté est couvert : 126 des 228 blocs `<style>` des `.vue` et les 8 fichiers `.sass`. postcss-sass, la syntaxe par défaut de postcss-html pour `lang="sass"`, plante dans postcss-html et arrête tout le lint. sass-parser (Dart Sass) lit bien le Sass indenté, mais ses noeuds viennent d'une autre copie de postcss et perdent `decl.prop` une fois rattachés au document de postcss-html ; il refuse aussi `0%, 100%` dans `@keyframes`. `syntaxe-sass.mjs` convertit donc le Sass indenté en SCSS sans bouger les lignes ni les colonnes (il ajoute `{`, `;` et `}` en fin de ligne). Contrôle du 2026-12-04 : les 134 sources indentées passent sans erreur, et sur les 131 que sass-parser accepte, le nombre de déclarations est le même bloc par bloc.

## Ce qu'elle ne couvre pas

- Arrondis, ombres, durées et courbes d'animation : pas de règle tant que les échelles et jetons n'existent pas. L'inventaire les compte. Quand les jetons existent, ajouter `scale-unlimited/declaration-strict-value` sur `/radius$/`, `box-shadow`, `transition-duration`, `animation-duration`.
- Couleurs Material dans les props et classes Vuetify (`color="grey"`, `bg-white`, `text-grey-darken-1`) : 17 occurrences dans l'inventaire. Règle possible plus tard : `vue/no-restricted-static-attribute` sur `color` avec une liste de noms.
- Valeurs calculées dans le script puis passées à `:style` par nom (`:style="cardStyle"`), `v-bind()` dans le CSS, interpolations Sass `#{}` et fonctions Sass sur variables (`rgba($noir, 0.1)`) : non lues.
- Couleurs écrites en nombre dans le code (`0xffffff`) : non lues.
- `font-size` en `em` ou `%` : permis (5 occurrences en `em`).
- `inset`, `top`, `right`, `bottom`, `left` : positions, pas des espacements.
- `--fix` : interdit, même quand stylelint annonce des avertissements "fixable". Sur le Sass indenté (`.sass`, `<style lang="sass">`), il réécrirait le fichier en SCSS.
- `frontend/server`, `frontend/content` et les composants hors `frontend/app` ne sont pas lus.
- Attributs `style="..."` statiques : lus par stylelint (postcss-html) et par ESLint. Une couleur peut donc compter deux fois (1 cas au 2026-12-04, `ProductPriceEmptyCard.vue`). Pour les longueurs, ESLint couvre toutes les propriétés, stylelint seulement espacements et polices.
- Sass indenté : colonnes décalées sur les lignes `+mixin` et `=mixin` (réécrites en `@include` et `@mixin`). Les numéros de ligne restent justes.

## Fichiers de variables autorisés

Ignorés par stylelint (`ignoreFiles`) et comptés à part par l'inventaire. Même liste dans `frontend/stylelint.config.mjs` et `docs/design/outils/inventaire-echelles.mjs` : garder les deux à jour.

- `frontend/config/theme/**` (`palettes.ts`, `assets.ts`) ;
- `frontend/app/assets/sass/vuetify-settings.scss` ;
- `frontend/app/assets/sass/base/_variables.sass` ;
- `frontend/app/assets/sass/base/_vuetify-colors.scss`.

Le futur fichier de jetons (espacements, typographie, rayons) du lot Fondations s'ajoute à cette liste.

## Compteur de départ (GOU-3880)

Commit `c0632bf18d` (main du 2026-12-08), `pnpm lint:design` : 2 580 avertissements, dont 2 497 stylelint (215 fichiers touchés sur 275) et 83 ESLint (19 sur 642).

| Famille | Étiquettes | Avertissements |
| --- | --- | --- |
| Espacements | `espacement-non-tokenise` (1 468), `espacement-hors-echelle` (263) | 1 731 |
| Tailles de police | `police-taille` | 633 |
| Couleurs | `couleur-fonction` (92), `couleur-hex` (35), `couleur-nom` (6), `design/couleur-style` (1) | 134 |
| ECharts et scripts | `design/couleur-script` (61), `design/taille-script` (6) | 67 |
| Longueurs en ligne | `design/taille-style` | 15 |

L'ancien script de mesure donne les mêmes comptes sur ce commit, étiquette par étiquette et répertoire par répertoire. Écart avec la mesure du 2026-12-04 : +56 stylelint, tous dans `components/domains` (404 au lieu de 348), car main a changé 122 fichiers de `frontend/app` depuis `289040c0b3`. ESLint lit 642 fichiers au lieu de 643 : la config du projet ignore `app/public/contrib-gateway.js`, qui n'avait aucun avertissement.

## Mesure du 2026-12-04

Commit `289040c0b3`. stylelint 16.26.1, postcss-html 2.0.1, postcss-scss 4.0.9, stylelint-declaration-strict-value 1.13.0. ESLint 10.14.0, eslint-plugin-vue 10.12.1, vue-eslint-parser 10.5.1, @typescript-eslint/parser 8.72.2, typescript 6.0.3 (versions de `frontend/package.json`, installées hors du projet ; le `node_modules` du dépôt principal a ESLint 10.6.0 et eslint-plugin-vue 10.9.2). Aucune erreur d'analyse.

Unités : stylelint compte une violation par déclaration, sauf `police-taille` (une par unité) et `couleur-hex` ou `couleur-nom` (une par couleur). ESLint compte une violation par noeud. `espacement-hors-echelle` est inclus dans `espacement-non-tokenise` : une même déclaration peut porter les deux.

### stylelint : 2441 violations, 210 fichiers touchés sur 270 analysés

| Étiquette | Règle | Violations |
| --- | --- | --- |
| `espacement-non-tokenise` | `scale-unlimited/declaration-strict-value` | 1441 |
| `police-taille` | `declaration-property-unit-disallowed-list` | 616 |
| `espacement-hors-echelle` | `declaration-property-value-disallowed-list` | 251 |
| `couleur-fonction` | `declaration-property-value-disallowed-list` | 92 |
| `couleur-hex` | `color-no-hex` | 35 |
| `couleur-nom` | `color-named` | 6 |

| Répertoire | `espacement-non-tokenise` | `police-taille` | `espacement-hors-echelle` | `couleur-fonction` | `couleur-hex` | `couleur-nom` | Total |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `components/product` | 335 | 156 | 76 | 47 | 23 | 5 | 642 |
| `components/domains` | 215 | 108 | 23 | 2 | 0 | 0 | 348 |
| `components/shared` | 164 | 75 | 44 | 12 | 4 | 0 | 299 |
| `components/category` | 166 | 59 | 30 | 4 | 2 | 0 | 261 |
| `components/nudge-tool` | 76 | 18 | 24 | 4 | 0 | 0 | 122 |
| `components/home` | 38 | 21 | 7 | 8 | 1 | 0 | 75 |
| `components/pages` | 47 | 8 | 7 | 3 | 0 | 0 | 65 |
| `pages/compare` | 40 | 11 | 2 | 0 | 0 | 0 | 53 |
| `components/docs` | 35 | 12 | 4 | 1 | 0 | 0 | 52 |
| `pages/[categorySlug]` | 37 | 11 | 2 | 1 | 0 | 0 | 51 |
| `pages/search` | 28 | 12 | 4 | 1 | 0 | 0 | 45 |
| `components/impact-score` | 22 | 15 | 7 | 0 | 0 | 0 | 44 |
| `(racine app)` | 24 | 16 | 2 | 0 | 0 | 0 | 42 |
| `assets/sass` | 18 | 11 | 3 | 3 | 2 | 0 | 37 |
| `components/search` | 17 | 12 | 4 | 1 | 2 | 0 | 36 |
| `components/pwa` | 19 | 7 | 3 | 3 | 1 | 0 | 33 |
| `components/content` | 24 | 8 | 0 | 0 | 0 | 0 | 32 |
| `pages/opendata` | 18 | 11 | 0 | 0 | 0 | 0 | 29 |
| `components/share` | 12 | 9 | 2 | 1 | 0 | 0 | 24 |
| `components/cms` | 17 | 4 | 0 | 0 | 0 | 0 | 21 |
| `components/questions` | 10 | 8 | 0 | 0 | 0 | 0 | 18 |
| `pages/(racine)` | 11 | 5 | 1 | 0 | 0 | 0 | 17 |
| `pages/ai-assistant` | 11 | 5 | 0 | 0 | 0 | 0 | 16 |
| `pages/ranking-and-listing` | 10 | 2 | 1 | 0 | 0 | 0 | 13 |
| `pages/impact-score` | 9 | 0 | 2 | 1 | 0 | 0 | 12 |
| `pages/contact` | 4 | 3 | 2 | 0 | 0 | 1 | 10 |
| `components/dataviz` | 5 | 3 | 0 | 0 | 0 | 0 | 8 |
| `pages/feedback` | 4 | 4 | 0 | 0 | 0 | 0 | 8 |
| `pages/releases` | 5 | 0 | 0 | 0 | 0 | 0 | 5 |
| `pages/share` | 5 | 0 | 0 | 0 | 0 | 0 | 5 |
| `layouts/(racine)` | 4 | 0 | 0 | 0 | 0 | 0 | 4 |
| `pages/partners` | 3 | 1 | 0 | 0 | 0 | 0 | 4 |
| `components/metriks` | 1 | 1 | 1 | 0 | 0 | 0 | 3 |
| `pages/blog` | 2 | 0 | 0 | 0 | 0 | 0 | 2 |
| `pages/opensource` | 2 | 0 | 0 | 0 | 0 | 0 | 2 |
| `pages/questions` | 2 | 0 | 0 | 0 | 0 | 0 | 2 |
| `pages/categories` | 1 | 0 | 0 | 0 | 0 | 0 | 1 |

`(racine app)` : `app.vue` et `error.vue`. `pages/(racine)` : fichiers posés directement dans `pages/` (dont `index.vue`).

### ESLint : 83 violations, 19 fichiers touchés sur 628 analysés

| Étiquette | Règle | Violations |
| --- | --- | --- |
| `design/couleur-script` | `no-restricted-syntax` | 61 |
| `design/taille-style` | `vue/no-restricted-syntax` | 15 |
| `design/taille-script` | `no-restricted-syntax` | 6 |
| `design/couleur-style` | `vue/no-restricted-syntax` | 1 |

| Répertoire | `design/couleur-script` | `design/taille-style` | `design/taille-script` | `design/couleur-style` | Total |
| --- | --- | --- | --- | --- | --- |
| `components/product` | 34 | 3 | 2 | 1 | 40 |
| `components/metriks` | 13 | 3 | 2 | 0 | 18 |
| `components/dataviz` | 13 | 0 | 1 | 0 | 14 |
| `components/home` | 0 | 6 | 0 | 0 | 6 |
| `components/shared` | 1 | 1 | 1 | 0 | 3 |
| `pages/auth` | 0 | 1 | 0 | 0 | 1 |
| `pages/search` | 0 | 1 | 0 | 0 | 1 |

628 fichiers analysés : tous les `.vue` et `.ts` de `app/`, tests compris ; les règles de design ignorent `*.spec.ts` et `app/tests/**`. Aucun `:style` à valeur littérale signalé : les liaisons `:style` du projet passent des valeurs calculées.

Contrôles croisés avec l'inventaire : 35 hex, 6 noms et 102 `rgb()`/`rgba()` littéraux des deux côtés ; 61 couleurs dans les scripts des deux côtés.

## Plan d'activation

1. **Lot Fondations : avertissement, sans bloquer la CI.** Fait (GOU-3880).
   - devDependencies de `frontend/package.json` : `stylelint` 16.26.1, `postcss-html` 2.0.1, `postcss-scss` 4.0.9, `stylelint-declaration-strict-value` 1.13.0.
   - Config stylelint et syntaxes dans `frontend/`, scripts `lint:style` et `lint:design`.
   - `designBlocks` à la fin de `sharedOverrides` dans `frontend/eslint.config.mjs`.
   - Compteur dans le résumé du job CI de chaque PR frontend. Le compteur ne doit pas monter ; à chaque lot, garder une mesure datée : `pnpm lint:design --json ../docs/design/maquettes/echelles/mesures/violations-lint-AAAA-MM-JJ.json`.
   - Ordre conseillé : couleurs d'abord (133 violations stylelint et 62 ESLint, palette déjà en place), puis espacements hors échelle (251), puis tailles de police (616, il faut d'abord l'échelle typographique), puis espacements non tokenisés (1441, il faut les jetons `--space-*`).
2. **Un répertoire à 0 passe en erreur pour la règle concernée.** Bloc `overrides` par répertoire dans la config stylelint (et bloc `files` dans ESLint), avec les mêmes options et `severity: 'error'`. En stylelint, une règle redéfinie dans `overrides` remplace ses options : recopier les options, pas seulement la sévérité. Exemple :

   ```js
   // Sortir l'objet rules de export default dans une constante regles, puis :
   const enErreur = ([option, secondaires]) => [option, { ...secondaires, severity: 'error' }]

   export default {
     // ...
     rules: regles,
     overrides: [
       // ...les trois blocs customSyntax,
       {
         files: ['app/pages/blog/**', 'app/components/cms/**'],
         rules: {
           'color-no-hex': enErreur(regles['color-no-hex']),
           'color-named': enErreur(regles['color-named']),
         },
       },
     ],
   }
   ```

   Au 2026-12-04, 23 répertoires sont déjà à 0 pour les couleurs (stylelint et ESLint), dont `components/cms`, `components/content`, `components/impact-score`, `components/questions`, `pages/compare`, `pages/opendata` : ils peuvent passer en erreur dès l'activation. 19 sont à 0 pour `espacement-hors-echelle`, 12 pour `police-taille`.
3. **Fin : bloquant partout.** `defaultSeverity: 'error'`, toutes les règles en erreur, `--max-warnings 0` en CI. Retirer `espacement-hors-echelle` quand `espacement-non-tokenise` est à 0 : la seconde inclut la première.
