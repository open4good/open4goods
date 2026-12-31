import { describe, it, expect } from 'vitest'
import { buildProductJsonLdGraph } from './product-jsonld'
import type { ProductJsonLdInput } from './product-jsonld'

describe('product-jsonld', () => {
  const mockProduct = {
    gtin: 1234567890123,
    slug: 'test-product',
    names: { seoName: 'Test Product' },
    offers: {
      offersCount: 1,
      offersByCondition: {
        NEW: [
          {
            url: '/offer/1',
            price: 100,
            currency: 'EUR',
            condition: 'NEW',
            datasourceName: 'Shop',
            quantityInStock: 5,
            timeStamp: Date.UTC(2026, 0, 1),
          },
        ],
      },
    },
    scores: {
      ecoscore: {
        absolute: { value: 15 },
      },
    },
  } as unknown as Record<string, unknown>

  const mockInput = {
    product: mockProduct,
    productTitle: 'Test Product Title',
    canonicalUrl: 'https://nudger.fr/product/123',
    locale: 'fr-FR',
    breadcrumbs: [
      { title: 'Home', link: '/' },
      { title: 'Category', link: '/category' },
    ],
    site: {
      url: 'https://nudger.fr',
      name: 'Nudger',
    },
    punchline: 'Best product ever',
    impactScore: 18.5,
  }

  interface TestProductNode {
    '@type': string
    description?: string
    width?: { '@type': string; value: number; unitCode: string }
    height?: { '@type': string; value: number; unitCode: string }
    depth?: { '@type': string; value: number; unitCode: string }
    offers: {
      offers: {
        url: string
        priceValidUntil: string
        itemCondition: string
      }[]
      offerCount: number
    }
    additionalProperty?: Array<{ name: string; value?: string | number }>
  }

  it('generates valid JSON-LD graph with absolute URLs', () => {
    const graph = buildProductJsonLdGraph(
      mockInput as unknown as ProductJsonLdInput
    )
    expect(graph).toBeDefined()
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    expect(productNode).toBeDefined()
    expect(productNode!.offers.offers[0]?.url).toBe('https://nudger.fr/offer/1')
  })

  it('publishes only a plausible mpn (GOU-3843)', () => {
    const productNode = (mpn: string[]) => {
      const graph = buildProductJsonLdGraph({
        ...(mockInput as unknown as ProductJsonLdInput),
        product: {
          ...mockProduct,
          base: { externalIds: { mpn } },
          identity: { model: '65RP630KX7' },
        } as unknown as ProductJsonLdInput['product'],
      })
      return (
        graph?.['@graph'] as unknown as Array<Record<string, unknown>>
      )?.find(node => node['@type'] === 'Product')
    }

    expect(
      productNode(['TV LED/LCD', '65RP630 164 cm Reconditionné'])
    ).not.toHaveProperty('mpn')
    expect(productNode(['OCStore', 'CA8406038'])?.mpn).toBe('CA8406038')
  })

  it('omits affiliation redirects from offer URLs', () => {
    const affiliationToken = 'secret-affiliation-token'
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        offers: {
          offersCount: 1,
          offersByCondition: {
            NEW: [
              {
                url: `/contrib/${affiliationToken}`,
                price: 100,
                currency: 'EUR',
                condition: 'NEW',
                datasourceName: 'Shop',
              },
            ],
          },
        },
      } as unknown as ProductJsonLdInput['product'],
    })
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(node => node['@type'] === 'Product')

    expect(productNode?.offers.offers).toHaveLength(1)
    expect(productNode?.offers.offers[0]).not.toHaveProperty('url')
    expect(JSON.stringify(graph)).not.toContain(affiliationToken)
  })

  it('aligns priceValidUntil on the offer timestamp', () => {
    const graph = buildProductJsonLdGraph(
      mockInput as unknown as ProductJsonLdInput
    )
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    expect(productNode!.offers.offers[0]?.priceValidUntil).toBe('2026-01-11')
  })

  it('sets correct itemCondition for NEW products', () => {
    const graph = buildProductJsonLdGraph(
      mockInput as unknown as ProductJsonLdInput
    )
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    const offer = productNode!.offers.offers[0]
    expect(offer?.itemCondition).toBe('https://schema.org/NewCondition')
  })

  it('sets used and refurbished itemCondition values', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        offers: {
          offersCount: 2,
          offersByCondition: {
            USED: [
              {
                url: '/offer/used',
                price: 80,
                currency: 'EUR',
                condition: 'USED',
              },
            ],
            REFURBISHED: [
              {
                url: '/offer/refurbished',
                price: 90,
                currency: 'EUR',
                condition: 'REFURBISHED',
              },
            ],
          },
        },
      } as unknown as ProductJsonLdInput['product'],
    })
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    expect(
      productNode?.offers.offers.map(offer => offer.itemCondition)
    ).toEqual([
      'https://schema.org/UsedCondition',
      'https://schema.org/RefurbishedCondition',
    ])
  })

  it('correctly sets offerCount', () => {
    const graph = buildProductJsonLdGraph(
      mockInput as unknown as ProductJsonLdInput
    )
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    // mockProduct has offersCount: 1 and offers array length 1
    expect(productNode!.offers.offerCount).toBe(1)
  })

  it('filters out breadcrumb items without links', () => {
    const inputWithMissingLink = {
      ...mockInput,
      breadcrumbs: [
        { title: 'Home', link: '/' },
        { title: 'No Link Item', link: undefined },
        { title: 'Category', link: '/category' },
      ],
    } as unknown as ProductJsonLdInput

    const graph = buildProductJsonLdGraph(inputWithMissingLink)
    const breadcrumbNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        itemListElement: Array<{ position: number; name: string }>
      }>
    )?.find(n => n['@type'] === 'BreadcrumbList')

    expect(breadcrumbNode).toBeDefined()
    expect(breadcrumbNode!.itemListElement).toHaveLength(2)
    expect(breadcrumbNode!.itemListElement[0]?.name).toBe('Home')
    expect(breadcrumbNode!.itemListElement[0]?.position).toBe(1)
    expect(breadcrumbNode!.itemListElement[1]?.name).toBe('Category')
    expect(breadcrumbNode!.itemListElement[1]?.position).toBe(2)
  })

  describe('description is one text, never two joined (GOU-4776)', () => {
    const descriptionOf = (names: Record<string, unknown>) => {
      const graph = buildProductJsonLdGraph({
        ...mockInput,
        product: {
          ...mockProduct,
          names: { seoName: 'Test Product', ...names },
        },
      } as unknown as ProductJsonLdInput)
      return (graph?.['@graph'] as unknown as TestProductNode[])?.find(
        n => n['@type'] === 'Product'
      )?.description
    }

    it('uses the meta description alone when there is one', () => {
      expect(
        descriptionOf({
          metaDescription:
            'Electrolux E62LB200S, lave-vaisselle : score impact 13,8/20.',
          ogDescription: 'Open Graph text',
        })
      ).toBe('Electrolux E62LB200S, lave-vaisselle : score impact 13,8/20.')
    })

    it('falls back to the punchline, never to the Open Graph description', () => {
      expect(
        descriptionOf({
          metaDescription: '   ',
          ogDescription: 'productMetaOpenGraphDescription',
        })
      ).toBe('Best product ever')
    })

    it('falls back to the punchline without any meta description', () => {
      expect(descriptionOf({})).toBe('Best product ever')
    })

    it('is absent when no text exists', () => {
      const graph = buildProductJsonLdGraph({
        ...mockInput,
        punchline: null,
      } as unknown as ProductJsonLdInput)
      const productNode = (
        graph?.['@graph'] as unknown as TestProductNode[]
      )?.find(n => n['@type'] === 'Product')
      expect(productNode?.description).toBeUndefined()
    })
  })

  it('includes impactScore in additionalProperty', () => {
    const graph = buildProductJsonLdGraph(
      mockInput as unknown as ProductJsonLdInput
    )
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    const impactScoreProp = productNode?.additionalProperty?.find(
      p => p.name === 'Nudger Impact Score'
    )
    expect(impactScoreProp).toBeDefined()
    expect(impactScoreProp?.value).toBe(18.5)
  })

  it('uses localized property labels when provided', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        attributes: {
          referentialAttributes: {
            WARRANTY: '2',
          },
        },
      } as unknown as ProductJsonLdInput['product'],
      labels: {
        impactScore: 'Impact score',
        repairabilityIndex: 'Repairability index',
        sparePartsAvailability: 'Spare parts availability',
        softwareUpdates: 'Software updates',
        warranty: 'Warranty',
        screenSize: 'Screen size',
        displayTechnology: 'Display technology',
        resolution: 'Resolution',
        frequency: 'Frequency',
        hdmiPorts: 'HDMI ports',
        usbPorts: 'USB ports',
        wifi: 'Wi-Fi',
        wifiStandards: 'Wi-Fi standards',
        bluetooth: 'Bluetooth',
        bluetoothVersion: 'Bluetooth version',
        operatingSystem: 'OS / Platform',
        releaseYear: 'Release year',
        color: 'Color',
        energySdr: 'Energy label (SDR)',
        energyHdr: 'Energy label (HDR)',
        storageUnit: 'GB',
      },
    })
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    expect(
      productNode?.additionalProperty?.some(
        property => property.name === 'Warranty' && property.value === '2'
      )
    ).toBe(true)
  })

  it('emits indexed dimensions in centimetres', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        attributes: {
          indexedAttributes: {
            WIDTH: { numericValue: 7.51 },
            HEIGHT: { numericValue: 16.2 },
            DEPTH: { numericValue: 0.865 },
          },
        },
      } as unknown as ProductJsonLdInput['product'],
    })
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    expect(productNode?.width).toEqual({
      '@type': 'QuantitativeValue',
      value: 7.51,
      unitCode: 'CMT',
    })
    expect(productNode?.height).toEqual({
      '@type': 'QuantitativeValue',
      value: 16.2,
      unitCode: 'CMT',
    })
    expect(productNode?.depth).toEqual({
      '@type': 'QuantitativeValue',
      value: 0.865,
      unitCode: 'CMT',
    })
  })

  it('emits shippingDetails when shippingCost is present on an offer', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        offers: {
          offersCount: 1,
          offersByCondition: {
            NEW: [
              {
                url: '/offer/1',
                price: 100,
                currency: 'EUR',
                condition: 'NEW',
                datasourceName: 'Shop',
                shippingCost: 0,
                shippingTimeDays: 3,
              },
            ],
          },
        },
      } as unknown as ProductJsonLdInput['product'],
    })
    const productNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        offers: {
          offers: Array<{
            shippingDetails?: {
              '@type': string
              shippingRate: { value: number }
              deliveryTime?: { transitTime: { minValue: number } }
            }
          }>
        }
      }>
    )?.find(n => n['@type'] === 'Product')

    const offer = productNode!.offers.offers[0]
    expect(offer?.shippingDetails?.['@type']).toBe('OfferShippingDetails')
    expect(offer?.shippingDetails?.shippingRate?.value).toBe(0)
    expect(offer?.shippingDetails?.deliveryTime?.transitTime?.minValue).toBe(3)
  })

  it('omits shippingDetails when shippingCost is absent', () => {
    const graph = buildProductJsonLdGraph(
      mockInput as unknown as ProductJsonLdInput
    )
    const productNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        offers: { offers: Array<{ shippingDetails?: unknown }> }
      }>
    )?.find(n => n['@type'] === 'Product')

    const [offer] = productNode!.offers.offers
    expect(offer).toBeDefined()
    expect(offer?.shippingDetails).toBeUndefined()
  })

  it('never emits countryOfOrigin, even with a GS1 country', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        base: { gtinInfo: { countryCode: 'CN', countryName: 'Chine' } },
      } as unknown as ProductJsonLdInput['product'],
    })
    expect(JSON.stringify(graph)).not.toContain('countryOfOrigin')
  })

  it('filters out breadcrumbs with empty titles', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      breadcrumbs: [
        { title: 'Home', link: '/' },
        { title: '', link: '/empty-title' },
        { title: 'Category', link: '/category' },
      ],
    })
    const breadcrumbNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        itemListElement: Array<{ name: string }>
      }>
    )?.find(n => n['@type'] === 'BreadcrumbList')

    expect(breadcrumbNode!.itemListElement).toHaveLength(2)
    expect(breadcrumbNode!.itemListElement.map(e => e.name)).toEqual([
      'Home',
      'Category',
    ])
  })

  it('uses the resolved category label instead of the product SEO name', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      category: 'Televisions',
    })
    const productNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        category?: string
      }>
    )?.find(n => n['@type'] === 'Product')

    expect(productNode?.category).toBe('Televisions')
  })

  it('derives OutOfStock availability from quantityInStock when present', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        offers: {
          offersCount: 1,
          offersByCondition: {
            NEW: [
              {
                url: '/offer/1',
                price: 100,
                currency: 'EUR',
                condition: 'NEW',
                datasourceName: 'Shop',
                quantityInStock: 0,
              },
            ],
          },
        },
      } as unknown as ProductJsonLdInput['product'],
    })
    const productNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        offers: { offers: Array<{ availability: string }> }
      }>
    )?.find(n => n['@type'] === 'Product')

    expect(productNode!.offers.offers[0]?.availability).toBe(
      'https://schema.org/OutOfStock'
    )
  })

  it('omits availability and priceValidUntil when stock and timestamp are unknown, but keeps the price range', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        offers: {
          offersByCondition: {
            NEW: [
              {
                url: '/offer/1',
                price: 100,
                currency: 'EUR',
                condition: 'NEW',
              },
            ],
          },
        },
      } as unknown as ProductJsonLdInput['product'],
    })
    const productNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        offers: {
          offerCount?: number
          lowPrice?: number
          highPrice?: number
          offers: Array<{ availability?: string; priceValidUntil?: string }>
        }
      }>
    )?.find(n => n['@type'] === 'Product')

    const [offer] = productNode!.offers.offers
    expect(offer).toBeDefined()
    expect(offer?.availability).toBeUndefined()
    expect(offer?.priceValidUntil).toBeUndefined()
    // Search Console "Champ lowPrice manquant (dans offers)" is a critical
    // Product snippets issue: an unknown stock must not drop the range.
    expect(productNode!.offers.lowPrice).toBe(100)
    expect(productNode!.offers.highPrice).toBe(100)
    expect(productNode!.offers.offerCount).toBe(1)
  })

  describe('AggregateOffer price range', () => {
    const offer = (
      price: number,
      condition: string,
      quantityInStock?: number,
      currency: string | null = 'EUR'
    ) => ({
      url: `/offer/${price}`,
      price,
      currency,
      condition,
      datasourceName: 'Shop',
      quantityInStock,
    })

    const aggregateOf = (
      offersByCondition: Record<string, ReturnType<typeof offer>[]>,
      headlineOffer?: { condition: string; currency: string }
    ) => {
      const graph = buildProductJsonLdGraph({
        ...(mockInput as unknown as ProductJsonLdInput),
        product: {
          ...mockProduct,
          offers: { offersByCondition, headlineOffer },
        } as unknown as ProductJsonLdInput['product'],
      })
      return (
        graph?.['@graph'] as unknown as Array<{
          '@type': string
          offers?: {
            '@type': string
            priceCurrency?: string
            offerCount?: number
            lowPrice?: number
            highPrice?: number
            offers: Array<{ price?: number; itemCondition?: string }>
          }
        }>
      )?.find(n => n['@type'] === 'Product')?.offers
    }

    it('aggregates new offers with an unknown stock, without the used ones', () => {
      const aggregate = aggregateOf({
        OCCASION: [offer(300, 'OCCASION')],
        NEW: [offer(499.99, 'NEW'), offer(529.99, 'NEW', 3)],
      })

      expect(aggregate?.lowPrice).toBe(499.99)
      expect(aggregate?.highPrice).toBe(529.99)
      expect(aggregate?.offerCount).toBe(2)
      expect(aggregate?.offers).toHaveLength(3)
    })

    it('starts at the price of the page when it comes from another barcode (GOU-5504)', () => {
      const twinOffer = { ...offer(479, 'NEW'), twinGtin: '4000000000002' }
      const aggregate = aggregateOf({ NEW: [twinOffer, offer(499, 'NEW')] })

      expect(aggregate?.lowPrice).toBe(479)
      expect(aggregate?.offerCount).toBe(2)
      // The structured data stay those of the barcode of the page
      expect(JSON.stringify(aggregate)).not.toContain('4000000000002')
    })

    // GOU-4562: new at 500 EUR, occasion at 300 EUR. The page puts the
    // occasion forward (offers.headlineOffer), so the range is the occasion
    // offers', like the Google CSS input.
    it('summarises the offers of the headline offer condition', () => {
      const graph = buildProductJsonLdGraph({
        ...(mockInput as unknown as ProductJsonLdInput),
        product: {
          ...mockProduct,
          offers: {
            headlineOffer: { condition: 'OCCASION', price: 300 },
            offersByCondition: {
              NEW: [offer(500, 'NEW')],
              OCCASION: [
                offer(300, 'OCCASION'),
                offer(340, 'OCCASION'),
                offer(310, 'OCCASION', 0),
              ],
            },
          },
        } as unknown as ProductJsonLdInput['product'],
      })
      const aggregate = (
        graph?.['@graph'] as unknown as Array<{
          '@type': string
          offers?: {
            offerCount?: number
            lowPrice?: number
            highPrice?: number
            offers: unknown[]
          }
        }>
      )?.find(n => n['@type'] === 'Product')?.offers

      expect(aggregate?.lowPrice).toBe(300)
      expect(aggregate?.highPrice).toBe(340)
      expect(aggregate?.offerCount).toBe(2)
      expect(aggregate?.offers).toHaveLength(4)
    })

    // GOU-4579: same offers as OfferFreshnessService.headlineConditionOffers and
    // CssProductInputMapper of front-api (second-hand bucket, headline currency,
    // not known out of stock).
    it.each([
      ['REFURBISHED', 'OCCASION', 'https://schema.org/RefurbishedCondition'],
      ['OCCASION', 'REFURBISHED', 'https://schema.org/UsedCondition'],
    ])(
      'summarises both second-hand conditions behind a %s headline offer',
      (headline, other, itemCondition) => {
        const aggregate = aggregateOf(
          {
            NEW: [offer(280, 'NEW')],
            [headline]: [offer(300, headline), offer(290, headline, 0)],
            [other]: [offer(340, other), offer(310, other, undefined, 'USD')],
          },
          { condition: headline, currency: 'EUR' }
        )

        expect(aggregate?.lowPrice).toBe(300)
        expect(aggregate?.highPrice).toBe(340)
        expect(aggregate?.offerCount).toBe(2)
        // A mixed bucket has no single state: each offer says its own, and the
        // one at lowPrice is the headline offer, named the same on the page.
        expect(aggregate).not.toHaveProperty('itemCondition')
        expect(
          aggregate?.offers.find(({ price }) => price === aggregate.lowPrice)
            ?.itemCondition
        ).toBe(itemCondition)
      }
    )

    it('leaves the second-hand offers out behind a new headline offer', () => {
      const aggregate = aggregateOf(
        {
          NEW: [offer(500, 'NEW'), offer(520, 'NEW')],
          REFURBISHED: [offer(300, 'REFURBISHED')],
        },
        { condition: 'NEW', currency: 'EUR' }
      )

      expect(aggregate?.lowPrice).toBe(500)
      expect(aggregate?.offerCount).toBe(2)
    })

    it('excludes new offers known to be out of stock', () => {
      const aggregate = aggregateOf({
        NEW: [offer(450, 'NEW', 0), offer(499.99, 'NEW')],
      })

      expect(aggregate?.lowPrice).toBe(499.99)
      expect(aggregate?.offerCount).toBe(1)
    })

    it('falls back to the used offers when the product has no new offer', () => {
      const aggregate = aggregateOf({
        OCCASION: [offer(320, 'OCCASION'), offer(280, 'OCCASION', 0)],
      })

      expect(aggregate?.lowPrice).toBe(320)
      expect(aggregate?.highPrice).toBe(320)
      expect(aggregate?.offerCount).toBe(1)
    })

    it('falls back to every offer when all of them are out of stock', () => {
      const aggregate = aggregateOf({
        OCCASION: [offer(280, 'OCCASION', 0)],
        NEW: [offer(450, 'NEW', 0)],
      })

      expect(aggregate?.lowPrice).toBe(280)
      expect(aggregate?.highPrice).toBe(450)
      expect(aggregate?.offerCount).toBe(2)
    })

    it.each([
      ['new, unknown stock', { NEW: [offer(100, 'NEW')] }],
      ['new, out of stock', { NEW: [offer(100, 'NEW', 0)] }],
      ['used only', { OCCASION: [offer(100, 'OCCASION')] }],
      [
        'refurbished, out of stock',
        { REFURBISHED: [offer(100, 'REFURBISHED', 0)] },
      ],
      [
        'first offer without currency',
        { NEW: [offer(100, 'NEW', 2, null), offer(120, 'NEW', 2)] },
      ],
    ])('emits a complete AggregateOffer (%s)', (_label, offersByCondition) => {
      const aggregate = aggregateOf(offersByCondition)

      expect(aggregate?.['@type']).toBe('AggregateOffer')
      expect(typeof aggregate?.lowPrice).toBe('number')
      expect(typeof aggregate?.highPrice).toBe('number')
      expect(aggregate?.offerCount).toBeGreaterThan(0)
      expect(aggregate?.priceCurrency).toBe('EUR')
    })

    it('emits no AggregateOffer when no offer has a currency', () => {
      expect(aggregateOf({ NEW: [offer(100, 'NEW', 2, null)] })).toBeUndefined()
    })
  })

  // Search Console, Product snippets: "Either offers, review or
  // aggregateRating should be specified" (GOU-3432).
  describe('Product node without a complete AggregateOffer', () => {
    const graphNodesOf = (offers: unknown) =>
      buildProductJsonLdGraph({
        ...(mockInput as unknown as ProductJsonLdInput),
        product: {
          ...mockProduct,
          offers,
        } as unknown as ProductJsonLdInput['product'],
      })?.['@graph'] as unknown as Array<Record<string, unknown>>

    it.each([
      ['no offers object', undefined],
      ['no offer', { offersCount: 0, offersByCondition: {} }],
      [
        'offers without currency',
        {
          offersByCondition: {
            NEW: [{ url: '/offer/1', price: 100, condition: 'NEW' }],
          },
        },
      ],
    ])('emits no Product node and no mainEntity (%s)', (_label, offers) => {
      const nodes = graphNodesOf(offers)

      expect(nodes.map(node => node['@type'])).toEqual([
        'BreadcrumbList',
        'WebPage',
      ])
      expect(
        nodes.find(node => node['@type'] === 'WebPage')
      ).not.toHaveProperty('mainEntity')
      expect(JSON.stringify(nodes)).not.toContain('#product')
    })

    it('keeps the video objects when no Product node is emitted', () => {
      const graph = buildProductJsonLdGraph({
        ...(mockInput as unknown as ProductJsonLdInput),
        product: {
          ...mockProduct,
          offers: undefined,
          resources: {
            videos: [
              {
                url: '/videos/demo.mp4',
                name: 'Demo',
                thumbnailUrl: '/videos/demo.jpg',
                timeStamp: Date.UTC(2026, 0, 1),
              },
            ],
          },
        } as unknown as ProductJsonLdInput['product'],
      })
      const nodes = graph?.['@graph'] as unknown as Array<
        Record<string, unknown>
      >

      expect(nodes.map(node => node['@type'])).toEqual([
        'BreadcrumbList',
        'WebPage',
        'VideoObject',
      ])
      expect(JSON.stringify(nodes)).not.toContain('#product')
    })

    it('emits the Product node with its AggregateOffer as main entity when offers exist', () => {
      const nodes = graphNodesOf(mockProduct.offers)
      const productNode = nodes.find(node => node['@type'] === 'Product')

      expect(nodes.map(node => node['@type'])).toEqual([
        'BreadcrumbList',
        'Product',
        'WebPage',
      ])
      expect(productNode?.['@id']).toBe('https://nudger.fr/product/123#product')
      expect(productNode?.offers).toMatchObject({
        '@type': 'AggregateOffer',
        priceCurrency: 'EUR',
        offerCount: 1,
        lowPrice: 100,
        highPrice: 100,
      })
      expect(
        nodes.find(node => node['@type'] === 'WebPage')?.mainEntity
      ).toEqual({ '@id': 'https://nudger.fr/product/123#product' })
    })
  })

  it('computes lowPrice, highPrice and offerCount on new offers not known to be out of stock', () => {
    const offer = (
      price: number,
      condition: string,
      quantityInStock?: number
    ) => ({
      url: `/offer/${price}`,
      price,
      currency: 'EUR',
      condition,
      datasourceName: 'Shop',
      quantityInStock,
    })
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        offers: {
          offersCount: 4,
          offersByCondition: {
            OCCASION: [offer(364.99, 'OCCASION', 0)],
            NEW: [
              offer(499.99, 'NEW', 2),
              offer(450, 'NEW', 0),
              offer(529.99, 'NEW', 1),
            ],
          },
        },
      } as unknown as ProductJsonLdInput['product'],
    })
    const productNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        offers: {
          offerCount: number
          lowPrice: number
          highPrice: number
          offers: Array<{ itemCondition: string }>
        }
      }>
    )?.find(n => n['@type'] === 'Product')

    expect(productNode!.offers.lowPrice).toBe(499.99)
    expect(productNode!.offers.highPrice).toBe(529.99)
    expect(productNode!.offers.offerCount).toBe(2)
    expect(
      productNode!.offers.offers.some(
        o => o.itemCondition === 'https://schema.org/UsedCondition'
      )
    ).toBe(true)
  })

  it('derives priceValidUntil from the offer timeStamp when present', () => {
    const timeStamp = Date.parse('2026-01-01T00:00:00Z')
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        offers: {
          offersCount: 1,
          offersByCondition: {
            NEW: [
              {
                url: '/offer/1',
                price: 100,
                currency: 'EUR',
                condition: 'NEW',
                datasourceName: 'Shop',
                timeStamp,
              },
            ],
          },
        },
      } as unknown as ProductJsonLdInput['product'],
    })
    const productNode = (
      graph?.['@graph'] as unknown as TestProductNode[]
    )?.find(n => n['@type'] === 'Product')

    expect(productNode!.offers.offers[0]?.priceValidUntil).toBe('2026-01-11')
  })

  it('never emits Review or Rating, and keeps the ImpactScore as additionalProperty', () => {
    const graph = buildProductJsonLdGraph(
      mockInput as unknown as ProductJsonLdInput
    )
    const serialized = JSON.stringify(graph)
    expect(serialized).not.toContain('"Review"')
    expect(serialized).not.toContain('"Rating"')
    expect(serialized).not.toContain('reviewBody')

    const productNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        additionalProperty?: Array<Record<string, unknown>>
      }>
    )?.find(n => n['@type'] === 'Product')
    expect(productNode?.additionalProperty?.[0]).toMatchObject({
      '@type': 'PropertyValue',
      value: 18.5,
      maxValue: 20,
    })
  })

  it('never emits aggregateRating, with or without impactScore', () => {
    for (const impactScore of [null, 18.5]) {
      const graph = buildProductJsonLdGraph({
        ...(mockInput as unknown as ProductJsonLdInput),
        impactScore,
      })
      expect(JSON.stringify(graph)).not.toContain('aggregateRating')
    }
  })

  it('never derives sku from the model', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        identity: { brand: 'Acme', model: 'MODEL-X' },
      },
    } as unknown as ProductJsonLdInput)
    const productNode = (
      graph?.['@graph'] as unknown as Array<{ '@type': string; sku?: string }>
    )?.find(n => n['@type'] === 'Product')

    expect(productNode?.sku).toBeUndefined()
  })

  it('never emits two breadcrumb ListItems sharing the same item URL', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      breadcrumbs: [
        { title: 'Home', link: '/' },
        { title: 'Category', link: '/category' },
        { title: 'Brand', link: '/category' },
      ],
    })
    const breadcrumbNode = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        itemListElement: Array<{ position: number; name: string; item: string }>
      }>
    )?.find(n => n['@type'] === 'BreadcrumbList')

    const urls = breadcrumbNode!.itemListElement.map(item => item.item)
    expect(new Set(urls).size).toBe(urls.length)
    expect(breadcrumbNode!.itemListElement).toHaveLength(2)
    expect(breadcrumbNode!.itemListElement.map(e => e.name)).toEqual([
      'Home',
      'Category',
    ])
    expect(breadcrumbNode!.itemListElement.map(e => e.position)).toEqual([1, 2])
  })

  it('emits VideoObject only when required video fields exist', () => {
    const graph = buildProductJsonLdGraph({
      ...(mockInput as unknown as ProductJsonLdInput),
      product: {
        ...mockProduct,
        resources: {
          videos: [
            {
              name: 'Product demo',
              thumbnailUrl: '/images/video-thumb.webp',
              uploadDate: '2026-05-29T12:00:00Z',
              contentUrl: '/videos/demo.mp4',
              duration: 'PT1M',
            },
            {
              name: 'Missing thumbnail',
              uploadDate: '2026-05-29T12:00:00Z',
              contentUrl: '/videos/missing.mp4',
            },
          ],
        },
      } as unknown as ProductJsonLdInput['product'],
    })

    const videoNodes = (
      graph?.['@graph'] as unknown as Array<{
        '@type': string
        name?: string
        thumbnailUrl?: string[]
        contentUrl?: string
      }>
    ).filter(n => n['@type'] === 'VideoObject')

    expect(videoNodes).toHaveLength(1)
    expect(videoNodes[0]).toMatchObject({
      name: 'Product demo',
      thumbnailUrl: ['https://nudger.fr/images/video-thumb.webp'],
      contentUrl: 'https://nudger.fr/videos/demo.mp4',
    })
  })

  describe('ProductGroup of a smartphone line (GOU-5765)', () => {
    type Node = Record<string, unknown>
    const groupId = '0dbab23384c209b2bbf20af98a95d23c'
    // A Galaxy S25 128 Go line of three colours, read on its blue page.
    const lineInput = (variants: unknown[], extra: Node = {}) =>
      ({
        ...mockInput,
        canonicalUrl: 'https://nudger.fr/smartphones/8806095852393-galaxy-s25',
        product: {
          ...mockProduct,
          identity: { brand: 'Samsung' },
          base: {
            productGroup: {
              id: groupId,
              name: 'Galaxy S25',
              storage: 128,
              memory: 12,
              variants,
              ...extra,
            },
          },
        },
      }) as unknown as ProductJsonLdInput
    const threeColours = [
      {
        gtin: '8806095852393',
        fullSlug: '/smartphones/8806095852393-galaxy-s25',
        color: 'Bleu',
        current: true,
      },
      {
        gtin: '8806095852409',
        fullSlug: '/smartphones/8806095852409-galaxy-s25',
        color: 'Noir',
        current: false,
      },
      {
        gtin: '8806095852416',
        fullSlug: '/smartphones/8806095852416-galaxy-s25',
        color: 'Vert',
        current: false,
      },
    ]
    const nodes = (input: ProductJsonLdInput) =>
      (buildProductJsonLdGraph(input)?.['@graph'] ?? []) as unknown as Node[]
    const blue = { value: 'BLUE', label: 'Bleu' }
    const withColor = (
      input: ProductJsonLdInput,
      COLOR: { value: string; label?: string }
    ): ProductJsonLdInput => ({
      ...input,
      product: {
        ...input.product,
        attributes: { indexedAttributes: { COLOR } },
      },
    })
    const byType = (graph: Node[], type: string) =>
      graph.filter(node => node['@type'] === type)

    it('emits one ProductGroup of the line, in the multi-page form of Google', () => {
      const graph = nodes(lineInput(threeColours))
      const [group] = byType(graph, 'ProductGroup')
      const [product] = byType(graph, 'Product')

      expect(byType(graph, 'ProductGroup')).toHaveLength(1)
      // Required by Google: name; the group ID in productGroupID, equal to the
      // inProductGroupWithID of the variant; variesBy as a full schema.org URL.
      expect(group).toMatchObject({
        '@id':
          'https://nudger.fr/smartphones/8806095852393-galaxy-s25#productgroup',
        name: 'Samsung Galaxy S25 128 Go',
        brand: { '@type': 'Brand', name: 'Samsung' },
        productGroupID: groupId,
        variesBy: ['https://schema.org/color'],
        hasVariant: [
          {
            '@id':
              'https://nudger.fr/smartphones/8806095852393-galaxy-s25#product',
          },
          {
            '@type': 'Product',
            url: 'https://nudger.fr/smartphones/8806095852409-galaxy-s25',
          },
          {
            '@type': 'Product',
            url: 'https://nudger.fr/smartphones/8806095852416-galaxy-s25',
          },
        ],
      })
      // No url on the group of a multi-page line (Google: "Don't use this
      // property for multi-page websites").
      expect(group).not.toHaveProperty('url')
      expect(String(group!.productGroupID).length).toBeLessThanOrEqual(50)
      expect(product).toMatchObject({
        '@id': 'https://nudger.fr/smartphones/8806095852393-galaxy-s25#product',
        inProductGroupWithID: groupId,
        isVariantOf: {
          '@id':
            'https://nudger.fr/smartphones/8806095852393-galaxy-s25#productgroup',
        },
        gtin13: '1234567890123',
      })
      // The offers stay one AggregateOffer.
      expect((product!.offers as Node)['@type']).toBe('AggregateOffer')
    })

    it('serves the same group on every page of the line', () => {
      const other = threeColours.map(variant => ({
        ...variant,
        current: variant.gtin === '8806095852409',
      }))
      const [blue] = byType(nodes(lineInput(threeColours)), 'ProductGroup')
      const [black] = byType(
        nodes({
          ...lineInput(other),
          canonicalUrl:
            'https://nudger.fr/smartphones/8806095852409-galaxy-s25',
        }),
        'ProductGroup'
      )

      expect(black!.productGroupID).toBe(blue!.productGroupID)
      expect(black!.name).toBe(blue!.name)
      expect(black!.hasVariant).toHaveLength(3)
      expect(black!.hasVariant).toContainEqual({
        '@type': 'Product',
        url: 'https://nudger.fr/smartphones/8806095852393-galaxy-s25',
      })
    })

    it('emits no ProductGroup without a group, with one variant or without ID', () => {
      const plain = nodes(mockInput as unknown as ProductJsonLdInput)
      const [plainProduct] = byType(plain, 'Product')

      expect(byType(plain, 'ProductGroup')).toHaveLength(0)
      expect(plainProduct).not.toHaveProperty('isVariantOf')
      expect(plainProduct).not.toHaveProperty('inProductGroupWithID')
      expect(
        byType(nodes(lineInput(threeColours.slice(0, 1))), 'ProductGroup')
      ).toHaveLength(0)
      expect(
        byType(nodes(lineInput(threeColours, { id: '' })), 'ProductGroup')
      ).toHaveLength(0)
    })

    it.each([
      ['BLEU NUIT', 'Bleu nuit'],
      ['ÉMERAUDE', 'Émeraude'],
    ])(
      'publishes the shade %s of the current variant as the colour (GOU-5841)',
      (shade, expected) => {
        // The page may be an exact duplicate: `current` is then its head,
        // under another GTIN, with the same shade.
        const input = lineInput([
          { ...threeColours[1], shade: 'NOIR' },
          { ...threeColours[0], gtin: '3619994949263', shade },
        ])
        const [product] = byType(nodes(withColor(input, blue)), 'Product')

        expect(product!.color).toBe(expected)
      }
    )

    it('publishes the COLOR label when the current variant has no shade', () => {
      const input = lineInput([
        threeColours[0],
        { ...threeColours[1], shade: 'NOIR' },
      ])
      const [product] = byType(nodes(withColor(input, blue)), 'Product')

      expect(product!.color).toBe('Bleu')
    })

    it('publishes no colour without shade nor label, never the code', () => {
      const input = lineInput(threeColours)

      for (const page of [input, withColor(input, { value: 'BLUE' })]) {
        const [product] = byType(nodes(page), 'Product')
        expect(product).toBeDefined()
        expect(product).not.toHaveProperty('color')
      }
    })

    it('publishes the COLOR label of a product out of any group', () => {
      const input = mockInput as unknown as ProductJsonLdInput
      const [product] = byType(nodes(withColor(input, blue)), 'Product')

      expect(product!.color).toBe('Bleu')
    })

    it('emits no ProductGroup when the Product node is not emitted', () => {
      const input = lineInput(threeColours)
      const graph = nodes({
        ...input,
        product: { ...input.product, offers: { offersByCondition: {} } },
      })

      expect(byType(graph, 'Product')).toHaveLength(0)
      expect(byType(graph, 'ProductGroup')).toHaveLength(0)
    })
  })
})
