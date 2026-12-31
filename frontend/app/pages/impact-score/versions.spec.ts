import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'

import deAT from '../../../i18n/locales/de-AT.json'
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

const catalogues: Record<string, MessageTree> = {
  'fr-FR': frFR,
  'en-US': enUS,
  'de-AT': deAT,
}

const state = vi.hoisted(() => ({ locale: 'fr-FR' }))

mockNuxtImport('useI18n', () => () => ({
  t: (key: string) => lookup(catalogues[state.locale]!, key),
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

describe.each([
  ['fr-FR', /sont donc en version 2/, /n'est plus en vigueur/],
  ['en-US', /are therefore on version 2/, /no longer in force/],
  ['de-AT', /Damit sind alle .* in Version 2/, /nicht mehr in Kraft/],
])('/impact-score/versions page (%s)', (locale, allOnV2, v1Ended) => {
  it('shows V2 in force on every rated category and V1 as ended (GOU-5807)', async () => {
    state.locale = locale
    const wrapper = await mountPage()
    const v2 = wrapper.find('#v2')
    expect(v2.exists()).toBe(true)
    expect(v2.find('time').attributes('datetime')).toBe('2026-11-16')
    expect(v2.text()).toMatch(allOnV2)
    expect(wrapper.get('#v1').text()).toMatch(v1Ended)
    expect(wrapper.text()).not.toContain('impactScoreVersionsPage.')
    expect(wrapper.text()).not.toMatch(
      /pas encore en vigueur|not yet in force|annoncée|announced/i
    )
  })
})

describe('/impact-score/versions page banner (GOU-4006)', () => {
  it('renders the white banner with a rule', async () => {
    state.locale = 'fr-FR'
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
  })
})
