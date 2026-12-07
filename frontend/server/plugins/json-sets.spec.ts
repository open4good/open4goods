// @vitest-environment node
// The product route over a real H3 app (GOU-3824): the Sets of the generated
// client reach the JSON body, and so the JSON-LD, as arrays.
import { createApp, createRouter, toWebHandler } from 'h3'
import type { App } from 'h3'
import { beforeAll, describe, expect, it, vi } from 'vitest'

import { ProductDtoFromJSON } from '~~/shared/api-client'
import { buildProductJsonLdGraph } from '~/utils/product-jsonld'
import type { ProductJsonLdInput } from '~/utils/product-jsonld'

const getProductByGtin = vi.hoisted(() => vi.fn())
vi.mock('~~/shared/api-client/services/products.services', () => ({
  useProductService: () => ({ getProductByGtin }),
}))

type BeforeResponseHook = (event: unknown, response: { body?: unknown }) => void

let beforeResponse: BeforeResponseHook

const productApp = async (options: Parameters<typeof createApp>[0] = {}) => {
  const productRoute = (await import('../api/products/[gtin]')).default
  const app: App = createApp(options)
  app.use(createRouter().get('/api/products/:gtin', productRoute))
  const handler = toWebHandler(app)
  return async (path: string) => {
    const response = await handler(
      new Request(`http://localhost${path}`, {
        headers: { host: 'nudger.fr' },
      })
    )
    return response.json()
  }
}

beforeAll(async () => {
  vi.stubGlobal('defineNitroPlugin', (plugin: unknown) => plugin)
  const plugin = (await import('./json-sets')).default as unknown as (
    nitroApp: unknown
  ) => void
  plugin({
    hooks: {
      hook: (name: string, fn: BeforeResponseHook) => {
        if (name === 'beforeResponse') {
          beforeResponse = fn
        }
      },
    },
  })

  getProductByGtin.mockImplementation(async () =>
    ProductDtoFromJSON({
      gtin: 8718863041000,
      slug: 'philips-55oled806',
      identity: { brand: 'PHILIPS', model: '55OLED806' },
      base: {
        externalIds: { mpn: ['55OLED806/12'], sku: ['SKU-806'] },
        excludedCauses: ['MISSING_BRAND'],
      },
      offers: {
        offersCount: 1,
        offersByCondition: {
          NEW: [
            {
              url: '/offer/1',
              price: 599,
              currency: 'EUR',
              condition: 'NEW',
              datasourceName: 'Shop',
            },
          ],
        },
      },
      attributes: {
        indexedAttributes: {
          weight: {
            name: 'WEIGHT',
            value: '17 kg',
            sourcing: {
              bestValue: '17 kg',
              sources: [{ datasourceName: 'icecat.biz', value: '17 kg' }],
            },
          },
        },
      },
    })
  )
})

const productJsonLd = (product: ProductJsonLdInput['product']) => {
  const graph = buildProductJsonLdGraph({
    product,
    productTitle: 'Philips 55OLED806',
    canonicalUrl: 'https://nudger.fr/televiseurs/8718863041000',
    locale: 'fr-FR',
    breadcrumbs: [],
    site: { url: 'https://nudger.fr', name: 'Nudger' },
  } as unknown as ProductJsonLdInput)
  return (
    graph?.['@graph'] as unknown as Array<{
      '@type': string
      mpn?: string
      sku?: string
    }>
  ).find(node => node['@type'] === 'Product')
}

describe('json-sets plugin on /api/products/{gtin}', () => {
  it('sends the Sets of the product as non-empty arrays', async () => {
    const fetchJson = await productApp({
      onBeforeResponse: (event, response) => beforeResponse(event, response),
    })

    const product = await fetchJson('/api/products/8718863041000')

    expect(product.base.externalIds).toEqual({
      mpn: ['55OLED806/12'],
      sku: ['SKU-806'],
    })
    expect(product.base.excludedCauses).toEqual(['MISSING_BRAND'])
    expect(
      product.attributes.indexedAttributes.weight.sourcing.sources
    ).toEqual([{ datasourceName: 'icecat.biz', value: '17 kg' }])
    expect(productJsonLd(product)).toMatchObject({
      mpn: '55OLED806/12',
      sku: 'SKU-806',
    })
  })

  it('loses them without the plugin (the GOU-3822 defect)', async () => {
    const fetchJson = await productApp()

    const product = await fetchJson('/api/products/8718863041000')

    expect(product.base.externalIds).toEqual({ mpn: {}, sku: {} })
    expect(productJsonLd(product)?.mpn).toBeUndefined()
  })
})
