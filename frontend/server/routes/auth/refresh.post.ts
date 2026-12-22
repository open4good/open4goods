import type { H3Event } from 'h3'

import {
  fetchRefreshedTokens,
  setSessionCookies,
} from '../../utils/auth-session'
import { isOfetchError } from '../../utils/ofetch-error'

/**
 * Proxy endpoint to renew access and refresh tokens using the backend API.
 */
export default defineEventHandler(async (event: H3Event) => {
  const config = useRuntimeConfig()
  const refreshToken = getCookie(event, config.public.refreshCookieName)
  if (!refreshToken) {
    throw createError({
      statusCode: 401,
      statusMessage: 'Missing refresh token',
    })
  }

  try {
    const tokens = await fetchRefreshedTokens(
      config.apiUrl,
      config.public.refreshCookieName,
      refreshToken
    )
    setSessionCookies(event, config.public, tokens)
    // Return tokens to allow the client to update the auth store reactively
    return tokens
  } catch (err) {
    if (isOfetchError(err)) {
      const fallbackStatusCode = 401
      const fallbackStatusMessage = 'Refresh failed'
      const statusCode = err.response?.status ?? fallbackStatusCode
      const statusMessage = err.response?.statusText ?? fallbackStatusMessage

      let payload: unknown = err.data
      if (payload === undefined && err.response) {
        try {
          payload = await err.response.text()
        } catch (payloadReadError) {
          console.error('Refresh payload read error', payloadReadError)
        }
      }

      const fetchErrorDetails = {
        statusCode,
        statusMessage,
        payload,
      }

      // Surface backend error metadata so clients and logs stay in sync.
      console.error('Refresh fetch error', fetchErrorDetails)
      throw createError({
        statusCode,
        statusMessage,
        cause: fetchErrorDetails,
      })
    }

    console.error('Refresh error', err)
    throw createError({
      statusCode: 401,
      statusMessage: 'Refresh failed',
      cause: err,
    })
  }
})
