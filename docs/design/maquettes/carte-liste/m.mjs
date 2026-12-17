// GOU-4306 : point de départ DA lot 2 (pages de liste), protocole GOU-3579 adapté
import { chromium } from '/home/paperclip/mcp/playwright/node_modules/playwright-core/index.mjs'
import fs from 'node:fs'
const EXE = process.env.HOME + '/.cache/ms-playwright/chromium_headless_shell-1254/chrome-headless-shell-linux64/chrome-headless-shell'
const B = process.env.BASE || 'http://127.0.0.1:4101'
const VARIANTS = (process.env.VARIANTS || '0,a,b').split(',')
const OUT = process.env.OUT || '/tmp/gou4308'
const ONLY = process.argv[2]
const PAGES0 = [
  ['categorie-tv', '/televiseurs'],
  ['souscat-55', '/televiseurs/televiseur-55-pouces'],
  ['recherche', '/rechercher?q=lave-linge'],
  ['guide-oled', '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir'],
  ['article', '/blog/quelle-taille-de-tv-choisir-pour-son-salon'],
]
const PAGES = ONLY ? PAGES0.filter(([n]) => ONLY.split(',').includes(n)) : PAGES0
const probe = () => {
  const PROD = /^\/([a-z0-9-]+\/)?[0-9]{8,14}-/
  const MERCH = /\/contrib\/|\/go\//
  const vis = (e) => { const r = e.getBoundingClientRect(); if (r.width < 1 || r.height < 1) return false; for (let x = e; x; x = x.parentElement) { const s = getComputedStyle(x); if (s.display === 'none' || s.visibility === 'hidden' || +s.opacity === 0) return false } return true }
  const top = (e) => Math.round(e.getBoundingClientRect().top + scrollY)
  const inMain = (e) => !e.closest('header,footer,nav,.v-app-bar,.v-navigation-drawer,.v-footer')
  const plinks = [...document.querySelectorAll('a[href]')].filter((a) => { const h = (a.getAttribute('href') || '').replace(/^https?:\/\/[^/]+/, ''); return PROD.test(h) && inMain(a) && vis(a) })
  const hrefOf = (a) => a.getAttribute('href').replace(/^https?:\/\/[^/]+/, '').split('?')[0]
  // carte = plus grand ancêtre qui ne contient qu'un seul produit
  const cards = new Map()
  for (const a of plinks) {
    const h = hrefOf(a); if (cards.has(h)) continue
    let c = a
    while (c.parentElement && c.parentElement !== document.body) {
      const hs = new Set([...c.parentElement.querySelectorAll('a[href]')].map((x) => x.getAttribute('href').replace(/^https?:\/\/[^/]+/, '').split('?')[0]).filter((x) => PROD.test(x)))
      if (hs.size > 1) break; c = c.parentElement
    }
    cards.set(h, c)
  }
  const cardList = [...cards.values()].filter(vis)
  const vh = innerHeight
  const out = { products: cardList.length }
  out.firstProduct = cardList.length ? Math.min(...cardList.map(top)) : null
  out.firstScreenFull = cardList.filter((c) => { const r = c.getBoundingClientRect(); return r.top + scrollY >= 0 && r.bottom + scrollY <= vh }).length
  out.firstScreenPartial = cardList.filter((c) => { const r = c.getBoundingClientRect(); return r.top + scrollY < vh }).length
  const ml = [...document.querySelectorAll('a[href]')].filter((a) => MERCH.test(a.getAttribute('href')) && vis(a))
  out.merchantLinks = ml.length
  out.firstMerchant = ml.length ? Math.min(...ml.map(top)) : null
  out.firstMerchantInCard = (() => { const t = ml.filter((a) => cardList.some((c) => c.contains(a))).map(top); return t.length ? Math.min(...t) : null })()
  // prix dans les cartes : rognés (débordement d'un ancêtre) ou tronqués (ellipsis / scrollWidth)
  let prices = 0; const clipped = []
  for (const c of cardList) {
    const cr = c.getBoundingClientRect()
    for (const el of c.querySelectorAll('*')) {
      const PR = /\d[\d\s  ,.]*\s?€/
      const t = (el.textContent || '').trim(); if (!PR.test(t) || t.length > 30) continue
      if ([...el.children].some((k) => PR.test(k.textContent || ''))) continue
      if (!vis(el) && el.getBoundingClientRect().width >= 1) { clipped.push(t + ' [masqué]'); continue }
      if (el.getBoundingClientRect().width < 1) { clipped.push(t + ' [largeur 0]'); continue }
      prices++
      const r = el.getBoundingClientRect(); const s = getComputedStyle(el)
      let cut = el.scrollWidth > el.clientWidth + 1 && (s.overflowX !== 'visible' || s.textOverflow === 'ellipsis')
      if (!cut && (r.right > cr.right + 1 || r.left < cr.left - 1)) cut = true
      for (let a = el.parentElement; a && !cut && a !== c.parentElement; a = a.parentElement) {
        const cs = getComputedStyle(a); if (cs.overflowX !== 'visible') { const ar = a.getBoundingClientRect(); if (r.right > ar.right + 1 || r.left < ar.left - 1 || r.bottom > ar.bottom + 1) cut = true }
      }
      if (cut) clipped.push(t)
    }
  }
  out.pricesInCards = prices; out.clippedCount = clipped.length; out.clippedSamples = [...new Set(clipped)].slice(0, 8)
  // pastille de note vs nom (premières cartes)
  const rel = (c) => {
    const note = c.querySelector('.impact-score-note'); const name = c.querySelector('.list-card__title,.product-card__title,.category-product-list__title') || c.querySelector('h2,h3,h4')
    if (!note || !name || !vis(note)) return { note: !!note && vis(note), name: name ? name.innerText.trim().slice(0, 30) : null }
    const n = note.getBoundingClientRect(), m = name.getBoundingClientRect()
    let pos = n.bottom <= m.top + 2 ? 'au-dessus' : n.top >= m.bottom - 2 ? 'en dessous' : n.left >= m.right - 2 ? 'à droite' : n.right <= m.left + 2 ? 'à gauche' : 'superposée'
    return { pos, dy: Math.round(n.top - m.top), dx: Math.round(n.left - m.left), noteH: Math.round(n.height), noteW: Math.round(n.width), noteCls: note.className.replace('impact-score-note ', '').split(' ')[0], name: name.innerText.trim().slice(0, 30) }
  }
  out.noteVsName = cardList.slice(0, 3).map(rel)
  out.cardKinds = [...new Set(cardList.map((c) => (c.className || '').toString().split(' ').filter((x) => /product|card|list|item/.test(x)).slice(0, 2).join('.')))].slice(0, 4)
  out.height = document.documentElement.scrollHeight
  out.version = (document.body.innerText.match(/v1\.0\.\d+/) || [null])[0]
  out.dark = !!document.querySelector('[class*="v-theme--"][class*="dark"]') || /dark/.test(document.querySelector('.v-application')?.className || '')
  out.appTheme = (document.querySelector('.v-application')?.className.match(/v-theme--[\w-]+/) || [null])[0]
  return out
}
const run = async (browser, vp, scheme, name, path, variant) => {
  const mobile = vp === 390
  const ctx = await browser.newContext(mobile
    ? { viewport: { width: 390, height: 844 }, deviceScaleFactor: 3, isMobile: true, hasTouch: true, userAgent: 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1', locale: 'fr-FR', colorScheme: scheme }
    : { viewport: { width: 1440, height: 900 }, locale: 'fr-FR', colorScheme: scheme })
  const host = new URL(B).hostname
  const cookies = []
  if (scheme === 'dark') cookies.push({ name: 'open4goods-preferred-theme', value: 'dark', domain: host, path: '/' })
  if (variant !== '0') cookies.push({ name: 'nudger-proto-carte', value: variant, domain: host, path: '/' })
  if (cookies.length) await ctx.addCookies(cookies)
  await ctx.route(/plausible|hotjar|\/contrib\//, (r) => r.abort())
  const page = await ctx.newPage()
  await page.addInitScript(() => { window.__cls = 0; new PerformanceObserver((l) => { for (const e of l.getEntries()) if (!e.hadRecentInput) window.__cls += e.value }).observe({ type: 'layout-shift', buffered: true }) })
  let resp = await page.goto(B + path, { waitUntil: 'networkidle', timeout: 45000 }).catch(() => null)
  if (!resp) { resp = await page.goto(B + path, { waitUntil: 'load', timeout: 60000 }).catch(() => null); await page.waitForTimeout(4000) }
  await page.waitForTimeout(2500)
  await page.addStyleTag({ content: '.v-snackbar{display:none!important}' }).catch(() => {})
  const cls = await page.evaluate(() => window.__cls)
  if (/guide|article/.test(name)) {
    await page.evaluate(async () => { for (let y = 0; y < document.documentElement.scrollHeight; y += 600) { scrollTo(0, y); await new Promise((r) => setTimeout(r, 100)) } })
    await page.evaluate(() => { const c = document.querySelector('.list-card,.product-card,.category-product-list__item'); if (c) scrollTo(0, c.getBoundingClientRect().top + scrollY - 120) })
    await page.waitForTimeout(1200)
  }
  await page.screenshot({ path: `${OUT}/shots/${variant}-${name}-${vp}-${scheme}.png` })
  await page.evaluate(() => scrollTo(0, 0))
  let res = {}
  if (scheme === 'light') {
    await page.evaluate(async () => { for (let y = 0; y < document.documentElement.scrollHeight; y += 600) { scrollTo(0, y); await new Promise((r) => setTimeout(r, 120)) } scrollTo(0, 0) })
    await page.waitForTimeout(1500)
    res = await page.evaluate(probe)
  } else res = { appTheme: await page.evaluate(() => (document.querySelector('.v-application')?.className.match(/v-theme--[\w-]+/) || [null])[0]) }
  await ctx.close()
  return { variant, name, vp, scheme, path, status: resp?.status() ?? null, cls: +cls.toFixed(3), ...res }
}
fs.mkdirSync(`${OUT}/shots`, { recursive: true })
const browser = await chromium.launch({ executablePath: EXE })
const results = []
for (const variant of VARIANTS) for (const [name, path] of PAGES) for (const vp of [390, 1440]) for (const scheme of ['light', 'dark']) {
  try { const r = await run(browser, vp, scheme, name, path, variant); results.push(r); console.log(JSON.stringify(r)) } catch (e) { console.log(name, vp, scheme, 'ERR', e.message.slice(0, 200)) }
}
await browser.close()
fs.writeFileSync(`${OUT}/results.json`, JSON.stringify(results, null, 1))
