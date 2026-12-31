import type {
  ProductVariantDto,
  ProductVariantLineDto,
  ProductVariantsDto,
} from '~~/shared/api-client'
import type { OfferBucket } from '~~/shared/utils/offer-condition'

/**
 * States with a price of a phone (GOU-5764). Apart from `_product-variants.ts`: the buy box of every category reads this
 * file, and only a phone loads the other.
 */

/** A variant with its place in the model. */
export interface PlacedVariant {
  variant: ProductVariantDto
  line: ProductVariantLineDto
}

export const variantPrice = (
  variant: ProductVariantDto,
  bucket: OfferBucket
): number | null =>
  (bucket === 'new' ? variant.newPrice : variant.usedPrice) ?? null

export const placeVariants = (variants: ProductVariantsDto): PlacedVariant[] =>
  (variants.lines ?? []).flatMap(line =>
    (line.variants ?? []).map(variant => ({ variant, line }))
  )

/** Buckets with a price in the model, new first. */
export const variantBuckets = (
  variants: ProductVariantsDto | null | undefined
): OfferBucket[] =>
  (['new', 'occasion'] as const).filter(bucket =>
    placeVariants(variants ?? {}).some(
      ({ variant }) => variantPrice(variant, bucket) !== null
    )
  )
