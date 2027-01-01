import { IMPACT_SCORE_VERSIONS } from './impact-score-versions'

/**
 * Public register of the data corrected, on /impact-score/versions (GOU-5826), latest first. Texts live in
 * `impactScoreVersionsPage.corrections.entries.<id>` (`scope`, `wrong`, `changed`) of every catalogue: a fact about our
 * data, without naming a merchant or a brand. A change of the method belongs to `IMPACT_SCORE_VERSIONS`.
 */
export const IMPACT_SCORE_CORRECTIONS: ReadonlyArray<{
  id: string
  /** ISO day. */
  date: string
}> = [
  { id: 'smartphoneData', date: '2026-12-30' },
  { id: 'missingWarranty', date: '2026-12-30' },
  { id: 'standby', date: '2026-12-30' },
  { id: 'impossibleValues', date: '2026-12-28' },
  { id: 'washCycleWater', date: '2026-12-28' },
  { id: 'supportAsWarranty', date: '2026-12-24' },
  { id: 'ovenConsumption', date: '2026-12-19' },
]

/** The register opens with version 3, whose entry publishes it. */
export const SHOW_IMPACT_SCORE_CORRECTIONS = IMPACT_SCORE_VERSIONS.some(
  ({ id }) => id === 'v3'
)
