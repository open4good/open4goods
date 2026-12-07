import { cachedEventHandler } from 'nitropack/runtime'
import { createError, getQuery } from 'h3'
import type { H3Event } from 'h3'
import type { ProductDto } from '~~/shared/api-client'
import { ProductDtoFromJSON, StatsApi } from '~~/shared/api-client'
import { resolveDomainLanguage } from '~~/shared/utils/domain-language'
import { setDomainLanguageCacheHeaders } from '../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'
import { setsToArrays } from '../../utils/sets-to-arrays'
import { createBackendApiConfig } from '~~/shared/api-client/services/createBackendApiConfig'

type RandomStatsCacheContext = {
  domainLanguage: string
  num: number
  minOffersCount: number
}

declare module 'h3' {
  interface H3EventContext {
    randomStatsCacheContext?: RandomStatsCacheContext
  }
}

const resolveRandomStatsCacheContext = (
  event: H3Event
): RandomStatsCacheContext => {
  if (event.context.randomStatsCacheContext) {
    return event.context.randomStatsCacheContext
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { domainLanguage } = resolveDomainLanguage(rawHost)

  const query = getQuery(event)
  const num = typeof query.num === 'string' ? parseInt(query.num, 10) : 1
  const minOffersCount =
    typeof query.minOffersCount === 'string'
      ? parseInt(query.minOffersCount, 10)
      : 1

  const context: RandomStatsCacheContext = {
    domainLanguage,
    num,
    minOffersCount,
  }

  event.context.randomStatsCacheContext = context

  return context
}

const handler = async (event: H3Event): Promise<ProductDto[]> => {
  setDomainLanguageCacheHeaders(event, 'public, max-age=60, s-maxage=60')

  const { domainLanguage, num, minOffersCount } =
    resolveRandomStatsCacheContext(event)
  const statsApi = new StatsApi(createBackendApiConfig())

  try {
    // The generated client decodes this endpoint as a single ProductDto while
    // the backend returns an array: read the raw body and map each item.
    const response = await statsApi.randomRaw({
      domainLanguage: domainLanguage as 'fr' | 'en',
      num,
      minOffersCount,
    })
    const body: unknown = await response.raw.json()

    if (!Array.isArray(body)) {
      console.error('Unexpected random products payload: not an array')
      return []
    }

    // Cached: the body is stored before the `json-sets` plugin runs.
    return setsToArrays(body.map(item => ProductDtoFromJSON(item)))
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)

    console.error(
      'Error fetching random products:',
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
  name: 'random-products',
  maxAge: 60,
  getKey: event => {
    const { domainLanguage, num, minOffersCount } =
      resolveRandomStatsCacheContext(event)

    return `${domainLanguage}-${num}-${minOffersCount}`
  },
})
