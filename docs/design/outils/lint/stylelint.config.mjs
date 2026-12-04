// GOU-3625 : garde-fou stylelint de la DA (proposition, pas encore branchée sur le projet).
//
// Interdit, hors fichiers de variables :
// - les couleurs en dur : hex, rgb()/rgba()/hsl()/hsla() à canaux littéraux, noms CSS ;
//   rgb(var(--v-theme-x)) et rgba(var(--v-theme-x), 0.5) restent permis (couleurs du thème) ;
// - les tailles de police en px, rem ou pt ;
// - les espacements (margin*, padding*, gap) hors de l'échelle 4 px ;
// - les espacements non tokenisés (cible finale : var(--...) ou variable Sass).
//
// Fichiers lus : .vue (postcss-html), .scss (postcss-scss), .sass et lang="sass" (conversion en SCSS,
// via syntaxe-sass.mjs), .css. Toutes les règles sont en avertissement : voir README.md.
//
// Lancement : node docs/design/outils/lint/run-lint.mjs (installe les outils hors du projet).
// Dépendances : stylelint@16, postcss-html, postcss-scss,
// stylelint-declaration-strict-value.

import { fileURLToPath } from 'node:url'

const ici = chemin => fileURLToPath(new URL(chemin, import.meta.url))

// Racine du frontend. A changer si ce fichier est déplacé dans frontend/.
const FRONTEND = ici('../../../../frontend/')

// Fichiers de variables autorisés : ils portent les valeurs de référence. Même liste que
// FICHIERS_DE_VARIABLES dans docs/design/outils/inventaire-echelles.mjs.
export const FICHIERS_DE_VARIABLES = [
  'config/theme/**',
  'app/assets/sass/vuetify-settings.scss',
  'app/assets/sass/base/_variables.sass',
  'app/assets/sass/base/_vuetify-colors.scss',
]

// Propriétés d'espacement (les positions top/right/bottom/left et inset ne sont pas des
// espacements).
const ESPACEMENT =
  '/^(margin|padding)(-(top|right|bottom|left|inline|block|inline-start|inline-end|block-start|block-end))?$|^(row-|column-|grid-|grid-row-|grid-column-)?gap$/'

// Longueur en px qui n'est pas un multiple de 4 (6px, 10px, 1.5px...).
const PX_HORS_ECHELLE =
  '/(?<![\\w.$#-])-?(?!(?:\\d*[02468][048]|\\d*[13579][26]|[048])(?:\\.0+)?px)(?:\\d+\\.?\\d*|\\.\\d+)px\\b/'
// Longueur en rem qui ne tombe pas sur un multiple de 4 px (0.35rem, 0.6rem, 1.125rem...).
const REM_HORS_ECHELLE =
  '/(?<![\\w.$#-])-?(?!\\d*(?:\\.(?:0+|250*|50*|750*))?rem)(?:\\d+\\.?\\d*|\\.\\d+)rem\\b/'
// rgb()/rgba()/hsl()/hsla() dont le premier canal est un nombre (pas var(--...) ni $x).
const FONCTION_COULEUR_LITTERALE = '/\\b(rgba?|hsla?)\\(\\s*-?[\\d.]/i'
// Valeur d'espacement faite seulement de jetons : 0, auto, var(--...), $variable.
const ESPACEMENT_TOKENISE =
  '/^(\\s*(0|auto|inherit|initial|unset|revert|-?var\\([^)]*\\)|-?([\\w-]+\\.)?\\$[\\w-]+)(\\s*!important)?)+\\s*$/'

const severity = 'warning'

export default {
  defaultSeverity: severity,
  plugins: ['stylelint-declaration-strict-value'],
  ignoreFiles: [
    ...FICHIERS_DE_VARIABLES.map(fichier => `${FRONTEND}${fichier}`),
    '**/node_modules/**',
    '**/.nuxt/**',
    '**/.output/**',
  ],
  overrides: [
    { files: ['**/*.vue'], customSyntax: ici('./syntaxe-vue.mjs') },
    { files: ['**/*.scss'], customSyntax: 'postcss-scss' },
    { files: ['**/*.sass'], customSyntax: ici('./syntaxe-sass.mjs') },
  ],
  rules: {
    'color-no-hex': [
      true,
      {
        severity,
        message: hex => `[couleur-hex] Couleur "${hex}" en dur : utiliser une couleur du thème (rgb(var(--v-theme-...))).`,
      },
    ],
    'color-named': [
      'never',
      {
        severity,
        message: nom => `[couleur-nom] Couleur nommée "${nom}" en dur : utiliser une couleur du thème.`,
      },
    ],
    'declaration-property-value-disallowed-list': [
      {
        '/.*/': [FONCTION_COULEUR_LITTERALE],
        [ESPACEMENT]: [PX_HORS_ECHELLE, REM_HORS_ECHELLE],
      },
      {
        severity,
        message: (propriete, valeur) =>
          /^(margin|padding|gap|row-gap|column-gap|grid-)/.test(propriete) && !/(rgb|hsl)a?\(\s*-?[\d.]/i.test(valeur)
            ? `[espacement-hors-echelle] "${valeur}" pour "${propriete}" : hors de l'échelle 4 px.`
            : `[couleur-fonction] "${valeur}" pour "${propriete}" : couleur rgb()/hsl() en dur, utiliser rgb(var(--v-theme-...)).`,
      },
    ],
    'declaration-property-unit-disallowed-list': [
      {
        'font-size': ['px', 'rem', 'pt'],
        font: ['px', 'rem', 'pt'],
      },
      {
        severity,
        message: (propriete, unite) =>
          `[police-taille] Unité "${unite}" en dur pour "${propriete}" : utiliser une taille de l'échelle typographique (var(--...)).`,
      },
    ],
    'scale-unlimited/declaration-strict-value': [
      [ESPACEMENT],
      {
        severity,
        ignoreFunctions: false,
        ignoreValues: [ESPACEMENT_TOKENISE],
        disableFix: true,
        message: '[espacement-non-tokenise] "${value}" pour "${property}" : utiliser un jeton d\'espacement (var(--...) ou variable Sass).',
      },
    ],
  },
}
