import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createSSRApp, h } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createI18n } from 'vue-i18n'
import ProductSourcesSection from './ProductSourcesSection.vue'
import type { ProductSourceDto } from '~~/shared/api-client'
import deAT from '~~/i18n/locales/de-AT.json'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      product: {
        sources: {
          title: 'Data sources',
          subtitle: 'Where the information comes from.',
          license: 'License: {license}',
          attributions: {
            producersViaDataGouv: 'Producteurs, via data.gouv.fr',
          },
          updatedAt: 'Updated on {date}',
          record: 'View the record',
          recordAriaLabel: 'View the record of the source {source}',
        },
      },
    },
  },
})

const mountSection = (sources: ProductSourceDto[] | null) =>
  mount(ProductSourcesSection, {
    props: { sources },
    global: { plugins: [i18n] },
  })

describe('ProductSourcesSection', () => {
  it('lists each source with its link, attribution and licence', () => {
    const wrapper = mountSection([
      {
        name: 'fr-indice-durabilite',
        portalUrl: 'https://www.data.gouv.fr/fr/datasets/indice/',
        license: 'Licence Ouverte 2.0',
        licenseUrl: 'https://www.etalab.gouv.fr/licence-ouverte-open-licence/',
        attribution: 'Producteurs, via data.gouv.fr',
      },
    ])

    expect(wrapper.find('h2').text()).toBe('Data sources')
    const item = wrapper.get('[data-testid="product-source"]')
    const name = item.get('a.product-sources__name')
    expect(name.text()).toBe('fr-indice-durabilite')
    expect(name.attributes('href')).toBe(
      'https://www.data.gouv.fr/fr/datasets/indice/'
    )
    expect(name.attributes('rel')).toBe('nofollow noopener noreferrer')
    expect(item.get('.product-sources__attribution').text()).toBe(
      'Producteurs, via data.gouv.fr'
    )
    const license = item.get('.product-sources__license')
    expect(license.text()).toBe('License: Licence Ouverte 2.0')
    expect(license.get('a').attributes('href')).toBe(
      'https://www.etalab.gouv.fr/licence-ouverte-open-licence/'
    )
  })

  it('shows the update date and the link of the record (GOU-3302)', () => {
    const wrapper = mountSection([
      {
        name: 'fr-indice-durabilite',
        license: 'Licence Ouverte 2.0',
        recordUrl: 'https://www.data.gouv.fr/fr/datasets/indice/#3600',
        sourceUpdatedAt: Date.UTC(2025, 10, 30, 23, 30),
        retrievedAt: Date.UTC(2025, 11, 1),
      },
    ])

    const item = wrapper.get('[data-testid="product-source"]')
    expect(item.get('.product-sources__name').text()).toBe(
      'fr-indice-durabilite'
    )
    expect(item.get('.product-sources__license').text()).toBe(
      'License: Licence Ouverte 2.0'
    )
    // UTC: the server render and the browser show the same day.
    expect(item.get('.product-sources__updated-at').text()).toBe(
      'Updated on 30 novembre 2025'
    )
    const link = item.get('a.product-sources__record-link')
    expect(link.text()).toBe('View the record')
    expect(link.attributes('href')).toBe(
      'https://www.data.gouv.fr/fr/datasets/indice/#3600'
    )
    expect(link.attributes('target')).toBe('_blank')
    expect(link.attributes('rel')).toBe('nofollow noopener noreferrer')
    expect(link.attributes('aria-label')).toBe(
      'View the record of the source fr-indice-durabilite'
    )
  })

  it('renders the record date and link on the server (SSR)', async () => {
    const app = createSSRApp({
      render: () =>
        h(ProductSourcesSection, {
          sources: [
            {
              name: 'fr-indice-durabilite',
              license: 'Licence Ouverte 2.0',
              recordUrl: 'https://www.data.gouv.fr/fr/datasets/indice/#3600',
              sourceUpdatedAt: Date.UTC(2025, 10, 30),
            },
          ],
        }),
    })
    app.use(i18n)

    const html = await renderToString(app)

    expect(html).toContain('Updated on 30 novembre 2025')
    expect(html).toContain(
      'href="https://www.data.gouv.fr/fr/datasets/indice/#3600"'
    )
    expect(html).toContain('View the record')
  })

  it('shows no record line without record', () => {
    const wrapper = mountSection([
      { name: 'fr-indice-durabilite', license: 'Licence Ouverte 2.0' },
    ])

    expect(wrapper.find('.product-sources__record').exists()).toBe(false)
  })

  it('lists only the sources declaring a licence or an attribution', () => {
    const wrapper = mountSection([
      {
        name: 'fr-indice-durabilite',
        portalUrl: 'https://www.data.gouv.fr/fr/datasets/indice/',
        license: 'Licence Ouverte 2.0',
      },
      { name: 'rakuten.com', portalUrl: 'https://www.rakuten.com/' },
      { name: 'open-prices', attribution: 'Open Food Facts contributors' },
    ])

    const items = wrapper.findAll('[data-testid="product-source"]')
    expect(
      items.map(item => item.find('.product-sources__name').text())
    ).toEqual(['fr-indice-durabilite', 'open-prices'])
    expect(items[0]!.get('a.product-sources__name').attributes('href')).toBe(
      'https://www.data.gouv.fr/fr/datasets/indice/'
    )
    expect(items[1]!.find('a').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('rakuten.com')
    expect(wrapper.find('a[href="https://www.rakuten.com/"]').exists()).toBe(
      false
    )
  })

  it('renders nothing when no source declares a licence or an attribution', () => {
    const wrapper = mountSection([
      {
        name: 'rakuten.com',
        portalUrl: 'https://www.rakuten.com/',
        license: '  ',
        attribution: null,
      },
      { name: 'icecat.biz' },
    ])

    expect(wrapper.find('section').exists()).toBe(false)
    expect(wrapper.find('h2').exists()).toBe(false)
    expect(wrapper.text()).toBe('')
  })

  it('renders nothing without sources', () => {
    expect(mountSection(null).find('section').exists()).toBe(false)
  })

  it('shows an unlinked licence when the source gives no licence URL', () => {
    const wrapper = mountSection([
      { name: 'eprel', license: 'CC BY 4.0', licenseUrl: null },
    ])

    const license = wrapper.get('.product-sources__license')
    expect(license.text()).toBe('License: CC BY 4.0')
    expect(license.find('a').exists()).toBe(false)
  })
})

describe('ProductSourcesSection brand site (GOU-5535)', () => {
  const mountIn = (locale: string, source: Partial<ProductSourceDto>) =>
    mount(ProductSourcesSection, {
      props: { sources: [{ name: 'manufacturer', ...source }] },
      global: {
        plugins: [
          createI18n<object, string>({
            legacy: false,
            locale: locale as 'fr-FR',
            messages: { 'de-AT': deAT, 'en-US': enUS, 'fr-FR': frFR },
          }),
        ],
      },
    })

  it.each([
    ['fr-FR', 'Site de Smeg'],
    ['en-US', 'Smeg website'],
    ['de-AT', 'Website von Smeg'],
  ])('names the brand and links its page in %s', (locale, label) => {
    const wrapper = mountIn(locale, {
      attribution: 'Smeg',
      recordUrl: 'https://www.smeg.com/fr/produits/FAB32LRD6',
      retrievedAt: Date.UTC(2026, 11, 29),
    })

    const item = wrapper.get('[data-testid="product-source"]')
    expect(item.text()).toBe(label)
    const links = item.findAll('a')
    expect(links).toHaveLength(1)
    expect(links[0]!.attributes('href')).toBe(
      'https://www.smeg.com/fr/produits/FAB32LRD6'
    )
    expect(links[0]!.attributes('rel')).toBe('nofollow noopener noreferrer')
  })

  it('is not listed without a record', () => {
    expect(mountIn('fr-FR', {}).find('section').exists()).toBe(false)
  })
})

describe('ProductSourcesSection attribution per edition (GOU-5360)', () => {
  // Text served by front-api, from the configuration of the source.
  const SERVED = 'Données des producteurs, consolidées par data.gouv.fr'
  const attributions = (
    locale: 'fr-FR' | 'de-AT' | 'fr-BE',
    sources: ProductSourceDto[]
  ) =>
    mount(ProductSourcesSection, {
      props: { sources },
      global: {
        plugins: [
          createI18n<object, string>({
            legacy: false,
            locale,
            messages: { 'de-AT': deAT, 'fr-FR': frFR },
          }),
        ],
      },
    })
      .findAll('.product-sources__attribution')
      .map(item => item.text())

  const sources: ProductSourceDto[] = [
    { name: 'fr-indice-durabilite', attribution: SERVED },
    { name: 'fr-indice-reparabilite', attribution: SERVED },
    { name: 'tco-certified', attribution: 'TCO Certified, TCO Development' },
  ]

  it('is in German in de-AT, and as served for an unknown source', () => {
    expect(attributions('de-AT', sources)).toEqual([
      'Daten der Hersteller, zusammengeführt von data.gouv.fr',
      'Daten der Hersteller, zusammengeführt von data.gouv.fr',
      'TCO Certified, TCO Development',
    ])
  })

  it('does not change in fr-FR', () => {
    expect(attributions('fr-FR', sources)).toEqual([
      SERVED,
      SERVED,
      'TCO Certified, TCO Development',
    ])
  })

  it('invents no attribution when the source states none', () => {
    expect(
      attributions('de-AT', [
        { name: 'fr-indice-durabilite', license: 'Licence Ouverte 2.0' },
      ])
    ).toEqual([])
  })
})
