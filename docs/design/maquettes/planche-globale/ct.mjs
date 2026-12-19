// GOU-4593 : copie de docs/design/outils/contraste-textes.mjs (main 6b7b3c686c) ; seul ajout, le cookie nudger-proto (PROTO=p|b).
// GOU-3957 : contraste WCAG 2.x de chaque texte visible, thème clair et sombre, 390 et 1440 px. Couleur calculée ×
// opacités cumulées des ancêtres, composée sur la pile des fonds (couleur ou chaque arrêt d'un dégradé CSS, pire
// cas). Hors bandeau PageHeader et éléments désactivés. Les textes du héros de l'accueil, posés sur une photo
// (<img>), sont mesurés au pixel : texte masqué, pixel le plus défavorable derrière sa boîte, sans ombre portée.
// Formats lus : rgb()/rgba() et color(srgb r g b / a) (composantes 0-1, alpha compris), pour le texte, les fonds et
// les arrêts de dégradé. Toute autre couleur calculée (oklch, oklab, lab, color(display-p3 …), hsl non normalisé…)
// n'est PAS mesurée : elle est comptée et listée dans `unparsed` (texte ou fond concerné, valeur, élément), jamais
// écartée en silence. Limite restante : ces textes restent sans ratio tant que le format n'est pas ajouté ici.
// Exemple reproductible : docs/design/outils/exemples/contraste-color-srgb.html (voir son en-tête).
// Usage (depuis frontend/) : PW=$PWD/node_modules/@playwright/test/index.mjs CHROME=<chromium> \
//   node ../docs/design/outils/contraste-textes.mjs <base> <sortie.json> [chemin…]
// THEMES=light,dark et WIDTHS=390,1440 par défaut. Le thème est forcé par le cookie open4goods-preferred-theme.
import fs from 'node:fs'
const [base, out, ...paths] = process.argv.slice(2)
const PATHS = paths.length ? paths : ['/', '/televiseurs', '/rechercher?q=lave-linge']
const { chromium } = await import(process.env.PW || '@playwright/test')
const probe = () => {
  const nums = s => s.split(/[ ,/]+/).filter(Boolean).map(v => v === 'none' ? 0 : Number(v))
  const parse = c => {
    const k = c.match(/^color\(srgb ([^)]+)\)$/)
    if (k) { const p = nums(k[1]); if (p.length < 3 || p.some(Number.isNaN)) return null; return { r: p[0] * 255, g: p[1] * 255, b: p[2] * 255, a: p.length > 3 ? p[3] : 1 } }
    const m = c.match(/^rgba?\(([^)]+)\)$/); if (!m) return null
    const p = nums(m[1]); if (p.length < 3 || p.some(Number.isNaN)) return null
    return { r: p[0], g: p[1], b: p[2], a: p.length > 3 ? p[3] : 1 }
  }
  const blend = (fg, a, bg) => ({ r: fg.r * a + bg.r * (1 - a), g: fg.g * a + bg.g * (1 - a), b: fg.b * a + bg.b * (1 - a) })
  const lum = c => { const f = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4 }; return 0.2126 * f(c.r) + 0.7152 * f(c.g) + 0.0722 * f(c.b) }
  const ratio = (a, b) => { const x = lum(a), y = lum(b); return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05) }
  const hex = c => '#' + [c.r, c.g, c.b].map(v => Math.round(v).toString(16).padStart(2, '0')).join('').toUpperCase()
  // Pile des fonds : couleur de fond ou arrêts d'un dégradé CSS (pire cas, chaque arrêt) ; url() = image, non mesurée.
  const COLOR_FN = /(?:rgba?|color|oklch|oklab|lab|lch|hsla?|hwb|color-mix|light-dark)\((?:[^()]|\([^()]*\))*\)/g
  const allColors = str => [...str.matchAll(COLOR_FN)].map(m => parse(m[0]) || { bad: m[0] })
  const bgsOf = el => {
    const layers = []
    for (let e = el; e; e = e.parentElement) {
      const s = getComputedStyle(e)
      if (s.backgroundImage && s.backgroundImage.includes('url(')) return { img: true }
      if (s.backgroundImage && s.backgroundImage !== 'none') {
        const all = allColors(s.backgroundImage), bad = all.find(c => c.bad); if (bad) return { unparsed: bad.bad, kind: 'dégradé' }
        const st = all.filter(c => c.a > 0); if (st.length) { layers.push(st); if (st.every(c => c.a >= 1)) break }
      }
      const c = parse(s.backgroundColor)
      if (!c && s.backgroundColor) return { unparsed: s.backgroundColor, kind: 'fond' }
      if (c && c.a > 0) { layers.push([c]); if (c.a >= 1) break }
    }
    let cands = [{ r: 255, g: 255, b: 255 }]
    for (let i = layers.length - 1; i >= 0; i--) { const next = []; for (const bg of cands) for (const c of layers[i]) next.push(blend(c, c.a, bg)); cands = next.slice(0, 64) }
    return { cands }
  }
  const desc = el => { const p = []; for (let e = el; e && p.length < 4; e = e.parentElement) { const c = [...e.classList].filter(x => !/^(v-|d-|text-|pa?|ma?|align|justify|flex|font)/.test(x) || /^v-(label|field|chip|btn)/.test(x)).slice(0, 2).join('.'); p.push(e.tagName.toLowerCase() + (c ? '.' + c : '')) } return p.reverse().join(' > ') }
  const items = [], seen = new Set()
  const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
  while (w.nextNode()) {
    const n = w.currentNode, t = n.textContent.trim(); if (!t) continue
    const el = n.parentElement; if (!el || seen.has(el)) continue; seen.add(el)
    if (el.closest('.home-hero__title,.home-hero__title-subtitle,.home-hero__title-animated-subtitle')) continue // sur photo : mesure au pixel
    if (el.closest('script,style,noscript,svg,[aria-hidden="true"],.page-header,[disabled],.v-btn--disabled,.v-field--disabled,[aria-disabled="true"]')) continue
    const r = el.getBoundingClientRect(); if (r.width < 1 || r.height < 1) continue
    let op = 1, hidden = false
    for (let e = el; e; e = e.parentElement) { const cs = getComputedStyle(e); if (cs.display === 'none' || cs.visibility === 'hidden' || +cs.opacity === 0) { hidden = true; break } op *= +cs.opacity }
    if (hidden) continue
    const s = getComputedStyle(el), fg = parse(s.color); if (!fg) { items.push({ t: t.slice(0, 40), unparsed: s.color, kind: 'texte', where: desc(el) }); continue }
    const bgs = bgsOf(el); if (bgs.unparsed) { items.push({ t: t.slice(0, 40), unparsed: bgs.unparsed, kind: bgs.kind, where: desc(el) }); continue }
    if (bgs.img) { items.push({ t: t.slice(0, 40), img: true, where: desc(el) }); continue }
    const a = fg.a * op
    const fs = parseFloat(s.fontSize), fw = +s.fontWeight || 400
    const large = fs >= 24 || (fs >= 18.66 && fw >= 700)
    let cr = Infinity, bg = null
    for (const b of bgs.cands) { const r = ratio(blend(fg, a, b), b); if (r < cr) { cr = r; bg = b } }
    items.push({ t: t.slice(0, 40), fg: hex(fg), a: +a.toFixed(2), bg: hex(bg), fs, ratio: +cr.toFixed(2), fail: cr < (large ? 3 : 4.5), where: desc(el) })
  }
  return items
}
const browser = await chromium.launch({ executablePath: process.env.CHROME, args: ['--no-sandbox'] })
const res = {}
for (const theme of (process.env.THEMES || 'light,dark').split(',')) for (const width of (process.env.WIDTHS || '390,1440').split(',').map(Number)) for (const p of PATHS) {
  const ctx = await browser.newContext({ viewport: { width, height: 900 }, locale: 'fr-FR', colorScheme: theme })
  const u = new URL(base)
  await ctx.addCookies([{ name: 'open4goods-preferred-theme', value: theme, domain: u.hostname, path: '/' }, ...(process.env.PROTO ? [{ name: 'nudger-proto', value: process.env.PROTO, domain: u.hostname, path: '/' }] : [])])
  await ctx.route(/plausible|hotjar|\/contrib\//, r => r.abort())
  const page = await ctx.newPage()
  await page.goto(base + p, { waitUntil: 'networkidle', timeout: 60000 }).catch(() => null)
  await page.waitForTimeout(5000)
  await page.evaluate(async () => { for (let y = 0; y < document.documentElement.scrollHeight; y += 600) { scrollTo(0, y); await new Promise(r => setTimeout(r, 120)) } scrollTo(0, 0) })
  await page.waitForTimeout(1000)
  const themeClass = await page.evaluate(() => [...document.querySelector('.v-application')?.classList ?? []].find(c => c.startsWith('v-theme--')))
  const items = await page.evaluate(probe)
  // Textes sur la photo du héros : texte masqué, pixel le plus clair derrière la boîte du texte (pire cas, sans ombre portée).
  for (const sel of ['.home-hero__title', '.home-hero__title-animated-subtitle', '.home-hero__title-subtitle']) {
    const el = page.locator(sel).first()
    if (!(await el.count()) || !(await el.isVisible())) continue
    const info = await el.evaluate(e => { const s = getComputedStyle(e); return { t: e.textContent.trim().slice(0, 40), color: s.color, fs: parseFloat(s.fontSize), fw: +s.fontWeight } })
    await el.evaluate(e => { e.dataset.mesure = '1'; e.style.setProperty('color', 'transparent', 'important'); e.style.setProperty('text-shadow', 'none', 'important') })
    const png = (await el.screenshot()).toString('base64')
    await el.evaluate(e => { e.style.removeProperty('color'); e.style.removeProperty('text-shadow') })
    const r = await page.evaluate(async ({ png, color, fs, fw }) => {
      const img = new Image(); img.src = 'data:image/png;base64,' + png; await img.decode()
      const c = document.createElement('canvas'); c.width = img.width; c.height = img.height
      const ctx = c.getContext('2d'); ctx.drawImage(img, 0, 0)
      const d = ctx.getImageData(0, 0, c.width, c.height).data
      const lin = v => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4 }
      const L = (r, g, b) => 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
      const k = color.match(/^color\(srgb ([^)]+)\)$/)
      const m0 = (k || color.match(/^rgba?\(([^)]+)\)$/))?.[1].split(/[ ,/]+/).filter(Boolean).map(v => v === 'none' ? 0 : Number(v))
      if (!m0 || m0.length < 3 || m0.some(Number.isNaN)) return { unparsed: color }
      const m = k ? [m0[0] * 255, m0[1] * 255, m0[2] * 255, ...m0.slice(3)] : m0; const a = m.length > 3 ? m[3] : 1
      let worst = Infinity, bgHex = ''
      for (let i = 0; i < d.length; i += 4) {
        const fr = m[0] * a + d[i] * (1 - a), fg = m[1] * a + d[i + 1] * (1 - a), fb = m[2] * a + d[i + 2] * (1 - a)
        const x = L(fr, fg, fb), y = L(d[i], d[i + 1], d[i + 2]); const cr = (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05)
        if (cr < worst) { worst = cr; bgHex = '#' + [d[i], d[i + 1], d[i + 2]].map(v => v.toString(16).padStart(2, '0')).join('').toUpperCase() }
      }
      const large = fs >= 24 || (fs >= 18.66 && fw >= 700)
      return { ratio: +worst.toFixed(2), bg: bgHex, a, large }
    }, { png, ...info })
    if (r.unparsed) { items.push({ t: info.t, unparsed: r.unparsed, kind: 'texte (héros sur photo)', where: sel }); continue }
    items.push({ t: info.t, fg: info.color, a: r.a, bg: r.bg + ' (pixel le plus défavorable de la photo)', fs: info.fs, ratio: r.ratio, fail: r.ratio < (r.large ? 3 : 4.5), where: sel, pixel: true })
  }
  const k = `${theme} ${width} ${p}`
  const unparsed = items.filter(i => i.unparsed)
  res[k] = { themeClass, unparsedCount: unparsed.length, unparsed, n: items.length, fails: items.filter(i => i.fail), images: items.filter(i => i.img).length, imageItems: items.filter(i => i.img), pixels: items.filter(i => i.pixel) }
  console.log(k, themeClass, 'textes', items.length, 'échecs', res[k].fails.length, 'sur image', res[k].images, 'non lus', unparsed.length)
  await ctx.close(); await new Promise(r => setTimeout(r, 800))
}
await browser.close()
fs.writeFileSync(out, JSON.stringify({ date: new Date().toISOString(), base, res }, null, 1))
