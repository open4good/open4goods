import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test } from '@playwright/test'
import { THEME_COOKIE } from './page-matrix-checks'
import { readContrastFailures } from './text-contrast'

/**
 * Banner of the "Vitrine" home page (GOU-5944), `homeVitrineEnabled` on: the nine rated categories fit in the first
 * screen, the texts of the search are whole, the largest image comes from the server HTML, and the products move on
 * scroll only where they may. Only a browser shows them.
 */
const categories = (
  JSON.parse(
    readFileSync(
      join(import.meta.dirname, 'fixtures/category-list.json'),
      'utf8'
    )
  ).body as { enabled: boolean; verticalHomeUrl: string }[]
).filter(({ enabled }) => enabled)
const TILES = '.home-banner .category-illustrated-grid__card'

for (const { width, height, rows } of [
  { width: 390, height: 844, rows: 3 },
  { width: 960, height: 800, rows: 2 },
  { width: 1440, height: 900, rows: 1 },
  { width: 1440, height: 680, rows: 1 },
]) {
  test.describe(`${width} x ${height}`, () => {
    test.use({ viewport: { width, height } })

    test('the first screen holds every category and a whole search text', async ({
      page,
    }) => {
      await page.goto('/', { waitUntil: 'networkidle' })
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
    // The LCP element is one of them at every width: never lazy, with its size.
    for (const image of await page.locator('.home-banner img').all()) {
      await expect(image).not.toHaveAttribute('loading', 'lazy')
      await expect(image).toHaveAttribute('width', /^\d+$/)
      await expect(image).toHaveAttribute('height', /^\d+$/)
    }
  })
})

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
    expect(
      requests.filter(
        url => candidates.includes(url) && !elsewhere.includes(url)
      )
    ).toHaveLength(count)
    expect(preloads.join()).not.toContain('/homepage/vitrine/')
    expect(response!.headers().link ?? '').not.toContain('/homepage/vitrine/')
  })
}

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
    test(`${width} px, ${theme}: the texts of the blog and the questions pass AA`, async ({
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
      // Only these two sections, without the style of the others, and every answer open.
      await page.evaluate(selector => {
        document
          .querySelectorAll('.home-page > *')
          .forEach(section => section.matches(selector) || section.remove())
        document
          .querySelectorAll('details')
          .forEach(details => (details.open = true))
      }, `#home-knowledge-blog, ${QUESTIONS}`)
      const { failures, measured } = await readContrastFailures(page)
      expect(measured).toBeGreaterThan(20)
      expect(failures).toEqual([])
    })
  }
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
