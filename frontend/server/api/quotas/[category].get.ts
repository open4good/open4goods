import { createError, defineEventHandler, getRouterParam } from 'h3'
import { IpQuotaCategory, type IpQuotaStatusDto } from '~~/shared/api-client'
import { useQuotaService } from '~~/shared/api-client/services/quota.services'
import { resolveEdition } from '~~/shared/utils/editions'

import {
  extractBackendErrorDetails,
  logBackendError,
} from '../../utils/log-backend-error'
import { setEditionCacheHeaders } from '../../utils/cache-headers'

const isQuotaCategory = (value: string): value is IpQuotaCategory =>
  Object.values(IpQuotaCategory).includes(value as IpQuotaCategory)

export default defineEventHandler(async (event): Promise<IpQuotaStatusDto> => {
  setEditionCacheHeaders(event, 'no-store')

  const categoryParam = getRouterParam(event, 'category')
  if (!categoryParam || !isQuotaCategory(categoryParam)) {
    throw createError({
      statusCode: 400,
      statusMessage: 'Invalid quota category.',
    })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)

  const quotaService = useQuotaService(edition)

  try {
    return await quotaService.getQuotaStatus(categoryParam)
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    logBackendError({
      namespace: 'quota:status',
      details: backendError,
    })

    throw createError({
      statusCode: backendError.statusCode,
      statusMessage: backendError.statusMessage,
      cause: error,
    })
  }
})
