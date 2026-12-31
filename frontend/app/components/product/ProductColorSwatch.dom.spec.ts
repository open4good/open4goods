import { readFileSync } from 'node:fs'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import {
  PRODUCT_COLOR_TINTS,
  PRODUCT_SHADE_TINTS,
} from '~/utils/_product-color-tint'
import ProductColorSwatch from './ProductColorSwatch.vue'

const swatch = (
  color: string | null,
  label = 'Bleu nuit',
  shade?: string | null
) => mount(ProductColorSwatch, { props: { color, label, shade } }).get('span')

describe('ProductColorSwatch (GOU-5763)', () => {
  it('draws the tint of the colour and carries its name', () => {
    const dot = swatch('BLUE')

    expect(dot.attributes('style')).toContain(PRODUCT_COLOR_TINTS.BLUE)
    expect(dot.attributes('role')).toBe('img')
    expect(dot.attributes('aria-label')).toBe('Bleu nuit')
    expect(dot.attributes('title')).toBe('Bleu nuit')
    expect(dot.classes()).not.toContain('product-color-swatch--unknown')
  })

  it.each([null, '', 'TEAL', 'constructor'])(
    'draws an empty dashed dot for the unknown colour %s',
    color => {
      const dot = swatch(color, 'Couleur non précisée')

      expect(dot.classes()).toContain('product-color-swatch--unknown')
      expect(dot.attributes('style')).toBeUndefined()
      expect(dot.attributes('aria-label')).toBe('Couleur non précisée')
    }
  )

  it('tells light blue and dark blue apart', () => {
    const tint = (shade: string) =>
      swatch('BLUE', shade, shade).attributes('style')

    expect(tint('bleu clair')).toContain(PRODUCT_SHADE_TINTS['bleu clair'])
    expect(tint('Bleu nuit')).toContain(PRODUCT_SHADE_TINTS['bleu nuit'])
    expect(tint('bleu clair')).not.toBe(tint('Bleu nuit'))
  })

  it.each([undefined, null, '', 'bleu', 'constructor'])(
    'keeps the tint of the colour for the shade %s',
    shade => {
      expect(swatch('BLUE', 'Bleu', shade).attributes('style')).toContain(
        PRODUCT_COLOR_TINTS.BLUE
      )
    }
  )

  it('has a tint for shades of the smartphone vocabulary only', () => {
    const shades = readFileSync(
      '../verticals/src/main/resources/verticals/smartphones.yml',
      'utf8'
    )

    for (const shade of Object.keys(PRODUCT_SHADE_TINTS)) {
      expect(shades).toContain(`    "${shade}": `)
    }
  })

  it('has a tint for every colour the catalogue stores', () => {
    const values = readFileSync(
      '../verticals/src/main/resources/attributes/COLOR.yml',
      'utf8'
    ).split(/^values:$/m)[1]!
    const codes = [...values.matchAll(/^ {2}"([A-Z]+)":/gm)].map(
      match => match[1]!
    )

    expect(codes).toContain('BLUE')
    expect(Object.keys(PRODUCT_COLOR_TINTS).sort()).toEqual(codes.sort())
  })
})
