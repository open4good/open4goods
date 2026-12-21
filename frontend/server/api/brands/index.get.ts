import type { BrandRankingDto } from '~~/shared/api-client'
import { useBrandsService } from '~~/shared/api-client/services/brands.services'
import { resolveDomainLanguage } from '~~/shared/utils/domain-language'

import { setDomainLanguageCacheHeaders } from '../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'

/**
 * Brands of a category, by rank (GOU-4664): proxies front-api
 * `GET /brands?verticalId=`, whose entries carry the slug of a served brand
 * page. Answers 404 while `brandPagesEnabled` is off, without calling
 * front-api, as `[slug].get.ts` does. The DTO holds no date, so it is returned
 * as the generated client parsed it.
 */
export default defineEventHandler(async (event): Promise<BrandRankingDto> => {
  if (!useRuntimeConfig(event).public.brandPagesEnabled) {
    setResponseHeader(event, 'Cache-Control', 'no-store')
    throw createError({ statusCode: 404, statusMessage: 'Not Found' })
  }

  const verticalId = String(getQuery(event).verticalId ?? '').trim()
  if (!verticalId) {
    throw createError({ statusCode: 400, statusMessage: 'Missing verticalId' })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { domainLanguage } = resolveDomainLanguage(rawHost)

  try {
    const ranking =
      await useBrandsService(domainLanguage).getBrandRanking(verticalId)
    setDomainLanguageCacheHeaders(event, 'public, max-age=3600, s-maxage=3600')
    return ranking
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    if (backendError.statusCode !== 404) {
      console.error(
        'Error fetching brand ranking',
        backendError.logMessage,
        backendError
      )
    }

    throw createError({
      statusCode: backendError.statusCode,
      statusMessage: backendError.statusMessage,
      cause: error,
    })
  }
})
