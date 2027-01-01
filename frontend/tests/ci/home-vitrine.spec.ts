import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type Page } from '@playwright/test'
import { THEME_COOKIE } from './page-matrix-checks'
import { readContrastFailures } from './text-contrast'

/**
 * Banner of the home page (GOU-5944), then its other sections: the nine rated categories fit in the first
 * screen, the texts of the search are whole, the largest image comes from the server HTML, and the products move on
 * scroll only where they may. Only a browser shows them.
 */
const categories = (
  JSON.parse(
    readFileSync(
      join(import.meta.dirname, 'fixtures/category-list.json'),
      'utf8'
    )
  ).body as {
    enabled: boolean
    verticalHomeUrl: string
    guides?: string[]
  }[]
).filter(({ enabled }) => enabled)
const TILES = '.home-banner .category-illustrated-grid__card'

// The German names are the longest (GOU-5949).
for (const [width, height, rows, host] of [
  [390, 844, 3, '127.0.0.1'],
  [960, 800, 2, '127.0.0.1'],
  [1239, 800, 1, '127.0.0.1'],
  [1440, 900, 1, '127.0.0.1'],
  [1440, 680, 1, '127.0.0.1'],
  [360, 800, 3, 'nudger.at'],
  [390, 844, 3, 'nudger.at'],
  [960, 800, 2, 'nudger.at'],
  [1440, 900, 1, 'nudger.at'],
] as const) {
  test.describe(`${host}, ${width} x ${height}`, () => {
    test.use({ viewport: { width, height } })

    test('the first screen holds every category and a whole search text', async ({
      page,
      baseURL,
    }) => {
      await page.goto(`http://${host}:${new URL(baseURL!).port}/`, {
        waitUntil: 'networkidle',
      })
      const tiles = await page.locator(TILES).evaluateAll(elements =>
        elements.map(element => {
          const {
            top,
            bottom,
            width: tileWidth,
          } = element.getBoundingClientRect()
          const label = element.querySelector(
            '.category-illustrated-grid__label'
          )!
          return {
            top: Math.round(top),
            bottom,
            tileWidth,
            cut: label.scrollWidth > label.clientWidth + 1,
          }
        })
      )
      expect(tiles).toHaveLength(categories.length)
      expect(new Set(tiles.map(({ top }) => top)).size).toBe(rows)
      for (const { bottom, tileWidth, cut } of tiles) {
        expect(bottom).toBeLessThanOrEqual(height)
        expect(cut).toBe(false)
        if (width >= 960) expect(tileWidth).toBeGreaterThanOrEqual(112)
      }

      // The products of the banner start after the lines of the text (GOU-5949).
      const gap = await page.locator('.home-banner').evaluate(banner => {
        const range = document.createRange()
        range.selectNodeContents(
          banner.querySelector('.vitrine-banner__subtitle')!
        )
        const end = Math.max(
          ...[...range.getClientRects()].map(({ right }) => right)
        )
        const television = banner.querySelector('.vitrine-banner__television')!
        return television.getClientRects()[0]
          ? television.getBoundingClientRect().left - end
          : null
      })
      if (width >= 960) expect(gap).toBeGreaterThan(8)
      else expect(gap).toBeNull()

      const input = page.locator('.home-banner input')
      const label = page.locator('.home-banner .v-field-label').last()
      expect(
        await label.evaluate(
          element => element.scrollWidth - element.clientWidth
        )
      ).toBeLessThanOrEqual(1)
      await input.focus()
      const room = await input.evaluate((element: HTMLInputElement) => {
        const { font, letterSpacing } = getComputedStyle(
          element,
          '::placeholder'
        )
        const { paddingLeft, paddingRight } = getComputedStyle(element)
        const context = document.createElement('canvas').getContext('2d')!
        Object.assign(context, { font, letterSpacing })
        return (
          element.clientWidth -
          parseFloat(paddingLeft) -
          parseFloat(paddingRight) -
          context.measureText(element.placeholder).width
        )
      })
      expect(room).toBeGreaterThanOrEqual(0)
    })
  })
}

test.describe('without script', () => {
  test.use({ javaScriptEnabled: false })

  test('the title, the links of the categories and the images are in the HTML', async ({
    page,
  }) => {
    await page.goto('/')
    await expect(page.locator('h1')).toHaveCount(1)
    await expect(page.locator('.home-banner h1')).toBeVisible()
    expect(
      (
        await page
          .locator(TILES)
          .evaluateAll(links => links.map(link => link.getAttribute('href')))
      ).sort()
    ).toEqual(
      categories
        .map(({ verticalHomeUrl }) => `/${verticalHomeUrl.replace(/^\//, '')}`)
        .sort()
    )
    // From 960 px on, the LCP element is one of them: never lazy, with its size.
    for (const image of await page.locator('.home-banner img').all()) {
      await expect(image).not.toHaveAttribute('loading', 'lazy')
      await expect(image).toHaveAttribute('width', /^\d+$/)
      await expect(image).toHaveAttribute('height', /^\d+$/)
    }
  })
})

test.describe('assistant and guides without script', () => {
  test.use({ javaScriptEnabled: false })

  // GOU-5947: the same guides as the former page (guide-render.spec.ts), under one block per category that has some.
  test('the buttons of the assistant and every guide are in the HTML', async ({
    page,
  }) => {
    await page.goto('/')
    await expect(
      page.locator('#home-assistant').getByRole('button')
    ).toHaveCount(categories.length)

    const guides = page.getByTestId('home-guides')
    const hrefs = (selector: string) =>
      guides
        .locator(selector)
        .evaluateAll(links => links.map(link => link.getAttribute('href')))
    const withGuides = categories.filter(({ guides = [] }) => guides.length)
    expect((await hrefs('li a')).sort()).toEqual(
      withGuides
        .flatMap(({ verticalHomeUrl, guides = [] }) =>
          guides.map(slug => `/${verticalHomeUrl}/${slug}`)
        )
        .sort()
    )
    expect((await hrefs('h3 a')).sort()).toEqual(
      withGuides.map(({ verticalHomeUrl }) => `/${verticalHomeUrl}`).sort()
    )
  })
})

// The page cuts what is wider than it: no scrollbar shows that a long name pushed its block out of the screen.
for (const width of [320, 375, 390, 960, 1240]) {
  test(`${width} px: the longest names of category fit in their block of guides`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 800 })
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await page.goto('/', { waitUntil: 'networkidle' })
    const names = [
      'Réfrigérateurs',
      'Geschirrspüler',
      'Waschmaschinen',
      'Weinkühlschränke',
    ]
    const faults = await page.getByTestId('home-guides').evaluate(
      (section, names) =>
        [...section.querySelectorAll('h3 a')].flatMap(link => {
          const block = link.closest('.vitrine-guides__block')!
          const product = block
            .querySelector('.vitrine-guides__object')!
            .getBoundingClientRect()
          return names.flatMap(name => {
            link.textContent = name
            const lines = link.getClientRects()
            const { left, right, top } = link.getBoundingClientRect()
            const panel = block
              .querySelector('.vitrine-guides__panel')!
              .getBoundingClientRect()
            return [
              lines.length > 1 && `${name} is cut`,
              right > product.left &&
                left < product.right &&
                top < product.bottom &&
                `${name} is under the product`,
              panel.right > block.getBoundingClientRect().right + 1 &&
                `${name} widens its block`,
            ].filter(Boolean)
          })
        }),
      names
    )
    expect(faults).toEqual([])
  })
}

test.describe('movement on scroll', () => {
  const washingMachine = '.vitrine-banner__washing-machine'
  const cooler = '.vitrine-questions__cooler'
  const movement = (selector: string) => {
    const { translate } = getComputedStyle(document.querySelector(selector)!)
    return translate === 'none' ? 0 : parseFloat(translate.split(' ')[1] ?? '0')
  }

  for (const { width, reducedMotion, moves } of [
    { width: 1440, reducedMotion: 'no-preference', moves: true },
    { width: 1440, reducedMotion: 'reduce', moves: false },
    { width: 390, reducedMotion: 'no-preference', moves: true },
    { width: 390, reducedMotion: 'reduce', moves: false },
  ] as const) {
    test(`${width} px, ${reducedMotion}: ${moves ? 'the products move' : 'nothing moves'}`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height: 844 })
      await page.emulateMedia({ reducedMotion })
      await page.goto('/', { waitUntil: 'networkidle' })
      // No product in the banner of a phone (GOU-5948).
      const product = width < 960 ? cooler : washingMachine
      const before = await page.evaluate(movement, product)
      await (width < 960
        ? page.locator(product).scrollIntoViewIfNeeded()
        : page.evaluate(() => window.scrollTo(0, 200)))
      if (moves) {
        await expect
          .poll(() => page.evaluate(movement, product))
          .toBeLessThan(before)
      } else {
        await page.waitForTimeout(300)
        expect([before, await page.evaluate(movement, product)]).toEqual([0, 0])
      }
    })
  }
})

for (const { width, count } of [
  { width: 390, count: 0 },
  { width: 959, count: 0 },
  { width: 960, count: 3 },
  { width: 1440, count: 3 },
]) {
  // GOU-5948: hidden under 960 px, they would still be downloaded without their `<picture>`.
  test(`${width} px: the banner asks for ${count} products`, async ({
    page,
  }) => {
    const requests: string[] = []
    page.on('request', request => requests.push(request.url()))
    await page.setViewportSize({ width, height: 844 })
    const response = await page.goto('/', { waitUntil: 'networkidle' })
    const { candidates, shown, elsewhere, preloads } = await page.evaluate(
      () => {
        const cluster = '.vitrine-banner__cluster'
        const sources = (selector: string) =>
          [...document.querySelectorAll<HTMLImageElement>(selector)].map(
            ({ currentSrc }) => currentSrc
          )
        return {
          candidates: [...document.querySelectorAll(`${cluster} source`)]
            .flatMap(source => source.getAttribute('srcset')!.split(','))
            .map(one => new URL(one.trim().split(' ')[0]!, location.href).href),
          shown: sources(`${cluster} img`).filter(src => /^http/.test(src)),
          // Another section may show the same product.
          elsewhere: sources(`img:not(${cluster} img)`),
          preloads: [
            ...document.querySelectorAll('link[rel="preload"][as="image"]'),
          ].map(link => link.outerHTML),
        }
      }
    )
    expect(candidates).toHaveLength(6)
    expect(shown).toHaveLength(count)
    if (count === 0) {
      expect(
        requests.filter(
          url => candidates.includes(url) && !elsewhere.includes(url)
        )
      ).toEqual([])
    }
    const preloaded = `${preloads.join()}${response!.headers().link ?? ''}`
    expect(
      candidates.filter(url => preloaded.includes(new URL(url).pathname))
    ).toEqual([])
  })
}

// Product in detail and three figures (GOU-5946). The product is the invented one of fixtures/product-home-featured.json.
const PRODUCT = '#home-essentials'
const FIGURES = '#home-promises'
const VALUES = `${PRODUCT} .vitrine-product__values`

test.describe('product and figures, without script', () => {
  test.use({ javaScriptEnabled: false })

  test('the values, the titles and the links are in the HTML, and the payload holds the shown fields only', async ({
    page,
  }) => {
    await page.goto('/')
    await expect(page.locator(`${VALUES} li`)).toHaveCount(6)
    await expect(page.locator(PRODUCT)).toContainText(/1\s067,88\s€/)
    expect(
      await page
        .locator(`${PRODUCT} a`)
        .evaluateAll(links => links.map(link => link.getAttribute('href')))
    ).toEqual(['/lave-linges/8447562034692-lave-linge-exemple'])
    expect(
      await page
        .locator(`${FIGURES} :is(h2, h3)`)
        .evaluateAll(titles => titles.map(({ tagName }) => tagName))
    ).toEqual(['H2', 'H3', 'H3', 'H3'])
    for (const image of await page
      .locator(`:is(${PRODUCT}, ${FIGURES}) img`)
      .all()) {
      await expect(image).toHaveAttribute('loading', 'lazy')
      await expect(image).toHaveAttribute('width', /^\d+$/)
      await expect(image).toHaveAttribute('height', /^\d+$/)
    }

    // Read back from the payload: each object holds the index of its values.
    const product = await page
      .locator('#__NUXT_DATA__')
      .evaluate(({ textContent }) => {
        const values = JSON.parse(textContent!) as Record<string, number>[]
        const entry = values.find(
          value => value && Object.hasOwn(value, 'home-featured-product')
        )!
        return Object.keys(values[entry['home-featured-product']!]!)
      })
    expect(product.sort()).toEqual(
      [
        ...['name', 'verticalId', 'path', 'image', 'checkedAt'],
        ...['score', 'level', 'betterThanPercent', 'firstOf'],
        ...['energyClass', 'waterPerCycle', 'price', 'warrantyYears'],
        'noiseDb',
      ].sort()
    )
  })

  for (const [host, origin] of [
    ['nudger.be', 'Comparateur indépendant, hébergé en Europe.'],
    ['nudger.at', 'Unabhängiges Vergleichsportal'],
  ] as const) {
    test(`${host} shows neither price nor count of the French market`, async ({
      page,
      baseURL,
    }) => {
      await page.goto(`http://${host}:${new URL(baseURL!).port}/`)
      await expect(page.locator(`${VALUES} li`)).toHaveCount(5)
      await expect(page.locator(PRODUCT)).not.toContainText('€')
      await expect(page.locator(FIGURES)).not.toContainText(
        /\d{2,} ?(M|produits|Produkte)/
      )
      await expect(page.locator(`${FIGURES} h3 strong`)).toHaveCount(0)
      await expect(page.locator(FIGURES)).toContainText(origin)
    })
  }
})

/**
 * Texts that the slanted edge of their panel cuts, that a product covers, or that leave the screen or their column (a
 * long German word).
 */
const readCutTexts = (page: Page) =>
  page.evaluate(async selector => {
    const cut: string[] = []
    for (const element of document.querySelectorAll(selector)) {
      element.scrollIntoView({ block: 'center', behavior: 'instant' })
      await new Promise(resolve =>
        requestAnimationFrame(() => requestAnimationFrame(resolve))
      )
      const rects: DOMRect[] = []
      const texts = document.createTreeWalker(element, NodeFilter.SHOW_TEXT)
      while (texts.nextNode()) {
        const text = texts.currentNode
        if (
          text.textContent?.trim() &&
          !text.parentElement?.closest('.d-sr-only')
        ) {
          const range = document.createRange()
          range.selectNodeContents(text)
          rects.push(...range.getClientRects())
        }
      }
      const column = element.closest('ul') ?? element
      const box = column.getBoundingClientRect()
      const end = box.right - parseFloat(getComputedStyle(column).paddingRight)
      for (const { left, right, top, bottom } of rects) {
        if (left < box.left - 1 || right > end + 1) {
          cut.push(`${element.textContent?.trim().slice(0, 40)} (too wide)`)
        }
        for (const [x, y] of [
          [left + 1, top + 1],
          [right - 1, top + 1],
          [left + 1, bottom - 1],
          [right - 1, bottom - 1],
        ] as const) {
          const hit = document.elementFromPoint(x, y)
          if (!hit || !(element.contains(hit) || hit.contains(element))) {
            cut.push(
              `${element.textContent?.trim().slice(0, 40)} (${hit?.className})`
            )
          }
        }
      }
    }
    return [...new Set(cut)]
  }, `${VALUES} li, ${PRODUCT} h2, ${PRODUCT} p, ${FIGURES} h3, ${FIGURES} p`)

for (const [host, width] of [
  ...[320, 390, 960, 1100, 1239, 1440, 1920].map(
    size => ['nudger.fr', size] as const
  ),
  ...[320, 390, 960, 1440].map(size => ['nudger.at', size] as const),
  ['nudger.be', 390],
] as const) {
  test(`${host}, ${width} px: no text of the product and the figures is cut nor touches the mint shape`, async ({
    page,
    baseURL,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.goto(
      host === 'nudger.fr' ? '/' : `http://${host}:${new URL(baseURL!).port}/`,
      { waitUntil: 'networkidle' }
    )
    expect(await readCutTexts(page)).toEqual([])

    // The tip of the shape reached the price in the mockup. Read at several places of the scroll: both may move.
    const room = await page.evaluate(
      async ([shapeSelector, valuesSelector]) => {
        const shape = document.querySelector(shapeSelector!)!
        const columns = [...document.querySelectorAll(valuesSelector!)]
        const start = shape.getBoundingClientRect().top + window.scrollY
        const rooms: number[] = []
        for (const place of [-700, -400, -100, 200, 400]) {
          window.scrollTo(0, start + place)
          await new Promise(resolve => setTimeout(resolve, 60))
          const box = shape.getBoundingClientRect()
          for (const column of columns) {
            const values = column.getBoundingClientRect()
            rooms.push(
              Math.max(
                values.top - box.bottom,
                values.left - box.right,
                box.left - values.right
              )
            )
          }
        }
        return Math.min(...rooms)
      },
      [`${PRODUCT} .vitrine-product__shape`, VALUES]
    )
    expect(room).toBeGreaterThanOrEqual(width < 960 ? 24 : 0)
  })
}

for (const [width, height] of [
  [390, 844],
  [1440, 1300],
  [2560, 1440],
] as const) {
  test(`${width} x ${height}: a product never moves over the text of its panel`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height })
    await page.goto('/', { waitUntil: 'networkidle' })
    const covered = await page.evaluate(async selector => {
      const found = new Set<string>()
      const section = document.querySelector(selector)!
      const { top, bottom } = section.getBoundingClientRect()
      for (let y = top - innerHeight; y < bottom; y += 50) {
        window.scrollTo(0, y)
        await new Promise(resolve =>
          requestAnimationFrame(() => requestAnimationFrame(resolve))
        )
        for (const image of section.querySelectorAll('img')) {
          const product = image.getBoundingClientRect()
          const texts = document.createTreeWalker(
            image.parentElement!,
            NodeFilter.SHOW_TEXT
          )
          while (texts.nextNode()) {
            const range = document.createRange()
            range.selectNodeContents(texts.currentNode)
            for (const text of range.getClientRects()) {
              // A line box starts about a fifth above its capitals and figures.
              const inkTop = text.top + text.height * 0.2
              if (
                text.width > 1 &&
                text.bottom > 0 &&
                text.top < innerHeight &&
                text.left < product.right &&
                text.right > product.left &&
                inkTop < product.bottom &&
                text.bottom > product.top
              ) {
                found.add(
                  `${texts.currentNode.textContent?.trim().slice(0, 30)}: ${Math.round(product.bottom - inkTop)} px`
                )
              }
            }
          }
        }
      }
      return [...found]
    }, FIGURES)
    expect(covered).toEqual([])
  })
}

test('the browser does not ask for the product again', async ({ page }) => {
  const calls: string[] = []
  page.on('request', request => {
    if (request.url().includes('/api/home/featured-product')) {
      calls.push(request.url())
    }
  })
  await page.goto('/', { waitUntil: 'networkidle' })
  expect(calls).toEqual([])
})

// GOU-5948: under 960 px, the image of the product enters the first screen where it is tall enough, and only there is it
// preloaded.
for (const { width, height, largest, preloaded } of [
  { width: 390, height: 844, largest: '.home-banner h1', preloaded: false },
  { width: 412, height: 915, largest: `${PRODUCT} img`, preloaded: true },
  { width: 768, height: 1024, largest: `${PRODUCT} img`, preloaded: true },
  { width: 1440, height: 900, largest: '.home-banner img', preloaded: false },
]) {
  test(`${width} x ${height}: the LCP element is ${largest}`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height })
    await page.goto('/', { waitUntil: 'networkidle' })
    const found = await page.evaluate(
      ([largestSelector, productSelector]) =>
        new Promise<[matches: boolean, preloaded: boolean]>(resolve => {
          new PerformanceObserver(list => {
            const { element } = list.getEntries().at(-1) as PerformanceEntry & {
              element: Element
            }
            const { currentSrc } = document.querySelector<HTMLImageElement>(
              productSelector!
            )!
            const [request] = performance.getEntriesByName(
              currentSrc
            ) as PerformanceResourceTiming[]
            resolve([
              element.matches(largestSelector!),
              request?.initiatorType === 'link',
            ])
          }).observe({ type: 'largest-contentful-paint', buffered: true })
        }),
      [largest, `${PRODUCT} img`]
    )
    expect(found).toEqual([true, preloaded])
  })
}

test('reduced motion: nothing moves in the product and the figures', async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  for (const width of [390, 1440]) {
    await page.setViewportSize({ width, height: 900 })
    await page.goto('/', { waitUntil: 'networkidle' })
    await page.locator(FIGURES).scrollIntoViewIfNeeded()
    expect(
      await page
        .locator(`:is(${PRODUCT}, ${FIGURES}) [data-parallax]`)
        .evaluateAll(elements =>
          elements.map(element => getComputedStyle(element).translate)
        )
    ).toEqual(Array(5).fill('none'))
  }
})

// Blog, questions and search (GOU-5948).
const QUESTIONS = '.vitrine-questions'
const COOLER = `${QUESTIONS}__cooler`

test.describe('blog and questions, without script', () => {
  test.use({ javaScriptEnabled: false })

  test('the articles and the answers are in the HTML, and no title level is skipped', async ({
    page,
  }) => {
    await page.goto('/')
    await expect(page.locator('#home-knowledge-blog li h3')).toHaveCount(3)
    await expect(
      page.locator('#home-knowledge-blog a').first()
    ).toHaveAttribute('href', '/blog')
    const questions = page.locator(`${QUESTIONS} details`)
    await expect(questions).toHaveCount(5)
    await expect(questions.first()).toContainText('mise en cache')
    // Native: the keyboard and the browser open it without script.
    await questions.first().locator('summary').press('Enter')
    await expect(questions.first().locator('p')).toBeVisible()
    const levels = await page
      .locator('main :is(h1, h2, h3, h4, h5, h6)')
      .evaluateAll(titles => titles.map(({ tagName }) => Number(tagName[1])))
    expect(
      levels.filter((level, index) => level > (levels[index - 1] ?? 0) + 1)
    ).toEqual([])
  })
})

// The title of an article is often drawn on its cover: a cut one shows half a word or half a number (GOU-5949).
for (const width of [360, 390, 768]) {
  test(`${width} px: the covers of the articles are whole`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.goto('/', { waitUntil: 'networkidle' })
    const ratios = await page
      .locator('#home-knowledge-blog li img')
      .evaluateAll(images =>
        images.map(image => {
          const box = image.getBoundingClientRect()
          const frame = image
            .closest('.vitrine-blog__media')!
            .getBoundingClientRect()
          const shown =
            Math.min(box.bottom, frame.bottom) - Math.max(box.top, frame.top)
          return Math.min(box.width, frame.width) / shown
        })
      )
    expect(ratios).toHaveLength(3)
    for (const ratio of ratios) expect(ratio).toBeCloseTo(16 / 9, 1)
  })
}

// The api in error gives no category (GOU-5949): the search keeps its room above the slanted edge.
test('390 px: without any category, the search stays clear of the next section', async ({
  page,
}) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/', { waitUntil: 'networkidle' })
  const room = await page.evaluate(() => {
    document.querySelector('.vitrine-banner__categories')!.remove()
    const bottomOf = (selector: string) =>
      document.querySelector(selector)!.getBoundingClientRect().bottom
    return bottomOf('.home-banner') - bottomOf('.home-banner form')
  })
  expect(room).toBeGreaterThanOrEqual(100)
})

test('nudger.be has no blog section, and the questions follow', async ({
  page,
  baseURL,
}) => {
  await page.goto(`http://nudger.be:${new URL(baseURL!).port}/`)
  await expect(page.locator('#home-knowledge-blog')).toHaveCount(0)
  await expect(page.locator(QUESTIONS)).toBeVisible()
})

for (const theme of ['light', 'dark']) {
  for (const width of [390, 960, 1440]) {
    test(`${width} px, ${theme}: every text of the page passes AA`, async ({
      page,
      context,
      baseURL,
    }) => {
      await context.addCookies([
        { name: THEME_COOKIE, value: theme, url: baseURL! },
      ])
      await page.emulateMedia({ reducedMotion: 'reduce' })
      await page.setViewportSize({ width, height: 900 })
      await page.goto('/', { waitUntil: 'networkidle' })
      await page.evaluate(() => {
        document
          .querySelectorAll('details')
          .forEach(details => (details.open = true))
      })
      const { failures, measured } = await readContrastFailures(page)
      expect(measured).toBeGreaterThan(100)
      expect(failures).toEqual([])
    })
  }
}

// Austria has guides and no blog (GOU-5949): the ground of the guides goes on under the slanted edge of the questions.
for (const width of [390, 960, 1440]) {
  test(`nudger.at, ${width} px: no gap between the guides and the questions`, async ({
    page,
    baseURL,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await page.goto(`http://nudger.at:${new URL(baseURL!).port}/`, {
      waitUntil: 'networkidle',
    })
    await expect(page.locator('#home-knowledge-blog')).toHaveCount(0)
    const gap = await page.evaluate(() => {
      const ground = document.querySelector('.vitrine-guides__backdrop')!
      const panel = document.querySelector('.vitrine-questions__panel')!
      // polygon(0px 0px, 100% <slant>, …): the lowest point of the upper edge.
      const [, slant] = getComputedStyle(panel).clipPath.match(
        /^polygon\([^,]+, 100% ([\d.]+)px/
      )!
      return (
        panel.getBoundingClientRect().top +
        Number(slant) -
        ground.getBoundingClientRect().bottom
      )
    })
    expect(gap).toBeLessThanOrEqual(0)
  })
}

for (const [width, height, host = '127.0.0.1'] of [
  [320, 640],
  [360, 740],
  [390, 844],
  [390, 844, 'nudger.at'],
  [960, 800],
  [960, 800, 'nudger.at'],
  [1100, 900],
  [1440, 680],
  [1440, 900],
  [2560, 1440],
] as const) {
  test(`${host}, ${width} x ${height}: the wine cooler covers no text nor link, footer included`, async ({
    page,
    baseURL,
  }) => {
    await page.setViewportSize({ width, height })
    await page.goto(`http://${host}:${new URL(baseURL!).port}/`, {
      waitUntil: 'networkidle',
    })
    const { covered, overhang } = await page.evaluate(
      async ([section, cooler]) => {
        const found = new Set<string>()
        const image = document.querySelector(cooler!)!
        const footer = document.querySelector('.main-footer')!
        const start = image.getBoundingClientRect().top + window.scrollY
        let deepest = 0
        for (let y = start - innerHeight; y < start + 400; y += 50) {
          window.scrollTo(0, y)
          await new Promise(resolve =>
            requestAnimationFrame(() => requestAnimationFrame(resolve))
          )
          const box = image.getBoundingClientRect()
          deepest = Math.max(
            deepest,
            box.bottom - footer.getBoundingClientRect().top
          )
          for (const element of document.querySelectorAll(
            `${section} :is(h2, h3, p, form, a, button), .main-footer :is(p, span, a, button)`
          )) {
            // A folded answer keeps its box.
            if (!element.checkVisibility()) continue
            const range = document.createRange()
            range.selectNodeContents(element)
            const isControl = element.matches('form, a, button')
            for (const rect of isControl
              ? [element.getBoundingClientRect()]
              : range.getClientRects()) {
              if (
                rect.width > 1 &&
                rect.left < box.right &&
                rect.right > box.left &&
                rect.top < box.bottom &&
                rect.bottom > box.top
              ) {
                found.add(
                  `${element.tagName} ${element.textContent?.trim().slice(0, 30)}`
                )
              }
            }
          }
        }
        return { covered: [...found], overhang: deepest }
      },
      [QUESTIONS, COOLER]
    )
    expect(covered).toEqual([])
    if (width < 960) {
      expect(overhang).toBeLessThanOrEqual(0)
      return
    }
    expect(overhang).toBeGreaterThan(20)
    // Drawn over the footer, and a click goes through it.
    const [through, drawn] = await page.evaluate(selector => {
      const image = document.querySelector<HTMLElement>(selector)!
      image.scrollIntoView({ block: 'center', behavior: 'instant' })
      const { left, width: size } = image.getBoundingClientRect()
      const { top } = document
        .querySelector('.main-footer')!
        .getBoundingClientRect()
      const hit = () => document.elementFromPoint(left + size / 2, top + 5)
      const under = hit() !== image
      image.style.pointerEvents = 'auto'
      return [under, hit() === image]
    }, COOLER)
    expect([through, drawn]).toEqual([true, true])
  })
}
