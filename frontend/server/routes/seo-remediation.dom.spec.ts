import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import type { H3Event } from 'h3'

const runtimeConfig = vi.hoisted(() => ({
  current: {} as Record<string, unknown>,
}))

mockNuxtImport('useRuntimeConfig', () => () => runtimeConfig.current)

const sendRedirectMock = vi.hoisted(() => vi.fn())
const setHeaderMock = vi.hoisted(() => vi.fn())
const createErrorMock = vi.hoisted(() =>
  vi.fn((input: { statusCode: number; statusMessage: string }) => input)
)

vi.mock('h3', () => ({
  defineEventHandler: (fn: unknown) => fn,
  sendRedirect: sendRedirectMock,
  setHeader: setHeaderMock,
  createError: createErrorMock,
}))

const robotsEvent = (host: string) =>
  ({ node: { req: { headers: { host } } } }) as H3Event

describe('SEO remediation routes', () => {
  beforeEach(() => {
    vi.resetModules()
    vi.clearAllMocks()
    runtimeConfig.current = { affiliationVerifiedCrawlers: 'Storebot-Google' }
  })

  it('redirects the legacy product sitemap to the localized sitemap', async () => {
    const handler = (await import('./sitemap/product-pages.xml.get')).default
    const event = {} as Parameters<typeof handler>[0]

    await handler(event)

    expect(sendRedirectMock).toHaveBeenCalledWith(
      event,
      '/sitemap/fr/product-pages.xml',
      301
    )
  })

  // The blog RSS feed's own coverage moved to ./blog/rss.spec.ts once it stopped being a
  // 410 stub and started querying the `blog` Nuxt Content collection for real.

  it('exposes the canonical sitemap in robots.txt', async () => {
    const { configureEditionHosts, configureEditionStatuses } =
      await import('~~/shared/utils/editions')
    configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT')
    configureEditionStatuses('de-AT=live')
    const handler = (await import('./robots.txt.get')).default
    const event = robotsEvent('nudger.fr')

    const response = await handler(event)

    expect(setHeaderMock).toHaveBeenCalledWith(
      event,
      'Content-Type',
      'text/plain; charset=utf-8'
    )
    expect(response).toContain('Sitemap: https://nudger.fr/sitemap_index.xml')
    const german = await handler(robotsEvent('nudger.at'))
    expect(german).toContain('Sitemap: https://nudger.at/sitemap_index.xml')
    expect(german).not.toContain('nudger.fr')
  })

  it('announces no sitemap for a closed edition, and lets it be crawled', async () => {
    const { configureEditionHosts } = await import('~~/shared/utils/editions')
    configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT')
    const handler = (await import('./robots.txt.get')).default

    const german = await handler(robotsEvent('nudger.at'))

    expect(german).not.toContain('Sitemap:')
    // A crawler must read the page to see its noindex.
    expect(german).not.toMatch(/^Disallow: \/$/m)
  })

  it('blocks affiliation redirect URLs in robots.txt', async () => {
    const handler = (await import('./robots.txt.get')).default

    const response = await handler(robotsEvent('nudger.fr'))

    expect(response).toContain('Disallow: /contrib/')
  })

  // A crawler follows only the most specific group naming it (GOU-4563).
  const groups = (robots: string) =>
    Object.fromEntries(
      robots
        .split(/\n\n+/)
        .filter(block => block.startsWith('User-agent:'))
        .map(block => {
          const [agent = '', ...rules] = block.trim().split('\n')
          return [agent.replace('User-agent: ', ''), rules]
        })
    )

  it('opens /contrib/ to Storebot-Google only, with every other rule of *', async () => {
    const handler = (await import('./robots.txt.get')).default
    const robots = groups((await handler(robotsEvent('nudger.fr'))) as string)

    expect(Object.keys(robots)).toEqual(['*', 'Storebot-Google'])
    expect(robots['*']).toContain('Disallow: /contrib/')
    expect(robots['Storebot-Google']).not.toContain('Disallow: /contrib/')
    expect(robots['Storebot-Google']).toEqual(
      (robots['*'] ?? []).filter(rule => rule !== 'Disallow: /contrib/')
    )
  })

  it('closes the tracking pages of the edition of the host', async () => {
    const { configureEditionHosts } = await import('~~/shared/utils/editions')
    configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT')
    const handler = (await import('./robots.txt.get')).default

    expect(await handler(robotsEvent('nudger.fr'))).toContain(
      'Disallow: /questions/suivi/'
    )
    expect(await handler(robotsEvent('nudger.at'))).toContain(
      'Disallow: /fragen/verfolgen/'
    )
  })

  it('keeps /contrib/ closed to every crawler when none is verified', async () => {
    runtimeConfig.current = { affiliationVerifiedCrawlers: '' }
    const handler = (await import('./robots.txt.get')).default
    const robots = groups((await handler(robotsEvent('nudger.fr'))) as string)

    expect(Object.keys(robots)).toEqual(['*'])
  })
})
