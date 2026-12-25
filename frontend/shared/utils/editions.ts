/**
 * Editions of the site (ADR 0025): one market and one language, named by a BCP 47 tag. Closed list, same as `Edition`
 * in front-api. The hosts are not here: they are configuration (`runtimeConfig.public.editionHosts`).
 */
export const EDITIONS = {
  'fr-FR': { language: 'fr', currency: 'EUR' },
  'de-AT': { language: 'de', currency: 'EUR' },
  'fr-BE': { language: 'fr', currency: 'EUR' },
} as const

export type Edition = keyof typeof EDITIONS
export type EditionLanguage = (typeof EDITIONS)[Edition]['language']
export type EditionCurrency = (typeof EDITIONS)[Edition]['currency']

/** Edition of an unknown host: a routing default, never a fallback for a missing text. */
export const DEFAULT_EDITION = 'fr-FR' satisfies Edition

export interface EditionHost {
  host: string
  edition: Edition
}

/** Subset of `runtimeConfig.public.i18n` that `@nuxtjs/i18n` reads to choose the locale of a request. */
export interface I18nEditionConfig {
  defaultLocale?: string
  domainLocales?: Record<string, { domain?: string }>
}

export interface ResolveEditionOptions {
  /** Whether an unknown host is logged, once per host. Defaults to `true`, to surface misconfigurations. */
  logUnknownHost?: boolean
  /** Defaults to the global console. */
  logger?: Pick<Console, 'warn'>
  /** Prefix of the warning message. */
  logPrefix?: string
}

export interface EditionResolution {
  edition: Edition
  hostname: string | null
  matched: boolean
}

/** Bound of the hosts already logged: the `Host` header is free text. */
const MAX_LOGGED_HOSTS = 100

/** `live`: indexable page by page. `noindex`: served, never indexable, and no other edition links to it. */
export type EditionStatus = 'live' | 'noindex'

const EDITION_STATUSES: readonly string[] = ['live', 'noindex']

let editionByHost: ReadonlyMap<string, Edition> = new Map()
let statusByEdition: ReadonlyMap<Edition, EditionStatus> = new Map()
const loggedHosts = new Set<string>()

export const isEdition = (value: unknown): value is Edition =>
  typeof value === 'string' && Object.hasOwn(EDITIONS, value)

export const getEditionLanguage = (edition: Edition): EditionLanguage =>
  EDITIONS[edition].language

/** ISO 4217 currency of the market: every price of the edition is in it (ADR 0025). */
export const getEditionCurrency = (edition: Edition): EditionCurrency =>
  EDITIONS[edition].currency

export const normalizeHost = (
  rawHost: string | string[] | undefined | null
): string | null => {
  const hostValue = Array.isArray(rawHost) ? rawHost[0] : rawHost
  const hostname = hostValue?.split(',')[0]?.trim().split(':')[0]

  return hostname?.toLowerCase() || null
}

/**
 * Reads `host=edition` pairs separated by commas, e.g. `nudger.fr=fr-FR,localhost=fr-FR`. The first host of an edition
 * is its main domain. A wrong pair throws: a typo must stop the start, not serve another edition.
 */
export const parseEditionHosts = (value: string): EditionHost[] =>
  value
    .split(',')
    .map(pair => pair.trim())
    .filter(Boolean)
    .map(pair => {
      const [rawHost, edition, ...rest] = pair
        .split('=')
        .map(part => part.trim())
      const host = normalizeHost(rawHost)

      if (!host || !isEdition(edition) || rest.length > 0) {
        throw new Error(
          `Invalid edition host "${pair}": expected <host>=<${Object.keys(EDITIONS).join('|')}>`
        )
      }

      return { host, edition }
    })

/** Sets the host map of this process or browser tab, called once at start by the `edition-hosts` plugins. */
export const configureEditionHosts = (value: string): void => {
  editionByHost = new Map(
    parseEditionHosts(value).map(({ host, edition }) => [host, edition])
  )
  loggedHosts.clear()
}

/**
 * Reads `edition=status` pairs separated by commas, e.g. `de-AT=live`. A wrong pair throws: a typo must stop the start,
 * not close or open an edition.
 */
export const parseEditionStatuses = (
  value: string
): [Edition, EditionStatus][] =>
  value
    .split(',')
    .map(pair => pair.trim())
    .filter(Boolean)
    .map(pair => {
      const [edition, status, ...rest] = pair
        .split('=')
        .map(part => part.trim())

      if (
        !isEdition(edition) ||
        !EDITION_STATUSES.includes(status ?? '') ||
        rest.length > 0
      ) {
        throw new Error(
          `Invalid edition status "${pair}": expected <${Object.keys(EDITIONS).join('|')}>=<${EDITION_STATUSES.join('|')}>`
        )
      }

      return [edition, status as EditionStatus]
    })

/** Sets the statuses of this process or browser tab, called with {@link configureEditionHosts}. */
export const configureEditionStatuses = (value: string): void => {
  statusByEdition = new Map(parseEditionStatuses(value))
}

/** Whether the pages of an edition may be indexed. Only the default edition is open without a setting. */
export const isEditionLive = (edition: Edition): boolean =>
  (statusByEdition.get(edition) ??
    (edition === DEFAULT_EDITION ? 'live' : 'noindex')) === 'live'

/** Main domain of an edition: its first host in the map. `null` when no host is mapped to it. */
export const getEditionMainDomain = (edition: Edition): string | null => {
  for (const [host, hostEdition] of editionByHost) {
    if (hostEdition === edition) {
      return host
    }
  }

  return null
}

/** Public origin of an edition, from its main domain. `null` when no host is mapped to it. */
export const getEditionOrigin = (edition: Edition): string | null => {
  const domain = getEditionMainDomain(edition)

  return domain && `https://${domain}`
}

export const resolveEdition = (
  rawHost: string | string[] | undefined | null,
  options: ResolveEditionOptions = {}
): EditionResolution => {
  const hostname = normalizeHost(rawHost)
  const edition = hostname ? editionByHost.get(hostname) : undefined

  if (edition) {
    return { edition, hostname, matched: true }
  }

  const loggedName = hostname ?? 'unknown'

  if (
    (options.logUnknownHost ?? true) &&
    !loggedHosts.has(loggedName) &&
    loggedHosts.size < MAX_LOGGED_HOSTS
  ) {
    loggedHosts.add(loggedName)
    const prefix = options.logPrefix ? `${options.logPrefix} ` : ''
    const logger = options.logger ?? console

    logger.warn(
      `${prefix}Unknown hostname "${loggedName}" received. Served as ${DEFAULT_EDITION}.`
    )
  }

  return { edition: DEFAULT_EDITION, hostname, matched: false }
}

export const getEditionFromHostname = (
  hostname: string | null
): EditionResolution => resolveEdition(hostname, { logUnknownHost: false })

/**
 * Domains of a locale of `@nuxtjs/i18n` in the build. They match no host: the module only needs one to give each
 * locale its own routes. The real hosts are read at start and given to the module by {@link applyEditionToI18nConfig}.
 */
export const buildI18nLocaleDomain = (edition: Edition) => {
  const domain = `${edition.toLowerCase()}.edition.invalid`

  return { domain, domains: [domain], defaultForDomains: [domain] }
}

/**
 * Makes the i18n module serve `edition`: its default locale is the one of a host that it does not know, and the main
 * domain of each edition replaces the one of the build. So the host map alone decides, with one implementation.
 */
export const applyEditionToI18nConfig = (
  config: I18nEditionConfig,
  edition: Edition
): void => {
  config.defaultLocale = edition

  const domains = { ...config.domainLocales }

  for (const [host, hostEdition] of [...editionByHost].reverse()) {
    domains[hostEdition] = { domain: host }
  }

  config.domainLocales = domains
}

/**
 * One Plausible site per domain (ADR 0025): the default edition keeps the site of the configuration, another one is
 * counted under its main domain, never under the site of the default edition.
 */
export const applyEditionToPlausibleConfig = (
  config: { domain?: string },
  edition: Edition
): void => {
  const domain = getEditionMainDomain(edition)

  if (edition !== DEFAULT_EDITION && domain) {
    config.domain = domain
  }
}

/** PWA manifest of an edition, a static file of `app/public`. */
export const getEditionManifestPath = (edition: Edition): string =>
  edition === DEFAULT_EDITION
    ? '/site.webmanifest'
    : `/site.${edition}.webmanifest`
