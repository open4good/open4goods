import { describe, expect, it } from 'vitest'
import { renderToString } from 'vue/server-renderer'
import { createSSRApp, h } from 'vue'
import type { ProductFactualSummaryDto } from '~~/shared/api-client'

import ProductFactualSummary from './ProductFactualSummary.vue'

const render = (summary: ProductFactualSummaryDto | null) =>
  renderToString(
    createSSRApp({
      render: () => h(ProductFactualSummary, { summary }),
    })
  )

describe('ProductFactualSummary', () => {
  it('renders the summary as a paragraph in the server HTML', async () => {
    const html = await render({
      text: 'Avec un ImpactScore de 13,3/20, ce téléviseur se classe 707e.',
      factsCount: 5,
      templateVersion: 'fs-3f9a1c2e',
    })

    expect(html).toContain('<p')
    expect(html).toContain('class="product-factual-summary')
    expect(html).toContain('data-template-version="fs-3f9a1c2e"')
    expect(html).toContain(
      'Avec un ImpactScore de 13,3/20, ce téléviseur se classe 707e.'
    )
  })

  it('renders nothing without summary', async () => {
    expect(await render(null)).not.toContain('<p')
    expect(await render({ text: '  ' })).not.toContain('<p')
  })
})
