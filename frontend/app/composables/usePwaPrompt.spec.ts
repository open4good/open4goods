import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ref } from 'vue'

type RegisterOptions = { onNeedReload?: () => void }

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
})
