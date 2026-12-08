import { afterEach, describe, expect, it } from 'vitest'
import { h } from 'vue'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import PageHeader from './PageHeader.vue'

// The components read the flag in setup: set it on the test app's runtime config.
const setDesignV1 = (enabled: boolean) => {
  useRuntimeConfig().public.designV1Enabled = enabled
}

describe('PageHeader', () => {
  afterEach(() => {
    setDesignV1(false)
  })

  it('renders the themed background image with a high fetch priority (GOU-3586)', async () => {
    const wrapper = await mountSuspended(PageHeader, {
      props: {
        title: 'Rechercher',
        background: 'image',
        backgroundImageAssetKey: 'searchBackground',
      },
    })

    const img = wrapper.get('.page-header__background-image')
    expect(img.attributes('src')).toMatch(/search.*\.svg/)
    expect(img.attributes('loading')).toBe('eager')
    expect(img.attributes('fetchpriority')).toBe('high')
    expect(img.attributes('alt')).toBe('')
    expect(wrapper.find('[data-testid="page-banner"]').exists()).toBe(false)
  })

  describe('with designV1Enabled (bandeau-en-tete.md, choice 9 A)', () => {
    it('renders the white banner with a rule: no eyebrow, no background, one action', async () => {
      setDesignV1(true)
      const wrapper = await mountSuspended(PageHeader, {
        props: {
          title: 'Rechercher',
          eyebrow: 'Explorer le catalogue',
          subtitle: 'Parmi 11 264 produits évalués',
          meta: '3 produits comparés',
          background: 'image',
          backgroundImageAssetKey: 'searchBackground',
          primaryCta: {
            label: 'Comparer',
            href: '/comparer',
            ariaLabel: 'Comparer',
          },
        },
        slots: { default: () => h('form', { class: 'search-form' }) },
      })

      const banner = wrapper.get('[data-testid="page-banner"]')
      expect(banner.classes()).toContain('page-banner--plain')
      expect(banner.get('h1').text()).toBe('Rechercher')
      expect(banner.attributes('aria-labelledby')).toBe(
        banner.get('h1').attributes('id')
      )
      expect(banner.get('.page-banner__meta').text()).toBe(
        '3 produits comparés'
      )
      expect(banner.get('.page-banner__intro').text()).toBe(
        'Parmi 11 264 produits évalués'
      )
      expect(banner.find('.page-banner__action .search-form').exists()).toBe(
        true
      )
      // The default slot wins over the primaryCta fallback: one action only.
      expect(banner.text()).not.toContain('Comparer')
      expect(wrapper.text()).not.toContain('Explorer le catalogue')
      expect(wrapper.find('img').exists()).toBe(false)

      // Without breadcrumbs from the page, the trail is Accueil › page title.
      const crumbs = banner.findAll('.category-navigation-breadcrumbs__item')
      expect(crumbs.map(crumb => crumb.text().replace('›', '').trim())).toEqual(
        ['Accueil', 'Rechercher']
      )
      expect(crumbs[0]!.get('a').attributes('href')).toBe('/')
    })

    it('keeps the breadcrumbs of the page and moves its media under the banner', async () => {
      setDesignV1(true)
      const wrapper = await mountSuspended(PageHeader, {
        props: {
          title: 'Open data',
          breadcrumbs: [
            { label: 'Accueil', href: '/' },
            { label: 'Open data' },
          ],
          layout: '2-columns',
          showMedia: true,
        },
        slots: { media: () => h('p', { class: 'media-card' }, 'Licence') },
      })

      const banner = wrapper.get('[data-testid="page-banner"]')
      expect(
        banner
          .findAll('.category-navigation-breadcrumbs__item')
          .map(crumb => crumb.text().replace('›', '').trim())
      ).toEqual(['Accueil', 'Open data'])
      expect(banner.find('.media-card').exists()).toBe(false)
      expect(wrapper.get('.page-header__v1-media .media-card').text()).toBe(
        'Licence'
      )
      expect(banner.find('.page-banner__intro').exists()).toBe(false)
      expect(banner.find('.page-banner__action').exists()).toBe(false)
    })
  })
})
