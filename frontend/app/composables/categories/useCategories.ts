import type {
  VerticalConfigDto,
  VerticalConfigFullDto,
} from '~~/shared/api-client'
import { resolveEdition } from '~~/shared/utils/editions'

/**
 * Short TTL so that opening or closing a vertical reaches the navigation
 * without restarting the front (GOU-3601). The Nitro handlers stay the source
 * of the cache; this one only spares an internal `$fetch` per request.
 */
export const CATEGORIES_CACHE_TTL_MS = 5 * 60 * 1000

type CacheEntry<T> = {
  data: T
  timestamp: number
}

/**
 * Module-level caches, kept out of `useState` on purpose: `useState` content is
 * serialized in `__NUXT_DATA__` of every page, and the full vertical configs
 * weigh hundreds of kilobytes. On the server they are shared by the requests of
 * the process (public data), keyed by host since the language follows the host.
 */
const categoriesListCache = new Map<string, CacheEntry<VerticalConfigDto[]>>()
const categoryDetailCache = new Map<string, CacheEntry<VerticalConfigFullDto>>()
const navigationCache = new Map<
  string,
  CacheEntry<VerticalNavigationExtras[]>
>()

/**
 * What the footer and the home crawl links need of a vertical beyond the list
 * state: its sub-category and guide slugs and titles (GOU-4454, GOU-4729). The
 * list state drops them (GOU-2801), so they are kept apart, as compact as the
 * links allow: they land in `__NUXT_DATA__` of every page.
 */
export type VerticalNavigationExtras = {
  id: string
  /** `[slug, h1Title]` of each sub-category. */
  subCategories?: Array<[slug: string, h1Title?: string]>
  /** `[slug, title]` of each published buying guide, the title being the one of its front matter. */
  guides?: Array<[slug: string, title?: string]>
}

const readCache = <T>(
  cache: Map<string, CacheEntry<T>>,
  key: string
): T | undefined => {
  const entry = cache.get(key)
  return entry && Date.now() - entry.timestamp < CATEGORIES_CACHE_TTL_MS
    ? entry.data
    : undefined
}

/**
 * The list state is serialized in `__NUXT_DATA__` of every page: keep the
 * heavy per-vertical configs (attributes, nudge tool, sub-categories, guides)
 * and the home description (GOU-4463, about 2.8 kB of the home payload) out of
 * it. They are loaded on demand by `fetchCategoryById`; the navigation pages
 * read the description from `/api/categories/navigation`.
 */
const toListEntry = (vertical: VerticalConfigDto): VerticalConfigDto => {
  const {
    popularAttributes: _popularAttributes,
    nudgeToolConfig: _nudgeToolConfig,
    aggregatedScores: _aggregatedScores,
    subCategories: _subCategories,
    guides: _guides,
    guideTitles: _guideTitles,
    verticalHomeDescription: _verticalHomeDescription,
    ...entry
  } = vertical
  return entry
}

const toNavigationExtras = (
  verticals: readonly VerticalConfigDto[]
): VerticalNavigationExtras[] =>
  verticals.flatMap(vertical => {
    const subCategories = (vertical.subCategories ?? []).flatMap(
      ({ slug, h1Title }): Array<[string, string?]> =>
        slug ? [h1Title ? [slug, h1Title] : [slug]] : []
    )
    const guides = (vertical.guides ?? []).map((slug): [string, string?] => {
      const title = vertical.guideTitles?.[slug]
      return title ? [slug, title] : [slug]
    })
    if (
      !vertical.id ||
      vertical.enabled === false ||
      (!subCategories.length && !guides.length)
    ) {
      return []
    }
    return [
      {
        id: vertical.id,
        ...(subCategories.length ? { subCategories } : {}),
        ...(guides.length ? { guides } : {}),
      },
    ]
  })

/**
 * Composable for categories-related functionality
 */
export const useCategories = () => {
  const nuxtApp = useNuxtApp()
  // Reactive state
  const categories = useState<VerticalConfigDto[]>('categories-list', () => [])
  const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

  const buildRequestHeaders = () => {
    if (!requestHeaders) {
      return undefined
    }

    const normalizedEntries = Object.entries(requestHeaders).reduce(
      (accumulator, [key, value]) => {
        if (typeof value === 'string' && value.length > 0) {
          accumulator[key] = value
          return accumulator
        }

        if (Array.isArray(value) && value[0]) {
          accumulator[key] = value[0]
        }

        return accumulator
      },
      {} as Record<string, string>
    )

    return Object.keys(normalizedEntries).length ? normalizedEntries : undefined
  }
  const cacheScope = () =>
    resolveEdition(
      requestHeaders?.['x-forwarded-host'] ?? requestHeaders?.host,
      { logUnknownHost: false }
    ).edition
  const loading = useState('categories-loading', () => false)
  const error = useState<string | null>('categories-error', () => null)
  const activeCategoryId = useState<string | null>(
    'categories-active-id',
    () => null
  )
  const currentCategory = useState<VerticalConfigFullDto | null>(
    'categories-current',
    () => null
  )

  /**
   * Fetch categories from the backend proxy
   */
  const fetchCategories = async (options?: {
    forceRefresh?: boolean
  }): Promise<VerticalConfigDto[]> => {
    const forceRefresh = options?.forceRefresh ?? false
    const cacheKey = `${cacheScope()}:list-all`
    const cachedCategories = forceRefresh
      ? undefined
      : readCache(categoriesListCache, cacheKey)

    if (cachedCategories) {
      categories.value = cachedCategories
      return categories.value
    }

    loading.value = true
    error.value = null

    try {
      const headers = buildRequestHeaders()
      const response = await $fetch<VerticalConfigDto[]>('/api/categories', {
        ...(headers ? { headers } : {}),
      })

      const timestamp = Date.now()
      categories.value = (response ?? []).map(toListEntry)
      categoriesListCache.set(cacheKey, { data: categories.value, timestamp })
      navigationCache.set(cacheKey, {
        data: toNavigationExtras(response ?? []),
        timestamp,
      })
    } catch (err) {
      error.value =
        err instanceof Error ? err.message : 'Failed to fetch categories'
      console.error('Error in fetchCategories:', err)
    } finally {
      loading.value = false
    }

    return categories.value
  }

  /**
   * Sub-category and guide links of the enabled verticals, read from the same
   * `/api/categories` response as the list, which it also loads. Not stored in
   * any `useState`: the caller keeps only what it renders.
   */
  const fetchVerticalsNavigation = async (): Promise<
    VerticalNavigationExtras[]
  > => {
    const cacheKey = `${cacheScope()}:list-all`
    await fetchCategories()
    const cached = readCache(navigationCache, cacheKey)
    if (cached) {
      return cached
    }

    await fetchCategories({ forceRefresh: true })
    return readCache(navigationCache, cacheKey) ?? []
  }

  const findCategoryBySlug = (slugToFind: string) => {
    return categories.value.find(category => {
      const verticalSlug = category.verticalHomeUrl?.replace(/^\//, '') ?? ''
      return verticalSlug === slugToFind
    })
  }

  const fetchCategoryById = async (
    id: string,
    options?: { forceRefresh?: boolean }
  ): Promise<VerticalConfigFullDto> => {
    const forceRefresh = options?.forceRefresh ?? false
    const detailKey = `${cacheScope()}:${id}`
    // Shared by the whole page: the failure of a previous try must not outlive a successful one.
    error.value = null
    const cachedDetail = forceRefresh
      ? undefined
      : readCache(categoryDetailCache, detailKey)

    if (cachedDetail) {
      return cachedDetail
    }

    loading.value = true

    try {
      const detailHeaders = buildRequestHeaders()
      const detail = await $fetch<VerticalConfigFullDto>(
        `/api/categories/${encodeURIComponent(id)}`,
        detailHeaders ? { headers: detailHeaders } : undefined
      )

      categoryDetailCache.set(detailKey, {
        data: detail,
        timestamp: Date.now(),
      })
      return detail
    } catch (err) {
      error.value =
        err instanceof Error ? err.message : 'Failed to resolve category detail'
      throw err
    } finally {
      loading.value = false
    }
  }

  /**
   * Detail the server rendered the page with, read from `categories-current` at
   * hydration. Fetching it again would let one failed call replace a page
   * served in 200 by the error page (GOU-5437).
   */
  const readHydratedCategory = (slug: string): VerticalConfigFullDto | null => {
    const id = currentCategory.value?.id
    if (
      !nuxtApp.isHydrating ||
      !nuxtApp.payload.serverRendered ||
      !id ||
      findCategoryBySlug(slug)?.id !== id
    ) {
      return null
    }

    const detail = toRaw(currentCategory.value) as VerticalConfigFullDto
    // Next pages of the vertical, opened in the app, need no call either.
    categoryDetailCache.set(`${cacheScope()}:${id}`, {
      data: detail,
      timestamp: Date.now(),
    })
    return detail
  }

  /**
   * Select a category based on its slug and load its details
   * @param slug - Category slug to match against verticalHomeUrl
   * @param options.setCurrent - store the detail in the `categories-current`
   * state (default). That state is serialized in `__NUXT_DATA__`: a page that
   * keeps the detail in a local ref (product page, about 80 kB) passes `false`.
   */
  const selectCategoryBySlug = async (
    slug: string,
    options?: { setCurrent?: boolean }
  ): Promise<VerticalConfigFullDto> => {
    const setCurrent = options?.setCurrent ?? true
    error.value = null

    const hydratedCategory = readHydratedCategory(slug)
    if (hydratedCategory) {
      return hydratedCategory
    }

    if (categories.value.length === 0) {
      await fetchCategories()
    }

    let matchingCategory = findCategoryBySlug(slug)

    if (!matchingCategory) {
      await fetchCategories({ forceRefresh: true })
      matchingCategory = findCategoryBySlug(slug)
    }

    if (!matchingCategory?.id) {
      if (error.value) {
        const fetchError = new Error(error.value)
        fetchError.name = 'CategoryResolutionError'
        throw fetchError
      }

      if (setCurrent) {
        activeCategoryId.value = null
        currentCategory.value = null
      }
      const notFoundError = new Error('Category not found')
      notFoundError.name = 'CategoryNotFoundError'
      error.value = notFoundError.message
      throw notFoundError
    }

    const detail = await fetchCategoryById(matchingCategory.id)
    if (setCurrent) {
      activeCategoryId.value = matchingCategory.id
      currentCategory.value = detail
    }
    return detail
  }

  /**
   * Clear error state
   */
  const clearError = () => {
    error.value = null
  }

  /**
   * Reset the active category selection
   */
  const resetCategorySelection = () => {
    activeCategoryId.value = null
    currentCategory.value = null
  }

  return {
    // State (readonly)
    categories: readonly(categories),
    loading: readonly(loading),
    error: readonly(error),
    activeCategoryId: readonly(activeCategoryId),
    currentCategory: readonly(currentCategory),

    // Actions
    fetchCategories,
    fetchVerticalsNavigation,
    fetchCategoryById,
    selectCategoryBySlug,
    clearError,
    resetCategorySelection,
  }
}
