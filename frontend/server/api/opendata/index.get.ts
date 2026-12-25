import type { OpenDataOverviewDto } from '~~/shared/api-client'
import { useOpenDataService } from '~~/shared/api-client/services/opendata.services'
import { resolveEdition } from '~~/shared/utils/editions'

import {
  extractBackendErrorDetails,
  logBackendError,
} from '../../utils/log-backend-error'
import { setEditionCacheHeaders } from '../../utils/cache-headers'

export default defineEventHandler(
  async (event): Promise<OpenDataOverviewDto> => {
    setEditionCacheHeaders(event, 'public, max-age=300, s-maxage=300')

    const rawHost =
      event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
    const { edition } = resolveEdition(rawHost)

    const openDataService = useOpenDataService(edition)

    try {
      return await openDataService.fetchOverview()
    } catch (error) {
      const backendError = await extractBackendErrorDetails(error)
      logBackendError({
        namespace: 'opendata:overview',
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
