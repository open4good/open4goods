import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import PageHeader from './PageHeader.vue'

describe('PageHeader', () => {
  it('renders the themed background image with a high fetch priority (GOU-3586)', async () => {
    const wrapper = await mountSuspended(PageHeader, {
      props: {
        title: 'Rechercher',
        background: 'image',
        backgroundImageAssetKey: 'searchBackground',
      },
    })

    const img = wrapper.get('.page-header__background-image')
    expect(img.attributes('src')).toMatch(/search.*\.svg/)
    expect(img.attributes('loading')).toBe('eager')
    expect(img.attributes('fetchpriority')).toBe('high')
    expect(img.attributes('alt')).toBe('')
  })
})
