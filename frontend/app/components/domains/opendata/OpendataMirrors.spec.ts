import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import OpendataMirrors from './OpendataMirrors.vue'

const trackOpenDataOutboundClick = vi.fn()

vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({ trackOpenDataOutboundClick }),
}))

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
  }),
}))

describe('OpendataMirrors', () => {
  beforeEach(() => trackOpenDataOutboundClick.mockClear())

  it('renders the four mirrors in a new tab with their license', async () => {
    const wrapper = await mountSuspended(OpendataMirrors, {
      props: { page: 'gtin' },
    })
    const links = wrapper.findAll('a[data-mirror]')

    expect(links.map(link => link.attributes('data-mirror'))).toEqual([
      'datagouv',
      'huggingface',
      'kaggle',
      'figshare',
    ])
    for (const link of links) {
      expect(link.attributes('target')).toBe('_blank')
      expect(link.attributes('rel')).toContain('noopener')
    }
    expect(links[1]?.attributes('href')).toBe(
      'https://huggingface.co/datasets/open4good/open-data'
    )
    expect(wrapper.text()).toContain(
      'opendata.mirrors.items.huggingface.license'
    )
  })

  it.each(['huggingface', 'kaggle'])(
    'tracks a click on the %s mirror with block, target and page',
    async target => {
      const wrapper = await mountSuspended(OpendataMirrors, {
        props: { page: 'isbn' },
      })

      await wrapper.find(`a[data-mirror="${target}"]`).trigger('click')

      expect(trackOpenDataOutboundClick).toHaveBeenCalledWith({
        block: 'mirrors',
        target,
        page: 'isbn',
      })
    }
  )
})
