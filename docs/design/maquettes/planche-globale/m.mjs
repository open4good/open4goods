// GOU-4593 : planche DA phase 4. Captures, positions du 1er produit et du 1er lien marchand, bandeau, h1, CLS au
// chargement, élément LCP sans bridage, sur la build locale du prototype (données de prod relayées).
// Sonde de GOU-4526 (m.mjs) généralisée à toutes les pages. Plausible, Hotjar, /contrib/ et le service worker
// sont coupés. Cookie `nudger-proto` : absent = existant, `p` = proposition, `b` = proposition + variante B.
// Usage (depuis frontend/) : PW=<playwright-core/index.mjs> BASE=http://127.0.0.1:4102 OUT=<dossier>
//   VARIANTS=0,p,b WIDTHS=390,1440 SCHEMES=light,dark node ../docs/design/maquettes/planche-globale/m.mjs [clé,clé]
import fs from 'node:fs'
const { chromium } = await import(process.env.PW || 'playwright-core')
const EXE = process.env.CHROME || process.env.HOME + '/.cache/ms-playwright/chromium_headless_shell-1254/chrome-headless-shell-linux64/chrome-headless-shell'
const B = process.env.BASE || 'http://127.0.0.1:4102'
const VARIANTS = (process.env.VARIANTS || '0,p,b').split(',')
const WIDTHS = (process.env.WIDTHS || '390,1440').split(',').map(Number)
const SCHEMES = (process.env.SCHEMES || 'light,dark').split(',')
const OUT = process.env.OUT || '/tmp/planche'
const LONG = process.env.LONG !== '0'
const ONLY = process.argv[2]
const PAGES0 = JSON.parse(fs.readFileSync(new URL('./pages.json', import.meta.url)))
const PAGES = ONLY ? PAGES0.filter(([n]) => ONLY.split(',').includes(n)) : PAGES0
const probe = () => {
  const PROD = /^\/([a-z0-9-]+\/)?[0-9]{8,14}-/
  const MERCH = /\/contrib\/|\/go\//
  const vis = (e) => { const r = e.getBoundingClientRect(); if (r.width < 1 || r.height < 1) return false; for (let x = e; x; x = x.parentElement) { const s = getComputedStyle(x); if (s.display === 'none' || s.visibility === 'hidden' || +s.opacity === 0) return false } return true }
  const top = (e) => Math.round(e.getBoundingClientRect().top + scrollY)
  const inMain = (e) => !e.closest('header.v-app-bar,.v-app-bar,footer,.v-footer,.v-navigation-drawer,.v-bottom-navigation')
  const hrefOf = (a) => (a.getAttribute('href') || '').replace(/^https?:\/\/[^/]+/, '').split(/[?#]/)[0]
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
  // Comparateur : la colonne produit est la carte (vignette, note, prix, offre).
  const cmp = [...document.querySelectorAll('.compare-grid__product-image, .compare-grid__product-placeholder, .proto-cmp__product')].filter(vis)
  const cardList = [...cards.values(), ...cmp].filter(vis)
  const vh = innerHeight
  const clip = (e) => { const r = e.getBoundingClientRect(); let { left, right, top, bottom } = r; for (let x = e.parentElement; x; x = x.parentElement) { const s = getComputedStyle(x); if (s.overflowX !== 'visible' || s.overflowY !== 'visible') { const q = x.getBoundingClientRect(); if (s.overflowX !== 'visible') { left = Math.max(left, q.left); right = Math.min(right, q.right) } if (s.overflowY !== 'visible' && x !== document.documentElement && x !== document.body) { top = Math.max(top, q.top); bottom = Math.min(bottom, q.bottom) } } } return { left, right, top, bottom, full: left <= r.left + 1 && right >= r.right - 1, any: right - left > 1 && bottom - top > 1 } }
  const out = { products: cardList.length }
  out.firstProduct = cardList.length ? Math.min(...cardList.map(top)) : null
  out.firstScreenFull = cardList.filter((c) => { const r = c.getBoundingClientRect(); const k = clip(c); return k.full && r.top + scrollY >= 0 && r.bottom + scrollY <= vh && r.right <= innerWidth + 1 }).length
  out.firstScreenPartial = cardList.filter((c) => { const r = c.getBoundingClientRect(); const k = clip(c); return k.any && r.top + scrollY < vh && k.left < innerWidth }).length
  const ml = [...document.querySelectorAll('a[href]')].filter((a) => MERCH.test(a.getAttribute('href')) && vis(a) && inMain(a))
  out.merchantLinks = ml.length
  const fm = ml.sort((a, b) => top(a) - top(b))[0]
  out.firstMerchant = fm ? top(fm) : null
  out.firstMerchantBottom = fm ? Math.round(fm.getBoundingClientRect().bottom + scrollY) : null
  out.firstMerchantText = fm ? fm.innerText.trim().replace(/\s+/g, ' ').slice(0, 40) : null
  const h1 = [...document.querySelectorAll('h1')].find(vis)
  out.h1 = h1 ? { top: top(h1), h: Math.round(h1.getBoundingClientRect().height), text: h1.innerText.trim().replace(/\s+/g, ' ').slice(0, 70) } : null
  const ban = [...document.querySelectorAll('section.page-banner, .proto-banner, .home-hero, .impact-score-hero, .category-hero, .page-header')].find(vis)
  out.banner = ban ? { top: top(ban), h: Math.round(ban.getBoundingClientRect().height), cls: ban.className.toString().split(' ').slice(0, 2).join('.') } : null
  out.height = document.documentElement.scrollHeight
  out.docOverflowX = document.documentElement.scrollWidth > innerWidth + 1
  out.appTheme = (document.querySelector('.v-application')?.className.match(/v-theme--[\w-]+/) || [null])[0]
  // cibles < 24 px (définition GOU-3579), dans le contenu
  const targets = [...document.querySelectorAll('a,button,[role=button],input,select')].filter((e) => { const r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0 && inMain(e) })
  const small = targets.filter((e) => { const r = e.getBoundingClientRect(); const inline = e.tagName === 'A' && getComputedStyle(e).display === 'inline' && e.closest('p,li'); return !inline && (r.width < 24 || r.height < 24) })
  out.targets = targets.length; out.smallTargets = small.length
  return out
}
const run = async (browser, variant, vp, scheme, name, path) => {
  const mobile = vp === 390
  const ctx = await browser.newContext(mobile
    ? { serviceWorkers: 'block', viewport: { width: 390, height: 844 }, deviceScaleFactor: 3, isMobile: true, hasTouch: true, userAgent: 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1', locale: 'fr-FR', colorScheme: scheme }
    : { serviceWorkers: 'block', viewport: { width: vp, height: vp >= 1920 ? 1080 : 900 }, locale: 'fr-FR', colorScheme: scheme })
  const host = new URL(B).hostname
  const cookies = [{ name: 'open4goods-preferred-theme', value: scheme, domain: host, path: '/' }]
  if (variant !== '0') cookies.push({ name: 'nudger-proto', value: variant, domain: host, path: '/' })
  await ctx.addCookies(cookies)
  await ctx.route(/plausible|hotjar|\/contrib\//, (r) => r.abort())
  const page = await ctx.newPage()
  await page.addInitScript(() => { window.__cls = 0; window.__lcp = null; new PerformanceObserver((l) => { for (const e of l.getEntries()) if (!e.hadRecentInput) window.__cls += e.value }).observe({ type: 'layout-shift', buffered: true }); new PerformanceObserver((l) => { const e = l.getEntries().at(-1); const el = e.element; window.__lcp = { t: Math.round(e.startTime), tag: el ? el.tagName.toLowerCase() + '.' + [...el.classList].slice(0, 2).join('.') : null, text: el ? (el.innerText || el.getAttribute('src') || '').trim().slice(0, 50) : null } }).observe({ type: 'largest-contentful-paint', buffered: true }) })
  let resp = await page.goto(B + path, { waitUntil: 'networkidle', timeout: 90000 }).catch(() => null)
  if (!resp) { resp = await page.goto(B + path, { waitUntil: 'load', timeout: 90000 }).catch(() => null); await page.waitForTimeout(4000) }
  await page.waitForTimeout(2500)
  const cls = await page.evaluate(() => window.__cls)
  const lcp = await page.evaluate(() => window.__lcp)
  const tag = `${name}-${variant}-${vp}-${scheme}`
  await page.screenshot({ path: `${OUT}/shots/${tag}.png` })
  await page.evaluate(async () => { for (let y = 0; y < document.documentElement.scrollHeight; y += 600) { scrollTo(0, y); await new Promise((r) => setTimeout(r, 100)) } scrollTo(0, 0) })
  await page.waitForTimeout(1200)
  const res = await page.evaluate(probe)
  if (LONG) {
    const h = Math.min(res.height, (mobile ? 844 : 900) * 3)
    await page.screenshot({ path: `${OUT}/long/${tag}.jpg`, type: 'jpeg', quality: 80, fullPage: true, clip: { x: 0, y: 0, width: vp, height: h } })
  }
  await ctx.close()
  return { name, variant, vp, scheme, path, status: resp?.status() ?? null, cls: +cls.toFixed(3), lcp, ...res }
}
fs.mkdirSync(`${OUT}/shots`, { recursive: true }); fs.mkdirSync(`${OUT}/long`, { recursive: true })
const browser = await chromium.launch({ executablePath: EXE })
const results = []
for (const variant of VARIANTS) for (const [name, path] of PAGES) for (const vp of WIDTHS) for (const scheme of SCHEMES) {
  try { const r = await run(browser, variant, vp, scheme, name, path); results.push(r); console.log(JSON.stringify({ k: `${name}-${variant}-${vp}-${scheme}`, st: r.status, p: r.firstProduct, m: r.firstMerchant, h1: r.h1?.top, ban: r.banner?.h, cls: r.cls, th: r.appTheme })) } catch (e) { console.log(name, variant, vp, scheme, 'ERR', e.message.slice(0, 200)) }
}
await browser.close()
fs.writeFileSync(`${OUT}/results-${(ONLY || 'all').replace(/,/g, '+')}-${VARIANTS.join('')}.json`, JSON.stringify(results, null, 1))
