import { expect, test, type Page } from '@playwright/test'

/**
 * Assistant of the home page (GOU-5062): the page does not move on the way to the products, and the keyboard focus is
 * not lost after "Réessayer". A category is chosen with the keyboard too (GOU-5087). Two steps never show at once, one
 * above the other (GOU-5113). Only a browser shows them.
 */
const openAssistant = async (page: Page) => {
  await page.goto('/', { waitUntil: 'networkidle' })
  const assistant = page.locator('#home-assistant')
  await assistant.scrollIntoViewIfNeeded()
  const category = assistant.getByRole('button', { name: 'Téléviseurs' })
  await expect(category).toBeVisible()
  return { assistant, category, title: assistant.locator('h2').last() }
}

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
