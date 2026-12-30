import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import deAT from '~~/i18n/locales/de-AT.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import ContactFormCard from './ContactFormCard.vue'

describe('ContactFormCard', () => {
  it.each([
    [
      'de-AT',
      'Ihre Daten werden nur zur Beantwortung Ihrer Nachricht verwendet. Mehr dazu in der Datenschutzerklärung.',
    ],
    [
      'fr-FR',
      'Vos coordonnées ne sont utilisées que pour répondre à votre message et ne sont jamais partagées.',
    ],
  ] as const)('says in %s how the data are used', (locale, sentence) => {
    const wrapper = mount(ContactFormCard, {
      props: {
        submitting: false,
        success: false,
        errorMessage: null,
        siteKey: '',
      },
      global: {
        plugins: [
          createVuetify({ components }),
          createI18n<object, string>({
            legacy: false,
            locale,
            messages: { 'fr-FR': frFR, 'de-AT': deAT },
          }),
        ],
      },
    })

    expect(wrapper.get('.contact-form__privacy').text()).toBe(sentence)
  })
})
