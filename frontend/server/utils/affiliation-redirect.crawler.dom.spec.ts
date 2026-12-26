import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import type { H3Event } from 'h3'

import {
  MISSING_NAVIGATION_SIGNAL_MESSAGES,
  resolveAffiliationRedirect,
} from './affiliation-redirect'
import { clearGoogleCrawlerCache } from './google-crawler'

const reverseMock = vi.hoisted(() => vi.fn())
const resolve4Mock = vi.hoisted(() => vi.fn())
const resolve6Mock = vi.hoisted(() => vi.fn())
const resolveRedirectMock = vi.hoisted(() => vi.fn())

const runtimeConfig = vi.hoisted(() => ({
  current: {} as Record<string, unknown>,
}))

vi.mock('node:dns/promises', () => ({
  default: {
    reverse: reverseMock,
    resolve4: resolve4Mock,
    resolve6: resolve6Mock,
  },
  reverse: reverseMock,
  resolve4: resolve4Mock,
  resolve6: resolve6Mock,
}))

mockNuxtImport('useRuntimeConfig', () => () => runtimeConfig.current)

vi.mock('~~/shared/api-client/services/affiliation.services', () => ({
  useAffiliationService: () => ({ resolveRedirect: resolveRedirectMock }),
}))

const STOREBOT_UA =
  'Mozilla/5.0 (X11; Linux x86_64; Storebot-Google/1.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/79.0.3945.88 Safari/537.36'
const GOOGLEBOT_UA =
  'Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)'
const BROWSER_UA = 'Mozilla/5.0 (X11; Linux x86_64) Firefox/130.0'
const GOOGLE_IP = '66.249.66.1'
const GOOGLE_HOST = 'crawl-66-249-66-1.googlebot.com'
const OTHER_IP = '203.0.113.7'
const CLOUDFLARE_EDGE = '173.245.48.5'
const CLOUDFLARE_RANGES = ['173.245.48.0/20', '2400:cb00::/32']

interface Topology {
  /** Socket peer of the Node server. */
  peer?: string
  headers?: Record<string, string>
}

/**
 * Prod topology by default: Caddy on the loopback overwrites X-Real-Ip with its
 * own peer, here the client `ip`.
 */
const contribEvent = (
  userAgent: string,
  ip: string,
  { peer = '127.0.0.1', headers = { 'x-real-ip': ip } }: Topology = {}
) =>
  ({
    node: {
      req: {
        socket: { remoteAddress: peer },
        url: '/contrib/tok?from=%2Fblog%2Fx',
        method: 'GET',
        headers: {
          host: 'nudger.fr',
          referer: 'https://nudger.fr/fours/a',
          'user-agent': userAgent,
          ...headers,
        },
      },
    },
    path: '/contrib/tok?from=%2Fblog%2Fx',
    context: { params: { token: 'tok' } },
  }) as unknown as H3Event

/** Google's DNS: 66.249.66.1 <-> crawl-66-249-66-1.googlebot.com only. */
const mockDns = () => {
  reverseMock.mockImplementation(async (ip: string) => {
    if (ip === GOOGLE_IP) return [GOOGLE_HOST]
    throw Object.assign(new Error('ENOTFOUND'), { code: 'ENOTFOUND' })
  })
  resolve4Mock.mockImplementation(async (host: string) =>
    host === GOOGLE_HOST ? [GOOGLE_IP] : []
  )
  resolve6Mock.mockRejectedValue(
    Object.assign(new Error('ENODATA'), { code: 'ENODATA' })
  )
}

describe('resolveAffiliationRedirect for verified Google crawlers (GOU-4563)', () => {
  let warn: ReturnType<typeof vi.spyOn>

  beforeEach(() => {
    clearGoogleCrawlerCache()
    reverseMock.mockReset()
    resolve4Mock.mockReset()
    resolve6Mock.mockReset()
    resolveRedirectMock.mockReset()
    resolveRedirectMock.mockResolvedValue({
      statusCode: 302,
      location: 'https://merchant.example/p/1',
    })
    mockDns()
    runtimeConfig.current = {
      affiliationVerifiedCrawlers: 'Storebot-Google',
      affiliationCloudflareRanges: CLOUDFLARE_RANGES,
    }
    warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined)
  })

  afterEach(() => {
    warn.mockRestore()
  })

  it('redirects a verified Storebot-Google to the merchant, without cookie and not as a click', async () => {
    await expect(
      resolveAffiliationRedirect(contribEvent(STOREBOT_UA, GOOGLE_IP))
    ).resolves.toEqual({
      statusCode: 302,
      location: 'https://merchant.example/p/1',
    })

    // No origin nor article: nothing for the affiliation statistics.
    expect(resolveRedirectMock).toHaveBeenCalledWith({
      token: 'tok',
      method: 'GET',
      crawler: 'Storebot-Google',
    })
    expect(reverseMock).toHaveBeenCalledWith(GOOGLE_IP)
  })

  it('caches the verification per IP', async () => {
    await resolveAffiliationRedirect(contribEvent(STOREBOT_UA, GOOGLE_IP))
    await resolveAffiliationRedirect(contribEvent(STOREBOT_UA, GOOGLE_IP))

    expect(reverseMock).toHaveBeenCalledTimes(1)
    expect(resolve4Mock).toHaveBeenCalledTimes(1)
  })

  it('refuses the Storebot-Google user agent from an IP that is not Google', async () => {
    await expect(
      resolveAffiliationRedirect(contribEvent(STOREBOT_UA, OTHER_IP))
    ).rejects.toMatchObject({ statusCode: 403, statusMessage: 'Forbidden' })
    expect(resolveRedirectMock).not.toHaveBeenCalled()
  })

  it('refuses a Google host whose forward lookup gives another IP', async () => {
    reverseMock.mockResolvedValue(['spoof.googlebot.com'])
    resolve4Mock.mockResolvedValue(['198.51.100.1'])

    await expect(
      resolveAffiliationRedirect(contribEvent(STOREBOT_UA, OTHER_IP))
    ).rejects.toMatchObject({ statusCode: 403 })
    expect(resolveRedirectMock).not.toHaveBeenCalled()
  })

  it('refuses a reverse DNS outside Google even when it resolves back', async () => {
    reverseMock.mockResolvedValue(['googlebot.com.evil.example'])
    resolve4Mock.mockResolvedValue([OTHER_IP])

    await expect(
      resolveAffiliationRedirect(contribEvent(STOREBOT_UA, OTHER_IP))
    ).rejects.toMatchObject({ statusCode: 403 })
  })

  it('refuses Googlebot from a Google IP, as today, and logs the refusal', async () => {
    await expect(
      resolveAffiliationRedirect(contribEvent(GOOGLEBOT_UA, GOOGLE_IP))
    ).rejects.toMatchObject({ statusCode: 403, statusMessage: 'Forbidden' })
    expect(resolveRedirectMock).not.toHaveBeenCalled()

    await vi.waitFor(() =>
      expect(warn).toHaveBeenCalledWith(
        expect.stringContaining(
          `refused (robot user agent) to a verified Google crawler (${GOOGLE_HOST}), user agent "Mozilla/5.0 (compatible; Googlebot/2.1`
        )
      )
    )
  })

  it('logs a missing cookie refusal served to a Google IP with a browser agent', async () => {
    await expect(
      resolveAffiliationRedirect(contribEvent(BROWSER_UA, GOOGLE_IP))
    ).rejects.toMatchObject({
      statusCode: 403,
      statusMessage: MISSING_NAVIGATION_SIGNAL_MESSAGES['fr-FR'],
    })

    await vi.waitFor(() =>
      expect(warn).toHaveBeenCalledWith(
        expect.stringContaining(
          `refused (missing navigation signal) to a verified Google crawler (${GOOGLE_HOST})`
        )
      )
    )
  })

  it('keeps the browser without cookie unchanged and logs nothing about Google', async () => {
    await expect(
      resolveAffiliationRedirect(contribEvent(BROWSER_UA, OTHER_IP))
    ).rejects.toMatchObject({
      statusCode: 403,
      statusMessage: MISSING_NAVIGATION_SIGNAL_MESSAGES['fr-FR'],
    })
    await vi.waitFor(() => expect(reverseMock).toHaveBeenCalledWith(OTHER_IP))
    await new Promise(resolve => setTimeout(resolve, 0))

    expect(warn).not.toHaveBeenCalledWith(
      expect.stringContaining('verified Google crawler')
    )
    expect(resolveRedirectMock).not.toHaveBeenCalled()
  })

  it('opens /contrib/ to Googlebot only when the property lists it', async () => {
    runtimeConfig.current = {
      affiliationVerifiedCrawlers: 'Storebot-Google,Googlebot',
      affiliationCloudflareRanges: CLOUDFLARE_RANGES,
    }

    await expect(
      resolveAffiliationRedirect(contribEvent(GOOGLEBOT_UA, GOOGLE_IP))
    ).resolves.toMatchObject({ location: 'https://merchant.example/p/1' })
    expect(resolveRedirectMock).toHaveBeenCalledWith(
      expect.objectContaining({ crawler: 'Googlebot' })
    )
  })

  it('closes /contrib/ to every crawler when the property is empty', async () => {
    runtimeConfig.current = { affiliationVerifiedCrawlers: '' }

    await expect(
      resolveAffiliationRedirect(contribEvent(STOREBOT_UA, GOOGLE_IP))
    ).rejects.toMatchObject({ statusCode: 403 })
  })

  describe('client IP the robot check can trust', () => {
    const redirects = (event: H3Event) =>
      expect(resolveAffiliationRedirect(event)).resolves.toMatchObject({
        location: 'https://merchant.example/p/1',
      })
    const refused = (event: H3Event) =>
      expect(resolveAffiliationRedirect(event)).rejects.toMatchObject({
        statusCode: 403,
      })

    it('refuses a Google CF-Connecting-IP sent by a peer outside Cloudflare', async () => {
      await refused(
        contribEvent(STOREBOT_UA, GOOGLE_IP, {
          peer: OTHER_IP,
          headers: { 'cf-connecting-ip': GOOGLE_IP },
        })
      )
      expect(resolveRedirectMock).not.toHaveBeenCalled()
      expect(reverseMock).not.toHaveBeenCalledWith(GOOGLE_IP)
    })

    it('refuses a Google X-Forwarded-For, from any peer', async () => {
      await refused(
        contribEvent(STOREBOT_UA, GOOGLE_IP, {
          peer: OTHER_IP,
          headers: { 'x-forwarded-for': GOOGLE_IP },
        })
      )
      await refused(
        contribEvent(STOREBOT_UA, GOOGLE_IP, {
          peer: CLOUDFLARE_EDGE,
          headers: { 'x-forwarded-for': GOOGLE_IP },
        })
      )
      await refused(
        contribEvent(STOREBOT_UA, GOOGLE_IP, {
          headers: { 'x-forwarded-for': GOOGLE_IP },
        })
      )
      expect(resolveRedirectMock).not.toHaveBeenCalled()
    })

    it('trusts CF-Connecting-IP from a peer inside the Cloudflare ranges', async () => {
      await redirects(
        contribEvent(STOREBOT_UA, GOOGLE_IP, {
          peer: CLOUDFLARE_EDGE,
          headers: { 'cf-connecting-ip': GOOGLE_IP },
        })
      )
    })

    it('behind the loopback proxy: X-Real-Ip is the client, and CF-Connecting-IP counts only when X-Real-Ip is Cloudflare', async () => {
      // Prod, direct client (default topology).
      await redirects(contribEvent(STOREBOT_UA, GOOGLE_IP))
      // Prod, through Cloudflare.
      await redirects(
        contribEvent(STOREBOT_UA, GOOGLE_IP, {
          headers: {
            'x-real-ip': CLOUDFLARE_EDGE,
            'cf-connecting-ip': GOOGLE_IP,
          },
        })
      )
      // Prod, a client that reached Caddy directly and forges the header.
      await refused(
        contribEvent(STOREBOT_UA, OTHER_IP, {
          headers: {
            'x-real-ip': OTHER_IP,
            'cf-connecting-ip': GOOGLE_IP,
          },
        })
      )
    })

    it('fails closed when the proxy sent no X-Real-Ip', async () => {
      await refused(
        contribEvent(STOREBOT_UA, GOOGLE_IP, {
          headers: { 'cf-connecting-ip': GOOGLE_IP },
        })
      )
    })

    it('never believes CF-Connecting-IP when the ranges property is empty', async () => {
      runtimeConfig.current = {
        affiliationVerifiedCrawlers: 'Storebot-Google',
        affiliationCloudflareRanges: '',
      }
      await refused(
        contribEvent(STOREBOT_UA, GOOGLE_IP, {
          peer: CLOUDFLARE_EDGE,
          headers: { 'cf-connecting-ip': GOOGLE_IP },
        })
      )
    })
  })
})
