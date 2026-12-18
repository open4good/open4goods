import { describe, expect, it } from 'vitest'
import type { AggregationResponseDto } from '~~/shared/api-client'
import { collectAggregationValueLabels } from './_aggregation-value-labels'

describe('collectAggregationValueLabels', () => {
  const field = 'attributes.indexed.INSTALLATION_TYPE.value'

  it('keeps the labelled codes of each field, the first label first', () => {
    const baseline: AggregationResponseDto = {
      field,
      buckets: [
        { key: 'FREE_STANDING', count: 4, label: 'Pose libre' },
        { key: 'BUILT_IN', count: 2 },
        { key: 'ES-UNKNOWN', count: 1, missing: true, label: 'Ignored' },
      ],
    }
    const current: AggregationResponseDto = {
      field,
      buckets: [
        { key: 'FREE_STANDING', count: 1, label: 'Other' },
        { key: 'BUILT_IN', count: 1, label: 'Encastrable' },
      ],
    }

    expect(collectAggregationValueLabels([baseline, current, null])).toEqual({
      [field]: { FREE_STANDING: 'Pose libre', BUILT_IN: 'Encastrable' },
    })
  })

  it('is empty without labels', () => {
    expect(
      collectAggregationValueLabels([
        { field, buckets: [{ key: 'FREE_STANDING', count: 4 }] },
      ])
    ).toEqual({})
  })
})
