import { expect, test, type APIRequestContext } from '@playwright/test'

/**
 * Host map read by the running server (ADR 0025, GOU-4379): NUXT_PUBLIC_EDITION_HOSTS of playwright.ci.config.ts,
 * which the build does not know.
 */
const get = (request: APIRequestContext, host: string, path: string) =>
  request.get(path, {
    headers: {
      host,
      'x-forwarded-host': host,
      'x-forwarded-proto': 'https',
    },
    maxRedirects: 0,
  })

for (const host of ['nudger.fr', 'beta.nudger.fr', 'unknown.example']) {
  test(`${host} is served in French, without redirect`, async ({ request }) => {
    const response = await get(request, host, '/')

    expect(response.status()).toBe(200)
    expect(await response.text()).toMatch(/<html[^>]* lang="fr"/)
  })
}

test('a host added at run time gets its edition', async ({ request }) => {
  const response = await get(request, 'nudger.at', '/')

  expect(response.status()).toBe(200)
  expect(await response.text()).toMatch(/<html[^>]* lang="de"/)
})

test('a text missing in the language of the edition is not served in French', async ({
  request,
}) => {
  const path = '/api/pages/webpages:default:legal-notice:WebHome'
  const french = await get(request, 'nudger.fr', path)
  const german = await get(request, 'nudger.at', path)

  expect(await french.text()).toContain('Présentation du site')
  expect(await german.text()).not.toContain('Présentation du site')
})
