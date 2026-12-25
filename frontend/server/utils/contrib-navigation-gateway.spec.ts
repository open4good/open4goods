import { readFileSync } from 'node:fs'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { H3Event } from 'h3'

import { configureEditionHosts } from '~~/shared/utils/editions'
import { buildNavigationSignalCookie } from '~~/shared/utils/navigation-signal'
import {
  CONTRIB_GATEWAY_SCRIPT_PATH,
  sendContribNavigationGateway,
} from './contrib-navigation-gateway'

describe('sendContribNavigationGateway', () => {
  const run = async (host = 'nudger.fr') => {
    const headers: Record<string, string> = {}
    const res = {
      statusCode: 0,
      setHeader: (k: string, v: string) => {
        headers[k.toLowerCase()] = v
      },
      getHeader: (k: string) => headers[k.toLowerCase()],
      end: (b: string) => {
        res.body = b
      },
      body: '',
    }
    const url = '/contrib/secret-token-value?from=%2Fmcp%2Fclaude'
    const event = {
      path: url,
      node: { req: { url, headers: { host } }, res },
    } as unknown as H3Event
    await sendContribNavigationGateway(event)
    return { res, headers }
  }

  it('answers a 200 HTML page never cached, indexed nor referred', async () => {
    const { res, headers } = await run()

    expect(res.statusCode).toBe(200)
    expect(headers['content-type']).toBe('text/html; charset=utf-8')
    expect(headers['cache-control']).toBe('no-store')
    expect(headers['x-robots-tag']).toBe('noindex, nofollow')
    expect(headers['referrer-policy']).toBe('no-referrer')
    expect(headers['content-security-policy']).toContain("script-src 'self'")
    expect(headers['set-cookie']).toBeUndefined()
    expect(headers.location).toBeUndefined()
  })

  it('loads the static script and carries no inline script', async () => {
    const { res } = await run()

    expect(res.body).toContain(
      `<script src="${CONTRIB_GATEWAY_SCRIPT_PATH}"></script>`
    )
    expect(CONTRIB_GATEWAY_SCRIPT_PATH.startsWith('/')).toBe(true)
    // Case-insensitive: <SCRIPT> would run as well (CodeQL js/bad-tag-filter).
    expect(res.body.match(/<script\b[^>]*>/gi)).toEqual([
      `<script src="${CONTRIB_GATEWAY_SCRIPT_PATH}">`,
    ])
    expect(res.body).not.toMatch(/\son[a-z]+=/i)
  })

  it('echoes nothing from the request and links back to the site', async () => {
    const { res } = await run()

    expect(res.body).not.toContain('secret-token-value')
    expect(res.body).not.toContain('mcp')
    expect(res.body).toContain('<html lang="fr-FR">')
    expect(res.body).toContain('<noscript>')
    expect(res.body).toContain('id="contrib-gateway-fallback" hidden')
    expect(res.body).toContain('<a href="/">nudger.fr</a>')
  })

  it('speaks the language of the edition of the host', async () => {
    configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT')
    const { res } = await run('nudger.at')

    expect(res.body).toContain('<html lang="de-AT">')
    expect(res.body).toContain('Das Angebot des Händlers wird geöffnet.')
    expect(res.body).not.toMatch(/nudger\.fr|Votre|produit/)
  })

  it('names the site of the edition, with the French texts of nudger.fr', async () => {
    configureEditionHosts('nudger.fr=fr-FR,nudger.be=fr-BE')
    const french = (await run('nudger.fr')).res.body
    const belgian = (await run('nudger.be')).res.body

    expect(belgian).toContain('<html lang="fr-BE">')
    expect(belgian).not.toContain('nudger.fr')
    expect(
      belgian.replaceAll('nudger.be', 'nudger.fr').replace('fr-BE', 'fr-FR')
    ).toBe(french)
  })
})

describe('contrib-gateway.js', () => {
  const source = readFileSync(
    new URL(`../../app/public${CONTRIB_GATEWAY_SCRIPT_PATH}`, import.meta.url),
    'utf-8'
  )

  type Element = { hidden: boolean }

  const createBrowser = ({
    protocol = 'https:',
    cookiesEnabled = true,
    storageThrows = false,
    storage = new Map<string, string>(),
  } = {}) => {
    const cookieWrites: string[] = []
    let jar = ''
    const elements: Record<string, Element> = {
      'contrib-gateway-waiting': { hidden: false },
      'contrib-gateway-fallback': { hidden: true },
    }
    const document = {
      get cookie() {
        return jar
      },
      set cookie(value: string) {
        cookieWrites.push(value)
        if (cookiesEnabled) {
          jar = value.split(';')[0] ?? ''
        }
      },
      getElementById: (id: string) => elements[id] ?? null,
    }
    const sessionStorage = {
      getItem: (key: string) => storage.get(key) ?? null,
      setItem: (key: string, value: string) => {
        storage.set(key, value)
      },
      removeItem: (key: string) => {
        storage.delete(key)
      },
    }
    const window = {
      get sessionStorage() {
        if (storageThrows) {
          throw new DOMException('denied', 'SecurityError')
        }
        return sessionStorage
      },
    }
    const location = {
      protocol,
      pathname: '/contrib/tok',
      search: '?from=%2Fmcp%2Fclaude',
      replace: vi.fn(),
    }

    const load = () =>
      new Function('window', 'document', 'location', source)(
        window,
        document,
        location
      )

    const fallbackShown = () =>
      !elements['contrib-gateway-fallback']!.hidden &&
      elements['contrib-gateway-waiting']!.hidden

    return { load, location, cookieWrites, storage, fallbackShown }
  }

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it.each([
    ['https:', true],
    ['http:', false],
  ])(
    'writes the plugin cookie on %s and reloads the same URL once',
    (protocol, secure) => {
      const browser = createBrowser({ protocol })

      browser.load()

      expect(browser.cookieWrites).toEqual([
        buildNavigationSignalCookie(secure),
      ])
      expect(browser.location.replace).toHaveBeenCalledTimes(1)
      expect(browser.location.replace).toHaveBeenCalledWith(
        '/contrib/tok?from=%2Fmcp%2Fclaude'
      )
      expect(browser.fallbackShown()).toBe(false)
    }
  )

  it('shows the fallback without reloading when cookies are disabled', () => {
    const browser = createBrowser({ cookiesEnabled: false })

    browser.load()

    expect(browser.location.replace).not.toHaveBeenCalled()
    expect(browser.fallbackShown()).toBe(true)
  })

  it('stops after one reload that came back without the cookie, and retries on a manual reload', () => {
    const storage = new Map<string, string>()
    const first = createBrowser({ storage })
    first.load()
    expect(first.location.replace).toHaveBeenCalledTimes(1)

    // The server did not see the cookie and served the gateway again.
    const second = createBrowser({ storage })
    second.load()
    expect(second.location.replace).not.toHaveBeenCalled()
    expect(second.fallbackShown()).toBe(true)

    const manual = createBrowser({ storage })
    manual.load()
    expect(manual.location.replace).toHaveBeenCalledTimes(1)
  })

  it('ignores a stale reload marker', () => {
    const storage = new Map<string, string>()
    const nowSpy = vi.spyOn(Date, 'now').mockReturnValue(1_000_000)
    createBrowser({ storage }).load()

    nowSpy.mockReturnValue(1_000_000 + 60_000)
    const later = createBrowser({ storage })
    later.load()

    expect(later.location.replace).toHaveBeenCalledTimes(1)
  })

  it('never reloads when sessionStorage is unavailable', () => {
    const browser = createBrowser({ storageThrows: true })

    browser.load()

    expect(browser.location.replace).not.toHaveBeenCalled()
    expect(browser.fallbackShown()).toBe(true)
  })
})
