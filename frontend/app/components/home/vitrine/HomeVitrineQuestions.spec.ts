import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import frFR from '../../../../i18n/locales/fr-FR.json'
import HomeVitrineQuestions from './HomeVitrineQuestions.vue'

const props = {
  searchQuery: 'four',
  categoriesLandingUrl: '/categories',
  minSuggestionQueryLength: 2,
  items: [
    { blocId: '1', question: 'Une question ?', answer: 'Une réponse.' },
    {
      blocId: '2',
      question: 'Quelle note ?',
      answer: 'Des critères.',
      isImpactScore: true,
      ctaLabel: 'En savoir plus',
      ctaAria: "Ouvrir la page de l'Impact Score",
    },
    { blocId: '3', question: 'Autre ?', answer: '', isContact: true },
  ],
}

const mountSection = () =>
  mountSuspended(HomeVitrineQuestions, { props, attachTo: document.body })

afterEach(() => {
  document.body.innerHTML = ''
})

describe('HomeVitrineQuestions (GOU-5948)', () => {
  it('renders every answer, folded, under one title level', async () => {
    const wrapper = await mountSection()

    expect(wrapper.findAll('h2').map(title => title.text())).toEqual([
      frFR.home.faq.vitrineTitle,
      frFR.home.cta.title,
    ])
    const questions = wrapper.findAll('details')
    expect(questions.map(item => item.find('summary h3').text())).toEqual(
      props.items.map(({ question }) => question)
    )
    expect(questions.every(item => !('open' in item.attributes()))).toBe(true)
    expect(questions[0]!.find('p').text()).toBe('Une réponse.')
    expect(questions[1]!.find('p a').attributes()).toMatchObject({
      href: '/impact-score',
      'aria-label': "Ouvrir la page de l'Impact Score",
    })
    expect(questions[2]!.find('form textarea').exists()).toBe(true)
  })

  // jsdom does not reproduce the click that VField cancels (GOU-4146): the test checks that it stops at the button.
  it('searches from the button and from the keyboard', async () => {
    const wrapper = await mountSection()
    await flushPromises()
    const fieldClick = vi.fn()
    const field = wrapper.get('.vitrine-questions__form .v-field')
    field.element.addEventListener('click', fieldClick)

    const button = wrapper.get('button.vitrine-questions__submit')
    expect(button.attributes('type')).toBe('submit')
    await button.trigger('click')
    expect(fieldClick).not.toHaveBeenCalled()
    expect(wrapper.emitted('submit')).toHaveLength(1)

    const suggest = wrapper.getComponent({ name: 'SearchSuggestField' })
    suggest.vm.$emit('submit')
    suggest.vm.$emit('update:modelValue', 'cave')
    const category = { title: 'Fours' }
    suggest.vm.$emit('select-category', category)
    suggest.vm.$emit('select-product', { gtin: '1' })
    expect(wrapper.emitted('submit')).toHaveLength(2)
    expect(wrapper.emitted('update:searchQuery')).toEqual([['cave']])
    expect(wrapper.emitted('select-category')).toEqual([[category]])
    expect(wrapper.emitted('select-product')).toEqual([[{ gtin: '1' }]])
  })

  it('keeps the settings of the search of the former page and the link to the categories', async () => {
    const wrapper = await mountSection()

    expect(
      wrapper.getComponent({ name: 'SearchSuggestField' }).props()
    ).toMatchObject({
      modelValue: 'four',
      label: frFR.home.hero.search.label,
      placeholder: frFR.home.hero.search.placeholders,
      minChars: 2,
      enableScan: true,
      scanMobile: true,
      scanDesktop: false,
      scanSearchMobile: false,
      enableVoice: true,
      voiceMobile: true,
      voiceDesktop: true,
    })
    const categories = wrapper.get('a.vitrine-questions__categories')
    // The router link of the test app writes no `href`.
    expect(
      wrapper
        .findAllComponents({ name: 'VBtn' })
        .find(button => button.element === categories.element)!
        .props('to')
    ).toBe('/categories')
    expect(categories.text()).toBe(frFR.home.cta.browseTaxonomy)
  })

  it('shows the cooler as a decoration', async () => {
    const wrapper = await mountSection()

    expect(
      wrapper.get('img.vitrine-questions__cooler').attributes()
    ).toMatchObject({ alt: '', loading: 'lazy', width: '359', height: '480' })
  })
})
