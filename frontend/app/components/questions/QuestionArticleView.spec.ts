import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'

import frFR from '../../../i18n/locales/fr-FR.json'
import type { QuestionArticle } from '~~/shared/utils/question-article'

const messages = (frFR as unknown as { questions: Record<string, unknown> })
  .questions as Record<string, Record<string, string>>

const translate = (key: string, params?: Record<string, unknown>) => {
  const [, group, name] = key.split('.')
  const message = (group && name && messages[group]?.[name]) || key
  return params?.date ? message.replace('{date}', String(params.date)) : message
}

mockNuxtImport('useI18n', () => () => ({
  t: translate,
  locale: { value: 'fr-FR' },
}))

const NuxtLinkStub = defineComponent({
  name: 'NuxtLink',
  props: { to: { type: String, default: '' } },
  setup(props, { slots }) {
    return () => h('a', { href: props.to }, slots.default?.())
  },
})
const ProductCardEmbedStub = defineComponent({
  name: 'ProductCardEmbed',
  props: { gtin: { type: String, default: '' } },
  setup(props) {
    return () => h('div', { class: 'widget', 'data-gtin': props.gtin })
  },
})

const article: QuestionArticle = {
  title: 'Titre',
  situation: 'Situation <b>x</b>',
  leadAnswer: 'La réponse en tête.',
  sections: [
    { heading: 'Capacité', paragraphs: ['<img src=x onerror=alert(1)>'] },
  ],
  figures: [],
  gtins: ['1234567890123', '98765432'],
  links: [{ label: 'Lave-linge', path: '/lave-linge' }],
  sources: [{ title: 'ADEME', url: 'https://www.ademe.fr/x' }],
}

const mountView = async () => {
  const component = (await import('./QuestionArticleView.vue')).default
  return mountSuspended(component, {
    props: { article, publishedAt: Date.UTC(2026, 10, 28) },
    global: {
      stubs: { NuxtLink: NuxtLinkStub, ProductCardEmbed: ProductCardEmbedStub },
    },
  })
}

describe('QuestionArticleView', () => {
  it('puts the lead answer first, then the AI notice with the validation date', async () => {
    const wrapper = await mountView()
    const html = wrapper.html()
    expect(html.indexOf('La réponse en tête.')).toBeLessThan(
      html.indexOf('Capacité')
    )
    const notice = wrapper.find('[data-test="question-notice"]')
    expect(notice.text()).toContain(
      "Réponse rédigée avec l'aide d'une IA, vérifiée et validée par l'équipe Nudger."
    )
    expect(notice.find('time').attributes('datetime')).toBe('2026-11-28')
    expect(notice.find('a').attributes('href')).toBe('/impact-score')
  })

  it('renders no raw HTML', async () => {
    const wrapper = await mountView()
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.find('b').exists()).toBe(false)
    expect(wrapper.text()).toContain('<img src=x onerror=alert(1)>')
  })

  it('lists sources with rel nofollow', async () => {
    const wrapper = await mountView()
    const link = wrapper.find('[data-test="question-sources"] a')
    expect(link.attributes('rel')).toContain('nofollow')
    expect(link.attributes('href')).toBe('https://www.ademe.fr/x')
  })

  it('builds one product widget per GTIN', async () => {
    const wrapper = await mountView()
    const gtins = wrapper.findAll('.widget').map(w => w.attributes('data-gtin'))
    expect(gtins).toEqual(['1234567890123', '98765432'])
  })
})
