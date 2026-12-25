import type { H3Event } from 'h3'

import type { Edition } from '~~/shared/utils/editions'
import { resolveEdition } from '~~/shared/utils/editions'
import { useQuestionsService } from '~~/shared/api-client/services/questions.services'

import { resolveClientIp } from './client-ip'
import { extractBackendErrorDetails } from './log-backend-error'

/** Route context of the visitor questions proxy routes. */
export interface QuestionsRouteContext {
  edition: Edition
  service: ReturnType<typeof useQuestionsService>
}

/**
 * Builds the service of a question route (GOU-2818). Answers carry a tracking
 * token or a visitor's text: never cacheable. A disabled feature answers 404,
 * as the backend does.
 */
export const useQuestionsRoute = (event: H3Event): QuestionsRouteContext => {
  setResponseHeader(event, 'Cache-Control', 'private, no-store')

  if (!useRuntimeConfig(event).public.questionsEnabled) {
    throw createError({ statusCode: 404, statusMessage: 'Not Found' })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { edition } = resolveEdition(rawHost)
  // Backend daily limit and hCaptcha `remoteip` both rely on this IP.
  const clientIp = resolveClientIp(event) ?? ''

  return {
    edition,
    service: useQuestionsService(edition, clientIp),
  }
}

/** Maps a backend failure to an HTTP error, without logging the token. */
export const toQuestionsError = async (error: unknown) => {
  const backendError = await extractBackendErrorDetails(error)
  return createError({
    statusCode: backendError.statusCode,
    statusMessage: backendError.statusMessage,
    cause: error,
  })
}
