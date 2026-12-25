import { expect, test } from '@playwright/test'

/** The docs of the former method are withdrawn: their addresses lead to the method page (GOU-5254). */
const OLD_PATHS = ['', '/fr', '/en'].flatMap(locale =>
  ['', '/overview', '/methodology', '/data-sources'].map(
    page => `/docs${locale}/impact-score${page}`
  )
)

const EDITIONS = [
  ['nudger.fr', 'fr-FR'],
  ['nudger.at', 'de-AT'],
] as const

for (const [host, language] of EDITIONS) {
  const headers = {
    host,
    'x-forwarded-host': host,
    'x-forwarded-proto': 'https',
  }

  test(`${host} redirects the old docs to /impact-score`, async ({
    request,
  }) => {
    for (const path of OLD_PATHS) {
      const response = await request.get(path, { headers, maxRedirects: 0 })

      expect(response.status(), path).toBe(301)
      expect(response.headers().location, path).toBe('/impact-score')
    }
  })

  test(`${host}/impact-score has no documentation block`, async ({
    request,
  }) => {
    const response = await request.get('/impact-score', { headers })
    const html = await response.text()

    expect(response.status()).toBe(200)
    expect(html).toMatch(new RegExp(`<html[^>]* lang="${language}"`))
    expect(html).toContain('id="history"')
    expect(html).not.toMatch(/docs-cards|impact-score-docs|\/docs\//)
  })
}
