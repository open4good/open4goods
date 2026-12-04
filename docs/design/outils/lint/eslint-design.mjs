// GOU-3625 : bloc ESLint (config plate) de la DA, proposé pour frontend/eslint.config.mjs.
// Pas encore branché : on le fusionne quand le lot Fondations décide de l'activer.
//
// Signale en avertissement :
// - templates Vue (vue/no-restricted-syntax) : couleurs et longueurs px/rem en dur dans
//   style="..." et :style, couleurs hex ou rgb() dans les props *color (color, bg-color...) ;
// - scripts, .ts et <script> des .vue (no-restricted-syntax) : chaînes contenant une couleur
//   hex, rgb() ou hsl(), et longueurs en dur sous les clés de style (fontSize, padding...),
//   y compris les nombres des options ECharts (fontSize: 11).
//
// Aucun import : dans le projet, @nuxt/eslint-config charge déjà eslint-plugin-vue et
// vue-eslint-parser. Fusion : ajouter ...designBlocks à la fin de sharedOverrides dans
// frontend/eslint.config.mjs. Le projet n'utilise encore ni vue/no-restricted-syntax ni
// no-restricted-syntax : s'il les utilise un jour, regrouper les options dans une seule entrée
// (en config plate, la dernière entrée d'une règle remplace les options des précédentes).
//
// Chaque message commence par une étiquette [design/...] : run-lint.mjs compte par étiquette.

// Couleur dans une chaîne : hex de 3, 4, 6 ou 8 chiffres (pas une entité HTML &#039;), ou
// rgb()/hsl() à canaux littéraux.
const COULEUR =
  '((?<![&\\w])#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3,4})(?![0-9a-zA-Z_-])|\\b(?:rgb|hsl)a?\\(\\s*-?[\\d.])'
// Couleur nommée évidente après deux-points dans un style en ligne (color: white).
const COULEUR_NOMMEE = ':\\s*(?:white|black|red|blue|green|gr[ae]y|yellow|orange|purple|pink)\\b'
// Longueur non nulle en px ou rem (12px, 0.75rem), pas un morceau d'identifiant.
const LONGUEUR = '(?:^|[^\\w.-])(?=[\\d.]*[1-9])(?:\\d+\\.?\\d*|\\.\\d+)(?:px|rem)\\b'

const LIAISON_STYLE = "VAttribute[directive=true][key.name.name='bind'][key.argument.name='style']"
const STYLE_STATIQUE = "VAttribute[directive=false][key.name='style']"
const CLES_STYLE_JS =
  '/^(fontSize|font|gap|rowGap|columnGap|borderRadius|border(Top|Bottom)(Left|Right)Radius|(padding|margin)(Top|Right|Bottom|Left|Inline|Block|InlineStart|InlineEnd|BlockStart|BlockEnd)?)$/'
const CLES_STYLE_CSS =
  '/^(font-size|font|gap|row-gap|column-gap|border-radius|border-(top|bottom)-(left|right)-radius|(padding|margin)(-(top|right|bottom|left|inline|block|inline-start|inline-end|block-start|block-end))?)$/'

const message = {
  couleurStyle: '[design/couleur-style] Couleur en dur dans un style en ligne : utiliser une couleur du thème (rgb(var(--v-theme-...)) ou prop color).',
  tailleStyle: '[design/taille-style] Longueur px/rem en dur dans un style en ligne : utiliser une classe utilitaire ou un jeton (var(--...)).',
  couleurProp: '[design/couleur-prop] Couleur hex ou rgb() en dur dans une prop Vuetify : utiliser un nom de couleur du thème.',
  couleurScript: '[design/couleur-script] Couleur en dur dans le code : la lire dans le thème (useTheme(), palettes.ts) ou un jeton CSS.',
  tailleScript: '[design/taille-script] Taille en dur dans un objet de style : utiliser un jeton de l\'échelle.',
}

export const designBlocks = [
  {
    name: 'nudger/design/templates',
    files: ['app/**/*.vue'],
    rules: {
      'vue/no-restricted-syntax': [
        'warn',
        { selector: `${STYLE_STATIQUE}[value.value=/${COULEUR}/i]`, message: message.couleurStyle },
        { selector: `${STYLE_STATIQUE}[value.value=/${COULEUR_NOMMEE}/i]`, message: message.couleurStyle },
        { selector: `${STYLE_STATIQUE}[value.value=/${LONGUEUR}/]`, message: message.tailleStyle },
        { selector: `${LIAISON_STYLE} Literal[value=/${COULEUR}/i]`, message: message.couleurStyle },
        { selector: `${LIAISON_STYLE} TemplateElement[value.raw=/${COULEUR}/i]`, message: message.couleurStyle },
        { selector: `${LIAISON_STYLE} Literal[value=/${LONGUEUR}/]`, message: message.tailleStyle },
        { selector: `${LIAISON_STYLE} TemplateElement[value.raw=/${LONGUEUR}/]`, message: message.tailleStyle },
        {
          selector: `VAttribute[directive=false][key.name=/(^|-)color$/][value.value=/^\\s*(#|(rgb|hsl)a?\\()/i]`,
          message: message.couleurProp,
        },
        {
          selector: `VAttribute[directive=true][key.name.name='bind'][key.argument.name=/(^|-)color$/] Literal[value=/^\\s*${COULEUR}/i]`,
          message: message.couleurProp,
        },
      ],
    },
  },
  {
    name: 'nudger/design/scripts',
    files: ['app/**/*.ts', 'app/**/*.vue'],
    ignores: ['app/**/*.spec.ts', 'app/tests/**'],
    rules: {
      'no-restricted-syntax': [
        'warn',
        { selector: `Literal[value=/${COULEUR}/i]`, message: message.couleurScript },
        { selector: `TemplateElement[value.raw=/${COULEUR}/i]`, message: message.couleurScript },
        { selector: `Property[key.name=${CLES_STYLE_JS}] > Literal[raw=/^['"]?\\s*-?(?=[\\d.]*[1-9])[\\d.]/]`, message: message.tailleScript },
        { selector: `Property[key.value=${CLES_STYLE_CSS}] > Literal[raw=/^['"]?\\s*-?(?=[\\d.]*[1-9])[\\d.]/]`, message: message.tailleScript },
      ],
    },
  },
]

export default designBlocks
