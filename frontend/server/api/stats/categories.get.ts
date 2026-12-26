import { cachedEventHandler } from 'nitropack/runtime'
import type { H3Event } from 'h3'
import type { CategoriesStatsDto } from '~~/shared/api-client'
import { useStatsService } from '~~/shared/api-client/services'
import { resolveEdition, type Edition } from '~~/shared/utils/editions'
import {
  EDITION_VARY_HEADERS,
  setEditionCacheHeaders,
} from '../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'
import { setsToArrays } from '../../utils/sets-to-arrays'

type CategoriesStatsCacheContext = {
  edition: Edition
}

declare module 'h3' {
  interface H3EventContext {
    categoriesStatsCacheContext?: CategoriesStatsCacheContext
  }
}

const resolveCategoriesStatsCacheContext = (
  event: H3Event
): CategoriesStatsCacheContext => {
  if (event.context.categoriesStatsCacheContext) {
    return event.context.categoriesStatsCacheContext
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  const context: CategoriesStatsCacheContext = { edition }

  event.context.categoriesStatsCacheContext = context

  return context
}

const handler = async (event: H3Event): Promise<CategoriesStatsDto> => {
  setEditionCacheHeaders(event, 'public, max-age=300, s-maxage=300')

  const { edition } = resolveCategoriesStatsCacheContext(event)
  const statsService = useStatsService(edition)

  try {
    // Cached: the body is stored before the `json-sets` plugin runs.
    return setsToArrays(await statsService.getCategoriesStats())
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)

    console.error(
      'Error fetching categories stats:',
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
  name: 'categories-stats',
  maxAge: 300,
  varies: EDITION_VARY_HEADERS,
  getKey: event => {
    const { edition } = resolveCategoriesStatsCacheContext(event)

    return edition
  },
})
