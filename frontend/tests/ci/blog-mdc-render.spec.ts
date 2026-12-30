import { expect, test, type Page } from '@playwright/test'

/**
 * Blog articles, rendered from their parsed document by <ContentRenderer> (GOU-3260, only chain
 * since GOU-3266), on the default server of playwright.ci.config.ts. Checks what GOU-3078 checks on
 * the guides (no 404 after hydration, no hydration message, body readable without JavaScript), the
 * widgets, the <head> and the anchors.
 */
const TV_SIZE = '/blog/quelle-taille-de-tv-choisir-pour-son-salon'
const WASHING_MACHINE = '/blog/comment-bien-choisir-sa-machine-a-laver'

// Widgets and calculator, a long article with links, no description, a leading `#` heading.
const HEAD_ARTICLES = [
  TV_SIZE,
  WASHING_MACHINE,
  '/blog/classe-energetique-a-a-g-etiquette-ou-impact-score',
  '/blog/nudger-v1-0-c-est-parti',
  '/blog/realiser-des-achats-responsables-en-ligne',
]

const HYDRATION_MESSAGE = /hydration/i
const SEO_HEAD_TAGS =
  /<title>[\s\S]*?<\/title>|<meta [^>]*>|<link [^>]*rel="(?:canonical|alternate)"[^>]*>|<script[^>]*application\/ld\+json[^>]*>[\s\S]*?<\/script>/g

/** Title, meta, canonical, alternates and JSON-LD of the server-rendered page. */
const seoHead = async (
  request: {
    get: (url: string) => Promise<{ status(): number; text(): Promise<string> }>
  },
  path: string
) => {
  const response = await request.get(path)
  expect(response.status(), path).toBe(200)
  const head = /<head>([\s\S]*?)<\/head>/.exec(await response.text())?.[1] ?? ''
  return head.match(SEO_HEAD_TAGS) ?? []
}

const waitForHydration = async (page: Page) => {
  await page.waitForLoadState('networkidle')
  await page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })
}

const expectArticleBody = async (page: Page) => {
  await expect(page.locator('.error-page')).toHaveCount(0)
  // DA v1 (GOU-4203): the banner renders the article title.
  await expect(page.locator('.article-banner h1')).toHaveCount(1)
  await expect(
    page.locator('[data-test="article-body"] p').first()
  ).toBeVisible()
  // Every link of the body keeps its text (the guides' component map lost it before GOU-3260).
  const links = page.locator('[data-test="article-body"] a.docs-content-link')
  for (const text of await links.allInnerTexts()) {
    expect(text.trim(), 'link text').not.toBe('')
  }
}

test('serves the <head> and the BlogPosting JSON-LD of the article', async ({
  request,
}) => {
  for (const path of HEAD_ARTICLES) {
    const head = await seoHead(request, path)
    const jsonLd = head.find(tag => tag.includes('application/ld+json'))
    expect(
      head.some(tag => tag.startsWith('<title>')),
      `${path} title`
    ).toBe(true)
    expect(
      head.some(tag => /rel="canonical"[^>]*href="[^"]*\/blog\//.test(tag)),
      `${path} canonical`
    ).toBe(true)
    expect(
      head.some(tag => /property="og:type"[^>]*content="article"/.test(tag)),
      `${path} og:type`
    ).toBe(true)
    expect(jsonLd, `${path} JSON-LD`).toContain('"BlogPosting"')
    expect(jsonLd, `${path} JSON-LD headline`).toContain('"headline"')
  }
})

/** Value of an attribute of a server-rendered tag, HTML entities of a URL decoded. */
const attribute = (tag: string, name: string) =>
  new RegExp(`\\s${name}="([^"]*)"`).exec(tag)?.[1]?.replaceAll('&amp;', '&')

// GOU-4313: the 12 cards of the widgets were preloaded with a high priority too, so the
// featured image, LCP element of the article, waited for them.
test('preloads the featured image only, with the URLs of its <img>', async ({
  request,
}) => {
  const response = await request.get(TV_SIZE)
  expect(response.status()).toBe(200)
  const html = await response.text()

  const preloads =
    html.match(/<link [^>]*rel="preload" [^>]*as="image"[^>]*>/g) ?? []
  expect(preloads, 'image preloads').toHaveLength(1)
  const preload = preloads[0]!
  const hero =
    /<figure [^>]*class="article-hero"[^>]*>[\s\S]*?(<img [^>]*>)/.exec(
      html
    )?.[1] ?? ''
  expect(attribute(preload, 'fetchpriority')).toBe('high')
  expect(attribute(preload, 'href')).toBe(attribute(hero, 'src'))
  expect(attribute(preload, 'imagesrcset')).toBe(attribute(hero, 'srcset'))
  expect(attribute(preload, 'imagesizes')).toBe(attribute(hero, 'sizes'))
  expect(attribute(hero, 'fetchpriority')).toBe('high')
  expect(attribute(hero, 'loading')).toBe('eager')

  // Images of the list cards B (GOU-4362), the widget cards since then.
  const cardImages = [
    ...html.matchAll(/class="list-product-card__image"[^>]*>(<img [^>]*>)/g),
  ].map(match => match[1]!)
  expect(cardImages.length, 'widget card images').toBeGreaterThan(0)
  for (const image of cardImages) {
    expect(attribute(image, 'fetchpriority'), image).toBeUndefined()
    expect(attribute(image, 'loading'), image).toBe('lazy')
  }
})

// GOU-4321: the TV category of the calculator (95 KB) and the offers by condition of the widget
// cards (about 3 KB a card) filled the payload of the article (159 KB on beta).
test('serves a payload without the TV category nor the offers by condition', async ({
  request,
}) => {
  const response = await request.get(TV_SIZE)
  expect(response.status()).toBe(200)
  const payload =
    /<script[^>]*id="__NUXT_DATA__"[^>]*>([\s\S]*?)<\/script>/.exec(
      await response.text()
    )?.[1] ?? ''

  expect(payload).toContain('tv-size-calculator:category')
  expect(payload).toContain('guide-product-grid:')
  expect(payload).not.toContain('attributesConfig')
  expect(payload).not.toContain('offersByCondition')
  expect(Buffer.byteLength(payload), 'payload bytes').toBeLessThanOrEqual(
    80_000
  )
})

// GOU-5413: the article asks for 2 m in 4K, so 55 inches.
test('serves the calculator link to the TVs of the default size', async ({
  request,
}) => {
  const html = await (await request.get(TV_SIZE)).text()
  const link = /<a [^>]*data-test="tv-size-link"[^>]*>/.exec(html)?.[0] ?? ''
  expect(attribute(link, 'href')).toBe('/televiseurs/televiseur-55-pouces')
})

// GOU-5654: a router link to a file of `public/` would open the 404 page of the app.
test('downloads the data files of an article', async ({ page, request }) => {
  await page.goto('/blog/etiquette-energie-televiseurs-consommation-declaree')
  await waitForHydration(page)
  const files = page.locator('[data-test="article-body"] a[href^="/data/"]')
  await expect(files).toHaveCount(2)
  for (const file of await files.all()) {
    const href = (await file.getAttribute('href')) ?? ''
    const [download] = await Promise.all([
      page.waitForEvent('download'),
      file.click(),
    ])
    expect(download.suggestedFilename()).toBe(href.split('/').pop())
    expect(await download.failure()).toBeNull()
    expect((await request.get(href)).status(), href).toBe(200)
  }
})

// GOU-4321: the widgets sit under the first screen and hydrate on scroll, with the server data.
test('hydrates the widgets on scroll without fetching their data again', async ({
  page,
}) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (HYDRATION_MESSAGE.test(message.text())) {
      errors.push(`${message.type()}: ${message.text()}`)
    }
  })
  const dataRequests: string[] = []
  page.on('request', request => {
    if (/\/api\/(products\/cards|categories)/.test(request.url())) {
      dataRequests.push(request.url())
    }
  })
  // A widget registers its `useAsyncData` on the client when its setup runs, at its hydration:
  // key → number of products (grids) or of sub-categories (calculator).
  const hydratedWidgets = () =>
    page.evaluate(() => {
      const root = document.querySelector('#__nuxt') as Element & {
        __vue_app__: {
          $nuxt: {
            _asyncData: Record<
              string,
              { data: { value?: Record<string, unknown[]> | null } }
            >
          }
        }
      }
      return Object.fromEntries(
        Object.entries(root.__vue_app__.$nuxt._asyncData)
          .filter(([key]) =>
            /^(guide-product-grid|tv-size-calculator):/.test(key)
          )
          .map(([key, entry]) => [
            key.split(':')[0] === 'tv-size-calculator'
              ? key
              : key.split(':').slice(0, 3).join(':'),
            (entry.data.value?.products ?? entry.data.value?.subCategories)
              ?.length ?? 0,
          ])
      )
    })

  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto(TV_SIZE)
  await waitForHydration(page)
  expect(await hydratedWidgets(), 'widgets hydrated with the page').toEqual({})

  const widgets = page.locator('[data-test="article-product-widget"]')
  await expect(widgets).toHaveCount(4)
  for (const widget of await widgets.all()) {
    await widget.scrollIntoViewIfNeeded()
    await expect(widget.locator('.list-product-card').first()).toBeVisible()
  }
  const calculator = page.locator(
    '[data-test="article-body"] [data-test="tv-size-calculator"]'
  )
  await calculator.scrollIntoViewIfNeeded()
  await expect.poll(hydratedWidgets).toEqual({
    'guide-product-grid:tv:tv_43_inches': 3,
    'guide-product-grid:tv:tv_55_inches': 3,
    'guide-product-grid:tv:tv_65_inches': 3,
    'tv-size-calculator:category': expect.any(Number),
  })

  const result = calculator.locator('[data-test="tv-size-result"]')
  const serverResult = await result.innerText()
  await calculator.locator('[data-test="tv-size-distance"]').fill('2')
  await calculator.locator('[data-test="tv-size-resolution-full-hd"]').check()
  await expect(result).not.toHaveText(serverResult)
  await expect(result).toContainText('43')

  expect(dataRequests, 'data fetched again on the client').toEqual([])
  expect(errors, 'page errors and hydration messages').toEqual([])
})

// GOU-4321: the closed mobile drawer keeps its menu in the server HTML and hydrates it when it opens.
test('hydrates the mobile menu when the drawer opens', async ({ browser }) => {
  const context = await browser.newContext({
    viewport: { width: 390, height: 844 },
    isMobile: true,
    hasTouch: true,
    userAgent:
      'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36',
  })
  const page = await context.newPage()
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (HYDRATION_MESSAGE.test(message.text())) {
      errors.push(`${message.type()}: ${message.text()}`)
    }
  })

  const response = await page.request.get(TV_SIZE)
  expect(await response.text(), 'menu in the server HTML').toContain(
    'mobile-menu-drawer'
  )
  await page.goto(TV_SIZE)
  await waitForHydration(page)

  const drawer = page.locator('.mobile-menu-drawer')
  await page.getByRole('button', { name: 'Ouvrir le menu' }).click()
  await expect(drawer).toHaveClass(/v-navigation-drawer--active/)
  await drawer.getByRole('button', { name: 'Fermer le menu' }).click()
  await expect(drawer).not.toHaveClass(/v-navigation-drawer--active/)

  expect(errors, 'page errors and hydration messages').toEqual([])
  await context.close()
})

test.describe('article page', () => {
  for (const path of [TV_SIZE, WASHING_MACHINE]) {
    test(`${path} renders and hydrates without error`, async ({ page }) => {
      const errors: string[] = []
      page.on('pageerror', error => errors.push(error.message))
      page.on('console', message => {
        if (HYDRATION_MESSAGE.test(message.text())) {
          errors.push(`${message.type()}: ${message.text()}`)
        }
      })

      const response = await page.goto(path)
      expect(response?.status()).toBe(200)
      await waitForHydration(page)

      await expectArticleBody(page)
      // The stub serves TV products only: elsewhere the widgets hide themselves once hydrated.
      // TV size: 55, 43 and 65 inch grids, plus the 55 inch call to action under the viewing distance table (GOU-4240).
      if (path === TV_SIZE) {
        await expect(
          page.locator('[data-test="article-product-widget"]')
        ).toHaveCount(4)
      }
      expect(errors, 'page errors and hydration messages').toEqual([])
    })
  }

  test('renders the TV size calculator in place of its directive', async ({
    page,
  }) => {
    await page.goto(TV_SIZE)
    await waitForHydration(page)
    const body = page.locator('[data-test="article-body"]')
    await expect(body.locator('[data-test="tv-size-calculator"]')).toBeVisible()

    // GOU-4617: it comes before the first H2 of the text, so its title is an H2 (outline h1 → h2), at
    // the size of an H3.
    const title = body.locator('h1, h2, h3, h4, h5, h6').first()
    await expect(title).toHaveAttribute('data-test', 'tv-size-title')
    expect(await title.evaluate(({ tagName }) => tagName)).toBe('H2')
    const fontSize = (element: Element) => getComputedStyle(element).fontSize
    const textH3 = body.locator('h3[id]:not([id*="-v-"])').first()
    for (const width of [390, 1440]) {
      await page.setViewportSize({ width, height: 900 })
      expect(await title.evaluate(fontSize), `title size at ${width}px`).toBe(
        await textH3.evaluate(fontSize)
      )
    }
    await expect(page.locator('[data-test="article-body"]')).not.toContainText(
      '[assistant]'
    )
  })

  test('loads another article through /api/blog/articles in in-app navigation', async ({
    page,
  }) => {
    await page.goto(TV_SIZE)
    await waitForHydration(page)

    const document = page.waitForResponse(response =>
      response.url().includes('/api/blog/articles/')
    )
    await page.evaluate(path => {
      const root = document.querySelector('#__nuxt') as Element & {
        __vue_app__: { $nuxt: { $router: { push: (to: string) => unknown } } }
      }
      return root.__vue_app__.$nuxt.$router.push(path)
    }, WASHING_MACHINE)

    const loaded = await document
    expect(loaded.status()).toBe(200)
    // The parsed body only: no HTML string anymore (GOU-3266).
    const article = await loaded.json()
    expect(article.document.body.type).toBe('minimark')
    expect('body' in article).toBe(false)
    await expect(page).toHaveURL(new RegExp(`${WASHING_MACHINE}$`))
    await page.waitForLoadState('networkidle')
    await expectArticleBody(page)
  })

  test.describe('without JavaScript', () => {
    test.use({ javaScriptEnabled: false })

    test('renders its body', async ({ page }) => {
      const response = await page.goto(TV_SIZE)
      expect(response?.status()).toBe(200)

      const firstParagraph = page
        .locator('[data-test="article-body"] p')
        .first()
      await expect(firstParagraph).toBeVisible()
      const effectiveOpacity = await firstParagraph.evaluate(element => {
        let opacity = 1
        for (
          let node: Element | null = element;
          node;
          node = node.parentElement
        ) {
          opacity *= Number(getComputedStyle(node).opacity)
        }
        return opacity
      })
      expect(
        effectiveOpacity,
        'opacity of the first paragraph and its ancestors'
      ).toBe(1)
    })
  })
})

// GOU-3627: the window breakpoints squeezed the widget cards to ~120px in the article column.
// The stub does not serve product cards, so the widgets are filled by an in-app navigation
// (client fetch of /api/products/cards, answered here).
const WIDGET_CARDS = {
  products: {
    data: [1, 2, 3].map(index => ({
      gtin: 3000000000000 + index,
      fullSlug: `/tv/300000000000${index}-televiseur-${index}`,
      base: { vertical: 'tv', bestName: `Téléviseur 55 pouces ${index}` },
      identity: { brand: 'MARQUE', model: `MODELE-${index}` },
      scores: { scores: { ECOSCORE: { value: 14.5 } } },
      offers: {
        offersCount: 4,
        bestNewOffer: {
          price: 2399,
          currency: 'EUR',
          datasourceName: 'marchand-au-nom-long.fr',
        },
      },
    })),
  },
}

for (const viewport of [
  { width: 1440, height: 900 },
  { width: 1024, height: 768 },
]) {
  test(`keeps the widget cards readable in ${viewport.width}px`, async ({
    page,
  }) => {
    await page.setViewportSize(viewport)
    await page.route('**/api/products/cards', route =>
      route.fulfill({ json: WIDGET_CARDS })
    )
    await page.goto(WASHING_MACHINE)
    await waitForHydration(page)
    await page.evaluate(path => {
      const root = document.querySelector('#__nuxt') as Element & {
        __vue_app__: {
          $nuxt: { $router: { push: (to: string) => unknown } }
        }
      }
      return root.__vue_app__.$nuxt.$router.push(path)
    }, TV_SIZE)
    const widget = page.locator('[data-test="article-product-widget"]').first()
    await expect(widget.locator('.list-product-card')).toHaveCount(3)

    // List cards B (GOU-4362): the grid gives each card its whole width up to 1 120 px, 560 px at least beyond.
    const gridWidth = await widget
      .locator('.list-product-grid')
      .evaluate(grid => (grid as HTMLElement).clientWidth)
    const columns = await widget
      .locator('.list-product-grid__cell')
      .evaluateAll(cells =>
        cells.map(cell => {
          const { offsetTop: top, offsetWidth: width } = cell as HTMLElement
          return { top, width }
        })
      )
    expect(columns).toHaveLength(3)
    for (const { width } of columns) {
      expect(width, 'card width').toBeGreaterThanOrEqual(
        Math.min(560, gridWidth) - 1
      )
    }
    const perRow = Math.max(
      ...columns.map(
        ({ top }) => columns.filter(column => column.top === top).length
      )
    )
    expect(perRow, 'cards per row').toBeLessThanOrEqual(2)
  })
}

test.describe('without JavaScript', () => {
  test.use({ javaScriptEnabled: false })

  // Real MDC parse: `[assistant]` was an inline span there, which once leaked as visible text.
  test('render a body without directive or marker text', async ({ page }) => {
    for (const path of HEAD_ARTICLES) {
      await page.goto(path)
      const text = await page.locator('.article-body').first().innerText()
      expect(text.trim().length, path).toBeGreaterThan(0)
      expect(text, path).not.toContain('[assistant]')
      expect(text, path).not.toMatch(/^::[a-z-]+/m)
    }
  })

  // GOU-3388: `/blog/<slug>#<id>` links are indexed and shared: the headings of the body carry
  // unique ids, and the table of contents the article serves lists the H2 of the body, in order.
  test('give the headings and the table of contents the same anchors', async ({
    page,
    request,
  }) => {
    type TocLink = { id: string; depth: number; children?: TocLink[] }
    const flatten = (links: TocLink[] = []): TocLink[] =>
      links.flatMap(link => [link, ...flatten(link.children)])
    for (const path of HEAD_ARTICLES) {
      await page.goto(path)
      const headings = await page
        .locator('.article-body')
        .first()
        .locator('h2, h3')
        .evaluateAll(headings =>
          headings.map(h => `${h.tagName.toLowerCase()} #${h.id}`)
        )
      // Ids of the widget headings come from Vue useId() (`…-v-0-1-4`) and follow the component
      // tree: nobody links to them, and the table of contents leaves them out.
      const anchors = headings.map(anchor =>
        anchor.replace(/-v-\d+(-\d+)*$/, '-v-*')
      )
      expect(anchors.length, path).toBeGreaterThan(0)

      const response = await request.get(
        `/api/blog/articles/${path.split('/').pop()}`
      )
      expect(response.status(), path).toBe(200)
      const { document } = await response.json()
      expect(
        flatten(document.body.toc?.links)
          .filter(link => link.depth === 2)
          .map(link => `h2 #${link.id}`),
        `${path} toc`
      ).toEqual(
        anchors.filter(
          anchor => anchor.startsWith('h2 ') && !anchor.endsWith('-v-*')
        )
      )
    }
  })
})
