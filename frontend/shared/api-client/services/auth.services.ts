/**
 * Authentication service handling the session state and the token refresh calls.
 */
import { jwtDecode } from 'jwt-decode'

interface JwtPayload {
  roles?: string[]
  username?: string
  sub?: string
  exp?: number
}

/** What a page knows of the session: the tokens stay in httpOnly cookies. */
export interface AuthStatePayload {
  roles: string[]
  isLoggedIn: boolean
  username: string | null
  /** Expiry of the access token, in milliseconds since the epoch; `null` when there is nothing to renew. */
  expiresAt: number | null
}

const anonymousState = (): AuthStatePayload => ({
  roles: [],
  isLoggedIn: false,
  username: null,
  expiresAt: null,
})

const decodeAuthStateFromToken = (
  tokenValue: string | null | undefined
): AuthStatePayload => {
  if (!tokenValue) {
    return anonymousState()
  }

  try {
    const decoded = jwtDecode<JwtPayload>(tokenValue)

    return {
      roles: decoded.roles ?? [],
      isLoggedIn: true,
      username: decoded.username ?? decoded.sub ?? null,
      expiresAt: typeof decoded.exp === 'number' ? decoded.exp * 1000 : null,
    }
  } catch {
    // The error message can quote the content of the token.
    console.error('Failed to decode JWT')
    return anonymousState()
  }
}

const isExpired = ({ expiresAt }: Pick<AuthStatePayload, 'expiresAt'>) =>
  expiresAt !== null && expiresAt <= Date.now()

/**
 * State rendered by the server (GOU-4887). An expired or missing access token with a refresh token keeps a past
 * `expiresAt`, which makes the browser renew the session. Without a refresh token (`POST /auth/service`), nothing can
 * renew an expired one: it is anonymous.
 */
const resolveSessionState = (
  accessToken: string | null | undefined,
  hasRefreshToken: boolean
): AuthStatePayload => {
  const state = decodeAuthStateFromToken(accessToken)

  if (hasRefreshToken) {
    return state.isLoggedIn ? state : { ...state, expiresAt: 0 }
  }

  return isExpired(state) ? anonymousState() : state
}

/**
 * Renews the session cookies with the refresh token cookie and returns the new state.
 */
const refresh = () =>
  $fetch<AuthStatePayload>('/auth/refresh', {
    method: 'POST',
    credentials: 'include',
  })

const logout = async () =>
  $fetch('/auth/logout', {
    method: 'POST',
  })

export const authService = {
  decodeAuthStateFromToken,
  resolveSessionState,
  isExpired,
  refresh,
  logout,
}
