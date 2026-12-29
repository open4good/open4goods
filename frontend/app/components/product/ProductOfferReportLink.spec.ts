import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import frFR from '~~/i18n/locales/fr-FR.json'
import ProductOfferReportLink from './ProductOfferReportLink.vue'

type Props = InstanceType<typeof ProductOfferReportLink>['$props']

const contactQuery = async (props: Props) => {
  const wrapper = await mountSuspended(ProductOfferReportLink, {
    props,
    global: {
      plugins: [
        createI18n<object, string>({
          legacy: false,
          locale: 'fr-FR',
          messages: { 'fr-FR': frFR },
        }),
      ],
    },
  })
  const url = new URL(wrapper.get('a').attributes('href')!, 'https://nudger.fr')
  wrapper.unmount()

  expect(url.pathname).toBe('/contact')
  return {
    subject: url.searchParams.get('subject'),
    message: url.searchParams.get('message'),
  }
}

describe('ProductOfferReportLink', () => {
  it.each([
    ['a number', 195951411262, '0195951411262'],
    ['a string', '195951411262', '0195951411262'],
    ['a complete GTIN', '0195951411262', '0195951411262'],
    // Wrong check digit: no normalised form, the raw value stays.
    ['an unrecognised GTIN', '195951411263', '195951411263'],
    ['no GTIN', null, ''],
  ])(
    'names the product of the offer from %s (GOU-5633)',
    async (_, gtin, expected) => {
      expect(await contactQuery({ gtin, merchant: 'darty.com' })).toEqual({
        subject: `Erreur sur une offre : ${expected} chez darty.com`,
        message:
          `Produit (GTIN) : ${expected}\nMarchand : darty.com\n\n` +
          'Erreur constatée (prix, disponibilité, livraison) :',
      })
    }
  )

  it('keeps the link of the product page unchanged', async () => {
    const url = 'https://nudger.fr/smartphones/0195951411262-smartphone-apple'
    expect(
      await contactQuery({
        gtin: '0195951411262',
        sheet: { name: 'Smartphone Apple', url },
      })
    ).toEqual({
      subject: 'Erreur sur une fiche : 0195951411262',
      message:
        `Produit : Smartphone Apple\nGTIN : 0195951411262\nFiche : ${url}\n\n` +
        'Donnée fausse et valeur correcte, si vous la connaissez :',
    })
  })
})
