import type { GrillAnswerDto, QuestionTrackingDto } from '~~/shared/api-client'

import {
  toQuestionsError,
  useQuestionsRoute,
} from '../../../../utils/questions-route'

// Same bounds as the front-api GrillAnswersRequestDto and GrillAnswerDto.
const MAX_ANSWERS = 5
const MAX_QUESTION_ID_LENGTH = 50
const MAX_CHOICES = 10
const MAX_CHOICE_LENGTH = 300

const isBoundedText = (value: unknown, maxLength: number): value is string =>
  typeof value === 'string' &&
  value.trim().length > 0 &&
  value.length <= maxLength

/**
 * Validates the grill answers before the upstream call (GOU-2996): a malformed
 * body is a 400, not a 500. Returns `null` when the body does not match.
 */
const parseAnswers = (body: unknown): GrillAnswerDto[] | null => {
  const answers = (body as { answers?: unknown } | null)?.answers

  if (
    !Array.isArray(answers) ||
    answers.length === 0 ||
    answers.length > MAX_ANSWERS
  ) {
    return null
  }

  const parsed: GrillAnswerDto[] = []
  for (const answer of answers as unknown[]) {
    const { questionId, choices } = (answer ?? {}) as Record<string, unknown>
    if (
      !isBoundedText(questionId, MAX_QUESTION_ID_LENGTH) ||
      !Array.isArray(choices) ||
      choices.length === 0 ||
      choices.length > MAX_CHOICES ||
      !choices.every(choice => isBoundedText(choice, MAX_CHOICE_LENGTH))
    ) {
      return null
    }
    parsed.push({ questionId, choices: [...choices] })
  }

  return parsed
}

export default defineEventHandler(
  async (event): Promise<QuestionTrackingDto> => {
    const { service } = useQuestionsRoute(event)
    const token = getRouterParam(event, 'token')?.trim()

    if (!token) {
      throw createError({ statusCode: 400, statusMessage: 'Missing token.' })
    }

    let body: unknown
    try {
      body = await readBody(event)
    } catch {
      throw createError({
        statusCode: 400,
        statusMessage: 'The request body is not valid JSON.',
      })
    }

    const answers = parseAnswers(body)
    if (!answers) {
      throw createError({
        statusCode: 400,
        statusMessage:
          'The grill answers are required and must be well formed.',
      })
    }

    try {
      return await service.answerGrill(token, answers)
    } catch (error) {
      throw await toQuestionsError(error)
    }
  }
)
