import { createError, defineEventHandler, readBody } from 'h3'

import {
  callQuestionsBackend,
  createQuestionsEditorContext,
  requireQuestionId,
} from '../../../../utils/questions-editor'

export default defineEventHandler(async event => {
  const { api, domainLanguage } = createQuestionsEditorContext(event)
  const id = requireQuestionId(event)
  const body = await readBody<{ motif?: unknown }>(event)
  const motif = typeof body?.motif === 'string' ? body.motif.trim() : ''
  if (!motif) {
    throw createError({ statusCode: 400, statusMessage: 'Missing reason' })
  }
  return callQuestionsBackend('questions:editor:reject', () =>
    api.rejectQuestion({
      id,
      domainLanguage,
      questionRejectRequestDto: { motif },
    })
  )
})
