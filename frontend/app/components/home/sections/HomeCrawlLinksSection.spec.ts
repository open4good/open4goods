import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { computed } from 'vue'
import type { VerticalLink } from '~/composables/categories/useVerticalsLinks'
import HomeCrawlLinksSection from './HomeCrawlLinksSection.vue'

const vertical = (id: string, guides: string[]): VerticalLink => ({
  id,
  title: id,
  href: `/${id}`,
  subCategories: [],
  guides: guides.map(slug => ({ slug, href: `/${id}/${slug}` })),
})

vi.mock('~/composables/categories/useVerticalsLinks', () => ({
  useVerticalsLinks: async () =>
    computed(() => [
      vertical('televiseurs', ['tv-1', 'tv-2', 'tv-3', 'tv-4']),
      vertical('smartphones', ['phone-1', 'phone-2', 'phone-3']),
      vertical('lave-vaisselle', ['dish-1', 'dish-2']),
      vertical('frigos', [
        'combien-consomme-un-frigo',
        'quel-volume-de-frigo-selon-le-nombre-de-personnes',
      ]),
    ]),
}))

// GOU-4454: with more than 8 guides, the last guide of a vertical dropped out of the home page.
describe('HomeCrawlLinksSection guides', () => {
  it('links every guide, the last one of each vertical included', async () => {
    const wrapper = await mountSuspended(HomeCrawlLinksSection)
    await flushPromises()

    const hrefs = wrapper.findAll('a').map(link => link.attributes('href'))

    expect(hrefs).toHaveLength(11)
    expect(hrefs).toContain(
      '/frigos/quel-volume-de-frigo-selon-le-nombre-de-personnes'
    )
    expect(hrefs).toContain('/televiseurs/tv-4')
  })

  // GOU-4601: the block lists buying guides only, no random products.
  it('links guides only, never a product', async () => {
    const randomProducts = vi.fn(() => [
      { fullSlug: '/6930265331875-hce200e', slug: 'hce200e', offersCount: 5 },
    ])
    registerEndpoint('/api/stats/random', randomProducts)

    const wrapper = await mountSuspended(HomeCrawlLinksSection)
    await flushPromises()

    const hrefs = wrapper.findAll('a').map(link => link.attributes('href'))

    expect(randomProducts).not.toHaveBeenCalled()
    expect(hrefs).toHaveLength(11)
    expect(hrefs).not.toContain('/6930265331875-hce200e')
    expect(wrapper.findAll('h3')).toHaveLength(0)
  })
})
