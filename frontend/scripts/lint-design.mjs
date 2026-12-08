#!/usr/bin/env node
// GOU-3625, GOU-3880 : fait tourner le garde-fou de lint de la DA (stylelint et bloc ESLint)
// sur frontend/app et compte les avertissements par famille, par étiquette et par répertoire.
//
// Usage : pnpm lint:design [--json <fichier>] [--summary <fichier>]
//
// - --json : JSON des comptes, par exemple pour une mesure datée
//   docs/design/maquettes/echelles/mesures/violations-lint-AAAA-MM-JJ.json ;
// - --summary : fichier où ajouter le Markdown (défaut : $GITHUB_STEP_SUMMARY, le résumé du
//   job CI).
//
// Le tableau Markdown des comptes est imprimé sur la sortie standard. Aucune règle ne
// corrige les fichiers (pas de --fix). Les avertissements ne font jamais échouer la commande ;
// elle échoue si un outil plante, si une option stylelint est invalide ou si aucun fichier
// n'est lu. Une erreur d'analyse est listée et annoncée en ::warning::, sans échec.

import { execFileSync, spawnSync } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const ICI = path.dirname(fileURLToPath(import.meta.url))
const DEPOT = path.resolve(ICI, '../..')
const FRONTEND = path.join(DEPOT, 'frontend')
const DATE = new Date().toISOString().slice(0, 10)

// Outils dont la version est notée dans le JSON (versions figées dans frontend/package.json).
const OUTILS = [
  'stylelint',
  'postcss-html',
  'postcss-scss',
  'stylelint-declaration-strict-value',
  'eslint',
  'eslint-plugin-vue',
  '@typescript-eslint/parser',
  'typescript',
]

// Règles du bloc ESLint de la DA (config/lint/eslint-design.mjs) : les seules lancées ici.
const REGLES_ESLINT = new Set(['no-restricted-syntax', 'vue/no-restricted-syntax'])

// Familles du résumé. espacement-hors-echelle est inclus dans espacement-non-tokenise.
const FAMILLES = {
  Espacements: ['espacement-non-tokenise', 'espacement-hors-echelle'],
  'Tailles de police': ['police-taille'],
  Couleurs: ['couleur-hex', 'couleur-nom', 'couleur-fonction', 'design/couleur-style', 'design/couleur-prop'],
  'ECharts et scripts': ['design/couleur-script', 'design/taille-script'],
  'Longueurs en ligne': ['design/taille-style'],
}

function option(nom, defaut) {
  const i = process.argv.indexOf(nom)
  return i >= 0 && process.argv[i + 1] ? path.resolve(process.argv[i + 1]) : defaut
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
  const rapport = path.join(os.tmpdir(), `lint-design-${process.pid}-stylelint.json`)
  fs.rmSync(rapport, { force: true })
  const r = lancer(
    process.execPath,
    [
      path.join(FRONTEND, 'node_modules/stylelint/bin/stylelint.mjs'),
      '--config', path.join(FRONTEND, 'stylelint.config.mjs'),
      '--formatter', 'json',
      '--output-file', rapport,
      'app/**/*.{vue,scss,sass,css}',
    ],
    { cwd: FRONTEND, env: { ...process.env, NODE_NO_WARNINGS: '1' } }
  )
  if (!fs.existsSync(rapport)) throw new Error(`stylelint n'a pas produit de rapport :\n${r.stderr}`)
  // Les fichiers de variables (ignoreFiles) figurent dans le rapport avec ignored: true.
  const resultats = JSON.parse(fs.readFileSync(rapport, 'utf8')).filter(res => !res.ignored)
  fs.rmSync(rapport, { force: true })
  const optionsInvalides = resultats.flatMap(res => res.invalidOptionWarnings ?? [])
  if (optionsInvalides.length) throw new Error(`Option stylelint invalide : ${optionsInvalides.map(o => o.text).join(' ; ')}`)
  return resultats.map(res => ({
    fichier: res.source,
    messages: res.warnings.map(w => ({ regle: w.rule, etiquette: w.rule === 'CssSyntaxError' ? 'erreur-analyse' : etiquette(w.rule, w.text), texte: w.text, ligne: w.line })),
  }))
}

// Config ESLint du projet (eslint.config.mjs), réduite aux règles du bloc de la DA ; les
// directives eslint-disable des autres règles ne sont pas signalées comme inutiles.
async function lancerEslint() {
  const { ESLint } = await import('eslint')
  const eslint = new ESLint({
    cwd: FRONTEND,
    ruleFilter: ({ ruleId }) => REGLES_ESLINT.has(ruleId),
    overrideConfig: { linterOptions: { reportUnusedDisableDirectives: 'off' } },
  })
  const resultats = await eslint.lintFiles(['app'])
  return resultats.map(res => ({
    fichier: res.filePath,
    messages: res.messages.filter(m => m.fatal || REGLES_ESLINT.has(m.ruleId)).map(m => ({ regle: m.ruleId ?? 'erreur-analyse', etiquette: m.ruleId ? etiquette(m.ruleId, m.message) : 'erreur-analyse', texte: m.message, ligne: m.line })),
  }))
}

function compter(resultats) {
  if (!resultats.length) throw new Error('Aucun fichier lu.')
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
    OUTILS.map(nom => [nom, JSON.parse(fs.readFileSync(path.join(FRONTEND, 'node_modules', nom, 'package.json'), 'utf8')).version])
  )
}

function markdown(sortie) {
  const lignes = []
  const tableau = (entetes, rangs) => {
    lignes.push(`| ${entetes.join(' | ')} |`, `| ${entetes.map(() => '---').join(' | ')} |`)
    for (const r of rangs) lignes.push(`| ${r.join(' | ')} |`)
    lignes.push('')
  }
  const outils = [['stylelint', sortie.stylelint], ['ESLint', sortie.eslint]]
  const commit = sortie.meta.commit ? `, commit \`${sortie.meta.commit}\`` : ''
  lignes.push(`## Lint de la DA : ${sortie.stylelint.total + sortie.eslint.total} avertissements${commit}`, '')
  lignes.push(`stylelint ${sortie.stylelint.total}, ESLint ${sortie.eslint.total}. Avertissements seulement : ils ne bloquent ni le lint ni la CI (docs/design/lint.md).`, '')
  const comptes = Object.fromEntries(outils.flatMap(([, outil]) => Object.entries(outil.parRegle).map(([e, r]) => [e, r.violations])))
  const autres = Object.keys(comptes).filter(e => !Object.values(FAMILLES).flat().includes(e))
  const familles = Object.entries({ ...FAMILLES, ...(autres.length ? { Autres: autres } : {}) })
  tableau(['Famille', 'Étiquettes', 'Avertissements'], familles.map(([f, etiquettes]) => [f, etiquettes.map(e => `\`${e}\``).join(', '), etiquettes.reduce((s, e) => s + (comptes[e] ?? 0), 0)]))
  lignes.push('`espacement-hors-echelle` est inclus dans `espacement-non-tokenise` : une même déclaration compte dans les deux.', '')
  for (const [nom, outil] of outils) {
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

let commit
try {
  commit = execFileSync('git', ['rev-parse', '--short', 'HEAD'], { cwd: DEPOT, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim()
} catch {
  commit = null
}
const sortie = {
  meta: {
    cartes: ['GOU-3625', 'GOU-3880'],
    date: DATE,
    commit,
    cible: 'frontend/app',
    configStylelint: 'frontend/stylelint.config.mjs',
    configEslint: 'frontend/config/lint/eslint-design.mjs',
    versions: versions(),
    note: 'stylelint compte une violation par déclaration (une par unité pour police-taille, une par couleur pour couleur-hex et couleur-nom) ; ESLint une par noeud signalé.',
  },
  stylelint: compter(lancerStylelint()),
  eslint: compter(await lancerEslint()),
}
const SORTIE = option('--json')
if (SORTIE) {
  fs.mkdirSync(path.dirname(SORTIE), { recursive: true })
  fs.writeFileSync(SORTIE, `${JSON.stringify(sortie, null, 2)}\n`)
}
const RESUME = option('--summary', process.env.GITHUB_STEP_SUMMARY)
if (RESUME) fs.appendFileSync(RESUME, `${markdown(sortie)}\n`)
process.stdout.write(markdown(sortie))
for (const e of [...sortie.stylelint.erreursAnalyse, ...sortie.eslint.erreursAnalyse]) {
  console.log(`::warning file=${e.fichier},line=${e.ligne},title=Lint de la DA::Erreur d'analyse, fichier non compté : ${e.message}`)
}
