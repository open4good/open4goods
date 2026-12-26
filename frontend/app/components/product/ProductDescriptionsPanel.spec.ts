import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import ProductDescriptionsPanel from './ProductDescriptionsPanel.vue'
import type { ProductDto } from '~~/shared/api-client'

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      product: {
        hero: {
          description: {
            title: 'Description',
            showMore: 'Show more',
            showLess: 'Show less',
          },
        },
      },
    },
  },
})

const mountPanel = (descriptions: Record<string, string>) =>
  mountSuspended(ProductDescriptionsPanel, {
    props: {
      product: { datasources: { descriptions } } as unknown as ProductDto,
    },
    global: { plugins: [i18n] },
  })

const LONG_TEXT = 'Réfrigérateur combiné intégrable. '.repeat(12)

describe('ProductDescriptionsPanel', () => {
  it('truncates long merchant HTML to plain text, with no markup left', async () => {
    const wrapper = await mountPanel({
      'merchant.example': `<p><b>${LONG_TEXT}</b></p><<script>script>alert(1)</script>`,
    })

    const body = wrapper.get('.product-descriptions__body')
    expect(body.element.querySelector('script, b, p')).toBeNull()
    expect(body.text().endsWith('...')).toBe(true)
    expect(wrapper.html()).not.toContain('<script')
  })

  it('keeps the formatting of the full description but drops scripts and handlers', async () => {
    const wrapper = await mountPanel({
      'merchant.example': `<p onclick="alert(1)"><b>${LONG_TEXT}</b></p><script>alert(1)</script>`,
    })

    await wrapper
      .get('[data-test="product-descriptions-toggle"]')
      .trigger('click')

    const body = wrapper.get('.product-descriptions__body')
    expect(body.element.querySelector('b')).not.toBeNull()
    expect(body.element.querySelector('script')).toBeNull()
    expect(body.html()).not.toContain('onclick')
  })

  it('shows nothing without a description, as in the editions that are not in French', async () => {
    const wrapper = await mountPanel({})

    expect(wrapper.find('.product-descriptions__body').exists()).toBe(false)
    expect(wrapper.text()).toBe('')
  })

  it('shows a short description whole, without a toggle', async () => {
    const wrapper = await mountPanel({
      'merchant.example': '<p>Short text</p>',
    })

    expect(wrapper.get('.product-descriptions__body').text()).toBe('Short text')
    expect(
      wrapper.find('[data-test="product-descriptions-toggle"]').exists()
    ).toBe(false)
  })
})
