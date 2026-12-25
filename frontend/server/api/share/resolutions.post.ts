import { createError, defineEventHandler, readBody } from 'h3'
import type { ShareResolutionRequestDto } from '~~/shared/api-client'
import { useShareResolutionService } from '~~/shared/api-client/services/share-resolution.services'
import { resolveEdition } from '~~/shared/utils/editions'

import { setEditionCacheHeaders } from '../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'

export default defineEventHandler(async event => {
  setEditionCacheHeaders(event, 'private, max-age=0, no-store')

  const body = await readBody<ShareResolutionRequestDto>(event)

  if (!body?.url) {
    throw createError({
      statusCode: 400,
      statusMessage: 'URL is required to resolve a shared product',
    })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  try {
    const shareResolutionService = useShareResolutionService(edition)

    return await shareResolutionService.createResolution({
      url: body.url,
      title: body.title,
      text: body.text,
    })
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    console.error(
      'Failed to create share resolution',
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
