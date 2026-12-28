import { createApp, eventHandler, setResponseHeader, toWebHandler } from 'h3'
import { describe, expect, it } from 'vitest'

import { FILTERS_COLLAPSED_COOKIE_NAME } from '~~/shared/constants/category-filters'

import {
  applyErrorCacheHeaders,
  applyHtmlCacheHeaders,
  PRIVATE_HTML_CACHE_CONTROL,
  resolveHtmlCacheHeaders,
} from './html-cache-control'
import type { HtmlCacheRequest } from './html-cache-control'

const settings = {
  sMaxAge: 600,
  staleWhileRevalidate: 3600,
  authCookieNames: ['access_token', 'refresh_token'],
  filtersCollapsedCookieName: 'category-page-filters-collapsed',
}

const anonymous: HtmlCacheRequest = {
  method: 'GET',
  statusCode: 200,
  cookies: {},
  setsCookie: false,
  pageOptOut: false,
  degraded: false,
}

describe('resolveHtmlCacheHeaders', () => {
  it('lets shared caches keep the page of an anonymous visitor', () => {
    expect(resolveHtmlCacheHeaders(anonymous, settings)).toEqual({
      cacheControl:
        'public, max-age=0, s-maxage=600, stale-while-revalidate=3600',
      cdnCacheControl: 'max-age=600, stale-while-revalidate=3600',
      vary: 'Host, X-Forwarded-Host, CF-Device-Type, User-Agent, Cookie',
    })
  })

  it('keeps cookies that do not change the render cacheable', () => {
    const headers = resolveHtmlCacheHeaders(
      {
        ...anonymous,
        cookies: {
          csrf_token: 'abc',
          'open4goods-preferred-theme': 'light',
          // Left in the browser by a feature removed from the site (GOU-5486).
          retired_feature: 'true',
        },
      },
      settings
    )
    expect(headers.cacheControl).toContain('public')
  })

  it.each([
    ['an access token', { cookies: { access_token: 'jwt' } }],
    ['a refresh token only', { cookies: { refresh_token: 'r' } }],
    ['the dark theme', { cookies: { 'open4goods-preferred-theme': 'dark' } }],
    [
      'collapsed category filters',
      { cookies: { 'category-page-filters-collapsed': 'true' } },
    ],
    ['a Set-Cookie in the response', { setsCookie: true }],
    ['a page opt-out', { pageOptOut: true }],
    ['a POST', { method: 'POST' }],
  ])('is private, no-store with %s', (_label, override) => {
    expect(
      resolveHtmlCacheHeaders({ ...anonymous, ...override }, settings)
    ).toEqual({ cacheControl: PRIVATE_HTML_CACHE_CONTROL })
  })

  it.each(['%22true%22', '%22false%22', 'false', 'True', ''])(
    'stays public with the legacy or default filters cookie %j',
    value => {
      expect(
        resolveHtmlCacheHeaders(
          {
            ...anonymous,
            cookies: { 'category-page-filters-collapsed': value },
          },
          settings
        ).cacheControl
      ).toContain('public')
    }
  )

  it('follows the cookie of the « Affiner votre choix » column', () => {
    const refineSettings = {
      ...settings,
      filtersCollapsedCookieName: FILTERS_COLLAPSED_COOKIE_NAME,
    }
    const cacheControl = (cookies: Record<string, string>) =>
      resolveHtmlCacheHeaders({ ...anonymous, cookies }, refineSettings)
        .cacheControl

    // A column collapsed before the new one existed opens again: its page is the ordinary one.
    expect(
      cacheControl({ 'category-page-filters-collapsed': 'true' })
    ).toContain('public')
    expect(
      cacheControl({ [refineSettings.filtersCollapsedCookieName]: 'true' })
    ).toBe(PRIVATE_HTML_CACHE_CONTROL)
    // The Cloudflare rule looks for this text in the cookies.
    expect(`${refineSettings.filtersCollapsedCookieName}=true`).toContain(
      'category-page-filters-collapsed=true'
    )
  })

  it('never lets an error page be cached', () => {
    expect(
      resolveHtmlCacheHeaders({ ...anonymous, statusCode: 404 }, settings)
    ).toEqual({ cacheControl: 'no-store' })
  })

  it('never lets a page degraded by a failed internal call be cached', () => {
    expect(
      resolveHtmlCacheHeaders({ ...anonymous, degraded: true }, settings)
    ).toEqual({ cacheControl: 'no-store' })
  })
})

const render = async (
  init: RequestInit = {},
  page: { headers?: Record<string, string>; setCookie?: boolean } = {}
) => {
  const app = createApp()
  app.use(
    eventHandler(event => {
      if (page.setCookie) {
        event.node.res.setHeader('set-cookie', 'x=1')
      }
      applyHtmlCacheHeaders(
        event,
        {
          statusCode: 200,
          headers: page.headers ?? {
            'content-type': 'text/html;charset=utf-8',
          },
        },
        settings
      )
      return '<html></html>'
    })
  )
  return toWebHandler(app)(new Request('http://localhost/fiche', init))
}

describe('applyHtmlCacheHeaders', () => {
  it('serves an anonymous product page as public, with no Set-Cookie', async () => {
    const response = await render()

    expect(response.headers.get('set-cookie')).toBeNull()
    expect(response.headers.get('cache-control')).toMatch(
      /^public, .*s-maxage=600/
    )
    expect(response.headers.get('cloudflare-cdn-cache-control')).toBe(
      'max-age=600, stale-while-revalidate=3600'
    )
  })

  it('serves a signed-in page as private, no-store', async () => {
    const response = await render({ headers: { cookie: 'access_token=jwt' } })

    expect(response.headers.get('cache-control')).toBe('private, no-store')
    expect(response.headers.get('cloudflare-cdn-cache-control')).toBeNull()
  })

  it('does not share a page that sets a cookie', async () => {
    const response = await render({}, { setCookie: true })

    expect(response.headers.get('cache-control')).toBe('private, no-store')
  })

  it('leaves non-HTML renders (payloads, islands) untouched', async () => {
    const response = await render(
      {},
      { headers: { 'content-type': 'application/json' } }
    )

    expect(response.headers.get('cache-control')).toBeNull()
  })
})

describe('applyErrorCacheHeaders', () => {
  // Same shape as the Nuxt error handler: it copies the headers of the internal
  // render (public, 200-style) over the response, then sends the HTML.
  const call = async (
    statusCode: number,
    contentType: string,
    cacheControl = 'public, max-age=0, s-maxage=600',
    path = '/x'
  ) => {
    const app = createApp({
      onBeforeResponse: event => applyErrorCacheHeaders(event),
    })
    app.use(
      eventHandler(event => {
        setResponseHeader(event, 'content-type', contentType)
        setResponseHeader(event, 'cache-control', cacheControl)
        setResponseHeader(event, 'cloudflare-cdn-cache-control', 'max-age=600')
        event.node.res.statusCode = statusCode
        return '<html></html>'
      })
    )
    return toWebHandler(app)(new Request(`http://localhost${path}`))
  }

  it.each([404, 500])('serves an HTML %i as no-store', async status => {
    const response = await call(status, 'text/html;charset=utf-8')

    expect(response.status).toBe(status)
    expect(response.headers.get('cache-control')).toBe('no-store')
    expect(response.headers.get('cloudflare-cdn-cache-control')).toBeNull()
  })

  it('keeps a stricter private, no-store', async () => {
    const response = await call(404, 'text/html', 'private, no-store')

    expect(response.headers.get('cache-control')).toBe('private, no-store')
  })

  it('serves the JSON 404 of a page route as no-store too', async () => {
    const response = await call(404, 'application/json')

    expect(response.headers.get('cache-control')).toBe('no-store')
  })

  it('leaves /api errors and successful pages untouched', async () => {
    const json = await call(
      404,
      'application/json',
      'public, max-age=60',
      '/api/products'
    )
    const ok = await call(200, 'text/html')

    expect(json.headers.get('cache-control')).toMatch(/^public/)
    expect(ok.headers.get('cache-control')).toMatch(/^public/)
  })
})
