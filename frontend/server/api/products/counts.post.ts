import { createError, defineEventHandler, readBody } from 'h3'

import { useProductService } from '~~/shared/api-client/services/products.services'
import type { ProductCountsPayload } from '~~/shared/types/product-counts'
import { resolveEdition } from '~~/shared/utils/editions'
import { widenSecondHandFilters } from '~~/shared/utils/offer-condition'

import { extractBackendErrorDetails } from '../../utils/log-backend-error'
import { setEditionCacheHeaders } from '../../utils/cache-headers'

/**
 * Number of products of each choice of the « Affiner votre choix » column (GOU-5128): proxies `POST /products/counts`
 * of front-api. The filters are widened as in `cards.post.ts`, so a choice announces the number the list then shows.
 */
export default defineEventHandler(
  async (event): Promise<Record<string, number>> => {
    setEditionCacheHeaders(event, 'private, no-store')

    const payload = await readBody<Partial<ProductCountsPayload> | null>(event)

    if (!payload?.verticalId || !Array.isArray(payload.counts)) {
      throw createError({
        statusCode: 400,
        statusMessage: 'A category and its counts are required.',
      })
    }

    const rawHost =
      event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
    const { edition } = resolveEdition(rawHost)

    try {
      return await useProductService(edition).countProducts(
        payload.verticalId,
        payload.counts.map(count => ({
          key: count?.key,
          filters: widenSecondHandFilters(count?.filters),
        })),
        true
      )
    } catch (error) {
      const backendError = await extractBackendErrorDetails(error)
      console.error(
        'Error counting products:',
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
)
