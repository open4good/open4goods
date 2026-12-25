import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import { defineComponent, h, ref } from 'vue'
import type { ProductDto } from '~~/shared/api-client'
import frFR from '~~/i18n/locales/fr-FR.json'

import { useBestOfferLink } from './useBestOfferLink'

const mountLabel = (offers: Record<string, unknown>) =>
  mountSuspended(
    defineComponent({
      setup() {
        const { conditionLabel } = useBestOfferLink(
          ref({ offers } as unknown as ProductDto)
        )
        return () => h('p', conditionLabel.value ?? 'none')
      },
    }),
    {
      global: {
        plugins: [
          createI18n<object, string>({
            legacy: false,
            locale: 'fr-FR',
            messages: { 'fr-FR': { product: frFR.product } as never },
          }),
        ],
      },
    }
  )

describe('useBestOfferLink condition label (GOU-4579)', () => {
  it.each([
    ['OCCASION', 'Occasion'],
    ['REFURBISHED', 'Reconditionné'],
  ])('names the state of a %s offer', async (condition, label) => {
    const wrapper = await mountLabel({
      bestOccasionOffer: { price: 300, condition },
      bestNewOffer: { price: 500, condition: 'NEW' },
    })

    expect(wrapper.text()).toBe(label)
  })

  it('names nothing for a new offer', async () => {
    const wrapper = await mountLabel({
      bestNewOffer: { price: 500, condition: 'NEW' },
    })

    expect(wrapper.text()).toBe('none')
  })
})
