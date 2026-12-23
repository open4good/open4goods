import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import CategoryBrandRanking from './CategoryBrandRanking.vue'
import type { BrandRankingEntryDto } from '~~/shared/api-client'

// Brands rated in the category, on its ImpactScore page (GOU-4664), rendered
// with the fr-FR messages of the app.
const BRANDS: BrandRankingEntryDto[] = [
  {
    slug: 'philips',
    name: 'PHILIPS',
    average: 13.04,
    productCount: 40,
    rank: 1,
  },
  { slug: 'lg', name: 'LG', average: 12.4, productCount: 120, rank: 2 },
  {
    slug: 'samsung',
    name: 'SAMSUNG',
    average: 12.4,
    productCount: 412,
    rank: 2,
  },
  // A name without letter or digit gives front-api an empty slug: no page.
  { slug: '', name: '+++', average: 11.1, productCount: 6, rank: 4 },
  { name: 'SANS SLUG', average: 10.2, productCount: 5, rank: 5 },
]

const mountRanking = (
  brands: BrandRankingEntryDto[] = BRANDS,
  minRatedProducts: number | null = 5
) =>
  mountSuspended(CategoryBrandRanking, {
    props: { brands, minRatedProducts },
  })

describe('CategoryBrandRanking', () => {
  it('links each brand only through the slug front-api gives', async () => {
    const wrapper = await mountRanking()

    const links = wrapper.findAll('[data-test="category-brand-ranking-link"]')
    expect(links.map(link => link.attributes('href'))).toEqual([
      '/marques/philips',
      '/marques/lg',
      '/marques/samsung',
    ])
    expect(links.map(link => link.text())).toEqual(['PHILIPS', 'LG', 'SAMSUNG'])
    // Every link target is a slug of the API response, never built from a name.
    const apiSlugs = new Set(BRANDS.map(entry => entry.slug).filter(Boolean))
    for (const link of links) {
      const slug = link.attributes('href')!.replace('/marques/', '')
      expect(apiSlugs.has(slug)).toBe(true)
    }

    // Brands without a slug stay in the ranking as plain text.
    const items = wrapper.findAll('[data-test="category-brand-ranking-item"]')
    expect(items).toHaveLength(5)
    expect(items[3]!.find('a').exists()).toBe(false)
    expect(items[3]!.text()).toContain('+++')
    expect(items[4]!.find('a').exists()).toBe(false)
    expect(items[4]!.text()).toContain('SANS SLUG')
    expect(wrapper.html()).not.toContain('/marques/sans-slug')
  })

  it('keeps the order and shared ranks of front-api, with the score on 20', async () => {
    const wrapper = await mountRanking()

    const items = wrapper.findAll('[data-test="category-brand-ranking-item"]')
    expect(items.map(item => item.attributes('value'))).toEqual([
      '1',
      '2',
      '2',
      '4',
      '5',
    ])
    const text = (index: number) => items[index]!.text().replace(/\s+/g, ' ')
    expect(text(0)).toBe('1. PHILIPS 13,04/20')
    expect(text(2)).toBe('2. SAMSUNG 12,40/20')
  })

  it('shows the hundredths that separate two ranks', async () => {
    const wrapper = await mountRanking([
      { slug: 'x', name: 'X', average: 12.44, rank: 2 },
      { slug: 'y', name: 'Y', average: 12.36, rank: 3 },
    ])

    expect(
      wrapper
        .findAll('.category-brand-ranking__score')
        .map(score => score.text())
    ).toEqual(['12,44/20', '12,36/20'])
  })

  it('states the score, the order and the threshold of the ranking', async () => {
    const wrapper = await mountRanking()

    const intro = wrapper.get('.category-brand-ranking__intro').text()
    expect(intro).toContain(
      "Le score d'une marque est la moyenne de l'ImpactScore de ses produits notés"
    )
    expect(intro).toContain('Aucune commission ni aucun marchand')
    expect(intro).toContain('au moins un marchand référencé')
    expect(intro).toContain('à partir de 5 produits notés')
    expect(wrapper.get('ol').attributes('aria-label')).toBe(
      'Marques classées par score'
    )
    // list-style: none drops the list semantics in Safari without the role.
    expect(wrapper.get('ol').attributes('role')).toBe('list')
  })

  it('leaves the threshold out when front-api does not give it', async () => {
    const wrapper = await mountRanking(BRANDS, null)

    expect(wrapper.get('.category-brand-ranking__intro').text()).not.toContain(
      'à partir de'
    )
  })

  it('skips an entry without a name', async () => {
    const wrapper = await mountRanking([
      { slug: 'ghost', name: '  ', average: 9, rank: 1 },
      { slug: 'lg', name: 'LG', average: 12.4, rank: 2 },
    ])

    const links = wrapper.findAll('[data-test="category-brand-ranking-link"]')
    expect(links.map(link => link.attributes('href'))).toEqual(['/marques/lg'])
  })
})
