import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import type { H3Event } from 'h3'

import {
  MISSING_NAVIGATION_SIGNAL_MESSAGE,
  resolveAffiliationRedirect,
} from './affiliation-redirect'
import { clearGoogleCrawlerCache } from './google-crawler'

const reverseMock = vi.hoisted(() => vi.fn())
const lookupMock = vi.hoisted(() => vi.fn())
const resolveRedirectMock = vi.hoisted(() => vi.fn())

const runtimeConfig = vi.hoisted(() => ({
  current: {} as Record<string, unknown>,
}))

vi.mock('node:dns/promises', () => ({
  default: { reverse: reverseMock, lookup: lookupMock },
  reverse: reverseMock,
  lookup: lookupMock,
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

const contribEvent = (userAgent: string, ip: string) =>
  ({
    node: {
      req: {
        url: '/contrib/tok?from=%2Fblog%2Fx',
        method: 'GET',
        headers: {
          host: 'nudger.fr',
          referer: 'https://nudger.fr/fours/a',
          'user-agent': userAgent,
          'cf-connecting-ip': ip,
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
  lookupMock.mockImplementation(async (host: string) =>
    host === GOOGLE_HOST ? [{ address: GOOGLE_IP, family: 4 }] : []
  )
}

describe('resolveAffiliationRedirect for verified Google crawlers (GOU-4563)', () => {
  let warn: ReturnType<typeof vi.spyOn>

  beforeEach(() => {
    clearGoogleCrawlerCache()
    reverseMock.mockReset()
    lookupMock.mockReset()
    resolveRedirectMock.mockReset()
    resolveRedirectMock.mockResolvedValue({
      statusCode: 302,
      location: 'https://merchant.example/p/1',
    })
    mockDns()
    runtimeConfig.current = { affiliationVerifiedCrawlers: 'Storebot-Google' }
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
    expect(lookupMock).toHaveBeenCalledTimes(1)
  })

  it('refuses the Storebot-Google user agent from an IP that is not Google', async () => {
    await expect(
      resolveAffiliationRedirect(contribEvent(STOREBOT_UA, OTHER_IP))
    ).rejects.toMatchObject({ statusCode: 403, statusMessage: 'Forbidden' })
    expect(resolveRedirectMock).not.toHaveBeenCalled()
  })

  it('refuses a Google host whose forward lookup gives another IP', async () => {
    reverseMock.mockResolvedValue(['spoof.googlebot.com'])
    lookupMock.mockResolvedValue([{ address: '198.51.100.1', family: 4 }])

    await expect(
      resolveAffiliationRedirect(contribEvent(STOREBOT_UA, OTHER_IP))
    ).rejects.toMatchObject({ statusCode: 403 })
    expect(resolveRedirectMock).not.toHaveBeenCalled()
  })

  it('refuses a reverse DNS outside Google even when it resolves back', async () => {
    reverseMock.mockResolvedValue(['googlebot.com.evil.example'])
    lookupMock.mockResolvedValue([{ address: OTHER_IP, family: 4 }])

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
      statusMessage: MISSING_NAVIGATION_SIGNAL_MESSAGE,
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
      statusMessage: MISSING_NAVIGATION_SIGNAL_MESSAGE,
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
})
