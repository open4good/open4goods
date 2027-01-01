import { expect, test, type Locator, type Page } from '@playwright/test'

/**
 * Assistant of the home page (GOU-5062): the page does not move on the way to the products, and the keyboard focus is
 * not lost after "Réessayer". A category is chosen with the keyboard too (GOU-5087). Two steps never show at once, one
 * above the other (GOU-5113). A step the visitor goes back to shows its title (GOU-5206). Only a browser shows them.
 */
const openAssistant = async (page: Page) => {
  await page.goto('/', { waitUntil: 'networkidle' })
  const assistant = page.locator('#home-assistant')
  await assistant.scrollIntoViewIfNeeded()
  const category = assistant.getByRole('button', { name: 'Téléviseurs' })
  await expect(category).toBeVisible()
  return { assistant, category, title: assistant.locator('h2').last() }
}

const openProducts = async (page: Page) => {
  const { assistant, category, title } = await openAssistant(page)
  await category.click()
  await expect(title).toHaveText('Budget')
  const next = assistant.getByRole('button', { name: 'Suivant' })
  while ((await title.textContent()) !== 'Nos propositions') {
    await next.click()
    await page.waitForTimeout(700)
  }
  await expect(
    assistant.locator('.nudge-step-recos .category-product-card-col').first()
  ).toBeVisible()
  return { assistant, title }
}

/** The whole title is on screen and nothing, such as the fixed bar, covers it. */
const isTitleShown = (title: Locator) =>
  title.evaluate(element => {
    const { left, top, bottom } = element.getBoundingClientRect()
    return [top + 1, bottom - 1].every(y =>
      element.contains(document.elementFromPoint(left + 5, y))
    )
  })

for (const viewport of [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]) {
  test.describe(`at ${viewport.width} px`, () => {
    test.use({ viewport })

    test('the page keeps still up to the products, even with a slow search', async ({
      page,
    }) => {
      // Every step in turn, and a slow search: up to 28 s on a loaded host.
      test.setTimeout(60000)
      await page.addInitScript(() => {
        const shifts: { time: number; value: number }[] = []
        Object.assign(window, { __shifts: shifts })
        new PerformanceObserver(list => {
          for (const entry of list.getEntries() as (PerformanceEntry & {
            value: number
            hadRecentInput: boolean
          })[]) {
            if (!entry.hadRecentInput) {
              shifts.push({ time: entry.startTime, value: entry.value })
            }
          }
        }).observe({ type: 'layout-shift', buffered: true })

        // Highest number of steps displayed in the same frame.
        Object.assign(window, { __maxSteps: 0 })
        const countSteps = () => {
          const shown = [
            ...document.querySelectorAll('#home-assistant .v-window-item'),
          ].filter(item => item.getClientRects().length > 0).length
          const state = window as unknown as { __maxSteps: number }
          state.__maxSteps = Math.max(state.__maxSteps, shown)
          requestAnimationFrame(countSteps)
        }
        requestAnimationFrame(countSteps)
      })
      const { assistant, category, title } = await openAssistant(page)
      await category.click()
      await expect(title).toHaveText('Budget')

      const next = assistant.getByRole('button', { name: 'Suivant' })
      while ((await title.textContent()) !== 'Neuf ou occasion ?') {
        await next.click()
        await page.waitForTimeout(700)
      }
      await assistant.getByRole('button', { name: 'Précédent' }).click()
      await expect(title).not.toHaveText('Neuf ou occasion ?')
      await page.waitForTimeout(700)
      await next.click()
      await expect(title).toHaveText('Neuf ou occasion ?')
      await page.waitForTimeout(700)

      // The answer comes long after the click, which excuses the shifts of the next 500 ms only.
      await page.route('**/api/products/cards', async route => {
        await new Promise(resolve => setTimeout(resolve, 1200))
        await route.continue()
      })
      const searched = page.waitForResponse('**/api/products/cards')
      await assistant
        .locator('.v-window-item--active .nudge-toggle-card')
        .first()
        .click()
      await next.click()
      await expect(title).toHaveText('Nos propositions')
      await searched
      await expect(
        assistant
          .locator('.nudge-step-recos .category-product-card-col')
          .first()
      ).toBeVisible()
      await page.waitForTimeout(700)

      // Session windows of the CLS: 1 s at most between two shifts, 5 s in all.
      const cls = await page.evaluate(() => {
        const { __shifts: shifts } = window as unknown as {
          __shifts: { time: number; value: number }[]
        }
        let worst = 0
        let sum = 0
        let start = -Infinity
        let last = -Infinity
        for (const { time, value } of shifts) {
          if (time - last > 1000 || time - start > 5000) {
            sum = 0
            start = time
          }
          sum += value
          last = time
          worst = Math.max(worst, sum)
        }
        return worst
      })
      expect(cls).toBeLessThanOrEqual(0.1)
      const maxSteps = await page.evaluate(
        () => (window as unknown as { __maxSteps: number }).__maxSteps
      )
      expect(maxSteps).toBe(1)
    })

    for (const key of ['Enter', 'Space']) {
      test(`${key} chooses the category`, async ({ page }) => {
        const { category, title } = await openAssistant(page)
        await category.focus()
        await expect(category).toBeFocused()
        await page.keyboard.press(key)
        await expect(title).toHaveText('Budget')
      })
    }

    test('the focus goes to the question after "Réessayer"', async ({
      page,
    }) => {
      // Down until the button shows: `$fetch` itself tries a failed GET again.
      let down = true
      await page.route('**/api/categories/tv', route =>
        down ? route.fulfill({ status: 503 }) : route.continue()
      )
      const { assistant, category, title } = await openAssistant(page)
      await category.click()

      const retry = assistant.getByRole('button', { name: 'Réessayer' })
      await expect(retry).toBeVisible()
      down = false
      await retry.focus()
      await page.keyboard.press('Enter')
      await expect(title).toHaveText('Budget')
      await expect(title).toBeFocused()
    })
  })
}

test.describe('back from the products', () => {
  const exits = [
    {
      name: '"Précédent"',
      button: (assistant: Locator) =>
        assistant.getByRole('button', { name: 'Précédent' }),
      question: 'Neuf ou occasion ?',
    },
    {
      name: 'the bubble of a step',
      button: (assistant: Locator) =>
        assistant.getByRole('button', { name: 'Neuf ou occasion ?' }),
      question: 'Neuf ou occasion ?',
    },
    {
      name: 'the bubble of the categories',
      button: (assistant: Locator) =>
        assistant.locator('.nudge-wizard__progress-bubble').first(),
      question: null,
    },
  ]

  for (const { name, button, question } of exits) {
    test(`${name} shows the title at 390 px`, async ({ page }) => {
      test.setTimeout(60000)
      await page.setViewportSize({ width: 390, height: 844 })
      const { assistant, title } = await openProducts(page)
      const exit = button(assistant)
      await exit.scrollIntoViewIfNeeded()
      expect(await isTitleShown(title)).toBe(false)

      await exit.click()
      if (question) {
        await expect(title).toHaveText(question)
      } else {
        await expect(
          assistant.getByRole('button', { name: 'Téléviseurs' })
        ).toBeAttached()
      }
      await expect.poll(() => isTitleShown(title)).toBe(true)
      // Still there once the heights have settled.
      await page.waitForTimeout(700)
      expect(await isTitleShown(title)).toBe(true)
    })
  }

  test('the scroll is not animated with reduced motion', async ({ page }) => {
    test.setTimeout(60000)
    await page.setViewportSize({ width: 390, height: 844 })
    await page.emulateMedia({ reducedMotion: 'reduce' })
    const { assistant, title } = await openProducts(page)
    const previous = assistant.getByRole('button', { name: 'Précédent' })
    await previous.scrollIntoViewIfNeeded()
    await page.evaluate(() => {
      const behaviors: unknown[] = []
      Object.assign(window, { __behaviors: behaviors })
      const scrollIntoView = Element.prototype.scrollIntoView
      Element.prototype.scrollIntoView = function (options) {
        behaviors.push((options as ScrollIntoViewOptions).behavior)
        scrollIntoView.call(this, options)
      }
    })
    // Clicked in the page: Playwright may scroll by itself.
    await previous.evaluate(element => (element as HTMLElement).click())
    await expect.poll(() => isTitleShown(title)).toBe(true)
    expect(
      await page.evaluate(
        () => (window as unknown as { __behaviors: unknown[] }).__behaviors
      )
    ).toEqual(['auto'])
  })

  test('the page keeps still at 1440 px when the title is on screen', async ({
    page,
  }) => {
    test.setTimeout(60000)
    await page.setViewportSize({ width: 1440, height: 900 })
    const { assistant, title } = await openProducts(page)
    await title.evaluate(element =>
      window.scrollBy(0, element.getBoundingClientRect().top - 80)
    )
    expect(await isTitleShown(title)).toBe(true)
    const before = await page.evaluate(() => window.scrollY)

    // Clicked in the page: Playwright would scroll to a button out of the screen.
    await assistant
      .getByRole('button', { name: 'Précédent' })
      .evaluate(element => (element as HTMLElement).click())
    await expect(title).toHaveText('Neuf ou occasion ?')
    await page.waitForTimeout(700)
    expect(await page.evaluate(() => window.scrollY)).toBe(before)
  })
})

/**
 * "Vitrine" home page (GOU-5947): the categories are buttons of the section, and the wizard comes at the click. The
 * suites above run on it too, from the same button.
 */
test.describe('"Vitrine" buttons', () => {
  test.beforeEach(() => {
    test.skip(
      test.info().project.name !== 'home-vitrine',
      'needs homeVitrineEnabled'
    )
  })

  /** Chunks asked for once the section is reached: the code of the wizard. */
  const onWizardCode = async (page: Page, answer: 'late' | 'cut') => {
    await page.route('**/_nuxt/*.js', async route => {
      await new Promise(resolve => setTimeout(resolve, 1200))
      await (answer === 'cut' ? route.abort() : route.continue())
    })
  }

  /** Top of the next section in the page, at every frame from 500 ms after the click. */
  const followNextSection = (page: Page) =>
    page.evaluate(() => {
      const tops = new Set<number>()
      Object.assign(window, { __tops: tops })
      const next = document.querySelector('[data-testid="home-guides"]')!
      const start = performance.now()
      const read = () => {
        if (performance.now() - start > 500) {
          tops.add(
            Math.round(next.getBoundingClientRect().top + window.scrollY)
          )
        }
        requestAnimationFrame(read)
      }
      requestAnimationFrame(read)
    })
  const readNextSection = (page: Page) =>
    page.evaluate(() => [
      ...(window as unknown as { __tops: Set<number> }).__tops,
    ])

  const reachSection = async (page: Page) => {
    const assistant = page.locator('#home-assistant')
    await assistant.scrollIntoViewIfNeeded()
    return {
      assistant,
      category: assistant.getByRole('button', { name: 'Téléviseurs' }),
      title: assistant.locator('h2').last(),
    }
  }

  /** Usage events, caught before they leave: the privacy guard turns the tracker off in an automated browser. */
  const catchEvents = (page: Page) =>
    page.evaluate(() => {
      const root = window as unknown as {
        __events: unknown[]
        useNuxtApp: () => {
          $config: { public: { plausible: { enabled: boolean } } }
          $plausible: unknown
        }
      }
      const app = root.useNuxtApp()
      root.__events = []
      app.$config.public.plausible.enabled = true
      app.$plausible = {
        trackEvent: (name: string, { props }: { props: unknown }) => {
          if (name.startsWith('assistant-')) root.__events.push([name, props])
        },
      }
    })
  const readEvents = (page: Page) =>
    page.evaluate(() => (window as unknown as { __events: unknown[] }).__events)

  for (const viewport of [
    { width: 390, height: 844 },
    { width: 1000, height: 800 },
    { width: 1440, height: 900 },
    { width: 1440, height: 680 },
  ]) {
    test(`at ${viewport.width} x ${viewport.height}, nothing moves under the section once the click is over`, async ({
      page,
    }) => {
      test.setTimeout(60000)
      await page.setViewportSize(viewport)
      await page.goto('/', { waitUntil: 'networkidle' })
      await catchEvents(page)
      const session = await page.context().newCDPSession(page)
      await session.send('Emulation.setCPUThrottlingRate', { rate: 4 })
      // Both answers come long after the click.
      await onWizardCode(page, 'late')
      await page.route('**/api/categories/tv', async route => {
        await new Promise(resolve => setTimeout(resolve, 1500))
        await route.continue()
      })

      const { assistant, category, title } = await reachSection(page)
      await expect(assistant.locator('.nudge-wizard')).toHaveCount(0)
      await category.click()
      await expect(category).toHaveCount(0)
      await followNextSection(page)
      const place = assistant.locator('.vitrine-assistant__place')
      await expect(place).toBeFocused()

      await expect(title).toHaveText('Budget', { timeout: 20000 })
      await expect(title).toBeFocused()
      expect(await isTitleShown(title)).toBe(true)
      await page.waitForTimeout(1000)
      expect(await readNextSection(page)).toHaveLength(1)
      const chosen = [
        ['assistant-start', 'category'],
        ['assistant-step', 'category'],
      ].map(([name, step]) => [
        name,
        { placement: 'home', step, vertical: 'tv' },
      ])
      expect(await readEvents(page)).toEqual(chosen)
    })
  }

  for (const exit of ['Précédent', 'bubble']) {
    test(`the way goes on, then back to the categories (${exit})`, async ({
      page,
    }) => {
      await page.goto('/', { waitUntil: 'networkidle' })
      await catchEvents(page)
      const { assistant, category, title } = await reachSection(page)
      await category.click()
      await expect(title).toHaveText('Budget')
      const event = (name: string, step: string, vertical = 'tv') => [
        name,
        { placement: 'home', step, vertical },
      ]
      const expected = [
        event('assistant-start', 'category'),
        event('assistant-step', 'category'),
      ]
      expect(await readEvents(page)).toEqual(expected)

      await assistant.getByRole('button', { name: 'Suivant' }).click()
      await expect(title).not.toHaveText('Budget')
      await assistant.getByRole('button', { name: 'Précédent' }).click()
      await expect(title).toHaveText('Budget')
      const sent = (await readEvents(page)) as [string, { step: string }][]
      expect(sent.map(([name]) => name)).toEqual([
        'assistant-start',
        'assistant-step',
        'assistant-step',
      ])
      expect(sent[2]![1].step).toMatch(/^group-/)

      await (
        exit === 'bubble'
          ? assistant.locator('.nudge-wizard__progress-bubble').first()
          : assistant.getByRole('button', { name: exit })
      ).click()
      await expect(category).toBeVisible()
      // It stays there: the category chosen at the start is not taken again.
      await page.waitForTimeout(700)
      await expect(category).toBeVisible()
      await category.click()
      await expect(title).toHaveText('Budget')
      // The same category again is the same way.
      expect(await readEvents(page)).toEqual(sent)
    })
  }

  for (const viewport of [
    { width: 390, height: 844 },
    { width: 1440, height: 900 },
  ]) {
    test(`at ${viewport.width} px, without the code of the wizard, the buttons come back, nothing moves under them and the next click tries again`, async ({
      page,
    }) => {
      const errors: string[] = []
      page.on('pageerror', error => errors.push(error.message))
      await page.setViewportSize(viewport)
      await page.goto('/', { waitUntil: 'networkidle' })
      await onWizardCode(page, 'cut')
      const { assistant, category, title } = await reachSection(page)
      await category.click()
      await followNextSection(page)

      const message = assistant.locator('.vitrine-assistant__status')
      await expect(message).toContainText("L'assistant ne s'est pas chargé")
      await expect(message.getByRole('link')).toHaveAttribute(
        'href',
        '/televiseurs'
      )
      await expect(category).toBeFocused()
      await expect(assistant.locator('.nudge-wizard')).toHaveCount(0)
      expect(errors).toEqual([])

      await page.unroute('**/_nuxt/*.js')
      await category.click()
      await expect(title).toHaveText('Budget')
      await expect(message).toBeEmpty()
      await page.waitForTimeout(500)
      expect(await readNextSection(page)).toHaveLength(1)
    })
  }

  test('a code that comes after the time limit opens nothing by itself', async ({
    page,
  }) => {
    await page.clock.install()
    await page.goto('/', { waitUntil: 'networkidle' })
    await catchEvents(page)
    let answer = () => {}
    const answered = new Promise<void>(resolve => (answer = resolve))
    await page.route('**/_nuxt/*.js', async route => {
      await answered
      await route.continue()
    })
    const { assistant, category, title } = await reachSection(page)
    await category.click()
    await expect(category).toHaveCount(0)
    const message = assistant.locator('.vitrine-assistant__status')
    await page.clock.runFor(9000)
    await expect(category).toHaveCount(0)
    await page.clock.runFor(1500)
    await expect(message).toContainText("L'assistant ne s'est pas chargé")

    answer()
    await page.waitForLoadState('networkidle')
    await page.clock.runFor(2000)
    await expect(category).toBeVisible()
    await expect(assistant.locator('.nudge-wizard')).toHaveCount(0)
    expect(await readEvents(page)).toEqual([])

    await category.click()
    await page.clock.runFor(1000)
    await expect(title).toHaveText('Budget')
    expect(await readEvents(page)).toHaveLength(2)
  })

  for (const late of ['code', 'questions'] as const) {
    test(`the page stays where the visitor scrolled to while the ${late} come`, async ({
      page,
    }) => {
      await page.setViewportSize({ width: 390, height: 844 })
      await page.goto('/', { waitUntil: 'networkidle' })
      if (late === 'code') {
        await onWizardCode(page, 'late')
      }
      await page.route('**/api/categories/tv', async route => {
        await new Promise(resolve => setTimeout(resolve, 1500))
        await route.continue()
      })
      const { assistant, category, title } = await reachSection(page)
      if (late === 'questions') {
        await page.waitForLoadState('networkidle')
      }
      await category.click()
      await page.waitForTimeout(700)
      await page.mouse.move(195, 400)
      await page.mouse.wheel(0, 1600)
      await page.waitForTimeout(300)
      const scrolled = await page.evaluate(() => window.scrollY)
      expect(await isTitleShown(title)).toBe(false)
      await expect(title).not.toHaveText('Budget')

      await expect(title).toHaveText('Budget', { timeout: 20000 })
      await expect(title).toBeFocused()
      await page.waitForTimeout(700)
      expect(await page.evaluate(() => window.scrollY)).toBe(scrolled)
    })
  }

  test('the code of the wizard waits for the section', async ({ page }) => {
    const scripts: string[] = []
    page.on('request', request => {
      if (request.resourceType() === 'script') scripts.push(request.url())
    })
    await page.goto('/', { waitUntil: 'networkidle' })
    const atLoad = scripts.length
    const { assistant } = await reachSection(page)
    await expect.poll(() => scripts.length).toBeGreaterThan(atLoad)
    await page.waitForLoadState('networkidle')
    await expect(assistant.locator('.nudge-wizard')).toHaveCount(0)
  })
})
