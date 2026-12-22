import { mount } from '@vue/test-utils'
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

  it('renders the logo image with a valid src at the first render', () => {
    // Not `mountSuspended`: it awaits, which hides a src filled after the first render (GOU-4894).
    const wrapper = mount(TheMainLogo, {
      global: { stubs: { NuxtLink: { template: '<a><slot /></a>' } } },
    })
    const src = wrapper.get('img.main-logo').attributes('src')

    // The asset is inlined as a data URI by the build system
    expect(src).toContain('data:image/svg+xml')
    expect(src).not.toContain('undefined')
    expect(src).not.toContain('null')
  })
})
