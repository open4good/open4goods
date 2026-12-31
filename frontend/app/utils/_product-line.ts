import type { ProductCardDto } from '~~/shared/api-client'

/**
 * Whether a product of a list stands for the line of another page (GOU-5763): one of its colours opens that page.
 * An id loses the leading zeros of its barcode, so both are compared as numbers.
 */
export const isInListedLine = (
  listed: Pick<ProductCardDto, 'offers'>,
  gtin: string | number | null | undefined
): boolean =>
  gtin != null &&
  (listed.offers?.line?.colors ?? []).some(
    color => Number(color.gtin) === Number(gtin)
  )
