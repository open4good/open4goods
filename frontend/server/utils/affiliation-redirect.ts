import { BlockList, isIP } from 'node:net'
import { isbot } from 'isbot'
import {
  createError,
  getCookie,
  getQuery,
  getRouterParam,
  send,
  setResponseHeader,
  setResponseStatus,
} from 'h3'
import type { H3Event } from 'h3'
import {
  useAffiliationService,
  type AffiliationRedirectHttpMethod,
  type AffiliationRedirectResponse,
  type ResolveAffiliationRedirectOptions,
} from '~~/shared/api-client/services/affiliation.services'
import { sanitizeAffiliationContentPath } from '~~/shared/utils/affiliation-content-path'
import { resolveEdition, type Edition } from '~~/shared/utils/editions'
import {
  NAVIGATION_SIGNAL_COOKIE_NAME,
  NAVIGATION_SIGNAL_COOKIE_VALUE,
} from '~~/shared/utils/navigation-signal'

import { resolveClientIp } from './client-ip'
import {
  hasCrawlerLookupCapacity,
  matchVerifiedCrawler,
  resolveCrawlerClientIp,
  resolveVerifiedCrawlers,
  verifyGoogleCrawlerIp,
} from './google-crawler'
import { extractBackendErrorDetails } from './log-backend-error'

const SUPPORTED_METHODS: AffiliationRedirectHttpMethod[] = ['GET', 'POST']

const resolveMethod = (event: H3Event): AffiliationRedirectHttpMethod => {
  const method = (event.node.req.method ?? 'GET').toUpperCase()

  if (SUPPORTED_METHODS.includes(method as AffiliationRedirectHttpMethod)) {
    return method as AffiliationRedirectHttpMethod
  }

  throw createError({
    statusCode: 405,
    statusMessage: 'Method Not Allowed',
  })
}

const normalizeUserAgent = (
  rawUserAgent: string | string[] | undefined
): string | undefined => {
  if (!rawUserAgent) {
    return undefined
  }

  return Array.isArray(rawUserAgent) ? rawUserAgent[0] : rawUserAgent
}

const MAX_ORIGIN_LENGTH = 200

const firstHeader = (
  value: string | string[] | undefined
): string | undefined => (Array.isArray(value) ? value[0] : value)

/**
 * Returns the path (no query, no fragment, max 200 chars) of the same-site
 * Referer, or undefined when absent, invalid or from another host.
 */
export const resolveAffiliationOrigin = (
  event: H3Event
): string | undefined => {
  const referer = firstHeader(event.node.req.headers.referer)
  const host = firstHeader(
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  )
    ?.split(',')[0]
    ?.trim()
    .toLowerCase()

  if (!referer || !host) {
    return undefined
  }

  try {
    const url = new URL(referer)
    if (url.host.toLowerCase() !== host || !url.pathname.startsWith('/')) {
      return undefined
    }
    return url.pathname.slice(0, MAX_ORIGIN_LENGTH)
  } catch {
    return undefined
  }
}

/**
 * Article (blog/guide) the visitor read before the product page, from the
 * `from` query set client-side (GOU-1829). Invalid values are ignored.
 */
export const resolveAffiliationContent = (
  event: H3Event
): string | undefined => {
  const raw = getQuery(event).from
  return (
    sanitizeAffiliationContentPath(Array.isArray(raw) ? raw[0] : raw) ??
    undefined
  )
}

const MAX_LOGGED_USER_AGENT_LENGTH = 80
const MAX_LOGGED_TOKEN_LENGTH = 6

/**
 * Parses the comma-separated extra user-agent patterns (case-insensitive substrings).
 */
const parseBlockedPatterns = (raw: unknown): string[] =>
  typeof raw === 'string'
    ? raw
        .split(',')
        .map(pattern => pattern.trim().toLowerCase())
        .filter(Boolean)
    : []

const isBlockedUserAgent = (event: H3Event, userAgent?: string): boolean => {
  if (!userAgent?.trim()) {
    return true
  }

  if (isbot(userAgent)) {
    return true
  }

  const config = useRuntimeConfig(event) as {
    affiliationBlockedUserAgents?: string
  }
  const lowered = userAgent.toLowerCase()

  return parseBlockedPatterns(config.affiliationBlockedUserAgents).some(
    pattern => lowered.includes(pattern)
  )
}

/**
 * Own hosts (GOU-2577): NUXT_AFFILIATION_BLOCKED_IPS, comma separated exact IPs
 * or CIDR prefixes, IPv4 and IPv6. Invalid entries are ignored.
 */
const isBlockedIp = (event: H3Event): boolean => {
  const { affiliationBlockedIps: raw } = useRuntimeConfig(event) as {
    affiliationBlockedIps?: unknown
  }
  const entries =
    typeof raw === 'string'
      ? raw
          .split(',')
          .map(entry => entry.trim())
          .filter(Boolean)
      : []

  if (!entries.length) {
    return false
  }

  const clientIp = resolveClientIp(event)
  const clientFamily = clientIp ? isIP(clientIp) : 0

  if (!clientIp || !clientFamily) {
    return false
  }

  const list = new BlockList()
  for (const entry of entries) {
    const [address = '', prefix] = entry.split('/')
    const family = isIP(address)
    if (!family) {
      continue
    }
    const type = family === 4 ? 'ipv4' : 'ipv6'
    const prefixLength = prefix === undefined ? undefined : Number(prefix)
    const maxPrefix = family === 4 ? 32 : 128

    if (prefixLength === undefined) {
      list.addAddress(address, type)
    } else if (
      Number.isInteger(prefixLength) &&
      prefixLength >= 0 &&
      prefixLength <= maxPrefix
    ) {
      list.addSubnet(address, prefixLength, type)
    }
  }

  return list.check(clientIp, clientFamily === 4 ? 'ipv4' : 'ipv6')
}

/** Also the `statusMessage` of the error: h3 drops every character that is not ASCII. */
export const MISSING_NAVIGATION_SIGNAL_MESSAGES: Record<Edition, string> = {
  'fr-FR': 'Ouvrez ce lien depuis la fiche produit sur nudger.fr',
  'de-AT': 'Dieser Link funktioniert nur von der Produktseite aus',
  'fr-BE': 'Ouvrez ce lien depuis la fiche produit sur nudger.be',
}

const NAVIGATION_SIGNAL_LOG_INTERVAL_MS = 60_000

const missingSignalLog = { lastLoggedAt: 0, refusedSinceLastLog: 0 }

/**
 * Kill switch (NUXT_AFFILIATION_REQUIRE_NAVIGATION_SIGNAL): only an explicit
 * false disables the check, so a missing or mistyped value keeps it on.
 */
const isNavigationSignalRequired = (event: H3Event): boolean => {
  const { affiliationRequireNavigationSignal: value } = useRuntimeConfig(
    event
  ) as { affiliationRequireNavigationSignal?: unknown }

  if (typeof value === 'string') {
    return !['false', '0', 'off', 'no'].includes(value.trim().toLowerCase())
  }

  return value !== false && value !== 0
}

/**
 * A real visitor follows /contrib/ links from a page of the site, which set
 * the navigation-signal cookie (GOU-1184). The Referer alone is not enough:
 * a proxy network forged `Referer: https://nudger.fr/` (GOU-1520).
 */
const hasNavigationSignal = (event: H3Event): boolean =>
  getCookie(event, NAVIGATION_SIGNAL_COOKIE_NAME) ===
  NAVIGATION_SIGNAL_COOKIE_VALUE

/** `from` channel of the links handed to AI assistants by the mcp-server (ADR 0022). */
const MCP_CHANNEL_PREFIX = '/mcp/'

/**
 * A link opened from an AI assistant usually reaches /contrib/ without the
 * navigation cookie: for a GET with a valid `from=/mcp/<client>`, the page
 * route answers the gateway page instead of the 403 (it writes the cookie
 * client-side and reloads the same URL once).
 */
const isNavigationGatewayEligible = (
  event: H3Event,
  method: AffiliationRedirectHttpMethod
): boolean =>
  method === 'GET' &&
  (resolveAffiliationContent(event)?.startsWith(MCP_CHANNEL_PREFIX) ?? false)

/**
 * True for the missing navigation signal refusal of an MCP link, which the
 * page route turns into the gateway page. Other callers keep the 403.
 */
export const isNavigationGatewayError = (error: unknown): boolean =>
  (error as { data?: { navigationGateway?: unknown } } | null)?.data
    ?.navigationGateway === true

/**
 * Aggregated warning: at most one line per interval with the refusal count
 * and one truncated sample, never the full token nor the client IP.
 */
const logMissingNavigationSignal = (token: string, userAgent?: string) => {
  missingSignalLog.refusedSinceLastLog += 1
  const now = Date.now()

  if (now - missingSignalLog.lastLoggedAt < NAVIGATION_SIGNAL_LOG_INTERVAL_MS) {
    return
  }

  console.warn(
    `Affiliation redirect refused without navigation signal: ${missingSignalLog.refusedSinceLastLog} request(s) since last report (sample user agent "${(userAgent ?? '').slice(0, MAX_LOGGED_USER_AGENT_LENGTH)}" token "${token.slice(0, MAX_LOGGED_TOKEN_LENGTH)}…")`
  )
  missingSignalLog.lastLoggedAt = now
  missingSignalLog.refusedSinceLastLog = 0
}

/**
 * Refuses the request with a 403. When the client IP belongs to a verified
 * Google crawler, whatever its user agent, a warning names the reason and the
 * agent (GOU-4563): the crawler Google uses to check the headline offer link
 * is confirmed nowhere, so a refused one must show in the logs. The check runs
 * after the answer and never delays it.
 */
const refuseContrib = (
  event: H3Event,
  reason: string,
  token: string,
  userAgent: string | undefined,
  statusMessage = 'Forbidden'
): never => {
  try {
    const clientIp = resolveCrawlerClientIp(event)

    if (clientIp && hasCrawlerLookupCapacity()) {
      void verifyGoogleCrawlerIp(clientIp).then(host => {
        if (host) {
          console.warn(
            `Affiliation redirect refused (${reason}) to a verified Google crawler (${host}), user agent "${(userAgent ?? '').slice(0, MAX_LOGGED_USER_AGENT_LENGTH)}" token "${token.slice(0, MAX_LOGGED_TOKEN_LENGTH)}…"`
          )
        }
      })
    }
  } catch {
    // The log is optional: it never turns the 403 into another error.
  }

  throw createError({ statusCode: 403, statusMessage })
}

const PLAIN_ERROR_BODIES: Record<number, string> = {
  400: 'Bad Request',
  403: 'Forbidden',
  404: 'Not Found',
  405: 'Method Not Allowed',
  410: 'Gone',
  429: 'Too Many Requests',
}

/**
 * Sends a short text/plain error: /contrib/** must never render an HTML page
 * (the Plausible script it carries would count robot visits).
 */
export const sendContribPlainError = (
  event: H3Event,
  error: unknown
): Promise<void> => {
  const { statusCode } = (error ?? {}) as { statusCode?: number }
  const status = statusCode && statusCode >= 400 ? statusCode : 500

  setResponseStatus(event, status)
  setResponseHeader(event, 'Content-Type', 'text/plain; charset=utf-8')
  setResponseHeader(event, 'X-Robots-Tag', 'noindex, nofollow')
  setResponseHeader(event, 'Cache-Control', 'no-store')

  // Short generic body: the upstream problem JSON (front-api) is not echoed.
  // Only the missing navigation signal gets an explanation for real visitors.
  const missingSignalMessage = Object.values(
    MISSING_NAVIGATION_SIGNAL_MESSAGES
  ).find(
    message => message === (error as { statusMessage?: string }).statusMessage
  )
  const body =
    status === 403 && missingSignalMessage
      ? `${missingSignalMessage}.`
      : (PLAIN_ERROR_BODIES[status] ?? 'Error')

  return send(event, body, 'text/plain; charset=utf-8')
}

const resolveBackendRedirect = async (
  edition: ReturnType<typeof resolveEdition>['edition'],
  options: ResolveAffiliationRedirectOptions
): Promise<AffiliationRedirectResponse> => {
  try {
    return await useAffiliationService(edition).resolveRedirect(options)
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    console.error(
      'Error resolving affiliation redirect',
      backendError.logMessage,
      backendError
    )

    throw createError({
      statusCode: backendError.statusCode,
      statusMessage: backendError.statusMessage,
      cause: error,
    })
  }
}

/**
 * Resolves an affiliation token while preserving the browser request context.
 */
export const resolveAffiliationRedirect = async (
  event: H3Event
): Promise<AffiliationRedirectResponse> => {
  const token = getRouterParam(event, 'token')

  if (!token) {
    throw createError({
      statusCode: 400,
      statusMessage: 'Affiliation token is required',
    })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)
  const userAgent = normalizeUserAgent(event.node.req.headers['user-agent'])
  const method = resolveMethod(event)

  if (isBlockedIp(event)) {
    console.warn(
      `Affiliation redirect refused for a blocked IP, token "${token.slice(0, MAX_LOGGED_TOKEN_LENGTH)}…"`
    )
    refuseContrib(event, 'blocked IP', token, userAgent)
  }

  // Storebot-Google (or another listed crawler) checks the merchant page of the
  // headline offer (GOU-4563). Only an IP verified as Google's passes: the
  // user agent alone is easy to forge.
  const crawler = matchVerifiedCrawler(
    userAgent,
    resolveVerifiedCrawlers(event)
  )
  const crawlerHost = crawler
    ? await verifyGoogleCrawlerIp(resolveCrawlerClientIp(event))
    : undefined

  if (crawler && crawlerHost) {
    // Not a click: no origin nor article, and front-api is told it is a crawler.
    return resolveBackendRedirect(edition, {
      token,
      method,
      crawler,
    })
  }

  if (isBlockedUserAgent(event, userAgent)) {
    console.warn(
      `Affiliation redirect refused for robot user agent "${(userAgent ?? '').slice(0, MAX_LOGGED_USER_AGENT_LENGTH)}" token "${token.slice(0, MAX_LOGGED_TOKEN_LENGTH)}…"`
    )
    refuseContrib(event, 'robot user agent', token, userAgent)
  }

  if (isNavigationSignalRequired(event) && !hasNavigationSignal(event)) {
    if (isNavigationGatewayEligible(event, method)) {
      // Not counted as a refusal: the gateway page comes back with the cookie.
      throw createError({
        statusCode: 403,
        statusMessage: MISSING_NAVIGATION_SIGNAL_MESSAGES[edition],
        data: { navigationGateway: true },
      })
    }

    logMissingNavigationSignal(token, userAgent)
    refuseContrib(
      event,
      'missing navigation signal',
      token,
      userAgent,
      MISSING_NAVIGATION_SIGNAL_MESSAGES[edition]
    )
  }

  return resolveBackendRedirect(edition, {
    token,
    method,
    origin: resolveAffiliationOrigin(event),
    content: resolveAffiliationContent(event),
  })
}
