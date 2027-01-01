import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import frFR from '../../../../i18n/locales/fr-FR.json'
import HomeVitrineBlog from './HomeVitrineBlog.vue'

const article = (index: number, image?: string) => ({
  title: `Article ${index}`,
  formattedDate: `${index} déc. 2026`,
  createdMs: Date.UTC(2026, 11, index),
  image,
  link: `/blog/article-${index}`,
  hasImage: Boolean(image),
})
const articles = [1, 2, 3].map(index => article(index, `/images/${index}.png`))

describe('HomeVitrineBlog (GOU-5948)', () => {
  it.each([1, 2, 3])('shows %i article(s), linked and dated', async count => {
    const wrapper = await mountSuspended(HomeVitrineBlog, {
      props: { loading: false, items: articles.slice(0, count) },
    })

    expect(wrapper.find('h2').text()).toBe(frFR.home.blog.title)
    expect(wrapper.find('.vitrine-blog__list').classes()).toContain(
      `vitrine-blog__list--${count}`
    )
    const cards = wrapper.findAll('li')
    expect(cards.map(card => card.find('h3').text())).toEqual(
      articles.slice(0, count).map(({ title }) => title)
    )
    expect(cards.map(card => card.find('a').attributes('href'))).toEqual(
      articles.slice(0, count).map(({ link }) => link)
    )
    expect(cards[0]!.find('time').attributes('datetime')).toBe('2026-12-01')
    for (const image of wrapper.findAll('img')) {
      expect(image.attributes()).toMatchObject({
        alt: '',
        loading: 'lazy',
        width: '800',
        height: '450',
      })
    }
    expect(wrapper.findAll('img')).toHaveLength(count)
  })

  it('shows an icon for an article without image', async () => {
    const wrapper = await mountSuspended(HomeVitrineBlog, {
      props: { loading: false, items: [article(1), articles[1]!] },
    })

    const [first, second] = wrapper.findAll('li')
    expect(first!.find('img').exists()).toBe(false)
    expect(first!.find('.vitrine-blog__media .v-icon').exists()).toBe(true)
    expect(second!.find('img').exists()).toBe(true)
  })

  it.each([
    { loading: false, items: [], empty: true },
    { loading: true, items: [], empty: false },
    { loading: false, items: articles, empty: false },
  ])(
    'links to all the articles (loading: $loading, empty text: $empty)',
    async ({ loading, items, empty }) => {
      const wrapper = await mountSuspended(HomeVitrineBlog, {
        props: { loading, items },
      })

      const all = wrapper.find('.vitrine-blog__all')
      expect(all.text()).toBe(frFR.home.blog.cta)
      expect(all.attributes('href')).toBe('/blog')
      expect(wrapper.find('.vitrine-blog__empty').exists()).toBe(empty)
      expect(wrapper.find('[aria-busy="true"]').exists()).toBe(loading)
    }
  )
})
