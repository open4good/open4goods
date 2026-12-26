import { cachedEventHandler } from 'nitropack/runtime'
import type { H3Event } from 'h3'
import { useAssistantConfigsService } from '~~/shared/api-client/services/assistant-configs.services'
import type { AssistantConfigDto } from '~~/shared/api-client'
import { AssistantConfigDtoToJSON } from '~~/shared/api-client'
import { resolveEdition, type Edition } from '~~/shared/utils/editions'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'
import {
  EDITION_VARY_HEADERS,
  setEditionCacheHeaders,
} from '../../utils/cache-headers'

type AssistantConfigsCacheContext = {
  edition: Edition
}

declare module 'h3' {
  interface H3EventContext {
    assistantConfigsCacheContext?: AssistantConfigsCacheContext
  }
}

const resolveAssistantConfigsCacheContext = (
  event: H3Event
): AssistantConfigsCacheContext => {
  if (event.context.assistantConfigsCacheContext) {
    return event.context.assistantConfigsCacheContext
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  const context: AssistantConfigsCacheContext = {
    edition,
  }

  event.context.assistantConfigsCacheContext = context

  return context
}

/**
 * Assistant configs API endpoint
 * Handles GET requests for assistant configs with caching
 */
const handler = async (event: H3Event): Promise<AssistantConfigDto[]> => {
  setEditionCacheHeaders(event, 'public, max-age=900, s-maxage=900')

  const { edition } = resolveAssistantConfigsCacheContext(event)
  const assistantsService = useAssistantConfigsService(edition)

  try {
    const configs = await assistantsService.getAssistantConfigs()
    return configs.map(config => AssistantConfigDtoToJSON(config))
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    console.error(
      'Error fetching assistant configs:',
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
  name: 'assistant-configs-list',
  maxAge: 900,
  varies: EDITION_VARY_HEADERS,
  getKey: event => {
    const { edition } = resolveAssistantConfigsCacheContext(event)

    return `${edition}:all`
  },
})
