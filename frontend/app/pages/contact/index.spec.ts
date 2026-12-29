import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'

const runtimeConfig = vi.hoisted(() => ({
  public: { hcaptchaSiteKey: 'key' },
}))

mockNuxtImport('useRuntimeConfig', original => () => {
  const config = original()
  return { ...config, public: { ...config.public, ...runtimeConfig.public } }
})
const route = vi.hoisted(() => ({
  query: {} as Record<string, string>,
  path: '/contact',
}))
mockNuxtImport('useRoute', () => () => route)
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

// Renders every slot the page could pass, so a slot coming back shows up in the markup.
const PageHeaderStub = defineComponent({
  name: 'PageHeaderStub',
  props: { title: { type: String, default: '' } },
  setup(props, { slots }) {
    return () =>
      h('header', [
        h('h1', props.title),
        slots.description?.(),
        slots.media?.(),
        slots.default?.(),
      ])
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

describe('contact page', () => {
  // The form is the only way in: no direct email line between banner and form.
  it('renders the banner and the form only', async () => {
    const wrapper = await mountContactPage()
    const sections = Array.from(
      (wrapper.element as HTMLElement).children,
      element => element.tagName.toLowerCase()
    )

    expect(sections).toEqual(['header', 'contact-form-card-stub'])
    expect(wrapper.find('a[href^="mailto:"]').exists()).toBe(false)
  })

  // The DA v1 banner takes a title and a two-line intro, no list nor card
  // (docs/design/bandeau-en-tete.md).
  it('passes no description or media slot to the page banner', async () => {
    const wrapper = await mountContactPage()
    const header = wrapper.find('header')

    expect(header.find('h1').text()).toBe('contact.hero.title')
    expect(header.findAll('ul')).toHaveLength(0)
    expect(header.findAll('.v-card')).toHaveLength(0)
  })

  // The report links of the product page rely on it (GOU-5032, GOU-5600).
  it('gives the subject and the message of the address to the form', async () => {
    const subject = 'Erreur sur une fiche : 6978965500146'
    const message = `Produit : Télé "Été" & Co #1 +50 % l'écran\nGTIN : 6978965500146`
    route.query = { subject, message: `${message}${'x'.repeat(1200)}` }
    const wrapper = await mountContactPage()
    route.query = {}

    const form = wrapper.getComponent({ name: 'ContactFormCard' })
    expect(form.props('initialSubject')).toBe(subject)
    const prefilled = form.props('initialMessage') as string
    expect(prefilled.startsWith(message)).toBe(true)
    expect(prefilled).toHaveLength(1200)
  })
})
