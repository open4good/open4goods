import type {
  AttributeConfigDto,
  VerticalConfigFullDto,
} from '~~/shared/api-client'

/**
 * Fields of a vertical config the product page and its sections read, the only ones it carries in
 * its payload (GOU-5637). The whole config weighs about 16 kB Brotli: kept out of the payload
 * (GOU-3610), the browser fetched it again before hydrating. Reading a new field on the product
 * page means adding it here; the admin section loads the whole config on its own.
 */
export const toProductPageCategory = (
  category: VerticalConfigFullDto
): VerticalConfigFullDto => ({
  id: category.id,
  enabled: category.enabled,
  verticalHomeUrl: category.verticalHomeUrl,
  verticalHomeTitle: category.verticalHomeTitle,
  verticalMetaTitle: category.verticalMetaTitle,
  availableImpactScoreCriterias: category.availableImpactScoreCriterias,
  impactScoreConfig: category.impactScoreConfig && {
    criteriasPonderation: category.impactScoreConfig.criteriasPonderation,
    scaleRevision: category.impactScoreConfig.scaleRevision,
    criteria: category.impactScoreConfig.criteria,
  },
  subCategories: category.subCategories?.map(subCategory => ({
    slug: subCategory.slug,
    h1Title: subCategory.h1Title,
    activatedFilters: subCategory.activatedFilters?.map(
      ({ field, operator, value }) => ({ field, operator, value })
    ),
  })),
  popularAttributes: category.popularAttributes?.map(attribute => ({
    key: attribute.key,
    name: attribute.name,
    icon: attribute.icon,
    unit: attribute.unit,
    suffix: attribute.suffix,
    filteringType: attribute.filteringType,
    impactBetterIs: attribute.impactBetterIs,
    mappings: attribute.mappings,
  })),
  attributesConfig: category.attributesConfig && {
    configs: category.attributesConfig.configs?.map(toProductPageAttribute),
  },
})

const toProductPageAttribute = (
  attribute: AttributeConfigDto
): AttributeConfigDto => ({
  key: attribute.key,
  name: attribute.name,
  icon: attribute.icon,
  unit: attribute.unit,
  suffix: attribute.suffix,
  filteringType: attribute.filteringType,
  scoreTitle: attribute.scoreTitle,
  scoreDescription: attribute.scoreDescription,
  scoreUtility: attribute.scoreUtility,
  participateInScores: attribute.participateInScores,
  participateInACV: attribute.participateInACV,
  userBetterIs: attribute.userBetterIs,
  impactBetterIs: attribute.impactBetterIs,
  scoring: attribute.scoring,
  numericMapping: attribute.numericMapping,
  synonyms: attribute.synonyms,
  icecatFeaturesIds: attribute.icecatFeaturesIds,
})
