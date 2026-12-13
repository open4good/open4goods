import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi, beforeEach } from 'vitest'
import { defineComponent, h } from 'vue'

import enUS from '../../../i18n/locales/en-US.json'
import frFR from '../../../i18n/locales/fr-FR.json'

type MessageTree = { readonly [key: string]: unknown }

const lookup = (tree: MessageTree, key: string): string => {
  const value = key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        node && typeof node === 'object'
          ? (node as MessageTree)[part]
          : undefined,
      tree
    )
  return typeof value === 'string' ? value : key
}

const state = vi.hoisted(() => ({ locale: 'fr-FR' }))

mockNuxtImport('useI18n', () => () => ({
  t: (key: string) =>
    lookup((state.locale === 'fr-FR' ? frFR : enUS) as MessageTree, key),
  locale: { value: state.locale },
}))
mockNuxtImport('useLocalePath', () => () => (path: string) => path)
mockNuxtImport('useSeoMeta', () => vi.fn())
mockNuxtImport('useHead', () => vi.fn())
mockNuxtImport('useCanonicalUrl', () => () => ({ value: null }))

const mountPage = async () => {
  const component = (await import('./versions.vue')).default
  return mountSuspended(component, {
    global: {
      stubs: {
        NuxtLink: defineComponent({
          props: { to: { type: String, default: '' } },
          setup:
            (props, { slots }) =>
            () =>
              h('a', { href: props.to }, slots.default?.()),
        }),
      },
    },
  })
}

// designV1Enabled is on by default (GOU-4203): the cases below cover the current themes unless they turn it on.
beforeEach(() => {
  useRuntimeConfig().public.designV1Enabled = false
})

describe.each([
  ['fr-FR', frFR],
  ['en-US', enUS],
])('/impact-score/versions page (%s)', (locale, messages) => {
  it('shows V2 in force since 16/11 and V1 alongside, without "not yet in force"', async () => {
    state.locale = locale
    const wrapper = await mountPage()
    const v2 = wrapper.find('#v2')
    expect(v2.exists()).toBe(true)
    expect(v2.find('time').attributes('datetime')).toBe('2026-11-16')
    expect(v2.text()).toContain(
      lookup(messages as MessageTree, 'impactScoreVersionsPage.partial')
    )
    expect(wrapper.find('#v1').exists()).toBe(true)
    expect(wrapper.text()).not.toMatch(
      /pas encore en vigueur|not yet in force|annoncée|announced/i
    )
  })
})

describe('/impact-score/versions page banner (GOU-4006)', () => {
  afterEach(() => {
    useRuntimeConfig().public.designV1Enabled = false
  })

  it('keeps the back link and its h1 when designV1Enabled is off', async () => {
    state.locale = 'fr-FR'
    const wrapper = await mountPage()

    expect(wrapper.find('[data-testid="page-banner"]').exists()).toBe(false)
    expect(wrapper.get('nav a').attributes('href')).toBe('/impact-score')
    expect(wrapper.findAll('h1')).toHaveLength(1)
  })

  it('renders the white banner with a rule when designV1Enabled is on', async () => {
    state.locale = 'fr-FR'
    useRuntimeConfig().public.designV1Enabled = true
    const wrapper = await mountPage()

    const banner = wrapper.get('[data-testid="page-banner"]')
    expect(banner.classes()).toContain('page-banner--plain')
    expect(wrapper.findAll('h1')).toHaveLength(1)
    expect(banner.get('h1').text()).toBe(
      lookup(frFR as MessageTree, 'impactScoreVersionsPage.title')
    )
    const crumbs = banner.findAll('.category-navigation-breadcrumbs__item')
    expect(crumbs.map(crumb => crumb.text().replace('›', '').trim())).toEqual([
      'Accueil',
      "L'Impact Score",
      lookup(frFR as MessageTree, 'impactScoreVersionsPage.title'),
    ])
    expect(wrapper.text()).not.toContain(
      lookup(frFR as MessageTree, 'impactScoreVersionsPage.backLink')
    )
  })
})
