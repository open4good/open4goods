// GOU-3622 : donnees de prod des maquettes (nom, note, prix, nombre d'offres, vignette) lues sur nudger.fr.
// Usage : PLAYWRIGHT_CORE=<chemin de playwright-core> CHROME=<chromium> node donnees-prod.mjs <dossier de maquettes>
// Ecrit <dossier>/donnees-prod.json et <dossier>/img/<gtin>.webp (vignette 240 px, pour des maquettes sans reseau).
import fs from 'node:fs'
import path from 'node:path'

const BASE = 'https://nudger.fr'
const PRODUITS = [
  ['3701542105884', 'TV, bonne note'],
  ['8806097212324', 'TV, mauvaise note'],
  ['6921081515426', 'lave-linge, bonne note'],
  ['8806098652136', 'lave-linge, mauvaise note'],
  ['7333394148687', 'lave-vaisselle, bonne note'],
  ['7333394145372', 'lave-vaisselle, fiche la plus cliquee'],
]
const dir = process.argv[2]
fs.mkdirSync(path.join(dir, 'img'), { recursive: true })
const { chromium } = await import(process.env.PLAYWRIGHT_CORE || 'playwright-core')
const browser = await chromium.launch({ executablePath: process.env.CHROME, args: ['--no-sandbox'] })
const page = await browser.newPage({ locale: 'fr-FR' })
await page.route(/plausible|hotjar|\/contrib\//, (r) => r.abort())

const produits = []
for (const [gtin, role] of PRODUITS) {
  await page.goto(`${BASE}/${gtin}`, { waitUntil: 'domcontentloaded', timeout: 60000 })
  const p = await page.evaluate(() => {
    const ld = [...document.querySelectorAll('script[type="application/ld+json"]')].flatMap((s) => { const d = JSON.parse(s.textContent); return d['@graph'] || [d] })
    const prod = ld.find((x) => x['@type'] === 'Product')
    const offers = prod.offers || {}
    const crumbs = ld.find((x) => x['@type'] === 'BreadcrumbList')?.itemListElement || []
    return {
      nom: prod.name, url: location.pathname, image: [].concat(prod.image)[0],
      note: +(prod.description.match(/score impact ([\d.]+)\/20/) || [])[1] || null,
      prixMin: offers.lowPrice ?? offers.price ?? null, offres: offers.offerCount ?? null,
      categorie: crumbs[1]?.name || null, marchand: (document.body.innerText.match(/(Darty|Cdiscount|Fnac|Boulanger|Amazon|Rue du Commerce|Electro Depot|Ubaldi)/) || [])[1] || null,
    }
  })
  // Vignette 240 px redessinee dans la page (pas de dependance d'image en Node).
  const data = await page.evaluate(async (src) => {
    const img = new Image(); img.crossOrigin = 'anonymous'; img.src = src; await img.decode()
    const s = 240 / Math.max(img.width, img.height); const c = document.createElement('canvas')
    c.width = Math.round(img.width * s); c.height = Math.round(img.height * s)
    c.getContext('2d').drawImage(img, 0, 0, c.width, c.height)
    return c.toDataURL('image/webp', 0.8)
  }, p.image).catch(() => null)
  if (data) fs.writeFileSync(path.join(dir, 'img', `${gtin}.webp`), Buffer.from(data.split(',')[1], 'base64'))
  produits.push({ gtin, role, ...p, vignette: data ? `img/${gtin}.webp` : null })
  console.error(gtin, p.nom, p.note, p.prixMin, p.offres, data ? 'img ok' : 'img absente')
  await page.waitForTimeout(800)
}

await page.goto(`${BASE}/televiseurs`, { waitUntil: 'networkidle', timeout: 60000 }).catch(() => null)
const categorie = await page.evaluate(() => {
  const h1 = document.querySelector('h1')
  const intro = h1?.closest('section,header,div')?.parentElement?.querySelector('p')?.innerText || null
  const sous = [...document.querySelectorAll('a[href^="/televiseurs/televiseur-"]')].map((a) => a.innerText.trim()).filter(Boolean)
  return { url: location.pathname, h1: h1?.innerText.trim(), intro, sousCategories: [...new Set(sous)].slice(0, 6), total: (document.body.innerText.match(/(\d[\d\s ]*) produits/) || [])[1] || null }
})
const version = await page.evaluate(() => (document.body.innerText.match(/v1\.0\.\d+/) || [null])[0])
await browser.close()
fs.writeFileSync(path.join(dir, 'donnees-prod.json'), JSON.stringify({ date: new Date().toISOString(), version, categorie, produits }, null, 2) + '\n')
console.error(categorie)
