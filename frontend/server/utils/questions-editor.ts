import type { H3Event } from 'h3'
import { createError, getCookie, getRouterParam } from 'h3'
import { useRuntimeConfig } from '#imports'

import { Configuration, QuestionsEditorApi } from '~~/shared/api-client'
import { createBackendApiConfig } from '~~/shared/api-client/services/createBackendApiConfig'
import {
  resolveDomainLanguage,
  type NuxtLocale,
} from '~~/shared/utils/domain-language'

import { requireAdminAccess } from './auth'
import { setDomainLanguageCacheHeaders } from './cache-headers'
import {
  extractBackendErrorDetails,
  logBackendError,
} from './log-backend-error'

/**
 * Editor-side access to the visitor questions API (ADR 0023, section 8).
 * front-api checks the editor role on the bearer token itself, so the
 * editor's access token is forwarded next to the shared machine token.
 */
export interface QuestionsEditorContext {
  api: QuestionsEditorApi
  edition: NuxtLocale
}

export const createQuestionsEditorContext = (
  event: H3Event
): QuestionsEditorContext => {
  requireAdminAccess(event)
  setDomainLanguageCacheHeaders(event, 'private, no-store')

  const config = useRuntimeConfig()
  const token = getCookie(
    event,
    config.public.tokenCookieName ?? 'access_token'
  )
  const base = createBackendApiConfig()
  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { locale: edition } = resolveDomainLanguage(rawHost)

  const api = new QuestionsEditorApi(
    new Configuration({
      basePath: base.basePath,
      headers: { ...base.headers, Authorization: `Bearer ${token}` },
    })
  )
  return { api, edition }
}

/** Reads the `id` route parameter or fails with a 400. */
export const requireQuestionId = (event: H3Event): string => {
  const id = getRouterParam(event, 'id')
  if (!id) {
    throw createError({ statusCode: 400, statusMessage: 'Missing question id' })
  }
  return id
}

/** Runs a backend call and maps its failure to the backend status code. */
export const callQuestionsBackend = async <T>(
  namespace: string,
  call: () => Promise<T>
): Promise<T> => {
  try {
    return await call()
  } catch (error) {
    const details = await extractBackendErrorDetails(error)
    logBackendError({ namespace, details })
    throw createError({
      statusCode: details.statusCode,
      statusMessage: details.statusMessage,
      cause: error,
    })
  }
}
