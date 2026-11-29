import type { QuestionSummaryDto } from '~~/shared/api-client'

import {
  toQuestionsError,
  useQuestionsRoute,
} from '../../utils/questions-route'

interface SimilarPayload {
  q?: unknown
}

/**
 * Similar published questions for the text being typed. A POST so that the
 * visitor's text stays out of URLs and access logs (GOU-2996).
 */
export default defineEventHandler(
  async (event): Promise<QuestionSummaryDto[]> => {
    const { service } = useQuestionsRoute(event)
    const body = await readBody<SimilarPayload | null>(event).catch(() => null)
    const q = (typeof body?.q === 'string' ? body.q : '').trim().slice(0, 500)

    if (!q) {
      return []
    }

    try {
      return await service.similar(q)
    } catch (error) {
      throw await toQuestionsError(error)
    }
  }
)
