import { describe, expect, it } from 'vitest'
import { renderToString } from 'vue/server-renderer'
import { createSSRApp, h } from 'vue'
import { createI18n } from 'vue-i18n'

import ProductAlternativeGtins from './ProductAlternativeGtins.vue'

const render = (gtins: readonly string[] | null) => {
  const app = createSSRApp({
    render: () => h(ProductAlternativeGtins, { gtins }),
  })
  app.use(
    createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: {
        'fr-FR': {
          product: {
            alternativeGtins: { label: 'Aussi référencé sous : {gtins}' },
          },
        },
      },
    })
  )
  return renderToString(app)
}

describe('ProductAlternativeGtins', () => {
  it('lists the other GTINs in the server HTML', async () => {
    const html = await render(['3666749000000', ' 8806094000000 '])

    expect(html).toContain('<p')
    expect(html).toContain(
      'Aussi référencé sous : 3666749000000, 8806094000000'
    )
  })

  it('renders nothing without GTIN', async () => {
    expect(await render([])).not.toContain('<p')
    expect(await render(null)).not.toContain('<p')
    expect(await render(['  '])).not.toContain('<p')
  })
})
