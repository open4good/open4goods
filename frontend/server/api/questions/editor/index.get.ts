import { defineEventHandler, getQuery } from 'h3'

import {
  callQuestionsBackend,
  createQuestionsEditorContext,
} from '../../../utils/questions-editor'

export default defineEventHandler(async event => {
  const { api, domainLanguage } = createQuestionsEditorContext(event)
  const query = getQuery(event)
  const page = Number(query.page ?? 0)
  const size = Number(query.size ?? 20)
  return callQuestionsBackend('questions:editor:list', () =>
    api.listPendingQuestions({
      domainLanguage,
      page: Number.isFinite(page) ? page : 0,
      size: Number.isFinite(size) ? size : 20,
      status: typeof query.status === 'string' ? query.status : undefined,
    })
  )
})
