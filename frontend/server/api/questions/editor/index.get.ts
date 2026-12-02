import { createError, defineEventHandler, getQuery } from 'h3'

import { ListPendingQuestionsStatusEnum } from '~~/shared/api-client'

import {
  callQuestionsBackend,
  createQuestionsEditorContext,
} from '../../../utils/questions-editor'

const STATUSES = new Set<string>(Object.values(ListPendingQuestionsStatusEnum))

const isPendingQuestionStatus = (
  value: string
): value is ListPendingQuestionsStatusEnum => STATUSES.has(value)

export default defineEventHandler(async event => {
  const { api, domainLanguage } = createQuestionsEditorContext(event)
  const query = getQuery(event)
  const page = Number(query.page ?? 0)
  const size = Number(query.size ?? 20)
  const status = typeof query.status === 'string' ? query.status : undefined
  if (status !== undefined && !isPendingQuestionStatus(status)) {
    throw createError({ statusCode: 400, statusMessage: 'Unknown status' })
  }
  return callQuestionsBackend('questions:editor:list', () =>
    api.listPendingQuestions({
      domainLanguage,
      page: Number.isFinite(page) ? page : 0,
      size: Number.isFinite(size) ? size : 20,
      status,
    })
  )
})
