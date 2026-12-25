/**
 * Editions of the site (ADR 0025): one market and one language, named by a BCP 47 tag. Closed list, same as `Edition`
 * in front-api. The hosts are not here: they are configuration (`runtimeConfig.public.editionHosts`).
 */
export const EDITIONS = {
  'fr-FR': { language: 'fr', currency: 'EUR' },
  'de-AT': { language: 'de', currency: 'EUR' },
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

export interface I18nLocaleDomains {
  domain: string
  domains?: string[]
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

let editionByHost: ReadonlyMap<string, Edition> = new Map()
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

/** Public origin of an edition, from its main domain. `null` when no host is mapped to it. */
export const getEditionOrigin = (edition: Edition): string | null => {
  for (const [host, hostEdition] of editionByHost) {
    if (hostEdition === edition) {
      return `https://${host}`
    }
  }

  return null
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

/** Domains of each edition, in the shape of the `locales` of `@nuxtjs/i18n`. */
export const buildI18nLocaleDomains = (
  value: string
): Partial<Record<Edition, I18nLocaleDomains>> => {
  const result: Partial<Record<Edition, I18nLocaleDomains>> = {}

  for (const { host, edition } of parseEditionHosts(value)) {
    const current = result[edition]

    if (current) {
      current.domains = [...(current.domains ?? []), host]
    } else {
      result[edition] = { domain: host }
    }
  }

  return result
}
