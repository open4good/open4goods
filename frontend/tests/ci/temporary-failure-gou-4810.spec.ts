import { expect, test } from '@playwright/test'

// TEMPORARY (GOU-4810): deliberate failure of the `build` job of frontend-pr.yml (Playwright on the build),
// removed by a later commit.
test('fails on purpose in the build job (GOU-4810)', async ({ page }) => {
  const response = await page.goto('/')
  expect(response?.status()).toBe(599)
})
