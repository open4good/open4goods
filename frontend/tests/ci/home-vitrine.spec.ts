import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test } from '@playwright/test'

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
  ).body as {
    enabled: boolean
    verticalHomeUrl: string
    guides?: string[]
  }[]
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
  const product = '.home-banner [data-parallax-drift]'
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
      const before = await page.evaluate(movement, product)
      await page.evaluate(() => window.scrollTo(0, 200))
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
