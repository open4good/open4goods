import type { H3Event } from 'h3'

import { setAccessOnlySessionCookie } from '../../utils/auth-session'
import { isOfetchError } from '../../utils/ofetch-error'

const SERVICE_TOKEN_HEADER = 'X-Service-Token'

/**
 * Read-only service session of the beta (GOU-4879): relays the service token to front-api, which decides alone whether
 * the login exists (Spring profile) and whether the token is right, then sets the access token cookie. No refresh
 * token, and no token in the body.
 */
export default defineEventHandler(async (event: H3Event) => {
  const config = useRuntimeConfig()
  setResponseHeader(event, 'Cache-Control', 'no-store')

  const token = getRequestHeader(event, SERVICE_TOKEN_HEADER)
  let accessToken: string | undefined
  try {
    const session = await $fetch<{ accessToken?: string }>(
      `${config.apiUrl}/auth/service`,
      {
        method: 'POST',
        headers: token ? { [SERVICE_TOKEN_HEADER]: token } : undefined,
      }
    )
    accessToken = session?.accessToken
  } catch (err) {
    // The FetchError carries the request headers, so the token: only its status leaves this block.
    const status = isOfetchError(err) ? err.response?.status : undefined
    if (status === 401 || status === 404) {
      throw createError({
        statusCode: status,
        statusMessage: status === 404 ? 'Not Found' : 'Unauthorized',
      })
    }
    console.error('[service-login] front-api call failed', { status })
  }

  if (!accessToken) {
    throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
  }

  setAccessOnlySessionCookie(event, config.public, accessToken)
  return sendNoContent(event, 204)
})
