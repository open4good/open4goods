import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import type { ProductDto } from '~~/shared/api-client'
import ProductHeroGallery from './ProductHeroGallery.vue'

const COVER = 'https://static.nudger.fr/images/cover.webp'

const buildProduct = (withImages = true): ProductDto =>
  ({
    gtin: 7333394145372,
    resources: {
      coverImagePath: withImages ? COVER : null,
      images: withImages
        ? [
            {
              url: COVER,
              originalUrl: COVER,
              width: 800,
              height: 600,
              cacheKey: 'cover',
            },
          ]
        : [],
      videos: [
        {
          url: 'https://static.nudger.fr/videos/demo.mp4',
          cacheKey: 'demo',
        },
      ],
    },
  }) as unknown as ProductDto

describe('ProductHeroGallery', () => {
  it('opens on the product image when a video comes first (GOU-3586)', async () => {
    const wrapper = await mountSuspended(ProductHeroGallery, {
      props: { product: buildProduct(), title: 'Electrolux E62LB200S' },
    })

    const stage = wrapper.get('[data-testid="product-gallery-stage"]')
    expect(stage.find('video').exists()).toBe(false)

    const img = stage.get('img')
    expect(img.attributes('src')).toContain('cover')
    expect(img.attributes('loading')).toBe('eager')
    expect(img.attributes('fetchpriority')).toBe('high')

    // The video keeps its place, first among the thumbnails.
    const thumbnails = wrapper.findAll(
      '[data-testid="product-gallery-thumbnail"]'
    )
    expect(thumbnails).toHaveLength(2)
    expect(thumbnails[0]!.attributes('aria-pressed')).toBe('false')
    expect(thumbnails[1]!.attributes('aria-pressed')).toBe('true')
  })

  it('shows the video once its thumbnail is chosen', async () => {
    const wrapper = await mountSuspended(ProductHeroGallery, {
      props: { product: buildProduct(), title: 'Electrolux E62LB200S' },
    })

    await wrapper
      .findAll('[data-testid="product-gallery-thumbnail"]')[0]!
      .trigger('click')

    expect(
      wrapper
        .get('[data-testid="product-gallery-stage"]')
        .find('video')
        .exists()
    ).toBe(true)
  })

  it('keeps the video on the stage when the product has no image', async () => {
    const wrapper = await mountSuspended(ProductHeroGallery, {
      props: { product: buildProduct(false), title: 'Electrolux E62LB200S' },
    })

    expect(
      wrapper
        .get('[data-testid="product-gallery-stage"]')
        .find('video')
        .exists()
    ).toBe(true)
  })

  it('offers the main image at the displayed widths and their doubles (GOU-5142)', async () => {
    const wrapper = await mountSuspended(ProductHeroGallery, {
      props: { product: buildProduct(), title: 'Electrolux E62LB200S' },
    })

    const img = wrapper.get('[data-testid="product-gallery-stage"] img')
    expect(img.attributes('sizes')).toBe('(max-width: 1023px) 360px, 580px')
    expect(img.attributes('srcset')!.match(/ \d+w/g)).toEqual([
      ' 360w',
      ' 580w',
      ' 720w',
      ' 1160w',
    ])
  })
})
