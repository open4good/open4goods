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
  (frFR as unknown as { rankingPolicy: MessageTree }).rankingPolicy,
  'rankingPolicy'
)
const enMessages = flatten(
  (enUS as unknown as { rankingPolicy: MessageTree }).rankingPolicy,
  'rankingPolicy'
)

const translate = (key: string, params?: Record<string, unknown>) => {
  const message = frMessages[key] ?? key
  return params?.date ? message.replace('{date}', String(params.date)) : message
}

mockNuxtImport('useI18n', () => () => ({
  t: translate,
  locale: { value: 'fr-FR' },
}))
mockNuxtImport('useRequestURL', () => () => new URL('https://nudger.test/'))
mockNuxtImport('useSeoMeta', () => vi.fn())
mockNuxtImport('useHead', () => vi.fn())

const PageHeaderStub = defineComponent({
  name: 'PageHeader',
  props: { title: { type: String, default: '' } },
  setup(props) {
    return () => h('header', { class: 'page-header-stub' }, props.title)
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
      stubs: {
        PageHeader: PageHeaderStub,
        NuxtLink: NuxtLinkStub,
      },
    },
  })
}

describe('ranking and listing page (GOU-1995)', () => {
  it('renders every section with its translated text', async () => {
    const wrapper = await mountPage()

    for (const key of [
      'referencing',
      'remuneration',
      'defaultSort',
      'otherSorts',
      'search',
      'offers',
      'alternatives',
      'aiAssistants',
      'questionPages',
    ]) {
      const section = wrapper.find(
        `[data-testid="ranking-policy-section-${key}"]`
      )
      expect(section.exists()).toBe(true)
      expect(section.text()).toContain(
        frMessages[`rankingPolicy.sections.${key}.title`]
      )
    }

    expect(wrapper.text()).not.toContain('rankingPolicy.')
  })

  it('shows the update date and links to the Impact Score method, the AI assistant page and contact', async () => {
    const wrapper = await mountPage()

    expect(
      wrapper.find('[data-testid="ranking-policy-updated"]').text()
    ).toContain('30 décembre 2026')

    const hrefs = wrapper.findAll('a').map(link => link.attributes('href'))
    expect(hrefs).toContain('/impact-score')
    expect(hrefs).toContain('/assistant-ia')
    expect(hrefs).toContain('/contact')
  })

  it('describes the MCP server ranking (ADR 0022)', async () => {
    const wrapper = await mountPage()
    const section = wrapper.find(
      '[data-testid="ranking-policy-section-aiAssistants"]'
    )

    expect(section.attributes('id')).toBe('ai-assistants')
    for (const paragraph of ['p1', 'p2', 'p3']) {
      expect(section.text()).toContain(
        frMessages[`rankingPolicy.sections.aiAssistants.${paragraph}`]
      )
    }
  })

  it('describes the Top 5 of the category hubs, one line per model (GOU-4605)', async () => {
    const wrapper = await mountPage()
    const section = wrapper.find(
      '[data-testid="ranking-policy-section-defaultSort"]'
    )

    expect(section.text()).toContain(
      frMessages['rankingPolicy.sections.defaultSort.hubTop']
    )
  })

  it('describes the reserved first places of the default sort (GOU-5768)', async () => {
    const wrapper = await mountPage()
    const text = wrapper
      .get('[data-testid="ranking-policy-section-defaultSort"]')
      .text()

    expect(text).toContain(
      frMessages['rankingPolicy.sections.defaultSort.reservedPlaces']
    )
    // The rule of GOU-5744: 10 places, 80 % of the weight, no score changed, air conditioners aside.
    expect(text).toContain('les 10 premières places sont réservées')
    expect(text).toContain('au moins 80 % du poids total des critères')
    expect(text).toContain('Elle ne change aucune note')
    expect(text).toContain('sauf les climatiseurs')
    expect(
      enMessages['rankingPolicy.sections.defaultSort.reservedPlaces']
    ).toContain('the first 10 places are reserved')
    // A list "best rated first" no longer claims the order of the scores alone.
    expect(frMessages['rankingPolicy.sections.alternatives.p2']).not.toContain(
      'meilleur Impact Score'
    )
  })

  describe('brand ranking of a category (GOU-4664)', () => {
    const selector = '[data-testid="ranking-policy-section-brands"]'

    it('is described', async () => {
      const wrapper = await mountPage()

      const text = wrapper.get(selector).text()
      for (const paragraph of ['p1', 'p2']) {
        expect(text).toContain(
          frMessages[`rankingPolicy.sections.brands.${paragraph}`]
        )
      }
      // Same products as the category page: `SearchService.verticalProductsQuery`.
      expect(text).toContain('proposés par au moins un marchand référencé')
    })

    it('describes the best rated products of a brand page (GOU-5589)', async () => {
      const wrapper = await mountPage()

      const text = wrapper.get(selector).text()
      expect(text).toContain(frMessages['rankingPolicy.sections.brands.p3'])
      expect(text).toContain('au plus 5 produits')
      expect(text).toContain('une seule fiche par modèle')
      // A duplicate group holds pages without proof: never "the same product".
      expect(text).toContain('que nous rattachons au même modèle')
      expect(text).not.toContain('reconnues comme le même produit')
      expect(text).toContain('Aucune commission')
    })
  })

  it('has the same keys in fr-FR and en-US', () => {
    expect(Object.keys(enMessages).sort()).toEqual(
      Object.keys(frMessages).sort()
    )
    for (const value of [
      ...Object.values(frMessages),
      ...Object.values(enMessages),
    ]) {
      expect(value.trim()).not.toBe('')
    }
  })

  it('keeps the public text free of generic environmental claims', () => {
    const text = [
      ...Object.values(frMessages),
      ...Object.values(enMessages),
    ].join(' ')

    expect(text).not.toMatch(/[ée]cologique|responsable|eco-friendly|green/i)
  })
})
