import type {
  ProductIndexedAttributeDto,
  SubsetCriteria,
  VerticalSubCategoryDto,
} from '~~/shared/api-client'

type IndexedAttributes = Record<string, ProductIndexedAttributeDto | undefined>

/**
 * Attributes from the most to the least useful to a buyer (GOU-5106): among the sub-categories
 * holding a product, the one defined by the first of these attributes wins ("65 inches" before
 * "120 Hz"). An attribute out of the list comes last.
 */
const ATTRIBUTE_PRIORITY = [
  'DIAGONALE_POUCES',
  'TOTAL_VOLUME',
  'WASHING_CAPACITY',
  'STORAGE_CAPACITY',
  'INSTALLATION_TYPE',
  'WIDTH',
  'OVEN_CLEANING_MODE',
  'DISPLAY_TECHNOLOGY',
  'COOLING_SYSTEM',
  'NOISE_LEVEL',
  'ENERGY_CONSUMPTION_ANNUAL',
  'IP_RATING',
  'FREQUENCY_RATE',
  'HDMI_PORTS_QUANTITY',
]

const INDEXED_FIELD = /^attributes\.indexed\.([^.]+)\.(value|numericValue)$/u

const parseField = (field: string | undefined) => {
  const [, key, property] = field?.match(INDEXED_FIELD) ?? []
  return key ? { key, numeric: property === 'numericValue' } : null
}

const toNumber = (value: string | undefined): number =>
  value?.trim() ? Number(value) : Number.NaN

/**
 * Whether the product meets the criterion, as the search of the sub-category page would decide.
 * An unknown field or operator and a missing attribute never match.
 */
const matchesCriterion = (
  { field, operator, value }: SubsetCriteria,
  attributes: IndexedAttributes
): boolean => {
  const target = parseField(field)
  const attribute = target ? attributes[target.key] : undefined
  if (!target || !attribute) {
    return false
  }

  if (!target.numeric) {
    return (
      operator === 'EQUALS' &&
      Boolean(value?.trim()) &&
      attribute.value === value?.trim()
    )
  }

  const actual = attribute.numericValue
  const bound = toNumber(value)
  if (actual == null || Number.isNaN(bound)) {
    return false
  }

  switch (operator) {
    case 'EQUALS':
      return actual === bound
    case 'LOWER_THAN':
      return actual < bound
    case 'LOWER_THAN_OR_EQUAL':
      return actual <= bound
    case 'GREATER_THAN':
      return actual > bound
    case 'GREATER_THAN_OR_EQUAL':
      return actual >= bound
    default:
      return false
  }
}

/**
 * Rank of the attribute that defines the sub-category: its first criterion. The next ones only
 * narrow it (the fan-cooled refrigerators also ask for a volume of 100 litres or more).
 */
const priorityOf = (subCategory: VerticalSubCategoryDto): number => {
  const key = parseField(subCategory.activatedFilters?.[0]?.field)?.key ?? ''
  const rank = ATTRIBUTE_PRIORITY.indexOf(key)
  return rank === -1 ? ATTRIBUTE_PRIORITY.length : rank
}

/**
 * Most useful sub-category whose criteria the product all meets, read from its loaded attributes
 * without any search. On a tie, the order of the vertical is kept.
 */
export const findProductSubCategory = (
  subCategories: readonly VerticalSubCategoryDto[] | null | undefined,
  attributes: IndexedAttributes | null | undefined
): (VerticalSubCategoryDto & { slug: string }) | null =>
  (subCategories ?? [])
    .filter(
      (subCategory): subCategory is VerticalSubCategoryDto & { slug: string } =>
        Boolean(
          subCategory.slug?.trim() &&
          subCategory.activatedFilters?.length &&
          subCategory.activatedFilters.every(criterion =>
            matchesCriterion(criterion, attributes ?? {})
          )
        )
    )
    .sort((left, right) => priorityOf(left) - priorityOf(right))[0] ?? null
