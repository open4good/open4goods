// GOU-4526 : maquettes de l'encart « haut du classement » (DA lot 3), sur la build locale du prototype.
// Sonde de positions de GOU-4525 (`point-de-depart-script`, révision 2), avec en plus l'encart et le cookie de
// variante `nudger-proto-encart` (0 = témoin sans encart, a, b). Plausible, Hotjar, /contrib/ et le service worker
// (toast « Mode hors ligne prêt » sur les captures) sont coupés. CLS : au chargement, puis après un défilement complet
// (l'encart s'hydrate à la visibilité).
// Usage (depuis frontend/) : PW=$PWD/node_modules/.pnpm/playwright-core@1.65.0/node_modules/playwright-core/index.mjs \
//   node ../docs/design/maquettes/encart-mieux-notes/m.mjs [page,page]   (BASE, VARIANTS=0,a,b, OUT=/tmp/gou4526)
import fs from 'node:fs'
const { chromium } = await import(process.env.PW || 'playwright-core')
const EXE = process.env.CHROME || process.env.HOME + '/.cache/ms-playwright/chromium_headless_shell-1254/chrome-headless-shell-linux64/chrome-headless-shell'
const B = process.env.BASE || 'http://127.0.0.1:4101'
const VARIANTS = (process.env.VARIANTS || '0,a,b').split(',')
const OUT = process.env.OUT || '/tmp/gou4526'
const ONLY = process.argv[2]
const PAGES0 = [
  ['article-taille-tv', '/blog/quelle-taille-de-tv-choisir-pour-son-salon'],
  ['article-four', '/blog/quel-volume-de-four-choisir'],
  ['guide-oled', '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir'],
  ['guide-60hz', '/televiseurs/tv-60-hz-ou-120-hz-quelle-difference'],
]
const PAGES = ONLY ? PAGES0.filter(([n]) => ONLY.split(',').includes(n)) : PAGES0
const probe = () => {
  const PROD = /^\/([a-z0-9-]+\/)?[0-9]{8,14}-/
  const MERCH = /\/contrib\/|\/go\//
  const vis = (e) => { const r = e.getBoundingClientRect(); if (r.width < 1 || r.height < 1) return false; for (let x = e; x; x = x.parentElement) { const s = getComputedStyle(x); if (s.display === 'none' || s.visibility === 'hidden' || +s.opacity === 0) return false } return true }
  const top = (e) => Math.round(e.getBoundingClientRect().top + scrollY)
  const inMain = (e) => !e.closest('header,footer,nav,.v-app-bar,.v-navigation-drawer,.v-footer')
  const hrefOf = (a) => a.getAttribute('href').replace(/^https?:\/\/[^/]+/, '').split('?')[0]
  const plinks = [...document.querySelectorAll('a[href]')].filter((a) => PROD.test(hrefOf(a)) && inMain(a) && vis(a))
  const cards = new Map()
  for (const a of plinks) {
    const h = hrefOf(a); if (cards.has(h)) continue
    let c = a
    while (c.parentElement && c.parentElement !== document.body) {
      const hs = new Set([...c.parentElement.querySelectorAll('a[href]')].map(hrefOf).filter((x) => PROD.test(x)))
      if (hs.size > 1) break; c = c.parentElement
    }
    cards.set(h, c)
  }
  const cardList = [...cards.values()].filter(vis)
  const vh = innerHeight
  // Boîte visible : rectangle de la carte rogné par chaque ancêtre qui masque son débordement (rangée défilante de A).
  const clip = (e) => { const r = e.getBoundingClientRect(); let { left, right, top, bottom } = r; for (let x = e.parentElement; x; x = x.parentElement) { const s = getComputedStyle(x); if (s.overflowX !== 'visible' || s.overflowY !== 'visible') { const q = x.getBoundingClientRect(); if (s.overflowX !== 'visible') { left = Math.max(left, q.left); right = Math.min(right, q.right) } if (s.overflowY !== 'visible' && x !== document.documentElement && x !== document.body) { top = Math.max(top, q.top); bottom = Math.min(bottom, q.bottom) } } } return { left, right, top, bottom, full: left <= r.left + 1 && right >= r.right - 1, any: right - left > 1 && bottom - top > 1 } }
  const out = { products: cardList.length }
  out.firstProduct = cardList.length ? Math.min(...cardList.map(top)) : null
  out.firstScreenFull = cardList.filter((c) => { const r = c.getBoundingClientRect(); const k = clip(c); return k.full && r.top + scrollY >= 0 && r.bottom + scrollY <= vh && r.right <= innerWidth + 1 }).length
  out.firstScreenPartial = cardList.filter((c) => { const r = c.getBoundingClientRect(); const k = clip(c); return k.any && r.top + scrollY < vh && k.left < innerWidth }).length
  const ml = [...document.querySelectorAll('a[href]')].filter((a) => MERCH.test(a.getAttribute('href')) && vis(a))
  out.firstMerchant = ml.length ? Math.min(...ml.map(top)) : null
  // prix rognés dans les cartes (même règle que GOU-4306)
  let prices = 0; const clipped = []
  for (const c of cardList) {
    const cr = c.getBoundingClientRect()
    for (const el of c.querySelectorAll('*')) {
      const PR = /\d[\d\s  ,.]*\s?€/
      const t = (el.textContent || '').trim(); if (!PR.test(t) || t.length > 30) continue
      if ([...el.children].some((k) => PR.test(k.textContent || ''))) continue
      if (el.getBoundingClientRect().width < 1) continue
      prices++
      const r = el.getBoundingClientRect(); const s = getComputedStyle(el)
      let cut = el.scrollWidth > el.clientWidth + 1 && (s.overflowX !== 'visible' || s.textOverflow === 'ellipsis')
      if (!cut && (r.right > cr.right + 1 || r.left < cr.left - 1)) cut = true
      if (cut) clipped.push(t)
    }
  }
  out.pricesInCards = prices; out.clippedCount = clipped.length; out.clippedSamples = [...new Set(clipped)].slice(0, 6)
  const firstP = (s) => { const e = [...document.querySelectorAll(s)].filter((p) => !p.closest('.page-banner,.top-rated-inset')).find((p) => vis(p) && p.innerText.trim().length > 40); if (!e) return null; const r = e.getBoundingClientRect(); return { top: Math.round(r.top + scrollY), bottom: Math.round(r.bottom + scrollY), text: e.innerText.trim().slice(0, 40) } }
  out.firstBodyP = firstP('main p')
  const g = [...document.querySelectorAll('.guide-product-grid')].filter((x) => vis(x) && !x.closest('.top-rated-inset'))
  out.firstBodyWidgetTop = g.length ? Math.min(...g.map(top)) : null
  out.firstBodyWidgetNames = g.length ? [...g[0].querySelectorAll('.list-product-card__title')].map((t) => t.innerText.trim().slice(0, 40)) : []
  const inset = document.querySelector('.top-rated-inset .guide-product-grid')
  if (inset && vis(inset)) {
    const r = inset.getBoundingClientRect()
    const ic = [...inset.querySelectorAll('.list-product-card')]
    const im = [...inset.querySelectorAll('a[href]')].filter((a) => MERCH.test(a.getAttribute('href')) && vis(a))
    out.inset = {
      top: Math.round(r.top + scrollY), bottom: Math.round(r.bottom + scrollY), height: Math.round(r.height), width: Math.round(r.width),
      cards: ic.length,
      cardsVisibleInRow: ic.filter((c) => { const cr = c.getBoundingClientRect(); return cr.left >= r.left - 1 && cr.right <= r.right + 1 }).length,
      cardW: ic[0] ? Math.round(ic[0].getBoundingClientRect().width) : null, cardH: ic[0] ? Math.round(ic[0].getBoundingClientRect().height) : null,
      firstCardTop: ic[0] ? top(ic[0]) : null, firstMerchant: im.length ? Math.min(...im.map(top)) : null,
      title: (inset.querySelector('.top-rated-inset__title')?.innerText || '').trim(),
      lead: (inset.querySelector('.top-rated-inset__lead')?.innerText || '').trim(),
      seeAll: (inset.querySelector('.guide-product-grid__see-all a')?.getAttribute('href') || null),
      names: ic.map((c) => (c.querySelector('.list-product-card__title')?.innerText || '').trim().slice(0, 40)),
      scrollable: (() => { const l = inset.querySelector('.list-product-grid'); return l ? l.scrollWidth > l.clientWidth + 1 : null })(),
    }
  } else out.inset = null
  out.height = document.documentElement.scrollHeight
  out.appTheme = (document.querySelector('.v-application')?.className.match(/v-theme--[\w-]+/) || [null])[0]
  return out
}
const run = async (browser, variant, vp, scheme, name, path) => {
  const mobile = vp === 390
  const ctx = await browser.newContext(mobile
    ? { serviceWorkers: 'block', viewport: { width: 390, height: 844 }, deviceScaleFactor: 3, isMobile: true, hasTouch: true, userAgent: 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1', locale: 'fr-FR', colorScheme: scheme }
    : { serviceWorkers: 'block', viewport: { width: 1440, height: 900 }, locale: 'fr-FR', colorScheme: scheme })
  const host = new URL(B).hostname
  const cookies = []
  if (scheme === 'dark') cookies.push({ name: 'open4goods-preferred-theme', value: 'dark', domain: host, path: '/' })
  if (variant !== '0') cookies.push({ name: 'nudger-proto-encart', value: variant, domain: host, path: '/' })
  if (cookies.length) await ctx.addCookies(cookies)
  await ctx.route(/plausible|hotjar|\/contrib\//, (r) => r.abort())
  const page = await ctx.newPage()
  await page.addInitScript(() => { window.__cls = 0; new PerformanceObserver((l) => { for (const e of l.getEntries()) if (!e.hadRecentInput) window.__cls += e.value }).observe({ type: 'layout-shift', buffered: true }) })
  const resp = await page.goto(B + path, { waitUntil: 'networkidle', timeout: 60000 }).catch(() => null)
  await page.waitForTimeout(2500)
  const cls = await page.evaluate(() => window.__cls)
  const tag = `${name}-${variant}-${vp}-${scheme}`
  await page.screenshot({ path: `${OUT}/shots/${tag}-ecran1.png` })
  await page.evaluate(async () => { for (let y = 0; y < document.documentElement.scrollHeight; y += 600) { scrollTo(0, y); await new Promise((r) => setTimeout(r, 120)) } scrollTo(0, 0) })
  await page.waitForTimeout(1500)
  const res = await page.evaluate(probe)
  res.clsAfterScroll = +(await page.evaluate(() => window.__cls)).toFixed(3)
  if (res.inset) {
    await page.evaluate((y) => scrollTo(0, Math.max(0, y)), res.inset.top - 160)
    await page.waitForTimeout(800)
    await page.screenshot({ path: `${OUT}/shots/${tag}-encart.png` })
  }
  await ctx.close()
  return { name, variant, vp, scheme, path, status: resp?.status() ?? null, cls: +cls.toFixed(3), ...res }
}
fs.mkdirSync(`${OUT}/shots`, { recursive: true })
const browser = await chromium.launch({ executablePath: EXE })
const results = []
for (const variant of VARIANTS) for (const [name, path] of PAGES) for (const vp of [390, 1440]) for (const scheme of ['light', 'dark']) {
  try { const r = await run(browser, variant, vp, scheme, name, path); results.push(r); console.log(JSON.stringify(r)) } catch (e) { console.log(name, variant, vp, scheme, 'ERR', e.message.slice(0, 200)) }
}
await browser.close()
fs.writeFileSync(`${OUT}/results${ONLY ? '-' + ONLY : ''}.json`, JSON.stringify(results, null, 1))
