import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import type { VerticalLink } from '~/composables/categories/useVerticalsLinks'
import ProductBuyingGuides from './ProductBuyingGuides.vue'

const trackEvent = vi.hoisted(() => vi.fn())
vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({ trackEvent }),
}))

const vertical = (
  id: string,
  href: string,
  guides: Array<[slug: string, title?: string]>
): VerticalLink => ({
  id,
  title: id,
  href,
  subCategories: [],
  guides: guides.map(([slug, title]) => ({
    slug,
    title,
    href: `${href}/${slug}`,
  })),
})

vi.mock('~/composables/categories/useVerticalsLinks', async importOriginal => ({
  ...(await importOriginal<object>()),
  useVerticalsLinks: async () =>
    ref([
      vertical('fridge', '/frigos', [['quel-volume', 'Quel volume ?']]),
      vertical('tv', '/televiseurs', [
        ['oled-qled-ou-led', 'OLED, QLED ou LED : quelle dalle choisir ?'],
        ['combien-de-ports-hdmi'],
      ]),
      vertical('oven', '/fours', []),
    ]),
}))

const mountGuides = (verticalId: string) =>
  mountSuspended(ProductBuyingGuides, { props: { verticalId } })

describe('ProductBuyingGuides', () => {
  beforeEach(() => trackEvent.mockClear())

  it('links the guides of the category only, under their real title', async () => {
    const wrapper = await mountGuides('tv')

    expect(wrapper.get('h2').attributes('id')).toBe(
      wrapper.get('section').attributes('aria-labelledby')
    )
    expect(
      wrapper.findAll('a').map(link => [link.attributes('href'), link.text()])
    ).toEqual([
      [
        '/televiseurs/oled-qled-ou-led',
        'OLED, QLED ou LED : quelle dalle choisir ?',
      ],
      ['/televiseurs/combien-de-ports-hdmi', 'Combien De Ports Hdmi'],
    ])
  })

  it.each(['oven', 'unknown'])(
    'renders nothing for a category without guide (%s)',
    async verticalId => {
      const wrapper = await mountGuides(verticalId)

      expect(wrapper.find('section, h2, a').exists()).toBe(false)
    }
  )

  it('sends the clicked guide to Plausible', async () => {
    const wrapper = await mountGuides('tv')
    await wrapper.get('a').trigger('click')

    expect(trackEvent).toHaveBeenCalledExactlyOnceWith('guide-click', {
      props: {
        guide: 'oled-qled-ou-led',
        vertical: 'tv',
        pageType: 'product',
      },
    })
  })
})
