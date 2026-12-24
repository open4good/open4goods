import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'
import { HOST_DOMAIN_LANGUAGE_MAP } from '~~/shared/utils/domain-language'
import ProductHero from './ProductHero.vue'

type CompareListBlockReason =
  'limit-reached' | 'vertical-mismatch' | 'missing-identifier'

vi.mock('~/stores/useProductCompareStore', () => {
  let isSelected = false

  return {
    MAX_COMPARE_ITEMS: 4,
    useProductCompareStore: () => ({
      canAddProduct: () => ({
        success: true,
        reason: undefined as CompareListBlockReason | undefined,
      }),
      hasProduct: () => isSelected,
      toggleProduct: () => {
        isSelected = !isSelected
      },
    }),
  }
})

const createI18nInstance = () =>
  createI18n({
    legacy: false,
    locale: 'fr-FR',
    messages: {
      'fr-FR': {
        product: {
          hero: {
            breadcrumbAriaLabel: 'Breadcrumb',
            brandLabel: 'Marque :',
            missingBreadcrumbTitle: 'Missing',
            gtinTooltip: 'GTIN country',
            compare: {
              add: 'Add to compare',
              label: 'Add to compare',
              selected: 'Selected',
              remove: 'Remove',
              limitReached: 'Limit',
              differentCategory: 'Different',
              missingIdentifier: 'Missing identifier',
            },
            moreCharacteristics: 'More characteristics',
          },
        },
      },
    },
  })

const stubs = {
  CategoryNavigationBreadcrumbs: defineComponent({
    name: 'CategoryNavigationBreadcrumbsStub',
    props: {
      items: { type: Array, default: () => [] },
      ariaLabel: { type: String, default: '' },
    },
    setup(props) {
      return () =>
        h(
          'nav',
          { class: 'breadcrumbs-stub', 'aria-label': props.ariaLabel },
          (props.items as { title: string }[]).map(item =>
            h('span', { class: 'breadcrumb-item' }, item.title)
          )
        )
    },
  }),
  ImpactScore: defineComponent({
    name: 'ImpactScoreStub',
    setup() {
      return () => h('div', { class: 'impact-score-stub' }, 'impact')
    },
  }),
  ProductHeroVerdict: defineComponent({
    name: 'ProductHeroVerdictStub',
    props: {
      impactScore: { type: Number, default: null },
    },
    setup(props) {
      return () =>
        h('div', {
          class: 'verdict-stub',
          'data-score': String(props.impactScore),
        })
    },
  }),
  ProductHeroAlternative: defineComponent({
    name: 'ProductHeroAlternativeStub',
    setup() {
      return () => h('div', { class: 'alternative-stub' })
    },
  }),
  ProductHeroGallery: defineComponent({
    name: 'ProductHeroGalleryStub',
    setup() {
      return () => h('div', { class: 'gallery-stub' }, 'gallery')
    },
  }),
  ProductHeroPricing: defineComponent({
    name: 'ProductHeroPricingStub',
    setup() {
      return () => h('div', { class: 'pricing-stub' }, 'pricing')
    },
  }),
  ProductAttributeSourcingLabel: defineComponent({
    name: 'ProductAttributeSourcingLabelStub',
    props: {
      value: { type: String, default: '' },
      sourcing: { type: Object, default: null },
      enableTooltip: { type: Boolean, default: true },
    },
    setup(_, { slots }) {
      return () =>
        h(
          'span',
          { class: 'attribute-sourcing-stub' },
          slots.default?.({ displayValue: 'value', displayHtml: '' })
        )
    },
  }),
  NuxtImg: defineComponent({
    name: 'NuxtImgStub',
    props: {
      src: { type: String, default: '' },
      alt: { type: String, default: '' },
    },
    setup(props) {
      return () =>
        h('img', { class: 'nuxt-img-stub', src: props.src, alt: props.alt })
    },
  }),

  'v-tooltip': defineComponent({
    name: 'VTooltipStub',
    props: { text: { type: String, default: '' } },
    setup(_, { slots }) {
      return () =>
        h('div', { class: 'v-tooltip-stub' }, [
          slots.activator?.({ props: {} }),
          slots.default?.(),
        ])
    },
  }),
  'v-btn': defineComponent({
    name: 'VBtnStub',
    props: { disabled: { type: Boolean, default: false } },
    setup(props, { slots, attrs }) {
      return () =>
        h(
          'button',
          {
            class: ['v-btn-stub', attrs.class],
            disabled: props.disabled,
            'aria-pressed': attrs['aria-pressed'] as boolean | undefined,
            'aria-label': attrs['aria-label'] as string | undefined,
            title: attrs.title as string | undefined,
            onClick: attrs.onClick as ((event: MouseEvent) => void) | undefined,
          },
          slots.default?.()
        )
    },
  }),
  'v-icon': defineComponent({
    name: 'VIconStub',
    props: { icon: { type: String, default: '' } },
    setup(props) {
      return () => h('span', { class: 'v-icon-stub' }, props.icon)
    },
  }),
}

const baseProduct: ProductDto = {
  names: { pageTitle: 'Television orbit 43 pouces lcd' },
  identity: { brand: 'Orbit', model: 'X1', bestName: 'Orbit X1' },
  base: {
    bestName: 'Orbit X1',
    gtinInfo: {
      countryName: 'France',
      countryFlagUrl: 'https://flag.example/fr.png',
    },
  },
}

const mountComponent = async () =>
  mountSuspended(ProductHero, {
    props: {
      product: baseProduct,
      breadcrumbs: [{ title: 'Category' }],
      popularAttributes: [],
      hasCategory: true,
    },
    global: {
      plugins: [createI18nInstance()],
      stubs,
    },
  })

describe('ProductHero', () => {
  it('renders a single h1 carrying the brand and model only', async () => {
    const wrapper = await mountSuspended(ProductHero, {
      props: {
        product: {
          ...baseProduct,
          names: { pageTitle: 'ELECTROLUX E62LB200S' },
          identity: { brand: 'ELECTROLUX', model: 'E62LB200S' },
        },
        breadcrumbs: [{ title: 'Category' }],
        popularAttributes: [],
        hasCategory: true,
      },
      global: {
        plugins: [createI18nInstance()],
        stubs,
      },
    })

    const headings = wrapper.findAll('h1')
    expect(headings).toHaveLength(1)
    expect(headings[0]?.text()).toBe('ELECTROLUX E62LB200S')
  })

  describe('link to the brand page (GOU-4664)', () => {
    const mountWithSlug = (brandSlug?: string | null) =>
      mountSuspended(ProductHero, {
        props: {
          product: {
            ...baseProduct,
            identity: {
              brand: 'CONTINENTAL EDISON',
              model: 'CELED55',
              brandSlug,
            },
          },
          breadcrumbs: [{ title: 'Category' }],
          popularAttributes: [],
          hasCategory: true,
        },
        global: { plugins: [createI18nInstance()], stubs },
      })

    afterEach(() => {
      HOST_DOMAIN_LANGUAGE_MAP.localhost = 'fr'
    })

    it('links the brand through the slug of front-api', async () => {
      // Not the slug the name would give: it must come from the API as is.
      const wrapper = await mountWithSlug('edison-served-slug')

      const line = wrapper.get('[data-test="product-hero-brand"]')
      expect(line.text().replace(/\s+/g, ' ')).toBe(
        'Marque : CONTINENTAL EDISON'
      )
      expect(line.get('a').attributes('href')).toBe(
        '/marques/edison-served-slug'
      )
      expect(line.get('a').text()).toBe('CONTINENTAL EDISON')
      // The h1 stays free of links.
      expect(wrapper.find('h1 a').exists()).toBe(false)
    })

    it.each([undefined, null, '', '  '])(
      'has no link to a brand page with the slug %j',
      async brandSlug => {
        const wrapper = await mountWithSlug(brandSlug)

        expect(wrapper.find('[data-test="product-hero-brand"]').exists()).toBe(
          false
        )
        expect(wrapper.html()).not.toContain('/marques/')
        expect(wrapper.get('h1').text()).not.toBe('')
      }
    )

    it('has no link to a brand page outside the French edition', async () => {
      // No host is mapped to English since GOU-2696: the edition is simulated.
      HOST_DOMAIN_LANGUAGE_MAP.localhost = 'en'
      const wrapper = await mountWithSlug('continental-edison')

      expect(wrapper.html()).not.toContain('/marques/')
    })
  })

  it.each([
    [
      'the sub-category',
      [
        { title: 'Accueil', link: '/' },
        { title: 'Téléviseurs', link: 'televiseurs' },
        { title: '65 pouces', link: '/televiseurs/televiseur-65-pouces' },
      ],
      ['/', '/televiseurs', '/televiseurs/televiseur-65-pouces'],
    ],
    [
      'the category without a sub-category',
      [
        { title: 'Accueil', link: '/' },
        { title: 'Téléviseurs', link: '/televiseurs' },
      ],
      ['/', '/televiseurs'],
    ],
  ])(
    'links every crumb, down to %s (GOU-5106)',
    async (_, breadcrumbs, hrefs) => {
      const { CategoryNavigationBreadcrumbs: _stub, ...otherStubs } = stubs
      const wrapper = await mountSuspended(ProductHero, {
        props: {
          product: baseProduct,
          breadcrumbs,
          popularAttributes: [],
          hasCategory: true,
        },
        global: { plugins: [createI18nInstance()], stubs: otherStubs },
      })

      const trail = wrapper.get('nav.product-hero__breadcrumbs')
      expect(trail.findAll('li')).toHaveLength(hrefs.length)
      expect(trail.findAll('a').map(link => link.attributes('href'))).toEqual(
        hrefs
      )
      expect(trail.find('[aria-current]').exists()).toBe(false)
    }
  )

  it('renders correctly', async () => {
    const wrapper = await mountComponent()

    expect(wrapper.get('.product-hero__title').text()).toContain(
      'Television ORBIT 43 pouces lcd'
    )
    expect(wrapper.find('.product-hero__buy').exists()).toBe(true)
    expect(wrapper.find('.product-hero__decision').exists()).toBe(true)

    expect(
      wrapper.findComponent({ name: 'ProductHeroBackgroundStub' }).exists()
    ).toBe(false)

    // Default product has no images, so gallery should be hidden
    expect(wrapper.find('.product-hero__media').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('scrolls to the attributes section from the more characteristics link', async () => {
    const scrollToMock = vi.fn()
    const attributesSection = document.createElement('section')
    attributesSection.id = 'caracteristiques'
    document.body.appendChild(attributesSection)

    Object.defineProperty(attributesSection, 'getBoundingClientRect', {
      value: () => ({
        top: 400,
        left: 0,
        right: 0,
        bottom: 0,
        width: 0,
        height: 0,
        x: 0,
        y: 0,
        toJSON: () => ({}),
      }),
    })

    Object.defineProperty(window, 'scrollY', {
      configurable: true,
      value: 100,
    })

    vi.stubGlobal('scrollTo', scrollToMock)

    const wrapper = await mountComponent()
    const button = wrapper.find('.product-hero__more-characteristics')

    expect(button.exists()).toBe(true)
    await button.trigger('click')

    expect(scrollToMock).toHaveBeenCalledWith({ top: 380, behavior: 'smooth' })

    document.body.removeChild(attributesSection)
    vi.unstubAllGlobals()
    await wrapper.unmount()
  })

  it('renders gallery when images are present', async () => {
    const productWithImages: ProductDto = {
      ...baseProduct,
      resources: {
        images: [
          {
            url: 'https://example.com/image.jpg',
            width: 1000,
            height: 1000,
          },
        ],
      },
    }

    const wrapper = await mountSuspended(ProductHero, {
      props: {
        product: productWithImages,
        breadcrumbs: [{ title: 'Category' }],
        popularAttributes: [],
        hasCategory: true,
      },
      global: {
        plugins: [createI18nInstance()],
        stubs,
      },
    })

    expect(wrapper.find('.product-hero__media').exists()).toBe(true)
    await wrapper.unmount()
  })

  it('hands the impact score to the verdict, shown once', async () => {
    const wrapper = await mountSuspended(ProductHero, {
      props: {
        product: baseProduct,
        breadcrumbs: [{ title: 'Category' }],
        popularAttributes: [],
        hasCategory: true,
        impactScore: 14,
      },
      global: { plugins: [createI18nInstance()], stubs },
    })

    const verdict = wrapper.get('.verdict-stub')
    expect(verdict.attributes('data-score')).toBe('14')
    expect(wrapper.findAll('.impact-score-stub')).toHaveLength(0)
    await wrapper.unmount()
  })

  it('shows no alternative card without a category to compare in', async () => {
    const wrapper = await mountComponent()

    expect(wrapper.find('.alternative-stub').exists()).toBe(false)
    await wrapper.unmount()
  })
})
