// GOU-3622 : captures PNG 390 et 1440 px des maquettes couleurs, contraste mesure sur chaque texte rendu des maquettes,
// et captures du mode sombre actuel de la prod (point de comparaison).
// Usage : PLAYWRIGHT_CORE=<chemin de playwright-core> CHROME=<chromium> node captures-couleurs.mjs [maquette...]
// Avec des noms de maquettes (ex. categorie-haut, GOU-3853) : seules ces captures et leurs lignes de
// mesures/maquettes-contraste.json sont refaites, sans les captures de la prod.
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { probe, fails } from './contraste-pages.mjs'

const here = path.dirname(fileURLToPath(import.meta.url))
const dir = path.resolve(here, '../maquettes/couleurs')
const shots = path.join(dir, 'captures')
fs.mkdirSync(shots, { recursive: true })
const TOUTES = ['roles', 'categorie-haut', 'carte-produit', 'entete-barre-mobile', 'etats', 'logo-sombre']
const seules = process.argv.slice(2)
const MAQUETTES = seules.length ? TOUTES.filter((m) => seules.includes(m)) : TOUTES
const VUES = { 390: { width: 390, height: 844 }, 1440: { width: 1440, height: 900 } }

const { chromium } = await import(process.env.PLAYWRIGHT_CORE || 'playwright-core')
const browser = await chromium.launch({ executablePath: process.env.CHROME, args: ['--no-sandbox'] })
const bilan = []
for (const [w, viewport] of Object.entries(VUES)) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 1 })
  await ctx.route(/^https?:/, (r) => r.abort()) // maquettes autonomes : toute requete reseau est refusee
  const page = await ctx.newPage()
  for (const m of MAQUETTES) {
    await page.goto(pathToFileURL(path.join(dir, `${m}.html`)).href)
    await page.evaluate(() => document.fonts.ready)
    await page.screenshot({ path: path.join(shots, `${m}-${w}.png`), fullPage: true })
    if (m === 'roles' || m === 'logo-sombre') continue // tableaux de mesure, pas des maquettes de page
    const items = (await page.evaluate(probe)).filter((i) => !i.t.startsWith('Proposition GOU-3622'))
    const ko = items.filter(fails)
    bilan.push({ maquette: m, largeur: +w, textes: items.length, nonMesurables: items.filter((i) => !i.bg).length, echecs: ko.length, exemples: ko.slice(0, 5) })
  }
  await ctx.close()
}
// Existant : mode sombre de la prod (preference systeme), haut de /televiseurs et d'une fiche, 390 et 1440 px.
for (const [w, viewport] of Object.entries(seules.length ? {} : VUES)) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 1, colorScheme: 'dark', locale: 'fr-FR' })
  await ctx.route(/plausible|hotjar|\/contrib\//, (r) => r.abort())
  const page = await ctx.newPage()
  for (const [nom, url] of [['categorie', '/televiseurs'], ['fiche', '/7333394145372']]) {
    await page.goto(`https://nudger.fr${url}`, { waitUntil: 'networkidle', timeout: 60000 }).catch(() => null)
    await page.waitForTimeout(2000)
    await page.screenshot({ path: path.join(shots, `existant-sombre-${nom}-${w}.png`) })
  }
  await ctx.close()
}
await browser.close()
const fichier = path.join(dir, 'mesures', 'maquettes-contraste.json')
const avant = seules.length && fs.existsSync(fichier) ? JSON.parse(fs.readFileSync(fichier, 'utf8')) : []
const tout = avant.length ? avant.map((b) => bilan.find((n) => n.maquette === b.maquette && n.largeur === b.largeur) || b) : bilan
fs.writeFileSync(fichier, JSON.stringify(tout, null, 2) + '\n')
for (const b of bilan) console.log(`${b.maquette} ${b.largeur} px : ${b.textes} textes, ${b.nonMesurables} non mesurables (degrade), ${b.echecs} sous le seuil`)
