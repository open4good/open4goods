import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import type { AttributeConfigDto, ProductDto } from '~~/shared/api-client'

vi.mock('~/composables/usePluralizedTranslation', () => ({
  usePluralizedTranslation: () => ({
    translatePlural: (_key: string, count: number) => `${count}`,
  }),
}))

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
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

  describe('DA v1 note', () => {
    const ranked = buildProduct({
      base: { vertical: 'tv' },
      scores: {
        scores: { ECOSCORE: { value: 14.2 } },
        impactScore: { status: 'RATED', level: 'excellent' },
      } as ProductDto['scores'],
    })

    it('renders the list pastille with its level', async () => {
      const wrapper = await mountList([ranked])

      const note = wrapper.get('.impact-score-note')
      expect(note.classes()).toContain('impact-score-note--list')
      expect(note.attributes('data-level')).toBe('excellent')
    })
  })
})
