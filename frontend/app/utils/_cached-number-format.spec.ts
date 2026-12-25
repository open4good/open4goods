import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, h } from 'vue'
import { createI18n, useI18n, type Composer } from 'vue-i18n'
import { renderToString } from 'vue/server-renderer'

type Cache = typeof import('./_cached-number-format')
type Options = Intl.NumberFormatOptions

type Language = 'fr-FR' | 'fr-BE' | 'de-AT'

const PRICE: Options = { style: 'currency', currency: 'EUR' }

const createInstance = (locale: Language = 'fr-FR') => {
  const short = { maximumFractionDigits: 0 }
  const i18n = createI18n({
    legacy: false,
    locale,
    numberFormats: {
      'fr-FR': { short },
      'fr-BE': { short },
      'de-AT': { short },
    },
  })
  return { i18n, composer: i18n.global as unknown as Composer }
}

/** One server render, as Nuxt does it: a new app and a new i18n instance per request. */
const render = (
  values: [number, Options?][],
  { locale, cache }: { locale?: Language; cache?: Cache } = {}
) => {
  const { i18n, composer } = createInstance(locale)
  cache?.reuseNumberFormats(composer)
  const app = createSSRApp({
    setup() {
      const { n } = useI18n()
      return () =>
        h(
          'p',
          values
            .map(([value, options]) => (options ? n(value, options) : n(value)))
            .join(' ; ')
        )
    },
  })
  return renderToString(app.use(i18n))
}

describe('reuseNumberFormats', () => {
  let cache: Cache
  let created: ReturnType<typeof vi.spyOn>

  beforeEach(async () => {
    vi.resetModules()
    cache = await import('./_cached-number-format')
    created = vi.spyOn(Intl, 'NumberFormat')
  })
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('creates one format for two renders, whatever the number', async () => {
    await render([[1299.9, PRICE]], { cache })
    await render([[45, PRICE]], { cache })

    expect(created).toHaveBeenCalledTimes(1)
  })

  it('keeps one format per language and per set of options', async () => {
    const values: [number, Options?][] = [
      [1234.56, PRICE],
      [1234.56, { ...PRICE, maximumFractionDigits: 0 }],
      [1234.56],
    ]
    await render(values, { cache })
    await render(values, { cache, locale: 'de-AT' })
    expect(created).toHaveBeenCalledTimes(6)

    await render(values, { cache })
    expect(created).toHaveBeenCalledTimes(6)
  })

  it.each<Language>(['fr-FR', 'fr-BE', 'de-AT'])(
    'writes the same numbers as vue-i18n in %s',
    async locale => {
      const values: [number, Options?][] = [
        [1234567.891],
        [-0.5],
        [Number.NaN],
        [1299.9, PRICE],
        [1299.9, { ...PRICE, currency: 'CHF', maximumFractionDigits: 0 }],
        [14.25, { minimumFractionDigits: 1, maximumFractionDigits: 1 }],
        [0.42, { style: 'percent' }],
      ]
      const expected = await render(values, { locale })

      expect(await render(values, { locale, cache })).toBe(expected)
      expect(await render(values, { locale, cache })).toBe(expected)
    }
  )

  it('leaves the other calls to vue-i18n', () => {
    const { composer } = createInstance()
    const { n } = composer
    const calls = [
      () => n(12.6, 'short'),
      () => n(12.6, { key: 'short' }),
      () => n(1234.5, { locale: 'de-AT' }),
    ]
    const expected = calls.map(call => call())
    cache.reuseNumberFormats(composer)
    const { n: cachedN } = composer

    expect([
      cachedN(12.6, 'short'),
      cachedN(12.6, { key: 'short' }),
      cachedN(1234.5, { locale: 'de-AT' }),
    ]).toEqual(expected)
  })

  it('drops the oldest format beyond the bound', async () => {
    const units = Array.from({ length: cache.MAX_NUMBER_FORMATS }, (_, i) => ({
      minimumIntegerDigits: (i % 20) + 1,
      minimumFractionDigits: Math.floor(i / 20),
    }))
    await render([[1, PRICE], ...units.map(o => [1, o] as [number, Options])], {
      cache,
    })
    created.mockClear()

    await render([[1, units.at(-1)]], { cache })
    expect(created).not.toHaveBeenCalled()
    await render([[1, PRICE]], { cache })
    expect(created).toHaveBeenCalledTimes(1)
  })
})
