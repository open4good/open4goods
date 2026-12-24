import { describe, expect, it } from 'vitest'
import type {
  SubsetCriteria,
  SubsetCriteriaOperatorEnum,
  VerticalSubCategoryDto,
} from '~~/shared/api-client'
import { findProductSubCategory } from './_product-sub-category'

const criterion = (
  attribute: string,
  operator: SubsetCriteriaOperatorEnum,
  value: string
): SubsetCriteria => ({
  field: `attributes.indexed.${attribute}`,
  operator,
  value,
})

const subCategory = (
  slug: string,
  ...activatedFilters: SubsetCriteria[]
): VerticalSubCategoryDto => ({ id: slug, slug, activatedFilters })

const slugOf = (
  subCategories: VerticalSubCategoryDto[],
  attributes: Record<string, { value?: string; numericValue?: number | null }>
) => findProductSubCategory(subCategories, attributes)?.slug ?? null

describe('findProductSubCategory', () => {
  it('prefers the size to the frequency, the panel and the ports, whatever their order', () => {
    const tv = [
      subCategory('120-hz', criterion('FREQUENCY_RATE.value', 'EQUALS', '120')),
      subCategory(
        '4-hdmi',
        criterion(
          'HDMI_PORTS_QUANTITY.numericValue',
          'GREATER_THAN_OR_EQUAL',
          '4'
        )
      ),
      subCategory(
        'oled',
        criterion('DISPLAY_TECHNOLOGY.value', 'EQUALS', 'OLED')
      ),
      subCategory(
        '65-pouces',
        criterion('DIAGONALE_POUCES.value', 'EQUALS', '65')
      ),
    ]
    const attributes = {
      FREQUENCY_RATE: { value: '120', numericValue: 120 },
      HDMI_PORTS_QUANTITY: { value: '4', numericValue: 4 },
      DISPLAY_TECHNOLOGY: { value: 'OLED', numericValue: null },
      DIAGONALE_POUCES: { value: '65', numericValue: 65 },
    }

    expect(slugOf(tv, attributes)).toBe('65-pouces')
    expect(slugOf([...tv].reverse(), attributes)).toBe('65-pouces')
    // Without a page for its size, the panel comes next.
    expect(
      slugOf(tv, { ...attributes, DIAGONALE_POUCES: { value: '77' } })
    ).toBe('oled')
  })

  it('ranks a sub-category by its first criterion, not by those that narrow it', () => {
    const fridges = [
      subCategory(
        'froid-ventile',
        criterion('COOLING_SYSTEM.value', 'EQUALS', 'FAN_COOLED'),
        criterion('TOTAL_VOLUME.numericValue', 'GREATER_THAN_OR_EQUAL', '100')
      ),
      subCategory(
        '250-350-litres',
        criterion('TOTAL_VOLUME.numericValue', 'GREATER_THAN_OR_EQUAL', '250'),
        criterion('TOTAL_VOLUME.numericValue', 'LOWER_THAN', '350')
      ),
    ]

    expect(
      slugOf(fridges, {
        COOLING_SYSTEM: { value: 'FAN_COOLED' },
        TOTAL_VOLUME: { value: '300', numericValue: 300 },
      })
    ).toBe('250-350-litres')
  })

  it.each([
    ['LOWER_THAN', 43, false],
    ['LOWER_THAN', 42.9, true],
    ['LOWER_THAN_OR_EQUAL', 43, true],
    ['LOWER_THAN_OR_EQUAL', 43.1, false],
    ['GREATER_THAN', 43, false],
    ['GREATER_THAN', 43.1, true],
    ['GREATER_THAN_OR_EQUAL', 43, true],
    ['GREATER_THAN_OR_EQUAL', 42.9, false],
    ['EQUALS', 43, true],
    ['EQUALS', 42.9, false],
  ] as const)('%s 43 on %d: %s', (operator, numericValue, expected) => {
    const noise = subCategory(
      'bruit',
      criterion('NOISE_LEVEL.numericValue', operator, '43')
    )

    expect(slugOf([noise], { NOISE_LEVEL: { numericValue } })).toBe(
      expected ? 'bruit' : null
    )
  })

  it('needs every criterion to match', () => {
    const range = subCategory(
      '40-43-db',
      criterion('NOISE_LEVEL.numericValue', 'GREATER_THAN_OR_EQUAL', '40'),
      criterion('NOISE_LEVEL.numericValue', 'LOWER_THAN', '43')
    )

    expect(slugOf([range], { NOISE_LEVEL: { numericValue: 40 } })).toBe(
      '40-43-db'
    )
    expect(slugOf([range], { NOISE_LEVEL: { numericValue: 44 } })).toBeNull()
  })

  it('never matches on a missing attribute, an unknown criterion or an empty list', () => {
    const attributes = {
      WIDTH: { value: '45', numericValue: 45 },
      NOISE_LEVEL: { value: 'NC', numericValue: null },
    }
    const known = criterion('WIDTH.value', 'EQUALS', '45')

    expect(slugOf([subCategory('ok', known)], attributes)).toBe('ok')
    for (const unknown of [
      criterion('PLACE_SETTINGS.numericValue', 'LOWER_THAN', '9'),
      criterion('NOISE_LEVEL.numericValue', 'LOWER_THAN', '40'),
      criterion('WIDTH.value', 'CONTAINS', '4'),
      criterion('WIDTH.value', 'LOWER_THAN', '60'),
      criterion('WIDTH.numericValue', 'LOWER_THAN', ''),
      { field: 'scores.ECOSCORE.value', operator: 'GREATER_THAN', value: '1' },
      { field: 'scores.ECOSCORE.ranking', fromPercent: 70, toPercent: 100 },
    ] as SubsetCriteria[]) {
      // The known criterion matches: the unknown one alone must refuse the product.
      expect(slugOf([subCategory('ko', known, unknown)], attributes)).toBeNull()
    }
    expect(slugOf([subCategory('sans-filtre')], attributes)).toBeNull()
    expect(findProductSubCategory(null, attributes)).toBeNull()
    expect(findProductSubCategory([subCategory('ok', known)], null)).toBeNull()
  })
})
