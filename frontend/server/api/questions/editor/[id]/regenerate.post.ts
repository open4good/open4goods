import { createError, defineEventHandler, readBody } from 'h3'

import {
  callQuestionsBackend,
  createQuestionsEditorContext,
  requireQuestionId,
} from '../../../../utils/questions-editor'

export default defineEventHandler(async event => {
  const { api, domainLanguage } = createQuestionsEditorContext(event)
  const id = requireQuestionId(event)
  const body = await readBody<{ note?: unknown }>(event)
  const note = typeof body?.note === 'string' ? body.note.trim() : ''
  if (!note) {
    throw createError({ statusCode: 400, statusMessage: 'Missing note' })
  }
  return callQuestionsBackend('questions:editor:regenerate', () =>
    api.regenerateQuestion({
      id,
      domainLanguage,
      questionRegenerateRequestDto: { note },
    })
  )
})
