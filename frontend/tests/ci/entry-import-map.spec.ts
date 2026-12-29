import { expect, test, type Page } from '@playwright/test'

/**
 * Import map of the entry (GOU-5641): the chunks import `#entry`, which the HTML resolves to the hashed entry file,
 * so that a chunk keeps its name when only the entry changes. The build side is checked by
 * scripts/check-stable-entry-import.mjs; this checks what the browser gets.
 */
const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'

const waitForHydration = (page: Page) =>
  page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

/** Errors of the page itself: a file refused by the offline test network is not one. */
const collectErrors = (page: Page) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (
      message.type() === 'error' &&
      !message.text().startsWith('Failed to load resource')
    ) {
      errors.push(message.text())
    }
  })
  return errors
}

/** The `#entry` target of the import map, and where the map sits among the module tags of the HTML. */
const readImportMap = (html: string) => {
  const maps = [
    ...html.matchAll(/<script[^>]*type="importmap"[^>]*>([^<]*)<\/script>/g),
  ]
  const firstModule = html.search(
    /<script[^>]*type="module"|<link[^>]*rel="modulepreload"/
  )
  const entryScript = html.match(
    /<script[^>]*type="module"[^>]*src="([^"]+)"/
  )?.[1]
  return {
    count: maps.length,
    target: maps[0]
      ? (JSON.parse(maps[0][1]!) as { imports: Record<string, string> })
          .imports['#entry']
      : undefined,
    beforeModules: !!maps[0] && maps[0].index! < firstModule,
    entryScript,
  }
}

for (const path of ['/', '/televiseurs', PRODUCT_PATH]) {
  test(`the HTML of ${path} maps #entry to its entry script, before any module`, async ({
    request,
  }) => {
    const response = await request.get(path)
    expect(response.status()).toBe(200)
    // No policy blocks an inline import map: the pages send none (an inline one would need its hash).
    expect(response.headers()['content-security-policy']).toBeUndefined()
    const map = readImportMap(await response.text())

    expect(map.count).toBe(1)
    expect(map.beforeModules).toBe(true)
    expect(map.target).toMatch(/^\/_nuxt\/[\w-]+\.js$/)
    expect(map.target).toBe(map.entryScript)

    // The same map on the next render of the page, which the edge cache may serve instead.
    expect(readImportMap(await (await request.get(path)).text()).target).toBe(
      map.target
    )
    const entry = await request.get(map.target!)
    expect(entry.status()).toBe(200)
    expect(entry.headers()['cache-control']).toContain('immutable')
  })
}

test('the product page loads its chunks through #entry, hydrates and navigates without error', async ({
  page,
}) => {
  const errors = collectErrors(page)
  const throughEntry: string[] = []
  page.on('response', async response => {
    if (/\/_nuxt\/[^/]+\.js$/.test(response.url())) {
      const body = await response.text().catch(() => '')
      if (body.includes('"#entry"')) {
        throughEntry.push(response.url())
      }
    }
  })

  await page.goto(PRODUCT_PATH)
  await waitForHydration(page)
  expect(throughEntry.length).toBeGreaterThan(0)

  // A page of another chunk, loaded on the client.
  const loaded = throughEntry.length
  await page.evaluate(() =>
    (
      document.querySelector('#__nuxt') as Element & {
        __vue_app__: { $nuxt: { $router: { push: (to: string) => unknown } } }
      }
    ).__vue_app__.$nuxt.$router.push('/mentions-legales')
  )
  await expect(page).toHaveURL(/\/mentions-legales$/)
  await expect(page.locator('h1')).toBeVisible()
  await expect.poll(() => throughEntry.length).toBeGreaterThan(loaded)

  expect(errors).toEqual([])
})

test('the offline page runs no module, so it needs no import map', async ({
  request,
}) => {
  const html = await (await request.get('/offline')).text()
  expect(html).not.toMatch(/<script[^>]*type="module"/)
  expect(html).not.toContain('#entry')
})
