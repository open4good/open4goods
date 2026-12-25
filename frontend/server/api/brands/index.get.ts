import type { BrandRankingDto } from '~~/shared/api-client'
import { useBrandsService } from '~~/shared/api-client/services/brands.services'
import { resolveEdition } from '~~/shared/utils/editions'

import { setEditionCacheHeaders } from '../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'

/**
 * Brands of a category, by rank (GOU-4664): proxies front-api
 * `GET /brands?verticalId=`, whose entries carry the slug of a served brand
 * page. The DTO holds no date, so it is returned
 * as the generated client parsed it.
 */
export default defineEventHandler(async (event): Promise<BrandRankingDto> => {
  const verticalId = String(getQuery(event).verticalId ?? '').trim()
  if (!verticalId) {
    throw createError({ statusCode: 400, statusMessage: 'Missing verticalId' })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  try {
    const ranking = await useBrandsService(edition).getBrandRanking(verticalId)
    setEditionCacheHeaders(event, 'public, max-age=3600, s-maxage=3600')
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
