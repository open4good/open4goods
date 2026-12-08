import { mockNuxtImport } from '@nuxt/test-utils/runtime'
import { mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createVuetify } from 'vuetify'
import type { CategoryBreadcrumbItemDto } from '~~/shared/api-client'

const runtimeConfig = vi.hoisted(() => ({
  public: { designV1Enabled: false as boolean },
}))

mockNuxtImport('useRuntimeConfig', () => () => runtimeConfig)

vi.mock('vue-i18n', () => ({
  useI18n: () => ({
    t: (key: string) => {
      const map: Record<string, string> = {
        'category.hero.breadcrumbAriaLabel': 'Category navigation breadcrumb',
        'category.hero.missingBreadcrumbTitle': 'Category',
        'category.hero.allSubcategories': 'All',
      }

      return map[key] ?? key
    },
  }),
}))

interface MountProps {
  title: string
  description?: string | null
  image?: string | null
  breadcrumbs?: CategoryBreadcrumbItemDto[]
  eyebrow?: string | null
  showImage?: boolean
  rightInfoCard?: { title?: string; body?: string; mdiIcon?: string } | null
  subcategories?: Array<{ id?: string; slug?: string; h1Title?: string }>
  parentUrl?: string | null
  banner?: 'plain' | 'gradient'
}

describe('CategoryHero', () => {
  const vuetify = createVuetify()

  const mountComponent = async (props: MountProps) => {
    const module = await import('./CategoryHero.vue')
    const CategoryHero = module.default

    return mount(CategoryHero, {
      props,
      global: {
        plugins: [vuetify],
        stubs: {
          MDC: defineComponent({
            props: {
              value: { type: String, default: '' },
            },
            setup(props) {
              return () => {
                const parts = String(props.value).split(/(\*\*[^*]+\*\*)/g)

                return h(
                  'div',
                  { class: 'mdc-stub' },
                  parts.map(part =>
                    part.startsWith('**') && part.endsWith('**')
                      ? h('strong', part.slice(2, -2))
                      : part
                  )
                )
              }
            },
          }),
          VSheet: { template: '<div class="v-sheet"><slot /></div>' },
          VImg: {
            template: '<div class="v-img"><slot /></div>',
            props: ['src', 'alt', 'cover'],
          },
          VSkeletonLoader: { template: '<div class="v-skeleton" />' },
          NuxtLink: { template: '<a><slot /></a>' },
        },
      },
    })
  }

  it('renders hero title, description and breadcrumbs', async () => {
    const wrapper = await mountComponent({
      title: 'Energy efficient dishwashers',
      description:
        'Compare eco-designed dishwashers to reduce energy consumption.',
      image: 'https://cdn.example.com/hero.jpg',
      breadcrumbs: [
        { title: 'Home', link: '/' },
        { title: 'Appliances', link: '/appliances' },
      ],
    })

    expect(wrapper.get('h1').text()).toBe('Energy efficient dishwashers')
    expect(wrapper.text()).toContain(
      'Compare eco-designed dishwashers to reduce energy consumption.'
    )

    const breadcrumbItems = wrapper.findAll(
      '.category-navigation-breadcrumbs__item'
    )
    expect(breadcrumbItems).toHaveLength(2)
    const firstBreadcrumbLink = breadcrumbItems.at(0)?.find('a')
    expect(firstBreadcrumbLink?.text()).toBe('Home')

    const lastBreadcrumb = breadcrumbItems.at(1)
    expect(lastBreadcrumb?.find('a').exists()).toBe(false)
    expect(lastBreadcrumb?.text()).toContain('Appliances')

    const section = wrapper.get('section')
    expect(section.attributes('aria-labelledby')).toBeTruthy()
    expect(
      wrapper
        .get('.category-hero__title')
        .element.compareDocumentPosition(
          wrapper.get('.category-hero__breadcrumbs').element
        ) & Node.DOCUMENT_POSITION_FOLLOWING
    ).toBeTruthy()
  })

  it('renders markdown description and right info card through MDC', async () => {
    const wrapper = await mountComponent({
      title: 'Under-sink dishwashers',
      description: 'Compare **built-in dishwashers** for compact kitchens.',
      rightInfoCard: {
        title: 'Did you know?',
        body: 'Compact layouts keep **installation flexible**.',
        mdiIcon: 'mdi-lightbulb-on-outline',
      },
    })

    const descriptionStrong = wrapper.get('.category-hero__description strong')
    expect(descriptionStrong.text()).toBe('built-in dishwashers')
    expect(wrapper.get('.category-hero__info-title').text()).toBe(
      'Did you know?'
    )
    expect(wrapper.get('.category-hero__info-body strong').text()).toBe(
      'installation flexible'
    )
    expect(
      wrapper.get('.category-hero__info-icon .v-icon').classes()
    ).toContain('mdi-lightbulb-on-outline')
  })

  it('conditionally renders the image based on showImage prop', async () => {
    const defaultProps = {
      title: 'Test',
      image: 'https://example.com/image.jpg',
    }

    const wrapperWithImage = await mountComponent({
      ...defaultProps,
      showImage: true,
    })
    expect(wrapperWithImage.find('.category-hero__media').exists()).toBe(true)

    const wrapperWithoutImage = await mountComponent({
      ...defaultProps,
      showImage: false,
    })
    expect(wrapperWithoutImage.find('.category-hero__media').exists()).toBe(
      false
    )
  })

  it('centers the hero copy for solo and info-card layouts', async () => {
    const soloWrapper = await mountComponent({
      title: 'Centered category',
      showImage: false,
    })

    expect(soloWrapper.get('.category-hero__wrapper').classes()).toContain(
      'category-hero__wrapper--solo'
    )

    const infoWrapper = await mountComponent({
      title: 'Centered with info card',
      showImage: false,
      rightInfoCard: {
        title: 'Did you know?',
      },
    })

    const infoWrapperClasses = infoWrapper
      .get('.category-hero__wrapper')
      .classes()
    expect(infoWrapperClasses).not.toContain('category-hero__wrapper--solo')
    expect(infoWrapperClasses).toContain('category-hero__wrapper--info')
  })

  describe('with designV1Enabled', () => {
    afterEach(() => {
      runtimeConfig.public.designV1Enabled = false
    })

    it('keeps the current hero while the flag is off', async () => {
      const wrapper = await mountComponent({ title: 'TVs', banner: 'gradient' })

      expect(wrapper.find('.page-banner').exists()).toBe(false)
      expect(wrapper.find('.category-hero__wrapper').exists()).toBe(true)
    })

    it('renders the plain banner by default: breadcrumb before the h1, no image', async () => {
      runtimeConfig.public.designV1Enabled = true
      const wrapper = await mountComponent({
        title: 'TVs ImpactScore',
        description: 'How we rate **TVs**.',
        image: 'https://example.com/image.jpg',
        breadcrumbs: [
          { title: 'Home', link: '/' },
          { title: 'TVs', link: '/televiseurs' },
        ],
      })

      const banner = wrapper.get('.page-banner')
      expect(banner.classes()).toContain('page-banner--plain')
      expect(banner.attributes('aria-labelledby')).toBe(
        wrapper.get('h1').attributes('id')
      )
      expect(wrapper.find('.category-hero__media').exists()).toBe(false)
      expect(wrapper.find('.animate-in-up').exists()).toBe(false)
      expect(wrapper.get('.page-banner__intro strong').text()).toBe('TVs')
      expect(
        wrapper
          .get('.page-banner__breadcrumbs')
          .element.compareDocumentPosition(wrapper.get('h1').element) &
          Node.DOCUMENT_POSITION_FOLLOWING
      ).toBeTruthy()
    })

    it('renders the gradient banner picked by the page, with « All » as the current chip', async () => {
      runtimeConfig.public.designV1Enabled = true
      const wrapper = await mountComponent({
        title: 'TVs',
        banner: 'gradient',
        parentUrl: '/televiseurs/',
        subcategories: [
          { id: '1', slug: 'tv-32-pouces', h1Title: '32 inches' },
          { id: '2', slug: '', h1Title: 'No slug' },
        ],
      })

      expect(wrapper.get('.page-banner').classes()).toContain(
        'page-banner--gradient'
      )
      const chips = wrapper.findAll('.page-banner__chip')
      expect(chips.map(chip => chip.text())).toEqual(['All', '32 inches'])
      expect(chips.map(chip => chip.attributes('to'))).toEqual([
        '/televiseurs',
        '/televiseurs/tv-32-pouces',
      ])
      expect(chips[0]?.attributes('aria-current')).toBe('page')
      expect(chips[1]?.attributes('aria-current')).toBeUndefined()
    })

    it('puts the sub-category card in the banner aside', async () => {
      runtimeConfig.public.designV1Enabled = true
      const wrapper = await mountComponent({
        title: '32 inch TVs',
        banner: 'gradient',
        rightInfoCard: { title: 'Did you know?', body: 'Small **screens**.' },
      })

      const aside = wrapper.get('.page-banner__aside')
      expect(aside.get('.category-hero__info-title').text()).toBe(
        'Did you know?'
      )
      expect(aside.get('.category-hero__info-body strong').text()).toBe(
        'screens'
      )
      expect(wrapper.find('.page-banner__chips').exists()).toBe(false)
    })
  })
})
