import { describe, expect, it } from 'vitest'
import { renderToString } from 'vue/server-renderer'
import { createSSRApp, h } from 'vue'
import { createI18n } from 'vue-i18n'
import type { ProductFactualSummaryDto } from '~~/shared/api-client'

import ProductFactualSummary from './ProductFactualSummary.vue'

const i18n = createI18n({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': { product: { hero: { description: { title: 'Description' } } } },
  },
})

const render = (summary: ProductFactualSummaryDto | null) =>
  renderToString(
    createSSRApp({
      render: () => h(ProductFactualSummary, { summary }),
    }).use(i18n)
  )

describe('ProductFactualSummary', () => {
  it('renders the summary in the titled card, in the server HTML', async () => {
    const html = await render({
      text: 'Avec un ImpactScore de 13,3/20, ce téléviseur se classe 707e.',
      factsCount: 5,
      templateVersion: 'fs-3f9a1c2e',
    })

    expect(html).toMatch(/<h2[^>]*>Description<\/h2>/)
    expect(html).toContain('<p')
    expect(html).toContain('class="product-factual-summary')
    expect(html).toContain('data-template-version="fs-3f9a1c2e"')
    expect(html).toContain(
      'Avec un ImpactScore de 13,3/20, ce téléviseur se classe 707e.'
    )
  })

  it('renders nothing without summary', async () => {
    expect(await render(null)).not.toMatch(/<(section|h2|p)\b/)
    expect(await render({ text: '  ' })).not.toMatch(/<(section|h2|p)\b/)
  })
})
