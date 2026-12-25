import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import HomeHeroHighlights from './HomeHeroHighlights.vue'

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
    locale: { value: 'fr-FR' },
  }),
}))

const slotStub = defineComponent({
  setup(_, { slots }) {
    return () => h('div', slots.default?.())
  },
})

const mountEthicsCard = async (v2: boolean, openDataMillions?: number) => {
  const wrapper = await mountSuspended(HomeHeroHighlights, {
    props: { v2, openDataMillions },
    global: {
      stubs: {
        VRow: slotStub,
        VCol: slotStub,
        VIcon: slotStub,
        SectionReveal: slotStub,
        RoundedCornerCard: slotStub,
      },
    },
  })
  const cards = wrapper.findAll('.home-hero-highlights__description')
  expect(cards).toHaveLength(3)
  const card = cards[2]!

  return {
    text: card.text().replace(/\s+/g, ' '),
    links: card.findAll('a').map(link => link.attributes('href')),
    unmount: () => wrapper.unmount(),
  }
}

describe('HomeHeroHighlights open data sentence', () => {
  describe.each([
    { v2: true, prefix: 'home.promises.ethics' },
    { v2: false, prefix: 'home.hero.ethicsHighlight' },
  ])('with v2 = $v2', ({ v2, prefix }) => {
    it.each([undefined, 0, Number.NaN, Number.POSITIVE_INFINITY])(
      'is left out when the count is %s',
      async openDataMillions => {
        const { text, links, unmount } = await mountEthicsCard(
          v2,
          openDataMillions
        )

        expect(text).not.toMatch(/\d/)
        expect(text).not.toContain(`${prefix}.millions`)
        expect(text).not.toContain(`${prefix}.openData`)
        expect(links).toEqual(['/opensource'])
        expect(text).toContain(`${prefix}.origin`)
        expect(text).toContain(`${prefix}.openSource`)
        expect(text).toContain(`${prefix}.privacy`)

        unmount()
      }
    )

    it('is complete when the count is known', async () => {
      const { text, links, unmount } = await mountEthicsCard(v2, 134)

      expect(text).toContain(`134 ${prefix}.millions ${prefix}.openData`)
      expect(links).toEqual(['/opendata', '/opendata', '/opensource'])

      unmount()
    })
  })
})
