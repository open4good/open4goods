import { cachedEventHandler } from 'nitropack/runtime'
import { getQuery } from 'h3'
import type { H3Event } from 'h3'
import type { CategoryNavigationDto } from '~~/shared/api-client'
import { useCategoriesService } from '~~/shared/api-client/services/categories.services'
import {
  resolveDomainLanguage,
  type DomainLanguage,
} from '~~/shared/utils/domain-language'

import { extractBackendErrorDetails } from '../../utils/log-backend-error'
import { setDomainLanguageCacheHeaders } from '../../utils/cache-headers'
import { setsToArrays } from '../../utils/sets-to-arrays'

type NavigationCacheContext = {
  domainLanguage: DomainLanguage
  googleCategoryId?: number
  path?: string
}

declare module 'h3' {
  interface H3EventContext {
    categoryNavigationCacheContext?: NavigationCacheContext
  }
}

const resolveNavigationCacheContext = (
  event: H3Event
): NavigationCacheContext => {
  if (event.context.categoryNavigationCacheContext) {
    return event.context.categoryNavigationCacheContext
  }

  const query = getQuery(event)

  const googleCategoryId = (() => {
    const rawValue = query.googleCategoryId
    if (typeof rawValue === 'string' && rawValue.length > 0) {
      const parsed = Number.parseInt(rawValue, 10)
      if (Number.isFinite(parsed)) {
        return parsed
      }

      throw createError({
        statusCode: 400,
        statusMessage: 'googleCategoryId must be a valid integer when provided',
      })
    }

    return undefined
  })()

  const path =
    typeof query.path === 'string' && query.path.length > 0
      ? query.path
      : undefined

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { domainLanguage } = resolveDomainLanguage(rawHost)

  const context: NavigationCacheContext = {
    domainLanguage,
    googleCategoryId,
    path,
  }

  event.context.categoryNavigationCacheContext = context

  return context
}

const handler = async (event: H3Event): Promise<CategoryNavigationDto> => {
  setDomainLanguageCacheHeaders(event, 'public, max-age=300, s-maxage=300')

  const { domainLanguage, googleCategoryId, path } =
    resolveNavigationCacheContext(event)
  const categoriesService = useCategoriesService(domainLanguage)

  try {
    // Cached: the body is stored before the `json-sets` plugin runs.
    return setsToArrays(
      await categoriesService.getNavigation({ googleCategoryId, path })
    )
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    console.error(
      'Error fetching category navigation:',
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
  name: 'category-navigation',
  // Short TTL with SWR: a vertical opened or closed shows up within minutes (GOU-3601).
  maxAge: 300,
  swr: true,
  getKey: event => {
    const { domainLanguage, googleCategoryId, path } =
      resolveNavigationCacheContext(event)

    return JSON.stringify({
      domainLanguage,
      googleCategoryId: googleCategoryId ?? null,
      path: path ?? null,
    })
  },
})
