import { mountSuspended } from '@nuxt/test-utils/runtime'
import { useTheme } from 'vuetify'
import { afterEach, describe, expect, it, vi, beforeEach } from 'vitest'
import { nextTick } from 'vue'
import { createI18n } from 'vue-i18n'
import type { VerticalConfigDto } from '~~/shared/api-client'
import { restoreCurrentThemes } from '~~/tests/helpers/current-vuetify-themes'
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

// designV1Enabled is on by default (GOU-4203): the cases below cover the current themes unless they turn it on.
beforeEach(() => {
  useRuntimeConfig().public.designV1Enabled = false
})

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

  // Current themes, flag off (GOU-3989, GOU-4135): `secondary` is 2.78:1 on the light chip and
  // `text-neutral-secondary` is no Vuetify class.
  it.each([
    ['light', 'text-text-link'],
    ['dark', 'text-secondary'],
  ])('colours the chips from the %s theme roles', async (name, linkClass) => {
    const wrapper = await mountSuspended(
      {
        components: { CategoryBadgesRow },
        setup() {
          const theme = useTheme()
          restoreCurrentThemes(theme)
          theme.change(name)
          return { categories }
        },
        template: '<CategoryBadgesRow :categories="categories" />',
      },
      { global: { plugins: [i18n] } }
    )

    const chips = wrapper.findAll('.category-badges-row__chip')
    expect(chips).toHaveLength(categories.length + 1)
    chips.slice(0, -1).forEach(chip => {
      expect(chip.classes()).toContain(linkClass)
    })
    expect(chips.at(-1)!.classes()).toContain('text-text-secondary')
    expect(wrapper.html()).not.toContain('text-neutral-secondary')
  })

  it('keeps the arrow labels in the en-US fixture', () => {
    expect(enUS.common.navigation).toEqual({
      previous: 'Previous',
      next: 'Next',
    })
  })
})
