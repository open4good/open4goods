import type { ImpactScoreHistory } from '~~/shared/api-client'
import { getImpactScoreHistory } from '~~/shared/api-client/services/impact-score.services'

import {
  extractBackendErrorDetails,
  logBackendError,
} from '../../../utils/log-backend-error'

/**
 * ImpactScore of a product over time (GOU-5827): proxies front-api `GET /products/{gtin}/impact-score-history`, the
 * same answer for every edition. A product without history gets an empty list of points.
 */
export default defineEventHandler(
  async (event): Promise<ImpactScoreHistory> => {
    const gtin = getRouterParam(event, 'gtin') ?? ''
    if (!/^\d{1,14}$/.test(gtin)) {
      throw createError({
        statusCode: 400,
        statusMessage: 'Product GTIN must be numeric',
      })
    }

    try {
      const history = await getImpactScoreHistory(Number(gtin))
      setResponseHeader(
        event,
        'Cache-Control',
        'public, max-age=3600, s-maxage=3600'
      )
      return history
    } catch (error) {
      const backendError = await extractBackendErrorDetails(error)
      logBackendError({
        namespace: 'server/api/products/[gtin]/impact-score-history',
        details: backendError,
      })
      throw createError({
        statusCode: backendError.statusCode,
        statusMessage: backendError.statusMessage,
        cause: error,
      })
    }
  }
)
