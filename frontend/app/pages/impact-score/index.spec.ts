import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'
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
mockNuxtImport('useAsyncData', () => async () => ({ data: { value: [] } }))

const stub = (name: string) =>
  defineComponent({ name, setup: () => () => h('div', { class: name }) })

const mountPage = async () => {
  const component = (await import('./index.vue')).default
  return mountSuspended(component, {
    global: {
      stubs: {
        ImpactScoreHero: stub('ImpactScoreHero'),
        ImpactScoreMethodology: stub('ImpactScoreMethodology'),
        ImpactScoreAvailableCriteria: stub('ImpactScoreAvailableCriteria'),
        ImpactScoreDocsPanel: stub('ImpactScoreDocsPanel'),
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

describe.each([
  ['fr-FR', frFR, "Ce que c'est"],
  ['en-US', enUS, 'What it is'],
])('/impact-score page (%s)', (locale, messages, firstTitle) => {
  afterEach(() => {
    useRuntimeConfig().public.designV1Enabled = false
  })

  it('renders the 5 blocks in order, with the example and the history link', async () => {
    state.locale = locale
    useRuntimeConfig().public.designV1Enabled = false
    const wrapper = await mountPage()
    const ids = wrapper
      .findAll('section[id]')
      .map(section => section.attributes('id'))
    expect(ids).toEqual(['what', 'not', 'read', 'limits', 'history'])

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

  it('flag off: no colour block nor pastille (GOU-4200)', async () => {
    state.locale = locale
    useRuntimeConfig().public.designV1Enabled = false
    const wrapper = await mountPage()
    expect(wrapper.find('#colour').exists()).toBe(false)
    expect(wrapper.find('.ImpactScoreNoteDemo').exists()).toBe(false)
  })

  it('flag on: colour block after "how to read", titled, with its 3 paragraphs and 5 pastilles (GOU-4200)', async () => {
    state.locale = locale
    useRuntimeConfig().public.designV1Enabled = true
    const wrapper = await mountPage()
    const ids = wrapper
      .findAll('section[id]')
      .map(section => section.attributes('id'))
    expect(ids).toEqual(['what', 'not', 'read', 'colour', 'limits', 'history'])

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

describe('/impact-score colour block wording (GOU-4200)', () => {
  // The French text is published word for word from docs/design/note-et-score.md § 3.
  it('matches the proposed text of the design document', () => {
    const doc = readFileSync(
      // Vitest runs from the frontend root.
      resolve(process.cwd(), '../docs/design/note-et-score.md'),
      'utf8'
    )
    const quote = doc
      .slice(doc.indexOf('> **Que dit la couleur de la note ?**'))
      .split('\n\n')[0]!
    const paragraphs = quote
      .split(/\n>\s*\n/)
      .map(block => block.replace(/^>\s?/gm, '').replace(/\s+/g, ' ').trim())
    const colour = (frFR as unknown as { impactScorePage: MessageTree })
      .impactScorePage
    expect(paragraphs).toEqual([
      `**${lookup(colour, 'colour.title')}**`,
      lookup(colour, 'colour.rank'),
      lookup(colour, 'colour.update'),
      lookup(colour, 'colour.neutral'),
    ])
  })
})
