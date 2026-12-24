import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import ProductHeroInlineGallery from './ProductHeroInlineGallery.vue'

describe('ProductHeroInlineGallery', () => {
  it('offers the image at the screen width on a phone, 900px beyond (GOU-5142)', async () => {
    const url = 'https://static.nudger.fr/images/cover.webp'
    const wrapper = await mountSuspended(ProductHeroInlineGallery, {
      props: {
        startIndex: 0,
        items: [
          {
            id: 'cover',
            type: 'image',
            originalUrl: url,
            alt: 'Electrolux E62LB200S',
            caption: 'Electrolux E62LB200S',
          },
        ],
      },
    })

    const img = wrapper.get('img.product-inline-gallery__media')
    expect(img.attributes('sizes')).toBe(
      '(max-width: 639px) 100vw, (max-width: 767px) 100vw, 900px'
    )
    expect(img.attributes('srcset')).toContain(' 900w')
  })
})
