#!/usr/bin/env node
// Stand-in for front-api in CI (GOU-3078): serves the JSON fixtures of tests/ci/fixtures/ for the
// routes a guide page calls, and answers 404 JSON to any other route, logged as `unstubbed` so the
// CI log shows what a page asked for. No dependency: node tests/ci/stub-front-api.mjs [port].
// The fixtures are recorded from the real API: node tests/ci/record-front-api-fixtures.mjs
import { createServer } from 'node:http'
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

const FIXTURES_DIR = join(import.meta.dirname, 'fixtures')
const PORT = Number(process.argv[2] ?? process.env.STUB_FRONT_API_PORT ?? 4107)

/**
 * Fixture files carry `{ route, method?, match?, body }`; `route` is the front-api path without query string,
 * `method` defaults to GET. Keys are `METHOD route`, each with its fixtures in file order. `match` (GOU-4710)
 * narrows a fixture to the requests whose JSON body (`match.body`) or query string (`match.params`) holds
 * those top-level values: the search page sends several searches to the same route.
 */
export const loadFixtures = (dir = FIXTURES_DIR) => {
  const fixtures = new Map()
  for (const file of readdirSync(dir).filter(name => name.endsWith('.json'))) {
    const fixture = JSON.parse(readFileSync(join(dir, file), 'utf8'))
    const key = `${fixture.method ?? 'GET'} ${fixture.route}`
    fixtures.set(key, [...(fixtures.get(key) ?? []), fixture])
  }
  return fixtures
}

const holds = (expected = {}, actual = {}) =>
  Object.entries(expected).every(([name, value]) => actual[name] === value)

/** First fixture of the key whose `match` the request satisfies; a fixture without `match` takes any. */
const findFixture = (candidates, { body, params }) =>
  candidates?.find(
    ({ match }) =>
      !match || (holds(match.body, body) && holds(match.params, params))
  )

const fixtures = loadFixtures()

// Version 3 of the method (GOU-5826), not live when the fixtures were recorded. Weights, scales, reasons and sources
// are invented.
const V3_CRITERIA = [
  ['ENERGY_EFFICIENCY_INDEX', 0.3, { worst: 61, best: 32, value: 43.9 }],
  ['WATER_CONSUMPTION', 0.2, { worst: 15.5, best: 7, value: 9.9 }],
  ['WARRANTY', 0.15, { worst: 0, best: 5, value: 2 }],
  [
    'REPAIRABILITY_OR_DURABILITY_INDEX',
    0.15,
    { worst: 0, best: 10, value: 8.5 },
  ],
  ['NOISE_LEVEL', 0.1, { worst: 49, best: 38, value: 44 }],
  [
    'CLASSE_ENERGY',
    0.05,
    { grades: { A: 5, B: 4, C: 3, D: 2, E: 1 }, grade: 'C' },
  ],
  ['POWER_CONSUMPTION_STANDBY', 0.02, { worst: 1, best: 0, value: 0.5 }],
  ['WEIGHT', 0.02, { worst: 60, best: 30 }],
  ['POWER_CONSUMPTION_OFF', 0.01, { worst: 1, best: 0, notApplicable: true }],
]
const V3_LOW_VALUE = 1.2
const V3_CONFIG = {
  methodologyVersion: 3,
  scaleRevision: 'stub-v3',
  minRealCriteriaCount: 3,
  criteriasPonderation: Object.fromEntries(
    V3_CRITERIA.map(([criterion, weight]) => [criterion, weight])
  ),
  audit: null,
  criteria: V3_CRITERIA.map(([criterion, weight, scale], index) => ({
    criterion,
    weight,
    type: 'product',
    reason: `Raison inventée pour les tests, critère ${index + 1}.`,
    sources: index
      ? [{ title: 'Source inventée', url: 'https://example.org/source' }]
      : [],
    lowValue: V3_LOW_VALUE,
    ...(scale.grades
      ? {
          scaleType: 'grades',
          grades: Object.entries(scale.grades).map(
            ([grade, relativeValue]) => ({
              grade,
              relativeValue,
            })
          ),
        }
      : {
          scaleType: 'bounds',
          worstValue: scale.worst,
          bestValue: scale.best,
        }),
  })),
}
const V3_COUNTED = V3_CRITERIA.reduce(
  (sum, [, weight, { notApplicable }]) => sum + (notApplicable ? 0 : weight),
  0
)
const V3_STATUS = {
  methodologyVersion: 3,
  currentMethodologyVersion: 3,
  scaleRevision: 'stub-v3',
  realCriteriaCount: 7,
  totalCriteriaCount: 8,
  possibleMin: 11.75,
  possibleMax: 12.15,
  criteria: V3_CRITERIA.map(([criterion, weight, scale]) => {
    if (scale.notApplicable) return { criterion, status: 'notApplicable' }
    const known = scale.grade || scale.value !== undefined
    const relativeValue = !known
      ? V3_LOW_VALUE
      : scale.grade
        ? scale.grades[scale.grade]
        : (5 * (scale.value - scale.worst)) / (scale.best - scale.worst)
    const maxPoints = (20 * weight) / V3_COUNTED
    return {
      criterion,
      status: known ? 'known' : 'unknown',
      value: scale.value,
      grade: scale.grade,
      relativeValue,
      weight: weight / V3_COUNTED,
      points: (maxPoints * relativeValue) / 5,
      maxPoints,
    }
  }),
}
/**
 * What front-api adds once the other editions are open (GOU-4382) and the recorded answers, from a site with one
 * edition, do not have: the URLs of a page in each edition, and a product without offer outside France.
 */
const alternates = (french, german = french) => ({
  'fr-FR': `https://nudger.fr/${french}`,
  'de-AT': `https://nudger.at/${german}`,
  'fr-BE': `https://nudger.be/${french}`,
})
/** Guides of an edition other than fr-FR: the trial one of fixtures/guides in de-AT, none in fr-BE. */
const editionGuides = search =>
  search.includes('de-AT')
    ? {
        guides: ['oled-oder-qled-testratgeber'],
        guideTitles: {
          'oled-oder-qled-testratgeber': 'OLED oder QLED: Testratgeber',
        },
      }
    : { guides: [], guideTitles: {} }
/**
 * As `base.variants` of front-api (GOU-5764), off when the fixtures were recorded: code, French and German colour, then
 * new and second-hand price. None in fr-BE, which stands for a site with the variants off.
 */
const S25_VARIANTS = {
  128: [
    ['8806095851143', 'BLUE', 'Bleu clair', 'Blau', 449.98, 408],
    ['8806095852393', 'BLUE', 'Bleu nuit', 'Blau', 469, 399],
    ['8806095815565', 'SILVER', 'Argent', 'Silber', undefined, 415],
    ['8806095851136', 'GREEN', 'Vert', 'Grün'],
  ],
  256: [
    ['8806095852256', 'BLUE', 'Bleu clair', 'Blau', 539, 455],
    ['8806095815534', 'BLUE', 'Bleu nuit', 'Blau', 525],
    ['8806095852263', 'SILVER', 'Argent', 'Silber', 549],
    ['8806095851150', 'GREEN', 'Vert', 'Grün', 559, 470],
  ],
  512: [
    ['8806095815541', 'BLUE', 'Bleu nuit', 'Blau', 629],
    ['8806095815558', undefined, undefined, undefined, 649, 580],
  ],
}
/** A phone with five capacities, wider than a phone screen, and prices of four digits (GOU-5979). */
const WIDE_GTIN = 8806095999999
const WIDE_PRICE = 1319.23
const WIDE_VARIANTS = Object.fromEntries(
  [64, 128, 256, 512, 1024].map((storage, index) => [
    storage,
    [
      [
        String(WIDE_GTIN + index),
        'BLUE',
        'Bleu nuit',
        'Blau',
        WIDE_PRICE + index,
        WIDE_PRICE + index,
      ],
      [
        String(WIDE_GTIN + 10 + index),
        'SILVER',
        'Argent',
        'Silber',
        WIDE_PRICE + 10 + index,
      ],
    ],
  ])
)
const s25Slug = gtin => `/smartphones/${gtin}-galaxy-s25-smartphone`
const withVariants = table => (body, isFrance, search) => ({
  ...body,
  base: {
    ...body.base,
    ...(!search.includes('fr-BE') && {
      variants: {
        count: Object.values(table).flat().length,
        linesOnly: false,
        lines: Object.entries(table).map(([storage, variants]) => ({
          storage: Number(storage),
          variants: variants.map(
            ([gtin, color, french, german, newPrice, usedPrice]) => ({
              gtin,
              fullSlug: s25Slug(gtin),
              color,
              // As the vocabulary of smartphones.yml, where "argent" and "vert" only name the colour
              shade: color === 'BLUE' ? french.toLowerCase() : undefined,
              colorLabel: search.includes('de-AT') ? german : french,
              newPrice,
              usedPrice,
              current: Number(gtin) === body.gtin,
            })
          ),
        })),
      },
    }),
  },
})
const withS25Variants = withVariants(S25_VARIANTS)
const withWideVariants = withVariants(WIDE_VARIANTS)
const [s25] = fixtures.get('GET /products/8806095851143')
/** The recorded page under another GTIN. */
const addS25Page = (gtin, offers = s25.body.offers) =>
  fixtures.set(`GET /products/${gtin}`, [
    {
      ...s25,
      body: {
        ...s25.body,
        gtin,
        slug: s25Slug(gtin).split('/').pop(),
        fullSlug: s25Slug(gtin),
        base: { ...s25.body.base, gtin },
        offers,
      },
    },
  ])
// The next variant, reached by a swatch.
addS25Page(8806095852393)
addS25Page(WIDE_GTIN, {
  ...s25.body.offers,
  bestNewOffer: { ...s25.body.offers.bestNewOffer, price: WIDE_PRICE },
  bestOccasionOffer: {
    ...s25.body.offers.bestOccasionOffer,
    price: WIDE_PRICE,
  },
})
/**
 * Used offers of the first cards (GOU-5775): the recorded ones are all new. In order: new and used, used alone,
 * refurbished alone, new and refurbished. A card without a new offer keeps its price and its merchant, which
 * edition-ssr-calls.spec.ts reads on the first three. The last two, new and used then new alone, have on each line
 * the trend and the menu of the other offers, which take the room of the merchant (GOU-5786); their new price has
 * four digits. A trend shows only when it names the merchant of the offer: the recorded ones name none.
 */
const withUsedOffers = (card, index) => {
  const { bestNewOffer, newTrend, offersByCondition, ...offers } = card.offers
  const fresh = { bestNewOffer, newTrend, offersByCondition }
  const used = (condition, price) => ({
    ...bestNewOffer,
    condition,
    ...(price && {
      datasourceName: 'electrodepot.fr',
      price,
      shortPrice: String(price),
    }),
  })
  const trend = ({ price, datasourceName }) => ({
    ...newTrend,
    trend: 'PRICE_DECREASE',
    actualPrice: price,
    lastPrice: price + 20,
    variation: -20,
    lastPriceDatasourceName: datasourceName,
  })
  const withOthers = offer => [
    offer,
    { ...offer, price: offer.price + 30, url: `${offer.url}-other` },
  ]
  const dearNew = { ...bestNewOffer, price: 1469.99, shortPrice: '1470' }
  const usedOffer = used('OCCASION', 395.99)
  const crowdedNew = {
    bestPrice: dearNew,
    bestNewOffer: dearNew,
    newTrend: trend(dearNew),
    offersByCondition: { NEW: withOthers(dearNew) },
  }
  const variants = [
    { ...offers, ...fresh, bestOccasionOffer: used('OCCASION', 1299.99) },
    { ...offers, bestOccasionOffer: used('OCCASION') },
    { ...offers, bestOccasionOffer: used('REFURBISHED') },
    { ...offers, ...fresh, bestOccasionOffer: used('REFURBISHED', 119.9) },
    {
      ...offers,
      ...crowdedNew,
      bestPrice: usedOffer,
      bestOccasionOffer: usedOffer,
      occasionTrend: trend(usedOffer),
      offersByCondition: {
        ...crowdedNew.offersByCondition,
        OCCASION: withOthers(usedOffer),
      },
    },
    { ...offers, ...crowdedNew },
  ]
  return variants[index] ? { ...card, offers: variants[index] } : card
}
// As front-api for de-AT: the longest names of category, which the French fixtures do not have (GOU-5949).
const GERMAN_TITLES = {
  tv: 'Fernseher',
  oven: 'Backöfen',
  dishwasher: 'Geschirrspüler',
  'washing-machine': 'Waschmaschinen',
  refrigerator: 'Kühlschränke',
  'wine-cooler': 'Weinkühlschränke',
  'air-conditioner': 'Klimageräte',
  freezer: 'Gefriergeräte',
}
const EDITION_DATA = {
  '/products/cards': body => ({
    ...body,
    products: {
      ...body.products,
      data: body.products.data.map(withUsedOffers),
    },
  }),
  '/products/8806095851143': withS25Variants,
  '/products/8806095852393': withS25Variants,
  [`/products/${WIDE_GTIN}`]: withWideVariants,
  // The titles of the guides come from the list, the detail of a category has none (GOU-5359).
  '/category': (body, isFrance, search) =>
    isFrance
      ? body
      : body.map(vertical => ({
          ...vertical,
          ...(search.includes('de-AT') &&
            GERMAN_TITLES[vertical.id] && {
              verticalHomeTitle: GERMAN_TITLES[vertical.id],
            }),
          ...(vertical.id === 'tv' && editionGuides(search)),
        })),
  '/category/tv': (body, isFrance, search) => ({
    ...body,
    ...(!isFrance && editionGuides(search)),
    alternates: alternates('televiseurs'),
    // As impactscore.reserved-places-verticals of beta (GOU-5766), empty when the fixtures were recorded. The other
    // categories keep the rule off.
    impactScoreConfig: {
      ...body.impactScoreConfig,
      reservedPlaces: { places: 10, minRealWeightCoverage: 0.8 },
    },
  }),
  // Version 3 on the category: the other dishwasher is then a product of version 2 in a category of version 3.
  '/category/dishwasher': body => ({
    ...body,
    impactScoreConfig: { ...body.impactScoreConfig, ...V3_CONFIG },
  }),
  // Every recorded partner is of the French market (GOU-5367).
  '/partners/affiliation': (body, isFrance) => (isFrance ? body : []),
  '/products/8718863041000': body => ({
    ...body,
    base: {
      ...body.base,
      alternates: alternates(body.fullSlug.replace(/^\//, '')),
    },
  }),
  '/products/8718863046678': (body, isFrance) => ({
    ...body,
    base: {
      ...body.base,
      indexable: isFrance,
      // As `base.nearModel` of front-api (GOU-5753), off when the fixtures were recorded.
      nearModel: {
        confidence: 'UNPROVEN',
        gtin: 8718863041000,
        bestName: 'PHILIPS 40PFS6009/12',
        fullSlug:
          '/televiseurs/8718863041000-television-philips-40pfs600912-2024',
      },
    },
  }),
  '/products/7333394156125': body => ({
    ...body,
    base: {
      ...body.base,
      nearModel: {
        confidence: 'CONTRADICTED',
        gtin: 7333394145372,
        bestName: 'ELECTROLUX E62LB200S 911572124',
        fullSlug:
          '/lave-vaisselles/7333394145372-lave-vaisselle-electrolux-e62lb200s',
        difference: {
          kind: 'MEASURE',
          key: 'PLACE_SETTINGS',
          name: 'Capacité',
          value: '14',
          otherValue: '13',
          unit: 'couverts',
        },
      },
    },
    // The history of the score shows from version 3 of the method, not live when the fixtures were recorded (GOU-5827).
    // The other dishwasher stays under version 2.
    scores: {
      ...body.scores,
      // The recorded product has no warranty; version 3 knows one.
      scores: {
        ...body.scores.scores,
        WARRANTY: {
          ...body.scores.scores.NOISE_LEVEL,
          id: 'WARRANTY',
          name: 'Garantie',
          value: 2,
          absoluteValue: '2',
          relativ: { value: 2 },
          absolute: { min: 1, max: 10, avg: 2.1, stdDev: 0.9, value: 2 },
          on20: 8,
        },
      },
      impactScore: {
        ...body.scores.impactScore,
        ...V3_STATUS,
      },
    },
  }),
}
/** No source is open for Belgium: no product has an offer there, whatever the route (GOU-5344). */
const NO_OFFERS = {
  offersCount: 0,
  hasOccasions: false,
  offersByCondition: {},
}
const withoutOffers = body =>
  JSON.parse(JSON.stringify(body), (key, value) =>
    key === 'offers' && value ? NO_OFFERS : value
  )
const addEditionData = (url, body) =>
  EDITION_DATA[url.pathname]?.(
    body,
    !/de-AT|fr-BE/.test(url.search),
    url.search
  ) ?? body

const withEditionData = (url, body) => {
  const answer = addEditionData(url, body)
  return url.searchParams.get('edition') === 'fr-BE' &&
    url.pathname.startsWith('/products')
    ? withoutOffers(answer)
    : answer
}

const send = (res, status, body) => {
  res.writeHead(status, { 'content-type': 'application/json' })
  res.end(JSON.stringify(body))
}

const readJson = async req => {
  const chunks = []
  for await (const chunk of req) {
    chunks.push(chunk)
  }
  try {
    const parsed = JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}')
    return parsed && typeof parsed === 'object' ? parsed : {}
  } catch {
    return {}
  }
}

createServer(async (req, res) => {
  const url = new URL(req.url ?? '/', 'http://stub')
  const key = `${req.method} ${url.pathname}`
  const fixture = findFixture(fixtures.get(key), {
    body: req.method === 'GET' ? {} : await readJson(req),
    params: Object.fromEntries(url.searchParams),
  })
  if (fixture) {
    console.log(`[stub-front-api] 200 ${req.method} ${req.url}`)
    send(res, 200, withEditionData(url, fixture.body))
    return
  }
  console.log(`[stub-front-api] unstubbed ${req.method} ${req.url}`)
  send(res, 404, { status: 404, error: 'Not stubbed', path: url.pathname })
}).listen(PORT, '127.0.0.1', () => {
  console.log(
    `[stub-front-api] listening on 127.0.0.1:${PORT}, routes: ${[...fixtures.keys()].join(', ')}`
  )
})
