import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { computed, ref } from 'vue'
import { useNuxtApp, useRuntimeConfig } from '#app'
import {
  HOTJAR_RECORDING_COOKIE_NAME,
  HOTJAR_RECORDING_COOKIE_VALUE,
} from '~~/shared/utils/hotjar-recording'
import TheMainFooterContent from './TheMainFooterContent.vue'

vi.mock('~/composables/categories/useVerticalsLinks', () => ({
  useVerticalsLinks: async () => computed(() => []),
}))

vi.mock('~~/app/composables/useThemedAsset', () => ({
  useFooterLogoAsset: () => ref('/footer-logo.svg'),
}))

describe('TheMainFooterContent', () => {
  // GOU-3982: inside the `d-inline-flex` link, a v-img with a height only had no
  // intrinsic width and rendered at 0 px. The logos are square (300×300 viewBox).
  it('gives the footer logo an explicit square size, contained rather than cropped', async () => {
    const wrapper = await mountSuspended(TheMainFooterContent, {
      global: { stubs: { LatestReleaseBadge: true } },
    })
    await flushPromises()

    const logo = wrapper
      .findAllComponents({ name: 'VImg' })
      .find(image => image.classes().includes('footer-logo'))

    expect(logo).toBeDefined()
    expect(logo!.props('src')).toBe('/footer-logo.svg')
    expect(Number(logo!.props('width'))).toBe(40)
    expect(Number(logo!.props('height'))).toBe(40)
    expect(logo!.props('cover')).toBe(false)
    expect(logo!.attributes('style')).toContain('width: 40px')
  })
  it('links the relay page next to open data (GOU-4791)', async () => {
    const wrapper = await mountSuspended(TheMainFooterContent, {
      global: { stubs: { LatestReleaseBadge: true } },
    })
    await flushPromises()

    const hrefs = wrapper.findAll('a').map(link => link.attributes('href'))
    const openData = hrefs.indexOf('/opendata')

    expect(openData).toBeGreaterThanOrEqual(0)
    expect(hrefs[openData + 1]).toBe('/relayer-nudger')
  })

  // GOU-5346: neither page exists in the other editions.
  it.each([
    { edition: 'fr-FR', shown: true },
    { edition: 'fr-BE', shown: false },
    { edition: 'de-AT', shown: false },
  ] as const)(
    'blog and releases links in $edition: $shown',
    async ({ edition, shown }) => {
      const { locale } = useNuxtApp().$i18n
      const initialLocale = locale.value
      locale.value = edition

      const wrapper = await mountSuspended(TheMainFooterContent, {
        global: { stubs: { LatestReleaseBadge: true } },
      })
      await flushPromises()

      const hrefs = wrapper.findAll('a').map(link => link.attributes('href'))
      expect(hrefs).toContain('/opensource')
      // The test app gives no `href` to a `v-btn`: tests/ci/edition-french-content.spec.ts reads it on the build.
      expect(wrapper.find('.footer-link-btn').exists()).toBe(shown)
      expect(wrapper.find('latest-release-badge-stub').exists()).toBe(shown)

      wrapper.unmount()
      locale.value = initialLocale
    }
  )

  describe('recording chip, with the Hotjar cookie set', () => {
    const hotjarConfig = () => useRuntimeConfig().public.hotjar
    let initialMode: string

    beforeEach(() => {
      initialMode = hotjarConfig().mode
      // As `useCookie` writes it: a bare `true` would be read back as a boolean.
      const written = encodeURIComponent(
        JSON.stringify(HOTJAR_RECORDING_COOKIE_VALUE)
      )
      document.cookie = `${HOTJAR_RECORDING_COOKIE_NAME}=${written}; path=/`
    })

    afterEach(() => {
      hotjarConfig().mode = initialMode
      document.cookie = `${HOTJAR_RECORDING_COOKIE_NAME}=; path=/; max-age=0`
    })

    it.each([
      { mode: 'query', shown: true },
      { mode: 'never', shown: false },
    ])('mode $mode: shown = $shown', async ({ mode, shown }) => {
      hotjarConfig().mode = mode
      const wrapper = await mountSuspended(TheMainFooterContent, {
        global: { stubs: { LatestReleaseBadge: true } },
      })
      await flushPromises()

      expect(wrapper.findComponent({ name: 'VChip' }).exists()).toBe(shown)
    })
  })
})
