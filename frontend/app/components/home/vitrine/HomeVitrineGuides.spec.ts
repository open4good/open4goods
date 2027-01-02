import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'
import type { VerticalLink } from '~/composables/categories/useVerticalsLinks'
import HomeVitrineGuides from './HomeVitrineGuides.vue'

const category = (id: string, count: number): VerticalLink => ({
  id,
  title: `Catégorie ${id}`,
  href: `/${id}`,
  icon: 'mdi-television',
  subCategories: [],
  guides: Array.from({ length: count }, (_, index) => ({
    slug: `guide-${index + 1}`,
    title: index ? `Quel ${id} choisir, cas ${index + 1} ?` : undefined,
    href: `/${id}/guide-${index + 1}`,
  })),
})

const links = ref<VerticalLink[]>([])

vi.mock('~/composables/categories/useVerticalsLinks', async importOriginal => ({
  ...(await importOriginal<object>()),
  useVerticalsLinks: async () => links,
}))

const mountGuides = async () => {
  const wrapper = await mountSuspended(HomeVitrineGuides, {
    props: {
      verticals: [
        { id: 'tv', imageSmall: '/tv.webp' },
        { id: 'monitor', imageSmall: '/monitor.webp' },
      ],
    },
  })
  await flushPromises()
  return wrapper
}

describe('HomeVitrineGuides', () => {
  beforeEach(() => {
    links.value = [
      category('tv', 12),
      category('oven', 0),
      category('monitor', 1),
      category('tablet', 2),
    ]
  })

  it('links every guide, however many, in one block per category that has some', async () => {
    const wrapper = await mountGuides()

    expect(
      wrapper.findAll('li a').map(link => link.attributes('href'))
    ).toEqual(
      links.value.flatMap(({ guides }) => guides.map(({ href }) => href))
    )
    // Without title, the words of the slug.
    expect(wrapper.findAll('li a').map(link => link.text())).toEqual([
      'Guide 1',
      ...links.value[0]!.guides.slice(1).map(({ title }) => title),
      'Guide 1',
      'Guide 1',
      'Quel tablet choisir, cas 2 ?',
    ])
    expect(
      wrapper
        .findAll('h3 a')
        .map(link => [link.attributes('href'), link.text()])
    ).toEqual([
      ['/tv', 'Catégorie tv'],
      ['/monitor', 'Catégorie monitor'],
      ['/tablet', 'Catégorie tablet'],
    ])
  })

  it('shows the cut-out product, else the image of the category, else its icon', async () => {
    const wrapper = await mountGuides()

    const [cutout, image, icon] = wrapper.findAll('.vitrine-guides__object')
    expect(cutout!.attributes()).toMatchObject({
      src: '/homepage/vitrine/tv-medium.webp',
      loading: 'lazy',
      width: '480',
      height: '419',
    })
    expect(image!.find('img').attributes('src')).toBe('/monitor.webp')
    expect(icon!.find('.v-icon').exists()).toBe(true)
  })

  it('renders nothing without any guide', async () => {
    links.value = [category('tv', 0)]
    const wrapper = await mountGuides()

    expect(wrapper.find('[data-testid="home-guides"]').exists()).toBe(false)
  })
})
