import type { StaticPartnerDto } from '~~/shared/api-client'
import { usePartnerService } from '~~/shared/api-client/services/partners.services'
import { resolveEdition } from '~~/shared/utils/editions'

import {
  extractBackendErrorDetails,
  logBackendError,
} from '../../utils/log-backend-error'
import { setEditionCacheHeaders } from '../../utils/cache-headers'

export default defineEventHandler(
  async (event): Promise<StaticPartnerDto[]> => {
    setEditionCacheHeaders(event, 'public, max-age=900, s-maxage=900')

    const rawHost =
      event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
    const { edition } = resolveEdition(rawHost)

    const partnerService = usePartnerService(edition)

    try {
      return await partnerService.fetchEcosystemPartners()
    } catch (error) {
      const backendError = await extractBackendErrorDetails(error)

      logBackendError({
        namespace: 'partners:ecosystem',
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
