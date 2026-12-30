import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'

import CategoryResultsNote from './CategoryResultsNote.vue'

vi.mock('vue-i18n', () => ({
  useI18n: () => ({
    t: (key: string) => key,
    locale: ref('fr-FR'),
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
  it('links the ranking and listing page under the list (GOU-4708)', () => {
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

  it('puts the not rated notice before the link when asked', () => {
    const text = mountNote(true).text()

    expect(text.indexOf('components.impactScore.v2.notRatedAfterRated')).toBe(0)
    expect(text).toContain('category.products.rankingPolicyLink')
  })
})
