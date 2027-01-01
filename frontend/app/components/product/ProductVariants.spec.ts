import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { createI18n } from 'vue-i18n'
import type { ProductDto, ProductVariantsDto } from '~~/shared/api-client'
import deAT from '~~/i18n/locales/de-AT.json'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import ProductVariantGrid from './ProductVariantGrid.vue'
import ProductVariantSelector from './ProductVariantSelector.vue'

const VARIANTS: ProductVariantsDto = {
  count: 5,
  linesOnly: false,
  lines: [
    {
      storage: 128,
      variants: [
        {
          gtin: '1',
          fullSlug: '/smartphones/1-s25',
          color: 'BLUE',
          colorLabel: 'Bleu nuit',
          newPrice: 424.98,
          usedPrice: 380,
          current: true,
        },
        {
          gtin: '2',
          fullSlug: '/smartphones/2-s25',
          color: 'BLUE',
          colorLabel: 'Bleu clair',
          newPrice: 450,
        },
        { gtin: '3', fullSlug: '/smartphones/3-s25', usedPrice: 350 },
      ],
    },
    {
      storage: 1024,
      variants: [
        {
          gtin: '4',
          fullSlug: '/smartphones/4-s25',
          color: 'BLUE',
          colorLabel: 'Bleu nuit',
          newPrice: 900,
        },
      ],
    },
  ],
}

const product = (
  variants: ProductVariantsDto | undefined,
  condition: string | null = 'NEW'
) =>
  ({
    gtin: 1,
    base: { variants },
    offers: { headlineOffer: condition ? { condition } : undefined },
  }) as ProductDto

const mountBoth = (value: ProductDto, locale = 'fr-FR') =>
  mountSuspended(
    defineComponent({
      render: () =>
        h('div', [
          h(ProductVariantSelector, { product: value }),
          h(ProductVariantGrid, { product: value }),
        ]),
    }),
    {
      global: {
        plugins: [
          createI18n({
            legacy: false,
            locale: locale as 'fr-FR',
            messages: { 'fr-FR': frFR, 'de-AT': deAT, 'en-US': enUS } as never,
          }),
        ],
      },
    }
  )

const words = (text: string) => text.replace(/\s+/g, ' ').trim()

describe('Swatches and price grid of a phone (GOU-5764)', () => {
  beforeEach(() => {
    clearNuxtState('product-variant-bucket')
  })

  it('draws nothing without variants, as in every other category', async () => {
    const wrapper = await mountBoth(product(undefined))

    expect(wrapper.element.children).toHaveLength(0)
    expect(wrapper.text()).toBe('')
  })

  it('names each link by its colour, its capacity and its price with its state', async () => {
    const wrapper = await mountBoth(product(VARIANTS))
    // A screen reader skips what is hidden from it
    wrapper.findAll('[aria-hidden="true"]').forEach(node => {
      node.element.remove()
    })
    const names = (axis: string) =>
      wrapper
        .get(`[data-test="product-variants-${axis}"]`)
        .findAll('a')
        .map(link => words(link.text()))

    expect(names('capacity')).toEqual([
      '128 Go, Bleu nuit, 424,98 € neuf',
      '1 To, Bleu nuit, 900,00 € neuf',
    ])
    expect(names('color')).toEqual([
      'Bleu nuit, 128 Go, 424,98 € neuf',
      'Bleu clair, 128 Go, 450,00 € neuf',
      'Couleur non précisée, 128 Go, sans offre neuve. Voir la version la plus proche : Bleu clair, 128 Go, 450,00 € neuf',
    ])
  })

  it('marks the page read and dots the variant without offer', async () => {
    const wrapper = await mountBoth(product(VARIANTS))
    const links = wrapper
      .get('[data-test="product-variants-color"]')
      .findAll('a')

    expect(links[0]!.attributes('aria-current')).toBe('page')
    expect(links[1]!.attributes('aria-current')).toBeUndefined()
    expect(links[2]!.classes()).toContain('product-variant-link--no-offer')
    expect(links[2]!.attributes('href')).toBe('/smartphones/2-s25')
  })

  it('switches the swatches and the grid together', async () => {
    const wrapper = await mountBoth(product(VARIANTS))
    const grid = () =>
      words(wrapper.get('[data-test="product-variant-grid"]').text())
    const selector = () =>
      words(wrapper.get('[data-test="product-variants"]').text())
    expect(grid()).toContain('Prix neuf')
    expect(grid()).not.toContain('380')

    const used = wrapper
      .findAll('button')
      .find(button => button.text() === 'Occasion')!
    expect(used.attributes('aria-pressed')).toBe('false')
    await used.trigger('click')
    await nextTick()

    expect(used.attributes('aria-pressed')).toBe('true')
    for (const text of [grid(), selector()]) {
      expect(text).toContain("380,00 € d'occasion")
      expect(text).not.toContain('424,98')
    }
  })

  it.each([
    ['OCCASION', "380,00 € d'occasion"],
    ['REFURBISHED', "380,00 € d'occasion"],
    ['NEW', '424,98 € neuf'],
    [null, '424,98 € neuf'],
  ])('opens on the state of the headline offer (%s)', async (state, text) => {
    const wrapper = await mountBoth(product(VARIANTS, state))

    expect(words(wrapper.text())).toContain(text)
  })

  it('names the state without a choice when the model is sold in one', async () => {
    const usedOnly = structuredClone(VARIANTS)
    usedOnly.lines!.forEach(line =>
      line.variants!.forEach(variant => delete variant.newPrice)
    )
    const wrapper = await mountBoth(product(usedOnly, null))

    expect(wrapper.findAll('button')).toHaveLength(0)
    expect(wrapper.text()).toContain("Prix d'occasion")
  })

  it('says the lowest price of a capacity in words too', async () => {
    const wrapper = await mountBoth(product(VARIANTS))
    const lowest = wrapper.findAll('.product-variant-link--lowest')

    expect(lowest.map(link => words(link.text()))).toEqual([
      expect.stringContaining('424,98 € neuf, prix le plus bas de la capacité'),
      expect.stringContaining('900,00 € neuf, prix le plus bas de la capacité'),
    ])
  })

  it('shows one price per capacity beyond 60 variants', async () => {
    const wrapper = await mountBoth(
      product({ ...VARIANTS, count: 74, linesOnly: true })
    )
    const grid = wrapper.get('[data-test="product-variant-grid"]')

    expect(grid.findAll('tbody tr')).toHaveLength(1)
    expect(grid.text()).toContain('74 versions')
    expect(grid.findAll('.product-variant-link--lowest')).toHaveLength(0)
    expect(words(grid.text())).toContain('à partir de 424,98 €')
    expect(words(grid.text())).toContain('à partir de 424,98 € neuf')
  })

  it('links the other page of one colour and capacity under the swatches and the grid', async () => {
    const twins = structuredClone(VARIANTS)
    const own = twins.lines![0]!.variants![0]!
    delete own.newPrice
    twins.lines![0]!.variants!.push({
      ...own,
      gtin: '5',
      fullSlug: '/smartphones/5-s25',
      newPrice: 410,
      current: false,
    })
    const wrapper = await mountBoth(product(twins))
    const links = wrapper.findAll('[data-test="product-variant-other-page"]')

    expect(links.map(link => words(link.text()))).toEqual([
      'Autre fiche Bleu nuit, 128 Go : 410,00 € neuf',
      'Autre fiche Bleu nuit, 128 Go : 410,00 € neuf',
    ])
    expect(links[0]!.attributes('href')).toBe('/smartphones/5-s25')
  })

  it('links it for a model of one capacity and one colour too', async () => {
    const [own] = VARIANTS.lines![0]!.variants!
    const wrapper = await mountBoth(
      product({
        count: 2,
        linesOnly: false,
        lines: [
          {
            storage: 128,
            variants: [
              own!,
              {
                ...own!,
                gtin: '5',
                fullSlug: '/smartphones/5-s25',
                newPrice: 410,
                current: false,
              },
            ],
          },
        ],
      })
    )

    expect(wrapper.findAll('nav')).toHaveLength(0)
    expect(words(wrapper.text())).toContain(
      'Autre fiche Bleu nuit, 128 Go : 410,00 € neuf'
    )
  })

  it.each([
    ['usedPrice', 'newPrice', '600,00 € neuf'],
    ['newPrice', 'usedPrice', "600,00 € d'occasion"],
  ] as const)(
    'links the other page sold in the other state, whatever the state kept (%s)',
    async (own, other, text) => {
      const page = { color: 'BLACK', colorLabel: 'Noir' }
      const single = product(
        {
          count: 2,
          linesOnly: false,
          lines: [
            {
              storage: 128,
              variants: [
                { ...page, gtin: '1', [own]: 300, current: true },
                {
                  ...page,
                  gtin: '2',
                  fullSlug: '/smartphones/2',
                  [other]: 600,
                },
              ],
            },
          ],
        },
        own === 'newPrice' ? 'NEW' : 'OCCASION'
      )
      for (const kept of [null, 'new', 'occasion']) {
        useState('product-variant-bucket').value = kept
        const wrapper = await mountBoth(single)

        expect(words(wrapper.text())).toBe(`Autre fiche Noir, 128 Go : ${text}`)
        expect(wrapper.get('a').attributes('href')).toBe('/smartphones/2')
        await wrapper.get('a').trigger('click')
        expect(wrapper.findAll('a')).toHaveLength(1)
      }
    }
  )

  it('leaves the other page to its cell beyond 60 variants', async () => {
    const [own] = VARIANTS.lines![0]!.variants!
    const many = structuredClone(VARIANTS)
    many.linesOnly = true
    many.lines![0]!.variants!.push({
      ...own!,
      gtin: '5',
      fullSlug: '/smartphones/5-s25',
      newPrice: 410,
      current: false,
    })
    const grid = (await mountBoth(product(many))).get(
      '[data-test="product-variant-grid"]'
    )

    expect(words(grid.text())).toContain('à partir de 410,00 € neuf')
    expect(
      grid.findAll('[data-test="product-variant-other-page"]')
    ).toHaveLength(0)
  })

  it('leaves the choice of state to the tabs of the buy box when it has some', async () => {
    const tabs = product(VARIANTS)
    tabs.offers!.bestNewOffer = { price: 424.98 }
    tabs.offers!.bestOccasionOffer = { price: 380 }
    const wrapper = await mountBoth(tabs)
    const selector = wrapper.get('[data-test="product-variants"]')

    expect(selector.findAll('button')).toHaveLength(0)
    expect(selector.text()).toContain('Prix neuf')

    const used = wrapper
      .get('[data-test="product-variant-grid"]')
      .findAll('button')
      .find(button => button.text() === 'Occasion')!
    await used.trigger('click')
    expect(selector.text()).toContain("Prix d'occasion")
  })

  // In Austria, the shades « bleu nuit » and « bleu clair » are both « Blau »
  it('never gives one name to two links when two shades share their label', async () => {
    const shades = structuredClone(VARIANTS)
    shades.lines!.forEach(line =>
      line.variants!.forEach(variant => {
        if (variant.colorLabel) variant.colorLabel = 'Blau'
        if (variant.gtin === '2') variant.newPrice = 399
      })
    )
    const wrapper = await mountBoth(product(shades), 'de-AT')
    wrapper.findAll('[aria-hidden="true"]').forEach(node => {
      node.element.remove()
    })

    for (const part of [
      '[data-test="product-variants-capacity"]',
      '[data-test="product-variants-color"]',
      '[data-test="product-variant-grid"]',
    ]) {
      const names = wrapper
        .get(part)
        .findAll('a')
        .map(link => words(link.text()))
      expect(names.length).toBeGreaterThan(1)
      expect(new Set(names).size).toBe(names.length)
    }
    // The other blue, cheaper, stays within reach
    expect(
      words(wrapper.get('[data-test="product-variant-other-page"]').text())
    ).toBe('Weitere Seite Blau, 128 GB: € 399,00 neu')
  })

  it('names two memories of one storage apart, in the swatches and in the grid', async () => {
    const [first, second] = structuredClone(VARIANTS.lines!)
    const wrapper = await mountBoth(
      product({
        ...VARIANTS,
        lines: [
          { ...first, storage: 256, memory: 8 },
          { ...second, storage: 256, memory: 12 },
        ],
      })
    )

    expect(wrapper.findAll('thead th').map(cell => cell.text())).toEqual([
      'Prix neuf',
      '8 + 256 Go',
      '12 + 256 Go',
    ])
    const capacities = wrapper.get('[data-test="product-variants-capacity"]')
    expect(capacities.findAll('a')).toHaveLength(2)
    expect(capacities.text()).toContain('12 + 256 Go')
  })

  it('separates two memories of one storage', async () => {
    const [first, second] = structuredClone(VARIANTS.lines!)
    const wrapper = await mountBoth(
      product({
        ...VARIANTS,
        lines: [
          { ...first, memory: 8 },
          { ...second, storage: 128 },
        ],
      })
    )

    expect(wrapper.findAll('thead th').map(cell => cell.text())).toEqual([
      'Prix neuf',
      '8 + 128 Go',
      '128 Go, mémoire non précisée',
    ])
  })

  it.each([
    ['de-AT', ['Speicher', 'Farbe', '1 TB', 'neu']],
    ['en-US', ['Storage', 'Color', '1 TB', 'new']],
  ])('speaks %s', async (locale, texts) => {
    const wrapper = await mountBoth(product(VARIANTS), locale)

    for (const text of texts) expect(wrapper.text()).toContain(text)
    expect(wrapper.text()).not.toContain('product.variants')
  })
})
