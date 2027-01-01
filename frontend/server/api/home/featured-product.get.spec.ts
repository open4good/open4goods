import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { resolveEnergyClass } from '~/utils/_product-energy-class'
import { resolveImpactScoreNote } from '~/utils/_impact-score-note'
import { ProductDtoFromJSON } from '~~/shared/api-client'
import type { HomeFeaturedProductResponse } from '~~/shared/types/home-featured-product'

type Handler = (event: unknown) => Promise<HomeFeaturedProductResponse>

vi.mock('#app/nuxt', () => ({
  useRuntimeConfig: () => ({
    apiUrl: 'http://front-api.test',
    machineToken: 'token',
  }),
}))

// The cache itself is checked on the build, in `tests/ci/cached-routes.spec.ts`.
const cacheOptions = vi.hoisted(() => vi.fn())
vi.mock('nitropack/runtime', () => ({
  cachedEventHandler: (handler: unknown, options: unknown) => {
    cacheOptions(options)
    return handler
  },
}))

const CHECKED_AT = Date.UTC(2027, 0, 2, 8)
const LAST_CHANGE = Date.UTC(2027, 0, 1, 8)

const attributes = (values: Record<string, string | number>) =>
  Object.fromEntries(
    Object.entries(values).map(([key, value]) => [
      key,
      {
        value: String(value),
        numericValue: typeof value === 'number' ? value : null,
        unverified: false,
      },
    ])
  )

const ATTRIBUTES = {
  CLASSE_ENERGY: 'B',
  WATER_CONSUMPTION: 9.5,
  WARRANTY: 2,
  NOISE_LEVEL: 44,
}

const newOffer = (fields: object = {}) => ({
  datasourceName: 'Marchand',
  url: '/contrib/jeton',
  compensation: 3,
  condition: 'NEW',
  price: 250,
  currency: 'EUR',
  timeStamp: CHECKED_AT,
  ...fields,
})

const offers = (
  offer: object | null = newOffer(),
  prices = [300, 200, 250]
) => ({
  offersCount: 2,
  bestPrice: offer,
  bestNewOffer: offer,
  newHistory: {
    entries: prices.map((price, index) => ({ timestamp: index + 1, price })),
  },
})

const scores = (status: object = {}) => ({
  scores: { ECOSCORE: { id: 'ECOSCORE', value: 15.46 } },
  impactScore: {
    status: 'RATED',
    currentMethodologyVersion: 2,
    position: 12,
    ratedCount: 400,
    betterThanPercent: 97,
    level: 'excellent',
    ...status,
  },
})

/** Invented product, as front-api answers it. */
const product = (name: string, fields: object = {}) => ({
  gtin: 1,
  fullSlug: `/lave-linges/1-${name}`,
  base: { vertical: 'washing-machine', lastChange: LAST_CHANGE },
  identity: { bestName: name, brand: 'Marque' },
  attributes: { indexedAttributes: attributes(ATTRIBUTES) },
  eprel: { energyClass: 'B' },
  scores: scores(),
  offers: offers(),
  ...fields,
})

const json = (body: object, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json' },
  })

const fetchMock = vi.fn<typeof fetch>()
let handler: Handler

const call = (host = 'nudger.fr') =>
  handler({
    context: {},
    node: { req: { headers: { host } }, res: { setHeader: vi.fn() } },
  })

/** Answers of front-api for the products of the list, in order; the last one is repeated. */
const answer = (...answers: (() => Response)[]) => {
  let index = 0
  fetchMock.mockImplementation(async () =>
    answers[Math.min(index++, answers.length - 1)]!()
  )
}

const shown = async (fields: object = {}, host?: string) => {
  answer(() => json(product('a', fields)))
  const { product: result } = await call(host)
  // As the page receives it: a key without value is not in the payload.
  return JSON.parse(JSON.stringify(result))
}

describe('server/api/home/featured-product.get', () => {
  beforeEach(async () => {
    vi.resetModules()
    vi.stubGlobal('fetch', fetchMock)
    vi.spyOn(console, 'error').mockImplementation(() => {})
    fetchMock.mockReset()
    const { configureEditionHosts } = await import('~~/shared/utils/editions')
    configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT,nudger.be=fr-BE')
    handler = (await import('./featured-product.get'))
      .default as unknown as Handler
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  it('answers the first product with only the fields shown', async () => {
    expect(await shown()).toEqual({
      name: 'a',
      verticalId: 'washing-machine',
      path: '/lave-linges/1-a',
      image: {
        src: '/homepage/vitrine/produit-cecotec-eu01-122326.webp',
        width: 847,
        height: 1100,
      },
      checkedAt: CHECKED_AT,
      score: 15.5,
      level: 'excellent',
      betterThanPercent: 97,
      energyClass: 'B',
      waterPerCycle: 9.5,
      warrantyYears: 2,
      noiseDb: 44,
      price: {
        amount: 250,
        currency: 'EUR',
        range: { lowest: 200, highest: 300 },
      },
    })
    expect(fetchMock).toHaveBeenCalledOnce()
    const url = new URL(String(fetchMock.mock.calls[0]![0]))
    expect(url.pathname).toBe('/products/8447562034692')
    // Same offers as the product page.
    expect(url.searchParams.get('joinedOffers')).toBe('true')
  })

  it('gives the score and the energy class of the product page', async () => {
    const body = product('a')
    const dto = ProductDtoFromJSON(body)
    const note = resolveImpactScoreNote(dto)
    expect(await shown()).toMatchObject({
      score: Number(note.score!.toFixed(1)),
      level: note.level,
      betterThanPercent: note.betterThanPercent,
      energyClass: resolveEnergyClass(dto),
    })
  })

  it.each([
    ['not rated', { scores: scores({ status: 'NOT_RATED' }) }],
    ['without score', { scores: undefined }],
    ['without new offer', { offers: offers(null) }],
    [
      'with its new offer out of stock',
      { offers: offers(newOffer({ quantityInStock: 0 })) },
    ],
  ])('moves on from a first product %s', async (_case, fields) => {
    answer(
      () => json(product('a', fields)),
      () => json(product('b'))
    )
    expect((await call()).product).toMatchObject({
      name: 'b',
      image: { src: '/homepage/vitrine/produit-hisense-wf3s8043bw3.webp' },
    })
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('moves on from a product that left the catalogue or fails', async () => {
    answer(
      () => json({}, 404),
      () => json({}, 500),
      () => json(product('c'))
    )
    expect((await call()).product?.name).toBe('c')
  })

  it('answers null when no product can be shown', async () => {
    answer(
      () => json(product('a', { offers: offers(null) })),
      () => json({}, 404)
    )
    expect(await call()).toEqual({ product: null })
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('answers 503 when front-api fails, and does not call it again for 30 s', async () => {
    vi.useFakeTimers({ toFake: ['Date'] })
    answer(() => json({}, 500))
    await expect(call()).rejects.toMatchObject({ statusCode: 503 })

    answer(() => json(product('a')))
    fetchMock.mockClear()
    await expect(call()).rejects.toMatchObject({ statusCode: 503 })
    expect(fetchMock).not.toHaveBeenCalled()
    // Each edition has its own pause.
    expect((await call('nudger.at')).product?.name).toBe('a')

    vi.advanceTimersByTime(30_000)
    expect((await call()).product?.name).toBe('a')
  })

  it('gives a slow front-api 1.5 s for the whole list', async () => {
    fetchMock.mockImplementation(
      (_url, init) =>
        new Promise((_resolve, reject) => {
          init!.signal!.addEventListener('abort', () =>
            reject(init!.signal!.reason)
          )
        })
    )
    const start = performance.now()
    await expect(call()).rejects.toMatchObject({ statusCode: 503 })
    expect(performance.now() - start).toBeLessThan(2500)
    expect(fetchMock).toHaveBeenCalledOnce()
  })

  it.each(['nudger.at', 'nudger.be'])(
    'gives no price, offer nor count outside the French market (%s)',
    async host => {
      const first = { scores: scores({ position: 1 }) }
      const result = await shown(first, host)
      expect(result).toMatchObject({ score: 15.5, checkedAt: LAST_CHANGE })
      expect(result).not.toHaveProperty('price')
      expect(result).not.toHaveProperty('firstOf')
      // Valid without an offer there.
      expect(await shown({ ...first, offers: undefined }, host)).toEqual(result)

      // Never "ranked better than 100 %" without the count.
      const alone = { scores: scores({ position: 1, betterThanPercent: 100 }) }
      expect(await shown(alone, host)).not.toHaveProperty('betterThanPercent')
      expect(await shown(alone)).toMatchObject({
        firstOf: 400,
        betterThanPercent: 100,
      })
    }
  )

  it('dates the price of its import by the network when known', async () => {
    const importedAt = CHECKED_AT - 86_400_000
    expect(
      await shown({ offers: offers(newOffer({ importedAt })) })
    ).toMatchObject({ checkedAt: importedAt })
  })

  it('says the first place as the product page does', async () => {
    expect(await shown({ scores: scores({ position: 1 }) })).toMatchObject({
      firstOf: 400,
      betterThanPercent: 97,
    })
  })

  it.each([
    ['CLASSE_ENERGY', 'energyClass'],
    ['WATER_CONSUMPTION', 'waterPerCycle'],
    ['WARRANTY', 'warrantyYears'],
    ['NOISE_LEVEL', 'noiseDb'],
  ])('leaves out %s when unknown or not verified', async (key, field) => {
    const complete = await shown()
    const { [field]: _removed, ...expected } = complete
    const indexed = attributes(ATTRIBUTES)
    const { [key]: value, ...others } = indexed

    for (const indexedAttributes of [
      others,
      { ...others, [key]: { ...value, unverified: true } },
    ]) {
      expect(
        await shown({ attributes: { indexedAttributes }, eprel: undefined })
      ).toEqual(expected)
    }
  })

  it('leaves out the rank and the range when unknown', async () => {
    const result = await shown({
      scores: scores({ betterThanPercent: null }),
      offers: { ...offers(), newHistory: undefined },
    })
    expect(result).not.toHaveProperty('betterThanPercent')
    expect(result.price).toEqual({ amount: 250, currency: 'EUR' })
  })

  it.each([
    ['the lowest is the highest', newOffer(), [250, 250, 250]],
    ['the history is too short', newOffer(), [200, 300]],
    ['the price is out of it', newOffer({ price: 310 }), [200, 250, 300]],
    [
      'the offer comes from another barcode',
      newOffer({ twinGtin: '2' }),
      [200, 250, 300],
    ],
  ])('leaves out the range when %s', async (_case, offer, prices) => {
    const { price } = await shown({ offers: offers(offer, prices) })
    expect(price).toEqual({ amount: offer.price, currency: 'EUR' })
  })

  it('keeps one entry per edition, five minutes, never served once expired', () => {
    const options = cacheOptions.mock.lastCall![0]
    expect(options).toMatchObject({ maxAge: 300, swr: false })
    expect(
      options.getKey({
        context: {},
        node: { req: { headers: { host: 'nudger.be' } } },
      })
    ).toBe('fr-BE')
  })
})
