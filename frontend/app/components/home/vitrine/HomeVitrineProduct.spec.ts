import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it } from 'vitest'

import type { HomeFeaturedProduct } from '~~/shared/types/home-featured-product'
import HomeVitrineProduct from './HomeVitrineProduct.vue'

/** Invented product: every value the section can show. */
const PRODUCT: HomeFeaturedProduct = {
  name: 'EXEMPLE LL-100',
  verticalId: 'washing-machine',
  path: '/lave-linges/1-exemple',
  image: { src: '/exemple.webp', width: 800, height: 1100 },
  checkedAt: Date.UTC(2027, 0, 1, 10),
  score: 16.4,
  level: 'excellent',
  betterThanPercent: 99,
  firstOf: 1234,
  energyClass: 'B',
  waterPerCycle: 41.5,
  warrantyYears: 2,
  noiseDb: 75,
  price: {
    amount: 1067.88,
    currency: 'EUR',
    range: { lowest: 1000, highest: 1250 },
  },
}

const KEYS = ['score', 'energy', 'water', 'price', 'warranty', 'noise']

const mountSection = async (
  product: HomeFeaturedProduct | null,
  edition: 'fr-FR' | 'de-AT' = 'fr-FR'
) => {
  const { $i18n, payload } = useNuxtApp()
  await $i18n.loadLocaleMessages(edition)
  $i18n.locale.value = edition
  payload.data['home-featured-product'] = product
  return mountSuspended(HomeVitrineProduct)
}
type Section = Awaited<ReturnType<typeof mountSection>>

const columnsOf = (section: Section) =>
  section
    .findAll('.vitrine-product__values')
    .map(column =>
      column.findAll('li').map(item => item.attributes('data-value'))
    )
const textOf = (section: Section, selector: string) =>
  section.find(selector).text().replace(/\s+/g, ' ')

describe('HomeVitrineProduct', () => {
  beforeEach(() => clearNuxtData('home-featured-product'))

  it('shows the six values of the product as its page writes them', async () => {
    const section = await mountSection(PRODUCT)

    expect(columnsOf(section)).toEqual([KEYS.slice(0, 3), KEYS.slice(3)])
    expect(section.find('[role="img"]').attributes('aria-label')).toBe(
      `ImpactScore 16,4 sur 20. Top 10 %. Premier ex æquo sur ${(1234).toLocaleString('fr-FR')} lave-linge notés par Nudger.`
    )
    expect(textOf(section, '[data-value="energy"]')).toBe('B Classe énergie')
    expect(textOf(section, '[data-value="water"]')).toBe(
      "41,5 L d'eau par cycle"
    )
    expect(textOf(section, '[data-value="price"]')).toBe(
      '1 067,88 € neuf, chez le moins cher 1 000,00 € au plus bas 1 250,00 € au plus haut'
    )
    expect(
      section
        .find('.vitrine-product__gauge > span')
        .attributes('style')
        ?.replace(/\s/g, '')
    ).toContain('inset-inline-start:27.2%')
    expect(textOf(section, '[data-value="warranty"]')).toBe('2 ans de garantie')
    expect(textOf(section, '[data-value="noise"]')).toBe(
      '75 dB de niveau sonore'
    )
    expect(textOf(section, '.vitrine-product__source')).toBe(
      'EXEMPLE LL-100, relevé du 1er janvier 2027. Voir la fiche : EXEMPLE LL-100'
    )
    expect(section.findAll('a').map(link => link.attributes('href'))).toEqual([
      '/lave-linges/1-exemple',
    ])

    const image = section.find('img')
    expect(image.attributes()).toMatchObject({
      src: '/exemple.webp',
      width: '800',
      height: '1100',
      alt: 'EXEMPLE LL-100',
      loading: 'lazy',
    })
    section.unmount()
  })

  it.each([
    ['energy', 'energyClass', 'Classe énergie'],
    ['water', 'waterPerCycle', "d'eau par cycle"],
    ['price', 'price', 'le moins cher'],
    ['warranty', 'warrantyYears', 'de garantie'],
    ['noise', 'noiseDb', 'de niveau sonore'],
  ] as const)(
    'leaves out %s and its label when unknown, without a hole',
    async (key, field, label) => {
      const section = await mountSection({ ...PRODUCT, [field]: undefined })

      const columns = columnsOf(section)
      expect(columns.flat()).toEqual(KEYS.filter(other => other !== key))
      expect(columns.map(({ length }) => length)).toEqual([3, 2])
      expect(section.text()).not.toContain(label)
      expect(section.text()).not.toContain('undefined')
      section.unmount()
    }
  )

  it('leaves out the gauge, the rank and the date when unknown', async () => {
    const section = await mountSection({
      ...PRODUCT,
      level: undefined,
      betterThanPercent: undefined,
      firstOf: undefined,
      checkedAt: undefined,
      price: { amount: 300, currency: 'EUR' },
    })

    expect(textOf(section, '[data-value="price"]')).toBe(
      '300,00 € neuf, chez le moins cher'
    )
    expect(section.find('.vitrine-product__gauge').exists()).toBe(false)
    expect(textOf(section, '[data-value="score"]')).toBe('16,4/20')
    expect(textOf(section, '.vitrine-product__source')).toMatch(
      /^EXEMPLE LL-100 Voir la fiche/
    )
    section.unmount()
  })

  it('reads in the language of the edition, without price outside the French market', async () => {
    const section = await mountSection(
      { ...PRODUCT, price: undefined, firstOf: undefined },
      'de-AT'
    )

    expect(columnsOf(section)).toEqual([
      ['score', 'energy', 'water'],
      ['warranty', 'noise'],
    ])
    expect(section.text()).toContain('2 Jahre')
    expect(section.text()).toContain('Stand: 1. Jänner 2027')
    expect(section.text()).not.toContain('€')
    section.unmount()
  })

  it('shows the capture of a product page, without value nor link, when there is no product', async () => {
    const section = await mountSection(null)

    const image = section.find('img')
    expect(image.attributes('src')).toMatch(
      /^\/homepage\/gain\/nudger-verdict-(light|dark)-1x\.webp$/
    )
    expect(image.attributes()).toMatchObject({
      width: '340',
      height: '384',
      loading: 'lazy',
    })
    expect(section.text()).toBe('Prix, impact et fiabilité sur une seule page')
    expect(section.findAll('a')).toHaveLength(0)
    section.unmount()
  })
})
