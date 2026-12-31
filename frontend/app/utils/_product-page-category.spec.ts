import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import type { VerticalConfigFullDto } from '~~/shared/api-client'
import { toProductPageCategory } from './_product-page-category'

const category = JSON.parse(
  readFileSync(
    new URL('../../tests/ci/fixtures/category-tv.json', import.meta.url),
    'utf8'
  )
).body as VerticalConfigFullDto

describe('toProductPageCategory', () => {
  const projected = toProductPageCategory(category)

  it('keeps the fields the product page reads', () => {
    expect(projected).toMatchObject({
      id: 'tv',
      enabled: category.enabled,
      verticalHomeUrl: category.verticalHomeUrl,
      verticalHomeTitle: category.verticalHomeTitle,
      verticalMetaTitle: category.verticalMetaTitle,
      availableImpactScoreCriterias: category.availableImpactScoreCriterias,
      impactScoreConfig: {
        criteriasPonderation: category.impactScoreConfig?.criteriasPonderation,
      },
    })
    const source = category.attributesConfig!.configs![0]!
    expect(projected.attributesConfig?.configs?.[0]).toEqual(
      Object.fromEntries(
        Object.entries({
          key: source.key,
          name: source.name,
          icon: source.icon,
          unit: source.unit,
          suffix: source.suffix,
          filteringType: source.filteringType,
          scoreTitle: source.scoreTitle,
          scoreDescription: source.scoreDescription,
          scoreUtility: source.scoreUtility,
          participateInScores: source.participateInScores,
          participateInACV: source.participateInACV,
          userBetterIs: source.userBetterIs,
          impactBetterIs: source.impactBetterIs,
          scoring: source.scoring,
          numericMapping: source.numericMapping,
          synonyms: source.synonyms,
          icecatFeaturesIds: source.icecatFeaturesIds,
        })
      )
    )
    expect(projected.subCategories?.[0]).toEqual({
      slug: category.subCategories?.[0]?.slug,
      h1Title: category.subCategories?.[0]?.h1Title,
      activatedFilters: category.subCategories?.[0]?.activatedFilters?.map(
        ({ field, operator, value }) => ({ field, operator, value })
      ),
    })
    expect(projected.popularAttributes).toHaveLength(
      category.popularAttributes!.length
    )
  })

  it('keeps the reserved places, threshold of the data quality alert (GOU-5788)', () => {
    const reservedPlaces = { places: 10, minRealWeightCoverage: 0.8 }
    expect(
      toProductPageCategory({
        ...category,
        impactScoreConfig: { ...category.impactScoreConfig, reservedPlaces },
      }).impactScoreConfig?.reservedPlaces
    ).toEqual(reservedPlaces)
  })

  it('leaves out the rest of the config, a third of its weight', () => {
    const serialized = JSON.stringify(projected)
    for (const field of [
      'parser',
      'referentials',
      'nudgeToolConfig',
      'matchingCategories',
      'subsets',
    ]) {
      expect(serialized).not.toContain(`"${field}"`)
    }
    expect(serialized.length).toBeLessThan(JSON.stringify(category).length / 3)
  })
})
