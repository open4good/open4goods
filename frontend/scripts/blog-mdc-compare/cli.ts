/**
 * Renders every article of content/blog/fr/ with the blog MDC flag off and on (GOU-3068, PR 2),
 * desktop 1280 px and mobile 375 px, and compares text, headings, links, images, widgets and pixels.
 * Usage: pnpm blog:mdc-compare [--off <url> --on <url>] [--only <slug>]... [--out <dir>]
 *        [--threshold <ratio>] [--concurrency <n>]
 * Without --off/--on, starts the stub front-api and two servers of .output/ on 127.0.0.1:4100-4109.
 */
import { spawn, type ChildProcess } from 'node:child_process'
import { existsSync } from 'node:fs'
import { mkdir, readdir, rm, writeFile } from 'node:fs/promises'
import { createServer } from 'node:net'
import { basename, join } from 'node:path'
import { chromium, type Browser, type Page } from '@playwright/test'
import { navigate } from '../content-review/navigation.ts'
import {
  compareSnapshots,
  orderSlugs,
  pixelDifference,
  type ArticleSnapshot,
} from './compare.ts'
import { comparePng } from './pixels.ts'
import {
  articleVerdict,
  renderReport,
  type ArticleResult,
  type ViewportResult,
} from './report.ts'

const FRONTEND = join(import.meta.dirname, '..', '..')
const VIEWPORTS = [
  { name: 'desktop', width: 1280, height: 900, isMobile: false },
  { name: 'mobile', width: 375, height: 812, isMobile: true },
]
const WIDGETS: Record<string, string> = {
  'product-grid': '.guide-product-grid, .article-product-widget',
  'tv-size-calculator': '.tv-size-calculator, [data-test="tv-size-calculator"]',
  assistant: '.nudge-assistant',
}
const TIMEOUTS = { load: 60_000, networkIdle: 5000, hydration: 1000 }
// IPX may encode a variant on the fly at its first request, up to 4 s for an AVIF (GOU-3394).
const IMAGE_TIMEOUT = 20_000

const parseArgs = (argv: string[]) => {
  const opts = {
    off: '',
    on: '',
    out: 'blog-mdc-compare-output',
    only: [] as string[],
    threshold: 0.001,
    concurrency: 4,
  }
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]!
    const next = () => argv[++i] ?? ''
    if (a === '--off') opts.off = next()
    else if (a === '--on') opts.on = next()
    else if (a === '--out') opts.out = next()
    else if (a === '--only') opts.only.push(next())
    else if (a === '--threshold') opts.threshold = Number(next())
    else if (a === '--concurrency') opts.concurrency = Number(next())
    else throw new Error(`Unknown option ${a}`)
  }
  if (!opts.off !== !opts.on) throw new Error('--off and --on go together')
  return opts
}

const freePort = (port: number) =>
  new Promise<boolean>(resolve => {
    const s = createServer()
    s.once('error', () => resolve(false))
    s.listen(port, '127.0.0.1', () => s.close(() => resolve(true)))
  })

const freePorts = async (count: number) => {
  const ports: number[] = []
  for (let p = 4100; p <= 4109 && ports.length < count; p++) {
    if (await freePort(p)) ports.push(p)
  }
  if (ports.length < count) throw new Error('No free port in 4100-4109')
  return ports
}

const waitFor = async (url: string, timeoutMs = 90_000) => {
  const end = Date.now() + timeoutMs
  while (Date.now() < end) {
    try {
      if ((await fetch(url)).ok) return
    } catch {
      // not listening yet
    }
    await new Promise(r => setTimeout(r, 500))
  }
  throw new Error(`${url} did not answer within ${timeoutMs / 1000} s`)
}

/** Stub front-api + the production build twice, flag off and flag on. */
const startServers = async (children: ChildProcess[]) => {
  const [stub, off, on] = await freePorts(3)
  const run = (args: string[], env: Record<string, string> = {}) => {
    const child = spawn('node', args, {
      cwd: FRONTEND,
      env: { ...process.env, ...env },
      stdio: 'ignore',
    })
    children.push(child)
  }
  run(['tests/ci/stub-front-api.mjs', String(stub)])
  for (const [port, flag] of [
    [off, 'false'],
    [on, 'true'],
  ] as const) {
    run(['.output/server/index.mjs'], {
      HOST: '127.0.0.1',
      PORT: String(port),
      NODE_ENV: 'production',
      NUXT_API_URL: `http://127.0.0.1:${stub}`,
      NUXT_BLOG_SHOW_DRAFTS: 'true',
      NUXT_PUBLIC_BLOG_MDC_RENDERER: flag,
    })
  }
  const urls = { off: `http://127.0.0.1:${off}`, on: `http://127.0.0.1:${on}` }
  await Promise.all([
    waitFor(`${urls.off}/robots.txt`),
    waitFor(`${urls.on}/robots.txt`),
  ])
  return urls
}

/**
 * Runs in the browser: brings each lazy image of the body into view, then waits until all of them
 * fire `load` or `error` (or `timeout` ms pass). A pass of scrolling alone reads images whose
 * variant is still being encoded by IPX as not displayed (GOU-3394).
 */
const settleImages = async (timeout: number) => {
  const images = Array.from(
    document.querySelectorAll<HTMLImageElement>('.article-body img')
  )
  const frame = () =>
    new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r)))
  const settled = images.map(img =>
    img.complete
      ? Promise.resolve()
      : new Promise<void>(resolve => {
          img.addEventListener('load', () => resolve(), { once: true })
          img.addEventListener('error', () => resolve(), { once: true })
        })
  )
  for (const img of images) {
    img.scrollIntoView({ block: 'center' })
    await frame()
  }
  window.scrollTo(0, 0)
  await Promise.race([
    Promise.all(settled),
    new Promise(r => setTimeout(r, timeout)),
  ])
}

/** Runs in the browser: facts of the article body compared between both chains. */
const collectBody = (widgets: Record<string, string>) => {
  const root = document.querySelector('.article-body')
  const clean = (s: string | null) => (s ?? '').replace(/\s+/g, ' ').trim()
  if (!root)
    return {
      text: '',
      headings: [],
      links: [],
      headingAnchors: 0,
      images: [],
      widgets: [],
    }
  // A heading may link to its own anchor (MDC prose headings): counted apart from the links.
  const selfAnchor = (a: Element) =>
    !!a.closest('h1, h2, h3, h4, h5, h6') &&
    a.getAttribute('href') === `#${a.closest('[id]')?.id}`
  const anchors = Array.from(root.querySelectorAll('a[href]'))
  return {
    text: clean((root as HTMLElement).innerText),
    headings: Array.from(root.querySelectorAll('h2, h3')).map(h => ({
      level: Number(h.tagName[1]),
      id: h.id,
      text: clean(h.textContent),
    })),
    links: anchors
      .filter(a => !selfAnchor(a))
      .map(a => a.getAttribute('href') ?? ''),
    headingAnchors: anchors.filter(selfAnchor).length,
    images: Array.from(root.querySelectorAll('img')).map(img => ({
      src: img.getAttribute('src') ?? '',
      currentSrc: img.currentSrc,
      alt: img.getAttribute('alt') ?? '',
      loaded: img.complete && img.naturalWidth > 0,
    })),
    widgets: Object.entries(widgets).flatMap(([name, selector]) =>
      Array.from(root.querySelectorAll(selector)).map(el => ({
        name,
        empty:
          !!el.querySelector('[class*="__empty"]') ||
          /aucun produit à afficher/i.test(el.textContent ?? '') ||
          (name === 'product-grid' &&
            !el.querySelector('a[href], [class*="product-card"]')),
      }))
    ),
  }
}

const snapshot = async (
  page: Page,
  url: string,
  shot: string
): Promise<ArticleSnapshot> => {
  const { status } = await navigate(page, url, TIMEOUTS)
  // Scroll through the page so lazy images load before the screenshot.
  await page.evaluate(async () => {
    for (let y = 0; y < document.body.scrollHeight; y += 600) {
      window.scrollTo(0, y)
      await new Promise(r => setTimeout(r, 50))
    }
    window.scrollTo(0, 0)
  })
  await page.evaluate(settleImages, IMAGE_TIMEOUT)
  await page.waitForTimeout(500)
  const body = await page.evaluate(collectBody, WIDGETS)
  const region = page.locator('.article-body').first()
  if (await region.count()) {
    await region.screenshot({
      path: shot,
      animations: 'disabled',
      caret: 'hide',
      // The sticky app bar would cover the body while the element is captured.
      style:
        '.v-app-bar, .v-toolbar, header, .article-progress { visibility: hidden !important; }',
    })
  }
  return { status, ...body }
}

const compareArticle = async (
  browser: Browser,
  slug: string,
  urls: { off: string; on: string },
  dir: string,
  threshold: number
): Promise<ArticleResult> => {
  const viewports: ViewportResult[] = []
  for (const vp of VIEWPORTS) {
    const file = (side: string) => join(dir, `${slug}-${vp.name}-${side}.png`)
    const snaps = await Promise.all(
      (['off', 'on'] as const).map(async side => {
        const context = await browser.newContext({
          viewport: { width: vp.width, height: vp.height },
          isMobile: vp.isMobile,
          hasTouch: vp.isMobile,
        })
        try {
          return await snapshot(
            await context.newPage(),
            `${urls[side]}/blog/${slug}`,
            file(side)
          )
        } finally {
          await context.close()
        }
      })
    )
    const differences = compareSnapshots(snaps[0]!, snaps[1]!)
    const shots = ['off', 'on'].map(file).filter(f => existsSync(f))
    if (shots.length === 2) {
      const px = await comparePng(shots[0]!, shots[1]!, file('diff'))
      const d = pixelDifference(px.ratio, px.heights, threshold)
      if (d) differences.push(d)
    }
    // Screenshots are kept only when something differs, to keep the artifact small.
    let kept: string[] = []
    if (differences.some(d => d.severity !== 'attendu')) {
      kept = ['off', 'on', 'diff']
        .map(file)
        .filter(f => existsSync(f))
        .map(f => basename(f))
    } else {
      await Promise.all(
        ['off', 'on', 'diff'].map(s => rm(file(s), { force: true }))
      )
    }
    viewports.push({
      viewport: `${vp.name} ${vp.width} px`,
      differences,
      screenshots: kept,
    })
  }
  return { slug, viewports }
}

const main = async () => {
  const opts = parseArgs(process.argv.slice(2))
  const files = await readdir(join(FRONTEND, 'content', 'blog', 'fr'))
  const all = files.filter(f => f.endsWith('.md')).map(f => f.slice(0, -3))
  const slugs = orderSlugs(
    opts.only.length ? all.filter(s => opts.only.includes(s)) : all
  )
  await mkdir(opts.out, { recursive: true })
  const children: ChildProcess[] = []
  // Interrupted (Ctrl-C, timeout): stop the servers started here.
  for (const signal of ['SIGINT', 'SIGTERM'] as const) {
    process.once(signal, () => {
      for (const child of children) child.kill()
      process.exit(130)
    })
  }
  let browser: Browser | undefined
  const results: ArticleResult[] = []
  try {
    const urls = opts.off
      ? { off: opts.off, on: opts.on }
      : await startServers(children)
    browser = await chromium.launch()
    // A few articles at a time; the report keeps the order of `slugs`.
    let next = 0
    const worker = async () => {
      while (next < slugs.length) {
        const i = next++
        const slug = slugs[i]!
        try {
          results[i] = await compareArticle(
            browser!,
            slug,
            urls,
            opts.out,
            opts.threshold
          )
        } catch (e) {
          results[i] = {
            slug,
            viewports: [],
            error: (e as Error).message.split('\n')[0],
          }
        }
        console.log(`${slug}: ${articleVerdict(results[i]!)}`)
      }
    }
    await Promise.all(Array.from({ length: opts.concurrency }, worker))
    const report = renderReport(results, {
      ...urls,
      date: new Date().toISOString(),
    })
    await writeFile(join(opts.out, 'report.md'), report)
    await writeFile(
      join(opts.out, 'report.json'),
      JSON.stringify(results, null, 2)
    )
    console.log(`Report: ${join(opts.out, 'report.md')}`)
  } finally {
    await browser?.close()
    for (const child of children) child.kill()
  }
  const failed = results.some(r =>
    ['bloquant', 'erreur'].includes(articleVerdict(r))
  )
  process.exit(failed ? 1 : 0)
}

main().catch(e => {
  console.error((e as Error).message)
  process.exit(2)
})
