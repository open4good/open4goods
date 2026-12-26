import type { DocsCollectionItem } from '@nuxt/content'
import { computed } from 'vue'

import { isContentDraftsFlagEnabled } from '~~/shared/utils/content-drafts'
import {
  GUIDES_BASE_PATH,
  buildGuideDocPath,
  buildNormalizedDoc,
  getGuideEdition,
  isAllowedPath,
  isDocVisibleForLocale,
  normalizeBasePath,
  normalizeDocsLocale,
  sanitizePathInput,
  selectDocsForLocale,
  toDocsSearchSection,
  type DocsDoc,
  type DocsLocale,
} from '~~/shared/utils/docs-collection'
import {
  DEFAULT_EDITION,
  getEditionFromHostname,
  getEditionLanguage,
  type Edition,
  type EditionLanguage,
} from '~~/shared/utils/editions'

// Pure helpers of the collection, kept importable from here for the components and pages.
export {
  getGuideEdition,
  getLanguageTags,
  isAllowedPath,
  isDocVisibleForLocale,
  normalizeBasePath,
  normalizeDocsLocale,
} from '~~/shared/utils/docs-collection'
export type {
  DocsDoc,
  DocsLocale,
  DocsSearchSection,
} from '~~/shared/utils/docs-collection'

export type DocsNavigationNode = {
  id: string
  title: string
  path?: string
  icon?: string | null
  children: DocsNavigationNode[]
}

/** Server route that serves one document to the browser, see server/api/docs/content.get.ts. */
export const DOCS_CONTENT_API_PATH = '/api/docs/content'

const normalizePathSegment = (value?: string | null): string => {
  const sanitized = sanitizePathInput(value)

  if (!sanitized) {
    return ''
  }

  return sanitized.replace(/^\/+/, '').replace(/\/+$/, '')
}

/**
 * The content drafts flag (`blogShowDrafts`, NUXT_BLOG_SHOW_DRAFTS=true on beta). Server-only
 * runtime config: always false in the browser. Read at setup, while the Nuxt context is there.
 */
const useShowContentDrafts = (): boolean => {
  try {
    return isContentDraftsFlagEnabled(useRuntimeConfig().blogShowDrafts)
  } catch {
    return false
  }
}

const useSafeRequestURL = (): URL | null => {
  // Asked, not only caught: Nuxt logs NUXT_E1001 for a composable called without its context (a call after an await).
  if (import.meta.server && !tryUseNuxtApp()) {
    return null
  }

  try {
    return useRequestURL()
  } catch {
    if (import.meta.client && typeof window !== 'undefined') {
      try {
        return new URL(window.location.href)
      } catch {
        return null
      }
    }

    return null
  }
}

const resolveEditionFromRequest = (): Edition =>
  getEditionFromHostname(useSafeRequestURL()?.hostname ?? null).edition

export const resolveLocaleFromRequest = (): DocsLocale =>
  normalizeDocsLocale(getEditionLanguage(resolveEditionFromRequest()))

export const normalizeSlugOrPath = (slugOrPath?: string | null): string =>
  normalizePathSegment(slugOrPath)

export const resolveDocPath = ({
  locale,
  slugOrPath,
  basePath,
}: {
  locale?: string | null
  slugOrPath: string
  basePath?: string | null
}): string => {
  const normalizedLocale = normalizeDocsLocale(locale)
  const normalizedBasePath = normalizeBasePath(basePath)
  const normalizedSlug = normalizeSlugOrPath(slugOrPath)

  const basePrefix = normalizedBasePath.replace(/\/+$/, '')
  let slugPath = normalizedSlug ? `/${normalizedSlug}` : ''

  if (slugPath.startsWith(`${basePrefix}/`)) {
    slugPath = slugPath.slice(basePrefix.length)
  } else if (slugPath === basePrefix) {
    slugPath = ''
  }

  const localePrefixMatch = slugPath.match(/^\/(en|fr)(\/|$)/)

  if (localePrefixMatch) {
    slugPath = slugPath.replace(/^\/(en|fr)/, '')
  }

  if (slugPath.startsWith(`/${normalizedLocale}/`)) {
    slugPath = slugPath.slice(normalizedLocale.length + 2)
  } else if (slugPath === `/${normalizedLocale}`) {
    slugPath = ''
  } else {
    slugPath = slugPath.replace(/^\/+/, '')
  }

  const resolvedSlug = slugPath || 'index'

  return `${basePrefix}/${normalizedLocale}/${resolvedSlug}`
}

export const resolveGuideDocPath = ({
  verticalId,
  guideSlug,
  language,
}: {
  verticalId: string
  guideSlug: string
  language: EditionLanguage
}): string => {
  const normalizedVerticalId = normalizeSlugOrPath(verticalId)
  const normalizedGuideSlug = normalizeSlugOrPath(guideSlug)

  if (!normalizedVerticalId || !normalizedGuideSlug) {
    return ''
  }

  return buildGuideDocPath(normalizedVerticalId, language, normalizedGuideSlug)
}

export const resolvePublicGuidePath = ({
  categorySlug,
  guideSlug,
}: {
  categorySlug: string
  guideSlug: string
}): string => {
  const normalizedCategorySlug = normalizeSlugOrPath(categorySlug)
  const normalizedGuideSlug = normalizeSlugOrPath(guideSlug)

  if (!normalizedCategorySlug || !normalizedGuideSlug) {
    return ''
  }

  return `/${normalizedCategorySlug}/${normalizedGuideSlug}`
}

export const resolveLegacyGuideRedirectPath = ({
  legacyPath,
  movedDocPaths,
}: {
  legacyPath: string
  movedDocPaths: string[]
}): string | null => {
  const normalizedLegacyPath = sanitizePathInput(legacyPath)
  const legacyMatch = normalizedLegacyPath.match(
    /^\/?docs\/(en|fr)\/guides\/([^/]+)$/u
  )

  if (!legacyMatch) {
    return null
  }

  const [, locale, guideSlug] = legacyMatch
  if (!guideSlug) {
    return null
  }

  const movedDocPath = movedDocPaths.find(path => {
    const normalizedPath = sanitizePathInput(path)
    return (
      normalizedPath.startsWith(`/docs/${locale}/`) &&
      !normalizedPath.startsWith(`/docs/${locale}/guides/`) &&
      normalizedPath.endsWith(`/${guideSlug}`)
    )
  })

  if (!movedDocPath) {
    return null
  }

  const segments = movedDocPath.split('/').filter(Boolean)
  const categorySlug = segments[2] ?? ''

  return resolvePublicGuidePath({ categorySlug, guideSlug })
}

type DocsQuery = ReturnType<typeof queryCollection<'docs'>>
export type DocsField = keyof DocsCollectionItem

/**
 * Narrows a docs query to `fields`. Nuxt Content's `select` takes the fields as rest
 * arguments: an array passed as is became one `"a,b"` column.
 */
export const selectDocsFields = (query: DocsQuery, fields?: DocsField[]) =>
  fields && fields.length > 0 ? query.select(...fields) : query

/** Drafts are listed by the dev server only. */
const isDraftAllowed = () => import.meta.dev

const withDocsQueryFallback = async <T>(
  query: () => Promise<T>,
  fallback: T
): Promise<T> => {
  try {
    return await query()
  } catch {
    return fallback
  }
}

const getDocPathInfo = (docPath: string, basePath?: string | null) => {
  const normalizedBasePath = normalizeBasePath(basePath)
  const segments = docPath.split('/').filter(Boolean)
  const baseSegments = normalizedBasePath.split('/').filter(Boolean)
  const localeIndex = baseSegments.length
  const locale = segments[localeIndex] as DocsLocale | undefined
  const slugSegments = segments.slice(localeIndex + 1)

  return {
    basePath: normalizedBasePath,
    locale,
    slug: slugSegments.join('/'),
  }
}

export const inferDocVisibilityLocale = (
  docPath: string,
  fallbackLocale?: DocsLocale | null
): DocsLocale => {
  const normalizedPath = sanitizePathInput(docPath)

  if (normalizedPath.startsWith(`${GUIDES_BASE_PATH}/`)) {
    return normalizeDocsLocale(
      fallbackLocale ?? getEditionLanguage(DEFAULT_EDITION)
    )
  }

  return normalizeDocsLocale(getDocPathInfo(normalizedPath).locale)
}

export const useDocsContent = () => {
  const requestURL = useSafeRequestURL()
  const showDrafts = useShowContentDrafts()

  // Read at setup: after an `await` there is no Nuxt context left, and the edition would be the default one.
  const edition = resolveEditionFromRequest()
  const language = normalizeDocsLocale(getEditionLanguage(edition))
  const defaultLocale = computed(() => language)

  const buildCanonicalUrl = ({
    baseUrl,
    docPath,
  }: {
    baseUrl?: string | null
    docPath: string
  }): string | null => {
    const origin = baseUrl ?? requestURL?.origin

    if (!origin) {
      return null
    }

    const normalizedPath = sanitizePathInput(docPath)

    if (!normalizedPath) {
      return null
    }

    try {
      return new URL(normalizedPath, origin).toString()
    } catch {
      return null
    }
  }

  const buildHreflangLinks = ({
    docPath,
    baseUrl,
    availableLocales,
  }: {
    docPath: string
    baseUrl?: string | null
    availableLocales: DocsLocale[]
  }): Array<{ hreflang: string; href: string }> => {
    const origin = baseUrl ?? requestURL?.origin

    if (!origin) {
      return []
    }

    const { basePath, slug } = getDocPathInfo(docPath)

    return availableLocales.map(locale => ({
      hreflang: locale,
      href: new URL(`${basePath}/${locale}/${slug}`, origin).toString(),
    }))
  }

  const getDocByPath = async ({
    path,
    locale,
    fields,
  }: {
    path: string
    locale?: DocsLocale
    fields?: DocsField[]
  }) => {
    if (!isAllowedPath(path)) {
      return null
    }

    // The browser has no content database: it reads the document from the server route, which
    // returns it whole (`fields` only trims the server-side query). A page must still call this
    // through useAsyncData, so that hydration reuses the server result instead of fetching again.
    const loadDoc = (): Promise<DocsDoc | null> => {
      if (import.meta.client) {
        return $fetch<DocsDoc | null>(DOCS_CONTENT_API_PATH, {
          query: { path },
        })
      }

      const query = queryCollection('docs').where('path', '=', path)

      return selectDocsFields(query, fields).first() as Promise<DocsDoc | null>
    }

    const doc = await withDocsQueryFallback(loadDoc, null)

    if (!doc) {
      return null
    }

    const normalizedDoc = buildNormalizedDoc(doc)
    const docLocale = locale
      ? normalizeDocsLocale(locale)
      : inferDocVisibilityLocale(path, defaultLocale.value)

    // A draft is served at its URL on the dev server and on beta (`blogShowDrafts`), never listed.
    // In the browser the document comes from /api/docs/content, which already applied that rule.
    const includeDrafts = import.meta.client || isDraftAllowed() || showDrafts

    if (!isDocVisibleForLocale(normalizedDoc, docLocale, { includeDrafts })) {
      return null
    }

    return normalizedDoc
  }

  const getMovedGuideRedirect = async ({
    legacyPath,
  }: {
    legacyPath: string
  }): Promise<string | null> => {
    if (import.meta.client) {
      return null
    }

    const legacyMatch = sanitizePathInput(legacyPath).match(
      /^\/?docs\/(en|fr)\/guides\/([^/]+)$/u
    )

    if (!legacyMatch) {
      return null
    }

    const [, locale, guideSlug] = legacyMatch
    const docs = await withDocsQueryFallback(
      () =>
        queryCollection('docs')
          .where('path', 'LIKE', `/docs/${locale}/%/${guideSlug}`)
          .select('path')
          .all() as Promise<Array<Pick<DocsDoc, 'path'>>>,
      []
    )

    return resolveLegacyGuideRedirectPath({
      legacyPath,
      movedDocPaths: docs.map(doc => doc.path),
    })
  }

  const listDocs = async ({
    locale,
    basePath,
  }: {
    locale?: DocsLocale | null
    basePath?: string | null
  }) => {
    if (import.meta.client) {
      return []
    }

    const resolvedLocale = normalizeDocsLocale(locale ?? defaultLocale.value)
    const resolvedBasePath = normalizeBasePath(basePath)
    const prefix = `${resolvedBasePath}/${resolvedLocale}/`
    const docs = await withDocsQueryFallback(
      () =>
        queryCollection('docs')
          .where('path', 'LIKE', `${prefix}%`)
          .all() as Promise<DocsDoc[]>,
      []
    )

    return selectDocsForLocale(docs, resolvedLocale)
  }

  /** The guides that the edition of the request publishes: nudger.be does not list the guides of nudger.fr. */
  const listGuides = async () => {
    if (import.meta.client) {
      return []
    }

    const docs = await withDocsQueryFallback(
      () =>
        queryCollection('docs')
          .where('path', 'LIKE', `${GUIDES_BASE_PATH}/%`)
          .all() as Promise<DocsDoc[]>,
      []
    )

    return selectDocsForLocale(
      docs.filter(doc => getGuideEdition(doc.path) === edition),
      language
    )
  }

  const getNavigationTree = async ({
    locale,
    basePath,
  }: {
    locale?: DocsLocale | null
    basePath?: string | null
  }) => {
    const docs = await listDocs({ locale, basePath })
    const resolvedLocale = normalizeDocsLocale(locale ?? defaultLocale.value)
    const resolvedBasePath = normalizeBasePath(basePath)
    const root: DocsNavigationNode = {
      id: `${resolvedBasePath}/${resolvedLocale}`,
      title: resolvedLocale.toUpperCase(),
      children: [],
    }

    const nodeMap = new Map<string, DocsNavigationNode>()
    nodeMap.set(root.id, root)

    docs.forEach(doc => {
      const { slug } = getDocPathInfo(doc.path, resolvedBasePath)
      const segments = slug.split('/').filter(Boolean)
      let currentId = root.id

      segments.forEach((segment, index) => {
        const parent = nodeMap.get(currentId)

        if (!parent) {
          return
        }

        const nextId = `${currentId}/${segment}`
        let node = nodeMap.get(nextId)

        if (!node) {
          node = {
            id: nextId,
            title: segment
              .replace(/[-_]/g, ' ')
              .replace(/\b\w/g, char => char.toUpperCase()),
            children: [],
          }
          parent.children.push(node)
          nodeMap.set(nextId, node)
        }

        if (index === segments.length - 1) {
          node.path = doc.path
          node.icon = doc.icon
          node.title = doc.title ?? node.title
        }

        currentId = nextId
      })
    })

    return root
  }

  const getSearchSections = async ({
    locale,
    basePath,
  }: {
    locale?: DocsLocale | null
    basePath?: string | null
  }) => {
    const docs = await listDocs({ locale, basePath })

    return docs.map(toDocsSearchSection)
  }

  return {
    defaultLocale,
    buildCanonicalUrl,
    buildHreflangLinks,
    getDocByPath,
    getMovedGuideRedirect,
    getNavigationTree,
    getSearchSections,
    listDocs,
    listGuides,
  }
}
