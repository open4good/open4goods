/**
 * Pure helpers of the `docs` content collection (docs pages and buying guides), shared by the
 * `useDocsContent` composable and the Nitro routes of `server/api/docs/`. Nothing here reads the
 * Nuxt or request context: the server queries the collection with `queryCollection(event, 'docs')`,
 * the app with `queryCollection('docs')`.
 */
import {
  DEFAULT_EDITION,
  EDITIONS,
  getEditionLanguage,
  type Edition,
  type EditionLanguage,
} from './editions'

/** Languages of the docs tree (`/docs/<language>/...`). */
export const DOCS_LOCALES = ['de', 'en', 'fr'] as const
export type DocsLocale = (typeof DOCS_LOCALES)[number]

const isDocsLocale = (value: unknown): value is DocsLocale =>
  DOCS_LOCALES.includes(value as DocsLocale)

export type DocsDoc = {
  path: string
  title?: string | null
  description?: string | null
  type?: string | null
  tags?: string[] | null
  icon?: string | null
  weight?: number | null
  updatedAt?: string | null
  publishedAt?: string | null
  draft?: boolean | null
  published?: boolean | null
  requiresAuth?: boolean | null
  layout?: string | null
  navigation?: boolean | null
  ogImage?: string | null
  noindex?: boolean | null
  body?: unknown
}

export type DocsSearchSection = {
  path: string
  title: string
  description?: string | null
  tags: string[]
  content: string
}

const DEFAULT_DOCS_LOCALE: DocsLocale = 'en'
const DEFAULT_DOCS_BASE_PATH = '/docs'
export const GUIDES_BASE_PATH = '/guides'
const INVALID_PATH_PATTERN = /(\.\.|\\|%00)/u
const LANGUAGE_TAG_PREFIX = 'language:'

/**
 * Path of a buying guide in the collection: `/guides/<vertical>/<slug>` in French, `/guides/<vertical>/<language>/<slug>`
 * in another language. Same folders as `VerticalsConfigService` on the Java side.
 */
export const buildGuideDocPath = (
  verticalId: string,
  language: EditionLanguage,
  guideSlug: string
): string =>
  [
    GUIDES_BASE_PATH,
    verticalId,
    ...(language === getEditionLanguage(DEFAULT_EDITION) ? [] : [language]),
    guideSlug,
  ].join('/')

/**
 * The one edition that publishes a guide, given by its folder: a guide is written for a market, not translated
 * (ADR 0025). `null` for a folder that is not the language of an edition, or a deeper path: nobody publishes it.
 */
export const getGuideEdition = (path: string): Edition | null => {
  const [verticalId, ...rest] = path
    .slice(GUIDES_BASE_PATH.length)
    .split('/')
    .filter(Boolean)
  const guideSlug = rest.at(-1)

  if (!verticalId || !guideSlug) {
    return null
  }

  return (
    (Object.keys(EDITIONS) as Edition[]).find(
      edition =>
        buildGuideDocPath(
          verticalId,
          getEditionLanguage(edition),
          guideSlug
        ) === path
    ) ?? null
  )
}

const toPlainText = (value: unknown): string => {
  if (!value) {
    return ''
  }

  if (typeof value === 'string') {
    return value
  }

  if (Array.isArray(value)) {
    return value.map(item => toPlainText(item)).join(' ')
  }

  if (typeof value === 'object') {
    return Object.values(value as Record<string, unknown>)
      .map(item => toPlainText(item))
      .join(' ')
  }

  return String(value)
}

const extractPlainText = (value: unknown): string =>
  toPlainText(value)
    .replace(/\s+/g, ' ')
    .replace(/[#*_>`~[\]()-]/g, ' ')
    .trim()

export const sanitizePathInput = (value?: string | null): string => {
  if (!value) {
    return ''
  }

  const [withoutQueryHash = ''] = value.split(/[?#]/u)
  const normalizedSlashes = withoutQueryHash.replace(/\\/g, '/')
  const collapsed = normalizedSlashes.replace(/\/{2,}/g, '/').trim()

  if (!collapsed || INVALID_PATH_PATTERN.test(collapsed)) {
    return ''
  }

  return collapsed
}

export const normalizeDocsLocale = (
  locale?: string | null | undefined
): DocsLocale => {
  return isDocsLocale(locale) ? locale : DEFAULT_DOCS_LOCALE
}

export const normalizeBasePath = (basePath?: string | null): string => {
  const sanitized = sanitizePathInput(basePath ?? DEFAULT_DOCS_BASE_PATH)

  if (!sanitized) {
    return DEFAULT_DOCS_BASE_PATH
  }

  const normalized = sanitized.startsWith('/') ? sanitized : `/${sanitized}`

  if (!normalized.startsWith(DEFAULT_DOCS_BASE_PATH)) {
    return DEFAULT_DOCS_BASE_PATH
  }

  return normalized === '/'
    ? DEFAULT_DOCS_BASE_PATH
    : normalized.replace(/\/+$/, '')
}

export const isAllowedPath = (path: string, basePath?: string | null) => {
  const normalizedBasePath = normalizeBasePath(basePath)
  return (
    path.startsWith(`${normalizedBasePath}/`) ||
    path.startsWith(`${GUIDES_BASE_PATH}/`)
  )
}

const deriveTitleFromPath = (path: string): string => {
  const segments = path.split('/').filter(Boolean)
  const lastSegment = segments[segments.length - 1] ?? 'Document'

  return lastSegment
    .replace(/[-_]/g, ' ')
    .replace(/\b\w/g, char => char.toUpperCase())
}

export const buildNormalizedDoc = (doc: DocsDoc): DocsDoc => {
  const tocTitle =
    doc.body && typeof doc.body === 'object'
      ? (doc.body as { toc?: { links?: Array<{ text?: string }> } }).toc
          ?.links?.[0]?.text
      : undefined
  const titleCandidate = doc.title ?? tocTitle ?? null

  const derivedTitle = titleCandidate || deriveTitleFromPath(doc.path)
  const derivedDescription =
    doc.description?.trim() ||
    extractPlainText(doc.body).slice(0, 180).trim() ||
    null

  return {
    ...doc,
    title: derivedTitle,
    description: derivedDescription,
    type: doc.type ?? 'guide',
    tags: (doc.tags ?? []).filter(Boolean),
    draft: doc.draft ?? false,
    published: doc.published ?? true,
    navigation: doc.navigation ?? true,
    noindex: doc.noindex ?? false,
  }
}

/** Drafts are listed by the dev server only. */
const isDraftAllowed = () => import.meta.dev

export const getLanguageTags = (tags?: string[] | null): DocsLocale[] =>
  (tags ?? [])
    .map(tag => tag.trim().toLowerCase())
    .filter(tag => tag.startsWith(LANGUAGE_TAG_PREFIX))
    .map(tag => tag.slice(LANGUAGE_TAG_PREFIX.length))
    .filter(isDocsLocale)

/**
 * Whether a document is shown for a locale. A `published: false` document never is; a `draft: true`
 * one only with `includeDrafts`, which defaults to the dev server (listings). `getDocByPath` also
 * includes drafts on beta, so that a draft guide can be reviewed at its URL. The language of a guide is the one of its
 * folder, the one of a docs page its `language:` tag.
 */
export const isDocVisibleForLocale = (
  doc: DocsDoc,
  locale: DocsLocale,
  { includeDrafts = isDraftAllowed() }: { includeDrafts?: boolean } = {}
): boolean => {
  if (doc.published === false) {
    return false
  }

  if (doc.draft && !includeDrafts) {
    return false
  }

  if (doc.path.startsWith(`${GUIDES_BASE_PATH}/`)) {
    const edition = getGuideEdition(doc.path)
    return edition !== null && getEditionLanguage(edition) === locale
  }

  const languageTags = getLanguageTags(doc.tags)

  if (!languageTags.length) {
    return true
  }

  return languageTags.includes(locale)
}

export const sortDocs = (docs: DocsDoc[]) =>
  [...docs].sort((a, b) => {
    const weightA = a.weight ?? 0
    const weightB = b.weight ?? 0

    if (weightA !== weightB) {
      return weightA - weightB
    }

    return (a.title ?? '').localeCompare(b.title ?? '')
  })

/**
 * The documents of one locale under `basePath` (`/docs/<locale>/...`), as listed by `listDocs`:
 * normalized, visible for the locale, sorted by weight then title.
 */
export const selectDocsForLocale = (
  docs: DocsDoc[],
  locale: DocsLocale
): DocsDoc[] =>
  sortDocs(
    docs
      .map(buildNormalizedDoc)
      .filter(doc => isDocVisibleForLocale(doc, locale))
  )

/** The search entry of a normalized document: title, description, tags and plain-text body. */
export const toDocsSearchSection = (doc: DocsDoc): DocsSearchSection => ({
  path: doc.path,
  title: doc.title ?? deriveTitleFromPath(doc.path),
  description: doc.description ?? null,
  tags: doc.tags ?? [],
  content: extractPlainText(doc.body ?? ''),
})
