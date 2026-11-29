import type { QuestionEntryPoint } from '~/composables/questions/useQuestionsAnalytics'

export interface QuestionPrefill {
  verticalId: string
  productName: string
  source: QuestionEntryPoint
}

const MAX_PRODUCT_LENGTH = 160

const firstString = (value: unknown): string => {
  const raw = Array.isArray(value) ? value[0] : value
  return typeof raw === 'string' ? raw.trim() : ''
}

/**
 * Reads the entry parameters of `/questions` (vertical, product, entry point).
 * The form never trusts them: an unknown vertical is ignored by the page.
 */
export const resolveQuestionPrefill = (
  query: Record<string, unknown>
): QuestionPrefill => {
  const source = firstString(query.source)
  return {
    verticalId: firstString(query.vertical),
    productName: firstString(query.produit).slice(0, MAX_PRODUCT_LENGTH),
    source: source === 'category' || source === 'product' ? source : 'hub',
  }
}
