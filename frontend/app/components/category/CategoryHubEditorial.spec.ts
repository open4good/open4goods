import {
  mockNuxtImport,
  mountSuspended,
  registerEndpoint,
} from '@nuxt/test-utils/runtime'
import { readBody } from 'h3'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'

import CategoryHubEditorial from './CategoryHubEditorial.vue'
import type { ProductDto } from '~~/shared/api-client'
import type { CategoryHubDto } from '~~/shared/utils/category-hub'

const asyncDataState = vi.hoisted(() => ({
  // Runs the real loader against the registered endpoints instead of `value`.
  runLoader: false,
  failed: false,
  value: null as {
    hub: CategoryHubDto
    lastScoredAt: number | null
    nextRankedProducts?: ProductDto[]
  } | null,
}))
const headInputs = vi.hoisted(() => [] as unknown[])

mockNuxtImport(
  'useAsyncData',
  () => async (_key: string, loader: () => Promise<unknown>) => ({
    data: ref(asyncDataState.runLoader ? await loader() : asyncDataState.value),
    error: ref(asyncDataState.failed ? new Error('unread') : null),
  })
)
mockNuxtImport('useHead', () => (input: unknown) => {
  headInputs.push(input)
})

const faq = [1, 2, 3, 4].map(index => ({
  question: `Question ${index} ?`,
  answer: `Réponse ${index}.`,
}))

const hub = (overrides: Partial<CategoryHubDto> = {}): CategoryHubDto => ({
  verticalId: 'tv',
  language: 'fr',
  published: true,
  title: null,
  introHtml: '<p>Une intro <strong>éditoriale</strong>.</p>',
  faq,
  subCategories: ['televiseur-55-pouces', 'tv_65_inches', 'inconnue'],
  guides: [
    { slug: 'guide-existant', label: 'Guide existant' },
    { slug: 'guide-absent', label: 'Guide absent' },
  ],
  ...overrides,
})

const product = (
  index: number,
  score: number | null,
  model: { brand: string; model: string } | null = null
): ProductDto =>
  ({
    gtin: 1000 + index,
    fullSlug: `/televiseurs/${1000 + index}-tv-${index}`,
    identity: { bestName: `TV ${index}`, ...model },
    base: { bestName: `TV ${index}` },
    scores: {
      scores: score == null ? {} : { ECOSCORE: { value: score } },
    },
  }) as unknown as ProductDto

const defaultRanked = () => [
  ...[18, 17, 16, 15, 14, 13].map((score, index) => product(index + 1, score)),
  product(9, null),
]

const mountHub = (
  rankedProducts: ProductDto[] = defaultRanked(),
  fallbackText: string | null = null
) =>
  mountSuspended(CategoryHubEditorial, {
    props: {
      verticalId: 'tv',
      verticalHomeUrl: 'televiseurs',
      categoryName: 'Téléviseurs',
      subCategories: [
        {
          id: 'tv_55_inches',
          slug: 'televiseur-55-pouces',
          h1Title: 'TV 55 pouces',
        },
        {
          id: 'tv_65_inches',
          slug: 'televiseur-65-pouces',
          h1Title: 'TV 65 pouces',
        },
      ],
      guides: ['guide-existant'],
      rankedProducts,
      rankedTotal: 40,
      fallbackText,
    },
  })

// The last script list handed to useHead by the component.
const nextPageRequests = vi.hoisted(() => [] as unknown[])
registerEndpoint('/api/category-hubs/tv', () => ({ hub: hub() }))
registerEndpoint('/api/categories/tv/impact-score-stats', () => ({
  lastScoredAt: null,
}))
registerEndpoint('/api/products/cards', {
  method: 'POST',
  handler: async event => {
    nextPageRequests.push(await readBody(event))
    return {
      products: {
        data: [
          product(30, 12, { brand: 'OnePlus', model: 'Nord 6' }),
          product(31, 11, { brand: 'Fairphone', model: 'Gen. 6' }),
          product(32, 10, { brand: 'Fairphone', model: 'Gen 6' }),
          product(33, 9, { brand: 'Crosscall', model: 'Trekker-X5' }),
        ],
      },
    }
  },
})

const lastHeadScripts = () => {
  const input = headInputs.at(-1) as
    (() => { script: Array<{ type: string; innerHTML: string }> }) | undefined
  return input ? input().script : []
}

describe('CategoryHubEditorial', () => {
  beforeEach(() => {
    headInputs.length = 0
    nextPageRequests.length = 0
    asyncDataState.runLoader = false
    asyncDataState.failed = false
    asyncDataState.value = null
  })

  it('renders nothing and no JSON-LD when the vertical has no hub file', async () => {
    const wrapper = await mountHub()

    expect(wrapper.find('.category-hub').exists()).toBe(false)
    expect(lastHeadScripts()).toEqual([])
  })

  // GOU-5129
  it('shows the fallback text without a hub file only', async () => {
    const TEXT = 'Comparez les congélateurs.'
    const fallback = (wrapper: { findAll: (selector: string) => unknown[] }) =>
      wrapper.findAll('.category-hub__fallback').length

    const without = await mountHub(defaultRanked(), TEXT)
    expect(without.get('.category-hub__fallback').text()).toBe(TEXT)

    asyncDataState.failed = true
    expect(fallback(await mountHub(defaultRanked(), TEXT))).toBe(0)

    asyncDataState.failed = false
    asyncDataState.value = { hub: hub(), lastScoredAt: null }
    expect(fallback(await mountHub(defaultRanked(), TEXT))).toBe(0)
  })

  it('renders the intro, the 4 questions expanded, the dated Top 5 and the existing links', async () => {
    asyncDataState.value = {
      hub: hub(),
      lastScoredAt: Date.UTC(2026, 10, 24, 23, 30),
    }
    const wrapper = await mountHub()

    expect(wrapper.find('.category-hub__intro strong').text()).toBe(
      'éditoriale'
    )
    const questions = wrapper.findAll('.category-hub__faq-question')
    expect(questions.map(question => question.text())).toEqual(
      faq.map(item => item.question)
    )
    expect(wrapper.findAll('.category-hub__faq-answer')).toHaveLength(4)

    const top = wrapper.findAll('.category-hub__top-item')
    expect(top).toHaveLength(5)
    expect(top[0]!.find('a').attributes('href')).toBe('/televiseurs/1001-tv-1')
    // The date is the API timestamp, formatted in UTC (24 November, not 25).
    expect(wrapper.find('.category-hub__top-date').text()).toContain('24')

    const links = wrapper
      .findAll('.category-hub__links a')
      .map(link => link.attributes('href'))
    expect(links).toEqual([
      '/televiseurs/televiseur-55-pouces',
      '/televiseurs/televiseur-65-pouces',
      '/televiseurs/guide-existant',
    ])
    expect(wrapper.find('.category-hub__preview').exists()).toBe(false)
  })

  it('shows one line per model, the best ranked variant, then the next page products', async () => {
    const nord6 = (index: number, model: string) =>
      product(index, 18, { brand: 'OnePlus', model })
    asyncDataState.value = {
      hub: hub(),
      lastScoredAt: null,
      nextRankedProducts: [product(20, 12), product(21, 11)],
    }
    const wrapper = await mountHub([
      nord6(1, 'Nord 6'),
      nord6(2, 'NORD-6'),
      nord6(3, 'nord 6 '),
      product(4, 17, { brand: 'Crosscall', model: 'Stellar-M6' }),
      product(5, 16, { brand: 'Crosscall', model: 'Core-Z5' }),
      product(6, null),
    ])

    const hrefs = wrapper
      .findAll('.category-hub__top-item a')
      .map(link => link.attributes('href'))
    expect(hrefs).toEqual([
      '/televiseurs/1001-tv-1',
      '/televiseurs/1004-tv-4',
      '/televiseurs/1005-tv-5',
      '/televiseurs/1020-tv-20',
      '/televiseurs/1021-tv-21',
    ])
  })

  it('loads the next page of the ranking once when the first holds fewer than 5 models', async () => {
    asyncDataState.runLoader = true
    const wrapper = await mountHub([
      product(1, 18, { brand: 'OnePlus', model: 'Nord 6' }),
      product(2, 18, { brand: 'OnePlus', model: 'NORD-6' }),
      product(3, 17, { brand: 'Crosscall', model: 'Stellar-M6' }),
      product(4, 16, { brand: 'Crosscall', model: 'Core-Z5' }),
    ])

    expect(nextPageRequests).toEqual([
      {
        verticalId: 'tv',
        pageNumber: 1,
        pageSize: 24,
        sort: { sorts: [{ field: expect.any(String), order: 'desc' }] },
      },
    ])
    const hrefs = wrapper
      .findAll('.category-hub__top-item a')
      .map(link => link.attributes('href'))
    expect(hrefs).toEqual([
      '/televiseurs/1001-tv-1',
      '/televiseurs/1003-tv-3',
      '/televiseurs/1004-tv-4',
      '/televiseurs/1031-tv-31',
      '/televiseurs/1033-tv-33',
    ])
  })

  it('does not load another page when the first holds 5 models', async () => {
    asyncDataState.runLoader = true
    const wrapper = await mountHub()

    expect(nextPageRequests).toEqual([])
    expect(wrapper.findAll('.category-hub__top-item')).toHaveLength(5)
  })

  it('declares a FAQPage JSON-LD built from the visible questions', async () => {
    asyncDataState.value = { hub: hub(), lastScoredAt: null }
    const wrapper = await mountHub()

    const scripts = lastHeadScripts()
    expect(scripts).toHaveLength(1)
    expect(scripts[0]!.type).toBe('application/ld+json')
    const jsonLd = JSON.parse(scripts[0]!.innerHTML)
    expect(jsonLd['@type']).toBe('FAQPage')
    expect(jsonLd.mainEntity).toHaveLength(4)
    expect(
      jsonLd.mainEntity.map((entity: { name: string }) => entity.name)
    ).toEqual(
      wrapper.findAll('.category-hub__faq-question').map(node => node.text())
    )
    expect(jsonLd.mainEntity[0].acceptedAnswer).toEqual({
      '@type': 'Answer',
      text: 'Réponse 1.',
    })
    // Without the API date, the ranking stays undated: no date is built client side.
    expect(wrapper.find('.category-hub__top-date').exists()).toBe(false)
  })

  it('flags an unpublished hub served in preview', async () => {
    asyncDataState.value = {
      hub: hub({ published: false }),
      lastScoredAt: null,
    }
    const wrapper = await mountHub()

    expect(wrapper.find('.category-hub__preview').exists()).toBe(true)
  })
})
