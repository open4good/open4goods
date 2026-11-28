import { QuestionsApi } from '..'
import type { PageDtoQuestionSummaryDto, QuestionPageDto } from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * Public read side of the visitor questions (ADR 0023): published pages and their lists.
 */
export const useQuestionsService = (domainLanguage: DomainLanguage) => {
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

  /** Published pages, newest first; without `vertical`, the global list. */
  const listPages = (params: {
    vertical?: string
    page?: number
    size?: number
  }): Promise<PageDtoQuestionSummaryDto> =>
    resolveApi().listQuestionPages({ ...params, domainLanguage })

  /** One published page; rejects with a 404 response when absent. */
  const getPage = (vertical: string, slug: string): Promise<QuestionPageDto> =>
    resolveApi().getQuestionPage({ vertical, slug, domainLanguage })

  return { listPages, getPage }
}
