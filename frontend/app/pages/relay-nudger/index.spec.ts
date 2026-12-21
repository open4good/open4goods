import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'

import enUS from '../../../i18n/locales/en-US.json'
import frFR from '../../../i18n/locales/fr-FR.json'

type MessageTree = { [key: string]: string | MessageTree }

const flatten = (tree: MessageTree, prefix = ''): Record<string, string> =>
  Object.entries(tree).reduce<Record<string, string>>((acc, [key, value]) => {
    const path = prefix ? `${prefix}.${key}` : key
    if (typeof value === 'string') {
      acc[path] = value
    } else {
      Object.assign(acc, flatten(value, path))
    }
    return acc
  }, {})

const frMessages = flatten(
  (frFR as unknown as { relayNudger: MessageTree }).relayNudger,
  'relayNudger'
)
const enMessages = flatten(
  (enUS as unknown as { relayNudger: MessageTree }).relayNudger,
  'relayNudger'
)

const { seoMetaSpy, headSpy } = vi.hoisted(() => ({
  seoMetaSpy: vi.fn(),
  headSpy: vi.fn(),
}))

mockNuxtImport('useI18n', () => () => ({
  t: (key: string) => frMessages[key] ?? key,
  locale: { value: 'fr-FR' },
}))
mockNuxtImport('useRequestURL', () => () => new URL('https://nudger.test/'))
mockNuxtImport('useSeoMeta', () => seoMetaSpy)
mockNuxtImport('useHead', () => headSpy)

const PageHeaderStub = defineComponent({
  name: 'PageHeader',
  props: { title: { type: String, default: '' } },
  setup(props) {
    return () => h('header', h('h1', props.title))
  },
})

const NuxtLinkStub = defineComponent({
  name: 'NuxtLink',
  props: { to: { type: String, default: '' } },
  setup(props, { slots }) {
    return () => h('a', { href: props.to }, slots.default?.())
  },
})

const mountPage = async () => {
  const component = (await import('./index.vue')).default
  return mountSuspended(component, {
    global: {
      stubs: { PageHeader: PageHeaderStub, NuxtLink: NuxtLinkStub },
    },
  })
}

describe('relay Nudger page (GOU-4791)', () => {
  it('renders the H1, the three sections and the five lines to copy', async () => {
    const wrapper = await mountPage()

    expect(wrapper.find('h1').text()).toBe('Relayer Nudger')
    for (const key of ['share', 'data', 'contact']) {
      const section = wrapper.find(`[data-testid="relay-section-${key}"]`)
      expect(section.find('h2').text()).toBe(
        frMessages[`relayNudger.${key}.title`]
      )
    }
    const lines = wrapper.findAll('[data-testid="relay-copy-block"] li')
    expect(lines.map(line => line.text())).toEqual(
      ['l1', 'l2', 'l3', 'l4', 'l5'].map(
        key => frMessages[`relayNudger.copy.lines.${key}`]
      )
    )
    expect(wrapper.text()).not.toContain('relayNudger.')
  })

  it('links the corrected category, open data, open source and contact pages', async () => {
    const wrapper = await mountPage()
    const hrefs = wrapper.findAll('a').map(link => link.attributes('href'))

    expect(hrefs).toEqual(
      expect.arrayContaining([
        'https://nudger.fr',
        'https://nudger.fr/lave-vaisselles',
        '/opendata',
        '/opensource',
        '/contact',
      ])
    )
    expect(wrapper.text()).toContain(
      '?utm_source=<nom-du-relais>&utm_medium=relais'
    )
  })

  it('declares its title, description and canonical', async () => {
    await mountPage()

    const seo = seoMetaSpy.mock.calls.at(-1)?.[0]
    expect(seo.title()).toBe(frMessages['relayNudger.seo.title'])
    expect(seo.description()).toBe(frMessages['relayNudger.seo.description'])
    const head = headSpy.mock.calls.at(-1)?.[0]()
    expect(head.link).toEqual([
      { rel: 'canonical', href: 'https://nudger.test/relayer-nudger' },
    ])
  })

  it('carries no hard-coded catalogue volume and the same keys in fr-FR and en-US', () => {
    expect(Object.keys(enMessages).sort()).toEqual(
      Object.keys(frMessages).sort()
    )
    for (const value of Object.values(frMessages)) {
      expect(value).not.toMatch(/\d+\s*(millions?|M\b)/u)
    }
  })
})
