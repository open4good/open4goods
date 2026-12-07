// GOU-3625 : donnees de prod des maquettes de bandeau d'en-tete (categorie, recherche, article) et mesure de l'existant.
// Usage : PLAYWRIGHT_CORE=<chemin de playwright-core> CHROME=<chromium> node donnees-bandeau.mjs <dossier de maquettes>
// Ecrit <dossier>/donnees-prod.json, <dossier>/img/*.webp (vignettes 240 px) et <dossier>/captures/existant-*.png
// (premier ecran de la prod a 390 et 1440 px). Plausible, Hotjar et /contrib/ sont bloques.
import fs from 'node:fs'
import path from 'node:path'

const BASE = 'https://nudger.fr'
const dir = process.argv[2]
for (const d of ['img', 'captures', 'mesures']) fs.mkdirSync(path.join(dir, d), { recursive: true })
const { chromium } = await import(process.env.PLAYWRIGHT_CORE || 'playwright-core')
const browser = await chromium.launch({ executablePath: process.env.CHROME, args: ['--no-sandbox'] })

const TAILLES = { 390: { width: 390, height: 844, isMobile: true, deviceScaleFactor: 2 }, 1440: { width: 1440, height: 900, deviceScaleFactor: 1 } }

// Bandeau = plus grand ancetre du h1 qui reste sous 1,2 ecran et couvre presque toute la largeur.
const mesure = () => {
  const h1 = document.querySelector('h1')
  const vw = innerWidth
  let band = h1
  for (let el = h1; el && el !== document.body; el = el.parentElement) {
    const r = el.getBoundingClientRect()
    if (r.width >= vw * 0.9 && r.height < innerHeight * 1.2 && el.tagName !== 'MAIN') band = el
  }
  const rb = band?.getBoundingClientRect()
  const premierLien = [...document.querySelectorAll('a[href*="/contrib/"]')].map((a) => a.getBoundingClientRect()).find((r) => r.height > 0)
  return {
    h1: h1?.innerText.trim() || null,
    h1Taille: h1 ? getComputedStyle(h1).fontSize : null,
    bandeau: rb ? { haut: Math.round(rb.top + scrollY), hauteur: Math.round(rb.height), fond: getComputedStyle(band).backgroundImage !== 'none' ? 'image ou degrade' : getComputedStyle(band).backgroundColor } : null,
    premierLienMarchand: premierLien ? Math.round(premierLien.top + scrollY) : null,
  }
}

async function vignette(page, src) {
  return page.evaluate(async (s) => {
    const img = new Image(); img.crossOrigin = 'anonymous'; img.src = s; await img.decode()
    const k = 240 / Math.max(img.width, img.height); const c = document.createElement('canvas')
    c.width = Math.round(img.width * k); c.height = Math.round(img.height * k)
    c.getContext('2d').drawImage(img, 0, 0, c.width, c.height)
    return c.toDataURL('image/webp', 0.8)
  }, src).catch(() => null)
}

async function ouvrir(url, taille) {
  const ctx = await browser.newContext({ locale: 'fr-FR', viewport: { width: TAILLES[taille].width, height: TAILLES[taille].height }, deviceScaleFactor: TAILLES[taille].deviceScaleFactor, isMobile: !!TAILLES[taille].isMobile, colorScheme: 'light' })
  const page = await ctx.newPage()
  await page.route(/plausible|hotjar|\/contrib\//, (r) => r.abort())
  await page.goto(BASE + url, { waitUntil: 'networkidle', timeout: 90000 }).catch(() => null)
  await page.waitForTimeout(1500)
  return { ctx, page }
}

// Article : celui de la remesure GOU-3579 (« Quelle taille de TV »).
const PAGES = { categorie: '/televiseurs', recherche: '/rechercher?q=lave-linge', article: '/blog/quelle-taille-de-tv-choisir-pour-son-salon' }
const sortie = { date: new Date().toISOString(), version: null, pages: {} }
{
  const { ctx, page } = await ouvrir('/', 1440)
  sortie.version = await page.evaluate(() => (document.body.innerText.match(/v1\.0\.\d+/) || [null])[0])
  await ctx.close()
}

for (const [cle, url] of Object.entries(PAGES)) {
  const p = { url, mesures: {} }
  for (const taille of [390, 1440]) {
    const { ctx, page } = await ouvrir(url, taille)
    await page.screenshot({ path: path.join(dir, 'captures', `existant-${cle}-${taille}.png`) })
    p.mesures[taille] = await page.evaluate(mesure)
    if (taille === 1440) {
      await page.evaluate(async () => { for (let y = 0; y < 3000; y += 400) { scrollTo(0, y); await new Promise((r) => setTimeout(r, 150)) } scrollTo(0, 0) })
      Object.assign(p, await page.evaluate((k) => {
        const ld = [...document.querySelectorAll('script[type="application/ld+json"]')].flatMap((s) => { try { const d = JSON.parse(s.textContent); return d['@graph'] || [d] } catch { return [] } })
        const crumbs = ld.find((x) => x['@type'] === 'BreadcrumbList')?.itemListElement?.map((i) => i.name) || []
        const h1 = document.querySelector('h1')
        const txt = document.body.innerText
        const base = { filAriane: crumbs, titre: h1?.innerText.trim() }
        // Cartes produit : plus petits blocs qui portent un nom, un prix et une note sur 20.
        const blocs = [...document.querySelectorAll('main *')].filter((el) => el.children.length && /\/ ?20/.test(el.innerText) && /€/.test(el.innerText) && el.innerText.length < 500)
        const lire = (el) => {
          const t = el.innerText
          return {
            nom: t.split('\n').map((x) => x.trim()).find((x) => /[A-Z]{2,}/.test(x) && !/^(NEUF|OCCASION)/.test(x)) || null,
            prix: (t.match(/(\d[\d\s\u202f\u00a0]*,\d{2})\s*€/) || [])[1] || null,
            etat: (t.match(/\b(NEUF|OCCASION|RECONDITIONNÉ)\b/) || [])[1] || null,
            marchand: (t.match(/€\s*\n+\s*([^\n]+)/) || [])[1]?.trim() || null,
            note: (t.match(/(\d+,\d)\s*\n*\s*\/ ?20/) || [])[1] || null,
            // Lien de la fiche : dans la carte ou chez ses ancetres proches (la carte cliquable englobe le bloc).
            href: (() => {
              for (let e = el, n = 0; e && n < 6; e = e.parentElement, n++) {
                const h = [e, ...e.querySelectorAll('a[href]')].map((a) => a.getAttribute?.('href')).find((x) => x && /\d{8,14}/.test(x))
                if (h) return h
              }
              return null
            })(),
          }
        }
        const cartes = blocs.filter((el) => !blocs.some((o) => o !== el && el.contains(o))).map(lire)
        if (k === 'categorie') {
          const intro = [...document.querySelectorAll('main p')].map((x) => x.innerText.trim()).find((t) => t.length > 80) || null
          const sous = [...document.querySelectorAll('a[href^="/televiseurs/televiseur-"]')].map((a) => a.innerText.trim()).filter(Boolean)
          return { ...base, intro, premier: cartes[0] || null, sousCategories: [...new Set(sous)].slice(0, 6), total: (txt.match(/(\d[\d\s  ]*) produits/) || [])[1]?.replace(/\D/g, '') || null }
        }
        if (k === 'recherche') {
          return {
            ...base,
            catalogue: (txt.match(/parmi ([\d\s  ]+) produits évalués/) || [])[1]?.replace(/\D/g, '') || null,
            notes: (txt.match(/Produits évalués \((\d+)\)/) || [])[1] || null,
            groupe: (txt.match(/Produits évalués \(\d+\)\s*\n+\s*([^\n]+)\s*\n+\s*(\d+) produits/) || []).slice(1),
            resultats: cartes.slice(0, 2),
          }
        }
        const art = ld.find((x) => /Article|BlogPosting/.test(x['@type']))
        const chapo = [...document.querySelectorAll('main p')].map((x) => x.innerText.trim()).find((t) => t.length > 120) || null
        return { ...base, titre: art?.headline || base.titre, date: art?.datePublished || null, maj: art?.dateModified || null, auteur: [].concat(art?.author || [])[0]?.name || null, image: [].concat(art?.image || [])[0]?.url || [].concat(art?.image || [])[0] || null, chapo, lecture: (txt.match(/(\d+) min(ute)?s? de lecture/) || [])[0] || null }
      }, cle))
    }
    await ctx.close()
  }
  sortie.pages[cle] = p
  console.error(cle, url, JSON.stringify(p.mesures))
}

// Produits montres sous le bandeau (memes GTIN que les maquettes couleurs de GOU-3622).
const PRODUITS = [['3701542105884', 'TV, bonne note'], ['8806097212324', 'TV, mauvaise note'], ['6921081515426', 'lave-linge, bonne note'], ['8806098652136', 'lave-linge, mauvaise note']]
sortie.produits = []
{
  const { ctx, page } = await ouvrir('/', 1440)
  for (const [gtin, role] of PRODUITS) {
    await page.goto(`${BASE}/${gtin}`, { waitUntil: 'domcontentloaded', timeout: 60000 })
    const p = await page.evaluate(() => {
      const ld = [...document.querySelectorAll('script[type="application/ld+json"]')].flatMap((s) => { const d = JSON.parse(s.textContent); return d['@graph'] || [d] })
      const prod = ld.find((x) => x['@type'] === 'Product'); const offers = prod.offers || {}
      return { nom: prod.name, url: location.pathname, image: [].concat(prod.image)[0], note: +(prod.description.match(/score impact ([\d.]+)\/20/) || [])[1] || null, prixMin: offers.lowPrice ?? offers.price ?? null, offres: offers.offerCount ?? null }
    })
    const data = await vignette(page, p.image)
    if (data) fs.writeFileSync(path.join(dir, 'img', `${gtin}.webp`), Buffer.from(data.split(',')[1], 'base64'))
    sortie.produits.push({ gtin, role, ...p, vignette: data ? `img/${gtin}.webp` : null })
    await page.waitForTimeout(800)
  }
  const aVignetter = [...(sortie.pages.recherche?.resultats || []).map((r, i) => [r, `recherche-${i + 1}`]), [sortie.pages.categorie?.premier, 'categorie-premier']]
  for (const [r, nom] of aVignetter) {
    if (!r?.href) continue
    await page.goto(BASE + r.href, { waitUntil: 'domcontentloaded', timeout: 60000 })
    r.image = await page.evaluate(() => {
      const ld = [...document.querySelectorAll('script[type="application/ld+json"]')].flatMap((s) => { try { const d = JSON.parse(s.textContent); return d['@graph'] || [d] } catch { return [] } })
      return [].concat(ld.find((x) => x['@type'] === 'Product')?.image || [])[0] || null
    })
    const data = r.image ? await vignette(page, r.image) : null
    if (data) { fs.writeFileSync(path.join(dir, 'img', `${nom}.webp`), Buffer.from(data.split(',')[1], 'base64')); r.vignette = `img/${nom}.webp` }
    await page.waitForTimeout(800)
  }
  if (sortie.pages.article?.image) {
    await page.goto(BASE + sortie.pages.article.url, { waitUntil: 'domcontentloaded' })
    const data = await page.evaluate(async (s) => {
      const img = new Image(); img.crossOrigin = 'anonymous'; img.src = s; await img.decode()
      const k = 720 / Math.max(img.width, img.height); const c = document.createElement('canvas')
      c.width = Math.round(img.width * k); c.height = Math.round(img.height * k)
      c.getContext('2d').drawImage(img, 0, 0, c.width, c.height)
      return c.toDataURL('image/webp', 0.75)
    }, sortie.pages.article.image).catch(() => null)
    if (data) { fs.writeFileSync(path.join(dir, 'img', 'article.webp'), Buffer.from(data.split(',')[1], 'base64')); sortie.pages.article.vignette = 'img/article.webp' }
  }
  await ctx.close()
}
await browser.close()
// Remplacements typographiques du lint du depot (scripts/python/text_replacements.py) appliques au JSON versionne.
const TYPO = { '\u2014': '-', '\u2013': '-', '\u00ab': '"', '\u00bb': '"', '\u2026': '...', '\u2018': "'", '\u2019': "'", '\u2022': '-', '\u25cf': '-' }
const json = JSON.stringify(sortie, null, 2).replace(/[\u2014\u2013\u00ab\u00bb\u2026\u2018\u2019\u2022\u25cf]/g, (c) => JSON.stringify(TYPO[c]).slice(1, -1))
fs.writeFileSync(path.join(dir, 'donnees-prod.json'), json + '\n')
