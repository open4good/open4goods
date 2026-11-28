import type { GrillAnswerDto, QuestionTrackingDto } from '~~/shared/api-client'

import {
  toQuestionsError,
  useQuestionsRoute,
} from '../../../../utils/questions-route'

interface GrillPayload {
  answers?: GrillAnswerDto[]
}

export default defineEventHandler(
  async (event): Promise<QuestionTrackingDto> => {
    const { service } = useQuestionsRoute(event)
    const token = getRouterParam(event, 'token')?.trim()
    const body = await readBody<GrillPayload>(event)

    if (!token) {
      throw createError({ statusCode: 400, statusMessage: 'Missing token.' })
    }
    if (!Array.isArray(body?.answers) || body.answers.length === 0) {
      throw createError({
        statusCode: 400,
        statusMessage: 'The grill answers are required.',
      })
    }

    try {
      return await service.answerGrill(
        token,
        body.answers.map(answer => ({
          questionId: String(answer.questionId),
          choices: (answer.choices ?? []).map(String),
        }))
      )
    } catch (error) {
      throw await toQuestionsError(error)
    }
  }
)
