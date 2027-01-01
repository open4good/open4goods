import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import type { ProductCardDto } from '~~/shared/api-client'
import ProductCard from './ProductCard.vue'

const product = {
  gtin: 1,
  fullSlug: '/lave-linge/1-lg',
  base: { vertical: 'washing-machine' },
  identity: { bestName: 'LG F14X71WHST', brand: 'LG' },
  scores: {
    scores: { ECOSCORE: { value: 16.3 } },
    impactScore: {
      status: 'RATED',
      level: 'excellent',
      betterThanPercent: 97,
      ratedCount: 1645,
    },
  },
} as ProductCardDto

const mountCard = () =>
  mountSuspended(ProductCard, {
    props: { product },
    global: {
      stubs: {
        ProductImage: true,
        ProductPriceRows: true,
        CompareToggleButton: true,
      },
    },
  })

describe('ProductCard', () => {
  it('renders the v1 card pastille under the title', async () => {
    const wrapper = await mountCard()

    const note = wrapper.get('.product-card__title-wrapper .impact-score-note')
    expect(note.classes()).toContain('impact-score-note--card')
    expect(note.attributes('data-level')).toBe('excellent')
    expect(note.attributes('aria-label')).toContain('lave-linge')
  })

  it('offers the image at 320px and its double (GOU-5142)', async () => {
    const wrapper = await mountSuspended(ProductCard, {
      props: {
        product: {
          ...product,
          resources: {
            coverImagePath: 'https://static.nudger.fr/images/cover.webp',
          },
        } as ProductCardDto,
      },
      global: { stubs: { ProductPriceRows: true, CompareToggleButton: true } },
    })

    const img = wrapper.get('img.product-card__image')
    expect(img.attributes('sizes')).toBe('320px')
    expect(img.attributes('srcset')!.match(/ \d+w/g)).toEqual([
      ' 320w',
      ' 640w',
    ])
  })

  it('shows the colours of its line, each leading to its page (GOU-5763)', async () => {
    const colors = [
      {
        gtin: '1',
        color: 'BLACK',
        label: 'Noir',
        fullSlug: '/smartphones/1-s25-noir',
      },
      {
        gtin: '2',
        color: 'BLUE',
        label: 'Bleu',
        fullSlug: '/smartphones/2-s25-bleu',
      },
    ]
    const wrapper = await mountSuspended(ProductCard, {
      props: {
        product: {
          ...product,
          offers: { line: { offersCount: 60, colors } },
        } as ProductCardDto,
        nofollowLinks: true,
      },
      global: {
        stubs: {
          ProductImage: true,
          ProductPriceRows: true,
          CompareToggleButton: true,
        },
      },
    })

    const links = wrapper.findAll('.product-line-colors a')
    expect(links.map(link => link.attributes('href'))).toEqual(
      colors.map(color => color.fullSlug)
    )
    expect(links[0]!.attributes('rel')).toBe('nofollow')
    expect((await mountCard()).find('.product-line-colors').exists()).toBe(
      false
    )
  })
})
