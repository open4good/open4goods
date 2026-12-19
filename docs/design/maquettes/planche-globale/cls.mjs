const { chromium } = await import(process.env.PW)
const browser = await chromium.launch({ executablePath: process.env.CHROME })
const [base, path, variant, vp] = process.argv.slice(2)
const mobile = vp === '390'
const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1'
const ctx = await browser.newContext(mobile ? { viewport: { width: 390, height: 844 }, deviceScaleFactor: 3, isMobile: true, hasTouch: true, serviceWorkers: 'block', ...(process.env.UA === 'iphone' ? { userAgent: IPHONE } : {}) } : { viewport: { width: 1440, height: 900 }, serviceWorkers: 'block' })
const host = new URL(base).hostname
const cookies = [{ name: 'open4goods-preferred-theme', value: 'light', domain: host, path: '/' }]
if (variant !== '0') cookies.push({ name: 'nudger-proto', value: variant, domain: host, path: '/' })
await ctx.addCookies(cookies)
const page = await ctx.newPage()
await page.route(/plausible|hotjar/, r => r.abort())
await page.addInitScript(() => { window.__s = []; new PerformanceObserver(l => { for (const e of l.getEntries()) window.__s.push({ v: +e.value.toFixed(4), t: Math.round(e.startTime), src: (e.sources || []).map(s => (s.node && s.node.className && String(s.node.className).slice(0, 40)) || (s.node && s.node.nodeName)) }) }).observe({ type: 'layout-shift', buffered: true }) })
await page.goto(base + path, { waitUntil: 'load', timeout: 90000 })
await page.waitForTimeout(6000)
const s = await page.evaluate(() => window.__s)
console.log(path, variant, vp, process.env.UA || 'chrome', 'CLS', s.reduce((a, e) => a + e.v, 0).toFixed(3), JSON.stringify(s.slice(0, 6)))
await browser.close()
