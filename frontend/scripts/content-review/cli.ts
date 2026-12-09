/**
 * Manual content review of absolute URLs (beta or prod): screenshots and checks.
 * Usage: pnpm content:review <url...> [--out <dir>] [--no-screenshots]
 */
import { mkdir, writeFile } from 'node:fs/promises'
import { join } from 'node:path'
import {
  chromium,
  devices,
  type BrowserContext,
  type Page,
} from '@playwright/test'
import { betaAccess, isBetaUrl } from './beta-access.ts'
import { evaluateChecks, type PageObservation } from './checks.ts'
import { navigate, networkIdleNote } from './navigation.ts'
import { renderMarkdown, slugify, urlPassed, type UrlReport } from './report.ts'

const WIDGET_SELECTORS: Record<string, string> = {
  'guide-product-grid':
    '.guide-product-grid, [data-content-widget="guide-product-grid"]',
  'product-card-embed':
    '.product-card-embed, [data-content-widget="product-card-embed"]',
  'brand-share-chart':
    '.brand-share-chart, [data-content-widget="brand-share-chart"]',
  'tv-size-calculator':
    '.tv-size-calculator, [data-content-widget="tv-size-calculator"]',
}
const EMPTY_TEXT_RE = /aucun produit à afficher/i
/** Adds the beta access headers to the requests sent to the beta origin only. */
const routeBetaHeaders = async (
  context: BrowserContext,
  headers: Record<string, string>
) => {
  if (!Object.keys(headers).length) return
  await context.route(
    url => isBetaUrl(url.href),
    route =>
      route.continue({ headers: { ...route.request().headers(), ...headers } })
  )
}

const parseArgs = (argv: string[]) => {
  const urls: string[] = []
  let out = 'content-review-output'
  let screenshots = true
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]!
    if (a === '--out') out = argv[++i] ?? out
    else if (a === '--no-screenshots') screenshots = false
    else if (a.startsWith('--')) throw new Error(`Unknown option ${a}`)
    else urls.push(a)
  }
  if (!urls.length)
    throw new Error(
      'Usage: pnpm content:review <url...> [--out <dir>] [--no-screenshots]'
    )
  for (const u of urls) {
    if (!/^https?:\/\//.test(u)) throw new Error(`Absolute URL required: ${u}`)
  }
  return { urls, out, screenshots }
}

/** Runs in the browser: returns the DOM facts needed by the checks. */
const collectDom = (args: {
  widgets: Record<string, string>
  emptyRe: string
  viewportWidth: number
}) => {
  const emptyRe = new RegExp(args.emptyRe, 'i')
  const root = document.documentElement
  // Reference: the profile width. With isMobile, innerWidth grows with the content.
  const ref = args.viewportWidth
  let widest: string | null = null
  if (root.scrollWidth > ref) {
    let max = 0
    for (const el of Array.from(document.body.querySelectorAll('*'))) {
      const right = el.getBoundingClientRect().right
      // Beyond scrollWidth, the element sits in a clipped container (carousel).
      if (right > max && right > ref && right <= root.scrollWidth + 1) {
        max = right
        const cls =
          typeof el.className === 'string' && el.className
            ? `.${el.className.trim().split(/\s+/).join('.')}`
            : ''
        widest = `${el.tagName.toLowerCase()}${el.id ? `#${el.id}` : ''}${cls} (right=${Math.round(right)})`
      }
    }
  }
  const widgets: { name: string; empty: boolean; text: string }[] = []
  for (const [name, selector] of Object.entries(args.widgets)) {
    for (const el of Array.from(document.querySelectorAll(selector))) {
      const text = (el.textContent ?? '').trim().replace(/\s+/g, ' ')
      const emptyMarker =
        !!el.querySelector('[class*="__empty"]') || emptyRe.test(text)
      const noProduct =
        name === 'guide-product-grid' &&
        !el.querySelector(
          'a[href], [class*="product-card"], [class*="skeleton"]'
        )
      widgets.push({
        name,
        empty: emptyMarker || noProduct,
        text: text.slice(0, 120),
      })
    }
  }
  const errorEl = document.querySelector('.error-page, [class*="error-page"]')
  return {
    title: document.title,
    h1: (document.querySelector('h1')?.textContent ?? '').trim(),
    scrollWidth: root.scrollWidth,
    innerWidth: window.innerWidth,
    widestElement: widest,
    widgets,
    errorPageDetected: !!errorEl,
  }
}

const reviewUrl = async (
  browser: Awaited<ReturnType<typeof chromium.launch>>,
  url: string,
  outDir: string,
  screenshots: boolean
): Promise<UrlReport> => {
  const slug = slugify(url)
  const shots: string[] = []
  const pageErrors: string[] = []
  const consoleErrors: string[] = []
  const notes: string[] = []

  const open = async (page: Page, context: string) => {
    page.on('pageerror', e => pageErrors.push(e.message))
    page.on('console', m => {
      if (
        m.type() === 'error' ||
        (m.type() === 'warning' && /hydrat/i.test(m.text()))
      ) {
        consoleErrors.push(m.text())
      }
    })
    const { status, networkIdle } = await navigate(page, url)
    if (!networkIdle) notes.push(networkIdleNote(context))
    return status
  }

  const { headers: betaHeaders, httpCredentials } = betaAccess()

  // Desktop
  const desktop = await browser.newContext({
    viewport: { width: 1440, height: 900 },
    httpCredentials,
  })
  try {
    await routeBetaHeaders(desktop, betaHeaders)
    const page = await desktop.newPage()
    await open(page, 'desktop')
    if (screenshots) {
      const file = `${slug}-desktop.png`
      await page.screenshot({ path: join(outDir, file), fullPage: true })
      shots.push(file)
    }
  } finally {
    await desktop.close()
  }

  // Mobile: the observation used by the checks comes from this context.
  const { defaultBrowserType: _ignored, ...iphone } = devices['iPhone 13']!
  const mobile = await browser.newContext({ ...iphone, httpCredentials })
  try {
    await routeBetaHeaders(mobile, betaHeaders)
    const page = await mobile.newPage()
    const status = await open(page, 'mobile')
    const viewportWidth = page.viewportSize()?.width ?? iphone.viewport.width
    const dom = await page.evaluate(collectDom, {
      widgets: WIDGET_SELECTORS,
      emptyRe: EMPTY_TEXT_RE.source,
      viewportWidth,
    })
    if (screenshots) {
      const file = `${slug}-mobile.png`
      await page.screenshot({ path: join(outDir, file), fullPage: true })
      shots.push(file)
      const targets: [string, string][] = [
        ['table', 'table'],
        ...Object.entries(WIDGET_SELECTORS).map(([n, s]): [string, string] => [
          `widget-${n}`,
          s,
        ]),
      ]
      for (const [label, selector] of targets) {
        const loc = page.locator(selector)
        const count = await loc.count()
        for (let i = 0; i < count; i++) {
          const file = `${slug}-mobile-${label}-${i + 1}.png`
          try {
            await loc
              .nth(i)
              .screenshot({ path: join(outDir, file), timeout: 10_000 })
            shots.push(file)
          } catch (e) {
            console.warn(
              `  screenshot ${file} skipped: ${(e as Error).message.split('\n')[0]}`
            )
          }
        }
      }
    }
    const obs: PageObservation = {
      status,
      pageErrors,
      consoleErrors,
      viewportWidth,
      ...dom,
    }
    return {
      url,
      slug,
      title: dom.title,
      h1: dom.h1,
      screenshots: shots,
      checks: evaluateChecks(obs),
      notes,
    }
  } finally {
    await mobile.close()
  }
}

const main = async () => {
  const { urls, out, screenshots } = parseArgs(process.argv.slice(2))
  await mkdir(out, { recursive: true })
  const browser = await chromium.launch()
  const reports: UrlReport[] = []
  try {
    for (const url of urls) {
      console.log(`Reviewing ${url}`)
      try {
        reports.push(await reviewUrl(browser, url, out, screenshots))
      } catch (e) {
        reports.push({
          url,
          slug: slugify(url),
          title: '',
          h1: '',
          screenshots: [],
          checks: [],
          error: (e as Error).message,
        })
      }
      const r = reports.at(-1)!
      console.log(
        `  ${urlPassed(r) ? 'PASS' : 'FAIL'}${r.checks
          .filter(c => !c.pass)
          .map(c => ` ${c.name}`)
          .join('')}${r.error ? ` ${r.error}` : ''}`
      )
    }
  } finally {
    await browser.close()
  }
  await writeFile(join(out, 'report.json'), JSON.stringify(reports, null, 2))
  await writeFile(join(out, 'report.md'), renderMarkdown(reports))
  console.log(`Report: ${join(out, 'report.md')}`)
  process.exit(reports.every(urlPassed) ? 0 : 1)
}

main().catch(e => {
  console.error((e as Error).message)
  process.exit(2)
})
