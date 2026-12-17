import { chromium } from '/home/paperclip/mcp/playwright/node_modules/playwright-core/index.mjs'
const EXE = process.env.HOME + '/.cache/ms-playwright/chromium_headless_shell-1254/chrome-headless-shell-linux64/chrome-headless-shell'
const B = 'http://127.0.0.1:4101'
const PAGES = [['souscat-55', '/televiseurs/televiseur-55-pouces'], ['recherche', '/rechercher?q=lave-linge'], ['guide-oled', '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir'], ['article', '/blog/quelle-taille-de-tv-choisir-pour-son-salon']]
const browser = await chromium.launch({ executablePath: EXE })
for (const v of ['0', 'a', 'b']) for (const [name, path] of PAGES) for (const vp of [390, 1440]) {
  const mobile = vp === 390
  const ctx = await browser.newContext(mobile ? { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, userAgent: 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1', locale: 'fr-FR' } : { viewport: { width: 1440, height: 900 }, locale: 'fr-FR' })
  if (v !== '0') await ctx.addCookies([{ name: 'nudger-proto-carte', value: v, domain: '127.0.0.1', path: '/' }])
  await ctx.route(/plausible|hotjar|\/contrib\//, (r) => r.abort())
  const page = await ctx.newPage()
  await page.goto(B + path, { waitUntil: 'networkidle', timeout: 60000 }).catch(() => null)
  await page.evaluate(async () => { for (let y = 0; y < document.documentElement.scrollHeight; y += 600) { scrollTo(0, y); await new Promise((r) => setTimeout(r, 100)) } scrollTo(0, 0) })
  await page.waitForTimeout(800)
  const r = await page.evaluate((vh) => {
    const cards = [...document.querySelectorAll('.list-card,.product-card,.category-product-list__item')].filter((c) => c.getBoundingClientRect().height > 1)
    if (!cards.length) return null
    const rs = cards.map((c) => c.getBoundingClientRect()).map((x) => ({ t: x.top + scrollY, b: x.bottom + scrollY, h: x.height, w: x.width }))
    const t0 = Math.min(...rs.map((x) => x.t))
    return { cardH: Math.round(rs[0].h), cardW: Math.round(rs[0].w), full: rs.filter((x) => x.b <= t0 + vh).length }
  }, mobile ? 844 : 900)
  console.log(v, name, vp, JSON.stringify(r))
  await ctx.close()
}
await browser.close()
