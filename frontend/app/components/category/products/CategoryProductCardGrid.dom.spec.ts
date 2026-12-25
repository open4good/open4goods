import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import type { Pinia } from 'pinia'
import { createI18n } from 'vue-i18n'
import type { I18n } from 'vue-i18n'
import { computed, h } from 'vue'
import type { Component } from 'vue'
import { createVuetify } from 'vuetify'
import type { ProductDto } from '~~/shared/api-client'
import { useProductCompareStore } from '~/stores/useProductCompareStore'

const trackEventMock = vi.hoisted(() => vi.fn())
vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({ trackEvent: trackEventMock }),
}))

vi.mock('~/composables/usePluralizedTranslation', () => ({
  usePluralizedTranslation: () => ({
    translatePlural: (_key: string, count: number) => `${count}`,
  }),
}))

const createStub = (tag: string): Component => ({
  inheritAttrs: false,
  setup(_props, { slots, attrs }) {
    return () => h(tag, attrs, slots.default?.())
  },
})

const VBtnStub: Component = {
  inheritAttrs: false,
  props: {
    disabled: Boolean,
  },
  emits: ['click'],
  setup(props, { slots, attrs, emit }) {
    return () =>
      h(
        'button',
        {
          ...attrs,
          type: 'button',
          disabled: props.disabled,
          onClick: (event: MouseEvent) => {
            if (props.disabled) {
              event.preventDefault()
              return
            }
            emit('click', event)
          },
        },
        slots.default?.()
      )
  },
}

const VTooltipStub: Component = {
  inheritAttrs: false,
  setup(_props, { slots, attrs }) {
    return () =>
      h('div', attrs, [slots.activator?.({ props: {} }), slots.default?.()])
  },
}

const CompareToggleStub: Component = {
  inheritAttrs: false,
  props: {
    product: {
      type: Object,
      required: true,
    },
    size: {
      type: String,
      default: 'comfortable',
    },
  },
  setup(props) {
    const store = useProductCompareStore()
    const isSelected = computed(() =>
      store.hasProduct(props.product as ProductDto)
    )
    const isDisabled = computed(() => {
      if (isSelected.value) {
        return false
      }

      return !store.canAddProduct(props.product as ProductDto).success
    })

    const toggle = () => {
      if (isDisabled.value) {
        return
      }

      store.toggleProduct(props.product as ProductDto)
    }

    return () =>
      h('button', {
        type: 'button',
        'data-test': 'category-product-compare',
        disabled: isDisabled.value,
        onClick: toggle,
      })
  },
}

type VuetifyInstance = ReturnType<typeof createVuetify>

let pinia: Pinia
let i18n: I18n
let vuetify: VuetifyInstance

const mountGrid = async (
  products: ProductDto[],
  extraProps: Record<string, unknown> = {}
) => {
  const module = await import('./CategoryProductCardGrid.vue')
  const CategoryProductCardGrid = module.default

  return mount(CategoryProductCardGrid, {
    props: { products, ...extraProps },
    global: {
      plugins: [pinia, i18n, vuetify],
      stubs: {
        VRow: createStub('div'),
        VCol: {
          name: 'VCol',
          inheritAttrs: false,
          props: ['cols', 'sm', 'md', 'lg', 'xl'],
          setup(_props, { slots, attrs }) {
            return () => h('div', attrs, slots.default?.())
          },
        },
        ProductCard: {
          name: 'ProductCard',
          props: {
            product: { type: Object, required: true },
            popularAttributes: Array,
            sortField: String,
            fieldMetadata: Object,
            size: String,
            maxAttributes: Number,
            showAttributeIcons: Boolean,
            disabled: Boolean,
            nofollowLinks: Boolean,
            isPriority: Boolean,
          },
          components: {
            ImpactScore: {
              name: 'ImpactScore',
              props: ['score', 'max'],
              template:
                '<div class="impact-score-stub" :data-score="score" :data-max="max"></div>',
            },
            ProductPriceRows: {
              name: 'ProductPriceRows',
              template:
                '<div class="product-price-rows-stub"><div v-if="product.offers?.bestNewOffer" class="product-price-rows__row product-price-rows__row--new"></div><div v-if="product.offers?.bestOccasionOffer" class="product-price-rows__row product-price-rows__row--occasion"></div></div>',
              props: ['product'],
            },
            CompareToggleButton: CompareToggleStub,
          },
          template: `
            <div class="product-card" :class="{ 'product-card--disabled': disabled }" :rel="nofollowLinks ? 'nofollow' : undefined">
              <a href="/p" class="product-card__overlay-link" data-list-product-link />
              <div class="product-card__media">
                <ImpactScore v-if="product.scores?.scores?.ECOSCORE" :score="product.scores.scores.ECOSCORE.value || 0" :max="20" />
              </div>
              <div class="product-card__body">
                <ProductPriceRows :product="product" />
              </div>
              <CompareToggleButton :product="product" size="compact" />
            </div>
          `,
        },
        VCard: createStub('div'),
        VCardItem: createStub('div'),
        VImg: createStub('div'),
        VSkeletonLoader: createStub('div'),
        VChip: createStub('div'),
        VTooltip: VTooltipStub,
        VBtn: VBtnStub,
        VIcon: createStub('i'),
        ImpactScore: {
          name: 'ImpactScore',
          props: ['score', 'max'],
          template:
            '<div class="impact-score-stub" :data-score="score" :data-max="max"></div>',
        },
        NuxtLink: createStub('a'),
        CompareToggleButton: CompareToggleStub,
        ProductPriceRows: {
          name: 'ProductPriceRows',
          template:
            '<div class="product-price-rows-stub"><div v-if="product.offers?.bestNewOffer" class="product-price-rows__row product-price-rows__row--new"></div><div v-if="product.offers?.bestOccasionOffer" class="product-price-rows__row product-price-rows__row--occasion"></div></div>',
          props: ['product'],
        },
      },
    },
  })
}

const buildProduct = (overrides: Partial<ProductDto> = {}): ProductDto => ({
  gtin: overrides.gtin ?? 1,
  base: {
    vertical: overrides.base?.vertical ?? 'electronics',
    bestName: overrides.base?.bestName ?? 'Example product',
  },
  identity: {
    bestName: overrides.identity?.bestName ?? 'Example product',
  },
  resources: {
    coverImagePath: overrides.resources?.coverImagePath,
  },
  offers: overrides.offers,
  names: overrides.names,
  scores: overrides.scores,
  attributes: overrides.attributes,
  datasources: overrides.datasources,
  slug: overrides.slug,
  fullSlug: overrides.fullSlug,
})

describe('CategoryProductCardGrid', () => {
  beforeEach(() => {
    pinia = createPinia()
    setActivePinia(pinia)
    localStorage.clear()
    vuetify = createVuetify()
    i18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: {
        'fr-FR': {
          category: {
            products: {
              untitledProduct: 'Untitled product',
              notRated: 'Not rated yet',
              priceUnavailable: 'Price unavailable',
              conditions: {
                new: 'New',
                occasion: 'Occasion',
                unknown: 'Unknown',
                other: 'Other ({condition})',
              },
              pricing: {
                newOfferLabel: 'New',
                occasionOfferLabel: 'Second-hand',
                bestOfferLabel: 'Best',
                conditionLabel: 'Condition: {condition}',
                trends: {
                  decrease: 'Price decrease',
                  increase: 'Price increase',
                  stable: 'Price stable',
                },
              },
              compare: {
                addToList: 'Add to compare',
                removeFromList: 'Remove from compare',
                limitReached: 'Maximum reached {count}',
                differentCategory:
                  'Only compare products from the same category.',
                missingIdentifier: 'Cannot compare this product.',
              },
            },
          },
          common: {
            boolean: {
              true: 'Yes',
              false: 'No',
            },
          },
        },
      },
    })
  })

  it('toggles a product in the compare list', async () => {
    const product = buildProduct({ gtin: 1001 })
    const wrapper = await mountGrid([product])
    const store = useProductCompareStore()

    const button = wrapper.get('[data-test="category-product-compare"]')

    await button.trigger('click')
    expect(store.items).toHaveLength(1)

    await button.trigger('click')
    expect(store.items).toHaveLength(0)
  })

  it('disables the compare button for incompatible categories', async () => {
    const first = buildProduct({
      gtin: 2001,
      base: { vertical: 'electronics' } as ProductDto['base'],
    })
    const other = buildProduct({
      gtin: 2002,
      base: { vertical: 'kitchen' } as ProductDto['base'],
    })

    const wrapper = await mountGrid([first, other])
    const store = useProductCompareStore()

    const buttons = wrapper.findAll('[data-test="category-product-compare"]')
    expect(buttons).toHaveLength(2)

    const firstButton = buttons[0]!
    const secondButton = buttons[1]!

    await firstButton.trigger('click')
    expect(store.items).toHaveLength(1)

    expect((secondButton.element as HTMLButtonElement).disabled).toBe(true)
  })

  it('applies disabled styling and nofollow links when requested', async () => {
    const product = buildProduct({ fullSlug: '/products/demo' })
    const wrapper = await mountGrid([product], {
      isCategoryDisabled: true,
      nofollowLinks: true,
    })

    const card = wrapper.get('.product-card')
    expect(card.classes()).toContain('product-card--disabled')
    expect(card.attributes('rel')).toBe('nofollow')
  })

  it('renders new and occasion prices in the microtable layout', async () => {
    const product = buildProduct({
      offers: {
        bestNewOffer: { price: 1068, currency: 'EUR', shortPrice: '1068 €' },
        bestOccasionOffer: { price: 690, currency: 'EUR', shortPrice: '690 €' },
      } as ProductDto['offers'],
    })

    const wrapper = await mountGrid([product])

    // Check implementation of microtable
    const pricingTable = wrapper.findComponent({ name: 'ProductPriceRows' })
    expect(pricingTable.exists()).toBe(true)

    const cells = wrapper.findAll('.product-price-rows__row')
    expect(cells).toHaveLength(2)

    // Check classes for specific offer types
    expect(wrapper.find('.product-price-rows__row--new').exists()).toBe(true)
    expect(wrapper.find('.product-price-rows__row--occasion').exists()).toBe(
      true
    )
  })

  it('renders impact score directly on 0-20 scale', async () => {
    const product = buildProduct({
      scores: {
        scores: {
          ECOSCORE: {
            value: 12,
          },
        },
      },
    })

    const wrapper = await mountGrid([product])

    const impactScore = wrapper.findComponent({ name: 'ImpactScore' })
    expect(impactScore.exists()).toBe(true)
    expect(impactScore.props('score')).toBe(12) // value passed directly, already on 0-20 scale
    expect(impactScore.props('max')).toBe(20)
  })

  it('renders the first four cards as priority images by default', async () => {
    const products = Array.from({ length: 6 }, (_, index) =>
      buildProduct({ gtin: index + 1 })
    )
    const wrapper = await mountGrid(products)

    expect(
      wrapper
        .findAllComponents({ name: 'ProductCard' })
        .map(card => card.props('isPriority'))
    ).toEqual([true, true, true, true, false, false])
  })

  // GOU-4313: the cards of an article widget competed with the featured image.
  it('renders no priority card when priorityCount is 0', async () => {
    const products = Array.from({ length: 3 }, (_, index) =>
      buildProduct({ gtin: index + 1 })
    )
    const wrapper = await mountGrid(products, { priorityCount: 0 })

    expect(
      wrapper
        .findAllComponents({ name: 'ProductCard' })
        .map(card => card.props('isPriority'))
    ).toEqual([false, false, false])
  })

  it('follows the window breakpoints by default', async () => {
    const wrapper = await mountGrid([buildProduct()], { size: 'small' })

    expect(wrapper.classes()).toContain(
      'category-product-card-grid--layout-viewport'
    )
    expect(wrapper.findComponent({ name: 'VCol' }).props()).toMatchObject({
      cols: '12',
      sm: 6,
      md: 4,
      lg: 3,
      xl: 2,
    })
  })

  // GOU-3627: in a 552px article column, lg=3 squeezed the cards to ~120px.
  it('leaves the columns to the container width in container layout', async () => {
    const wrapper = await mountGrid([buildProduct()], {
      size: 'small',
      layout: 'container',
    })

    expect(wrapper.classes()).toContain(
      'category-product-card-grid--layout-container'
    )
    const columnProps = wrapper.findComponent({ name: 'VCol' }).props()
    expect(columnProps.cols).toBe('12')
    expect([
      columnProps.sm,
      columnProps.md,
      columnProps.lg,
      columnProps.xl,
    ]).toEqual([undefined, undefined, undefined, undefined])
  })

  // GOU-4305
  it('sends list-product-click with the rank of the clicked card', async () => {
    trackEventMock.mockReset()
    const products = [buildProduct({ gtin: 1 }), buildProduct({ gtin: 2 })]
    const untracked = await mountGrid(products)
    await untracked.find('[data-list-product-link]').trigger('click')
    const wrapper = await mountGrid(products, {
      listTracking: { pageType: 'guide', vertical: 'tv' },
    })

    await wrapper
      .find('[data-test="category-product-compare"]')
      .trigger('click')
    await wrapper
      .find('[data-list-position="2"] [data-list-product-link]')
      .trigger('click')

    expect(trackEventMock.mock.calls).toEqual([
      [
        'list-product-click',
        { props: { pageType: 'guide', position: 2, vertical: 'tv' } },
      ],
    ])
  })
})
