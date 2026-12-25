import type { ProductFieldOptionsResponse } from '~~/shared/api-client'
import { useProductService } from '~~/shared/api-client/services/products.services'
import { resolveEdition } from '~~/shared/utils/editions'

import { extractBackendErrorDetails } from '../../../../utils/log-backend-error'
import { setEditionCacheHeaders } from '../../../../utils/cache-headers'

export default defineEventHandler(
  async (event): Promise<ProductFieldOptionsResponse> => {
    setEditionCacheHeaders(event, 'public, max-age=600, s-maxage=600')

    const verticalIdParam = getRouterParam(event, 'verticalId')
    if (!verticalIdParam) {
      throw createError({
        statusCode: 400,
        statusMessage: 'verticalId parameter is required.',
      })
    }

    const verticalId = decodeURIComponent(verticalIdParam)

    const rawHost =
      event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
    const { edition } = resolveEdition(rawHost)

    const productService = useProductService(edition)

    try {
      return await productService.getFilterableFieldsForVertical(verticalId)
    } catch (error) {
      const backendError = await extractBackendErrorDetails(error)
      console.error(
        'Error fetching filterable fields for vertical:',
        verticalId,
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
