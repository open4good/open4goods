import type { QuestionPageDto } from '~~/shared/api-client'
import { useQuestionsService } from '~~/shared/api-client/services/questions.services'
import { resolveDomainLanguage } from '~~/shared/utils/domain-language'

import { setDomainLanguageCacheHeaders } from '../../../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../../../utils/log-backend-error'

/** One published visitor question page (ADR 0023). 404 when it does not exist or is withdrawn. */
export default defineEventHandler(async (event): Promise<QuestionPageDto> => {
  setDomainLanguageCacheHeaders(event, 'public, max-age=300, s-maxage=300')

  const vertical = getRouterParam(event, 'vertical')
  const slug = getRouterParam(event, 'slug')
  if (!vertical || !slug) {
    throw createError({
      statusCode: 400,
      statusMessage: 'Vertical and slug are required',
    })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { domainLanguage } = resolveDomainLanguage(rawHost)

  try {
    return await useQuestionsService(domainLanguage).getPage(vertical, slug)
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    if (backendError.statusCode !== 404) {
      console.error('Error reading question page', backendError.logMessage)
    }
    throw createError({
      statusCode: backendError.statusCode,
      statusMessage: backendError.statusMessage,
      cause: error,
    })
  }
})
