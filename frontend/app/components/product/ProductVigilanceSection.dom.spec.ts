import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import type { ProductDto } from '~~/shared/api-client'
import { projectProductForPage } from '~~/server/utils/product-page-projection'
import tvFixture from '~~/tests/ci/fixtures/product-tv.json'
import deAT from '~~/i18n/locales/de-AT.json'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import ProductVigilanceSection from './ProductVigilanceSection.vue'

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
        quality: {
          title: 'Qualité des données',
          description: 'Score: {score}, Moyenne: {avg}',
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
        onMarketEndDate: pastDate,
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
    const wrapper = await mountComponent({ onMarketEndDate: futureDate })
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
    expect(wrapper.text()).toContain('1')
    expect(wrapper.text()).toContain('offres')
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

  it('renders HTML in data quality description', async () => {
    const i18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: {
        'fr-FR': {
          product: {
            vigilance: {
              quality: {
                description: 'Score: <strong>{score}</strong>/20',
              },
            },
          },
        },
      },
    })

    const wrapper = mount(ProductVigilanceSection, {
      props: {
        product: {
          scores: {
            scores: {
              DATA_QUALITY: {
                value: 2, // 2 * 4 = 8.0
                relativ: { avg: 4 }, // 4 * 4 = 16.0
              },
            },
          },
        },
      },
      global: {
        plugins: [vuetify, i18n],
        stubs: {
          ProductAttributeSourcingLabel,
        },
      },
    })

    const description = wrapper.find(
      '.product-vigilance__card--quality .product-vigilance__card-description'
    )
    expect(description.html()).toContain('<strong>8,0</strong>')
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
          product: projectProductForPage(body),
          onMarketEndDate: soldUntil,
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
})
