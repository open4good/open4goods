import type { ProductDto, ProductNearModelDto } from '~~/shared/api-client'

/** What the "similar model" notice says of the two pages, besides the link (GOU-5754). */
export type NearModelStatement =
  /** Nothing proves the same appliance (no title cites the model, or the titles disagree): nothing is compared. */
  | { kind: 'unproven' }
  /** The pages differ, and what separates them cannot be told. */
  | { kind: 'different' }
  | {
      kind: 'measure' | 'label'
      name: string
      value: string
      otherValue: string
    }
  /** Same model: only the colour given by the merchants separates the pages (GOU-5890). */
  | { kind: 'color'; name: string; value: string; otherValue: string }
  /** At least one of the pages sells a bundle; the merchant titles come together or not at all. */
  | { kind: 'bundle'; titles: { here: string; other: string } | null }
  | { kind: 'separate' }

export interface NearModelNotice {
  /** Path of the other page, in the edition of the page. */
  path: string
  /** Name of the other page, `null` when front-api gives none. */
  name: string | null
  statement: NearModelStatement
}

const toText = (value: string | null | undefined) => value?.trim() || null

const resolveStatement = (
  nearModel: ProductNearModelDto
): NearModelStatement => {
  // A page without proof is not a contradicted one: never show a difference, even if there is one.
  if (nearModel.confidence === 'UNPROVEN') {
    return { kind: 'unproven' }
  }

  const { kind, key, ...difference } = nearModel.difference ?? {}
  const value = toText(difference.value)
  const otherValue = toText(difference.otherValue)

  if (kind === 'MEASURE' || kind === 'LABEL') {
    const name = toText(difference.name)
    if (!name || !value || !otherValue) {
      return { kind: 'different' }
    }
    if (kind === 'MEASURE' && key === 'COLOR') {
      return { kind: 'color', name, value, otherValue }
    }
    // front-api writes the number in the format of the edition: only the unit is added.
    const unit = toText(difference.unit)
    const withUnit = (shown: string) => (unit ? `${shown}\u00a0${unit}` : shown)
    return {
      kind: kind === 'MEASURE' ? 'measure' : 'label',
      name,
      value: withUnit(value),
      otherValue: withUnit(otherValue),
    }
  }
  if (kind === 'TITLE' && key === 'BUNDLE') {
    return {
      kind: 'bundle',
      titles: value && otherValue ? { here: value, other: otherValue } : null,
    }
  }
  if (kind === 'CORRECTION' && key === 'SEPARATE') {
    return { kind: 'separate' }
  }
  return { kind: 'different' }
}

/**
 * Notice of a product page that the batch left separate from another page of the same brand and base model
 * (`base.nearModel`, GOU-5753). `null` without one: front-api sends nothing, no page to link, or a verdict
 * this version does not know.
 */
export const resolveNearModelNotice = (
  product: ProductDto | null | undefined
): NearModelNotice | null => {
  const nearModel = product?.base?.nearModel
  const path = toText(nearModel?.fullSlug)
  if (
    !nearModel ||
    !path ||
    (nearModel.confidence !== 'UNPROVEN' &&
      nearModel.confidence !== 'CONTRADICTED')
  ) {
    return null
  }

  return {
    path,
    name: toText(nearModel.bestName),
    statement: resolveStatement(nearModel),
  }
}
