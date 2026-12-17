import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import RobustImage from './RobustImage.vue'

const NuxtImgStub = {
  name: 'NuxtImg',
  props: ['src', 'sizes', 'loading', 'fetchpriority', 'preload', 'format'],
  template: '<img />',
}

const featured = {
  src: '/images/blog/test-article/cover.png',
  alt: 'Cover',
  sizes: 'sm:100vw md:100vw lg:900px',
  format: 'webp',
}

describe('RobustImage', () => {
  // GOU-4313: the featured image of an article is its LCP element.
  it('renders a priority image eager, with a high fetch priority', async () => {
    const wrapper = await mountSuspended(RobustImage, {
      props: { ...featured, priority: true },
    })

    const img = wrapper.get('img')
    expect(img.attributes('loading')).toBe('eager')
    expect(img.attributes('fetchpriority')).toBe('high')
    expect(img.attributes('srcset')).toBeTruthy()
  })

  it('preloads a priority image with the src and sizes of the <img>', async () => {
    const wrapper = await mountSuspended(RobustImage, {
      props: { ...featured, priority: true },
      global: { stubs: { NuxtImg: NuxtImgStub } },
    })

    // NuxtImg builds the preload link from its own src, sizes and format: same URLs as the <img>.
    const image = wrapper.getComponent({ name: 'NuxtImg' })
    expect(image.props('preload')).toEqual({ fetchPriority: 'high' })
    expect(image.props('sizes')).toBe(featured.sizes)
    expect(image.props('format')).toBe('webp')
  })

  it('lazy-loads an image without priority and does not preload it', async () => {
    const wrapper = await mountSuspended(RobustImage, {
      props: featured,
      global: { stubs: { NuxtImg: NuxtImgStub } },
    })

    const image = wrapper.getComponent({ name: 'NuxtImg' })
    expect(image.props('loading')).toBe('lazy')
    expect(image.props('fetchpriority')).toBeUndefined()
    expect(image.props('preload')).toBeUndefined()
  })
})
