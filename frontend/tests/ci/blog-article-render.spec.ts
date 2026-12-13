import { expect, test } from '@playwright/test'

/**
 * Blog byline on the production build (GOU-3254): the team signature is shown on the page and
 * declared as an Organization in the server-rendered microdata and JSON-LD, not as a Person.
 */
const ARTICLE_PATH = '/blog/classe-energetique-a-a-g-etiquette-ou-impact-score'
const TEAM_BYLINE = "l'équipe Nudger"

type JsonLdNode = Record<string, unknown>

test('the team byline is rendered and declared as an Organization', async ({
  page,
  request,
}) => {
  const response = await request.get(ARTICLE_PATH)
  expect(response.status()).toBe(200)
  const html = await response.text()

  const graph = [
    ...html.matchAll(
      /<script[^>]*type="application\/ld\+json"[^>]*>([\s\S]*?)<\/script>/g
    ),
  ].flatMap(match => {
    const data = JSON.parse(match[1] ?? 'null') as { '@graph'?: JsonLdNode[] }
    return data?.['@graph'] ?? []
  })
  const posting = graph.find(node => node['@type'] === 'BlogPosting')
  const authorId = (posting?.author as JsonLdNode | undefined)?.['@id']
  expect(authorId).toBeTruthy()
  const author = graph.find(node => node['@id'] === authorId)
  expect(author?.['@type']).toBe('Organization')

  await page.goto(ARTICLE_PATH)
  // DA v1 (GOU-4203): the byline opens the meta line of the banner, its microdata sits beside the banner.
  await expect(
    page.locator('.article-banner .page-banner__meta')
  ).toContainText(TEAM_BYLINE)
  const byline = page.locator('.article-banner [itemprop="author"]')
  await expect(byline).toHaveAttribute(
    'itemtype',
    'https://schema.org/Organization'
  )
  await expect(byline.locator('meta[itemprop="name"]')).toHaveAttribute(
    'content',
    TEAM_BYLINE
  )
})
