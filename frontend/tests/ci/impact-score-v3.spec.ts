import { expect, test } from '@playwright/test'
import { replayOnFreeze } from './chromium-freeze'
import { scrollThrough } from './scroll-through'
import { readContrastFailures } from './text-contrast'

/** ImpactScore version 3 (GOU-5826): `V3_STATUS` and `V3_CONFIG` of the stub, with invented values and weights. */
const APP_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const PRODUCT =
  '/lave-vaisselles/7333394156125-lave-vaisselle-electrolux-e62lc100s911572168'
const METHOD = '/lave-vaisselles/ecoscore'
// A spread of the catalogue: version 3 has fixed scales.
const CATALOGUE_SCALE = /sigma|quantile|percentile|écart[- ]type/i

test('the sentences of a product keep the reading width on a wide page', async ({
  page,
}) => {
  await page.setViewportSize({ width: 1536, height: 900 })
  await page.goto(`${APP_URL}${PRODUCT}`)
  const widths = await page
    .getByTestId('impact-why')
    .locator('p:visible')
    .evaluateAll(texts => texts.map(text => text.clientWidth))
  expect(widths.length).toBeGreaterThan(5)
  expect(Math.max(...widths)).toBeLessThanOrEqual(600)
})

test.describe('server HTML', () => {
  test.use({ javaScriptEnabled: false })

  test('a product explains its score, criterion by criterion', async ({
    page,
  }) => {
    await page.goto(`${APP_URL}${PRODUCT}`)
    const why = page.getByTestId('impact-why')
    await expect(why).toContainText(
      /7 critères connus sur 8 · note possible entre 11 et 13/
    )
    await expect(why).toContainText('1,21 point sur 3,03')
    await expect(why).toContainText('0 an vaut 0/20, 5 ans ou plus valent')
    await expect(why).toContainText('une valeur basse de la catégorie')
    await expect(why).toContainText('Sans objet pour ce produit')
    await expect(
      why.getByRole('link', { name: 'Refaire le calcul' })
    ).toHaveAttribute('download', /.*/)
    expect(await page.locator('#impact').innerText()).not.toMatch(
      CATALOGUE_SCALE
    )
  })

  test('the method page gives the fixed scales', async ({ page }) => {
    await page.goto(`${APP_URL}${METHOD}`)
    const method = page.locator('[data-test="method-criteria"]')
    await expect(method).toContainText('0 an vaut 0/20, 5 ans ou plus valent')
    expect(await method.innerText()).not.toMatch(CATALOGUE_SCALE)
    // Above the table of weights, then in the method: the limits are those of the category.
    await expect(page.getByText(/s'il en a au moins 3\./)).toHaveCount(2)
  })
})

for (const theme of ['light', 'dark'] as const) {
  test(`phone: keyboard, width and contrast, ${theme}`, async ({
    page: firstPage,
  }) => {
    await replayOnFreeze(firstPage, async ({ page, context }) => {
      await context.addCookies([
        { name: 'open4goods-preferred-theme', value: theme, url: APP_URL },
      ])
      await page.setViewportSize({ width: 390, height: 844 })
      await page.emulateMedia({ colorScheme: theme, reducedMotion: 'reduce' })
      await page.goto(`${APP_URL}${PRODUCT}`)
      await scrollThrough(page)

      const reason = page.getByTestId('impact-why').locator('details').first()
      await reason.locator('summary').focus()
      await page.keyboard.press('Enter')
      await expect(reason).toHaveAttribute('open', '')
      await expect(reason).toContainText('Raison inventée')

      const { failures, measured } = await readContrastFailures(page, '#impact')
      expect(failures).toEqual([])
      expect(measured).toBeGreaterThan(50)

      // The open card fits in its table: nothing scrolls sideways.
      const table = page.locator('.impact-details')
      await table
        .locator('.impact-details__label', { hasText: 'Garantie' })
        .first()
        .getByRole('button')
        .first()
        .click()
      await expect(table).toContainText('0 an vaut 0/20')
      await expect(table).toContainText('Compte pour 15% de la note totale')
      expect(
        await table
          .locator('.v-table__wrapper')
          .evaluate(element => element.scrollWidth - element.clientWidth)
      ).toBeLessThanOrEqual(0)
      const scale = await readContrastFailures(page, '.impact-subscore-scale')
      expect(scale.failures).toEqual([])
      expect(scale.measured).toBeGreaterThan(0)
      expect(
        await page.evaluate(
          () =>
            document.documentElement.scrollWidth -
            document.documentElement.clientWidth
        )
      ).toBeLessThanOrEqual(0)
    })
  })
}
