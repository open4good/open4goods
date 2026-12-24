import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'

/**
 * The product page keeps out of its `__NUXT_DATA__` what it never reads back (GOU-3610): the
 * vertical config (`categories-current`, about 80 kB) and the latest release note beyond its name
 * (about 11 kB). Its SEO content stays server-rendered: H1, canonical, Product JSON-LD.
 * The product is served by the stub from tests/ci/fixtures/product-tv.json.
 */
const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'

/** Devalue wrappers of the Nuxt payload whose value is the next index. */
const WRAPPERS = new Set(['Reactive', 'ShallowReactive', 'Ref', 'ShallowRef'])

/** Resolves an entry of the flattened `__NUXT_DATA__` array (devalue) to a plain value. */
const decodePayload = (flat: unknown[]) => {
  const resolve = (index: number): unknown => {
    if (index < 0) {
      return undefined
    }
    const value = flat[index]
    if (Array.isArray(value)) {
      if (typeof value[0] === 'string' && WRAPPERS.has(value[0])) {
        return resolve(value[1] as number)
      }
      if (value[0] === 'EmptyRef' || value[0] === 'EmptyShallowRef') {
        return undefined
      }
      return value.map(item => resolve(item as number))
    }
    if (value !== null && typeof value === 'object') {
      return Object.fromEntries(
        Object.entries(value).map(([key, item]) => [
          key,
          resolve(item as number),
        ])
      )
    }
    return value
  }
  return resolve(0) as {
    data: Record<string, unknown>
    state: Record<string, unknown>
  }
}

test('the product page payload keeps the vertical config and the release body out (GOU-3610)', async ({
  page,
}) => {
  const response = await page.goto(PRODUCT_PATH)
  expect(response?.status()).toBe(200)

  const html = await response!.text()
  await expect(page.locator('h1')).toContainText('40PFS6009/12')
  await expect(page.locator('link[rel="canonical"]')).toHaveAttribute(
    'href',
    new RegExp(`${PRODUCT_PATH}$`)
  )
  const jsonLd = await page
    .locator('script[type="application/ld+json"]')
    .allTextContents()
  expect(jsonLd.join('\n')).toContain('"gtin13":"8718863041000"')

  const rawPayload = html.match(
    /<script type="application\/json"[^>]*id="__NUXT_DATA__"[^>]*>(.*?)<\/script>/s
  )?.[1]
  expect(rawPayload).toBeDefined()
  const payload = decodePayload(JSON.parse(rawPayload!))

  // The slug of the brand page survives to the payload, for the link under the h1 (GOU-4664).
  expect(payload.data['product-8718863041000']).toMatchObject({
    identity: { brandSlug: 'philips' },
  })
  expect(html).toContain('href="/marques/philips"')
  expect(payload.state['$scategories-current'] ?? null).toBeNull()
  // The footer badge reads the name only; the notes come from the build (`reports/releases`).
  expect(payload.data['latest-release']).toEqual({
    name: expect.stringMatching(/^v\d/),
  })
  // The vertical config fields never reach the payload (`attributesConfig` is its largest part).
  expect(rawPayload).not.toContain('"attributesConfig"')
})

test('the Product JSON-LD description is the meta description alone (GOU-4776)', async ({
  page,
}) => {
  const fixture = JSON.parse(
    readFileSync(new URL('./fixtures/product-tv.json', import.meta.url), 'utf8')
  ) as { body: { names: { metaDescription: string } } }
  const response = await page.goto(PRODUCT_PATH)
  expect(response?.status()).toBe(200)

  const blocks = await page
    .locator('script[type="application/ld+json"]')
    .allTextContents()
  const nodes = blocks.flatMap(block => {
    const parsed = JSON.parse(block) as {
      '@graph'?: Array<Record<string, unknown>>
    } | null
    return (
      parsed?.['@graph'] ?? (parsed ? [parsed as Record<string, unknown>] : [])
    )
  })
  const product = nodes.find(node => node['@type'] === 'Product')
  // The meta description of the fixture, with no generated sentence joined by « - ».
  expect(product?.description).toBe(fixture.body.names.metaDescription)
  expect(product?.description).not.toContain(' - Comparez')
})

test('the time an offer was read is the same on the server and in a browser of another zone (GOU-5032)', async ({
  browser,
  baseURL,
}) => {
  const context = await browser.newContext({
    baseURL,
    timezoneId: 'America/New_York',
  })
  const page = await context.newPage()
  const hydrationMessages: string[] = []
  page.on('console', message => {
    if (/hydrat/i.test(message.text())) hydrationMessages.push(message.text())
  })

  const response = await page.goto(PRODUCT_PATH, { waitUntil: 'networkidle' })
  const mentions = page.locator('.product-buy-box .product-offer-mentions')
  const checkedAt = await mentions.locator('span').last().innerText()
  expect(checkedAt).toMatch(/^Prix relevé le \d.* à \d{2}:\d{2}$/)
  expect(await response!.text()).toContain(checkedAt)
  await expect(mentions).toContainText(
    'Disponibilité à vérifier chez le marchand'
  )
  expect(hydrationMessages).toEqual([])
  await context.close()
})

test.describe('the "Description" block of the server HTML (GOU-5105)', () => {
  test.use({ javaScriptEnabled: false })

  test('is the Nudger text alone when there is one', async ({ page }) => {
    const { body } = JSON.parse(
      readFileSync(
        new URL('./fixtures/product-tv.json', import.meta.url),
        'utf8'
      )
    ) as {
      body: {
        names: { factualSummary: { paragraphs: string[] } }
        datasources: { descriptions: Record<string, string> }
      }
    }
    // The product also has merchant descriptions: they give way to the Nudger text.
    expect(Object.keys(body.datasources.descriptions)).toContain('icecat.biz')

    await page.goto(PRODUCT_PATH)
    await expect(
      page.getByRole('heading', { name: 'Description', exact: true, level: 2 })
    ).toHaveCount(1)
    const block = page.locator('.product-descriptions')
    await expect(block).toHaveCount(1)
    await expect(block.locator('p')).toHaveText(
      body.names.factualSummary.paragraphs
    )
    await expect(block).not.toContainText('icecat.biz')
  })

  test('is the merchant descriptions without Nudger text', async ({ page }) => {
    await page.goto(
      '/lave-vaisselles/7333394145372-lave-vaisselle-electrolux-e62lb200s'
    )
    const block = page.locator('.product-descriptions')
    await expect(block).toHaveCount(1)
    await expect(block.getByRole('heading', { level: 2 })).toHaveText(
      'Description'
    )
    await expect(block.getByRole('tab')).toHaveText('icecat.biz')
    await expect(block.locator('.product-descriptions__body')).toContainText(
      'Electrolux E62LB200S'
    )
  })

  test('is absent without any text', async ({ page }) => {
    const response = await page.goto(
      '/lave-vaisselles/7333394156125-lave-vaisselle-electrolux-e62lc100s911572168'
    )
    expect(response?.status()).toBe(200)
    await expect(page.locator('h1')).toContainText('E62LC100S')
    await expect(page.locator('.product-descriptions')).toHaveCount(0)
    await expect(
      page.getByRole('heading', { name: 'Description', exact: true })
    ).toHaveCount(0)
  })
})

test.describe('the breadcrumb of the server HTML (GOU-5106)', () => {
  test.use({ javaScriptEnabled: false })

  for (const { path, trail } of [
    {
      // Also OLED, 120 Hz and 4 HDMI ports: the size wins.
      path: '/televiseurs/8718863046678-televiseur-philips-55oled76012-2025',
      trail: [
        ['Accueil', '/'],
        ['Téléviseurs', '/televiseurs'],
        ['Téléviseurs 55 pouces (139 cm)', '/televiseurs/televiseur-55-pouces'],
      ],
    },
    {
      // Also 43 to 46 dB, first in the vertical: the installation wins.
      path: '/lave-vaisselles/7333394145372-lave-vaisselle-electrolux-e62lb200s',
      trail: [
        ['Accueil', '/'],
        ['Lave-vaisselles', '/lave-vaisselles'],
        [
          'Lave-vaisselle encastrable 60 cm',
          '/lave-vaisselles/lave-vaisselle-encastrable-60-cm',
        ],
      ],
    },
  ]) {
    test(`links the category and the sub-category, as the JSON-LD of ${path}`, async ({
      page,
    }) => {
      await page.goto(path)
      const visible = await page
        .locator('.product-hero__breadcrumbs li a')
        .evaluateAll(links =>
          links.map(link => [
            link.textContent?.trim(),
            link.getAttribute('href'),
          ])
        )
      expect(visible).toEqual(trail)

      const blocks = await page
        .locator('script[type="application/ld+json"]')
        .allTextContents()
      const items = blocks
        .flatMap(
          block =>
            (JSON.parse(block)?.['@graph'] ?? []) as Array<{
              '@type': string
              itemListElement?: Array<{ name: string; item: string }>
            }>
        )
        .find(node => node['@type'] === 'BreadcrumbList')
        ?.itemListElement?.map(({ name, item }) => [
          name,
          new URL(item).pathname,
        ])
      // The JSON-LD ends with the product, which the page names in its h1.
      expect(items?.slice(0, -1)).toEqual(trail)
      expect(items?.at(-1)?.[1]).toBe(path)
    })
  }
})
