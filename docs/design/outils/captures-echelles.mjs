// GOU-3625 : captures pleine page de la planche des echelles, a 390 et 1440 px.
// Usage : PLAYWRIGHT_CORE=<chemin de playwright-core> CHROME=<chromium> node captures-echelles.mjs docs/design/maquettes/echelles
import fs from 'node:fs'
import path from 'node:path'
import { pathToFileURL } from 'node:url'

const dir = process.argv[2]
fs.mkdirSync(path.join(dir, 'captures'), { recursive: true })
const { chromium } = await import(process.env.PLAYWRIGHT_CORE || 'playwright-core')
const browser = await chromium.launch({ executablePath: process.env.CHROME, args: ['--no-sandbox', '--allow-file-access-from-files'] })
for (const [w, opts] of [[390, { viewport: { width: 390, height: 844 }, isMobile: true }], [1440, { viewport: { width: 1440, height: 900 } }]]) {
  const ctx = await browser.newContext({ ...opts, locale: 'fr-FR' })
  const page = await ctx.newPage()
  await page.goto(pathToFileURL(path.resolve(dir, 'echelles.html')).href)
  await page.evaluate(() => document.fonts.ready)
  await page.screenshot({ path: path.join(dir, 'captures', `echelles-${w}.png`), fullPage: true })
  const debord = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)
  console.error(w, debord > 0 ? `debordement horizontal de ${debord} px` : 'pas de debordement')
  await ctx.close()
}
await browser.close()
