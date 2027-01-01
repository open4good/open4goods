import { defineEventHandler, setResponseHeader } from 'h3'
import type { ImpactScoreCalculationDto } from '~~/shared/api-client'

import { setEditionCacheHeaders } from '../../../utils/cache-headers'
import {
  PRODUCT_CACHE_CONTROL,
  readByGtinParam,
} from '../../../utils/product-by-gtin'

/**
 * "Compute it again": the calculation file of the ImpactScore of a product
 * (methodology version 3, GOU-5825), sent as the download
 * `impact-score-{gtin}.json`. It holds the values, the scale, the weight and
 * the points of each criterion, and the rule: enough to find the displayed
 * score without another call. front-api answers 404 when the product has no
 * detail (not rated, before version 3, a score its criteria do not explain):
 * the status is passed on as it is, without cache header. Only a file sent is
 * cached, as the history of the score is.
 */
export default defineEventHandler(
  async (event): Promise<ImpactScoreCalculationDto> => {
    const calculation = await readByGtinParam(
      event,
      'server/api/products/[gtin]/impact-score-calculation',
      (service, gtin) => service.getImpactScoreCalculation(gtin)
    )
    setEditionCacheHeaders(event, PRODUCT_CACHE_CONTROL)
    setResponseHeader(
      event,
      'Content-Disposition',
      `attachment; filename="impact-score-${calculation.gtin}.json"`
    )
    return calculation
  }
)
