import type { QuestionSummaryDto } from '~~/shared/api-client'

import {
  toQuestionsError,
  useQuestionsRoute,
} from '../../utils/questions-route'

export default defineEventHandler(
  async (event): Promise<QuestionSummaryDto[]> => {
    const { service } = useQuestionsRoute(event)
    const q = String(getQuery(event).q ?? '')
      .trim()
      .slice(0, 500)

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
