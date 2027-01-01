import type {
  ImpactScoreConfigDto,
  ImpactScoreCriterionConfigDto,
  ProductImpactScoreCriterionDto,
  ProductImpactScoreStatusDto,
} from '~~/shared/api-client'
import type { ScoreView } from '~/components/product/impact/impact-types'
import {
  IMPACT_SCORE_V2_MIN_VERSION,
  resolveNotRatedReasonKey,
} from '~/utils/_impact-score-v2'
import { resolveOptionalPlural } from '~/utils/_optional-plural-unit'
import { pluralChoice } from '~/utils/_plural-choice'

/** First methodology version with frozen scales and a low value counted for an unknown criterion (GOU-5826). */
export const IMPACT_SCORE_V3_MIN_VERSION = 3

type Translate = (
  key: string,
  named: Record<string, unknown>,
  choice?: number
) => string
type FormatNumber = (
  value: number,
  options?: Intl.NumberFormatOptions
) => string

/**
 * Whether the score of a product follows version 3. Its own version, never the one of its category: between a deployment
 * and the next batch, a product of version 2 stands in a category of version 3.
 */
export const isImpactScoreV3 = (
  status: ProductImpactScoreStatusDto | null | undefined
): boolean => (status?.methodologyVersion ?? 0) >= IMPACT_SCORE_V3_MIN_VERSION

/** Whether the category is in version 3: the `scoring` block of its attributes no longer describes the scores. */
export const isCategoryV3 = (
  status: ProductImpactScoreStatusDto | null | undefined,
  config: ImpactScoreConfigDto | null | undefined
): boolean =>
  Boolean(config?.criteria) ||
  Math.max(
    config?.methodologyVersion ?? 0,
    status?.currentMethodologyVersion ?? 0
  ) >= IMPACT_SCORE_V3_MIN_VERSION

/**
 * What version 3 knows of a criterion of a product. Both parts are null when the score has no detail, or when its scale
 * is not the one of the category: nothing is then described, rather than a default method.
 */
export interface FrozenCriterion {
  version: number
  /** Value, points and status on the product. */
  criterion: ProductImpactScoreCriterionDto | null
  /** Scale, reason of the weight and sources, from the category. */
  config: ImpactScoreCriterionConfigDto | null
  /** Unit of the attribute, for the value and the scale. */
  unit: string | null
}

const sameId = (a: string | undefined, b: string): boolean =>
  a?.trim().toUpperCase() === b.trim().toUpperCase()

/** Version 3 data of a criterion, null when the category is not in version 3. */
export const resolveFrozenCriterion = (
  status: ProductImpactScoreStatusDto | null | undefined,
  config: ImpactScoreConfigDto | null | undefined,
  id: string,
  unit: string | null = null
): FrozenCriterion | null => {
  if (!isCategoryV3(status, config)) return null
  const version = status?.methodologyVersion ?? 0
  const criterion = isImpactScoreV3(status)
    ? (status?.criteria?.find(item => sameId(item.criterion, id)) ?? null)
    : null
  const sameScale =
    Boolean(status?.scaleRevision) &&
    status?.scaleRevision === config?.scaleRevision
  return {
    version,
    criterion,
    config:
      criterion && sameScale
        ? (config?.criteria?.find(item => sameId(item.criterion, id)) ?? null)
        : null,
    unit,
  }
}

/** A criterion read in a table of codes (panel of a TV): its number means nothing to a visitor. */
export const isCodedCriterion = (frozen: FrozenCriterion | null): boolean => {
  const { criterion, config } = frozen ?? {}
  if (!criterion || criterion.grade) return false
  return config ? config.scaleType === 'grades' : Boolean(criterion.valueLabel)
}

/** Same as the tolerance of the batch: a sum of weights is not exact. */
const TOLERANCE = 1e-9

/**
 * Scores the product could have, rounded outwards: 11.2 to 14.2 reads "11 to 15", so that the displayed score never
 * leaves its range. Null when every criterion is known or when the API gives no range.
 */
export const resolvePossibleRange = (
  status: ProductImpactScoreStatusDto | null | undefined
): { min: number; max: number } | null => {
  const { possibleMin, possibleMax, realCriteriaCount, totalCriteriaCount } =
    status ?? {}
  if (!isImpactScoreV3(status) || status?.status !== 'RATED') return null
  if (typeof possibleMin !== 'number' || typeof possibleMax !== 'number') {
    return null
  }
  if ((realCriteriaCount ?? 0) >= (totalCriteriaCount ?? 0)) return null
  return {
    min: Math.max(0, Math.floor(possibleMin + TOLERANCE)),
    max: Math.min(20, Math.ceil(possibleMax - TOLERANCE)),
  }
}

/** "8 critères connus sur 10" in version 3, "8 critères sur 10 renseignés" before. */
export const formatCriteriaCount = (
  status: ProductImpactScoreStatusDto | null | undefined,
  { t, locale }: { t: Translate; locale: string }
): string => {
  const count = status?.realCriteriaCount
  const total = status?.totalCriteriaCount
  if (typeof count !== 'number' || typeof total !== 'number') return ''
  return isImpactScoreV3(status)
    ? t(
        'components.impactScore.v3.known',
        { count, total },
        pluralChoice(count, locale)
      )
    : t('components.impactScore.v2.criteria', { count, total }, count)
}

/** "8 critères connus sur 10 · note possible entre 11 et 15", the range only when a criterion is unknown. */
export const formatKnownCriteria = (
  status: ProductImpactScoreStatusDto | null | undefined,
  i18n: { t: Translate; locale: string }
): string => {
  const range = resolvePossibleRange(status)
  return [
    formatCriteriaCount(status, i18n),
    range ? i18n.t('components.impactScore.v3.range', { ...range }) : '',
  ]
    .filter(Boolean)
    .join(' · ')
}

/** "Méthode version 3 · calculée le 2 janv. 2027". */
export const formatMethodLine = (
  status: ProductImpactScoreStatusDto | null | undefined,
  { t, locale }: { t: Translate; locale: string }
): string => {
  const { methodologyVersion: version, scoredAt } = status ?? {}
  if (version == null) return ''
  const method = t('components.impactScore.v3.method.version', { version })
  if (typeof scoredAt !== 'number') return method
  const date = new Intl.DateTimeFormat(locale, {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    timeZone: 'UTC',
  }).format(new Date(scoredAt))
  return `${method} · ${t('components.impactScore.v3.method.scoredAt', { date })}`
}

/** Why a product is not rated: too few criteria, or a score of a former version, being calculated again. */
export const formatNotRated = (
  status: ProductImpactScoreStatusDto,
  { t, locale }: { t: Translate; locale: string }
): string => {
  if (resolveNotRatedReasonKey(status) !== 'coverage') {
    return t('components.impactScore.v2.notRatedRecalculating', {
      version: status.currentMethodologyVersion ?? IMPACT_SCORE_V2_MIN_VERSION,
    })
  }
  const count = status.realCriteriaCount ?? 0
  const total = status.totalCriteriaCount ?? 0
  return isImpactScoreV3(status)
    ? t(
        'components.impactScore.v3.notRated',
        { count, total },
        pluralChoice(count, locale)
      )
    : t('components.impactScore.v2.notRatedCoverage', { count, total })
}

const roundTenth = (value: number) => Math.round(value * 10) / 10
const roundHundredth = (value: number) => Math.round(value * 100) / 100

/**
 * Points of a criterion as written: given, possible and lost, to the hundredth, so that ten criteria add up to the score
 * within 0.05. The lost points come from the two numbers shown, so that the three add up. Null when the criterion does
 * not count.
 */
export const resolveCriterionPoints = (
  criterion: ProductImpactScoreCriterionDto
): { points: number; max: number; lost: number } | null => {
  if (
    typeof criterion.points !== 'number' ||
    typeof criterion.maxPoints !== 'number'
  ) {
    return null
  }
  const points = roundHundredth(criterion.points)
  const max = roundHundredth(criterion.maxPoints)
  return { points, max, lost: roundHundredth(max - points) }
}

/**
 * Share of the score a criterion holds on this product: a criterion that does not apply leaves its weight to the others,
 * so the weight of the category is not it. Null when the criterion does not count, or for a score of version 2, whose
 * weights are no longer those of the category.
 */
export const resolveFrozenShare = (frozen: FrozenCriterion): number | null =>
  frozen.criterion?.maxPoints ? frozen.criterion.maxPoints / 20 : null

/**
 * Whether scores of version 3 rest on different criteria. An unknown criterion counts in all of them: only one that
 * does not apply, or a brand without value, leaves the score. Without the detail, the totals are compared.
 */
export const haveDifferentCountedCriteria = (
  statuses: Array<ProductImpactScoreStatusDto | null | undefined>
): boolean => {
  const detailed = statuses.every(status => status?.criteria)
  const bases = statuses.map(status =>
    detailed
      ? status!
          .criteria!.filter(item => item.maxPoints)
          .map(item => item.criterion)
          .sort()
          .join()
      : status?.totalCriteriaCount
  )
  return new Set(bases).size > 1
}

export interface ScaleFormat {
  t: Translate
  n: FormatNumber
  locale: string
  /** Unit of the values, with its optional plural ("an(s)"). */
  unit?: string | null
}

/** Two decimals, or two significant digits for a small value, that two decimals would show as 0. */
const formatScaleValue = (
  value: number,
  { n, locale, unit }: Omit<ScaleFormat, 't'>
): string => {
  const text =
    value !== 0 && Math.abs(value) < 0.1
      ? n(value, { maximumSignificantDigits: 2 })
      : n(value, { maximumFractionDigits: 2 })
  return unit ? `${text} ${resolveOptionalPlural(unit, value, locale)}` : text
}

/** "Rated if its known criteria weigh at least 60 % of the total, and if it has at least 3." Empty without both limits. */
export const formatRatedThreshold = (
  config: ImpactScoreConfigDto | null | undefined,
  t: Translate
): string => {
  const coverage = config?.minRealWeightCoverage
  const count = config?.minRealCriteriaCount
  return coverage && count
    ? t('components.impactScore.v3.method.threshold', {
        percent: Math.round(coverage * 100),
        count,
      })
    : ''
}

/** Sources of the reason of a weight that can be shown: a title or a link. */
export const resolveNamedSources = (
  config: ImpactScoreCriterionConfigDto | null | undefined
) => (config?.sources ?? []).filter(({ title, url }) => title || url)

/**
 * "0 an vaut 0/20, 5 ans ou plus valent 20/20." The direction is read from the two values. Null for a scale that the
 * API does not give between two bounds.
 */
export const formatScaleBounds = (
  config: ImpactScoreCriterionConfigDto | null | undefined,
  format: ScaleFormat
): string | null => {
  const worst = config?.worstValue
  const best = config?.bestValue
  if (
    config?.scaleType !== 'bounds' ||
    typeof worst !== 'number' ||
    typeof best !== 'number' ||
    worst === best
  ) {
    return null
  }
  const describe = (value: number, note: number, other: number) => {
    // No measure goes under 0: "0 an", not "0 an ou moins".
    const end = value === 0 ? 'exact' : value > other ? 'more' : 'less'
    return format.t(`components.impactScore.v3.scale.${end}`, {
      value: formatScaleValue(value, format),
      note,
    })
  }
  return `${describe(worst, 0, best)}, ${describe(best, 20, worst)}.`
}

/** Scale of a criterion on one line: its two bounds, or the score of each class. Empty when the API gives none. */
export const formatScale = (
  config: ImpactScoreCriterionConfigDto | null | undefined,
  format: ScaleFormat
): string =>
  formatScaleBounds(config, format) ??
  resolveScaleGrades(config)
    .map(({ grade, on20 }) => `${grade} : ${format.n(on20)}/20`)
    .join(' · ')

/** Score on 20 of each class or value of the table, best first. Empty for any other scale. */
export const resolveScaleGrades = (
  config: ImpactScoreCriterionConfigDto | null | undefined
): Array<{ grade: string; on20: number }> =>
  config?.scaleType === 'grades'
    ? (config.grades ?? []).flatMap(({ grade, relativeValue }) =>
        grade && typeof relativeValue === 'number'
          ? [{ grade, on20: roundTenth(relativeValue * 4) }]
          : []
      )
    : []

/**
 * Value of a known criterion: a class ("C"), the name of a value table ("OLED", "R32 (675 kg)" when the table gives a
 * measure) or a number with its unit. A code without a name takes those of the scale, never its number.
 */
export const formatCriterionValue = (
  frozen: FrozenCriterion | null | undefined,
  i18n: Pick<ScaleFormat, 'n' | 'locale'>
): string => {
  const { criterion, config, unit } = frozen ?? {}
  if (criterion?.status !== 'known') return ''
  if (criterion.grade) return criterion.grade
  const { value, valueLabel } = criterion
  const measure =
    typeof value === 'number' ? formatScaleValue(value, { ...i18n, unit }) : ''
  if (valueLabel) {
    return config?.scaleType === 'bounds' && measure
      ? `${valueLabel} (${measure})`
      : valueLabel
  }
  return config?.scaleType === 'grades'
    ? (config.grades ?? [])
        .filter(grade => grade.value === value && grade.grade)
        .map(grade => grade.grade)
        .join(', ')
    : measure
}

/** Criterion of the product page as version 3 scores it. A value table gives its name, without the chart of its codes. */
export const withFrozenCriterion = (
  view: ScoreView,
  frozen: FrozenCriterion,
  i18n: Pick<ScaleFormat, 'n' | 'locale'>
): ScoreView => {
  const relativeValue = frozen.criterion?.relativeValue
  const coded = isCodedCriterion(frozen)
  const shown: ScoreView = {
    ...view,
    frozen,
    coefficient: resolveFrozenShare(frozen),
    // The API rounds `on20` to a whole number.
    on20:
      typeof relativeValue === 'number'
        ? roundTenth(relativeValue * 4)
        : view.on20,
  }
  if (coded) shown.distribution = []
  // Without an indexed attribute, the value is the one the API froze.
  const known = frozen.criterion?.status === 'known'
  const missing = known && (view.attributeValue ?? '') === ''
  if (!coded && !missing && !frozen.criterion?.valueLabel) return shown
  const value = formatCriterionValue(frozen, i18n)
  return {
    ...shown,
    attributeValue: value,
    absoluteValue: value,
    attributeSuffix: null,
    unit: null,
  }
}
