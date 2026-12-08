import { mockNuxtImport, mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import type { ProductCardDto } from '~~/shared/api-client'
import frFR from '../../../i18n/locales/fr-FR.json'
import type { HeroAlternative } from '~/composables/useHeroAlternative'
import ProductHeroAlternative from './ProductHeroAlternative.vue'

const runtimeConfig = vi.hoisted(() => ({
  public: { designV1Enabled: false as boolean },
}))

mockNuxtImport('useRuntimeConfig', () => () => runtimeConfig)

vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({ trackEvent: vi.fn() }),
}))

vi.mock('~/components/shared/ui/ImpactScore.vue', async () => {
  const { defineComponent, h } = await import('vue')
  return {
    default: defineComponent({
      name: 'ImpactScoreStub',
      setup: () => () => h('div', { class: 'impact-score-stub' }),
    }),
  }
})

const i18n = createI18n({
  legacy: false,
  locale: 'fr-FR',
  messages: { 'fr-FR': frFR },
})

// Normalises the narrow no-break spaces of the French number format.
const plain = (text: string) => text.replace(/[\u00a0\u202f]/g, ' ')

// Product of the page: hero opens on its used offer (314.99), new 699.99.
const alternative: HeroAlternative = {
  product: {
    gtin: '8003437056062',
    fullSlug: '/lave-vaisselles/8003437056062-whirlpool-wio-3o540-pelg',
    identity: { brand: 'WHIRLPOOL', model: 'WIO 3O540 PELG' },
    offers: { bestNewOffer: { price: 549.99, currency: 'EUR' } },
  } as unknown as ProductCardDto,
  score: 14.2,
  scoreGain: 1.3,
  newPrice: 549.99,
  saving: 150,
}

const mountAlternative = () =>
  mountSuspended(ProductHeroAlternative, {
    props: { alternative, referenceGtin: '7333394145372' },
    global: { plugins: [i18n] },
  })

describe('ProductHeroAlternative', () => {
  afterEach(() => {
    runtimeConfig.public.designV1Enabled = false
  })

  it('names the new price as the reference of the saving (GOU-3462)', async () => {
    const wrapper = await mountAlternative()

    const saving = plain(
      wrapper.find('.product-hero-alternative__saving').text()
    )
    expect(saving).toBe('150,00 € de moins que le neuf')
  })

  it('keeps the secondary outlined link while designV1Enabled is off', async () => {
    const link = (await mountAlternative()).find(
      '.product-hero-alternative__link'
    )

    expect(link.classes()).toContain('text-secondary')
  })

  it('takes action-secondary under designV1Enabled (GOU-3968)', async () => {
    runtimeConfig.public.designV1Enabled = true
    const link = (await mountAlternative()).find(
      '.product-hero-alternative__link'
    )

    expect(link.classes()).toContain('text-action-secondary')
    expect(link.classes()).not.toContain('text-secondary')
  })
})
