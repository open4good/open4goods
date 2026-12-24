import type {
  AttributeConfigDto,
  FieldMetadataDto,
  ProductFieldOptionsResponse,
  VerticalConfigFullDto,
} from '~~/shared/api-client'
import { AttributeConfigDtoFilteringTypeEnum } from '~~/shared/api-client/models/AttributeConfigDto'

const BRAND_KEY = 'BRAND'
const BRAND_MAPPING = 'attributes.referentielAttributes.BRAND'

type RefineCategory = Pick<
  VerticalConfigFullDto,
  'attributesConfig' | 'refineFilters' | 'refineGroups'
>

/** One field of the « Affiner votre choix » column that opens as a filter of its own. */
export interface RefineField {
  key: string
  field: FieldMetadataDto & { mapping: string }
}

/**
 * What a search field is about: `DIAGONALE_POUCES` for its text, numeric and score mappings alike. A field that is not
 * an attribute (`price.conditions`) is its own key.
 */
export const refineFieldKey = (mapping: string | null | undefined): string => {
  if (mapping === BRAND_MAPPING) {
    return BRAND_KEY
  }
  return (
    mapping?.match(/^(?:scores|attributes\.indexed)\.([^.]+)\./)?.[1] ??
    mapping ??
    ''
  )
}

const attributeMapping = (key: string, isNumeric: boolean) =>
  `attributes.indexed.${key}.${isNumeric ? 'numericValue' : 'value'}`

const attributeConfigs = (category: RefineCategory) =>
  new Map(
    (category.attributesConfig?.configs ?? []).flatMap(
      (config): [string, AttributeConfigDto][] =>
        config?.key ? [[config.key, config]] : []
    )
  )

/**
 * Filters shown under the choices of the column: those of `refineFilters`, then the ones the groups open (« Autre
 * taille »). They come from the attributes of the category, not from the filters API, which leaves some of them out
 * (`FREQUENCY_RATE` of the TVs): the server HTML and the browser then list the same. A field the category does not
 * describe is left out.
 */
export const buildRefineFields = (
  category: RefineCategory,
  options: ProductFieldOptionsResponse | null
): RefineField[] => {
  const configs = attributeConfigs(category)
  const apiFields = [
    ...(options?.global ?? []),
    ...(options?.impact ?? []),
    ...(options?.technical ?? []),
  ]
  const keys = new Set([
    ...(category.refineFilters ?? []),
    ...(category.refineGroups ?? []).flatMap(group => group.other?.field ?? []),
  ])

  return [...keys].flatMap((key): RefineField[] => {
    if (key === BRAND_KEY) {
      return [
        {
          key,
          field: { mapping: BRAND_MAPPING, title: null, valueType: 'text' },
        },
      ]
    }

    const config = configs.get(key)
    if (!config) {
      return []
    }

    const isNumeric =
      config.filteringType === AttributeConfigDtoFilteringTypeEnum.Numeric
    const mapping = attributeMapping(key, isNumeric)
    return [
      {
        key,
        field: {
          title: config.name ?? key,
          valueType: isNumeric ? 'numeric' : 'text',
          ...apiFields.find(field => field.mapping === mapping),
          mapping,
        },
      },
    ]
  })
}

/** Titles of the attributes by mapping, for the active filters the filters API does not describe. */
export const buildAttributeFieldMap = (
  category: RefineCategory
): Record<string, FieldMetadataDto> =>
  Object.fromEntries(
    [...attributeConfigs(category)].flatMap(([key, { name }]) =>
      name
        ? [true, false].map(isNumeric => {
            const mapping = attributeMapping(key, isNumeric)
            return [mapping, { mapping, title: name }] as const
          })
        : []
    )
  )
