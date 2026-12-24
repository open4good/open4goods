import type { ProductFactualSummaryDto } from '~~/shared/api-client'

/**
 * Paragraphs of the Nudger text to render, in order, without the blank ones.
 * Empty when front-api returns no summary: the page then shows the merchant
 * descriptions (GOU-5105).
 */
export const factualSummaryParagraphs = (
  summary: ProductFactualSummaryDto | null | undefined
): string[] =>
  (summary?.paragraphs ?? []).map(paragraph => paragraph.trim()).filter(Boolean)
