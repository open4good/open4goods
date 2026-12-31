import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import {
  ProductDtoFromJSON,
  type ImpactScoreConfigDto,
  type ProductDto,
} from '~~/shared/api-client'
import { projectProductForPage } from '~~/server/utils/product-page-projection'
import { setsToArrays } from '~~/server/utils/sets-to-arrays'
import tvFixture from '~~/tests/ci/fixtures/product-tv.json'
import deAT from '~~/i18n/locales/de-AT.json'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import ProductVigilanceSection from './ProductVigilanceSection.vue'
import ProductVigilanceTeaser from './ProductVigilanceTeaser.vue'

// Mock the child component to avoid import issues and simplify testing
const ProductAttributeSourcingLabel = {
  template: '<div><slot /></div>',
  props: ['sourcing', 'enableTooltip'],
}

const i18nMessages = {
  'fr-FR': {
    product: {
      impact: {
        endOfLifeTitle: 'Produit plus commercialisé',
        endOfLifeDescriptionWithoutSupport:
          "Le produit n'est plus officiellement commercialisé par {brand} depuis le {onMarketEndDate}.",
        endOfLifeDescriptionFallback:
          "Le produit n'est plus officiellement commercialisé par {brand}.",
      },
      vigilance: {
        title: 'Points de vigilance',
        subtitle: 'Informations importantes sur la durabilité et la qualité.',
        conflicts: {
          title: 'Conflits',
          description: 'Description des conflits',
          showMore: 'Voir plus',
          showLess: 'Voir moins',
        },
      },
      price: {
        competition: {
          title: 'Niveau de concurrence',
          lowDescription:
            'Peu d’offres disponibles, la comparaison est limitée.',
          count: '{count} offres',
          cta: 'Voir les {count} offres',
        },
      },
    },
  },
}

describe('ProductVigilanceSection', () => {
  const vuetify = createVuetify({
    components,
    directives,
  })

  // Create a fresh i18n instance for each test to avoid pollution?
  // Actually createI18n inside mountComponent is safer.

  const mountComponent = async (props: Record<string, unknown> = {}) => {
    const i18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: i18nMessages,
    })

    return mount(ProductVigilanceSection, {
      props: {
        product: {
          identity: { brand: 'Brand A' },
          ...((props.product as object) || {}),
        },
        ...props,
      },
      global: {
        plugins: [vuetify, i18n],
        stubs: {
          ProductAttributeSourcingLabel,
        },
      },
    })
  }

  it('renders end of life alert when onMarketEndDate is in the past', async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-01-01T00:00:00Z'))
    try {
      const pastDate = new Date('2020-01-01T00:00:00Z')
      const wrapper = await mountComponent({
        product: {
          identity: { brand: 'Brand A' },
          eprel: { onMarketEndDate: pastDate.getTime() },
        },
      })

      expect(wrapper.find('.product-vigilance__card--eol').exists()).toBe(true)
      expect(wrapper.text()).toContain('Produit plus commercialisé')
      expect(wrapper.text()).toContain('Brand A')
    } finally {
      vi.useRealTimers()
    }
  })

  it('does not render end of life alert when onMarketEndDate is in the future', async () => {
    const futureDate = new Date('2030-01-01')
    const wrapper = await mountComponent({
      product: { eprel: { onMarketEndDate: futureDate.getTime() } },
    })
    expect(wrapper.find('.product-vigilance__card--eol').exists()).toBe(false)
  })

  it('renders low competition vigilance when there are 2 offers', async () => {
    const wrapper = await mountComponent({
      product: {
        offers: {
          offersByCondition: {
            NEW: [{ price: 100 }, { price: 200 }],
          },
        },
      },
    })
    expect(wrapper.find('.product-vigilance__card--competition').exists()).toBe(
      true
    )
    expect(wrapper.text()).toContain('2')
    expect(wrapper.text()).toContain('offres')
  })

  it('renders low competition vigilance when there is 1 offer', async () => {
    const wrapper = await mountComponent({
      product: {
        offers: {
          offersByCondition: {
            NEW: [{ price: 100 }],
          },
        },
      },
    })
    expect(wrapper.find('.product-vigilance__card--competition').exists()).toBe(
      true
    )
  })

  it('does not render low competition vigilance when there are 3 offers', async () => {
    const wrapper = await mountComponent({
      product: {
        offers: {
          offersByCondition: {
            NEW: [{ price: 100 }, { price: 200 }, { price: 300 }],
          },
        },
      },
    })
    expect(wrapper.find('.product-vigilance__card--competition').exists()).toBe(
      false
    )
  })

  it('does not render low competition vigilance when there are 0 offers', async () => {
    const wrapper = await mountComponent({
      product: {
        offers: {
          offersByCondition: {
            NEW: [],
          },
        },
      },
    })
    expect(wrapper.find('.product-vigilance__card--competition').exists()).toBe(
      false
    )
  })

  describe('same alerts as the teaser, with the real messages (GOU-5777)', () => {
    const ALERTS = {
      eol: { eprel: { onMarketEndDate: Date.UTC(2020, 0, 1) } },
      conflicts: {
        attributes: {
          allAttributes: {
            COLOUR: { name: 'COLOUR', sourcing: { conflicts: true } },
          },
        },
      },
      quality: { scores: { impactScore: { realWeightCoverage: 0.795 } } },
      competition: { offers: { offersByCondition: { NEW: [{ price: 100 }] } } },
      'near-model': {
        base: {
          nearModel: {
            confidence: 'UNPROVEN',
            gtin: 4000000000002,
            bestName: 'ACME B',
            fullSlug: '/lave-linge/4000000000002-acme-b',
          },
        },
      },
    }

    const IMPACT_SCORE_CONFIG: ImpactScoreConfigDto = {
      reservedPlaces: { places: 10, minRealWeightCoverage: 0.8 },
    }

    const mountWithMessages = (
      component: typeof ProductVigilanceSection | typeof ProductVigilanceTeaser,
      product: object,
      locale = 'fr-FR',
      impactScoreConfig = IMPACT_SCORE_CONFIG
    ) =>
      mount(component as typeof ProductVigilanceSection, {
        props: { product: product as ProductDto, impactScoreConfig },
        global: {
          plugins: [
            vuetify,
            createI18n<object, string>({
              legacy: false,
              locale: locale as 'fr-FR',
              messages: { 'fr-FR': frFR, 'en-US': enUS, 'de-AT': deAT },
            }),
          ],
          stubs: {
            ProductAttributeSourcingLabel,
            NuxtLink: { template: '<a><slot /></a>' },
          },
        },
      })

    const cardsOf = (product: object) =>
      mountWithMessages(ProductVigilanceSection, product)
        .findAll('.product-vigilance__card')
        .map(card =>
          card
            .classes()
            .find(name => name.startsWith('product-vigilance__card--'))
            ?.replace('product-vigilance__card--', '')
        )
    const teaserOf = (product: object) =>
      mountWithMessages(ProductVigilanceTeaser, product)

    it.each([
      ...Object.entries(ALERTS).map(
        ([key, product]) => [key, product, [key]] as const
      ),
      [
        'every alert',
        Object.assign({}, ...Object.values(ALERTS)) as object,
        Object.keys(ALERTS),
      ] as const,
    ])('shows as many cards as announced: %s', (_name, product, cards) => {
      expect(cardsOf(product)).toEqual(cards)

      const teaser = teaserOf(product)
      expect(teaser.find('.product-vigilance-teaser__title').text()).toMatch(
        new RegExp(`^${cards.length}\\s`)
      )
      expect(teaser.findAll('.v-chip')).toHaveLength(cards.length)
    })

    it.each([
      ['no data', {}],
      [
        'the threshold reached, few criteria for the category (GOU-5788)',
        {
          scores: {
            impactScore: { realWeightCoverage: 0.8 },
            scores: {
              DATA_QUALITY: { value: 9, relativ: { value: 4.09, avg: 4.26 } },
            },
          },
        },
      ],
      [
        'an unknown coverage',
        { scores: { impactScore: { realWeightCoverage: null } } },
      ],
    ])('shows neither card nor teaser: %s', (_name, product) => {
      expect(cardsOf(product)).toEqual([])
      expect(teaserOf(product).find('.product-vigilance-teaser').exists()).toBe(
        false
      )
    })

    it('shows neither card nor teaser in a category without reserved places (GOU-5788)', () => {
      for (const component of [
        ProductVigilanceSection,
        ProductVigilanceTeaser,
      ]) {
        const wrapper = mountWithMessages(
          component,
          ALERTS.quality,
          'fr-FR',
          {}
        )
        expect(
          wrapper
            .find('.product-vigilance__card, .product-vigilance-teaser')
            .exists()
        ).toBe(false)
      }
    })

    it.each(['fr-FR', 'en-US', 'de-AT'])(
      'gives both percents, never rounded up, in %s (GOU-5788)',
      locale => {
        const text = mountWithMessages(
          ProductVigilanceSection,
          ALERTS.quality,
          locale
        )
          .find('.product-vigilance__card--quality')
          .text()
        expect(text.match(/\d+(?=\s?%)/g)).toEqual(['79', '80'])
        expect(text).not.toMatch(/[{}]|\/20/)
      }
    )

    it.each([
      ['fr-FR', "Voir l'offre", 'Voir les 2 offres'],
      ['en-US', 'See the offer', 'See 2 offers'],
      ['de-AT', 'Angebot ansehen', 'Alle 2 Angebote ansehen'],
    ])('names one or two offers in %s', (locale, one, two) => {
      const buttonText = (offersByCondition: object) =>
        mountWithMessages(
          ProductVigilanceSection,
          { offers: { offersByCondition } },
          locale
        )
          .find('.product-vigilance__card--competition .v-btn')
          .text()

      expect(buttonText({ NEW: [{ price: 100 }] })).toBe(one)
      expect(
        buttonText({ NEW: [{ price: 100 }], OCCASION: [{ price: 80 }] })
      ).toBe(two)
    })
  })

  it('humanizes a raw attribute key instead of showing it verbatim when no config is available', async () => {
    const wrapper = await mountComponent({
      product: {
        attributes: {
          allAttributes: {
            COLOUR: {
              name: 'COLOUR',
              sourcing: { conflicts: true },
            },
            NOISE_LEVEL: {
              name: 'NOISE_LEVEL',
              sourcing: { conflicts: true },
            },
          },
        },
      },
    })

    expect(wrapper.text()).toContain('Colour')
    expect(wrapper.text()).not.toContain('COLOUR')
    expect(wrapper.text()).toContain('Noise level')
    expect(wrapper.text()).not.toContain('NOISE_LEVEL')
  })

  it('uses the configured attribute name when the attribute name is its key', async () => {
    const wrapper = await mountComponent({
      attributeConfigs: [{ key: 'NOISE_LEVEL', name: 'Niveau sonore' }],
      product: {
        attributes: {
          allAttributes: {
            NOISE_LEVEL: {
              name: 'NOISE_LEVEL',
              sourcing: { conflicts: true },
            },
          },
        },
      },
    })

    const card = wrapper.find('.product-vigilance__card--conflicts')
    expect(card.text()).toContain('Niveau sonore')
    expect(card.text()).not.toContain('Noise level')
  })
  it('lists a conflict carried only by an indexed attribute', async () => {
    const wrapper = await mountComponent({
      product: {
        attributes: {
          indexedAttributes: {
            REPAIRABILITY_INDEX: {
              name: 'Indice de réparabilité',
              value: '3.2',
              sourcing: { bestValue: '3.2', conflicts: true },
            },
          },
          allAttributes: {
            'REPAIRABILITY INDEX': {
              name: 'REPAIRABILITY INDEX',
              value: '8.5',
              sourcing: { conflicts: false },
            },
          },
        },
      },
    })

    const card = wrapper.find('.product-vigilance__card--conflicts')
    expect(card.exists()).toBe(true)
    expect(card.text()).toContain('Indice de réparabilité')
    expect(card.text()).not.toContain('REPAIRABILITY INDEX')
  })

  // From what front-api answers to the text on the page: the TV of the CI fixtures, through the projection of
  // `/api/products/{gtin}`, with the real messages (GOU-5651).
  describe('support duration of a product no longer sold', () => {
    const soldUntil = Date.UTC(2026, 1, 28)

    const endOfLifeText = (locale: string, support: string | null) => {
      const body = structuredClone(tvFixture.body) as unknown as ProductDto
      const { indexedAttributes, allAttributes } = body.attributes!
      const key = 'MINGUARANTEEDSUPPORTYEARS'
      expect(Object.keys(indexedAttributes!)).toContain(key)
      expect(Object.keys(allAttributes!)).toContain(key)
      if (support === null) {
        Reflect.deleteProperty(indexedAttributes!, key)
        Reflect.deleteProperty(allAttributes!, key)
      } else {
        // Neither the duration of the spare parts (7) nor the one of the updates (8).
        Object.assign(indexedAttributes![key]!, {
          value: support,
          numericValue: Number(support),
        })
      }

      const wrapper = mount(ProductVigilanceSection, {
        props: {
          product: projectProductForPage({
            ...body,
            eprel: { ...body.eprel, onMarketEndDate: soldUntil },
          }),
        },
        global: {
          plugins: [
            vuetify,
            createI18n<object, string>({
              legacy: false,
              locale: locale as 'fr-FR',
              messages: { 'fr-FR': frFR, 'en-US': enUS, 'de-AT': deAT },
            }),
          ],
          stubs: { ProductAttributeSourcingLabel },
        },
      })
      return wrapper
        .find('.product-vigilance__card--eol .product-vigilance__card-content')
        .text()
    }

    it.each([
      ['fr-FR', 'La durée de support légal est de 10 ans et a démarré le '],
      ['en-US', 'The legal support period is 10 years and started on '],
      ['de-AT', 'Die gesetzliche Supportdauer beträgt 10 Jahre und begann am '],
    ])('gives the guaranteed support in %s', (locale, sentence) => {
      expect(endOfLifeText(locale, '10')).toContain(sentence)
    })

    it('gives one year in the singular', () => {
      expect(endOfLifeText('fr-FR', '1')).toContain('est de 1 an et a')
    })

    it.each([
      ['fr-FR', "La durée de support légal n'est pas précisée."],
      ['en-US', 'The legal support period is not specified.'],
      ['de-AT', 'Die gesetzliche Supportdauer ist nicht angegeben.'],
    ])('says in %s that the duration is not known', (locale, sentence) => {
      for (const support of [null, '0']) {
        const text = endOfLifeText(locale, support)
        expect(text).toMatch(/2026/)
        expect(text.endsWith(sentence)).toBe(true)
      }
    })
  })

  // Same steps as `/api/products/{gtin}`: front-api answer, generated client, projection, JSON of the page payload,
  // then the card with the real messages.
  describe('similar model (GOU-5754)', () => {
    const OTHER_PAGE = {
      gtin: 4000000000002,
      bestName: 'Hisense WFQP801418VM',
      fullSlug: '/lave-linge/4000000000002-hisense-wfqp801418vm',
    }

    const mountNearModel = (
      nearModel: Record<string, unknown> | undefined,
      locale = 'fr-FR'
    ) => {
      const product: ProductDto = JSON.parse(
        JSON.stringify(
          setsToArrays(
            projectProductForPage(
              ProductDtoFromJSON({
                gtin: 4000000000001,
                base: { gtin: 4000000000001, nearModel },
              })
            )
          )
        )
      )
      return mount(ProductVigilanceSection, {
        props: { product },
        global: {
          plugins: [
            vuetify,
            createI18n<object, string>({
              legacy: false,
              locale: locale as 'fr-FR',
              messages: { 'fr-FR': frFR, 'en-US': enUS, 'de-AT': deAT },
            }),
          ],
          stubs: {
            ProductAttributeSourcingLabel,
            NuxtLink: {
              props: ['to'],
              template: '<a :href="to"><slot /></a>',
            },
          },
        },
      })
    }

    const CARD = '.product-vigilance__card--near-model'
    /** Lines of the card under its title, the link last. */
    const linesOf = (nearModel: Record<string, unknown>, locale?: string) =>
      mountNearModel(nearModel, locale)
        .findAll(`${CARD} .product-vigilance__card-description`)
        .map(line => line.text())
    const contradicted = (difference?: Record<string, unknown>) => ({
      ...OTHER_PAGE,
      confidence: 'CONTRADICTED',
      difference,
    })
    const LINK_LINE = 'Fiche du modèle proche\u00a0: Hisense WFQP801418VM'
    const CAPACITY = {
      kind: 'MEASURE',
      key: 'KILOGRAMS',
      name: 'Capacité',
      value: '7,5',
      otherValue: '8',
      unit: 'kg',
    }

    it.each([
      [
        'fr-FR',
        "Capacité\u00a0: 7,5\u00a0kg ici, 8\u00a0kg sur l'autre fiche (titres des marchands).",
      ],
      [
        'en-US',
        'Capacité: 7,5\u00a0kg here, 8\u00a0kg on the other page (merchant titles).',
      ],
      [
        'de-AT',
        'Capacité: 7,5\u00a0kg hier, 8\u00a0kg auf der anderen Produktseite (Händlertitel).',
      ],
    ])('gives the measure of both pages in %s', (locale, sentence) => {
      expect(linesOf(contradicted(CAPACITY), locale)[1]).toBe(sentence)
    })

    it.each([
      [
        'fr-FR',
        "Même modèle, autre couleur d'après les marchands.",
        "Couleur\u00a0: blanc ici, noir sur l'autre fiche (titres des marchands).",
      ],
      [
        'en-US',
        'Same model, another colour according to the merchants.',
        'Couleur: blanc here, noir on the other page (merchant titles).',
      ],
      [
        'de-AT',
        'Gleiches Modell, laut Händlern in einer anderen Farbe.',
        'Couleur: blanc hier, noir auf der anderen Produktseite (Händlertitel).',
      ],
    ])(
      'says that only the colour differs in %s',
      (locale, sentence, colors) => {
        expect(
          linesOf(
            contradicted({
              kind: 'MEASURE',
              key: 'COLOR',
              name: 'Couleur',
              value: 'blanc',
              otherValue: 'noir',
            }),
            locale
          ).slice(0, 2)
        ).toEqual([sentence, colors])
      }
    )

    // Another contradiction comes first in front-api: the notice does not say "same model".
    it.each([
      ['fr-FR', 'Modèle proche, mais différent.'],
      ['en-US', 'Similar model, but not the same.'],
      ['de-AT', 'Ähnliches, aber nicht dasselbe Modell.'],
    ])('keeps "different" for another difference in %s', (locale, sentence) => {
      expect(linesOf(contradicted(CAPACITY), locale)[0]).toBe(sentence)
    })

    it('links the other page by its name', () => {
      const link = mountNearModel(contradicted(CAPACITY)).find(`${CARD} a`)
      expect(link.attributes('href')).toBe(OTHER_PAGE.fullSlug)
      expect(link.text()).toBe(OTHER_PAGE.bestName)
    })

    it('gives the values of the energy label, with or without unit, as front-api writes them', () => {
      const label = { kind: 'LABEL', key: 'X' }
      expect(
        linesOf(
          contradicted({
            ...label,
            name: 'Classe énergétique',
            value: 'A',
            otherValue: 'C',
          })
        )
      ).toEqual([
        'Modèle proche, mais différent.',
        "Classe énergétique\u00a0: A ici, C sur l'autre fiche (étiquette énergie).",
        LINK_LINE,
      ])
      // "1.234" is a German thousand: it is never read as a number again.
      expect(
        linesOf(
          contradicted({
            ...label,
            name: 'Energieverbrauch',
            value: '1.234',
            otherValue: '980',
            unit: 'kWh',
          }),
          'de-AT'
        )[1]
      ).toContain('1.234\u00a0kWh hier, 980\u00a0kWh auf')
    })

    it('stays neutral on a bundle, with the merchant titles as plain text when they are there', () => {
      const bundle = { kind: 'TITLE', key: 'BUNDLE' }
      const [sentence, ...titles] = linesOf(
        contradicted({
          ...bundle,
          value: 'Four ACME X1 + <b>hotte</b>',
          otherValue: 'Four ACME X1',
        })
      )
      expect(sentence).toContain(
        'au moins une des deux fiches est un lot avec un autre appareil.'
      )
      expect(titles).toEqual([
        "Titre d'un marchand ici\u00a0: Four ACME X1 + <b>hotte</b>",
        "Sur l'autre fiche\u00a0: Four ACME X1",
        LINK_LINE,
      ])
      expect(linesOf(contradicted(bundle))).toEqual([sentence, LINK_LINE])
    })

    it('says that the team checked a correction', () => {
      expect(
        linesOf(contradicted({ kind: 'CORRECTION', key: 'SEPARATE' }))
      ).toEqual([
        'Vérifié par notre équipe\u00a0: le fabricant distingue ces deux références.',
        LINK_LINE,
      ])
    })

    it.each([
      ['no difference', undefined],
      ['an unknown kind', { ...CAPACITY, kind: 'COLOUR' }],
      ['an unknown correction', { kind: 'CORRECTION', key: 'OTHER' }],
      ['a missing value', { ...CAPACITY, otherValue: undefined }],
      ['a missing name', { ...CAPACITY, name: '' }],
    ])('compares nothing with %s', (_case, difference) => {
      expect(linesOf(contradicted(difference))).toEqual([
        'Modèle proche, mais différent.',
        LINK_LINE,
      ])
    })

    it('never compares a page without proof, even when a difference comes with it', () => {
      for (const difference of [undefined, CAPACITY]) {
        expect(
          linesOf({ ...OTHER_PAGE, confidence: 'UNPROVEN', difference })
        ).toEqual([
          "Nous n'avons pas pu vérifier qu'il s'agit du même appareil.",
          LINK_LINE,
        ])
      }
    })

    it('keeps a readable link when the other page has no name', () => {
      expect(
        linesOf({ ...OTHER_PAGE, confidence: 'UNPROVEN', bestName: '' }).at(-1)
      ).toBe('Voir la fiche du modèle proche')
    })

    it('shows no card without nearModel', () => {
      expect(mountNearModel(undefined).find(CARD).exists()).toBe(false)
    })
  })
})
