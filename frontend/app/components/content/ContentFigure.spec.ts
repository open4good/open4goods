import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { ContentRenderer } from '#components'

import { createContentComponents } from '~/components/docs/content-components'

/**
 * Body images as stored by Nuxt Content once the build hook has read their size
 * (config/content-image-dimensions.ts), rendered through the component map of the guides and of
 * the blog articles.
 */
const renderBody = (value: unknown[]) =>
  mountSuspended(
    defineComponent({
      setup: () => () =>
        h(ContentRenderer, {
          value: { body: { type: 'minimark', value } },
          components: createContentComponents(),
        }),
    })
  )

describe('ContentProseImg and ContentFigure (GOU-3379)', () => {
  it('renders a local image lazily, in WebP only, with its dimensions', async () => {
    const wrapper = await renderBody([
      [
        'p',
        {},
        [
          'img',
          {
            src: '/images/blog/four/four.jpg',
            alt: 'Un four encastré',
            width: 1200,
            height: 800,
          },
        ],
      ],
    ])

    const img = wrapper.get('picture img')
    expect(img.attributes('alt')).toBe('Un four encastré')
    expect(img.attributes('width')).toBe('1200')
    expect(img.attributes('height')).toBe('800')
    expect(img.attributes('loading')).toBe('lazy')
    // AVIF is encoded by IPX in 2 to 4 s per variant: WebP only (GOU-3395).
    const sources = wrapper.findAll('picture source')
    expect(sources.map(source => source.attributes('type'))).toEqual([
      'image/webp',
    ])
    // Mobile variants (320w, 640w) rather than the 1w and 2w given by a bare `100vw`.
    const widths = sources[0]!
      .attributes('srcset')!
      .split(', ')
      .map(candidate => candidate.split(' ')[1])
    expect(widths).toEqual(['320w', '640w', '768w', '1536w'])
    expect(sources[0]!.attributes('srcset')).not.toContain('f_avif')
  })

  it('gives a decorative image an empty alt, renders a non-raster image as written', async () => {
    const wrapper = await renderBody([
      ['p', {}, ['img', { src: '/a.png', alt: 'x', decorative: '' }]],
      ['p', {}, ['img', { src: '/images/logo.svg', alt: 'Logo' }]],
    ])

    const [decorative, svg] = wrapper.findAll('img')
    expect(decorative!.attributes('alt')).toBe('')
    expect(svg!.attributes('src')).toBe('/images/logo.svg')
    expect(wrapper.findAll('picture')).toHaveLength(1)
  })

  it('renders ::figure with its image, caption and credit', async () => {
    const wrapper = await renderBody([
      [
        'figure',
        {
          src: '/images/blog/four/four.jpg',
          alt: 'Un four encastré',
          caption: 'Un four de 71 L',
          credit: 'Nudger, CC BY-SA 4.0',
          width: 1200,
          height: 800,
        },
      ],
      ['figure', { alt: 'Sans src' }],
    ])

    expect(wrapper.findAll('figure')).toHaveLength(1)
    const figure = wrapper.get('figure.content-figure')
    expect(figure.get('img').attributes('alt')).toBe('Un four encastré')
    expect(figure.get('img').attributes('width')).toBe('1200')
    expect(figure.get('figcaption').text()).toContain('Un four de 71 L')
    expect(figure.get('.content-figure__credit').text()).toBe(
      'Crédit : Nudger, CC BY-SA 4.0'
    )
  })
})
