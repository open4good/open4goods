import { describe, expect, it } from 'vitest'
import type { ProductDto, ProductSourceDto } from '~~/shared/api-client'
import { useProductGallery } from './useProductGallery'

const t = (key: string, named: Record<string, unknown>) =>
  [key, named.brand].filter(Boolean).join(' ')

describe('useProductGallery', () => {
  it('names the brand of its images, never the technical source (GOU-5536)', () => {
    const captions = (sources: ProductSourceDto[]) =>
      useProductGallery(
        {
          resources: {
            images: [
              { url: '/images/a.webp', datasourceName: 'manufacturer' },
              { url: '/images/b.webp', datasourceName: 'shop.example' },
              { url: '/images/c.webp' },
            ],
          },
          datasources: { sources },
        } as ProductDto,
        'Product',
        t
      ).galleryItems.value.map(item => item.caption)

    expect(captions([{ name: 'manufacturer', attribution: 'Bosch' }])).toEqual([
      'product.sources.brandSite Bosch',
      'shop.example',
      'Product',
    ])
    expect(captions([])[0]).toBe('product.sources.anyBrandSite')
  })

  it('normalizes already transformed ipx URLs before rendering', () => {
    const product = {
      resources: {
        images: [
          {
            url: '/_ipx/f_webp&s_1200x900/images/product.png',
            originalUrl: '/images/product.png',
          },
        ],
      },
    } as ProductDto

    const { galleryItems } = useProductGallery(product, 'Product', t)

    expect(galleryItems.value[0]?.previewUrl).toBe('/images/product.png')
    expect(galleryItems.value[0]?.thumbnailUrl).toBe('/images/product.png')
    expect(galleryItems.value[0]?.previewUrl).not.toContain(
      '/_ipx/w_1200/_ipx/'
    )
    expect(galleryItems.value[0]?.previewUrl).not.toContain('/_ipx/_ipx/')
  })

  it('normalizes legacy missing-image icon paths to the public fallback image', () => {
    const product = {
      resources: {
        images: [
          {
            url: '/icons/no-image.png',
            originalUrl: '/icons/no-image.png',
          },
        ],
      },
    } as ProductDto

    const { galleryItems } = useProductGallery(product, 'Product', t)

    expect(galleryItems.value[0]?.originalUrl).toBe('/images/no-image.png')
  })

  const image = (name: string, group: number, width = 1200) => ({
    url: `https://static.nudger.fr/images/${name}.webp`,
    originalUrl: `https://static.nudger.fr/images/${name}.jpg`,
    cacheKey: name,
    group,
    width,
    height: width,
  })
  const gallery = (
    coverImagePath: string | null,
    images: ReturnType<typeof image>[],
    videos: { url: string; cacheKey: string }[] = []
  ) =>
    useProductGallery(
      {
        resources: { coverImagePath, images, videos },
      } as unknown as ProductDto,
      'Product',
      t
    ).galleryItems.value

  it('lists the cover once, first and with its own dimensions (GOU-5540)', () => {
    const cover = image('clean', 0, 700)
    const items = gallery(cover.url, [cover, image('back', 1)])

    expect(items.map(item => item.id)).toEqual(['image-clean', 'image-back'])
    expect(items[0]).toMatchObject({
      previewUrl: cover.url,
      originalUrl: cover.originalUrl,
      width: 700,
      height: 700,
    })
  })

  it('puts the cover of another group first, after the videos', () => {
    const cover = image('cover', 2)
    const items = gallery(
      cover.url,
      [image('front', 0), image('back', 1), cover],
      [{ url: 'https://static.nudger.fr/videos/demo.mp4', cacheKey: 'demo' }]
    )

    expect(items.map(item => item.id)).toEqual([
      'video-demo',
      'image-cover',
      'image-front',
      'image-back',
    ])
  })

  it('keeps the order of the groups without a usable cover', () => {
    const images = [image('back', 1), image('front', 0)]

    expect(gallery(null, images).map(item => item.id)).toEqual([
      'image-front',
      'image-back',
    ])
    // The missing-image icon never takes the place of a real image.
    expect(gallery('/icons/no-image.png', images)[0]?.id).toBe('image-front')
  })
})
