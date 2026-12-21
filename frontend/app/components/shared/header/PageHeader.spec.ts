import { describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick, ref } from 'vue'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import PageHeader from './PageHeader.vue'

describe('PageHeader', () => {
  describe('DA v1 banner (bandeau-en-tete.md, choice 9 A)', () => {
    // `/questions` renders its own h1 above the hub: the banner title follows headingLevel (GOU-4203).
    it('renders the banner title at the given heading level', async () => {
      const wrapper = await mountSuspended(PageHeader, {
        props: { title: 'Questions', headingLevel: 'h2' },
      })

      const banner = wrapper.get('[data-testid="page-banner"]')
      expect(banner.find('h1').exists()).toBe(false)
      expect(banner.get('h2.page-banner__title').text()).toBe('Questions')
      expect(banner.attributes('aria-labelledby')).toBe(
        banner.get('h2').attributes('id')
      )
      // Under the h1 of its page, not under the app bar: it must not run under the corners of the bar.
      expect(banner.classes()).toContain('page-banner--detached')
    })

    it('renders the white banner with a rule: no eyebrow, no background, one action', async () => {
      const wrapper = await mountSuspended(PageHeader, {
        props: {
          title: 'Rechercher',
          eyebrow: 'Explorer le catalogue',
          subtitle: 'Parmi 11 264 produits évalués',
          meta: '3 produits comparés',
          background: 'image',
          backgroundImageAssetKey: 'contactBackground',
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
      expect(banner.classes()).not.toContain('page-banner--detached')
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

      // Every block sits in the page column, `.page-banner__inner`, centred in the 1 200 px column of the
      // page while the banner background stays full width (GOU-4010; measured by tests/ci/page-banner-v1).
      const column = banner.get('.page-banner__inner')
      expect(column.element.parentElement).toBe(banner.element)
      for (const block of [
        '.page-banner__breadcrumbs',
        'h1',
        '.page-banner__meta',
        '.page-banner__intro',
        '.page-banner__action',
      ]) {
        expect(column.find(block).exists()).toBe(true)
      }

      // Without breadcrumbs from the page, the trail is Accueil › page title.
      const crumbs = banner.findAll('.category-navigation-breadcrumbs__item')
      expect(crumbs.map(crumb => crumb.text().replace('›', '').trim())).toEqual(
        ['Accueil', 'Rechercher']
      )
      expect(crumbs[0]!.get('a').attributes('href')).toBe('/')
    })

    it('keeps the breadcrumbs of the page and moves its media under the banner', async () => {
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
    // `/comparer` adds its back link once the products load: the banner must render a slot that appears late (GOU-4690).
    it('renders an action slot added after the first render', async () => {
      const showAction = ref(false)
      const Host = defineComponent({
        setup: () => () =>
          h(
            PageHeader,
            { title: 'Comparateur' },
            showAction.value
              ? { actions: () => h('a', { class: 'late-action' }, 'Retour') }
              : {}
          ),
      })
      const wrapper = await mountSuspended(Host)
      expect(wrapper.find('.page-banner__action').exists()).toBe(false)

      showAction.value = true
      await nextTick()

      expect(wrapper.get('.page-banner__action .late-action').text()).toBe(
        'Retour'
      )
    })
  })
})
