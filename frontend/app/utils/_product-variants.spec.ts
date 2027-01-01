import { describe, expect, it } from 'vitest'
import type {
  ProductVariantDto,
  ProductVariantsDto,
} from '~~/shared/api-client'
import { buildVariantView } from './_product-variants'
import { variantBuckets } from './_variant-buckets'

type Prices = [newPrice?: number, usedPrice?: number]

const variant = (
  gtin: string,
  colorLabel: string | undefined,
  [newPrice, usedPrice]: Prices = [],
  current = false
): ProductVariantDto => ({
  gtin,
  fullSlug: `/smartphones/${gtin}`,
  color: colorLabel && 'BLUE',
  colorLabel,
  newPrice,
  usedPrice,
  current,
})

const model = (
  lines: Record<number, ProductVariantDto[]>,
  linesOnly = false
): ProductVariantsDto => ({
  count: Object.values(lines).flat().length,
  linesOnly,
  lines: Object.entries(lines).map(([storage, variants]) => ({
    storage: Number(storage),
    variants,
  })),
})

/** 128 GB: page, night without new offer, green without offer; 256 GB: sky, night; 512 GB: night. */
const S25 = model({
  128: [
    variant('1', 'Bleu clair', [450, 408], true),
    variant('2', 'Bleu nuit', [undefined, 399]),
    variant('3', 'Vert'),
  ],
  256: [variant('4', 'Bleu clair', [539]), variant('5', 'Bleu nuit', [525])],
  512: [variant('6', 'Bleu nuit', [629])],
})

const view = (variants: ProductVariantsDto, bucket: 'new' | 'occasion') =>
  buildVariantView(variants, bucket)!

describe('buildVariantView (GOU-5764)', () => {
  it('has nothing without variants nor without the page among them', () => {
    expect(buildVariantView(undefined, 'new')).toBeNull()
    expect(
      buildVariantView(model({ 128: [variant('1', 'Vert', [1])] }), 'new')
    ).toBeNull()
  })

  it('gives the price of each colour in the capacity of the page, never of the other state', () => {
    const prices = (bucket: 'new' | 'occasion') =>
      view(S25, bucket).colorChoices.map(({ price }) => price)

    expect(prices('new')).toEqual([450, null, null])
    expect(prices('occasion')).toEqual([408, 399, null])
  })

  it('leads a colour without offer to the same colour in the nearest capacity', () => {
    const night = view(S25, 'new').colorChoices[1]!

    expect(night.redirected).toBe(true)
    expect(night.target.variant.gtin).toBe('5')
  })

  it('leads a colour without any offer to the nearest variant, never to the page itself', () => {
    const green = view(S25, 'new').colorChoices[2]!

    expect(green.target.variant.gtin).toBe('5')
    expect(green.current).toBe(false)
  })

  it('leads a capacity without the colour of the page to the same capacity first', () => {
    const [page, larger, largest] = view(S25, 'new').lineChoices

    expect(page).toMatchObject({ current: true, price: 450 })
    expect(larger).toMatchObject({ price: 539, redirected: false })
    expect(largest).toMatchObject({ price: null, redirected: true })
    expect(largest!.target.variant.gtin).toBe('6')
  })

  it('leaves a cell empty where no variant exists and dots the one without offer', () => {
    const { grid } = view(S25, 'new')

    expect(grid).toHaveLength(3)
    expect(grid![0]![2]).toBeNull()
    expect(grid![2]![0]).toMatchObject({ price: null, redirected: true })
    // Same storage first: only the page has a new offer at 128 GB, so the nearest storage
    expect(grid![2]![0]!.target.variant.gtin).toBe('5')
  })

  it('takes the lowest price of each capacity in the state shown', () => {
    expect(view(S25, 'new').lowest).toEqual([450, 525, 629])
    expect(view(S25, 'occasion').lowest).toEqual([399, null, null])
  })

  it('keeps the page current without offer, and links nowhere else for it', () => {
    const { colorChoices } = view(
      model({
        128: [variant('1', 'Vert', [], true), variant('2', 'Rose', [300])],
      }),
      'new'
    )

    expect(colorChoices[0]).toMatchObject({
      current: true,
      price: null,
      redirected: false,
    })
  })

  it('opens the page of a variant when nothing else has an offer', () => {
    const { colorChoices } = view(
      model({
        128: [variant('1', 'Vert', [300], true), variant('2', 'Rose')],
      }),
      'new'
    )

    expect(colorChoices[1]).toMatchObject({ price: null, redirected: false })
    expect(colorChoices[1]!.target.variant.gtin).toBe('2')
  })

  it('has no grid with one capacity or one colour', () => {
    expect(
      view(
        model({
          128: [variant('1', 'Vert', [1], true), variant('2', 'Rose', [2])],
        }),
        'new'
      ).grid
    ).toBeNull()
    expect(
      view(
        model({
          128: [variant('1', 'Vert', [1], true)],
          256: [variant('2', 'Vert', [2])],
        }),
        'new'
      ).grid
    ).toBeNull()
  })

  it('gathers two pages of one label, the cheapest shown, and puts the unknown colour last', () => {
    const { colors, colorChoices } = view(
      model({
        128: [
          variant('1', 'Vert', [100], true),
          variant('2', undefined, [90]),
          variant('3', 'Rose', [300]),
          variant('4', 'Rose', [250]),
        ],
      }),
      'new'
    )

    expect(colors.map(({ key }) => key)).toEqual(['Vert', 'Rose', ''])
    expect(colorChoices[1]!.target.variant.gtin).toBe('4')
  })

  it('shows one price per capacity beyond 60 variants, without naming a lowest', () => {
    const { grid, lowest } = view({ ...S25, linesOnly: true }, 'new')

    expect(grid).toHaveLength(1)
    expect(grid![0]!.map(cell => cell?.price)).toEqual([450, 525, 629])
    expect(lowest).toEqual([null, null, null])
  })

  it('keeps the price of the page in its cell and calls no dearer price the lowest', () => {
    const { grid, lowest, colorChoices } = view(
      model({
        128: [
          variant('1', 'Bleu', [450], true),
          variant('2', 'Bleu', [399]),
          variant('3', 'Vert', [420]),
        ],
        256: [variant('4', 'Bleu', [539])],
      }),
      'new'
    )

    expect(colorChoices[0]).toMatchObject({ price: 450, current: true })
    expect(grid!.map(([cell]) => cell?.price)).toEqual([450, 420])
    expect(lowest[0]).toBe(399)
  })

  it('shows the cheapest variant beyond 60, even in the colour of a dearer page', () => {
    const { grid } = view(
      model(
        {
          128: [variant('1', 'Bleu', [450], true), variant('2', 'Bleu', [399])],
          256: [variant('3', 'Bleu', [539])],
        },
        true
      ),
      'new'
    )

    expect(grid![0]![0]).toMatchObject({ price: 399, current: false })
    expect(grid![0]![0]!.target.variant.gtin).toBe('2')
  })

  // A pass of 10 minutes that crosses a batch may leave the page under two of its barcodes
  it('marks one variant as the page when two entries stand for it', () => {
    const result = view(
      model({
        128: [
          variant('1', 'Bleu', [450], true),
          variant('1', 'Vert', [450], true),
          variant('2', 'Rose', [470]),
        ],
        256: [variant('3', 'Bleu', [539])],
        512: [variant('1', 'Bleu', [450], true)],
      }),
      'new'
    )

    expect(result.colors.map(({ key }) => key)).toEqual(['Bleu', 'Rose'])
    expect(result.lines.map(({ storage }) => storage)).toEqual([128, 256])
    for (const choices of [
      result.colorChoices,
      result.lineChoices,
      result.grid!.flat(),
    ]) {
      expect(choices.filter(choice => choice?.current)).toHaveLength(1)
    }
  })

  it.each<[string, Prices, Prices, string | undefined]>([
    ['cheaper', [700], [600], '2'],
    ['alone in sale', [], [600], '2'],
    ['dearer', [600], [700], undefined],
    ['at the same price', [600], [600], undefined],
    ['without offer in the state shown', [], [undefined, 300], undefined],
  ])(
    'names the other page of one colour and capacity only when it is worth it (%s)',
    (_, own, other, gtin) => {
      const { otherPage, colorChoices } = view(
        model({
          128: [
            variant('1', 'Noir', own, true),
            variant('2', 'Noir', other),
            variant('3', 'Bleu', [650]),
          ],
          256: [variant('4', 'Noir', [100])],
        }),
        'new'
      )

      expect(otherPage?.variant.gtin).toBe(gtin)
      // Its own price stays in its place
      expect(colorChoices[0]).toMatchObject({
        price: own[0] ?? null,
        current: true,
      })
    }
  )

  it('gives a swatch its shade, unless two shades share its label', () => {
    const shades = (label: (shade: string) => string) =>
      view(
        model({
          128: ['bleu nuit', 'bleu clair'].map((shade, index) => ({
            ...variant(String(index), label(shade), [400], index === 0),
            shade,
          })),
        }),
        'new'
      ).colors.map(({ shade }) => shade)

    expect(shades(shade => shade)).toEqual(['bleu nuit', 'bleu clair'])
    expect(shades(() => 'Blau')).toEqual([null])
  })

  it('lists the states with a price, new first', () => {
    expect(variantBuckets(S25)).toEqual(['new', 'occasion'])
    expect(variantBuckets(model({ 128: [variant('1', 'Vert')] }))).toEqual([])
    expect(variantBuckets(undefined)).toEqual([])
  })
})
