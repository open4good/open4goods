import { ref } from 'vue'
import type { VerticalConfigDto } from '~~/shared/api-client'
import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const fetchMock = vi.fn()
let stateStore = new Map<string, ReturnType<typeof ref>>()
const headersState = vi.hoisted(() => ({
  current: undefined as Record<string, string> | undefined,
}))

mockNuxtImport('useRequestHeaders', () => () => headersState.current)

vi.mock('#imports', async importOriginal => ({
  ...(await importOriginal<typeof import('#imports')>()),
  useState: (key: string, init?: () => unknown) => {
    if (!stateStore.has(key)) {
      stateStore.set(key, ref(init?.()))
    }

    return stateStore.get(key)
  },
  useRequestHeaders: () => headersState.current,
}))

vi.mock('#app', async importOriginal => ({
  ...(await importOriginal<typeof import('#app')>()),
  useState: (key: string, init?: () => unknown) => {
    if (!stateStore.has(key)) {
      stateStore.set(key, ref(init?.()))
    }

    return stateStore.get(key)
  },
  useRequestHeaders: () => headersState.current,
}))

describe('useCategories composable', () => {
  beforeEach(async () => {
    vi.resetModules()
    fetchMock.mockReset()
    stateStore = new Map()
    headersState.current = undefined
    vi.stubGlobal('$fetch', fetchMock)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    stateStore.clear()
  })

  it('keeps the heavy vertical configs out of the serialized list state', async () => {
    fetchMock.mockResolvedValueOnce([
      {
        id: 'category-1',
        verticalHomeUrl: '/dish-washers',
        popularAttributes: [{ key: 'a' }],
        nudgeToolConfig: { mdiIcon: 'mdi-x' },
        subCategories: [{ id: 's' }],
        guides: ['g'],
        guideTitles: { g: 'Guide' },
        verticalHomeDescription: 'A long home description',
      },
    ])

    const { useCategories } = await import('./useCategories')
    const { categories, fetchCategories } = useCategories()
    await fetchCategories({ forceRefresh: true })

    expect(categories.value).toEqual([
      { id: 'category-1', verticalHomeUrl: '/dish-washers' },
    ])
    expect(categories.value[0]).not.toHaveProperty('verticalHomeDescription')
  })

  it('serves sub-category and guide links apart from the list state (GOU-4454, GOU-4729)', async () => {
    fetchMock.mockResolvedValueOnce([
      {
        id: 'category-1',
        verticalHomeUrl: '/dish-washers',
        verticalHomeTitle: 'Lave-vaisselle',
        popularAttributes: [{ key: 'a' }],
        subCategories: [
          {
            id: 's',
            slug: 'silencieux',
            h1Title: 'Silencieux',
            description: 'x',
          },
        ],
        guides: ['g', 'untitled'],
        guideTitles: { g: 'Quel guide choisir ?', draft: 'Unlisted guide' },
      },
      { id: 'off', enabled: false, guides: ['hidden'] },
      { id: 'bare', verticalHomeUrl: '/bare' },
    ])

    const { useCategories } = await import('./useCategories')
    const { categories, fetchVerticalsNavigation } = useCategories()
    const navigation = await fetchVerticalsNavigation()

    expect(navigation).toEqual([
      {
        id: 'category-1',
        subCategories: [['silencieux', 'Silencieux']],
        guides: [['g', 'Quel guide choisir ?'], ['untitled']],
      },
    ])
    expect(categories.value[0]).not.toHaveProperty('subCategories')
    expect(categories.value[0]).not.toHaveProperty('guides')
    expect(categories.value[0]).not.toHaveProperty('guideTitles')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('loads category details, stores the active id and retains subsets', async () => {
    const categoriesResponse = [
      {
        id: 'category-1',
        verticalHomeUrl: '/dish-washers',
      },
    ]
    const detailResponse = {
      id: 'category-1',
      verticalHomeTitle: 'Dish washers',
      subsets: [
        {
          id: 'subset-1',
          title: 'Eco friendly',
        },
      ],
      subCategories: [
        {
          id: 'sub-category-1',
          slug: 'under-sink-dishwasher',
          h1Title: 'Under-sink dishwashers',
        },
      ],
    }

    fetchMock.mockImplementation((request, init) => {
      if (request === '/api/categories') {
        expect(init).toEqual({})
        return Promise.resolve(categoriesResponse)
      }

      if (request === '/api/categories/category-1') {
        expect(init).toBeUndefined()
        return Promise.resolve(detailResponse)
      }

      throw new Error(`Unexpected request: ${String(request)}`)
    })

    const { useCategories } = await import('./useCategories')
    const { selectCategoryBySlug, currentCategory, activeCategoryId } =
      useCategories()

    const detail = await selectCategoryBySlug('dish-washers')

    expect(activeCategoryId.value).toBe('category-1')
    expect(detail).toEqual(detailResponse)
    expect(currentCategory.value?.subsets).toEqual(detailResponse.subsets)
    expect(currentCategory.value?.subCategories).toEqual(
      detailResponse.subCategories
    )
  })

  it('loads disabled categories when the slug is present in the list', async () => {
    const disabledCategory = {
      id: 'category-disabled',
      verticalHomeUrl: 'archived-category',
      enabled: false,
    }
    const detailResponse = {
      id: 'category-disabled',
      verticalHomeTitle: 'Archived',
      enabled: false,
    }

    fetchMock.mockImplementation((request, init) => {
      if (request === '/api/categories') {
        expect(init).toEqual({})
        return Promise.resolve([
          disabledCategory as unknown as VerticalConfigDto,
        ])
      }

      if (request === '/api/categories/category-disabled') {
        return Promise.resolve(detailResponse)
      }

      throw new Error(`Unexpected request: ${String(request)}`)
    })

    const { useCategories } = await import('./useCategories')
    const { selectCategoryBySlug, currentCategory, activeCategoryId } =
      useCategories()

    const categoriesState = stateStore.get('categories-list')
    if (categoriesState) {
      categoriesState.value = [disabledCategory as unknown as VerticalConfigDto]
      expect(categoriesState.value).toEqual([
        disabledCategory as unknown as VerticalConfigDto,
      ])
    }
    const detail = await selectCategoryBySlug('archived-category')

    expect(activeCategoryId.value).toBe('category-disabled')
    expect(detail).toEqual(detailResponse)
    expect(currentCategory.value?.enabled).toBe(false)
  })

  it('raises a CategoryNotFoundError when the slug cannot be resolved', async () => {
    fetchMock.mockImplementation((request, init) => {
      if (request === '/api/categories') {
        expect(init).toEqual({})
        return Promise.resolve([])
      }

      throw new Error(`Unexpected request: ${String(request)}`)
    })

    const { useCategories } = await import('./useCategories')
    const { selectCategoryBySlug, error, currentCategory, activeCategoryId } =
      useCategories()

    await expect(selectCategoryBySlug('unknown-slug')).rejects.toMatchObject({
      name: 'CategoryNotFoundError',
      message: 'Category not found',
    })

    expect(error.value).toBe('Category not found')
    expect(currentCategory.value).toBeNull()
    expect(activeCategoryId.value).toBeNull()
  })

  it('leaves the serialized current category empty with setCurrent: false (GOU-3610)', async () => {
    fetchMock.mockImplementation((request: string) =>
      Promise.resolve(
        request === '/api/categories'
          ? [{ id: 'category-1', verticalHomeUrl: '/dish-washers' }]
          : { id: 'category-1', attributesConfig: { configs: [] } }
      )
    )

    const { useCategories } = await import('./useCategories')
    const { selectCategoryBySlug, currentCategory, activeCategoryId } =
      useCategories()

    const detail = await selectCategoryBySlug('dish-washers', {
      setCurrent: false,
    })

    expect(detail.id).toBe('category-1')
    expect(currentCategory.value).toBeNull()
    expect(activeCategoryId.value).toBeNull()
  })

  it('clears the shared error when a new try at the detail succeeds (GOU-4982)', async () => {
    fetchMock
      .mockRejectedValueOnce(new Error('Backend down'))
      .mockResolvedValue({ id: 'category-1' })

    const { useCategories } = await import('./useCategories')
    const { error, fetchCategoryById } = useCategories()

    await expect(fetchCategoryById('category-1')).rejects.toThrow(
      'Backend down'
    )
    expect(error.value).toBe('Backend down')

    await fetchCategoryById('category-1')
    expect(error.value).toBeNull()
  })

  it('keeps the caches out of the serialized state (GOU-2698)', async () => {
    fetchMock.mockImplementation((request: string) =>
      Promise.resolve(
        request === '/api/categories'
          ? [{ id: 'category-1', verticalHomeUrl: '/dish-washers' }]
          : { id: 'category-1', impactScoreConfig: { audit: {} } }
      )
    )

    const { useCategories } = await import('./useCategories')
    await useCategories().selectCategoryBySlug('dish-washers')

    expect([...stateStore.keys()]).not.toContain('category-detail-cache')
    expect([...stateStore.keys()]).not.toContain('categories-list-cache')
    expect(
      (globalThis as Record<string, unknown>)['category-detail-cache']
    ).toBe(undefined)

    // A second composable instance is served by the module cache.
    fetchMock.mockClear()
    await useCategories().fetchCategoryById('category-1')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('keys the caches by edition, not by raw host (GOU-2698)', async () => {
    fetchMock.mockResolvedValue([{ id: 'category-1' }])
    const { useCategories } = await import('./useCategories')

    headersState.current = { host: 'unknown-1.example' }
    await useCategories().fetchCategories()
    headersState.current = { host: 'unknown-2.example' }
    await useCategories().fetchCategories()
    headersState.current = { 'x-forwarded-host': 'nudger.fr' }
    await useCategories().fetchCategories()

    // Unknown hosts and the French host share a single entry.
    expect(fetchMock).toHaveBeenCalledTimes(1)

    // Another edition has its own entry.
    const { configureEditionHosts } = await import('~~/shared/utils/editions')
    configureEditionHosts('nudger.at=de-AT')
    try {
      headersState.current = { host: 'nudger.at' }
      await useCategories().fetchCategories()
      expect(fetchMock).toHaveBeenCalledTimes(2)
    } finally {
      configureEditionHosts('')
    }
  })
  it('reloads the list and the detail once the 5 min TTL expires (GOU-3601)', async () => {
    vi.useFakeTimers()
    try {
      fetchMock.mockImplementation((request: string) =>
        Promise.resolve(
          request === '/api/categories'
            ? [{ id: 'category-1', verticalHomeUrl: '/dish-washers' }]
            : { id: 'category-1' }
        )
      )
      const { useCategories, CATEGORIES_CACHE_TTL_MS } =
        await import('./useCategories')
      expect(CATEGORIES_CACHE_TTL_MS).toBe(5 * 60 * 1000)

      await useCategories().fetchCategories()
      await useCategories().fetchCategoryById('category-1')
      expect(fetchMock).toHaveBeenCalledTimes(2)

      // Just before expiry: both entries are served from the module cache.
      vi.advanceTimersByTime(CATEGORIES_CACHE_TTL_MS - 1)
      await useCategories().fetchCategories()
      await useCategories().fetchCategoryById('category-1')
      expect(fetchMock).toHaveBeenCalledTimes(2)

      // After expiry: both are reloaded.
      vi.advanceTimersByTime(1)
      await useCategories().fetchCategories()
      await useCategories().fetchCategoryById('category-1')
      expect(fetchMock).toHaveBeenCalledTimes(4)
    } finally {
      vi.useRealTimers()
    }
  })
})
