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

  describe('resolveSessionState', () => {
    const inSeconds = (delay: number) => Math.floor(Date.now() / 1000) + delay
    const accessToken = (exp: number) =>
      [{ alg: 'HS256' }, { sub: 'owner', roles: ['ROLE_SITEEDITOR'], exp }]
        .map(part => Buffer.from(JSON.stringify(part)).toString('base64url'))
        .concat('signature')
        .join('.')
    const signedIn = (exp: number) => ({
      roles: ['ROLE_SITEEDITOR'],
      isLoggedIn: true,
      username: 'owner',
      expiresAt: exp * 1000,
    })
    const signedOut = (expiresAt: number | null) => ({
      roles: [],
      isLoggedIn: false,
      username: null,
      expiresAt,
    })
    const valid = inSeconds(600)
    const past = inSeconds(-600)

    it.each([
      ['no cookie', undefined, false, signedOut(null), false],
      ['a valid session', accessToken(valid), true, signedIn(valid), false],
      [
        'a valid service session',
        accessToken(valid),
        false,
        signedIn(valid),
        false,
      ],
      ['an expired session', accessToken(past), true, signedIn(past), true],
      [
        'an expired service session',
        accessToken(past),
        false,
        signedOut(null),
        false,
      ],
      ['a refresh token alone', null, true, signedOut(0), true],
    ])('%s', (_case, token, hasRefreshToken, state, renewed) => {
      expect(authService.resolveSessionState(token, hasRefreshToken)).toEqual(
        state
      )
      expect(authService.isExpired(state)).toBe(renewed)
    })

    it('renews an unreadable access token without logging it', () => {
      const consoleErrorSpy = vi
        .spyOn(console, 'error')
        .mockImplementation(() => {})

      expect(authService.resolveSessionState('not-a-token', true)).toEqual(
        signedOut(0)
      )
      expect(consoleErrorSpy.mock.calls).toEqual([['Failed to decode JWT']])
      consoleErrorSpy.mockRestore()
    })
  })
})

afterAll(() => {
  vi.unstubAllGlobals()
})
