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

const isHydrated = (page: Page) =>
  page.evaluate(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

const waitForHydration = (page: Page) =>
  expect.poll(() => isHydrated(page), { timeout: 15_000 }).toBe(true)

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
    const state = window as unknown as { __cls: number }
    state.__cls = 0
    new PerformanceObserver(list => {
      for (const entry of list.getEntries() as Array<
        PerformanceEntry & { value: number; hadRecentInput: boolean }
      >) {
        if (!entry.hadRecentInput) state.__cls += entry.value
      }
    }).observe({ type: 'layout-shift', buffered: true })
  })
  return {
    hydrationMessages,
    categoryCalls,
    scripts,
    cls: () =>
      page.evaluate(() => (window as unknown as { __cls: number }).__cls),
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
  expect(await watched.cls()).toBeLessThan(0.1)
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
  await vigilance.getByRole('button', { name: /offres/i }).click()
  await expect(page.locator('#offers-list')).toBeInViewport()

  // Section bar (it has no tab for « Moments clés »): reached on the first click.
  for (const id of ['caracteristiques', 'vigilance']) {
    await page.locator(`.product-section-bar a[href="#${id}"]`).click()
    await expect(page.locator(`#${id}`)).toBeInViewport()
    // The bar scrolls smoothly: read the place of the section once the scroll has stopped.
    const top = await settledTop(page, id)
    expect(top).toBeGreaterThanOrEqual(0)
    expect(top).toBeLessThan(300)
    // Once its code is there, the section keeps its place.
    await page.waitForLoadState('networkidle')
    expect(Math.abs((await settledTop(page, id)) - top)).toBeLessThan(2)
  }

  expect(watched.hydrationMessages).toEqual([])
  expect(await watched.cls()).toBeLessThan(0.1)
})
