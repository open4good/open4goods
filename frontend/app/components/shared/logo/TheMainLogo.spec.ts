import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { describe, expect, it, vi, afterEach } from 'vitest'
import { ref } from 'vue'
import TheMainLogo from './The-main-logo.vue'

// Mock dependencies
vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
  }),
}))

// We want to test the REAL useLogoAsset behavior, but we might need to mock some underlying composables it uses
// derived from checking useThemedAsset.ts, it uses useTheme from vuetify
vi.mock('vuetify', async importOriginal => ({
  ...(await importOriginal<typeof import('vuetify')>()),
  useTheme: () => ({
    global: {
      name: ref('light'),
    },
  }),
}))

describe('TheMainLogo', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('renders the logo image with a valid src', async () => {
    const wrapper = await mountSuspended(TheMainLogo)
    await flushPromises()

    const img = wrapper.find('img.main-logo')
    expect(img.exists()).toBe(true)

    // The asset URL resolves asynchronously (useThemedAsset's watchEffect); wait for
    // it instead of a fixed delay, which is flaky under a loaded full-suite run.
    const src = await vi.waitFor(() => {
      const value = img.attributes('src')
      if (!value) throw new Error('logo src not resolved yet')
      return value
    })
    console.log('Resolved Logo SRC:', src)

    // The asset is inlined as a data URI by the build system
    expect(src).toBeTruthy()
    expect(src).toContain('data:image/svg+xml')
    expect(src).not.toContain('undefined')
    expect(src).not.toContain('null')
  })
})
