import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'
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

const MESSAGES: Record<string, MessageTree> = {
  'fr-FR': frFR,
  'en-US': enUS,
  'de-AT': deAT,
}

const state = vi.hoisted(() => ({
  locale: 'fr-FR',
  verticals: [] as object[],
}))

mockNuxtImport('useI18n', () => () => ({
  t: (key: string) => lookup(MESSAGES[state.locale]!, key),
  locale: { value: state.locale },
}))
mockNuxtImport('useLocalePath', () => () => (path: string) => path)
mockNuxtImport('useSeoMeta', () => vi.fn())
mockNuxtImport('useAsyncData', () => async () => ({
  data: { value: state.verticals },
}))

const stub = (name: string) =>
  defineComponent({ name, setup: () => () => h('div', { class: name }) })

const mountPage = async () => {
  const component = (await import('./index.vue')).default
  return mountSuspended(component, {
    global: {
      stubs: {
        ImpactScoreHero: stub('ImpactScoreHero'),
        ImpactScore: stub('ImpactScoreDemo'),
        ImpactScoreNote: stub('ImpactScoreNoteDemo'),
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

const SECTION_IDS = [
  'what',
  'methodology',
  'not',
  'read',
  'colour',
  'limits',
  'history',
]

describe.each([
  ['fr-FR', frFR, "Ce que c'est"],
  ['en-US', enUS, 'What it is'],
])('/impact-score page (%s)', (locale, messages, firstTitle) => {
  it('renders the 7 blocks in order, with the example and the history link', async () => {
    state.locale = locale
    const wrapper = await mountPage()
    const ids = wrapper
      .findAll('section[id]')
      .map(section => section.attributes('id'))
    expect(ids).toEqual(SECTION_IDS)

    const titles = wrapper.findAll('h2').map(h2 => h2.text())
    expect(titles[0]).toBe(firstTitle)
    expect(wrapper.find('.ImpactScoreDemo').exists()).toBe(true)
    expect(wrapper.find('a[href="/impact-score/versions"]').exists()).toBe(true)

    const text = wrapper.text()
    const page = (messages as unknown as { impactScorePage: MessageTree })
      .impactScorePage
    expect(text).toContain(lookup(page, 'what.rating'))
    expect(text).toContain(
      lookup(messages as MessageTree, 'components.impactScore.v2.disclaimer')
    )
  })

  it('colour block after "how to read", titled, with its 3 paragraphs and 5 pastilles (GOU-4200)', async () => {
    state.locale = locale
    const wrapper = await mountPage()
    const ids = wrapper
      .findAll('section[id]')
      .map(section => section.attributes('id'))
    expect(ids).toEqual(SECTION_IDS)

    const section = wrapper.find('#colour')
    const page = (messages as unknown as { impactScorePage: MessageTree })
      .impactScorePage
    expect(section.attributes('aria-labelledby')).toBe(
      'impact-score-colour-title'
    )
    expect(section.find('h2#impact-score-colour-title').text()).toBe(
      lookup(page, 'colour.title')
    )
    const paragraphs = section.findAll('p').map(p => p.text())
    expect(paragraphs).toEqual(
      ['rank', 'update', 'neutral'].map(key => lookup(page, `colour.${key}`))
    )
    expect(section.findAll('.ImpactScoreNoteDemo')).toHaveLength(5)
  })

  it('does not use removed wording', () => {
    const page = JSON.stringify(
      (messages as unknown as { impactScorePage: MessageTree }).impactScorePage
    )
    expect(page).not.toMatch(
      /éco-?score|eco-?score|vérifié|verified|La planète/i
    )
  })
})

describe('/impact-score anchors and links to the method pages (GOU-5335)', () => {
  afterEach(() => {
    state.locale = 'fr-FR'
    state.verticals = []
  })

  it.each(['fr-FR', 'de-AT', 'en-US'])(
    'has one translated "On this page" entry per section, in order (%s)',
    async locale => {
      state.locale = locale
      const wrapper = await mountPage()

      const entries = wrapper.findAll('.impact-score-toc a')
      expect(entries.map(entry => entry.attributes('href'))).toEqual(
        wrapper
          .findAll('section')
          .map(section => `#${section.attributes('id')}`)
      )
      expect(entries).toHaveLength(7)
      expect(wrapper.text()).not.toContain('impactScorePage.')
    }
  )

  it('sends to the method page of each category for its criteria', async () => {
    state.verticals = [
      {
        id: 'tv',
        enabled: true,
        verticalHomeTitle: 'Téléviseurs',
        verticalHomeUrl: 'televiseurs',
      },
    ]
    const wrapper = await mountPage()

    const section = wrapper.find('#methodology')
    expect(section.text()).toContain(
      'Les critères de chaque catégorie, avec leur poids, sont détaillés sur sa page méthode.'
    )
    expect(section.find('a[href="/televiseurs/ecoscore"]').text()).toBe(
      'Téléviseurs'
    )
  })

  it('says the categories are coming when none is open', async () => {
    const wrapper = await mountPage()

    expect(wrapper.find('#methodology nav').exists()).toBe(false)
    expect(wrapper.find('#methodology').text()).toContain(
      frFR.impactScorePage.sections.methodology.empty
    )
  })
})
