// GOU-3625 : captures 390/1440 et mesures des maquettes de bandeau (hauteur, premier produit, contraste du bandeau).
// Usage : PLAYWRIGHT_CORE=<chemin de playwright-core> CHROME=<chromium> node captures-bandeau.mjs <dossier de maquettes>
// Ecrit <dossier>/captures/<maquette>-<largeur>.png (premier ecran) et <dossier>/mesures/bandeau-<date>.json.
// Contraste : formule WCAG 2.x, fond = premier ancetre opaque ; seuil 4,5:1, 3:1 pour un grand texte (24 px, ou 18,66 px gras).
import fs from 'node:fs'
import path from 'node:path'
import { pathToFileURL } from 'node:url'

const dir = process.argv[2]
const { chromium } = await import(process.env.PLAYWRIGHT_CORE || 'playwright-core')
const browser = await chromium.launch({ executablePath: process.env.CHROME, args: ['--no-sandbox', '--allow-file-access-from-files'] })
const TAILLES = { 390: { viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, isMobile: true }, 1440: { viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 } }
const MAQUETTES = ['categorie-a', 'categorie-b', 'recherche-a', 'recherche-b', 'article-a', 'article-b']

const mesurer = () => {
  const lum = (c) => { const [r, g, b] = c.map((v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4 }); return 0.2126 * r + 0.7152 * g + 0.0722 * b }
  const rgb = (s) => (s.match(/[\d.]+/g) || []).map(Number)
  const fond = (el) => { for (let e = el; e; e = e.parentElement) { const c = rgb(getComputedStyle(e).backgroundColor); if (c.length === 3 || c[3] > 0) return c.slice(0, 3) } return [255, 255, 255] }
  const head = document.querySelector('.pagehead')
  const rh = head.getBoundingClientRect()
  const textes = [...head.querySelectorAll('*')].filter((el) => [...el.childNodes].some((n) => n.nodeType === 3 && n.textContent.trim()) && el.getBoundingClientRect().width > 0)
  const echecs = []
  for (const el of textes) {
    const cs = getComputedStyle(el); const fg = rgb(cs.color).slice(0, 3); const bg = fond(el)
    const [l1, l2] = [lum(fg), lum(bg)].sort((a, b) => b - a); const ratio = (l1 + 0.05) / (l2 + 0.05)
    const px = parseFloat(cs.fontSize); const grand = px >= 24 || (px >= 18.66 && +cs.fontWeight >= 700)
    if (ratio < (grand ? 3 : 4.5)) echecs.push({ texte: el.textContent.trim().slice(0, 40), ratio: +ratio.toFixed(2) })
  }
  // Equivalent du premier lien marchand mesure sur la prod (GOU-3579) : bouton « Voir les offres » de la premiere carte.
  const premier = [...document.querySelectorAll('.visual .card .btn, main .card .btn')].find((b) => b.getBoundingClientRect().height > 0)
  const saut = document.querySelector('.jump')
  return {
    bandeau: { haut: Math.round(rh.top + scrollY), hauteur: Math.round(rh.height) },
    premierLienOffres: premier ? Math.round(premier.getBoundingClientRect().top + scrollY) : null,
    actionVersProduits: saut ? Math.round(saut.getBoundingClientRect().top + scrollY) : null,
    textesBandeau: textes.length, echecsContraste: echecs,
  }
}

const sortie = { date: new Date().toISOString().slice(0, 10), maquettes: {} }
for (const m of MAQUETTES) {
  sortie.maquettes[m] = {}
  for (const [w, opts] of Object.entries(TAILLES)) {
    const ctx = await browser.newContext({ ...opts, locale: 'fr-FR' })
    const page = await ctx.newPage()
    await page.goto(pathToFileURL(path.resolve(dir, `${m}.html`)).href, { waitUntil: 'load' })
    await page.evaluate(() => document.fonts.ready)
    await page.screenshot({ path: path.join(dir, 'captures', `${m}-${w}.png`) })
    sortie.maquettes[m][w] = await page.evaluate(mesurer)
    await ctx.close()
  }
  console.error(m, JSON.stringify(sortie.maquettes[m]))
}
await browser.close()
fs.writeFileSync(path.join(dir, 'mesures', `bandeau-${sortie.date}.json`), JSON.stringify(sortie, null, 2) + '\n')
