#!/usr/bin/env node
// GOU-3625 : fait tourner le garde-fou de lint de la DA (stylelint et bloc ESLint) sur
// frontend/app sans toucher au projet, et compte les violations par règle et par répertoire.
//
// Usage : node docs/design/outils/lint/run-lint.mjs [--outils <dossier>] [--sortie <json>]
//
// - --outils : dossier où installer les outils (défaut : <tmp>/nudger-design-lint). Les
//   versions sont figées ci-dessous ; le dossier est réutilisé s'il est déjà prêt ;
// - --sortie : JSON des comptes (défaut :
//   docs/design/maquettes/echelles/mesures/violations-lint-AAAA-MM-JJ.json).
//
// Le tableau Markdown des comptes est imprimé sur la sortie standard. Aucune règle ne
// corrige les fichiers (pas de --fix). Il faut Node 22 ou plus et npm (accès au registre).

import { execFileSync, spawnSync } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const ICI = path.dirname(fileURLToPath(import.meta.url))
const DEPOT = path.resolve(ICI, '../../../..')
const FRONTEND = path.join(DEPOT, 'frontend')
const DATE = new Date().toISOString().slice(0, 10)

// Versions figées. ESLint, eslint-plugin-vue, @typescript-eslint/parser et typescript suivent
// frontend/package.json ; stylelint reste en 16 (dernière majeure testée ici).
const OUTILS = {
  stylelint: '16.26.1',
  'postcss-html': '2.0.1',
  'postcss-scss': '4.0.9',
  'stylelint-declaration-strict-value': '1.13.0',
  eslint: '10.14.0',
  'eslint-plugin-vue': '10.12.1',
  'vue-eslint-parser': '10.5.1',
  '@typescript-eslint/parser': '8.72.2',
  typescript: '6.0.3',
}

function option(nom, defaut) {
  const i = process.argv.indexOf(nom)
  return i >= 0 && process.argv[i + 1] ? path.resolve(process.argv[i + 1]) : defaut
}

const DOSSIER_OUTILS = option('--outils', path.join(os.tmpdir(), 'nudger-design-lint'))
const SORTIE = option('--sortie', path.join(DEPOT, `docs/design/maquettes/echelles/mesures/violations-lint-${DATE}.json`))

function installerOutils() {
  fs.mkdirSync(DOSSIER_OUTILS, { recursive: true })
  const pret = Object.entries(OUTILS).every(([nom, version]) => {
    const fichier = path.join(DOSSIER_OUTILS, 'node_modules', nom, 'package.json')
    return fs.existsSync(fichier) && JSON.parse(fs.readFileSync(fichier, 'utf8')).version === version
  })
  if (pret) return
  if (!fs.existsSync(path.join(DOSSIER_OUTILS, 'package.json'))) {
    fs.writeFileSync(path.join(DOSSIER_OUTILS, 'package.json'), `${JSON.stringify({ name: 'nudger-design-lint', private: true }, null, 2)}\n`)
  }
  const paquets = Object.entries(OUTILS).map(([nom, version]) => `${nom}@${version}`)
  process.stderr.write(`Installation des outils dans ${DOSSIER_OUTILS}\n`)
  execFileSync('npm', ['install', '--no-audit', '--no-fund', '--ignore-scripts', ...paquets], { cwd: DOSSIER_OUTILS, stdio: ['ignore', 'ignore', 'inherit'] })
}

function lancer(commande, args, options) {
  const r = spawnSync(commande, args, { encoding: 'utf8', maxBuffer: 256 * 1024 * 1024, ...options })
  if (r.error) throw r.error
  return r
}

// Regroupe par 2 premiers niveaux sous app/ (même règle que inventaire-echelles.mjs).
function groupeDe(absolu) {
  const rel = path.relative(FRONTEND, absolu).split(path.sep).join('/')
  const parties = rel.split('/')
  if (parties[0] !== 'app') return parties.slice(0, 2).join('/')
  const sousApp = parties.slice(1)
  if (sousApp.length >= 3) return `${sousApp[0]}/${sousApp[1]}`
  if (sousApp.length === 2) return `${sousApp[0]}/(racine)`
  return '(racine app)'
}

const etiquette = (regle, texte) => texte.match(/^\[([\w/-]+)\]/)?.[1] ?? regle

function lancerStylelint() {
  const rapport = path.join(DOSSIER_OUTILS, 'rapport-stylelint.json')
  fs.rmSync(rapport, { force: true })
  const r = lancer(
    process.execPath,
    [
      path.join(DOSSIER_OUTILS, 'node_modules/stylelint/bin/stylelint.mjs'),
      '--config', path.join(ICI, 'stylelint.config.mjs'),
      '--formatter', 'json',
      '--output-file', rapport,
      '--allow-empty-input',
      `${FRONTEND}/app/**/*.{vue,scss,sass,css}`,
    ],
    { cwd: DOSSIER_OUTILS, env: { ...process.env, NODE_PATH: path.join(DOSSIER_OUTILS, 'node_modules'), NODE_NO_WARNINGS: '1' } }
  )
  if (!fs.existsSync(rapport)) throw new Error(`stylelint n'a pas produit de rapport :\n${r.stderr}`)
  // Les fichiers de variables (ignoreFiles) figurent dans le rapport avec ignored: true.
  const resultats = JSON.parse(fs.readFileSync(rapport, 'utf8')).filter(res => !res.ignored)
  return resultats.map(res => ({
    fichier: res.source,
    messages: res.warnings.map(w => ({ regle: w.rule, etiquette: w.rule === 'CssSyntaxError' ? 'erreur-analyse' : etiquette(w.rule, w.text), texte: w.text, ligne: w.line })),
  }))
}

function lancerEslint() {
  const configTemporaire = path.join(DOSSIER_OUTILS, 'eslint.design.config.mjs')
  fs.writeFileSync(
    configTemporaire,
    [
      '// Fichier généré par docs/design/outils/lint/run-lint.mjs : config minimale qui charge',
      '// les analyseurs Vue et TypeScript, puis le bloc proposé (eslint-design.mjs).',
      "import vue from 'eslint-plugin-vue'",
      "import vueParser from 'vue-eslint-parser'",
      "import tsParser from '@typescript-eslint/parser'",
      `import { designBlocks } from '${pathToFileURL(path.join(ICI, 'eslint-design.mjs')).href}'`,
      '',
      `const basePath = ${JSON.stringify(FRONTEND)}`,
      'export default [',
      "  { basePath, ignores: ['**/node_modules/**', '.nuxt/**', '.output/**'] },",
      '  {',
      "    basePath, files: ['**/*.vue'], plugins: { vue },",
      "    languageOptions: { parser: vueParser, parserOptions: { parser: tsParser, ecmaVersion: 'latest', sourceType: 'module', extraFileExtensions: ['.vue'] } },",
      '  },',
      "  { basePath, files: ['**/*.ts'], languageOptions: { parser: tsParser, parserOptions: { ecmaVersion: 'latest', sourceType: 'module' } } },",
      '  ...designBlocks.map(bloc => ({ ...bloc, basePath })),',
      ']',
      '',
    ].join('\n')
  )
  const rapport = path.join(DOSSIER_OUTILS, 'rapport-eslint.json')
  fs.rmSync(rapport, { force: true })
  const r = lancer(
    process.execPath,
    [
      path.join(DOSSIER_OUTILS, 'node_modules/eslint/bin/eslint.js'),
      '--config', configTemporaire,
      '--no-inline-config',
      '--format', 'json',
      '--output-file', rapport,
      'app',
    ],
    { cwd: FRONTEND, env: { ...process.env, NODE_NO_WARNINGS: '1' } }
  )
  if (!fs.existsSync(rapport)) throw new Error(`ESLint n'a pas produit de rapport :\n${r.stderr}`)
  const resultats = JSON.parse(fs.readFileSync(rapport, 'utf8'))
  return resultats.map(res => ({
    fichier: res.filePath,
    messages: res.messages.map(m => ({ regle: m.ruleId ?? 'erreur-analyse', etiquette: m.ruleId ? etiquette(m.ruleId, m.message) : 'erreur-analyse', texte: m.message, ligne: m.line })),
  }))
}

function compter(resultats) {
  const parRegle = {}
  const parRepertoire = {}
  const erreursAnalyse = []
  let fichiersLus = 0
  let fichiersTouches = 0
  // Ordre stable : stylelint traite les fichiers en parallèle.
  const tries = [...resultats].sort((a, b) => a.fichier.localeCompare(b.fichier))
  for (const res of tries) {
    fichiersLus++
    if (res.messages.length) fichiersTouches++
    const groupe = groupeDe(res.fichier)
    for (const m of res.messages) {
      if (m.etiquette === 'erreur-analyse') {
        erreursAnalyse.push({ fichier: path.relative(DEPOT, res.fichier), ligne: m.ligne, message: m.texte })
        continue
      }
      parRegle[m.etiquette] ??= { regle: m.regle, violations: 0 }
      parRegle[m.etiquette].violations++
      parRepertoire[groupe] ??= { total: 0 }
      parRepertoire[groupe][m.etiquette] = (parRepertoire[groupe][m.etiquette] ?? 0) + 1
      parRepertoire[groupe].total++
    }
  }
  const total = Object.values(parRegle).reduce((s, r) => s + r.violations, 0)
  const repertoires = Object.entries(parRepertoire)
    .sort((a, b) => b[1].total - a[1].total || a[0].localeCompare(b[0]))
    .map(([repertoire, comptes]) => ({
      repertoire,
      ...Object.fromEntries(Object.entries(comptes).sort(([a], [b]) => (a === 'total' ? 1 : b === 'total' ? -1 : a.localeCompare(b)))),
    }))
  return { fichiersLus, fichiersTouches, total, parRegle, parRepertoire: repertoires, erreursAnalyse }
}

function versions() {
  return Object.fromEntries(
    Object.keys(OUTILS).map(nom => [nom, JSON.parse(fs.readFileSync(path.join(DOSSIER_OUTILS, 'node_modules', nom, 'package.json'), 'utf8')).version])
  )
}

function markdown(sortie) {
  const lignes = []
  const tableau = (entetes, rangs) => {
    lignes.push(`| ${entetes.join(' | ')} |`, `| ${entetes.map(() => '---').join(' | ')} |`)
    for (const r of rangs) lignes.push(`| ${r.join(' | ')} |`)
    lignes.push('')
  }
  for (const [nom, outil] of [['stylelint', sortie.stylelint], ['ESLint', sortie.eslint]]) {
    lignes.push(`### ${nom} : ${outil.total} violations, ${outil.fichiersTouches} fichiers touchés sur ${outil.fichiersLus} analysés`)
    lignes.push('')
    tableau(['Étiquette', 'Règle', 'Violations'], Object.entries(outil.parRegle).sort((a, b) => b[1].violations - a[1].violations).map(([e, r]) => [`\`${e}\``, `\`${r.regle}\``, r.violations]))
    const etiquettes = Object.keys(outil.parRegle).sort((a, b) => outil.parRegle[b].violations - outil.parRegle[a].violations)
    tableau(['Répertoire', ...etiquettes.map(e => `\`${e}\``), 'Total'], outil.parRepertoire.map(r => [`\`${r.repertoire}\``, ...etiquettes.map(e => r[e] ?? 0), r.total]))
    if (outil.erreursAnalyse.length) {
      lignes.push(`Erreurs d'analyse (${outil.erreursAnalyse.length}) : ${outil.erreursAnalyse.map(e => `\`${e.fichier}:${e.ligne}\``).join(', ')}.`)
      lignes.push('')
    }
  }
  return lignes.join('\n')
}

installerOutils()
let commit = null
try {
  commit = execFileSync('git', ['rev-parse', '--short', 'HEAD'], { cwd: DEPOT, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim()
} catch {
  commit = null
}
const sortie = {
  meta: {
    carte: 'GOU-3625',
    date: DATE,
    commit,
    cible: 'frontend/app',
    configStylelint: 'docs/design/outils/lint/stylelint.config.mjs',
    configEslint: 'docs/design/outils/lint/eslint-design.mjs',
    versions: versions(),
    note: 'stylelint compte une violation par déclaration (une par unité pour police-taille, une par couleur pour couleur-hex et couleur-nom) ; ESLint une par noeud signalé.',
  },
  stylelint: compter(lancerStylelint()),
  eslint: compter(lancerEslint()),
}
fs.mkdirSync(path.dirname(SORTIE), { recursive: true })
fs.writeFileSync(SORTIE, `${JSON.stringify(sortie, null, 2)}\n`)
process.stdout.write(markdown(sortie))
