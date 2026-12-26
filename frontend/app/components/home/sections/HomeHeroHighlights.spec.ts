import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import HomeHeroHighlights from './HomeHeroHighlights.vue'

const locale = vi.hoisted(() => ({ value: 'fr-FR' }))

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
    locale,
  }),
}))

const slotStub = defineComponent({
  setup(_, { slots }) {
    return () => h('div', slots.default?.())
  },
})

beforeEach(() => {
  locale.value = 'fr-FR'
})

const mountHighlights = (props: Record<string, number | undefined>) =>
  mountSuspended(HomeHeroHighlights, {
    props,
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

const mountEthicsCard = async (openDataMillions?: number) => {
  const wrapper = await mountHighlights({ openDataMillions })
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
  const prefix = 'home.promises.ethics'

  it.each([undefined, 0, Number.NaN, Number.POSITIVE_INFINITY])(
    'is left out when the count is %s',
    async openDataMillions => {
      const { text, links, unmount } = await mountEthicsCard(openDataMillions)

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
    const { text, links, unmount } = await mountEthicsCard(134)

    expect(text).toContain(`134 ${prefix}.millions ${prefix}.openData`)
    expect(links).toEqual(['/opendata', '/opendata', '/opensource'])

    unmount()
  })
})

// GOU-5346: the counts and the flag belong to the French market.
describe('HomeHeroHighlights by edition', () => {
  const mountCards = async (edition: string) => {
    locale.value = edition
    const wrapper = await mountHighlights({
      partnersCount: 321,
      productsCount: 654,
    })
    const [, price, ethics] = wrapper.findAll(
      '.home-hero-highlights__description'
    )
    return { price: price!, ethics: ethics!, wrapper }
  }

  it('shows the counts and the Breton flag in fr-FR', async () => {
    const { price, ethics, wrapper } = await mountCards('fr-FR')

    expect(price.text()).toContain('321')
    expect(price.text()).toContain('654')
    expect(price.text()).not.toContain('withoutCounts')
    expect(ethics.find('img[src*="breton-flag"]').exists()).toBe(true)

    wrapper.unmount()
  })

  it.each(['fr-BE', 'de-AT'])(
    'shows neither count nor flag in %s',
    async edition => {
      const { price, ethics, wrapper } = await mountCards(edition)
      const prefix = 'home.promises.price.withoutCounts'

      expect(price.text().replace(/\s+/g, ' ')).toBe(
        `${prefix}.lead ${prefix}.partners ${prefix}.timing`
      )
      expect(price.findAll('a')).toHaveLength(1)
      expect(price.find('a').text()).toBe(`${prefix}.partners`)
      expect(ethics.find('img').exists()).toBe(false)
      expect(ethics.text()).toContain('home.promises.ethics.origin')

      wrapper.unmount()
    }
  )
})
