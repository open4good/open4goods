import { cachedEventHandler } from 'nitropack/runtime'
import type { H3Event } from 'h3'
import { useCategoriesService } from '~~/shared/api-client/services/categories.services'
import type { VerticalConfigDto } from '~~/shared/api-client'
import { VerticalConfigDtoToJSON } from '~~/shared/api-client'
import { resolveEdition, type Edition } from '~~/shared/utils/editions'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'
import {
  EDITION_VARY_HEADERS,
  setEditionCacheHeaders,
} from '../../utils/cache-headers'

type CategoriesListCacheContext = {
  edition: Edition
}

declare module 'h3' {
  interface H3EventContext {
    categoriesListCacheContext?: CategoriesListCacheContext
  }
}

const resolveCategoriesListCacheContext = (
  event: H3Event
): CategoriesListCacheContext => {
  if (event.context.categoriesListCacheContext) {
    return event.context.categoriesListCacheContext
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  const context: CategoriesListCacheContext = {
    edition,
  }

  event.context.categoriesListCacheContext = context

  return context
}

/**
 * Categories API endpoint
 * Handles GET requests for categories with caching
 */
const handler = async (event: H3Event): Promise<VerticalConfigDto[]> => {
  setEditionCacheHeaders(event, 'public, max-age=300, s-maxage=300')

  const { edition } = resolveCategoriesListCacheContext(event)
  const categoriesService = useCategoriesService(edition)

  try {
    const categories = await categoriesService.getCategories()
    return categories.map(category => VerticalConfigDtoToJSON(category))
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    console.error(
      'Error fetching categories:',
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
  name: 'categories-list',
  // Short TTL with SWR: a vertical opened or closed shows up within minutes (GOU-3601).
  maxAge: 300,
  swr: true,
  varies: EDITION_VARY_HEADERS,
  getKey: event => {
    const { edition } = resolveCategoriesListCacheContext(event)

    return `${edition}:all`
  },
})
