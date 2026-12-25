import { describe, expect, it } from 'vitest'
import type { ProductDto } from '~~/shared/api-client'
import {
  appendAttributeUnit,
  formatAttributeValue,
  resolveAttributeUnit,
  resolveAttributeValueLabelByKey,
  resolvePopularAttributes,
  resolveRemainingAttributes,
} from './_product-attributes'

const t = (key: string) => key
const n = (value: number) => value.toString()

describe('formatAttributeValue', () => {
  it('applies attribute mappings for string values', () => {
    const value = formatAttributeValue(
      {
        key: 'DISPLAY_TECHNOLOGY',
        label: 'Display technology',
        rawValue: 'lcd',
        mappings: { lcd: 'LCD' },
      },
      t,
      n,
      'fr-FR'
    )

    expect(value).toBe('LCD')
  })

  it('applies attribute mappings for array values', () => {
    const value = formatAttributeValue(
      {
        key: 'DISPLAY_TECHNOLOGY',
        label: 'Display technology',
        rawValue: ['lcd', 'oled'],
        mappings: { lcd: 'LCD', oled: 'OLED' },
      },
      t,
      n,
      'fr-FR'
    )

    expect(value).toBe('LCD, OLED')
  })
})

describe('appendAttributeUnit', () => {
  const frenchNumber = (value: number) =>
    new Intl.NumberFormat('fr-FR').format(value)

  it('renders "60 cm" with a no-break space before the unit', () => {
    expect(appendAttributeUnit('60', 'cm', frenchNumber, 'fr-FR')).toBe(
      '60\u00a0cm'
    )
  })

  it('formats an indexed decimal with the French separator', () => {
    expect(appendAttributeUnit('0.6', 'cm', frenchNumber, 'fr-FR')).toBe(
      '0,6\u00a0cm'
    )
    expect(appendAttributeUnit('59.5', 'cm', frenchNumber, 'fr-FR')).toBe(
      '59,5\u00a0cm'
    )
  })

  it('does not repeat a unit already present in the value', () => {
    expect(appendAttributeUnit('45 cm', 'cm', frenchNumber, 'fr-FR')).toBe(
      '45 cm'
    )
  })

  it('agrees an optional plural with the value (GOU-5220)', () => {
    const append = (value: string | number, unit = 'an(s)', locale = 'fr-FR') =>
      appendAttributeUnit(value, unit, frenchNumber, locale)

    expect(append('2')).toBe('2\u00a0ans')
    expect(append('1.5')).toBe('1,5\u00a0an')
    expect(append('2', 'Jahr(e)', 'de-AT')).toBe('2\u00a0Jahre')
    expect(append('2 ans')).toBe('2 ans')
    expect(append(1000, 'cycle(s)')).toBe(`${frenchNumber(1000)}\u00a0cycles`)
  })

  it('leaves a value without configured unit unchanged', () => {
    expect(appendAttributeUnit('2023', null, frenchNumber, 'fr-FR')).toBe(
      '2023'
    )
  })
})

describe('resolveAttributeUnit', () => {
  it('prefers the unit, then the suffix', () => {
    expect(resolveAttributeUnit({ unit: 'cm', suffix: 'ignored' })).toBe('cm')
    expect(resolveAttributeUnit({ suffix: 'an(s)' })).toBe('an(s)')
    expect(resolveAttributeUnit({ unit: ' ', suffix: '' })).toBeNull()
  })
})

describe('formatAttributeValue units', () => {
  it('appends the suffix after a no-break space', () => {
    const value = formatAttributeValue(
      { key: 'WEIGHT', label: 'Poids', rawValue: '68', suffix: 'kg' },
      t,
      n,
      'fr-FR'
    )

    expect(value).toBe('68\u00a0kg')
  })
})

describe('attribute line of a wine cooler (GOU-4956)', () => {
  // popularAttributes of wine-cooler.yml
  const configs = [
    { key: 'TOTAL_VOLUME', name: 'Volume total', suffix: 'L' },
    { key: 'NOISE_LEVEL', name: 'Niveau sonore', suffix: 'dB' },
    { key: 'CLASSE_ENERGY', name: 'Classe énergétique' },
  ]
  const line = (noise: Record<string, unknown>) =>
    resolvePopularAttributes(
      {
        attributes: {
          indexedAttributes: {
            WINE_STORAGE: { name: 'Cave à vin', value: 'YES', label: 'Oui' },
            TOTAL_VOLUME: { value: '251', numericValue: 251 },
            CLASSE_ENERGY: { value: 'G' },
            ...noise,
          },
        },
      } as unknown as ProductDto,
      configs
    ).map(attribute => formatAttributeValue(attribute, t, n, 'fr-FR'))

  it('shows a known noise level with its unit and nothing for a missing one', () => {
    expect(line({ NOISE_LEVEL: { value: '37', numericValue: 37 } })).toEqual([
      '251\u00a0L',
      '37\u00a0dB',
      'G',
    ])
    expect(line({})).toEqual(['251\u00a0L', 'G'])
  })
})

describe('value code labels (ADR 0025)', () => {
  const product = {
    attributes: {
      indexedAttributes: {
        INSTALLATION_TYPE: {
          name: 'Installation',
          value: 'FREE_STANDING',
          label: 'Pose libre',
        },
        COLOR: { name: 'Couleur', value: 'BLACK' },
      },
    },
  } as unknown as ProductDto

  it('shows the label of a code instead of the code', () => {
    const [installation] = resolvePopularAttributes(product, [
      { key: 'INSTALLATION_TYPE', name: 'Installation' },
    ])

    expect(installation?.valueLabel).toBe('Pose libre')
    expect(formatAttributeValue(installation!, t, n, 'fr-FR')).toBe(
      'Pose libre'
    )
    expect(
      resolveRemainingAttributes(product).map(attribute =>
        formatAttributeValue(attribute, t, n, 'fr-FR')
      )
    ).toEqual(['Pose libre', 'BLACK'])
  })

  it('keeps the value when it is not the labelled code', () => {
    expect(
      resolveAttributeValueLabelByKey(product, 'INSTALLATION_TYPE', 'OTHER')
    ).toBeNull()
    expect(
      resolveAttributeValueLabelByKey(product, 'COLOR', 'BLACK')
    ).toBeNull()
  })
})
