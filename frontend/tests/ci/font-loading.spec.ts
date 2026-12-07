import { expect, test } from '@playwright/test'

/**
 * One variable Hanken Grotesk file serves every weight (GOU-3881, docs/design/typographie.md,
 * choices 5 and 6). Before, only the Regular was loaded and every bold was faked by the browser.
 */
const VARIABLE_FONT = '/fonts/HankenGrotesk/HankenGrotesk-var-400-700.woff2'
const MAX_FONT_BYTES = 28 * 1024

test('the category page loads only the preloaded variable font, in real weights', async ({
  page,
}) => {
  const fonts: string[] = []
  page.on('request', request => {
    if (request.resourceType() === 'font')
      fonts.push(new URL(request.url()).pathname)
  })

  const response = await page.goto('/televiseurs', { waitUntil: 'networkidle' })
  expect(response?.status()).toBe(200)
  await expect(
    page.locator(`link[rel="preload"][as="font"][href="${VARIABLE_FONT}"]`)
  ).toHaveCount(1)

  const fontResponse = await page.request.get(VARIABLE_FONT)
  expect((await fontResponse.body()).byteLength).toBeLessThanOrEqual(
    MAX_FONT_BYTES
  )

  const weights = await page.evaluate(async () => {
    await document.fonts.ready
    const loaded = [...document.fonts]
      .filter(face => face.family.replaceAll('"', '') === 'Hanken Grotesk')
      .filter(face => face.style === 'normal' && face.status === 'loaded')
      .map(face => face.weight)
    return {
      loaded,
      h1: getComputedStyle(document.querySelector('h1')!).fontWeight,
      bold700: document.fonts.check('700 16px "Hanken Grotesk"'),
    }
  })

  expect([...new Set(fonts)]).toEqual([VARIABLE_FONT])
  expect(weights.loaded).toEqual(['400 700'])
  expect(weights.h1).toBe('700')
  expect(weights.bold700).toBe(true)
})
