import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { nextTick, ref } from 'vue'

import PwaInstallPrompt from '../components/pwa/PwaInstallPrompt.vue'

type RegisterOptions = {
  onNeedReload?: () => void
  onOfflineReady?: () => void
}

const useRegisterSW = vi.hoisted(() => vi.fn())

vi.mock('virtual:pwa-register/vue', () => ({ useRegisterSW }))

describe('usePwaPrompt', () => {
  beforeEach(() => {
    useRegisterSW.mockReset()
    useRegisterSW.mockReturnValue({
      needRefresh: ref(false),
      offlineReady: ref(false),
      updateServiceWorker: async () => {},
    })
  })

  it('keeps the page in place when a new service worker takes over', async () => {
    const { usePwaPrompt } = await import('./usePwaPrompt')

    usePwaPrompt()

    // Without this handler, the plugin calls `window.location.reload()` itself.
    const options = useRegisterSW.mock.calls[0]?.[0] as RegisterOptions
    expect(options.onNeedReload).toBeTypeOf('function')
  })

  it('shows nothing when the service worker is ready', async () => {
    const offlineReady = ref(false)
    useRegisterSW.mockReturnValue({
      needRefresh: ref(false),
      offlineReady,
      updateServiceWorker: async () => {},
    })
    const wrapper = await mountSuspended(PwaInstallPrompt)

    const options = useRegisterSW.mock.calls[0]?.[0] as RegisterOptions
    options.onOfflineReady?.()
    offlineReady.value = true
    await nextTick()

    expect(wrapper.find('.pwa-prompts').exists()).toBe(true)
    expect(wrapper.text()).toBe('')
    expect(wrapper.find('.v-alert').exists()).toBe(false)
    // Closed or open: the removed message waited for an idle page before it opened (GOU-5474).
    expect(wrapper.findComponent({ name: 'VSnackbar' }).exists()).toBe(false)
  })
})
