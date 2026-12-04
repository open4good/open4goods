import { afterAll, beforeEach, describe, expect, it, vi } from 'vitest'

const fetchMock = vi.fn()
vi.stubGlobal('$fetch', fetchMock)

let authService: (typeof import('./auth.services'))['authService']

describe('authService helpers', () => {
  beforeEach(async () => {
    fetchMock.mockReset()
    fetchMock.mockResolvedValue(undefined)
    vi.resetModules()
    ;({ authService } = await import('./auth.services'))
  })

  it('calls the logout endpoint without mutating state', async () => {
    await authService.logout()

    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock).toHaveBeenCalledWith('/auth/logout', { method: 'POST' })
  })
})

afterAll(() => {
  vi.unstubAllGlobals()
})
