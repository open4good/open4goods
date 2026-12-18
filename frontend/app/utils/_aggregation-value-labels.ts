import type { AggregationResponseDto } from '~~/shared/api-client'

/** Labels of the value codes of each aggregated field: field, then code, then label. */
export type AggregationValueLabels = Record<string, Record<string, string>>

/**
 * Collects the labels front-api gives to the terms buckets of indexed attributes, in the page language
 * (ADR 0025, section 10). A code without label is left out: it is shown as before. A later aggregation of the
 * same field adds the codes the earlier ones lack.
 *
 * @param aggregations aggregations of the search, baseline first
 */
export const collectAggregationValueLabels = (
  aggregations: Iterable<AggregationResponseDto | null | undefined>
): AggregationValueLabels => {
  const labels: AggregationValueLabels = {}

  for (const aggregation of aggregations) {
    const field = aggregation?.field
    if (!field) {
      continue
    }

    aggregation.buckets?.forEach(bucket => {
      const label = bucket.label?.trim()
      if (!bucket.key || bucket.missing || !label) {
        return
      }

      const fieldLabels = (labels[field] ??= {})
      fieldLabels[bucket.key] ??= label
    })
  }

  return labels
}
