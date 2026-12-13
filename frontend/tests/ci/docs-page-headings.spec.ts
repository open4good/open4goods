import { expect, test } from '@playwright/test'

/**
 * A docs page has a single <h1>, the title of its header, in the server HTML and in the browser:
 * the `# Title` that starts the Markdown is left out (GOU-3993). At desktop width, "Sur cette
 * page" lists the h2 and h3 of the page with a visible label and an anchor to the heading.
 */
const PAGES = [
  '/docs/impact-score/overview',
  '/docs/impact-score/methodology',
  '/docs/ui/nudger-card',
  '/docs/guides/product-embed',
]

const countH1 = (html: string) => (html.match(/<h1[\s>]/g) ?? []).length

for (const path of PAGES) {
  test(`${path} serves a single h1 in its server HTML`, async ({ request }) => {
    const response = await request.get(path)
    expect(response.status()).toBe(200)

    expect(countH1(await response.text())).toBe(1)
  })
}

for (const width of [390, 1440]) {
  test.describe(`${width} px screen`, () => {
    test.use({ viewport: { width, height: 900 } })

    for (const path of PAGES) {
      test(`${path} renders a single h1`, async ({ page }) => {
        const response = await page.goto(path)
        expect(response?.status()).toBe(200)
        await page.waitForLoadState('networkidle')

        await expect(page.locator('h1')).toHaveCount(1)
        // DA v1 (GOU-4203): the banner renders the title.
        await expect(page.locator('h1')).toHaveClass(/page-banner__title/)
      })
    }
  })
}

test.describe('1440 px table of contents', () => {
  test.use({ viewport: { width: 1440, height: 900 } })

  test('lists the h2 and h3 of the page with visible labels', async ({
    page,
  }) => {
    await page.goto('/docs/impact-score/methodology')
    await page.waitForLoadState('networkidle')

    const headings = await page
      .locator('.docs-page__content :is(h2, h3)[id]')
      .evaluateAll(elements =>
        elements.map(element => ({
          id: element.id,
          text: element.textContent?.trim() ?? '',
        }))
      )
    expect(headings.length).toBeGreaterThan(1)

    const entries = page.locator('.docs-page__toc .docs-page__toc-item')
    await expect(entries).toHaveCount(headings.length)

    for (const [index, heading] of headings.entries()) {
      const entry = entries.nth(index)
      await expect(entry).toBeVisible()
      await expect(entry).toHaveText(heading.text)
      await expect(entry).toHaveAttribute('href', `#${heading.id}`)
    }

    await entries.first().click()
    await expect(page).toHaveURL(new RegExp(`#${headings[0]!.id}$`))
  })
})
