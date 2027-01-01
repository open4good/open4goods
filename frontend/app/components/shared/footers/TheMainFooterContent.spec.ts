import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { computed, ref } from 'vue'
import { useNuxtApp } from '#app'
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
    expect(hrefs[openData + 2]).toBe('/presse')
  })

  it.each([
    {
      edition: 'fr-FR',
      paths: ['/politique-confidentialite', '/mentions-legales'],
    },
    {
      edition: 'fr-BE',
      paths: ['/politique-confidentialite', '/mentions-legales'],
    },
    { edition: 'de-AT', paths: ['/datenschutz', '/impressum'] },
  ] as const)(
    'links the legal pages of $edition (GOU-5304)',
    async ({ edition, paths }) => {
      const { locale } = useNuxtApp().$i18n
      const initialLocale = locale.value
      locale.value = edition

      const wrapper = await mountSuspended(TheMainFooterContent, {
        global: { stubs: { LatestReleaseBadge: true } },
      })
      await flushPromises()

      const hrefs = wrapper.findAll('a').map(link => link.attributes('href'))
      expect(hrefs).toEqual(expect.arrayContaining([...paths]))

      wrapper.unmount()
      locale.value = initialLocale
    }
  )

  // GOU-5346, GOU-5738: none of these pages exists in the other editions.
  it.each([
    { edition: 'fr-FR', shown: true },
    { edition: 'fr-BE', shown: false },
    { edition: 'de-AT', shown: false },
  ] as const)(
    'blog, releases and press links in $edition: $shown',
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
      expect(hrefs.includes('/presse')).toBe(shown)
      // The test app gives no `href` to a `v-btn`: tests/ci/edition-french-content.spec.ts reads it on the build.
      expect(wrapper.find('.footer-link-btn').exists()).toBe(shown)
      expect(wrapper.find('latest-release-badge-stub').exists()).toBe(shown)

      wrapper.unmount()
      locale.value = initialLocale
    }
  )

  it.each([
    { edition: 'fr-FR', notices: [] },
    { edition: 'fr-BE', notices: [] },
    { edition: 'de-AT', notices: ['Preise inkl. USt., ohne Versandkosten.'] },
  ] as const)(
    'says what the prices include in $edition: $notices (GOU-5304)',
    async ({ edition, notices }) => {
      const { locale, loadLocaleMessages } = useNuxtApp().$i18n
      const initialLocale = locale.value
      await loadLocaleMessages(edition)
      locale.value = edition

      const wrapper = await mountSuspended(TheMainFooterContent, {
        global: { stubs: { LatestReleaseBadge: true } },
      })
      await flushPromises()

      expect(
        wrapper.findAll('.price-tax-notice').map(notice => notice.text())
      ).toEqual(notices)

      wrapper.unmount()
      locale.value = initialLocale
    }
  )
})
