import { defineEventHandler } from 'h3'

import {
  callQuestionsBackend,
  createQuestionsEditorContext,
  requireQuestionId,
} from '../../../utils/questions-editor'

export default defineEventHandler(async event => {
  const { api, edition } = createQuestionsEditorContext(event)
  const id = requireQuestionId(event)
  return callQuestionsBackend('questions:editor:detail', () =>
    api.getQuestionForReview({ id, edition })
  )
})
