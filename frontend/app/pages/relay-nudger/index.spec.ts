import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'

import { configureEditionHosts } from '~~/shared/utils/editions'

import deAT from '../../../i18n/locales/de-AT.json'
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

const deMessages = flatten(
  (deAT as unknown as { relayNudger: MessageTree }).relayNudger,
  'relayNudger'
)

const { seoMetaSpy, headSpy, site } = vi.hoisted(() => ({
  site: {
    url: 'https://nudger.fr/',
    locale: 'fr-FR',
    messages: {} as Record<string, string>,
  },
  seoMetaSpy: vi.fn(),
  headSpy: vi.fn(),
}))

mockNuxtImport('useI18n', () => () => ({
  t: (key: string, params: Record<string, string> = {}) =>
    (site.messages[key] ?? key).replace(
      /\{(\w+)\}/gu,
      (match, name: string) => params[name] ?? match
    ),
  locale: { value: site.locale },
}))
mockNuxtImport('useRequestURL', () => () => new URL(site.url))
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
  beforeEach(() => {
    configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT,nudger.be=fr-BE')
    Object.assign(site, {
      url: 'https://nudger.fr/',
      locale: 'fr-FR',
      messages: frMessages,
    })
  })

  afterEach(() => configureEditionHosts(''))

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
      ['l1', 'l2', 'l3', 'l4', 'l5'].map(key =>
        frMessages[`relayNudger.copy.lines.${key}`]?.replace(
          '{domain}',
          'nudger.fr'
        )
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

  it.each([
    ['nudger.fr', 'fr-FR', frMessages, '/lave-vaisselles'],
    ['nudger.be', 'fr-BE', frMessages, '/lave-vaisselles'],
    ['nudger.at', 'de-AT', deMessages, '/geschirrspueler'],
  ])(
    'names %s in the links and the texts to copy, not in the licence credit (GOU-5562)',
    async (domain, locale, messages, categoryPath) => {
      Object.assign(site, { url: `https://${domain}/`, locale, messages })
      const wrapper = await mountPage()

      const share = wrapper.find('[data-testid="relay-section-share"]')
      const links = share.findAll('a')
      const urls = [`https://${domain}`, `https://${domain}${categoryPath}`]
      expect(links.map(link => link.attributes('href'))).toEqual(urls)
      expect(links.map(link => link.text())).toEqual(urls)

      const attribution = messages['relayNudger.data.attribution'] ?? ''
      expect(attribution).toContain('nudger.fr')
      expect(wrapper.text()).toContain(attribution)

      const texts = wrapper.text().replace(attribution, '')
      // Two links, UTM label, download link and lines 1, 4 and 5.
      expect(texts.match(/nudger\.[a-z]{2}/gu)).toEqual(Array(7).fill(domain))
      expect(texts).not.toContain('{domain}')
    }
  )

  it('declares its title, description and canonical', async () => {
    await mountPage()

    const seo = seoMetaSpy.mock.calls.at(-1)?.[0]
    expect(seo.title()).toBe(frMessages['relayNudger.seo.title'])
    expect(seo.description()).toBe(frMessages['relayNudger.seo.description'])
    const head = headSpy.mock.calls.at(-1)?.[0]()
    expect(head.link).toEqual([
      { rel: 'canonical', href: 'https://nudger.fr/relayer-nudger' },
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
