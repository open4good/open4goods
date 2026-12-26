import { cachedEventHandler } from 'nitropack/runtime'
import { createError } from 'h3'
import type { H3Event } from 'h3'
import type { CommercialEvent } from '~~/shared/api-client'
import { useCommercialEventsService } from '~~/shared/api-client/services/commercial-events.services'
import { resolveEdition, type Edition } from '~~/shared/utils/editions'

import { extractBackendErrorDetails } from '../../utils/log-backend-error'
import {
  EDITION_VARY_HEADERS,
  setEditionCacheHeaders,
} from '../../utils/cache-headers'

type CommercialEventsCacheContext = {
  edition: Edition
}

declare module 'h3' {
  interface H3EventContext {
    commercialEventsCacheContext?: CommercialEventsCacheContext
  }
}

const resolveCommercialEventsCacheContext = (
  event: H3Event
): CommercialEventsCacheContext => {
  if (event.context.commercialEventsCacheContext) {
    return event.context.commercialEventsCacheContext
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  const context: CommercialEventsCacheContext = {
    edition,
  }

  event.context.commercialEventsCacheContext = context

  return context
}

const handler = async (event: H3Event): Promise<CommercialEvent[]> => {
  setEditionCacheHeaders(event, 'public, max-age=86400, s-maxage=86400')

  const { edition } = resolveCommercialEventsCacheContext(event)
  const service = useCommercialEventsService(edition)

  try {
    return await service.listCommercialEvents()
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    console.error(
      'Error fetching commercial events:',
      backendError.logMessage,
      backendError
    )

    throw createError({
      statusCode: backendError.statusCode,
      statusMessage: backendError.statusMessage,
      cause: error,
    })
  }
}

export default cachedEventHandler(handler, {
  name: 'commercial-events',
  // The whole calendar, dated in the front-api configuration: an event that starts or ends does not change the answer.
  maxAge: 86400,
  varies: EDITION_VARY_HEADERS,
  getKey: event => {
    const { edition } = resolveCommercialEventsCacheContext(event)

    return `${edition}:all`
  },
})
