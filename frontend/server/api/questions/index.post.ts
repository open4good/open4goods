import type { QuestionSubmitResponseDto } from '~~/shared/api-client'

import {
  toQuestionsError,
  useQuestionsRoute,
} from '../../utils/questions-route'

interface SubmitPayload {
  verticalId?: string
  question?: string
  email?: string
  hCaptchaResponse?: string
}

const clean = (value: unknown): string =>
  typeof value === 'string' ? value.trim() : ''

export default defineEventHandler(
  async (event): Promise<QuestionSubmitResponseDto> => {
    const { service } = useQuestionsRoute(event)
    const body = await readBody<SubmitPayload>(event)

    const verticalId = clean(body?.verticalId)
    const question = clean(body?.question)
    const email = clean(body?.email)
    const hCaptchaResponse = clean(body?.hCaptchaResponse)

    if (!verticalId || !question) {
      throw createError({
        statusCode: 400,
        statusMessage: 'The vertical and the question are required.',
      })
    }
    if (!hCaptchaResponse) {
      throw createError({
        statusCode: 400,
        statusMessage: 'The hCaptcha token is missing.',
      })
    }

    try {
      return await service.submit({
        verticalId,
        question,
        email: email || undefined,
        hCaptchaResponse,
      })
    } catch (error) {
      throw await toQuestionsError(error)
    }
  }
)
