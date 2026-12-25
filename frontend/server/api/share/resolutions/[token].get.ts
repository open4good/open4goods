import { useShareResolutionService } from '~~/shared/api-client/services/share-resolution.services'
import { resolveEdition } from '~~/shared/utils/editions'

import { setEditionCacheHeaders } from '../../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../../utils/log-backend-error'

export default defineEventHandler(async event => {
  setEditionCacheHeaders(event, 'private, max-age=0, no-store')

  const token = getRouterParam(event, 'token')

  if (!token) {
    throw createError({ statusCode: 400, statusMessage: 'Missing token' })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  try {
    const shareResolutionService = useShareResolutionService(edition)
    return await shareResolutionService.getResolution(token)
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    console.error(
      'Failed to fetch share resolution status',
      backendError.logMessage,
      backendError
    )

    throw createError({
      statusCode: backendError.statusCode,
      statusMessage: backendError.statusMessage,
      cause: error,
    })
  }
})
