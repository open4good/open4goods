import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'

const runtimeConfig = vi.hoisted(() => ({
  public: { hcaptchaSiteKey: 'key' },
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
  it('uses the v1 dark theme', async () => {
    const { wrapper, classes } = await heroCardClasses()

    expect(classes).toContain('v-theme--dark-v1')
    expect(wrapper.find('header').findAll('.v-theme--dark')).toHaveLength(0)
  })
})
