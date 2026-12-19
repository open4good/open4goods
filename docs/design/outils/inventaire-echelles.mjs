#!/usr/bin/env node
// GOU-3625 : inventaire des valeurs en dur du frontend Nudger, pour poser les échelles de la DA
// (espacements, arrondis, ombres, animations, icônes, tailles de police, couleurs).
//
// Usage : node docs/design/outils/inventaire-echelles.mjs [racine du frontend] [fichier json de sortie]
//
// - racine du frontend : par défaut le dossier frontend/ du dépôt ;
// - fichier json de sortie : par défaut docs/design/maquettes/echelles/mesures/inventaire-AAAA-MM-JJ.json.
//
// Le script lit frontend/app/** et frontend/config/theme/** sans rien modifier. Il écrit le JSON
// et imprime un résumé Markdown sur la sortie standard. Node 22 ou plus, sans dépendance externe.
//
// Ce qui est lu :
// - .vue : blocs <style> (css, scss, postcss, sass indenté), attributs style="..." et :style,
//   props Vuetify (rounded, elevation, size de v-icon, props *icon, props *color), classes
//   utilitaires (pa-*, ma-*, ga-*, rounded-*, elevation-*, bg-*, text-*), et dans les blocs
//   <script> les noms d'icônes mdi-* et les couleurs écrites dans des chaînes ;
// - .scss, .sass, .css : déclarations ;
// - .ts de app/ (hors tests) : noms d'icônes mdi-* et couleurs dans des chaînes ;
// - .ts de config/theme/ : fichiers de variables (couleurs comptées à part).

import { execFileSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const ICI = path.dirname(fileURLToPath(import.meta.url))
const DEPOT = path.resolve(ICI, '../../..')
const DATE = new Date().toISOString().slice(0, 10)
const RACINE = path.resolve(process.argv[2] ?? path.join(DEPOT, 'frontend'))
const SORTIE = path.resolve(
  process.argv[3] ??
    path.join(DEPOT, `docs/design/maquettes/echelles/mesures/inventaire-${DATE}.json`)
)

// Fichiers de variables autorisés : ils portent les valeurs de référence (palettes, réglages
// Vuetify, variables Sass). Leurs valeurs sont comptées à part et jamais comme "en dur".
// Même liste que ignoreFiles dans frontend/stylelint.config.mjs.
const FICHIERS_DE_VARIABLES = [
  'config/theme/',
  'app/assets/sass/vuetify-settings.scss',
  'app/assets/sass/base/_variables.sass',
  'app/assets/sass/base/_vuetify-colors.scss',
]

// Registre des icônes MDI (nom mdi-* vers chemin SVG de @mdi/js) : compté à part.
const REGISTRE_ICONES = 'app/utils/mdi-icons.ts'

// Vuetify 4 : $spacer vaut 4px (lib/styles/settings/_variables.scss, non surchargé par
// app/assets/sass/vuetify-settings.scss). La carte $spacers du projet est relue plus bas.
const SPACER_PX = 4
const ARRONDIS_VUETIFY = {
  0: '0',
  sm: '2px',
  '': '4px',
  md: '4px',
  lg: '8px',
  xl: '24px',
  pill: '9999px',
  circle: '50%',
  shaped: '24px 0',
}
const ARRONDIS_ECHELLE_VUETIFY = new Set(['0', '2px', '4px', '8px', '24px', '9999px', '50%'])
// Vuetify 4 ne génère .elevation-N que pour N de 0 à 5 (lib/styles/utilities/_elevation.scss).
const ELEVATION_MAX = 5
const DIRECTIONS_ARRONDI = {
  'rounded-top': 't',
  'rounded-end': 'e',
  'rounded-bottom': 'b',
  'rounded-start': 's',
  'rounded-top-start': 'ts',
  'rounded-top-end': 'te',
  'rounded-bottom-end': 'be',
  'rounded-bottom-start': 'bs',
}

// Couleurs nommées CSS (liste du module CSS Color 4), hors transparent et currentcolor.
const COULEURS_NOMMEES = new Set(
  (
    'aliceblue antiquewhite aqua aquamarine azure beige bisque black blanchedalmond blue ' +
    'blueviolet brown burlywood cadetblue chartreuse chocolate coral cornflowerblue cornsilk ' +
    'crimson cyan darkblue darkcyan darkgoldenrod darkgray darkgreen darkgrey darkkhaki ' +
    'darkmagenta darkolivegreen darkorange darkorchid darkred darksalmon darkseagreen ' +
    'darkslateblue darkslategray darkslategrey darkturquoise darkviolet deeppink deepskyblue ' +
    'dimgray dimgrey dodgerblue firebrick floralwhite forestgreen fuchsia gainsboro ghostwhite ' +
    'gold goldenrod gray green greenyellow grey honeydew hotpink indianred indigo ivory khaki ' +
    'lavender lavenderblush lawngreen lemonchiffon lightblue lightcoral lightcyan ' +
    'lightgoldenrodyellow lightgray lightgreen lightgrey lightpink lightsalmon lightseagreen ' +
    'lightskyblue lightslategray lightslategrey lightsteelblue lightyellow lime limegreen linen ' +
    'magenta maroon mediumaquamarine mediumblue mediumorchid mediumpurple mediumseagreen ' +
    'mediumslateblue mediumspringgreen mediumturquoise mediumvioletred midnightblue mintcream ' +
    'mistyrose moccasin navajowhite navy oldlace olive olivedrab orange orangered orchid ' +
    'palegoldenrod palegreen paleturquoise palevioletred papayawhip peachpuff peru pink plum ' +
    'powderblue purple rebeccapurple red rosybrown royalblue saddlebrown salmon sandybrown ' +
    'seagreen seashell sienna silver skyblue slateblue slategray slategrey snow springgreen ' +
    'steelblue tan teal thistle tomato turquoise violet wheat white whitesmoke yellow yellowgreen'
  ).split(' ')
)

// Propriétés qui portent une couleur : seules leurs valeurs sont fouillées pour les noms de
// couleurs (les hex et rgb()/hsl() littéraux sont cherchés dans toutes les déclarations).
const PROPRIETE_COULEUR =
  /^(--|\$)|^(color|background|background-color|background-image|border|border-(top|right|bottom|left|block|inline)(-(start|end))?|border(-(top|right|bottom|left|block|inline)(-(start|end))?)?-color|outline|outline-color|box-shadow|text-shadow|fill|stroke|caret-color|accent-color|column-rule|column-rule-color|text-decoration|text-decoration-color|text-emphasis-color|filter|backdrop-filter|stop-color|flood-color|lighting-color|scrollbar-color|mask|mask-image)$/

// Couleurs Material connues de Vuetify (props color="grey", classes bg-white...).
const COULEURS_MATERIAL =
  /^(red|pink|purple|deep-purple|indigo|blue|light-blue|cyan|teal|green|light-green|lime|yellow|amber|orange|deep-orange|brown|blue-grey|grey|black|white|shades-black|shades-white)(-(lighten|darken|accent)-\d)?$/
// Couleurs de thème fournies par Vuetify en plus de la palette du projet.
const COULEURS_THEME_VUETIFY = [
  'background',
  'surface',
  'surface-bright',
  'surface-light',
  'surface-variant',
  'on-surface-variant',
  'primary-darken-1',
  'secondary-darken-1',
]

const PROPRIETE_ESPACEMENT =
  /^((margin|padding)(-(top|right|bottom|left|inline|block|inline-start|inline-end|block-start|block-end))?|gap|row-gap|column-gap|grid-gap|grid-row-gap|grid-column-gap)$/
const PROPRIETE_ARRONDI =
  /^border(-(top|bottom)-(left|right)|-(start|end)-(start|end))?-radius$/
const PROPRIETE_OMBRE = /^(box-shadow|text-shadow)$/
const PROPRIETE_ANIMATION =
  /^(transition|transition-duration|transition-timing-function|transition-delay|animation|animation-duration|animation-timing-function|animation-delay)$/
const COURBE =
  /^(ease|ease-in|ease-out|ease-in-out|linear|step-start|step-end|cubic-bezier\(.*\)|steps\(.*\)|linear\(.*\))$/
const DUREE = /^(-?(?:\d+\.?\d*|\.\d+))(ms|s)$/
const HEX = /(?<![&\w])#(?:[0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{4}|[0-9a-fA-F]{3})(?![0-9a-zA-Z_-])/g
const FONCTION_COULEUR = /\b(rgba?|hsla?)\(\s*((?:[^()]|\([^()]*\))*)\)/gi
const ICONE_MDI = /(?<![\w/.$-])mdi-[a-z0-9]+(?:-[a-z0-9]+)*/g

// ---------------------------------------------------------------------------------------------
// Compteurs
// ---------------------------------------------------------------------------------------------

// Compte une valeur : occurrences, fichiers distincts, sources et deux exemples fichier:ligne.
class Compteur {
  constructor() {
    this.valeurs = new Map()
  }

  ajouter(cle, ctx, extra = {}) {
    let entree = this.valeurs.get(cle)
    if (!entree) {
      entree = { valeur: cle, ...extra, occurrences: 0, fichiers: new Set(), sources: {}, exemples: [] }
      this.valeurs.set(cle, entree)
    }
    entree.occurrences += 1
    entree.fichiers.add(ctx.fichier)
    entree.sources[ctx.source] = (entree.sources[ctx.source] ?? 0) + 1
    if (entree.exemples.length < 2) entree.exemples.push(`${ctx.fichier}:${ctx.ligne}`)
  }

  get total() {
    let n = 0
    for (const e of this.valeurs.values()) n += e.occurrences
    return n
  }

  liste() {
    return [...this.valeurs.values()]
      .map(e => ({ ...e, fichiers: e.fichiers.size }))
      .sort((a, b) => b.occurrences - a.occurrences || String(a.valeur).localeCompare(String(b.valeur)))
  }
}

const incr = (objet, cle, n = 1) => {
  objet[cle] = (objet[cle] ?? 0) + n
}

const ESP = {
  css: new Compteur(),
  classes: new Compteur(),
  parType: {},
  proprietes: {},
}
const ARR = { css: new Compteur(), props: new Compteur(), classes: new Compteur(), parType: {} }
const OMB = {
  css: new Compteur(),
  props: new Compteur(),
  classes: new Compteur(),
  parType: {},
}
const ANI = {
  declarations: new Compteur(),
  durees: new Compteur(),
  delais: new Compteur(),
  courbes: new Compteur(),
  keyframes: new Compteur(),
  transitionsVue: new Compteur(),
  fichiersReducedMotion: new Set(),
  fichiersReducedMotionClasse: new Set(),
  fichiersAnimes: new Set(),
}
const ICO = {
  mdi: new Compteur(),
  tailles: new Compteur(),
  attributsSansEffet: new Compteur(),
  dynamiques: new Compteur(),
  alias: new Compteur(),
  svgInline: new Compteur(),
  mdiJs: new Compteur(),
  registre: new Set(),
}
const POL = { css: new Compteur(), parType: {} }
const COU = {
  enDur: new Compteur(),
  parType: {},
  tokenisees: new Compteur(),
  vuetifyTheme: new Compteur(),
  vuetifyMaterial: new Compteur(),
  vuetifyEnDur: new Compteur(),
  scripts: new Compteur(),
  variables: new Compteur(),
}
const STYLES_DYNAMIQUES = new Compteur()
const REPERTOIRES = new Map()
const CATEGORIES = ['espacements', 'arrondis', 'ombres', 'animations', 'taillesPolice', 'couleurs']

function repertoire(ctx) {
  let r = REPERTOIRES.get(ctx.groupe)
  if (!r) {
    r = { fichiers: new Set(), icones: 0, ...Object.fromEntries(CATEGORIES.map(c => [c, 0])) }
    REPERTOIRES.set(ctx.groupe, r)
  }
  r.fichiers.add(ctx.fichier)
  return r
}

function compterRepertoire(ctx, categorie) {
  if (!ctx.variables) repertoire(ctx)[categorie] += 1
}

// ---------------------------------------------------------------------------------------------
// Outils de lecture
// ---------------------------------------------------------------------------------------------

function lister(dossier) {
  const sortie = []
  if (!fs.existsSync(dossier)) return sortie
  for (const e of fs.readdirSync(dossier, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name))) {
    if (['node_modules', '.nuxt', '.output'].includes(e.name)) continue
    const p = path.join(dossier, e.name)
    if (e.isDirectory()) sortie.push(...lister(p))
    else sortie.push(p)
  }
  return sortie
}

// Regroupe par 2 premiers niveaux sous app/ (ex. components/product, pages/blog).
function groupeDe(rel) {
  const parties = rel.split('/')
  if (parties[0] === 'config') return parties.slice(0, 2).join('/')
  const sousApp = parties.slice(1)
  if (sousApp.length >= 3) return `${sousApp[0]}/${sousApp[1]}`
  if (sousApp.length === 2) return `${sousApp[0]}/(racine)`
  return '(racine app)'
}

const estFichierDeVariables = rel => FICHIERS_DE_VARIABLES.some(f => (f.endsWith('/') ? rel.startsWith(f) : rel === f))

// Index des débuts de ligne, pour convertir une position en numéro de ligne (base 1).
function indexLignes(texte) {
  const debuts = [0]
  for (let i = 0; i < texte.length; i++) if (texte[i] === '\n') debuts.push(i + 1)
  return pos => {
    let bas = 0
    let haut = debuts.length - 1
    while (bas < haut) {
      const milieu = (bas + haut + 1) >> 1
      if (debuts[milieu] <= pos) bas = milieu
      else haut = milieu - 1
    }
    return bas + 1
  }
}

// Remplace les commentaires par des espaces (les retours à la ligne restent : les numéros de
// ligne ne bougent pas). commentairesLigne : traite aussi les commentaires // (Sass, SCSS).
function masquerCommentaires(texte, commentairesLigne) {
  let sortie = ''
  let i = 0
  let guillemet = null
  while (i < texte.length) {
    const c = texte[i]
    const n = texte[i + 1]
    if (guillemet) {
      sortie += c
      if (c === '\\' && n !== undefined) {
        sortie += n
        i += 2
        continue
      }
      if (c === guillemet || c === '\n') guillemet = null
      i++
      continue
    }
    if (c === '"' || c === "'") {
      guillemet = c
      sortie += c
      i++
      continue
    }
    if (c === '/' && n === '*') {
      const fin = texte.indexOf('*/', i + 2)
      const j = fin < 0 ? texte.length : fin + 2
      sortie += texte.slice(i, j).replace(/[^\n]/g, ' ')
      i = j
      continue
    }
    if (commentairesLigne && c === '/' && n === '/') {
      const ligne = sortie.slice(sortie.lastIndexOf('\n') + 1)
      const dansUrl = /url\([^)]*$/i.test(ligne)
      if (!dansUrl) {
        const fin = texte.indexOf('\n', i)
        const j = fin < 0 ? texte.length : fin
        sortie += ' '.repeat(j - i)
        i = j
        continue
      }
    }
    sortie += c
    i++
  }
  return sortie
}

const DECLARATION = /^(--[\w-]+|\$[\w-]+|[a-zA-Z][\w-]*)\s*:\s*([\s\S]+)$/

// Déclarations d'un texte CSS ou SCSS (accolades et points-virgules). Rend { prop, valeur, pos }.
function* declarationsScss(texte) {
  let debut = 0
  let profondeur = 0
  let interpolation = 0
  let guillemet = null
  const emettre = function* (a, b) {
    const brut = texte.slice(a, b)
    const decalage = brut.length - brut.trimStart().length
    const m = brut.trim().match(DECLARATION)
    if (m) yield { prop: m[1], valeur: m[2], pos: a + decalage }
  }
  for (let i = 0; i < texte.length; i++) {
    const c = texte[i]
    if (guillemet) {
      if (c === '\\') i++
      else if (c === guillemet || c === '\n') guillemet = null
      continue
    }
    if (c === '"' || c === "'") guillemet = c
    else if (c === '#' && texte[i + 1] === '{') {
      interpolation++
      i++
    } else if (c === '}' && interpolation > 0) interpolation--
    else if (c === '(') profondeur++
    else if (c === ')') profondeur = Math.max(0, profondeur - 1)
    else if (profondeur === 0 && interpolation === 0 && (c === ';' || c === '{' || c === '}')) {
      if (c !== '{') yield* emettre(debut, i)
      debut = i + 1
    }
  }
  yield* emettre(debut, texte.length)
}

// Déclarations d'un texte Sass indenté. Une ligne suivie d'une ligne plus indentée ouvre un
// bloc (sélecteur, @media...) ; les autres lignes sont des instructions. Les lignes qui finissent
// par une virgule ou laissent une parenthèse ouverte continuent sur la suivante.
function* declarationsSass(texte) {
  const lignes = texte.split('\n')
  const debuts = []
  let p = 0
  for (const l of lignes) {
    debuts.push(p)
    p += l.length + 1
  }
  const logiques = []
  for (let i = 0; i < lignes.length; i++) {
    if (!lignes[i].trim()) continue
    const retrait = lignes[i].match(/^\s*/)[0].length
    const premiere = i
    let contenu = lignes[i].trim()
    while ((solde(contenu) > 0 || contenu.endsWith(',')) && i + 1 < lignes.length) {
      i++
      contenu += ` ${lignes[i].trim()}`
    }
    logiques.push({ retrait, contenu, pos: debuts[premiere] + retrait })
  }
  for (let k = 0; k < logiques.length; k++) {
    const courante = logiques[k]
    const suivante = logiques[k + 1]
    if (suivante && suivante.retrait > courante.retrait) continue
    const m = courante.contenu.match(DECLARATION)
    if (m) yield { prop: m[1], valeur: m[2], pos: courante.pos }
  }
}

function solde(texte) {
  let n = 0
  for (const c of texte) {
    if (c === '(') n++
    else if (c === ')') n--
  }
  return n
}

// Découpe une valeur au premier niveau (hors parenthèses) selon les séparateurs donnés.
function decouper(valeur, separateurs) {
  const morceaux = []
  let courant = ''
  let profondeur = 0
  let guillemet = null
  for (const c of valeur) {
    if (guillemet) {
      courant += c
      if (c === guillemet) guillemet = null
      continue
    }
    if (c === '"' || c === "'") guillemet = c
    if (c === '(') profondeur++
    if (c === ')') profondeur--
    if (profondeur === 0 && separateurs.includes(c)) {
      if (courant.trim()) morceaux.push(courant.trim())
      courant = ''
      continue
    }
    courant += c
  }
  if (courant.trim()) morceaux.push(courant.trim())
  return morceaux
}

const normaliserEspaces = v => v.replace(/\s+/g, ' ').replace(/\s*,\s*/g, ', ').replace(/\(\s+/g, '(').replace(/\s+\)/g, ')').trim()
const arrondir = n => Math.round(n * 1000) / 1000
const nettoyerValeur = v => v.replace(/!\s*(important|default|global)\b/gi, '').trim()

// Classe un jeton de longueur. px : équivalent en px (rem à base 16).
function classerLongueur(jeton) {
  const t = jeton.trim().toLowerCase()
  if (/^-?0+(\.0+)?(px|rem|em|%)?$/.test(t)) return { type: 'zero', px: 0 }
  let m = t.match(/^(-?(?:\d+\.?\d*|\.\d+))px$/)
  if (m) return { type: 'px', px: arrondir(Number(m[1])) }
  m = t.match(/^(-?(?:\d+\.?\d*|\.\d+))rem$/)
  if (m) return { type: 'rem', px: arrondir(Number(m[1]) * 16) }
  m = t.match(/^(-?(?:\d+\.?\d*|\.\d+))em$/)
  if (m) return { type: 'em' }
  m = t.match(/^(-?(?:\d+\.?\d*|\.\d+))pt$/)
  if (m) return { type: 'pt' }
  if (/^-?(?:\d+\.?\d*|\.\d+)(%|vw|vh|vmin|vmax|ch|ex|dvh|svh|lvh|dvw|lh|cqw|cqh|cqi|cqb)$/.test(t)) return { type: 'relative' }
  if (/^-?(?:\d+\.?\d*|\.\d+)$/.test(t)) return { type: 'nombre' }
  if (/^(auto|inherit|initial|unset|revert|revert-layer|none|normal)$/.test(t)) return { type: 'mot-cle' }
  if (/^-?var\(/.test(t)) return { type: 'variable-css' }
  if (t.includes('#{')) return { type: 'interpolee' }
  if (t.includes('$')) return { type: 'variable-sass' }
  if (/^-?[\w.-]+\(/.test(t)) return { type: 'calculee' }
  return { type: 'autre' }
}

const surEchelle4px = px => Math.abs(px) % SPACER_PX === 0

// ---------------------------------------------------------------------------------------------
// Analyse d'une déclaration CSS
// ---------------------------------------------------------------------------------------------

function analyserDeclaration(propBrute, valeurBrute, ctx) {
  const prop = propBrute.toLowerCase()
  const valeur = nettoyerValeur(valeurBrute)
  if (!valeur) return
  couleursDeValeur(prop, valeur, ctx)
  if (ctx.variables) return

  if (PROPRIETE_ESPACEMENT.test(prop)) {
    incr(ESP.proprietes, prop.replace(/-.*/, '') === 'grid' ? 'gap' : prop.split('-')[0])
    const jetons = valeur.includes('$') || valeur.includes('#{') ? [valeur] : decouper(valeur, [' ', '\t', '\n'])
    for (const jeton of jetons) {
      const c = classerLongueur(jeton)
      incr(ESP.parType, c.type)
      const extra = c.px === undefined ? { type: c.type } : { type: c.type, px: c.px, surEchelle4px: surEchelle4px(c.px) }
      ESP.css.ajouter(normaliserEspaces(jeton.toLowerCase()), ctx, extra)
      if (['px', 'rem', 'em', 'pt'].includes(c.type)) compterRepertoire(ctx, 'espacements')
    }
  }

  if (PROPRIETE_ARRONDI.test(prop)) {
    const jetons = valeur.includes('$') || valeur.includes('#{') ? [valeur] : decouper(valeur, [' ', '/'])
    for (const jeton of jetons) {
      const c = classerLongueur(jeton)
      incr(ARR.parType, c.type)
      const norm = jeton.toLowerCase()
      const pxNorm = c.px === undefined ? norm : c.px === 0 ? '0' : `${c.px}px`
      ARR.css.ajouter(norm, ctx, { type: c.type, ...(c.px === undefined ? {} : { px: c.px }), surEchelleVuetify: ARRONDIS_ECHELLE_VUETIFY.has(pxNorm) || (c.px !== undefined && c.px >= 999) })
      if (['px', 'rem', 'em', 'pt', 'relative'].includes(c.type)) compterRepertoire(ctx, 'arrondis')
    }
  }

  if (PROPRIETE_OMBRE.test(prop) || (/^(filter|backdrop-filter)$/.test(prop) && /drop-shadow\(/i.test(valeur))) {
    const ombres = PROPRIETE_OMBRE.test(prop)
      ? [valeur]
      : [...valeur.matchAll(/drop-shadow\((?:[^()]|\([^()]*\))*\)/gi)].map(m => m[0])
    for (const ombre of ombres) {
      const norm = normaliserEspaces(ombre.toLowerCase())
      const type = /^(none|0|inherit|initial|unset)$/.test(norm)
        ? 'aucune'
        : /\d(px|rem|em)|\b\d+\s/.test(norm.replace(/var\([^)]*\)/g, '').replace(/rgba?\([^)]*\)/g, ''))
          ? 'en-dur'
          : 'tokenisee'
      incr(OMB.parType, type)
      OMB.css.ajouter(norm, ctx, { propriete: PROPRIETE_OMBRE.test(prop) ? prop : 'drop-shadow', type })
      if (type === 'en-dur') compterRepertoire(ctx, 'ombres')
    }
  }

  if (PROPRIETE_ANIMATION.test(prop)) {
    ANI.declarations.ajouter(`${prop}: ${normaliserEspaces(valeur.toLowerCase())}`, ctx)
    // Fichier animé : une durée de plus de 1 ms, ou une durée en variable. Les valeurs none
    // et les durées de 0.01ms (coupure des animations) ne comptent pas.
    if (!/-(delay|timing-function)$/.test(prop) && /var\(|\$/.test(valeur) && !/^none$/i.test(valeur)) ANI.fichiersAnimes.add(ctx.fichier)
    let enDur = false
    for (const element of decouper(valeur, [','])) {
      const jetons = decouper(element, [' ', '\t', '\n'])
      let temps = 0
      for (const jeton of jetons) {
        const t = jeton.toLowerCase()
        const d = t.match(DUREE)
        if (d) {
          const ms = arrondir(Number(d[1]) * (d[2] === 's' ? 1000 : 1))
          const estDelai = /-delay$/.test(prop) || (!/-duration$/.test(prop) && temps >= 1)
          ;(estDelai ? ANI.delais : ANI.durees).ajouter(`${ms}ms`, ctx, { ms })
          if (!estDelai && ms > 1) ANI.fichiersAnimes.add(ctx.fichier)
          temps++
          enDur = true
        } else if (COURBE.test(t)) {
          ANI.courbes.ajouter(normaliserEspaces(t), ctx)
          enDur = true
        }
      }
    }
    if (enDur) compterRepertoire(ctx, 'animations')
  }

  if (prop === 'font-size' || prop === 'font') {
    let taille = valeur
    if (prop === 'font') {
      const jeton = decouper(valeur, [' ']).find(j => /^(-?[\d.]+(px|rem|em|pt|%)|var\(|clamp\(|calc\(|\$)/i.test(j))
      if (!jeton) return
      taille = jeton.split('/')[0]
    }
    const norm = normaliserEspaces(taille.toLowerCase())
    const c = classerLongueur(norm)
    const enDur = /(^|[\s(,])-?(\d+\.?\d*|\.\d+)(px|rem|em|pt)\b/.test(norm)
    const type = c.type === 'calculee' && enDur ? 'calculee-avec-unites' : c.type
    incr(POL.parType, type)
    POL.css.ajouter(norm, ctx, { type, ...(c.px === undefined ? {} : { px: c.px }), propriete: prop })
    if (enDur) compterRepertoire(ctx, 'taillesPolice')
  }
}

// Couleurs d'une valeur : hex, rgb()/hsl() à canaux littéraux, noms CSS (propriétés de couleur).
function couleursDeValeur(prop, valeur, ctx) {
  const sansUrl = valeur.replace(/url\((?:[^()]|\([^()]*\))*\)/gi, 'url()').replace(/#\{[^}]*\}/g, '')
  const trouvees = []
  for (const m of sansUrl.matchAll(HEX)) trouvees.push({ valeur: m[0].toLowerCase(), type: 'hex' })
  for (const m of sansUrl.matchAll(FONCTION_COULEUR)) {
    const args = m[2].trim()
    if (/^var\(/i.test(args)) {
      COU.tokenisees.ajouter(`${m[1].toLowerCase()}(var(...))`, ctx)
      continue
    }
    if (/^-?[\d.]/.test(args)) {
      trouvees.push({ valeur: `${m[1].toLowerCase()}(${args.replace(/\s*,\s*/g, ', ').replace(/\s+/g, ' ')})`, type: m[1].toLowerCase().startsWith('rgb') ? 'rgb' : 'hsl' })
    }
  }
  if (PROPRIETE_COULEUR.test(prop)) {
    const nettoyee = sansUrl
      .replace(/var\(\s*--[\w-]+/gi, 'var(')
      .replace(/(?:[\w-]+\.)?\$[\w-]+/g, '')
      .replace(/(["'])(?:(?!\1).)*\1/g, '')
    for (const m of nettoyee.matchAll(/(?<![\w$#.-])[a-zA-Z]+(?![\w(-])/g)) {
      const nom = m[0].toLowerCase()
      if (COULEURS_NOMMEES.has(nom)) trouvees.push({ valeur: nom, type: 'nom' })
    }
  }
  for (const t of trouvees) {
    if (ctx.variables) {
      COU.variables.ajouter(t.valeur, ctx, { type: t.type })
      continue
    }
    incr(COU.parType, t.type)
    COU.enDur.ajouter(t.valeur, ctx, { type: t.type })
    compterRepertoire(ctx, 'couleurs')
  }
}

// Couleurs écrites dans les chaînes d'un script (.ts, <script> des .vue) : hex, rgb(), hsl().
function couleursDeScript(texte, ligneDe, ctx) {
  for (const m of texte.matchAll(/(['"`])((?:\\.|(?!\1)[^\\\n])*)\1/g)) {
    const contenu = m[2]
    const ligne = ligneDe(m.index)
    const c = { ...ctx, ligne }
    for (const h of contenu.matchAll(HEX)) {
      if (ctx.variables) COU.variables.ajouter(h[0].toLowerCase(), c, { type: 'hex' })
      else COU.scripts.ajouter(h[0].toLowerCase(), c, { type: 'hex' })
    }
    for (const f of contenu.matchAll(FONCTION_COULEUR)) {
      const args = f[2].trim()
      if (!/^-?[\d.]/.test(args)) continue
      const v = `${f[1].toLowerCase()}(${args.replace(/\s*,\s*/g, ', ').replace(/\s+/g, ' ')})`
      if (ctx.variables) COU.variables.ajouter(v, c, { type: 'rgb' })
      else COU.scripts.ajouter(v, c, { type: f[1].toLowerCase().startsWith('rgb') ? 'rgb' : 'hsl' })
    }
  }
}

// ---------------------------------------------------------------------------------------------
// Feuilles de style
// ---------------------------------------------------------------------------------------------

function analyserFeuille(texte, langue, posDebut, ligneDe, ctxFichier) {
  const sansCommentaires = masquerCommentaires(texte, langue !== 'css')
  const declarations = langue === 'sass' ? declarationsSass(sansCommentaires) : declarationsScss(sansCommentaires)
  for (const d of declarations) {
    analyserDeclaration(d.prop, d.valeur, { ...ctxFichier, ligne: ligneDe(posDebut + d.pos) })
  }
  for (const m of sansCommentaires.matchAll(/@keyframes\s+([\w-]+)/g)) {
    ANI.keyframes.ajouter(m[1], { ...ctxFichier, ligne: ligneDe(posDebut + m.index) })
    ANI.fichiersAnimes.add(ctxFichier.fichier)
  }
  if (/prefers-reduced-motion/.test(sansCommentaires)) ANI.fichiersReducedMotion.add(ctxFichier.fichier)
  if (/accessibility-reduced-motion/.test(sansCommentaires)) ANI.fichiersReducedMotionClasse.add(ctxFichier.fichier)
}

// ---------------------------------------------------------------------------------------------
// Templates Vue
// ---------------------------------------------------------------------------------------------

// Balises ouvrantes d'un template : { nom, attributs: [{ nom, valeur, pos }] }.
function* balises(template) {
  let i = 0
  while (i < template.length) {
    const debut = template.indexOf('<', i)
    if (debut < 0) return
    if (template.startsWith('<!--', debut)) {
      const fin = template.indexOf('-->', debut)
      i = fin < 0 ? template.length : fin + 3
      continue
    }
    const nom = template.slice(debut + 1).match(/^[A-Za-z][\w.:-]*/)
    if (!nom) {
      i = debut + 1
      continue
    }
    let j = debut + 1 + nom[0].length
    let guillemet = null
    while (j < template.length) {
      const c = template[j]
      if (guillemet) {
        if (c === guillemet) guillemet = null
      } else if (c === '"' || c === "'") guillemet = c
      else if (c === '>') break
      j++
    }
    const corps = template.slice(debut + 1 + nom[0].length, j)
    const attributs = []
    const re = /([^\s=/>"']+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?/g
    for (const m of corps.matchAll(re)) {
      attributs.push({
        nom: m[1],
        valeur: m[2] ?? m[3] ?? m[4] ?? null,
        pos: debut + 1 + nom[0].length + m.index,
      })
    }
    yield { nom: nom[0], attributs, pos: debut, fin: j }
    i = j + 1
  }
}

const kebab = nom => (nom.startsWith('--') ? nom : nom.replace(/[A-Z]/g, l => `-${l.toLowerCase()}`))
const chainesDe = expr => [...expr.matchAll(/(['"`])((?:\\.|(?!\1)[^\\])*)\1/g)].map(m => m[2])
const estLiaison = nom => nom.startsWith(':') || nom.startsWith('v-bind:')
const nomSansLiaison = nom => nom.replace(/^(v-bind)?:/, '')

// Déclarations d'une liaison :style. Les valeurs littérales sont analysées ; les autres sont
// comptées comme dynamiques.
function analyserLiaisonStyle(expr, ctx) {
  const e = expr.trim()
  if (/^(['"`])/.test(e) && !e.includes('{')) {
    for (const chaine of chainesDe(e)) {
      for (const d of declarationsScss(chaine)) analyserDeclaration(d.prop, d.valeur, ctx)
    }
    return
  }
  const re = /(?:^|[{,\s])(['"]?)(--[\w-]+|[a-zA-Z][\w-]*)\1\s*:\s*('(?:\\.|[^'\\])*'|"(?:\\.|[^"\\])*"|`(?:\\.|[^`\\])*`|[^,}]+)/g
  let trouve = false
  for (const m of e.matchAll(re)) {
    trouve = true
    const prop = kebab(m[2])
    const brut = m[3].trim()
    const litterale = brut.match(/^(['"])(.*)\1$/s)
    if (litterale) {
      analyserDeclaration(prop, litterale[2], ctx)
      continue
    }
    const gabarit = brut.match(/^`(.*)`$/s)
    if (gabarit && !gabarit[1].includes('${')) {
      analyserDeclaration(prop, gabarit[1], ctx)
      continue
    }
    const chaines = chainesDe(brut).filter(c => !c.includes('${'))
    if (chaines.length && !gabarit) for (const c of chaines) analyserDeclaration(prop, c, ctx)
    else STYLES_DYNAMIQUES.ajouter(prop, ctx)
  }
  if (!trouve) STYLES_DYNAMIQUES.ajouter('(expression)', ctx)
}

const DIRECTIONS_ESPACEMENT = { a: '', x: '-x', y: '-y', t: '-top', r: '-right', b: '-bottom', l: '-left', s: '-start', e: '-end' }
const FAMILLES_GAP = { a: 'gap', r: 'gap-row', c: 'gap-column' }

// Une classe d'espacement n'a de style que si sa famille est active, sa valeur dans la carte
// $spacers (ou $negative-spacers) et, pour une variante md/lg..., si la famille est responsive.
function classeGeneree(famille, pas, negatif, responsive, carteSpacers) {
  const reglage = carteSpacers.familles.get(famille)
  if (reglage?.desactivee) return false
  if (responsive && reglage?.sansResponsive) return false
  if (pas === null) return !famille.startsWith('padding')
  return negatif ? carteSpacers.negatifs.has(pas) : carteSpacers.positifs.has(pas)
}

function analyserClasse(classe, ctx, carteSpacers, directionsInactives) {
  let m = classe.match(/^([mp])([axytrblse]?)-(?:(sm|md|lg|xl|xxl)-)?(n?)(\d+|auto)$/)
  if (m) {
    const negatif = m[4] === 'n'
    const pas = m[5] === 'auto' ? null : Number(m[5])
    const px = pas === null ? null : (negatif ? -1 : 1) * pas * SPACER_PX
    const famille = `${negatif ? 'negative-' : ''}${m[1] === 'm' ? 'margin' : 'padding'}${DIRECTIONS_ESPACEMENT[m[2] || 'a']}`
    const generee = classeGeneree(famille, pas, negatif, Boolean(m[3]), carteSpacers)
    ESP.classes.ajouter(classe, ctx, { px, generee, responsive: Boolean(m[3]) })
    return
  }
  m = classe.match(/^g([arc])-(?:(sm|md|lg|xl|xxl)-)?(\d+|auto)$/)
  if (m) {
    const pas = m[3] === 'auto' ? null : Number(m[3])
    const generee = classeGeneree(FAMILLES_GAP[m[1]], pas, false, Boolean(m[2]), carteSpacers)
    ESP.classes.ajouter(classe, ctx, { px: pas === null ? null : pas * SPACER_PX, generee, responsive: Boolean(m[2]) })
    return
  }
  m = classe.match(/^rounded(?:-(t|b|s|e|ts|te|bs|be))?(?:-(0|sm|md|lg|xl|pill|circle|shaped))?$/)
  if (m) {
    const generee = !m[1] || !directionsInactives.has(m[1])
    ARR.classes.ajouter(classe, ctx, { px: ARRONDIS_VUETIFY[m[2] ?? ''], generee })
    return
  }
  m = classe.match(/^(?:hover-)?elevation-(\d+)$/)
  if (m) {
    const niveau = Number(m[1])
    OMB.classes.ajouter(classe, ctx, { niveau, sansEffet: niveau > ELEVATION_MAX })
    return
  }
  m = classe.match(/^(bg|text)-(.+)$/)
  if (m) classerCouleurVuetify(m[2], ctx, `classe ${m[1]}-*`)
}

let COULEURS_THEME = new Set()

function classerCouleurVuetify(valeur, ctx, origine) {
  const v = valeur.trim()
  if (!v) return
  if (COULEURS_THEME.has(v) || (v.startsWith('on-') && COULEURS_THEME.has(v.slice(3)))) {
    COU.vuetifyTheme.ajouter(v, ctx, { origine })
  } else if (COULEURS_MATERIAL.test(v)) {
    COU.vuetifyMaterial.ajouter(v, ctx, { origine })
  } else if (/^#|^(rgb|hsl)a?\(/i.test(v)) {
    COU.vuetifyEnDur.ajouter(v.toLowerCase(), ctx, { origine })
    compterRepertoire(ctx, 'couleurs')
  }
}

function analyserTemplate(template, posDebut, ligneDe, ctxFichier, carteSpacers, directionsInactives) {
  const ctxA = (pos, source) => ({ ...ctxFichier, ligne: ligneDe(posDebut + pos), source })
  for (const b of balises(template)) {
    const nomBalise = b.nom
    const estIcone = /^(v-icon|VIcon)$/.test(nomBalise)
    if (/^svg$/i.test(nomBalise)) ICO.svgInline.ajouter('<svg>', ctxA(b.pos, 'template'))
    if (/^(transition|Transition|transition-group|TransitionGroup)$/.test(nomBalise) || /^(v-[\w-]*transition|V\w*Transition)$/.test(nomBalise)) {
      const nomAttr = b.attributs.find(a => a.nom === 'name')
      ANI.transitionsVue.ajouter(`<${nomBalise}${nomAttr?.valeur ? ` name="${nomAttr.valeur}"` : ''}>`, ctxA(b.pos, 'template'))
    }
    for (const a of b.attributs) {
      const nom = nomSansLiaison(a.nom)
      const lie = estLiaison(a.nom)
      const ctx = ctxA(a.pos, lie ? 'liaison' : 'attribut')
      if (nom === 'style' && a.valeur !== null) {
        if (lie) analyserLiaisonStyle(a.valeur, { ...ctx, source: 'liaison-style' })
        else for (const d of declarationsScss(a.valeur)) analyserDeclaration(d.prop, d.valeur, { ...ctx, source: 'attribut-style' })
        continue
      }
      if (nom === 'class' && a.valeur) {
        const classes = lie ? chainesDe(a.valeur).flatMap(c => c.split(/\s+/)) : a.valeur.split(/\s+/)
        if (lie) for (const m of a.valeur.matchAll(/(?:^|[{,\s])([a-z][\w-]*)\s*:/g)) classes.push(m[1])
        for (const c of classes.filter(Boolean)) analyserClasse(c, { ...ctx, source: 'classe' }, carteSpacers, directionsInactives)
        continue
      }
      if (nom === 'rounded' || nom === 'tile') {
        const valeurs = nom === 'tile' ? ['0'] : a.valeur === null ? [''] : lie ? (chainesDe(a.valeur).length ? chainesDe(a.valeur) : [a.valeur.trim()]) : [a.valeur]
        for (const v of valeurs) {
          const cle = nom === 'tile' ? 'tile' : v === '' ? 'rounded (booléen)' : v
          ARR.props.ajouter(cle, { ...ctx, source: 'prop' }, { px: ARRONDIS_VUETIFY[v] ?? (v === 'true' ? '4px' : v === 'false' ? 'aucun' : 'dynamique'), balise: nomBalise })
        }
        continue
      }
      if (nom === 'elevation' || nom === 'hover-elevation') {
        const nombres = a.valeur === null ? [] : lie ? [...a.valeur.matchAll(/\b\d+\b/g)].map(m => m[0]) : [a.valeur]
        if (!nombres.length) OMB.props.ajouter(`${nom} (dynamique)`, { ...ctx, source: 'prop' }, { niveau: null })
        for (const n of nombres) {
          const niveau = Number(n)
          OMB.props.ajouter(`${nom}=${n}`, { ...ctx, source: 'prop' }, { niveau, sansEffet: niveau > ELEVATION_MAX })
        }
        continue
      }
      if (estIcone && nom === 'size') {
        if (a.valeur === null) continue
        const valeurs = lie ? chainesDe(a.valeur).concat([...a.valeur.matchAll(/(?<![\w'"])\d+(?![\w'"])/g)].map(m => m[0])) : [a.valeur]
        if (!valeurs.length) ICO.tailles.ajouter('(dynamique)', { ...ctx, source: 'prop' })
        for (const v of valeurs) ICO.tailles.ajouter(v, { ...ctx, source: 'prop' })
        continue
      }
      if (estIcone && /^(x-small|small|large|x-large|dense|left|right)$/.test(nom) && a.valeur === null) {
        ICO.attributsSansEffet.ajouter(nom, { ...ctx, source: 'prop' })
        ICO.tailles.ajouter(`${nom} (attribut Vuetify 2, sans effet)`, { ...ctx, source: 'prop' })
        continue
      }
      if (/(^|-)icon$/.test(nom) && a.valeur !== null) {
        const v = a.valeur.trim()
        if (!lie && v.startsWith('$')) ICO.alias.ajouter(v, { ...ctx, source: 'prop' })
        if (lie && !/mdi-/.test(v)) ICO.dynamiques.ajouter(nom, { ...ctx, source: 'prop' })
        continue
      }
      if (/(^|-)color$/.test(nom) && a.valeur !== null) {
        const valeurs = lie ? chainesDe(a.valeur) : [a.valeur]
        for (const v of valeurs) classerCouleurVuetify(v, { ...ctx, source: 'prop' }, `prop ${nom}`)
      }
    }
  }
  // Contenu texte de <v-icon>...</v-icon> : nom littéral ou expression {{ }}.
  for (const m of template.matchAll(/<(v-icon|VIcon)\b(?:"[^"]*"|'[^']*'|[^'">])*>([^<]*)<\/\1>/g)) {
    const contenu = m[2].trim()
    if (contenu.includes('{{') && !/mdi-/.test(contenu)) ICO.dynamiques.ajouter('<v-icon>{{ }}</v-icon>', ctxA(m.index, 'template'))
  }
}

// Noms d'icônes mdi-* d'un texte (template, script ou .ts).
function iconesDe(texte, posDebut, ligneDe, ctxFichier, source) {
  for (const m of texte.matchAll(ICONE_MDI)) {
    ICO.mdi.ajouter(m[0], { ...ctxFichier, ligne: ligneDe(posDebut + m.index), source })
    if (!ctxFichier.variables) repertoire(ctxFichier).icones += 1
  }
}

function importsMdiJs(texte, ligneDe, ctx) {
  for (const m of texte.matchAll(/import\s*\{([^}]*)\}\s*from\s*['"]@mdi\/js['"]/g)) {
    for (const id of m[1].split(',').map(s => s.trim().split(/\s+as\s+/)[0]).filter(Boolean)) {
      ICO.mdiJs.ajouter(id, { ...ctx, ligne: ligneDe(m.index), source: 'script' })
    }
  }
}

// ---------------------------------------------------------------------------------------------
// Réglages Vuetify du projet
// ---------------------------------------------------------------------------------------------

function lireReglagesVuetify() {
  const fichier = path.join(RACINE, 'app/assets/sass/vuetify-settings.scss')
  const texte = fs.existsSync(fichier) ? masquerCommentaires(fs.readFileSync(fichier, 'utf8'), true) : ''
  const positifs = new Map()
  const negatifs = new Set()
  const bloc = texte.match(/\$spacers:\s*\(([\s\S]*?)\),/)
  if (bloc) for (const m of bloc[1].matchAll(/(\d+)\s*:\s*(-?\d+)(px)?/g)) positifs.set(Number(m[1]), Number(m[2]))
  else for (let i = 0; i <= 16; i++) positifs.set(i, i * SPACER_PX)
  const blocNeg = texte.match(/\$negative-spacers:\s*\(([\s\S]*?)\),/)
  if (blocNeg) for (const m of blocNeg[1].matchAll(/'n(\d+)'\s*:/g)) negatifs.add(Number(m[1]))
  else for (let i = 1; i <= 16; i++) negatifs.add(i)
  const spacerSurcharge = /\$spacer\s*:/.test(texte)
  const fichierVariables = path.join(RACINE, 'app/assets/sass/base/_variables.sass')
  const spacerProjet = fs.existsSync(fichierVariables) ? fs.readFileSync(fichierVariables, 'utf8').match(/^\$spacer\s*:\s*([^\n]+)/m)?.[1].trim() ?? null : null
  // Familles d'utilitaires : 'margin-top': false (non générée) ou (responsive: false, ...)
  // (pas de variantes mt-md-4...).
  const familles = new Map()
  for (const m of texte.matchAll(/'([\w-]+)':\s*(false|\(([^()]*)\))/g)) {
    familles.set(m[1], { desactivee: m[2] === 'false', sansResponsive: /responsive:\s*false/.test(m[3] ?? '') })
  }
  const directionsInactives = new Set()
  for (const [cle, dir] of Object.entries(DIRECTIONS_ARRONDI)) {
    if (new RegExp(`'${cle}'\\s*:\\s*false`).test(texte)) directionsInactives.add(dir)
  }
  return { carteSpacers: { positifs, negatifs, familles }, spacerSurcharge, spacerProjet, directionsInactives }
}

function lireCouleursTheme() {
  const fichier = path.join(RACINE, 'config/theme/palettes.ts')
  const cles = new Set(COULEURS_THEME_VUETIFY)
  if (fs.existsSync(fichier)) {
    // Clés écrites en hex ou lues dans un rôle (roles['…'], own['…']), hors variables Vuetify (GOU-4552).
    const source = fs.readFileSync(fichier, 'utf8').replace(/^const \w+Variables = \{[\s\S]*?^\}/gm, '')
    for (const m of source.matchAll(/^\s*'?([a-zA-Z][\w-]*)'?\s*:\s*(?:['"]#|roles\[|own\[)/gm)) cles.add(m[1])
  }
  for (const c of ['primary', 'secondary', 'error', 'info', 'success', 'warning']) cles.add(c)
  return cles
}

// ---------------------------------------------------------------------------------------------
// Parcours
// ---------------------------------------------------------------------------------------------

function analyser() {
  const reglages = lireReglagesVuetify()
  COULEURS_THEME = lireCouleursTheme()
  const fichiers = [...lister(path.join(RACINE, 'app')), ...lister(path.join(RACINE, 'config/theme'))]
  const lus = { vue: 0, scss: 0, sass: 0, css: 0, ts: 0 }
  const blocsStyle = {}
  for (const absolu of fichiers) {
    const rel = path.relative(RACINE, absolu).split(path.sep).join('/')
    const ext = path.extname(rel).slice(1)
    if (!['vue', 'scss', 'sass', 'css', 'ts'].includes(ext)) continue
    if (/\.(spec|test)\.ts$/.test(rel) || rel.startsWith('app/tests/') || rel.includes('/__tests__/')) continue
    if (ext === 'ts' && !rel.startsWith('app/') && !rel.startsWith('config/theme/')) continue
    const texte = fs.readFileSync(absolu, 'utf8')
    const ligneDe = indexLignes(texte)
    const variables = estFichierDeVariables(rel)
    const ctxFichier = { fichier: rel, groupe: groupeDe(rel), variables, source: 'style' }
    lus[ext]++

    if (ext === 'scss' || ext === 'sass' || ext === 'css') {
      analyserFeuille(texte, ext, 0, ligneDe, ctxFichier)
      continue
    }

    if (ext === 'ts') {
      if (rel === REGISTRE_ICONES) {
        for (const m of texte.matchAll(/^\s*'(mdi-[a-z0-9-]+)'\s*:/gm)) ICO.registre.add(m[1])
        continue
      }
      couleursDeScript(texte, ligneDe, { ...ctxFichier, source: 'ts' })
      if (!variables) {
        iconesDe(texte, 0, ligneDe, ctxFichier, 'ts')
        importsMdiJs(texte, ligneDe, ctxFichier)
      }
      continue
    }

    // .vue : on vide les blocs <script> et <style> du template en gardant les retours à la ligne.
    let template = texte
    for (const m of texte.matchAll(/<style([^>]*)>([\s\S]*?)<\/style[^>]*>/gi)) {
      const langue = (m[1].match(/lang=["'](\w+)["']/)?.[1] ?? 'css').toLowerCase()
      const cle = langue === 'postcss' ? 'css' : langue
      incr(blocsStyle, cle)
      const pos = m.index + m[0].indexOf('>') + 1
      analyserFeuille(m[2], cle, pos, ligneDe, ctxFichier)
      template = template.slice(0, m.index) + m[0].replace(/[^\n]/g, ' ') + template.slice(m.index + m[0].length)
    }
    for (const m of texte.matchAll(/<script([^>]*)>([\s\S]*?)<\/script[^>]*>/gi)) {
      const pos = m.index + m[0].indexOf('>') + 1
      const ctxScript = { ...ctxFichier, source: 'script' }
      couleursDeScript(m[2], p => ligneDe(pos + p), ctxScript)
      iconesDe(m[2], pos, ligneDe, ctxFichier, 'script')
      importsMdiJs(m[2], p => ligneDe(pos + p), ctxFichier)
      template = template.slice(0, m.index) + m[0].replace(/[^\n]/g, ' ') + template.slice(m.index + m[0].length)
    }
    analyserTemplate(template, 0, ligneDe, { ...ctxFichier, source: 'template' }, reglages.carteSpacers, reglages.directionsInactives)
    iconesDe(template, 0, ligneDe, ctxFichier, 'template')
  }
  return { reglages, lus, blocsStyle }
}

// ---------------------------------------------------------------------------------------------
// Synthèse
// ---------------------------------------------------------------------------------------------

const part = (n, d) => (d ? Math.round((n / d) * 1000) / 10 : 0)
const somme = (liste, filtre) => liste.filter(filtre).reduce((s, e) => s + e.occurrences, 0)

function synthese({ reglages, lus, blocsStyle }) {
  const espCss = ESP.css.liste()
  const espClasses = ESP.classes.liste()
  const absolus = espCss.filter(e => ['px', 'rem', 'zero'].includes(e.type))
  const nAbsolus = somme(absolus, () => true)
  const nSurEchelle = somme(absolus, e => e.surEchelle4px)
  const nZero = somme(absolus, e => e.type === 'zero')
  const nClasses = somme(espClasses, e => e.px !== null)
  const parPx = new Map()
  for (const e of absolus) {
    const p = parPx.get(e.px) ?? { px: e.px, occurrencesCss: 0, occurrencesClasses: 0, fichiers: new Set() }
    p.occurrencesCss += e.occurrences
    parPx.set(e.px, p)
  }
  for (const e of espClasses.filter(c => c.px !== null)) {
    const p = parPx.get(e.px) ?? { px: e.px, occurrencesCss: 0, occurrencesClasses: 0, fichiers: new Set() }
    p.occurrencesClasses += e.occurrences
    parPx.set(e.px, p)
  }
  for (const [cle, entree] of [...ESP.css.valeurs, ...ESP.classes.valeurs]) {
    const px = entree.px
    if (px === undefined || px === null || !parPx.has(px)) continue
    if (ESP.css.valeurs.has(cle) && !['px', 'rem', 'zero'].includes(entree.type)) continue
    for (const f of entree.fichiers) parPx.get(px).fichiers.add(f)
  }
  const espParPx = [...parPx.values()]
    .map(p => ({ px: p.px, surEchelle4px: surEchelle4px(p.px), occurrencesCss: p.occurrencesCss, occurrencesClasses: p.occurrencesClasses, occurrences: p.occurrencesCss + p.occurrencesClasses, fichiers: p.fichiers.size }))
    .sort((a, b) => b.occurrences - a.occurrences || a.px - b.px)

  const arrCss = ARR.css.liste()
  const arrAbsolus = arrCss.filter(e => e.px !== undefined || e.valeur.endsWith('%'))
  const mdi = ICO.mdi.liste()
  const utilisees = new Set(mdi.map(e => e.valeur))
  const absentes = mdi.filter(e => ICO.registre.size && !ICO.registre.has(e.valeur)).map(e => ({ valeur: e.valeur, occurrences: e.occurrences, exemples: e.exemples }))
  const nonUtilisees = [...ICO.registre].filter(n => !utilisees.has(n)).sort()

  const fichiersAnimesSansRm = [...ANI.fichiersAnimes].filter(f => !ANI.fichiersReducedMotion.has(f)).sort()

  const repertoires = [...REPERTOIRES.entries()]
    .map(([groupe, r]) => {
      const total = CATEGORIES.reduce((s, c) => s + r[c], 0)
      return { repertoire: groupe, fichiers: r.fichiers.size, ...Object.fromEntries(CATEGORIES.map(c => [c, r[c]])), totalEnDur: total, icones: r.icones }
    })
    .sort((a, b) => b.totalEnDur - a.totalEnDur || a.repertoire.localeCompare(b.repertoire))

  let commit = null
  try {
    commit = execFileSync('git', ['rev-parse', '--short', 'HEAD'], { cwd: RACINE, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim()
  } catch {
    commit = null
  }

  const couleursEnDur = COU.enDur.liste()
  return {
    meta: {
      carte: 'GOU-3625',
      date: DATE,
      commit,
      racine: path.relative(DEPOT, RACINE) || '.',
      fichiersLus: lus,
      blocsStyleVue: blocsStyle,
      fichiersDeVariables: FICHIERS_DE_VARIABLES,
      vuetify: {
        spacerPx: SPACER_PX,
        spacerSurchargeDansVuetifySettings: reglages.spacerSurcharge,
        spacerDansVariablesSass: reglages.spacerProjet,
        spacersGeneres: Object.fromEntries([...reglages.carteSpacers.positifs].map(([k, v]) => [k, `${v}px`])),
        spacersNegatifsGeneres: [...reglages.carteSpacers.negatifs].map(n => `n${n}`),
        arrondis: ARRONDIS_VUETIFY,
        directionsArrondiDesactivees: [...reglages.directionsInactives],
        elevationMax: ELEVATION_MAX,
      },
      definitions: {
        enDur: 'Valeur littérale hors fichier de variables : longueur px/rem/em/pt non nulle (espacements, arrondis, tailles de police), ombre CSS non tokenisée, durée ou courbe littérale, couleur hex/rgb()/hsl()/nom CSS. Les classes et props Vuetify ne sont pas comptées en dur : elles suivent les échelles Vuetify.',
        echelle4px: 'Jetons CSS d\'espacement en px, en rem (base 16) ou nuls ; sur échelle si la valeur en px est un multiple de 4.',
      },
    },
    categories: {
      espacements: {
        jetonsCss: ESP.css.total,
        valeursDistinctesCss: espCss.length,
        parType: ESP.parType,
        proprietes: ESP.proprietes,
        echelle4px: {
          denominateur: 'jetons CSS en px, rem ou nuls (hors var(), $variables, calc(), em, %, mots-clés)',
          jetonsAbsolus: nAbsolus,
          surEchelle: nSurEchelle,
          part: part(nSurEchelle, nAbsolus),
          horsZero: { jetons: nAbsolus - nZero, surEchelle: nSurEchelle - nZero, part: part(nSurEchelle - nZero, nAbsolus - nZero) },
          avecClassesVuetify: { jetons: nAbsolus + nClasses, surEchelle: nSurEchelle + nClasses, part: part(nSurEchelle + nClasses, nAbsolus + nClasses) },
        },
        parEquivalentPx: espParPx,
        valeursCss: espCss,
        classes: { occurrences: ESP.classes.total, distinctes: espClasses.length, nonGenerees: espClasses.filter(c => c.generee === false), valeurs: espClasses },
      },
      arrondis: {
        jetonsCss: ARR.css.total,
        valeursDistinctesCss: arrCss.length,
        parType: ARR.parType,
        surEchelleVuetify: { jetons: somme(arrAbsolus, () => true), surEchelle: somme(arrAbsolus, e => e.surEchelleVuetify), part: part(somme(arrAbsolus, e => e.surEchelleVuetify), somme(arrAbsolus, () => true)) },
        valeursCss: arrCss,
        props: ARR.props.liste(),
        classes: ARR.classes.liste(),
      },
      ombres: {
        valeursCss: OMB.css.liste(),
        occurrencesCss: OMB.css.total,
        valeursDistinctesCss: OMB.css.valeurs.size,
        parType: OMB.parType,
        props: OMB.props.liste(),
        classes: OMB.classes.liste(),
        sansEffet: [...OMB.props.liste(), ...OMB.classes.liste()].filter(e => e.sansEffet),
      },
      animations: {
        declarations: ANI.declarations.liste(),
        occurrencesDeclarations: ANI.declarations.total,
        valeursDistinctes: ANI.declarations.valeurs.size,
        durees: ANI.durees.liste(),
        delais: ANI.delais.liste(),
        courbes: ANI.courbes.liste(),
        keyframes: { total: ANI.keyframes.total, nomsDistincts: ANI.keyframes.valeurs.size, fichiers: new Set([...ANI.keyframes.valeurs.values()].flatMap(e => [...e.fichiers])).size, valeurs: ANI.keyframes.liste() },
        prefersReducedMotion: { fichiers: [...ANI.fichiersReducedMotion].sort(), classeGlobale: [...ANI.fichiersReducedMotionClasse].sort() },
        fichiersAnimesSansPrefersReducedMotion: fichiersAnimesSansRm,
        transitionsVue: ANI.transitionsVue.liste(),
      },
      icones: {
        mdi: { distinctes: mdi.length, occurrences: ICO.mdi.total, valeurs: mdi },
        registre: { fichier: REGISTRE_ICONES, entrees: ICO.registre.size, absentesDuRegistre: absentes, nonUtilisees },
        tailles: ICO.tailles.liste(),
        attributsSansEffet: ICO.attributsSansEffet.liste(),
        dynamiques: ICO.dynamiques.liste(),
        autresFamilles: {
          svgInline: { occurrences: ICO.svgInline.total, valeurs: ICO.svgInline.liste() },
          importsMdiJs: { identifiants: ICO.mdiJs.valeurs.size, occurrences: ICO.mdiJs.total, valeurs: ICO.mdiJs.liste() },
          aliasVuetify: ICO.alias.liste(),
        },
      },
      taillesPolice: { occurrences: POL.css.total, valeursDistinctes: POL.css.valeurs.size, parType: POL.parType, valeurs: POL.css.liste() },
      couleurs: {
        occurrencesEnDur: COU.enDur.total,
        valeursDistinctesEnDur: couleursEnDur.length,
        parType: COU.parType,
        valeursEnDur: couleursEnDur,
        tokenisees: COU.tokenisees.liste(),
        vuetify: { theme: COU.vuetifyTheme.liste(), material: COU.vuetifyMaterial.liste(), enDur: COU.vuetifyEnDur.liste() },
        scripts: { occurrences: COU.scripts.total, distinctes: COU.scripts.valeurs.size, valeurs: COU.scripts.liste() },
        fichiersDeVariables: { occurrences: COU.variables.total, distinctes: COU.variables.valeurs.size },
      },
      stylesDynamiques: { occurrences: STYLES_DYNAMIQUES.total, valeurs: STYLES_DYNAMIQUES.liste() },
    },
    parRepertoire: repertoires,
  }
}

// ---------------------------------------------------------------------------------------------
// Markdown
// ---------------------------------------------------------------------------------------------

const echapper = v => String(v).replace(/[\\|]/g, '\\$&')
function tableau(entetes, lignes) {
  if (!lignes.length) return '_Aucune valeur._\n'
  return [`| ${entetes.join(' | ')} |`, `| ${entetes.map(() => '---').join(' | ')} |`, ...lignes.map(l => `| ${l.map(echapper).join(' | ')} |`)].join('\n') + '\n'
}
const code = v => `\`${v}\``
const top = (liste, n = 15) => liste.slice(0, n)

function markdown(s) {
  const c = s.categories
  const m = s.meta
  const esp = c.espacements
  const l = []
  l.push(`# Inventaire des échelles du frontend (${m.date})`)
  l.push('')
  l.push(`Carte GOU-3625, DA phase 3, lot D. Généré par ${code('node docs/design/outils/inventaire-echelles.mjs')} sur ${code(m.racine)}${m.commit ? ` (commit ${code(m.commit)})` : ''}.`)
  l.push(`Données complètes : ${code(`docs/design/maquettes/echelles/mesures/inventaire-${m.date}.json`)}.`)
  l.push('')
  l.push(`Fichiers lus : ${Object.entries(m.fichiersLus).map(([k, v]) => `${v} .${k}`).join(', ')}. Blocs ${code('<style>')} des .vue : ${Object.entries(m.blocsStyleVue).map(([k, v]) => `${v} ${k}`).join(', ')}.`)
  l.push('')
  l.push('Fichiers de variables autorisés (valeurs comptées à part, jamais en dur) :')
  l.push('')
  for (const f of m.fichiersDeVariables) l.push(`- ${code(`frontend/${f}`)}`)
  l.push('')
  l.push(`"En dur" : ${m.definitions.enDur}`)
  l.push('')
  l.push('## Synthèse')
  l.push('')
  l.push(
    tableau(
      ['Catégorie', 'Occurrences', 'Valeurs distinctes', 'Remarque'],
      [
        ['Espacements (CSS)', esp.jetonsCss, esp.valeursDistinctesCss, `${esp.echelle4px.part} % des jetons px/rem/0 sur l'échelle 4 px`],
        ['Espacements (classes Vuetify)', esp.classes.occurrences, esp.classes.distinctes, `${esp.classes.nonGenerees.length} classes sans style généré (carte $spacers, familles et variantes désactivées dans vuetify-settings.scss)`],
        ['Arrondis (CSS)', c.arrondis.jetonsCss, c.arrondis.valeursDistinctesCss, `${c.arrondis.surEchelleVuetify.part} % sur l'échelle Vuetify (0, 2, 4, 8, 24 px, pilule, 50 %)`],
        ['Arrondis (props et classes)', somme(c.arrondis.props, () => true) + somme(c.arrondis.classes, () => true), c.arrondis.props.length + c.arrondis.classes.length, ''],
        ['Ombres (CSS)', c.ombres.occurrencesCss, c.ombres.valeursDistinctesCss, `${c.ombres.parType['en-dur'] ?? 0} en dur`],
        ['Ombres (elevation)', somme(c.ombres.props, () => true) + somme(c.ombres.classes, () => true), c.ombres.props.length + c.ombres.classes.length, `${somme(c.ombres.sansEffet, () => true)} occurrences au-dessus de ${m.vuetify.elevationMax} (sans effet)`],
        ['Animations (déclarations)', c.animations.occurrencesDeclarations, c.animations.valeursDistinctes, `${c.animations.durees.length} durées, ${c.animations.courbes.length} courbes, ${c.animations.keyframes.total} @keyframes`],
        ['Icônes MDI', c.icones.mdi.occurrences, c.icones.mdi.distinctes, `registre : ${c.icones.registre.entrees} entrées`],
        ['Tailles de police', c.taillesPolice.occurrences, c.taillesPolice.valeursDistinctes, ''],
        ['Couleurs en dur (styles et templates)', c.couleurs.occurrencesEnDur, c.couleurs.valeursDistinctesEnDur, `hors fichiers de variables`],
        ['Couleurs dans les scripts', c.couleurs.scripts.occurrences, c.couleurs.scripts.distinctes, 'chaînes des .ts et <script>'],
      ]
    )
  )

  l.push('## Espacements')
  l.push('')
  l.push(`${code('$spacer')} : ${m.vuetify.spacerPx} px (défaut Vuetify 4, ${m.vuetify.spacerSurchargeDansVuetifySettings ? 'surchargé' : 'non surchargé'} dans ${code('vuetify-settings.scss')}). Crans de la carte ${code('$spacers')} du projet (seuls générés) : ${Object.entries(m.vuetify.spacersGeneres).map(([k, v]) => `${k} = ${v}`).join(', ')} ; négatifs : ${m.vuetify.spacersNegatifsGeneres.join(', ')}.${m.vuetify.spacerDansVariablesSass ? ` ${code('app/assets/sass/base/_variables.sass')} déclare aussi ${code(`$spacer: ${m.vuetify.spacerDansVariablesSass}`)}, variable du projet que Vuetify ne reçoit pas.` : ''}`)
  l.push('')
  l.push(`Part sur l'échelle 4 px. Dénominateur : ${esp.echelle4px.denominateur}.`)
  l.push('')
  l.push(
    tableau(
      ['Périmètre', 'Jetons', 'Sur échelle 4 px', 'Part'],
      [
        ['CSS, zéros compris', esp.echelle4px.jetonsAbsolus, esp.echelle4px.surEchelle, `${esp.echelle4px.part} %`],
        ['CSS, hors zéros', esp.echelle4px.horsZero.jetons, esp.echelle4px.horsZero.surEchelle, `${esp.echelle4px.horsZero.part} %`],
        ['CSS et classes Vuetify', esp.echelle4px.avecClassesVuetify.jetons, esp.echelle4px.avecClassesVuetify.surEchelle, `${esp.echelle4px.avecClassesVuetify.part} %`],
      ]
    )
  )
  l.push(`Jetons CSS par type : ${Object.entries(esp.parType).sort((a, b) => b[1] - a[1]).map(([k, v]) => `${k} ${v}`).join(', ')}.`)
  l.push('')
  l.push('Top 15 par équivalent px (CSS et classes) :')
  l.push('')
  l.push(tableau(['px', 'Échelle 4 px', 'Occurrences CSS', 'Occurrences classes', 'Total', 'Fichiers'], top(esp.parEquivalentPx).map(e => [e.px, e.surEchelle4px ? 'oui' : 'non', e.occurrencesCss, e.occurrencesClasses, e.occurrences, e.fichiers])))
  l.push('Top 15 des valeurs CSS brutes :')
  l.push('')
  l.push(tableau(['Valeur', 'Type', 'Équivalent px', 'Occurrences', 'Fichiers'], top(esp.valeursCss).map(e => [code(e.valeur), e.type, e.px ?? '', e.occurrences, e.fichiers])))
  l.push('Top 15 des classes utilitaires :')
  l.push('')
  l.push(tableau(['Classe', 'px', 'Occurrences', 'Fichiers'], top(esp.classes.valeurs).map(e => [code(e.valeur), e.px ?? 'auto', e.occurrences, e.fichiers])))
  if (esp.classes.nonGenerees.length) {
    l.push(`Classes d'espacement sans style généré (valeur hors carte, famille désactivée ou variante responsive coupée) : ${esp.classes.nonGenerees.map(e => `${code(e.valeur)} (${e.occurrences})`).join(', ')}.`)
    l.push('')
  }

  const arr = c.arrondis
  l.push('## Arrondis')
  l.push('')
  l.push(`Échelle Vuetify 4 (${code('$border-radius-root')} = 4px) : sm 2px, défaut et md 4px, lg 8px, xl 24px, pill 9999px, circle 50 %. Directions de classes désactivées dans ${code('vuetify-settings.scss')} : ${m.vuetify.directionsArrondiDesactivees.join(', ') || 'aucune'}.`)
  l.push('')
  l.push(`Part des jetons CSS sur cette échelle : ${arr.surEchelleVuetify.surEchelle} / ${arr.surEchelleVuetify.jetons} (${arr.surEchelleVuetify.part} %).`)
  l.push('')
  l.push(tableau(['Valeur CSS', 'Équivalent px', 'Échelle Vuetify', 'Occurrences', 'Fichiers'], top(arr.valeursCss).map(e => [code(e.valeur), e.px ?? '', e.surEchelleVuetify ? 'oui' : 'non', e.occurrences, e.fichiers])))
  l.push(tableau(['Prop rounded', 'Rayon', 'Occurrences', 'Fichiers'], top(arr.props).map(e => [code(e.valeur), e.px, e.occurrences, e.fichiers])))
  l.push(tableau(['Classe', 'Rayon', 'Générée', 'Occurrences', 'Fichiers'], top(arr.classes).map(e => [code(e.valeur), e.px, e.generee ? 'oui' : 'non', e.occurrences, e.fichiers])))

  const omb = c.ombres
  l.push('## Ombres')
  l.push('')
  l.push(`Valeurs CSS par type : ${Object.entries(omb.parType).map(([k, v]) => `${k} ${v}`).join(', ')}. Vuetify 4 ne génère ${code('.elevation-N')} que de 0 à ${m.vuetify.elevationMax}.`)
  l.push('')
  l.push(tableau(['Valeur', 'Propriété', 'Type', 'Occurrences', 'Fichiers'], top(omb.valeursCss).map(e => [code(e.valeur), e.propriete, e.type, e.occurrences, e.fichiers])))
  l.push(tableau(['Prop ou classe elevation', 'Sans effet (> 5)', 'Occurrences', 'Fichiers'], top([...omb.props, ...omb.classes].sort((a, b) => b.occurrences - a.occurrences)).map(e => [code(e.valeur), e.sansEffet ? 'oui' : 'non', e.occurrences, e.fichiers])))

  const ani = c.animations
  l.push('## Animations')
  l.push('')
  l.push(`${ani.keyframes.total} ${code('@keyframes')} (${ani.keyframes.nomsDistincts} noms) dans ${ani.keyframes.fichiers} fichiers. ${code('prefers-reduced-motion')} géré dans ${ani.prefersReducedMotion.fichiers.length} fichiers ; classe globale ${code('.accessibility-reduced-motion')} dans ${ani.prefersReducedMotion.classeGlobale.map(code).join(', ') || 'aucun fichier'}. ${ani.fichiersAnimesSansPrefersReducedMotion.length} fichiers animés (durée de transition ou d'animation de plus de 1 ms, ou @keyframes) sans ${code('prefers-reduced-motion')} local. La classe ${code('.accessibility-reduced-motion')} est posée par le réglage d'accessibilité du site (${code('utils/accessibilityLayout.ts')}, avec l'agrandissement), pas par la préférence du système.`)
  l.push('')
  l.push(tableau(['Durée', 'Occurrences', 'Fichiers'], top(ani.durees).map(e => [e.valeur, e.occurrences, e.fichiers])))
  l.push(tableau(['Courbe', 'Occurrences', 'Fichiers'], top(ani.courbes).map(e => [code(e.valeur), e.occurrences, e.fichiers])))
  l.push(tableau(['Déclaration', 'Occurrences', 'Fichiers'], top(ani.declarations).map(e => [code(e.valeur), e.occurrences, e.fichiers])))
  l.push(tableau(['Transition Vue ou Vuetify', 'Occurrences', 'Fichiers'], top(ani.transitionsVue, 10).map(e => [code(e.valeur), e.occurrences, e.fichiers])))

  const ico = c.icones
  l.push('## Icônes')
  l.push('')
  l.push(`${ico.mdi.distinctes} icônes MDI distinctes, ${ico.mdi.occurrences} occurrences (templates, scripts, .ts). Registre ${code(ico.registre.fichier)} : ${ico.registre.entrees} entrées, ${ico.registre.nonUtilisees.length} sans usage trouvé, ${ico.registre.absentesDuRegistre.length} noms utilisés absents du registre. Autres familles : ${ico.autresFamilles.svgInline.occurrences} ${code('<svg>')} en ligne, ${ico.autresFamilles.importsMdiJs.identifiants} identifiants ${code('@mdi/js')} importés hors registre, ${ico.autresFamilles.aliasVuetify.length} alias Vuetify (${code('$...')}). Icônes dynamiques (nom calculé) : ${somme(ico.dynamiques, () => true)}.`)
  l.push('')
  l.push(tableau(['Icône', 'Occurrences', 'Fichiers'], top(ico.mdi.valeurs).map(e => [code(e.valeur), e.occurrences, e.fichiers])))
  l.push(tableau(['Taille de v-icon', 'Occurrences', 'Fichiers'], top(ico.tailles).map(e => [code(e.valeur), e.occurrences, e.fichiers])))
  if (ico.registre.absentesDuRegistre.length) {
    l.push(`Noms absents du registre (rendus vides, ou noms partiels construits par concaténation) : ${ico.registre.absentesDuRegistre.map(e => `${code(e.valeur)} (${e.exemples[0]})`).join(', ')}.`)
    l.push('')
  }

  const pol = c.taillesPolice
  l.push('## Tailles de police')
  l.push('')
  l.push(`Par type : ${Object.entries(pol.parType).sort((a, b) => b[1] - a[1]).map(([k, v]) => `${k} ${v}`).join(', ')}.`)
  l.push('')
  l.push(tableau(['Valeur', 'Type', 'Équivalent px', 'Occurrences', 'Fichiers'], top(pol.valeurs).map(e => [code(e.valeur), e.type, e.px ?? '', e.occurrences, e.fichiers])))

  const cou = c.couleurs
  l.push('## Couleurs')
  l.push('')
  l.push(`En dur hors fichiers de variables : ${cou.occurrencesEnDur} occurrences, ${cou.valeursDistinctesEnDur} valeurs (${Object.entries(cou.parType).map(([k, v]) => `${k} ${v}`).join(', ')}). Déjà tokenisées : ${somme(cou.tokenisees, () => true)} ${code('rgb(var(--...))')} ou ${code('rgba(var(--...), a)')}. Fichiers de variables : ${cou.fichiersDeVariables.occurrences} occurrences, ${cou.fichiersDeVariables.distinctes} valeurs.`)
  l.push('')
  l.push(`Props et classes Vuetify : ${somme(cou.vuetify.theme, () => true)} couleurs de thème, ${somme(cou.vuetify.material, () => true)} couleurs Material hors thème (${top(cou.vuetify.material, 6).map(e => `${code(e.valeur)} ${e.occurrences}`).join(', ')}), ${somme(cou.vuetify.enDur, () => true)} valeurs hex ou rgb().`)
  l.push('')
  l.push(tableau(['Couleur', 'Type', 'Occurrences', 'Fichiers'], top(cou.valeursEnDur).map(e => [code(e.valeur), e.type, e.occurrences, e.fichiers])))
  l.push(`Couleurs dans les scripts : ${cou.scripts.occurrences} occurrences, ${cou.scripts.distinctes} valeurs (top : ${top(cou.scripts.valeurs, 5).map(e => `${code(e.valeur)} ${e.occurrences}`).join(', ')}).`)
  l.push('')

  l.push('## Répertoires')
  l.push('')
  l.push('Valeurs en dur par répertoire (2 niveaux sous app/), hors fichiers de variables. Icônes : occurrences mdi-*.')
  l.push('')
  l.push(tableau(['Répertoire', 'Fichiers', 'Espacements', 'Arrondis', 'Ombres', 'Animations', 'Polices', 'Couleurs', 'Total en dur', 'Icônes'], top(s.parRepertoire, 20).map(r => [code(r.repertoire), r.fichiers, r.espacements, r.arrondis, r.ombres, r.animations, r.taillesPolice, r.couleurs, r.totalEnDur, r.icones])))

  l.push('## Limites')
  l.push('')
  l.push('- Lecture par motifs, pas par un vrai analyseur : une construction rare peut échapper au comptage ou être mal classée.')
  l.push('- Valeurs calculées (calc(), clamp(), min(), max(), v-bind() en CSS, expressions Sass avec $variables, interpolations #{}) : comptées comme "calculée", "variable-sass" ou "interpolee", jamais décomposées. Une valeur Sass mêlant variable et longueur (ex. $spacer 16px) compte pour un seul jeton.')
  l.push(`- Liaisons :style dont la valeur n'est pas une chaîne littérale (computed, ternaire sans chaîne, gabarit avec \${}) : comptées à part (${c.stylesDynamiques.occurrences} propriétés), leurs valeurs ne sont pas lues. Les objets de style construits dans le script et passés par nom ne sont pas lus non plus.`)
  l.push('- Classes : seules les classes écrites dans class et :class (chaînes) sont lues ; une classe construite par concaténation ou passée par prop échappe au comptage.')
  l.push('- Rayons et ombres par défaut des composants Vuetify (variables Sass internes) et props globales (defaults) ne sont pas comptés.')
  l.push('- Noms de couleurs CSS : cherchés seulement dans les propriétés de couleur, les propriétés personnalisées (--x) et les variables Sass. Les couleurs hex dans les chaînes de script peuvent inclure de faux positifs (ancre #add, #cafe).')
  l.push('- Icônes : les noms mdi-* sont cherchés dans tout le texte (templates, scripts, .ts). Un nom construit par concaténation donne un nom partiel. Les icônes venues des données (API, YAML des verticales, contenus) ne sont pas vues.')
  l.push('- Animations : dans une transition raccourcie, le premier temps est la durée, le second le délai. Les transitions JS (GSAP, Web Animations) ne sont pas lues.')
  l.push('- Équivalent px des rem à base 16 ; em et % ne sont pas convertis. Les espacements sont comptés par jeton (padding: 8px 16px donne deux valeurs) ; le lint compte par déclaration.')
  l.push('- Arrondis : une valeur de 999px ou plus est rangée avec la pilule (9999px) de Vuetify.')
  l.push(`- Registre d'icônes : "sans usage trouvé" est une borne haute, car les noms venus des données ne sont pas vus.`)
  l.push('- Faits Vuetify ($spacer, $rounded, élévations 0 à 5) relevés dans vuetify 4.1.5 (node_modules du dépôt principal) et 4.2.3 (version de frontend/package.json, paquet npm) : identiques.')
  l.push('')
  return l.join('\n')
}

const resultat = synthese(analyser())
fs.mkdirSync(path.dirname(SORTIE), { recursive: true })
fs.writeFileSync(SORTIE, `${JSON.stringify(resultat, null, 2)}\n`)
process.stdout.write(markdown(resultat))
