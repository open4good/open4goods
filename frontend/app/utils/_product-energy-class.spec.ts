import { describe, expect, it } from 'vitest'
import type { ProductDto } from '~~/shared/api-client'
import {
  normalizeEnergyClass,
  resolveEnergyClass,
  resolveEnergyClassTone,
} from './_product-energy-class'

describe('energy class helpers', () => {
  it('normalises EU energy classes and rejects anything else', () => {
    expect(normalizeEnergyClass(' e ')).toBe('E')
    expect(normalizeEnergyClass('A+++')).toBe('A+++')
    expect(normalizeEnergyClass('H')).toBeNull()
    expect(normalizeEnergyClass('NON')).toBeNull()
    expect(normalizeEnergyClass(7)).toBeNull()
  })

  it('colours the pre-2021 A+ classes like their letter', () => {
    expect(resolveEnergyClassTone('A++')).toBe('a')
    expect(resolveEnergyClassTone('G')).toBe('g')
    expect(resolveEnergyClassTone(null)).toBeNull()
  })

  it('reads the aggregated attribute first, then the EPREL record', () => {
    const fromAttribute = {
      attributes: { indexedAttributes: { CLASSE_ENERGY: { value: 'E' } } },
      eprel: { energyClass: 'D' },
    } as unknown as ProductDto
    const fromEprel = { eprel: { energyClass: 'c' } } as unknown as ProductDto

    expect(resolveEnergyClass(fromAttribute)).toBe('E')
    expect(resolveEnergyClass(fromEprel)).toBe('C')
    expect(resolveEnergyClass({} as ProductDto)).toBeNull()
  })
})
