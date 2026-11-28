import { getQuery } from 'h3'

import type { PageDtoQuestionSummaryDto } from '~~/shared/api-client'
import { useQuestionsService } from '~~/shared/api-client/services/questions.services'
import { resolveDomainLanguage } from '~~/shared/utils/domain-language'

import { setDomainLanguageCacheHeaders } from '../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'

const toInt = (value: unknown, fallback: number, min: number, max: number) => {
  const parsed = Number.parseInt(String(value ?? ''), 10)
  return Number.isFinite(parsed)
    ? Math.min(max, Math.max(min, parsed))
    : fallback
}

/** Published visitor questions, newest first (ADR 0023). `vertical` narrows the list. */
export default defineEventHandler(
  async (event): Promise<PageDtoQuestionSummaryDto> => {
    setDomainLanguageCacheHeaders(event, 'public, max-age=300, s-maxage=300')

    const query = getQuery(event)
    const rawHost =
      event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
    const { domainLanguage } = resolveDomainLanguage(rawHost)
    const vertical =
      typeof query.vertical === 'string' && query.vertical.trim()
        ? query.vertical.trim()
        : undefined

    try {
      return await useQuestionsService(domainLanguage).listPages({
        vertical,
        page: toInt(query.page, 0, 0, 10_000),
        size: toInt(query.size, 20, 1, 100),
      })
    } catch (error) {
      const backendError = await extractBackendErrorDetails(error)
      console.error('Error listing question pages', backendError.logMessage)
      throw createError({
        statusCode: backendError.statusCode,
        statusMessage: backendError.statusMessage,
        cause: error,
      })
    }
  }
)
