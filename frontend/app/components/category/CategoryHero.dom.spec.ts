import { mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createVuetify } from 'vuetify'
import type { CategoryBreadcrumbItemDto } from '~~/shared/api-client'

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
  breadcrumbs?: CategoryBreadcrumbItemDto[]
  rightInfoCard?: { title?: string; body?: string; mdiIcon?: string } | null
  subcategories?: Array<{ id?: string; slug?: string; h1Title?: string }>
  parentUrl?: string | null
  banner?: 'plain' | 'gradient'
  compact?: boolean
  sentence?: string | null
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
  })

  // GOU-5129
  it('shows the sentence as plain text, in place of the description', async () => {
    const wrapper = await mountComponent({
      title: 'TVs',
      description: 'Compare **TVs**.',
      sentence: '1,234 products: compare the price.',
    })

    expect(wrapper.get('.page-banner__intro').text()).toBe(
      '1,234 products: compare the price.'
    )
    expect(wrapper.find('.mdc-stub').exists()).toBe(false)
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

    const descriptionStrong = wrapper.get('.page-banner__intro strong')
    expect(descriptionStrong.text()).toBe('built-in dishwashers')
    expect(wrapper.get('.category-hero__info-title').text()).toBe(
      'Did you know?'
    )
    expect(wrapper.get('.category-hero__info-body strong').text()).toBe(
      'installation flexible'
    )
    expect(wrapper.get('.category-hero__info-icon').classes()).toContain(
      'mdi-lightbulb-on-outline'
    )
  })

  describe('DA v1 banner', () => {
    it('renders the plain banner by default: breadcrumb before the h1, no image', async () => {
      const wrapper = await mountComponent({
        title: 'TVs ImpactScore',
        description: 'How we rate **TVs**.',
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
      expect(wrapper.find('img, .v-img').exists()).toBe(false)
      expect(wrapper.get('.page-banner__intro strong').text()).toBe('TVs')
      expect(
        wrapper
          .get('.page-banner__breadcrumbs')
          .element.compareDocumentPosition(wrapper.get('h1').element) &
          Node.DOCUMENT_POSITION_FOLLOWING
      ).toBeTruthy()
    })

    it('renders the gradient banner picked by the page, with « All » as the current chip', async () => {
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

  // GOU-4714: the compact banner folds the card (2 lines under 600 px, 3 above), opened by its toggle at every width
  // when the text is cut (GOU-4817).
  describe('compact', () => {
    const card = { title: 'The all-rounder', body: 'Fits most living rooms.' }
    const toggle = '[data-testid="category-hero-info-toggle"]'
    const mountCard = (
      rightInfoCard: typeof card | { title: string },
      compact = true
    ) => mountComponent({ title: '55 inch TVs', rightInfoCard, compact })
    // jsdom lays nothing out: the clamped body reports the heights it would have.
    const layOut = (scrollHeight: number, clientHeight = 66) => {
      vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockReturnValue(
        scrollHeight
      )
      vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockReturnValue(
        clientHeight
      )
    }

    afterEach(() => {
      vi.restoreAllMocks()
    })

    it('shows no toggle unless compact, nor on a card without body', async () => {
      const plain = await mountCard(card, false)
      const bodyless = await mountCard({ title: card.title })

      expect(plain.classes()).not.toContain('category-hero--compact')
      expect(plain.find(toggle).exists()).toBe(false)
      expect(bodyless.find(toggle).exists()).toBe(false)
    })

    it('opens the cut card with a button whose name follows its state', async () => {
      layOut(110)
      const wrapper = await mountCard(card)

      expect(wrapper.classes()).toContain('category-hero--compact')
      const button = wrapper.get(toggle)
      const body = wrapper.get('.category-hero__info-body')
      expect(button.element.tagName).toBe('BUTTON')
      expect(button.classes()).not.toContain(
        'category-hero__info-toggle--unused'
      )
      expect(button.attributes('aria-label')).toBe(
        'category.hero.infoCardToggle'
      )
      expect(button.attributes('aria-controls')).toBe(body.attributes('id'))
      expect(button.attributes('aria-expanded')).toBe('false')

      await button.trigger('click')
      expect(button.attributes('aria-expanded')).toBe('true')
      expect(button.attributes('aria-label')).toBe(
        'category.hero.infoCardCollapse'
      )
      expect(body.classes()).toContain('category-hero__info-body--expanded')

      await button.trigger('click')
      expect(button.attributes('aria-expanded')).toBe('false')
      expect(button.attributes('aria-label')).toBe(
        'category.hero.infoCardToggle'
      )
    })

    it('keeps the toggle out of sight when the text fits', async () => {
      layOut(66)
      const wrapper = await mountCard(card)

      expect(wrapper.get(toggle).classes()).toContain(
        'category-hero__info-toggle--unused'
      )
    })
  })
})
