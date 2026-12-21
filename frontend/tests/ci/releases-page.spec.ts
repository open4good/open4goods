import { readdirSync } from 'node:fs'
import { expect, test } from '@playwright/test'

// Highest `vX.Y.Z.md` of the folder the build copies: the committed notes, plus those `scripts/release-notes.mjs --all`
// writes when the build runs it (beta, prod; not the PR build, GOU-4821). The page must serve it in its HTML.
const latestVersion = readdirSync('app/public/reports/releases')
  .map(fileName => /^v(\d+)\.(\d+)\.(\d+)\.md$/.exec(fileName))
  .filter((match): match is RegExpExecArray => match !== null)
  .map(match => match.slice(1).map(Number))
  .sort((a, b) => b[0]! - a[0]! || b[1]! - a[1]! || b[2]! - a[2]!)
  .map(parts => `v${parts.join('.')}`)[0]

/** `/versions` is server-rendered (GOU-3480): latest release and delivery steps without JavaScript. */
test('/versions serves the latest release in its HTML and hydrates cleanly', async ({
  page,
  request,
}) => {
  const response = await request.get('/versions')
  expect(response.status()).toBe(200)
  const html = await response.text()
  expect(html).toContain(`id="release-latest-title"`)
  expect(html).toMatch(
    new RegExp(`release-latest-title"[^>]*>\\s*${latestVersion}\\s*<`)
  )
  expect(html).toContain('Comment on livre')
  expect(html).toContain('release-timeline__node')
  expect(html).toMatch(/<link[^>]+rel="canonical"[^>]+\/versions"/)

  const hydrationMessages: string[] = []
  page.on('console', message => {
    if (message.text().includes('Hydration')) {
      hydrationMessages.push(message.text())
    }
  })
  await page.goto('/versions')
  await expect(page.getByRole('tab').first()).toBeVisible()
  await page.waitForLoadState('networkidle')
  expect(hydrationMessages).toEqual([])
})
