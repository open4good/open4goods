import {
  FeedbackApi,
  FeedbackSubmissionRequestDtoTypeEnum,
  } from '..'
import type {
  FeedbackSubmissionRequestDto,
  ListIssuesTypeEnum,
  FeedbackVoteResponseDto,
  FeedbackIssueDto,
  FeedbackSubmissionResponseDto,
} from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { getNuxtLocaleForDomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

type FeedbackType = FeedbackSubmissionRequestDtoTypeEnum

export const FEEDBACK_TYPES: FeedbackType[] = [
  FeedbackSubmissionRequestDtoTypeEnum.Idea,
  FeedbackSubmissionRequestDtoTypeEnum.Bug,
]

/**
 * Service wrapper around the Feedback API. Only usable from the server runtime.
 */
export const useFeedbackService = (domainLanguage: DomainLanguage) => {
  const edition = getNuxtLocaleForDomainLanguage(domainLanguage)
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  const isServerRuntime = import.meta.server || isVitest
  let api: FeedbackApi | undefined

  const resolveApi = () => {
    if (!isServerRuntime) {
      throw new Error(
        'useFeedbackService() is only available on the server runtime.'
      )
    }

    if (!api) {
      api = new FeedbackApi(createBackendApiConfig())
    }

    return api
  }

  const listIssues = async (
    type?: ListIssuesTypeEnum
  ): Promise<FeedbackIssueDto[]> => {
    return resolveApi().listIssues({
      edition,
      ...(type ? { type } : {}),
    })
  }

  const submitFeedback = async (
    payload: FeedbackSubmissionRequestDto
  ): Promise<FeedbackSubmissionResponseDto> => {
    return resolveApi().submitFeedback({
      edition,
      feedbackSubmissionRequestDto: payload,
    })
  }

  const voteOnIssue = async (
    issueId: string
  ): Promise<FeedbackVoteResponseDto> => {
    return resolveApi().vote({
      issueId,
      edition,
    })
  }

  return {
    listIssues,
    submitFeedback,
    voteOnIssue,
  }
}

export type { FeedbackType }
