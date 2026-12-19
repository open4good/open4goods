import { lookup, reverse } from 'node:dns/promises'
import { isIP } from 'node:net'
import type { H3Event } from 'h3'

/**
 * Google crawlers allowed to follow /contrib/ to the merchant (GOU-4563):
 * Storebot-Google checks the headline offer link of the CSS. Overridden by
 * NUXT_AFFILIATION_VERIFIED_CRAWLERS (comma separated user-agent tokens);
 * an empty value closes /contrib/ to every crawler again.
 */
export const DEFAULT_VERIFIED_CRAWLERS = ['Storebot-Google']

/** Hosts of Google's crawlers and fetchers (reverse DNS), per Google's guide. */
const GOOGLE_CRAWLER_HOST = /\.(googlebot|google)\.com$/i

const POSITIVE_TTL_MS = 24 * 60 * 60 * 1000
const NEGATIVE_TTL_MS = 60 * 60 * 1000
const FAILURE_TTL_MS = 5 * 60 * 1000
const LOOKUP_TIMEOUT_MS = 2_000
const MAX_CACHED_IPS = 10_000
const MAX_LOOKUPS_IN_FLIGHT = 50

interface CrawlerIpCheck {
  /** Reverse DNS host when it is Google's and resolves back to the IP. */
  host?: string
  expiresAt: number
}

const cache = new Map<string, CrawlerIpCheck>()
const inFlight = new Map<string, Promise<string | undefined>>()

/** Test helper: forgets every cached verification. */
export const clearGoogleCrawlerCache = () => {
  cache.clear()
  inFlight.clear()
}

const withTimeout = <T>(promise: Promise<T>): Promise<T> =>
  new Promise((resolve, reject) => {
    const timer = setTimeout(
      () => reject(new Error('DNS lookup timed out')),
      LOOKUP_TIMEOUT_MS
    )
    promise.then(
      value => {
        clearTimeout(timer)
        resolve(value)
      },
      error => {
        clearTimeout(timer)
        reject(error)
      }
    )
  })

const normaliseIp = (ip: string): string => ip.trim().toLowerCase()

/**
 * Reverse DNS on a Google host, confirmed by the forward lookup of that host
 * (Google's "Verifying Googlebot and other Google crawlers"). The user agent
 * alone proves nothing: anyone can send it.
 */
const resolveGoogleHost = async (ip: string): Promise<CrawlerIpCheck> => {
  const now = Date.now()

  try {
    const hosts = await withTimeout(reverse(ip))
    for (const host of hosts) {
      if (!GOOGLE_CRAWLER_HOST.test(host)) {
        continue
      }
      const addresses = await withTimeout(lookup(host, { all: true }))
      if (addresses.some(({ address }) => normaliseIp(address) === ip)) {
        return { host, expiresAt: now + POSITIVE_TTL_MS }
      }
    }
    return { expiresAt: now + NEGATIVE_TTL_MS }
  } catch {
    // No PTR record, timeout or resolver failure: not verified, retried soon.
    return { expiresAt: now + FAILURE_TTL_MS }
  }
}

/**
 * Returns the verified Google host of the IP, or undefined. Results are cached
 * per IP (one day when verified, one hour when not, five minutes on failure).
 */
export const verifyGoogleCrawlerIp = async (
  rawIp: string | undefined
): Promise<string | undefined> => {
  if (!rawIp || !isIP(rawIp)) {
    return undefined
  }
  const ip = normaliseIp(rawIp)
  const cached = cache.get(ip)
  if (cached && cached.expiresAt > Date.now()) {
    return cached.host
  }

  const pending = inFlight.get(ip)
  if (pending) {
    return pending
  }

  const check = resolveGoogleHost(ip).then(result => {
    if (cache.size >= MAX_CACHED_IPS) {
      // Oldest entry first: Map keeps insertion order.
      const oldest = cache.keys().next().value
      if (oldest !== undefined) {
        cache.delete(oldest)
      }
    }
    cache.delete(ip)
    cache.set(ip, result)
    inFlight.delete(ip)
    return result.host
  })
  inFlight.set(ip, check)
  return check
}

/**
 * False when too many verifications run at once: an optional check (the
 * refusal log) is then skipped rather than queued behind a robot flood.
 */
export const hasCrawlerLookupCapacity = (): boolean =>
  inFlight.size < MAX_LOOKUPS_IN_FLIGHT

/** Crawler tokens of NUXT_AFFILIATION_VERIFIED_CRAWLERS (default Storebot-Google). */
export const resolveVerifiedCrawlers = (event?: H3Event): string[] => {
  const { affiliationVerifiedCrawlers: raw } = useRuntimeConfig(event) as {
    affiliationVerifiedCrawlers?: unknown
  }

  if (raw === undefined || raw === null) {
    return DEFAULT_VERIFIED_CRAWLERS
  }

  const tokens = Array.isArray(raw)
    ? raw
    : typeof raw === 'string'
      ? raw.split(',')
      : []

  return tokens
    .filter((token): token is string => typeof token === 'string')
    .map(token => token.trim())
    .filter(token => /^[A-Za-z0-9-]+$/.test(token))
}

const escapeRegExp = (value: string) =>
  value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

/**
 * The allowed crawler token named by the user agent, matched as a whole
 * product token: "Googlebot" does not match "Googlebot-Image/1.0".
 */
export const matchVerifiedCrawler = (
  userAgent: string | undefined,
  crawlers: string[]
): string | undefined => {
  if (!userAgent) {
    return undefined
  }

  return crawlers.find(token =>
    new RegExp(`(^|[\\s;(,])${escapeRegExp(token)}(/|;|\\)|,|\\s|$)`, 'i').test(
      userAgent
    )
  )
}
