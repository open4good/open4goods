import type { QuestionTrackingDto } from '~~/shared/api-client'

import {
  toQuestionsError,
  useQuestionsRoute,
} from '../../../utils/questions-route'

export default defineEventHandler(
  async (event): Promise<QuestionTrackingDto> => {
    const { service } = useQuestionsRoute(event)
    const token = getRouterParam(event, 'token')?.trim()

    if (!token) {
      throw createError({ statusCode: 400, statusMessage: 'Missing token.' })
    }

    try {
      return await service.track(token)
    } catch (error) {
      throw await toQuestionsError(error)
    }
  }
)
