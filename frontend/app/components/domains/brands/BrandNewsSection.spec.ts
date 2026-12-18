import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import type { BrandNewsDto } from '~~/shared/api-client'
import { parseDateTime } from '~~/shared/api-client/runtime'

import BrandNewsSection from './BrandNewsSection.vue'

// "Dans la presse" (GOU-4475): articles reviewed by Nudger, rendered with the
// fr-FR messages of the app. Dates come as ISO strings, as the Nuxt route
// hands them over, or as the Date of the generated client.
const NEWS = [
  {
    title: 'Article de test numéro un sur la marque',
    url: 'https://www.journal-exemple.fr/economie/article/2026/12/10/samsung.html',
    domain: 'journal-exemple.fr',
    seenAt: '2026-12-10T08:15:00Z',
  },
  {
    title: 'Article de test numéro deux sur la marque',
    url: 'https://www.quotidien-exemple.fr/economie/samsung-reparation',
    domain: 'quotidien-exemple.fr',
    seenAt: parseDateTime('2026-11-02T23:45:00Z'),
  },
] as unknown as BrandNewsDto[]

const mountNews = (news: BrandNewsDto[]) =>
  mountSuspended(BrandNewsSection, { props: { news } })

describe('BrandNewsSection', () => {
  it('lists each article with its title, outlet, short date and outbound link', async () => {
    const wrapper = await mountNews(NEWS)

    const section = wrapper.get('[data-test="brand-news"]')
    expect(section.element.tagName).toBe('SECTION')
    expect(section.attributes('aria-labelledby')).toBe('brand-news-title')
    expect(section.get('h2#brand-news-title').text()).toBe('Dans la presse')

    const articles = section.findAll('[data-test="brand-news-article"]')
    expect(articles).toHaveLength(2)
    expect(
      articles.map(article => [
        article.get('[data-test="brand-news-link"]').text(),
        article.get('[data-test="brand-news-domain"]').text(),
        article.get('[data-test="brand-news-date"]').text(),
        article.get('[data-test="brand-news-date"]').attributes('datetime'),
      ])
    ).toEqual([
      [
        'Article de test numéro un sur la marque',
        'journal-exemple.fr',
        '10 déc. 2026',
        '2026-12-10T08:15:00.000Z',
      ],
      [
        'Article de test numéro deux sur la marque',
        'quotidien-exemple.fr',
        '2 nov. 2026',
        '2026-11-02T23:45:00.000Z',
      ],
    ])
    expect(section.get('time').element.tagName).toBe('TIME')

    const links = section.findAll('[data-test="brand-news-link"]')
    expect(links.map(link => link.attributes('href'))).toEqual([
      'https://www.journal-exemple.fr/economie/article/2026/12/10/samsung.html',
      'https://www.quotidien-exemple.fr/economie/samsung-reparation',
    ])
    for (const link of links) {
      expect(link.attributes('target')).toBe('_blank')
      expect(link.attributes('rel')).toBe('noopener nofollow')
    }

    // Title, outlet, date and link only: no image, no excerpt, no score look.
    expect(section.find('img').exists()).toBe(false)
    expect(section.find('.v-img').exists()).toBe(false)
    expect(section.find('.v-chip').exists()).toBe(false)
    expect(section.find('.v-icon').exists()).toBe(false)
  })

  it('states under the list that the articles are neither controversies nor facts', async () => {
    const wrapper = await mountNews(NEWS)

    const notice = wrapper.get('[data-test="brand-news-notice"]')
    expect(notice.text()).toBe(
      'Articles de presse choisis et relus par Nudger. Ce ne sont ni des controverses ni des faits vérifiés. Collecte : GDELT.'
    )
    const html = wrapper.html()
    expect(html.indexOf('data-test="brand-news-notice"')).toBeGreaterThan(
      html.lastIndexOf('data-test="brand-news-article"')
    )
  })

  it('renders nothing without article', async () => {
    const wrapper = await mountNews([])

    expect(wrapper.find('[data-test="brand-news"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('Dans la presse')
  })

  it('renders a title as text, never as HTML', async () => {
    const wrapper = await mountNews([
      {
        ...NEWS[0]!,
        title: '<script>alert(1)</script> <b>Samsung</b>',
      },
    ])

    const link = wrapper.get('[data-test="brand-news-link"]')
    expect(link.text()).toBe('<script>alert(1)</script> <b>Samsung</b>')
    expect(link.find('script').exists()).toBe(false)
    expect(link.find('b').exists()).toBe(false)
    expect(wrapper.html()).toContain('&lt;script&gt;alert(1)&lt;/script&gt;')
    expect(wrapper.html()).not.toContain('<script>')
  })

  it('keeps an article with an invalid date, without date', async () => {
    const wrapper = await mountNews([
      { ...NEWS[0]!, seenAt: 'not a date' as unknown as Date },
      { ...NEWS[1]!, seenAt: undefined },
    ])

    const articles = wrapper.findAll('[data-test="brand-news-article"]')
    expect(articles).toHaveLength(2)
    expect(wrapper.find('time').exists()).toBe(false)
    expect(articles[0]!.text()).not.toContain('·')
  })

  it('drops an article without title or http(s) page, and falls back on its host', async () => {
    const wrapper = await mountNews([
      { ...NEWS[0]!, title: '  ' },
      { ...NEWS[0]!, url: 'javascript:alert(1)', title: 'Piège' },
      { ...NEWS[0]!, url: 'data:text/html,<p>x</p>', title: 'Data' },
      { ...NEWS[1]!, domain: undefined },
    ])

    const articles = wrapper.findAll('[data-test="brand-news-article"]')
    expect(articles).toHaveLength(1)
    expect(articles[0]!.get('[data-test="brand-news-domain"]').text()).toBe(
      'quotidien-exemple.fr'
    )
    expect(wrapper.html()).not.toContain('javascript:')
    expect(wrapper.html()).not.toContain('data:text/html')
  })
})
