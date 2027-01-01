import { createServer } from 'node:http'
import type { AddressInfo } from 'node:net'
import { expect, test, type Page } from '@playwright/test'

/**
 * The product page hydrates its « Moments clés », « Points de vigilance » and « Caractéristiques »
 * sections when they come near the viewport (GOU-5637): their code is not preloaded, the page hydrates
 * without waiting for it, and their server HTML stays whole. The product is served by the stub from
 * tests/ci/fixtures/product-tv.json.
 */
const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'

/** A text of each section's server HTML, and a class only its own chunk holds. */
const SECTIONS = [
  {
    id: 'cycle-de-vie',
    text: 'Moments clés',
    marker: 'product-life-timeline__event-list',
  },
  {
    id: 'vigilance',
    text: 'Points de vigilance',
    marker: 'product-vigilance__conflicts-list',
  },
  {
    id: 'caracteristiques',
    text: "Fiche d'identité",
    marker: 'product-attributes__identity-row',
  },
] as const

/** Where the section bar brings the top of a section: site header, bar and room (`scrollToSection`). */
const SECTION_TOP = 132

const isHydrated = (page: Page) =>
  page.evaluate(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

const waitForHydration = (page: Page) =>
  expect.poll(() => isHydrated(page), { timeout: 15_000 }).toBe(true)

/** A layout shift without user input: each source is "element: x y width height before -> after" (GOU-5927). */
type LayoutShift = {
  value: number
  time: number
  scrollY: number
  sources: string[]
}

/** The CLS stays under 0.1; the failure names the elements that moved. */
const expectStableLayout = (shifts: LayoutShift[]) =>
  expect(
    shifts.reduce((total, { value }) => total + value, 0),
    JSON.stringify(shifts, null, 2)
  ).toBeLessThan(0.1)

/** Hydration warnings, layout shifts and the calls the browser makes, from the first request on. */
const watchPage = async (page: Page) => {
  const hydrationMessages: string[] = []
  const categoryCalls: string[] = []
  const scripts: string[] = []
  page.on('console', message => {
    if (/hydrat|mismatch/i.test(message.text())) {
      hydrationMessages.push(message.text())
    }
  })
  page.on('request', request => {
    const { pathname } = new URL(request.url())
    if (pathname.startsWith('/api/categories')) categoryCalls.push(pathname)
    if (pathname.startsWith('/_nuxt/') && pathname.endsWith('.js')) {
      scripts.push(request.url())
    }
  })
  await page.addInitScript(() => {
    const state = window as unknown as { __shifts: LayoutShift[] }
    state.__shifts = []
    const nameOf = (node: Node | null) => {
      const element = node instanceof Element ? node : node?.parentElement
      if (!element) return 'removed node'
      const id = element.closest('[id]')?.id
      return `${element.tagName.toLowerCase()}.${[...element.classList].join('.')} in #${id}`
    }
    const placeOf = ({ x, y, width, height }: DOMRectReadOnly) =>
      [x, y, width, height].map(Math.round).join(' ')
    new PerformanceObserver(list => {
      for (const entry of list.getEntries() as Array<
        PerformanceEntry & {
          value: number
          hadRecentInput: boolean
          sources: {
            node: Node | null
            previousRect: DOMRectReadOnly
            currentRect: DOMRectReadOnly
          }[]
        }
      >) {
        if (entry.hadRecentInput) continue
        state.__shifts.push({
          value: entry.value,
          time: Math.round(entry.startTime),
          scrollY: Math.round(window.scrollY),
          sources: entry.sources.map(
            ({ node, previousRect, currentRect }) =>
              `${nameOf(node)}: ${placeOf(previousRect)} -> ${placeOf(currentRect)}`
          ),
        })
      }
    }).observe({ type: 'layout-shift', buffered: true })
  })
  return {
    hydrationMessages,
    categoryCalls,
    scripts,
    shifts: () =>
      page.evaluate(
        () => (window as unknown as { __shifts: LayoutShift[] }).__shifts
      ),
  }
}

/** Top of the section in the viewport, once two reads 300 ms apart agree. */
const settledTop = async (page: Page, id: string) => {
  const readTop = () =>
    page
      .locator(`#${id}`)
      .evaluate(element => Math.round(element.getBoundingClientRect().top))
  let previous = await readTop()
  for (let attempt = 0; attempt < 20; attempt += 1) {
    await page.waitForTimeout(300)
    const current = await readTop()
    if (current === previous) return current
    previous = current
  }
  throw new Error(`#${id} kept moving`)
}

/** Scripts whose source holds the marker, among the given URLs. */
const scriptsHolding = async (page: Page, urls: string[], marker: string) => {
  const holding: string[] = []
  for (const url of new Set(urls)) {
    const response = await page.request.get(url)
    if ((await response.text()).includes(marker)) holding.push(url)
  }
  return holding
}

test('the three sections are whole in the server HTML, without JavaScript (GOU-5637)', async ({
  browser,
  baseURL,
}) => {
  const context = await browser.newContext({
    baseURL,
    javaScriptEnabled: false,
  })
  const page = await context.newPage()
  const response = await page.goto(PRODUCT_PATH)
  expect(response?.status()).toBe(200)

  for (const section of SECTIONS) {
    const element = page.locator(`#${section.id}`)
    await expect(element).toContainText(section.text)
    expect(await element.locator('*').count()).toBeGreaterThan(20)
  }
  await expect(page.locator('#cycle-de-vie')).toContainText(
    'Début de commercialisation'
  )
  await expect(page.locator('#vigilance')).toContainText(
    'Informations contradictoires'
  )
  await expect(page.locator('#caracteristiques')).toContainText('40PFS6009/12')
  await context.close()
})

test('the page hydrates without the code of the three sections, then loads it on scroll (GOU-5637)', async ({
  page,
}) => {
  const watched = await watchPage(page)
  // The chunks of the three sections are held until the page has hydrated: it must not wait for them.
  let release!: () => void
  const released = new Promise<void>(done => (release = done))
  const held: string[] = []
  await page.route('**/_nuxt/*.js', async route => {
    const response = await route.fetch()
    const body = await response.text()
    if (SECTIONS.some(({ marker }) => body.includes(marker))) {
      held.push(route.request().url())
      await released
    }
    await route.fulfill({ response, body })
  })

  const response = await page.goto(PRODUCT_PATH, {
    waitUntil: 'domcontentloaded',
  })
  const html = await response!.text()
  await waitForHydration(page)

  // Not preloaded by the HTML either.
  const preloaded = [
    ...html.matchAll(/<link rel="modulepreload"[^>]*href="([^"]+)"/g),
  ].map(([, href]) => new URL(href!, page.url()).href)
  expect(preloaded.length).toBeGreaterThan(10)
  expect(preloaded.filter(url => held.includes(url))).toEqual([])
  for (const section of SECTIONS) {
    expect(await scriptsHolding(page, preloaded, section.marker)).toEqual([])
  }
  // The vertical config the page reads is in its payload: no call to hydrate (GOU-5437).
  expect(watched.categoryCalls).toEqual([])

  release()
  for (const section of SECTIONS) {
    await page.locator(`#${section.id}`).scrollIntoViewIfNeeded()
    await expect
      .poll(
        async () =>
          (await scriptsHolding(page, watched.scripts, section.marker)).length
      )
      .toBe(1)
    await expect(page.locator(`#${section.id}`)).toContainText(section.text)
  }

  await page.waitForLoadState('networkidle')
  expect(watched.categoryCalls).toEqual([])
  expect(watched.hydrationMessages).toEqual([])
  expectStableLayout(await watched.shifts())
})

test('a direct link to a section and the section bar land on it, and its buttons answer the first click (GOU-5637)', async ({
  page,
}) => {
  const watched = await watchPage(page)
  await page.goto(`${PRODUCT_PATH}#vigilance`)
  await waitForHydration(page)

  // Direct link: the section is in the viewport once hydrated, and its button answers at once.
  const vigilance = page.locator('#vigilance')
  await expect(vigilance).toBeInViewport()
  // The product has one offer: singular (GOU-5777).
  await vigilance
    .getByRole('button', { name: "Voir l'offre", exact: true })
    .click()
  await expect(page.locator('#offers-list')).toBeInViewport()

  // Section bar (it has no tab for « Moments clés »): reached on the first click.
  for (const id of ['caracteristiques', 'vigilance']) {
    await page.locator(`.product-section-bar a[href="#${id}"]`).click()
    await expect(page.locator(`#${id}`)).toBeInViewport()
    // The bar scrolls smoothly: read the place of the section once the scroll has stopped.
    const top = await settledTop(page, id)
    expect(Math.abs(top - SECTION_TOP)).toBeLessThanOrEqual(2)
    // Once its code is there, the section keeps its place.
    await page.waitForLoadState('networkidle')
    expect(Math.abs((await settledTop(page, id)) - top)).toBeLessThan(2)
  }

  expect(watched.hydrationMessages).toEqual([])
  expectStableLayout(await watched.shifts())
})

/** Blocks of the hero whose start the slow server holds back, in the order of the HTML. */
const HERO_CUTS = ['decision', 'specs', 'verdict', 'buy', 'actions'].map(
  block => new RegExp(`<[a-z]+[^<>]*class="[^"]*product-hero__${block}[ "]`)
)

/** Serves the HTML of `path` with a pause before each cut, as a slow network would; relays the rest to the app. */
const serveSlowly = async (baseURL: string, path: string) => {
  const html = await (await fetch(`${baseURL}${path}`)).text()
  const places = HERO_CUTS.map(cut => html.search(cut))
  expect(places).not.toContain(-1)
  expect(places).toEqual([...places].sort((a, b) => a - b))
  const server = createServer(async (request, response) => {
    if (request.url !== path) {
      const relayed = await fetch(`${baseURL}${request.url}`)
      response.writeHead(relayed.status, {
        'content-type': relayed.headers.get('content-type') ?? '',
      })
      response.end(Buffer.from(await relayed.arrayBuffer()))
      return
    }
    response.writeHead(200, { 'content-type': 'text/html; charset=utf-8' })
    let start = 0
    for (const place of places) {
      response.write(html.slice(start, place))
      start = place
      await new Promise(done => setTimeout(done, 300))
    }
    response.end(html.slice(start))
  })
  await new Promise<void>(done => server.listen(0, '127.0.0.1', done))
  const { port } = server.address() as AddressInfo
  return {
    url: `http://127.0.0.1:${port}${path}`,
    close: () => {
      server.closeAllConnections()
      server.close()
    },
  }
}

// Under 960 px the order of the hero is not the order of its HTML: a paint between two blocks showed the gallery, then
// pushed it down under the title (GOU-5927).
for (const width of [360, 1280]) {
  test(`the hero does not move while its HTML arrives at ${width} px (GOU-5927)`, async ({
    page,
    baseURL,
  }) => {
    await page.setViewportSize({ width, height: 800 })
    const watched = await watchPage(page)
    const slow = await serveSlowly(
      baseURL!,
      '/lave-vaisselles/7333394156125-lave-vaisselle-electrolux-e62lc100s911572168'
    )
    try {
      await page.goto(slow.url)
      await waitForHydration(page)
      await expect(page.locator('.product-hero__gallery')).toBeVisible()
      await expect(page.locator('.product-hero__actions')).toBeVisible()
      expectStableLayout(await watched.shifts())
    } finally {
      slow.close()
    }
  })
}

// `base.nearModel` of the stub, next to the card of the single offer of the page. A production build does not report every
// mismatch: the text of the card is compared before and after the hydration.
for (const width of [360, 1280]) {
  test(`the similar model card is in the server HTML and opens the other page at ${width} px (GOU-5754)`, async ({
    page,
    browser,
    baseURL,
  }) => {
    const path =
      '/lave-vaisselles/7333394156125-lave-vaisselle-electrolux-e62lc100s911572168'
    const viewport = { width, height: 800 }
    const context = await browser.newContext({
      baseURL,
      javaScriptEnabled: false,
      viewport,
    })
    const serverPage = await context.newPage()
    await serverPage.goto(path)
    const serverCard = serverPage.locator(
      '#vigilance .product-vigilance__card--near-model'
    )
    await expect(serverCard).toContainText(
      /Capacité\s: 14\scouverts ici, 13\scouverts sur l'autre fiche \(titres des marchands\)\./
    )
    await expect(serverPage.locator('.product-vigilance-teaser')).toContainText(
      'Modèle proche'
    )
    const serverText = await serverCard.innerText()
    await context.close()

    await page.setViewportSize(viewport)
    const watched = await watchPage(page)
    await page.goto(path)
    await waitForHydration(page)
    const card = page.locator('.product-vigilance__card--near-model')
    await card.scrollIntoViewIfNeeded()
    await page.waitForLoadState('networkidle')
    expect(await card.innerText()).toBe(serverText)
    // The card hides what overflows.
    expect(
      await card.evaluate(element => element.scrollWidth - element.clientWidth)
    ).toBeLessThanOrEqual(0)
    const link = card.getByRole('link', {
      name: 'ELECTROLUX E62LB200S 911572124',
    })
    expect((await link.boundingBox())!.height).toBeGreaterThanOrEqual(24)
    expect(watched.hydrationMessages).toEqual([])
    expectStableLayout(await watched.shifts())

    await link.click()
    await page.waitForURL(/7333394145372-lave-vaisselle-electrolux-e62lb200s$/)
    await expect(page.locator('h1')).toContainText('E62LB200S')
  })
}

// The threshold comes from the stubbed televisions, the only category with reserved places. The dishwasher has a coverage
// of 85 % and no rule, the other television reaches the threshold.
test('the low data quality alert is the same in the teaser and the section, only under the threshold (GOU-5788)', async ({
  page,
}) => {
  await page.setViewportSize({ width: 360, height: 800 })
  const watched = await watchPage(page)
  const response = await page.goto(
    '/televiseurs/8718863046678-televiseur-philips-55oled76012-2025'
  )
  const html = await response!.text()
  expect(html).toContain('product-vigilance__card--quality')
  await waitForHydration(page)

  const card = page.locator('#vigilance .product-vigilance__card--quality')
  await card.scrollIntoViewIfNeeded()
  await page.waitForLoadState('networkidle')
  await expect(card).toContainText(/représentent 69\s% .* seuil de 80\s%/)
  await expect(page.locator('.product-vigilance-teaser')).toContainText(
    'Qualité de la donnée faible'
  )
  expect(
    await card.evaluate(element => element.scrollWidth - element.clientWidth)
  ).toBeLessThanOrEqual(0)
  expect(watched.hydrationMessages).toEqual([])

  for (const path of [
    PRODUCT_PATH,
    '/lave-vaisselles/7333394156125-lave-vaisselle-electrolux-e62lc100s911572168',
  ]) {
    const other = await (await page.request.get(path)).text()
    expect(other).toContain('product-vigilance-teaser')
    expect(other).not.toContain('product-vigilance__card--quality')
    expect(other).not.toContain('Qualité de la donnée faible')
  }
})

// The radar and the price charts load their code once their section has hydrated, often while the page scrolls to
// a section further down: their height must not depend on it (GOU-5661).
for (const { width, height, id } of [
  { width: 1366, height: 900, id: 'prix' },
  { width: 390, height: 844, id: 'alternatives' },
]) {
  test(`the section bar lands on #${id} at ${width} px while the code of the charts loads (GOU-5661)`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height })
    const watched = await watchPage(page)
    let release!: () => void
    const released = new Promise<void>(done => (release = done))
    let held = 0
    await page.route('**/_nuxt/*.js', async route => {
      const response = await route.fetch()
      const body = await response.text()
      if (body.includes('zrender')) {
        held += 1
        await released
      }
      await route.fulfill({ response, body })
    })
    const sectionHeights = () =>
      page
        .locator('main section[id]')
        .evaluateAll(sections =>
          sections.map(section => [section.id, section.clientHeight])
        )

    await page.goto(PRODUCT_PATH, { waitUntil: 'domcontentloaded' })
    await waitForHydration(page)
    const before = await sectionHeights()
    await page.locator(`.product-section-bar a[href="#${id}"]`).click()

    const top = await settledTop(page, id)
    await expect.poll(() => held).toBeGreaterThan(0)
    expect(Math.abs(top - SECTION_TOP)).toBeLessThanOrEqual(2)
    expect(await sectionHeights()).toEqual(before)

    release()
    await expect(page.locator('.impact-radar__chart canvas')).toBeAttached()
    expect(Math.abs((await settledTop(page, id)) - top)).toBeLessThan(2)
    expect(await sectionHeights()).toEqual(before)
    expect(watched.hydrationMessages).toEqual([])
    expectStableLayout(await watched.shifts())
  })
}
