// Full-page PNG captures of the GOU-3624 mock-ups, at 390 px (mobile) and 1440 px (desktop).
// Usage: PLAYWRIGHT_CORE=/path/to/node_modules/playwright-core node docs/design/outils/captures_note.mjs
// The mock-ups are local files: no server, no network.
import { createRequire } from 'node:module'
import { mkdirSync, readdirSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const require = createRequire(import.meta.url)
const { chromium } = require(process.env.PLAYWRIGHT_CORE ?? 'playwright-core')
const root = join(dirname(fileURLToPath(import.meta.url)), '../maquettes/note-score')
const out = join(root, 'captures')
mkdirSync(out, { recursive: true })

const browser = await chromium.launch()
try {
  for (const width of [390, 1440]) {
    const page = await browser.newPage({ viewport: { width, height: 900 }, deviceScaleFactor: 1 })
    await page.route(/^https?:/, route => route.abort())
    for (const file of readdirSync(root).filter(name => name.endsWith('.html')).sort()) {
      await page.goto(pathToFileURL(join(root, file)).href)
      await page.evaluate(() => document.fonts.ready)
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
      const target = join(out, file.replace('.html', `-${width}.png`))
      await page.screenshot({ path: target, fullPage: true })
      console.log(`${target} overflow=${overflow}px`)
    }
    await page.close()
  }
} finally {
  await browser.close()
}
