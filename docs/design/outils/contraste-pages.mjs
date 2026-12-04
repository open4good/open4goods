// GOU-3622 : releve des couples texte / fond sur les 10 pages les plus vues (protocole de GOU-3579, ordinateur 1440 px),
// puis simulation : combien d'echecs disparaissent si les anciennes couleurs prennent les roles proposes.
// Usage : PLAYWRIGHT_CORE=<chemin de playwright-core> CHROME=<chromium> node contraste-pages.mjs releve <sortie.json>
//         node contraste-pages.mjs simule <releve.json>        (sans reseau)
import fs from 'node:fs'
import { pathToFileURL } from 'node:url'
import { loadRoles, ratio } from './contraste-roles.mjs'

const BASE = 'https://nudger.fr'
const PAGES = [
  ['fiche-electrolux', '/lave-vaisselles/7333394145372-lave-vaisselle-electrolux-e62lb200s'],
  ['fiche-philips', '/televiseurs/8718863046678-televiseur-philips-55oled76012-2025'],
  ['categorie-tv', '/televiseurs'],
  ['souscat-55', '/televiseurs/televiseur-55-pouces'],
  ['article', '/blog/quelle-taille-de-tv-choisir-pour-son-salon'],
  ['blog', '/blog'],
  ['opendata', '/opendata'],
  ['opendata-gtin', '/opendata/gtin'],
  ['accueil', '/'],
  ['recherche', '/rechercher?q=lave-linge'],
]

// Sonde executee dans la page : chaque element portant un texte visible, compte une fois (meme regle que GOU-3579).
export const probe = () => {
  const parse = (c) => { const m = c.match(/rgba?\(([^)]+)\)/); if (!m) return null; const p = m[1].split(/[ ,/]+/).filter(Boolean).map(Number); return { r: p[0], g: p[1], b: p[2], a: p.length > 3 ? p[3] : 1 } }
  const blend = (fg, bg) => ({ r: fg.r * fg.a + bg.r * (1 - fg.a), g: fg.g * fg.a + bg.g * (1 - fg.a), b: fg.b * fg.a + bg.b * (1 - fg.a), a: 1 })
  const hex = (c) => '#' + [c.r, c.g, c.b].map((v) => Math.round(v).toString(16).padStart(2, '0')).join('').toUpperCase()
  const bgOf = (el) => {
    const layers = []
    for (let e = el; e; e = e.parentElement) {
      const s = getComputedStyle(e)
      if (s.backgroundImage && s.backgroundImage !== 'none') return null
      const c = parse(s.backgroundColor); if (c && c.a > 0) { layers.push(c); if (c.a >= 1) break }
    }
    let bg = { r: 255, g: 255, b: 255, a: 1 }
    for (let i = layers.length - 1; i >= 0; i--) bg = blend(layers[i], bg)
    return bg
  }
  const items = []
  const seen = new Set()
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
  while (walker.nextNode()) {
    const n = walker.currentNode; const t = n.textContent.trim(); if (!t) continue
    const el = n.parentElement; if (!el || seen.has(el)) continue; seen.add(el)
    if (el.closest('script,style,noscript,svg,[aria-hidden="true"]')) continue
    const s = getComputedStyle(el); const r = el.getBoundingClientRect()
    if (r.width < 1 || r.height < 1) continue
    let hidden = false
    for (let e = el; e; e = e.parentElement) { const cs = getComputedStyle(e); if (cs.display === 'none' || +cs.opacity === 0 || cs.visibility === 'hidden') { hidden = true; break } }
    if (hidden) continue
    const fg = parse(s.color); if (!fg) continue
    const bg = bgOf(el)
    const fs = parseFloat(s.fontSize); const fw = +s.fontWeight || 400
    items.push({ t: t.slice(0, 40), fg: hex(fg), fa: +fg.a.toFixed(2), bg: bg ? hex(bg) : null, large: fs >= 24 || (fs >= 18.66 && fw >= 700), link: !!el.closest('a,button') })
  }
  return items
}

const releve = async (out) => {
  const { chromium } = await import(process.env.PLAYWRIGHT_CORE || 'playwright-core')
  const browser = await chromium.launch({ executablePath: process.env.CHROME, args: ['--no-sandbox'] })
  const pages = {}
  for (const [name, path] of PAGES) {
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'fr-FR', colorScheme: 'light' })
    await ctx.route(/plausible|hotjar|\/contrib\//, (r) => r.abort())
    const page = await ctx.newPage()
    await page.goto(BASE + path, { waitUntil: 'networkidle', timeout: 60000 }).catch(() => null)
    await page.waitForTimeout(2500)
    await page.evaluate(async () => { for (let y = 0; y < document.documentElement.scrollHeight; y += 600) { scrollTo(0, y); await new Promise((r) => setTimeout(r, 120)) } scrollTo(0, 0) })
    await page.waitForTimeout(1500)
    const version = await page.evaluate(() => (document.body.innerText.match(/v1\.0\.\d+/) || [null])[0])
    pages[name] = { path, version, items: await page.evaluate(probe) }
    console.error(name, version, pages[name].items.length)
    await ctx.close()
    await new Promise((r) => setTimeout(r, 1000)) // debit modere vers la prod
  }
  await browser.close()
  // JSON compact, caracteres non ASCII echappes (le lint du depot refuse la ponctuation typographique brute).
  fs.writeFileSync(out, JSON.stringify({ date: new Date().toISOString(), base: BASE, viewport: '1440x900', pages }).replace(/[\u007f-\uffff]/g, (c) => '\\u' + c.charCodeAt(0).toString(16).padStart(4, '0')))
}

// Ancienne couleur de texte -> role propose (theme clair). Fond clair = luminance > 0,4.
const clair = loadRoles().themes.clair
const SCORE_TEXT = { '#5BDB3B': clair['score.high.text'], '#FFCD90': clair['score.mid.text'], '#FF8479': clair['score.low.text'] }
const remap = (it, avecNote) => {
  const light = it.bg && ratio(it.bg, '#000000') > 9
  let fg = it.fg
  if (it.bg === '#00DE9F') fg = clair['text.on-action']
  else if (light && fg === '#00DE9F') fg = clair['text.accent']
  else if (light && (fg === '#00A1C2' || fg === '#0088D6')) fg = clair['text.link']
  else if (light && fg === '#004A63' && it.fa < 1) fg = clair['text.tertiary'] // texte en transparence -> niveau 3 opaque
  else if (light && fg === '#EEEEEE') fg = clair['text.secondary']
  else if (avecNote && light && SCORE_TEXT[fg]) fg = SCORE_TEXT[fg]
  return { ...it, fg, fa: fg === it.fg ? it.fa : 1 }
}
const blendHex = (fg, a, bg) => {
  const f = [1, 3, 5].map((i) => parseInt(fg.slice(i, i + 2), 16)); const b = [1, 3, 5].map((i) => parseInt(bg.slice(i, i + 2), 16))
  return '#' + f.map((v, i) => Math.round(v * a + b[i] * (1 - a)).toString(16).padStart(2, '0')).join('')
}
export const fails = (it) => it.bg && ratio(blendHex(it.fg, it.fa, it.bg), it.bg) < (it.large ? 3 : 4.5)

const simule = (file) => {
  const data = JSON.parse(fs.readFileSync(file, 'utf8'))
  const lines = ['| Page | Textes | Echecs actuels | dont #00DE9F | Apres roles (A) | Apres roles + note fiche v3 (B) |', '|---|---|---|---|---|---|']
  const tot = { n: 0, f: 0, brand: 0, a: 0, b: 0 }
  const residus = {}
  for (const [name, p] of Object.entries(data.pages)) {
    const n = p.items.length
    const f = p.items.filter(fails); const brand = f.filter((i) => i.fg === '#00DE9F').length
    const a = p.items.map((i) => remap(i, false)).filter(fails).length
    const bItems = p.items.map((i) => remap(i, true)).filter(fails)
    for (const i of bItems) { const k = `${i.fg}${i.fa < 1 ? ` (opacite ${i.fa})` : ''} sur ${i.bg}`; residus[k] = (residus[k] || 0) + 1 }
    Object.assign(tot, { n: tot.n + n, f: tot.f + f.length, brand: tot.brand + brand, a: tot.a + a, b: tot.b + bItems.length })
    lines.push(`| ${name} | ${n} | ${f.length} | ${brand} | ${a} | ${bItems.length} |`)
  }
  lines.push(`| **Total** | **${tot.n}** | **${tot.f}** | **${tot.brand}** | **${tot.a}** | **${tot.b}** |`, '', 'Echecs restants apres (B), par couple :', '')
  for (const [k, v] of Object.entries(residus).sort((x, y) => y[1] - x[1]).slice(0, 15)) lines.push(`- ${k} : ${v}`)
  console.log(`Releve du ${data.date} (${data.base}, ${data.viewport}, ${Object.values(data.pages)[0].version})\n`)
  console.log(lines.join('\n'))
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [cmd, file] = process.argv.slice(2)
  if (cmd === 'releve') await releve(file)
  else if (cmd === 'simule') simule(file)
  else console.error('usage : node contraste-pages.mjs releve|simule <fichier.json>')
}
