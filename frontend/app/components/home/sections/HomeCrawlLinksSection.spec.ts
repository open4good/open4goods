import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import type { VerticalLink } from '~/composables/categories/useVerticalsLinks'
import HomeCrawlLinksSection from './HomeCrawlLinksSection.vue'

const vertical = (
  id: string,
  guides: Array<[slug: string, title?: string]>
): VerticalLink => ({
  id,
  title: `Catégorie ${id}`,
  href: `/${id}`,
  icon: 'mdi-television',
  subCategories: [],
  guides: guides.map(([slug, title]) => ({
    slug,
    title,
    href: `/${id}/${slug}`,
  })),
})

const numbered = (prefix: string, count: number): Array<[string, string]> =>
  Array.from({ length: count }, (_, index) => [
    `${prefix}-${index + 1}`,
    `Quel ${prefix} choisir, cas ${index + 1} ?`,
  ])

const verticals = ref<VerticalLink[]>([])

vi.mock('~/composables/categories/useVerticalsLinks', async importOriginal => ({
  ...(await importOriginal<object>()),
  useVerticalsLinks: async () => verticals,
}))

const mountSection = async () => {
  const wrapper = await mountSuspended(HomeCrawlLinksSection)
  await flushPromises()
  return wrapper
}

describe('HomeCrawlLinksSection guides', () => {
  beforeEach(() => {
    verticals.value = [
      vertical('televiseurs', numbered('tv', 12)),
      vertical('fours', []),
      vertical('frigos', [
        ...numbered('frigo', 7),
        ['combien-consomme-un-frigo'],
      ]),
    ]
  })

  // GOU-4454: a capped list dropped the last guide of a vertical from the home page.
  it('links every guide, however many, under its real title', async () => {
    const wrapper = await mountSection()

    const links = wrapper
      .findAll('a')
      .map(link => [link.attributes('href'), link.text()])

    expect(links).toEqual([
      ...numbered('tv', 12).map(([slug, title]) => [
        `/televiseurs/${slug}`,
        title,
      ]),
      ...numbered('frigo', 7).map(([slug, title]) => [
        `/frigos/${slug}`,
        title,
      ]),
      ['/frigos/combien-consomme-un-frigo', 'Combien Consomme Un Frigo'],
    ])
  })

  it('heads each list with its category, none for a category without guides', async () => {
    const wrapper = await mountSection()

    expect(
      wrapper.findAll('h2, h3').map(({ element }) => element.tagName)
    ).toEqual(['H2', 'H3', 'H3'])
    const headers = wrapper.findAll('h3')
    expect(headers.map(header => header.text())).toEqual([
      'Catégorie televiseurs',
      'Catégorie frigos',
    ])
    expect(headers.every(header => header.find('.v-icon').exists())).toBe(true)
    expect(wrapper.findAll('ul')).toHaveLength(2)
  })

  it('renders nothing without any guide', async () => {
    verticals.value = [vertical('fours', [])]
    const wrapper = await mountSection()

    expect(wrapper.find('[data-testid="home-crawl-links"]').exists()).toBe(
      false
    )
  })
})
