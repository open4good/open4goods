import { mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi, beforeEach } from 'vitest'
import { defineComponent, h } from 'vue'
import type { AttributeConfigDto, ProductDto } from '~~/shared/api-client'

vi.mock('~/composables/usePluralizedTranslation', () => ({
  usePluralizedTranslation: () => ({
    translatePlural: (_key: string, count: number) => `${count}`,
  }),
}))

vi.mock('vue-i18n', () => ({
  useI18n: () => ({
    t: (key: string) => key,
    te: () => true,
    n: (value: number) => String(value),
    locale: { value: 'en-US' },
  }),
}))

const VListStub = defineComponent({
  name: 'VList',
  setup(_, { attrs, slots }) {
    return () => h('div', attrs, slots.default?.())
  },
})

const VListItemStub = defineComponent({
  name: 'VListItem',
  setup(_, { attrs, slots }) {
    return () =>
      h('div', { ...attrs, 'data-test': 'product-row' }, [
        slots.prepend?.(),
        slots.default?.(),
      ])
  },
})

const NuxtLinkStub = defineComponent({
  name: 'NuxtLink',
  props: {
    to: { type: String, default: undefined },
  },
  setup(props, { attrs, slots }) {
    return () => h('a', { ...attrs, href: props.to }, slots.default?.())
  },
})

const VAvatarStub = defineComponent({
  name: 'VAvatar',
  setup(_, { slots }) {
    return () => h('div', { 'data-test': 'product-avatar' }, slots.default?.())
  },
})

const VImgStub = defineComponent({
  name: 'ProductImage',
  props: {
    src: { type: String, default: undefined },
    alt: { type: String, default: '' },
  },
  setup(props) {
    return () =>
      h('img', {
        src: props.src,
        alt: props.alt,
        'data-test': 'product-image',
      })
  },
})

const mountList = async (products: ProductDto[]) => {
  const module = await import('./CategoryProductListView.vue')
  const CategoryProductListView = module.default
  const popularAttributes: AttributeConfigDto[] = [
    {
      key: 'DIAGONALE_POUCES',
      name: 'Screen size',
      suffix: '"',
      filteringType: 'NUMERIC',
    } as AttributeConfigDto,
  ]

  return mount(CategoryProductListView, {
    props: {
      products,
      popularAttributes,
      sortField: 'attributes.indexed.DIAGONALE_POUCES.numericValue',
      fieldMetadata: {
        'attributes.indexed.DIAGONALE_POUCES.numericValue': {
          mapping: 'attributes.indexed.DIAGONALE_POUCES.numericValue',
          title: 'Screen size',
        },
      },
    },
    global: {
      stubs: {
        VList: VListStub,
        VListItem: VListItemStub,
        NuxtLink: NuxtLinkStub,
        VAvatar: VAvatarStub,
        ProductImage: VImgStub,
        VSkeletonLoader: true,
        ProductPriceRows: defineComponent({
          name: 'ProductPriceRows',
          setup() {
            return () => h('div', { 'data-test': 'price-rows' }, 'price')
          },
        }),
        ImpactScore: defineComponent({
          name: 'ImpactScore',
          setup() {
            return () => h('div', { 'data-test': 'impact-score' }, 'score')
          },
        }),
        CompareToggleButton: defineComponent({
          name: 'CompareToggleButton',
          props: {
            product: { type: Object, required: true },
          },
          setup() {
            return () =>
              h('button', {
                type: 'button',
                'data-test': 'product-compare-toggle',
              })
          },
        }),
      },
      mocks: {
        $t: (key: string) => key,
      },
    },
  })
}

const buildProduct = (overrides: Partial<ProductDto> = {}): ProductDto => ({
  gtin: overrides.gtin ?? 123,
  fullSlug: overrides.fullSlug ?? '/products/example',
  identity: {
    bestName: overrides.identity?.bestName ?? 'Example TV',
    brand: overrides.identity?.brand ?? 'Brand',
    model: overrides.identity?.model,
  },
  resources: overrides.resources ?? {
    coverImagePath: '/cover.jpg',
  },
  attributes: overrides.attributes ?? {
    indexedAttributes: {
      DIAGONALE_POUCES: {
        name: 'Screen size',
        value: '55',
        numericValue: 55,
      },
    },
  },
  scores: overrides.scores,
  base: overrides.base,
})

// designV1Enabled is on by default (GOU-4203): the cases below cover the current themes unless they turn it on.
beforeEach(() => {
  useRuntimeConfig().public.designV1Enabled = false
})

describe('CategoryProductListView', () => {
  it('renders dense product rows with link, image alt, sorted attribute, and compare toggle', async () => {
    const wrapper = await mountList([buildProduct()])

    expect(
      wrapper.get('[data-test="product-row-link"]').attributes('href')
    ).toBe('/products/example')
    expect(wrapper.get('[data-test="product-image"]').attributes('alt')).toBe(
      'Example TV'
    )
    expect(
      wrapper.get('.category-product-list__attribute--sorted').text()
    ).toContain('55\u00a0"')
    expect(wrapper.find('[data-test="product-compare-toggle"]').exists()).toBe(
      true
    )
  })

  it('keeps the price rows outside the product link', async () => {
    const wrapper = await mountList([buildProduct()])

    // The price rows render affiliate <a> elements: inside the product <a>
    // they would form invalid nested links that break SSR hydration.
    expect(wrapper.get('[data-test="product-row"]').element.tagName).toBe('DIV')
    expect(
      wrapper.get('[data-test="price-rows"]').element.closest('a')
    ).toBeNull()
    expect(
      wrapper.get('[data-test="product-row-link"]').element.children
    ).toHaveLength(0)
  })

  it('renders no product link when the product has no page', async () => {
    const wrapper = await mountList([buildProduct({ fullSlug: '' })])

    expect(wrapper.find('[data-test="product-row-link"]').exists()).toBe(false)
  })

  it('renders the not-rated fallback when a product has no impact score', async () => {
    const wrapper = await mountList([buildProduct({ scores: undefined })])

    expect(wrapper.find('[data-test="impact-score"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('category.products.notRated')
  })

  it('renders "not rated" for a V2 NOT_RATED product even when a score is present', async () => {
    const wrapper = await mountList([
      buildProduct({
        scores: {
          scores: { ECOSCORE: { value: 12, absolute: { value: 12 } } },
          impactScore: {
            status: 'NOT_RATED',
            notRatedReason: 'LOW_COVERAGE',
            currentMethodologyVersion: 2,
          },
        } as ProductDto['scores'],
      }),
    ])

    expect(wrapper.find('[data-test="impact-score"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('category.products.notRated')
  })

  describe('DA v1 note (designV1Enabled)', () => {
    const ranked = buildProduct({
      base: { vertical: 'tv' },
      scores: {
        scores: { ECOSCORE: { value: 14.2 } },
        impactScore: { status: 'RATED', level: 'excellent' },
      } as ProductDto['scores'],
    })

    afterEach(() => {
      useRuntimeConfig().public.designV1Enabled = false
    })

    it('renders the list pastille with its level when the flag is on', async () => {
      useRuntimeConfig().public.designV1Enabled = true
      const wrapper = await mountList([ranked])

      const note = wrapper.get('.impact-score-note')
      expect(note.classes()).toContain('impact-score-note--list')
      expect(note.attributes('data-level')).toBe('excellent')
      expect(wrapper.find('[data-test="impact-score"]').exists()).toBe(false)
    })

    it('keeps the current rendering when the flag is off', async () => {
      const wrapper = await mountList([ranked])

      expect(wrapper.find('.impact-score-note').exists()).toBe(false)
      expect(wrapper.find('[data-test="impact-score"]').exists()).toBe(true)
    })
  })
})
