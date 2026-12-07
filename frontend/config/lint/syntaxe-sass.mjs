// GOU-3625 : syntaxe PostCSS pour le Sass indenté (.sass et blocs <style lang="sass">).
//
// Pourquoi pas une syntaxe existante :
// - postcss-sass, que postcss-html charge par défaut pour lang="sass", n'est plus maintenue :
//   elle plante dans postcss-html (TypeError qui arrête tout stylelint) et ne lit pas les
//   sélecteurs sur plusieurs lignes ;
// - sass-parser (Dart Sass) lit le Sass indenté, mais ses noeuds viennent d'une autre copie de
//   postcss : une fois rattachés au document de postcss-html, ils perdent leurs propriétés
//   (decl.prop vaut undefined et stylelint plante). Il refuse aussi "0%, 100%" dans @keyframes.
//
// Ici, on convertit le Sass indenté en SCSS sans changer les numéros de ligne ni les colonnes
// (on ajoute seulement "{", ";" et "}" en fin de ligne), puis postcss-scss analyse le résultat.
// Les positions des avertissements restent celles du fichier source.
// Limite : pas de --fix (la sortie serait du SCSS). Mixins abrégés : +x devient @include x,
// =x devient @mixin x (colonnes décalées sur ces lignes seulement).
//
// Dépendance : postcss-scss (devDependencies du frontend).

import { createRequire } from 'node:module'

const require = createRequire(import.meta.url)
const postcssScss = require('postcss-scss')

// Parenthèses ouvertes moins fermées, hors chaînes.
function solde(texte) {
  let n = 0
  let guillemet = null
  for (const c of texte) {
    if (guillemet) {
      if (c === guillemet) guillemet = null
    } else if (c === '"' || c === "'") guillemet = c
    else if (c === '(') n++
    else if (c === ')') n--
  }
  return n
}

// Position d'un commentaire // de fin de ligne (hors chaînes et url(...)), ou -1.
function debutCommentaire(ligne) {
  let guillemet = null
  for (let i = 0; i < ligne.length - 1; i++) {
    const c = ligne[i]
    if (guillemet) {
      if (c === guillemet) guillemet = null
    } else if (c === '"' || c === "'") guillemet = c
    else if (c === '/' && ligne[i + 1] === '/' && !/url\([^)]*$/i.test(ligne.slice(0, i))) return i
  }
  return -1
}

const sansCommentaire = ligne => (debutCommentaire(ligne) < 0 ? ligne : ligne.slice(0, debutCommentaire(ligne)))

// Ajoute un suffixe à une ligne, avant son éventuel commentaire // de fin.
function ajouter(ligne, suffixe) {
  const i = debutCommentaire(ligne)
  if (i < 0) return ligne.replace(/\s*$/, '') + suffixe
  return ligne.slice(0, i).replace(/\s*$/, '') + suffixe + ' ' + ligne.slice(i)
}

const retrait = ligne => ligne.match(/^[ \t]*/)[0].length

export function sassVersScss(source) {
  const lignes = String(source).split('\n')
  const sortie = [...lignes]

  // 1. Instructions logiques : une ou plusieurs lignes physiques (virgule finale ou parenthèse
  //    ouverte). Les commentaires comptent aussi : en Sass indenté, un sélecteur suivi d'un seul
  //    commentaire plus indenté est une règle vide. Un commentaire couvre les lignes plus
  //    indentées qui le suivent.
  const instructions = []
  for (let i = 0; i < lignes.length; i++) {
    const brute = lignes[i]
    const texte = brute.trim()
    if (!texte) continue
    const r = retrait(brute)
    if (texte.startsWith('//') || texte.startsWith('/*')) {
      const bloc = texte.startsWith('/*')
      let fin = i
      while (!(bloc && lignes[fin].includes('*/')) && fin + 1 < lignes.length && lignes[fin + 1].trim() !== '' && retrait(lignes[fin + 1]) > r) {
        fin++
        if (!bloc) sortie[fin] = sortie[fin].replace(/^(\s*)/, '$1//')
      }
      if (bloc && !lignes[fin].includes('*/')) sortie[fin] = `${sortie[fin]} */`
      instructions.push({ debut: i, fin, retrait: r, texte, commentaire: true })
      i = fin
      continue
    }
    let fin = i
    let effectif = sansCommentaire(texte)
    while (fin + 1 < lignes.length && (solde(effectif) > 0 || effectif.trim().endsWith(','))) {
      fin++
      effectif += ` ${sansCommentaire(lignes[fin])}`
    }
    instructions.push({ debut: i, fin, retrait: r, texte, commentaire: false })
    i = fin
  }

  // 2. Une instruction suivie d'une instruction plus indentée ouvre un bloc ; les autres
  //    finissent par ";" (rien pour un commentaire). Les blocs se ferment en fin de ligne de
  //    leur dernière instruction.
  const ouverts = []
  for (let k = 0; k < instructions.length; k++) {
    const courante = instructions[k]
    const suivante = instructions[k + 1]
    if (/^\+/.test(courante.texte)) sortie[courante.debut] = sortie[courante.debut].replace(/^(\s*)\+/, '$1@include ')
    else if (/^=/.test(courante.texte)) sortie[courante.debut] = sortie[courante.debut].replace(/^(\s*)=/, '$1@mixin ')
    const ouvre = !courante.commentaire && Boolean(suivante) && suivante.retrait > courante.retrait
    if (!courante.commentaire) sortie[courante.fin] = ajouter(sortie[courante.fin], ouvre ? ' {' : ';')
    if (ouvre) {
      ouverts.push(courante.retrait)
      continue
    }
    const retraitSuivant = suivante ? suivante.retrait : -1
    let fermetures = ''
    while (ouverts.length && ouverts[ouverts.length - 1] >= retraitSuivant) {
      ouverts.pop()
      fermetures += ' }'
    }
    if (fermetures) sortie[courante.fin] = ajouter(sortie[courante.fin], fermetures)
  }
  return sortie.join('\n')
}

function parse(css, options) {
  return postcssScss.parse(sassVersScss(css), options)
}

export default { parse, stringify: postcssScss.stringify }
