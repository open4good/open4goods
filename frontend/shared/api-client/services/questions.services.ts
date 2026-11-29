import { QuestionsApi } from '..'
import type {
  GrillAnswerDto,
  InitOverrideFunction,
  PageDtoQuestionSummaryDto,
  QuestionPageDto,
  QuestionSubmitRequestDto,
  QuestionSubmitResponseDto,
  QuestionSummaryDto,
  QuestionTrackingDto,
} from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * Service wrapper for the visitor questions funnel (ADR 0023): submission,
 * tracking by token, grill answers and similar published questions.
 *
 * The client IP is forwarded so that the backend daily limit applies per
 * visitor, not per frontend instance.
 */
export const useQuestionsService = (
  domainLanguage: DomainLanguage,
  clientIp = ''
) => {
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  const isServerRuntime = import.meta.server || isVitest
  let api: QuestionsApi | undefined

  const resolveApi = () => {
    if (!isServerRuntime) {
      throw new Error(
        'useQuestionsService() is only available on the server runtime.'
      )
    }

    if (!api) {
      api = new QuestionsApi(createBackendApiConfig())
    }

    return api
  }

  // A function, not a RequestInit: the generated runtime spreads an object override over the
  // request init, which would replace its headers (X-Shared-Token, Content-Type).
  const overrides: InitOverrideFunction | undefined = clientIp
    ? async ({ init }) => ({
        headers: {
          ...(init.headers as Record<string, string>),
          'X-Forwarded-For': clientIp,
          'X-Real-Ip': clientIp,
        },
      })
    : undefined
  const language = domainLanguage === 'fr' ? 'fr' : 'en'

  const submit = (
    payload: QuestionSubmitRequestDto
  ): Promise<QuestionSubmitResponseDto> =>
    resolveApi().submitQuestion(
      { domainLanguage: language, questionSubmitRequestDto: payload },
      overrides
    )

  const track = (token: string): Promise<QuestionTrackingDto> =>
    resolveApi().trackQuestion({ token, domainLanguage: language }, overrides)

  const answerGrill = (
    token: string,
    answers: GrillAnswerDto[]
  ): Promise<QuestionTrackingDto> =>
    resolveApi().answerQuestionGrill(
      {
        token,
        domainLanguage: language,
        grillAnswersRequestDto: { answers },
      },
      overrides
    )

  const similar = (q: string): Promise<QuestionSummaryDto[]> =>
    resolveApi().similarQuestions({ q, domainLanguage: language }, overrides)

  /** Published pages, newest first; without `vertical`, the global list. */
  const listPages = (params: {
    vertical?: string
    page?: number
    size?: number
  }): Promise<PageDtoQuestionSummaryDto> =>
    resolveApi().listQuestionPages({ ...params, domainLanguage: language })

  /** One published page; rejects with a 404 response when absent. */
  const getPage = (vertical: string, slug: string): Promise<QuestionPageDto> =>
    resolveApi().getQuestionPage({ vertical, slug, domainLanguage: language })

  return { submit, track, answerGrill, similar, listPages, getPage }
}
