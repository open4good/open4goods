import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'

const runtimeConfig = vi.hoisted(() => ({
  public: { hcaptchaSiteKey: 'key', designV1Enabled: false as boolean },
}))

mockNuxtImport('useRuntimeConfig', () => () => runtimeConfig)
mockNuxtImport('useRoute', () => () => ({ query: {}, path: '/contact' }))
mockNuxtImport('useRequestURL', () => () => new URL('https://nudger.test/'))
mockNuxtImport('useSeoMeta', () => vi.fn())
mockNuxtImport('useHead', () => vi.fn())

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
    te: () => false,
    locale: { value: 'fr-FR' },
  }),
}))

const PageHeaderStub = defineComponent({
  name: 'PageHeaderStub',
  setup(_props, { slots }) {
    return () =>
      h('header', [slots.description?.(), slots.media?.(), slots.default?.()])
  },
})

const mountContactPage = async () => {
  const { default: ContactPage } = await import('./index.vue')
  return mountSuspended(ContactPage, {
    global: {
      stubs: {
        PageHeader: PageHeaderStub,
        ContactFormCard: true,
      },
    },
  })
}

const heroCardClasses = async () => {
  const wrapper = await mountContactPage()
  const card = wrapper.find('[aria-labelledby="contact-hero-card-heading"]')
  expect(card.exists()).toBe(true)
  return { wrapper, classes: card.classes() }
}

describe('contact page hero card theme', () => {
  afterEach(() => {
    runtimeConfig.public.designV1Enabled = false
  })

  it('keeps the legacy dark theme when the DA v1 flag is off', async () => {
    const { classes } = await heroCardClasses()

    expect(classes).toContain('v-theme--dark')
    expect(classes).not.toContain('v-theme--dark-v1')
  })

  it('uses the v1 dark theme when the DA v1 flag is on', async () => {
    runtimeConfig.public.designV1Enabled = true

    const { wrapper, classes } = await heroCardClasses()

    expect(classes).toContain('v-theme--dark-v1')
    expect(wrapper.find('header').findAll('.v-theme--dark')).toHaveLength(0)
  })
})
