import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { createI18n } from 'vue-i18n'
import type { VerticalConfigDto } from '~~/shared/api-client'
import enUS from '../../../../i18n/locales/en-US.json'
import frFR from '../../../../i18n/locales/fr-FR.json'
import CategoryBadgesRow from './CategoryBadgesRow.vue'

const categories = [
  { id: 'tv', verticalHomeTitle: 'Téléviseurs', verticalHomeUrl: 'tv' },
  { id: 'lave-linge', verticalHomeTitle: 'Lave-linge' },
] as VerticalConfigDto[]

const i18n = createI18n({
  legacy: false,
  locale: 'fr-FR',
  messages: { 'fr-FR': frFR },
})

// Scroller wider than its box, scrolled to the middle: both arrows show.
const stubScrollGeometry = () => {
  const proto = HTMLElement.prototype
  vi.spyOn(proto, 'scrollWidth', 'get').mockReturnValue(1000)
  vi.spyOn(proto, 'clientWidth', 'get').mockReturnValue(400)
  vi.spyOn(proto, 'scrollLeft', 'get').mockReturnValue(300)
}

describe('CategoryBadgesRow', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('labels the scroll arrows, not with the raw key (GOU-3964)', async () => {
    stubScrollGeometry()
    const wrapper = await mountSuspended(CategoryBadgesRow, {
      props: { categories },
      global: { plugins: [i18n] },
    })
    window.dispatchEvent(new Event('resize'))
    await nextTick()

    const previous = wrapper.find('.category-badges-row__nav--prev')
    const next = wrapper.find('.category-badges-row__nav--next')
    expect(previous.exists()).toBe(true)
    expect(next.exists()).toBe(true)
    expect(previous.attributes('aria-label')).toBe('Précédent')
    expect(next.attributes('aria-label')).toBe('Suivant')
  })

  it('keeps the arrow labels in the en-US fixture', () => {
    expect(enUS.common.navigation).toEqual({
      previous: 'Previous',
      next: 'Next',
    })
  })
})
