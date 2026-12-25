import { DEFAULT_EDITION, EDITIONS, isEdition, type Edition } from './editions'

export type LocalizedRoutePath = `/${string}`

const ROUTE_EDITIONS = Object.keys(EDITIONS) as Edition[]

/**
 * Path of each page whose slug is translated (ADR 0025, D16), per edition. The key is the name of the page route, the
 * path uses the Nuxt syntax (`[slug]`, `[...slug]`). An edition answers on its own paths only.
 *
 * A French path is never changed here: it is indexed (D15). The pages that are not listed (`/blog`, `/guides`,
 * `/opendata`, `/impact-score`…) have the same path in every edition.
 */
export const LOCALIZED_ROUTE_PATHS = {
  search: {
    'fr-FR': '/rechercher',
    'de-AT': '/suche',
  },
  compare: {
    'fr-FR': '/comparer',
    'de-AT': '/vergleich',
  },
  partners: {
    'fr-FR': '/partenaires',
    'de-AT': '/partner',
  },
  team: {
    'fr-FR': '/equipe',
    'de-AT': '/team',
  },
  contact: {
    'fr-FR': '/contact',
    'de-AT': '/kontakt',
  },
  'ranking-and-listing': {
    'fr-FR': '/classement-et-referencement',
    'de-AT': '/ranking-und-listung',
  },
  'ai-assistant': {
    'fr-FR': '/assistant-ia',
    'de-AT': '/ki-assistent',
  },
  'relay-nudger': {
    'fr-FR': '/relayer-nudger',
    'de-AT': '/nudger-weiterempfehlen',
  },
  releases: {
    'fr-FR': '/versions',
    'de-AT': '/versionen',
  },
  'legal-notice': {
    'fr-FR': '/mentions-legales',
    'de-AT': '/impressum',
  },
  'data-privacy': {
    'fr-FR': '/politique-confidentialite',
    'de-AT': '/datenschutz',
  },
  categories: {
    'fr-FR': '/categories',
    'de-AT': '/kategorien',
  },
  'categories-slug': {
    'fr-FR': '/categories/[...slug]',
    'de-AT': '/kategorien/[...slug]',
  },
  'marques-slug': {
    'fr-FR': '/marques/[slug]',
    'de-AT': '/marken/[slug]',
  },
  'categorySlug-ecoscore': {
    'fr-FR': '/[categorySlug]/ecoscore',
    'de-AT': '/[categorySlug]/umweltbewertung',
  },
  'questions-hub': {
    'fr-FR': '/questions',
    'de-AT': '/fragen',
  },
  'questions-suivi-token': {
    'fr-FR': '/questions/suivi/[token]',
    'de-AT': '/fragen/verfolgen/[token]',
  },
  'questions-vertical-hub': {
    'fr-FR': '/[categorySlug]/questions',
    'de-AT': '/[categorySlug]/fragen',
  },
  'question-page': {
    'fr-FR': '/[categorySlug]/questions/[slug]',
    'de-AT': '/[categorySlug]/fragen/[slug]',
  },
} as const satisfies Record<string, Record<Edition, LocalizedRoutePath>>

export type LocalizedRouteName = keyof typeof LOCALIZED_ROUTE_PATHS

type RouteParams = Record<string, string | number | undefined>

/** `[slug]` (one segment) or `[...slug]` (the rest of the path). */
const ROUTE_PARAM_PATTERN = /\[(\.{3})?([^\]/]+)\]/gu

const getTemplates = (
  routeName: string
): Record<Edition, LocalizedRoutePath> | undefined =>
  Object.hasOwn(LOCALIZED_ROUTE_PATHS, routeName)
    ? LOCALIZED_ROUTE_PATHS[routeName as LocalizedRouteName]
    : undefined

const injectParamsIntoPath = (template: string, params: RouteParams): string =>
  template.replace(
    ROUTE_PARAM_PATTERN,
    (_segment, rest: string | undefined, paramName: string) => {
      const value = params[paramName]

      if (value === undefined || value === null) {
        throw new Error(
          `Missing parameter "${paramName}" for route template "${template}"`
        )
      }

      return rest
        ? String(value).split('/').map(encodeURIComponent).join('/')
        : encodeURIComponent(String(value))
    }
  )

const normalizeRouteNameToPath = (routeName: string): string => {
  if (!routeName || routeName === 'index') {
    return '/'
  }

  return routeName.startsWith('/') ? routeName : `/${routeName}`
}

/** Edition of an i18n locale code, `fr-FR` for anything else. */
export const normalizeLocale = (locale: string | undefined | null): Edition =>
  isEdition(locale) ? locale : DEFAULT_EDITION

/** Path of a page in an edition; a page that is not in the table keeps its own name as path. */
export const resolveLocalizedRoutePath = (
  routeName: string,
  locale: string | undefined | null,
  params: RouteParams = {}
): string =>
  injectParamsIntoPath(
    getTemplates(routeName)?.[normalizeLocale(locale)] ??
      normalizeRouteNameToPath(routeName),
    params
  )

/**
 * Methodology page of a category, from the `verticalHomeUrl` of the back end: a slug (`fours`), with or without slashes,
 * or an absolute URL. `null` without category.
 */
export const resolveEcoscorePath = (
  verticalHomeUrl: string | undefined | null,
  locale: string | undefined | null
): string | null => {
  const home = verticalHomeUrl?.trim().replace(/^\/+|\/+$/g, '')

  if (!home) {
    return null
  }

  const [, page] =
    LOCALIZED_ROUTE_PATHS['categorySlug-ecoscore'][
      normalizeLocale(locale)
    ].split('[categorySlug]')

  return `${/^https?:\/\//i.test(home) ? '' : '/'}${home}${page}`
}

/** Whether the path of the page needs a parameter: such a page has no path of its own to list. */
export const isParameterizedRoute = (routeName: string): boolean =>
  getTemplates(routeName)?.[DEFAULT_EDITION].includes('[') ?? false

/** Fixed start of the path of a page, without parameter nor trailing slash: `/questions/suivi`, `/fragen/verfolgen`. */
export const getLocalizedPathPrefix = (
  routeName: LocalizedRouteName,
  edition: Edition
): string => LOCALIZED_ROUTE_PATHS[routeName][edition].split('/[')[0] as string

/** {@link getLocalizedPathPrefix} in every edition. */
export const getLocalizedPathPrefixes = (
  routeName: LocalizedRouteName
): string[] =>
  ROUTE_EDITIONS.map(edition => getLocalizedPathPrefix(routeName, edition))

/** Second segments of the pages of a category (`ecoscore`, `umweltbewertung`…): never the slug of a guide. */
export const RESERVED_CATEGORY_SEGMENTS: ReadonlySet<string> = new Set(
  Object.values(LOCALIZED_ROUTE_PATHS)
    .flatMap(paths => Object.values(paths))
    .filter(path => path.startsWith('/[categorySlug]/'))
    .map(path => path.split('/')[2] as string)
)

/** `pages` option of `@nuxtjs/i18n`. */
export const buildI18nPagesConfig = (): Record<
  string,
  Record<Edition, LocalizedRoutePath>
> => ({ ...LOCALIZED_ROUTE_PATHS })
