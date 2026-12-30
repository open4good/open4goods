import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'

import CategoryResultsNote from './CategoryResultsNote.vue'
import deAT from '~~/i18n/locales/de-AT.json'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'

// Keys by default; the texts of a locale when a test sets `translate`.
const i18nState = vi.hoisted(() => ({
  translate: null as
    null | ((key: string, params?: Record<string, unknown>) => string),
  locale: 'fr-FR',
}))

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string, params?: Record<string, unknown>) =>
      i18nState.translate?.(key, params) ?? key,
    locale: ref(i18nState.locale),
  }),
}))

const NuxtLinkStub = defineComponent({
  name: 'NuxtLink',
  props: {
    to: { type: String, default: '' },
  },
  setup(props, { attrs, slots }) {
    return () => h('a', { ...attrs, href: props.to }, slots.default?.())
  },
})

const mountNote = (showNotRatedNotice?: boolean) =>
  mount(CategoryResultsNote, {
    props: showNotRatedNotice === undefined ? {} : { showNotRatedNotice },
    global: { stubs: { NuxtLink: NuxtLinkStub } },
  })

describe('CategoryResultsNote', () => {
  it('links the ranking and listing page (GOU-4708)', () => {
    const wrapper = mountNote()
    const link = wrapper.find('[data-testid="results-note-ranking-link"]')

    expect(wrapper.attributes('role')).toBe('note')
    expect(link.attributes('href')).toBe('/classement-et-referencement')
    expect(link.text()).toBe('category.products.rankingPolicyLink')
    expect(wrapper.text()).not.toContain(
      'components.impactScore.v2.notRatedAfterRated'
    )
  })

  it('explains the reserved places only when the category has some (GOU-5744)', () => {
    const selector = '[data-testid="results-note-reserved-places"]'
    const wrapper = mount(CategoryResultsNote, {
      props: { reservedPlaces: { places: 10, percent: 80 } },
      global: { stubs: { NuxtLink: NuxtLinkStub } },
    })

    expect(wrapper.get(selector).text()).toBe(
      'components.impactScore.v2.reservedPlaces'
    )
    expect(mountNote(true).find(selector).exists()).toBe(false)
  })

  // GOU-5766: English and German had never been read. The app is typed for fr-FR only: each locale is compiled under
  // that key, which goes through the same message parser.
  it.each([
    ['fr-FR', frFR, /^Les 10 premières places .* au moins 80 % du poids total/],
    ['en-US', enUS, /^The first 10 places .* at least 80% of the total weight/],
    [
      'de-AT',
      deAT,
      /^Die ersten 10 Plätze .* mindestens 80 % des Gesamtgewichts/,
    ],
  ])('reads the reserved places in %s', async (locale, messages, expected) => {
    const { createI18n } = await import('vue-i18n')
    const i18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: { 'fr-FR': messages },
    })
    i18nState.translate = (key, params) =>
      String(i18n.global.t(key, params ?? {}))
    i18nState.locale = locale
    try {
      const wrapper = mount(CategoryResultsNote, {
        props: { reservedPlaces: { places: 10, percent: 80 } },
        global: { stubs: { NuxtLink: NuxtLinkStub } },
      })
      const sentence = wrapper
        .get('[data-testid="results-note-reserved-places"]')
        .text()

      expect(sentence).toMatch(expected)
      expect(sentence).not.toMatch(/[{}]/)
    } finally {
      i18nState.translate = null
      i18nState.locale = 'fr-FR'
    }
  })

  it('puts the not rated notice before the link when asked', () => {
    const text = mountNote(true).text()

    expect(text.indexOf('components.impactScore.v2.notRatedAfterRated')).toBe(0)
    expect(text).toContain('category.products.rankingPolicyLink')
  })
})
