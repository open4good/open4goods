import type {
  ProductAttributeDto,
  ProductDto,
  ProductIndexedAttributeDto,
} from '~~/shared/api-client'

type SourcedAttributeDto = ProductAttributeDto | ProductIndexedAttributeDto

const hasConflict = (attribute: SourcedAttributeDto | null | undefined) =>
  attribute?.sourcing?.conflicts === true

/**
 * Attributes whose sources disagree, as flagged by the backend.
 *
 * Indexed attributes come first: they aggregate every source mapped to one
 * attribute (for instance the icecat and rakuten repairability indexes), so a
 * cross-source disagreement is only visible there. Raw attributes in
 * `allAttributes` are keyed by each source's own attribute name and only
 * conflict when several sources share that name (GOU-3248).
 */
export const collectConflictingAttributes = (
  product: ProductDto | null | undefined
): ProductAttributeDto[] => {
  const indexed = Object.values(product?.attributes?.indexedAttributes ?? {})
    .filter(hasConflict)
    .map(attribute => ({
      name: attribute.name,
      value: attribute.value,
      sourcing: attribute.sourcing,
    }))
  const raw = Object.values(product?.attributes?.allAttributes ?? {}).filter(
    hasConflict
  )
  return [...indexed, ...raw]
}

export const hasConflictingAttributes = (
  product: ProductDto | null | undefined
): boolean => collectConflictingAttributes(product).length > 0
