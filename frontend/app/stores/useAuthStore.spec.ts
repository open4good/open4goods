import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

const logoutMock = vi.fn()
vi.mock(
  '~~/shared/api-client/services/auth.services',
  async importOriginal => ({
    authService: {
      // `auth-refresh.client.ts` reads the rest of the service in the Nuxt app of the test.
      ...(
        await importOriginal<
          typeof import('~~/shared/api-client/services/auth.services')
        >()
      ).authService,
      logout: logoutMock,
    },
  })
)

describe('useAuthStore', () => {
  beforeEach(() => {
    vi.resetModules()
    setActivePinia(createPinia())
    logoutMock.mockReset()
  })

  it('delegates logout handling to the auth service', async () => {
    logoutMock.mockResolvedValue(undefined)
    const { useAuthStore } = await import('./useAuthStore')
    const store = useAuthStore()

    await store.logout()

    expect(logoutMock).toHaveBeenCalledTimes(1)
  })
})
