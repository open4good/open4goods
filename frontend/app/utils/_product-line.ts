import type { ProductCardDto, ProductDto } from '~~/shared/api-client'

/**
 * Barcodes of the pages of the line of a product page (GOU-5763): its own, and those of its model with the same capacity
 * (`base.variants`). As numbers: an id loses the leading zeros of its barcode.
 */
export const lineGtins = (
  product: Pick<ProductDto, 'gtin' | 'base'> | null | undefined
): number[] => {
  const own = (product?.base?.variants?.lines ?? []).find(line =>
    line.variants?.some(variant => variant.current)
  )
  return [
    product?.gtin,
    ...(own?.variants ?? []).map(variant => variant.gtin),
  ].flatMap(gtin => (gtin == null ? [] : [Number(gtin)]))
}

/**
 * Whether a product of a list stands for the line of another page: it is one of the pages of that line, or one of its
 * colours opens one.
 *
 * @param listed product of the list
 * @param gtins result of `lineGtins` for the other page
 */
export const isInListedLine = (
  listed: Pick<ProductCardDto, 'gtin' | 'offers'>,
  gtins: readonly number[]
): boolean =>
  [listed, ...(listed.offers?.line?.colors ?? [])].some(
    ({ gtin }) => gtin != null && gtins.includes(Number(gtin))
  )
