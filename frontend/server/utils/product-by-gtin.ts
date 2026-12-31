import { createError, getRouterParam } from 'h3'
import type { H3Event } from 'h3'
import { useProductService } from '~~/shared/api-client/services/products.services'
import type { ProductDto } from '~~/shared/api-client'
import { resolveEdition } from '~~/shared/utils/editions'

import {
  extractBackendErrorDetails,
  logBackendError,
} from './log-backend-error'
import { setEditionCacheHeaders } from './cache-headers'

type ProductService = ReturnType<typeof useProductService>

/** Cache of what is read about a product, by edition: five minutes. */
export const PRODUCT_CACHE_CONTROL = 'public, max-age=300, s-maxage=300'

/**
 * Reads the `gtin` route parameter and asks front-api, through `read`, for
 * something about that product in the request's edition. It sets no cache
 * header: the caller does. Backend errors are logged under `namespace` and
 * rethrown with their status (a 404 of front-api stays a 404).
 */
export const readByGtinParam = async <T>(
  event: H3Event,
  namespace: string,
  read: (service: ProductService, gtin: number) => Promise<T>
): Promise<T> => {
  const gtinParam = getRouterParam(event, 'gtin')

  if (!gtinParam) {
    throw createError({
      statusCode: 400,
      statusMessage: 'Product GTIN is required',
    })
  }

  const parsedGtin = Number.parseInt(gtinParam, 10)

  if (!Number.isFinite(parsedGtin)) {
    throw createError({
      statusCode: 400,
      statusMessage: 'Product GTIN must be numeric',
    })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  const productService = useProductService(edition)

  try {
    return await read(productService, parsedGtin)
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    logBackendError({ namespace, details: backendError })

    throw createError({
      statusCode: backendError.statusCode,
      statusMessage: backendError.statusMessage,
      cause: error,
    })
  }
}

/**
 * The product of the `gtin` route parameter, in the request's edition, with the
 * edition cache headers. Shared by `/api/products/{gtin}` and
 * `/api/products/{gtin}/attributes` (GOU-5635).
 */
export const fetchProductByGtinParam = (
  event: H3Event,
  namespace: string
): Promise<ProductDto> => {
  setEditionCacheHeaders(event, PRODUCT_CACHE_CONTROL)
  return readByGtinParam(event, namespace, (service, gtin) =>
    service.getProductByGtin(gtin, true)
  )
}
