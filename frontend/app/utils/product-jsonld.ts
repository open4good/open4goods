import { resolveAttributeValueLabelByKey } from './_product-attributes'
import { selectPublishableMpn } from './product-mpn'

export type JsonLdValue =
  | string
  | number
  | boolean
  | null
  | undefined
  | JsonLdValue[]
  | { [key: string]: JsonLdValue }

export interface ProductJsonLdBreadcrumb {
  title: string
  link?: string
}

export interface ProductJsonLdSiteInfo {
  url: string
  name: string
}

export interface ProductJsonLdLabels {
  impactScore: string
  repairabilityIndex: string
  sparePartsAvailability: string
  softwareUpdates: string
  warranty: string
  screenSize: string
  displayTechnology: string
  resolution: string
  frequency: string
  hdmiPorts: string
  usbPorts: string
  wifi: string
  wifiStandards: string
  bluetooth: string
  bluetoothVersion: string
  operatingSystem: string
  releaseYear: string
  color: string
  energySdr: string
  energyHdr: string
  /** Unit of the storage in the name of a ProductGroup ("Go"). */
  storageUnit: string
}

/**
 * What the JSON-LD reads of `base.productGroup` (ADR 0031, GOU-5765): front-api
 * only sends it in a category whose variants go to Google (`variants.google`).
 */
export interface ProductJsonLdGroup {
  id?: string | null
  name?: string | null
  storage?: number | null
  variants?: Array<{
    gtin?: string | null
    fullSlug?: string | null
    shade?: string | null
    current?: boolean | null
  }> | null
}

export interface ProductJsonLdInput {
  product: {
    gtin?: number | string | null
    slug?: string | null
    fullSlug?: string | null
    names?: {
      displayName?: string | null
      seoName?: string | null
      metaDescription?: string | null
      ogDescription?: string | null
      pageTitle?: string | null
    } | null
    base?: {
      bestName?: string | null
      vertical?: string | null
      externalIds?: {
        mpn?: Set<string> | string[] | null
        sku?: Set<string> | string[] | null
      } | null
      coverImagePath?: string | null
      productGroup?: ProductJsonLdGroup | null
      gtinInfo?: {
        countryCode?: string | null
        countryName?: string | null
      } | null
    } | null
    identity?: {
      brand?: string | null
      model?: string | null
      bestName?: string | null
    } | null
    resources?: {
      coverImagePath?: string | null
      externalCover?: string | null
      images?: Array<{
        url?: string | null
        originalUrl?: string | null
      }> | null
      videos?: Array<{
        url?: string | null
        contentUrl?: string | null
        embedUrl?: string | null
        name?: string | null
        title?: string | null
        description?: string | null
        thumbnailUrl?: string | null
        uploadDate?: string | null
        duration?: string | null
        timeStamp?: number | null
        fileName?: string | null
        mimeType?: string | null
      }> | null
    } | null
    offers?: {
      offersCount?: number | null
      headlineOffer?: {
        condition?: string | null
        currency?: string | null
      } | null
      offersByCondition?: Record<
        string,
        Array<{
          url?: string | null
          price?: number | null
          currency?: string | null
          condition?: string | null
          datasourceName?: string | null
          shippingCost?: number | null
          shippingTimeDays?: number | null
          quantityInStock?: number | null
          timeStamp?: number | null
        }>
      > | null
    } | null
    scores?: {
      ecoscore?: {
        absolute?: {
          value?: number | null
        } | null
      } | null
    } | null
    attributes?: {
      referentialAttributes?: Record<string, string> | null
      indexedAttributes?: Record<
        string,
        {
          value?: string | null
          label?: string | null
          numericValue?: number | null
        }
      > | null
    } | null
  }
  productTitle: string
  canonicalUrl: string
  locale: string
  breadcrumbs: ProductJsonLdBreadcrumb[]
  site: ProductJsonLdSiteInfo
  category?: string | null
  imageUrls?: string[]
  /** Fallback of the Product description, used only without a meta description. */
  punchline?: string | null
  impactScore?: number | null
  labels?: ProductJsonLdLabels
}

const isNonEmptyString = (value: unknown): value is string =>
  typeof value === 'string' && value.trim().length > 0

const normalizeString = (value: unknown): string | undefined =>
  isNonEmptyString(value) ? value.trim() : undefined

const DEFAULT_LABELS: ProductJsonLdLabels = {
  impactScore: 'Nudger Impact Score',
  repairabilityIndex: 'Indice de reparabilite',
  sparePartsAvailability: 'Disponibilite pieces detachees',
  softwareUpdates: 'Mises a jour logicielles',
  warranty: 'Garantie',
  screenSize: 'Taille ecran',
  displayTechnology: "Technologie d'affichage",
  resolution: 'Resolution',
  frequency: 'Frequence',
  hdmiPorts: 'Ports HDMI',
  usbPorts: 'Ports USB',
  wifi: 'Wi-Fi',
  wifiStandards: 'Standards Wi-Fi',
  bluetooth: 'Bluetooth',
  bluetoothVersion: 'Version Bluetooth',
  operatingSystem: 'OS / Plateforme',
  releaseYear: 'Annee de sortie',
  color: 'Couleur',
  energySdr: 'Etiquette energie (SDR)',
  energyHdr: 'Etiquette energie (HDR)',
  storageUnit: 'Go',
}

const normalizeAttributeKey = (value: string): string =>
  value
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[^A-Za-z0-9]/g, '')
    .toUpperCase()

const normalizeSet = (value?: Set<string> | string[] | null): string[] => {
  if (!value) {
    return []
  }

  if (Array.isArray(value)) {
    return value.filter(isNonEmptyString)
  }

  return Array.from(value).filter(isNonEmptyString)
}

export const compactJsonLd = (value: JsonLdValue): JsonLdValue | undefined => {
  if (value === null || value === undefined) {
    return undefined
  }

  if (typeof value === 'string') {
    return value.trim().length ? value : undefined
  }

  if (Array.isArray(value)) {
    const entries = value
      .map(item => compactJsonLd(item))
      .filter((item): item is JsonLdValue => item !== undefined)
    return entries.length ? entries : undefined
  }

  if (typeof value === 'object') {
    const entries = Object.entries(value).reduce<Record<string, JsonLdValue>>(
      (acc, [key, entry]) => {
        const normalized = compactJsonLd(entry)
        if (normalized !== undefined) {
          acc[key] = normalized
        }
        return acc
      },
      {}
    )

    return Object.keys(entries).length ? entries : undefined
  }

  return value
}

const resolveAttributeValue = (
  referentialAttributes: Record<string, string>,
  indexedAttributes: Record<string, { numericValue?: number | null }>,
  keys: string[]
): string | number | undefined => {
  const normalizedIndexed = Object.entries(indexedAttributes).reduce(
    (acc, [key, value]) => {
      acc.set(normalizeAttributeKey(key), value)
      return acc
    },
    new Map<string, { numericValue?: number | null }>()
  )

  const normalizedReferential = Object.entries(referentialAttributes).reduce(
    (acc, [key, value]) => {
      acc.set(normalizeAttributeKey(key), value)
      return acc
    },
    new Map<string, string>()
  )

  for (const key of keys) {
    const indexed =
      indexedAttributes[key]?.numericValue ??
      normalizedIndexed.get(normalizeAttributeKey(key))?.numericValue
    if (typeof indexed === 'number') {
      return indexed
    }

    const referential =
      referentialAttributes[key] ??
      normalizedReferential.get(normalizeAttributeKey(key))
    if (isNonEmptyString(referential)) {
      return referential
    }
  }

  return undefined
}

const normalizeMetricDimension = (
  value: string | number | undefined
): number | string | undefined => {
  if (typeof value === 'number') {
    if (!Number.isFinite(value) || value <= 0) {
      return undefined
    }

    // Indexed lengths are stored in cm (GOU-2707): emitted as is, with the CMT unit code.
    return value
  }

  return normalizeString(value)
}

const toAbsoluteUrl = (origin: string, value: string): string | undefined => {
  try {
    return new URL(value, origin).toString()
  } catch (error) {
    if (import.meta.dev) {
      console.warn('Failed to build absolute URL for product JSON-LD.', error)
    }
    return undefined
  }
}

const isAffiliationRedirectUrl = (origin: string, value: string): boolean => {
  try {
    const siteUrl = new URL(origin)
    const candidateUrl = new URL(value, siteUrl)

    return (
      candidateUrl.origin === siteUrl.origin &&
      candidateUrl.pathname.startsWith('/contrib/')
    )
  } catch {
    return false
  }
}

const resolveImageUrls = (origin: string, input?: string[]): string[] => {
  if (!input?.length) {
    return []
  }

  const seen = new Set<string>()
  const resolved: string[] = []

  for (const candidate of input) {
    const normalized = normalizeString(candidate)
    if (!normalized) {
      continue
    }

    // Force absolute URL using origin
    const absolute = normalized.startsWith('http')
      ? normalized
      : (toAbsoluteUrl(origin, normalized) ?? normalized)

    if (seen.has(absolute)) {
      continue
    }

    seen.add(absolute)
    resolved.push(absolute)
  }

  return resolved
}

const PROVIDER_EMBED_PATTERNS = [
  'youtube.com/embed/',
  'youtu.be/',
  'player.vimeo.com/video/',
  'dailymotion.com/embed/',
]

const isProviderVideoUrl = (value: string): boolean => {
  const lower = value.toLowerCase()
  return PROVIDER_EMBED_PATTERNS.some(pattern => lower.includes(pattern))
}

const toIsoDate = (value: string | number | null | undefined) => {
  if (isNonEmptyString(value)) {
    const parsed = new Date(value)
    return Number.isNaN(parsed.getTime()) ? value.trim() : parsed.toISOString()
  }

  if (typeof value === 'number' && Number.isFinite(value) && value > 0) {
    return new Date(value).toISOString()
  }

  return undefined
}

const buildVideoObjects = (
  origin: string,
  videos: NonNullable<
    NonNullable<ProductJsonLdInput['product']['resources']>['videos']
  >
): Array<Record<string, JsonLdValue>> => {
  return videos
    .map(video => {
      const explicitContentUrl = normalizeString(video.contentUrl)
      const explicitEmbedUrl = normalizeString(video.embedUrl)
      const sourceUrl = normalizeString(video.url)
      const resolvedSourceUrl = sourceUrl
        ? sourceUrl.startsWith('http')
          ? sourceUrl
          : toAbsoluteUrl(origin, sourceUrl)
        : undefined
      const contentUrl = explicitContentUrl
        ? explicitContentUrl.startsWith('http')
          ? explicitContentUrl
          : toAbsoluteUrl(origin, explicitContentUrl)
        : resolvedSourceUrl && !isProviderVideoUrl(resolvedSourceUrl)
          ? resolvedSourceUrl
          : undefined
      const embedUrl = explicitEmbedUrl
        ? explicitEmbedUrl.startsWith('http')
          ? explicitEmbedUrl
          : toAbsoluteUrl(origin, explicitEmbedUrl)
        : resolvedSourceUrl && isProviderVideoUrl(resolvedSourceUrl)
          ? resolvedSourceUrl
          : undefined
      const thumbnailUrl = normalizeString(video.thumbnailUrl)
      const resolvedThumbnail = thumbnailUrl
        ? thumbnailUrl.startsWith('http')
          ? thumbnailUrl
          : toAbsoluteUrl(origin, thumbnailUrl)
        : undefined
      const name =
        normalizeString(video.name) ??
        normalizeString(video.title) ??
        normalizeString(video.fileName)
      const uploadDate = toIsoDate(video.uploadDate ?? video.timeStamp)

      if (!name || !resolvedThumbnail || !uploadDate) {
        return null
      }

      return compactJsonLd({
        '@type': 'VideoObject',
        name,
        description: normalizeString(video.description),
        thumbnailUrl: [resolvedThumbnail],
        uploadDate,
        duration: normalizeString(video.duration),
        contentUrl,
        embedUrl,
      }) as Record<string, JsonLdValue> | undefined
    })
    .filter((entry): entry is Record<string, JsonLdValue> => Boolean(entry))
}

const resolveOfferItemCondition = (condition: string | null | undefined) => {
  switch (condition) {
    case 'NEW':
      return 'https://schema.org/NewCondition'
    case 'OCCASION':
    case 'USED':
      return 'https://schema.org/UsedCondition'
    case 'REFURBISHED':
      return 'https://schema.org/RefurbishedCondition'
    default:
      return undefined
  }
}

export const buildOfferList = (
  origin: string,
  offersByCondition: Record<
    string,
    Array<{
      url?: string | null
      price?: number | null
      currency?: string | null
      condition?: string | null
      datasourceName?: string | null
      shippingCost?: number | null
      shippingTimeDays?: number | null
      quantityInStock?: number | null
      timeStamp?: number | null
    }>
  >
): Array<Record<string, JsonLdValue>> => {
  const DEFAULT_VALID_DAYS = 10

  const offers = Object.values(offersByCondition)
    .flat()
    .filter(
      offer => typeof offer?.price === 'number' && isNonEmptyString(offer?.url)
    )
    .map(offer => {
      const url = normalizeString(offer.url)
      const currency = normalizeString(offer.currency)

      // The DTO only exposes stock as a quantity: an unknown stock must not be
      // advertised as InStock, so the availability is simply omitted.
      const availability =
        typeof offer.quantityInStock === 'number'
          ? offer.quantityInStock > 0
            ? 'https://schema.org/InStock'
            : 'https://schema.org/OutOfStock'
          : undefined

      // Aligned on the real freshness of the offer; without a timestamp we
      // cannot claim any validity, so the property is omitted.
      const priceValidUntil =
        typeof offer.timeStamp === 'number' && offer.timeStamp > 0
          ? (() => {
              const validUntil = new Date(offer.timeStamp)
              validUntil.setDate(validUntil.getDate() + DEFAULT_VALID_DAYS)
              return validUntil.toISOString().split('T')[0]
            })()
          : undefined

      const shippingDetails =
        typeof offer.shippingCost === 'number' && currency
          ? {
              '@type': 'OfferShippingDetails',
              shippingRate: {
                '@type': 'MonetaryAmount',
                value: offer.shippingCost,
                currency,
              },
              shippingDestination: {
                '@type': 'DefinedRegion',
                addressCountry: 'FR',
              },
              ...(typeof offer.shippingTimeDays === 'number'
                ? {
                    deliveryTime: {
                      '@type': 'ShippingDeliveryTime',
                      transitTime: {
                        '@type': 'QuantitativeValue',
                        minValue: offer.shippingTimeDays,
                        maxValue: offer.shippingTimeDays,
                        unitCode: 'DAY',
                      },
                    },
                  }
                : {}),
            }
          : undefined

      return {
        '@type': 'Offer',
        url: url
          ? isAffiliationRedirectUrl(origin, url)
            ? undefined
            : url.startsWith('http')
              ? url
              : toAbsoluteUrl(origin, url)
          : undefined,
        price: offer.price,
        priceCurrency: currency,
        priceValidUntil,
        availability,
        itemCondition: resolveOfferItemCondition(offer.condition),
        seller: {
          '@type': 'Organization',
          name: normalizeString(offer.datasourceName),
        },
        shippingDetails,
      }
    })

  return offers
}

const NEW_CONDITION = 'https://schema.org/NewCondition'
const OUT_OF_STOCK = 'https://schema.org/OutOfStock'

/**
 * Offers summarised by the AggregateOffer price range (lowPrice, highPrice,
 * offerCount): the offers of the headline offer's condition bucket (GOU-4562),
 * in its currency. The headline offer is the one the top of the page puts
 * forward and the Google CSS input describes, read from `offers.headlineOffer`,
 * never recomputed here. Its bucket is new, or every second-hand condition,
 * refurbished included (GOU-4579), as `OfferFreshnessService` of front-api does
 * for the CSS input: both give the same range and count. An offer without
 * condition joins no bucket. Offers known to be out of stock are left out of
 * the range; most feeds give no stock quantity: such an offer is still the
 * price the page shows, so it counts (its availability stays omitted). Without
 * a headline condition (a payload older than the field), the new offers are
 * summarised as before.
 * The set is never empty when offers exist, because Google requires lowPrice
 * on every AggregateOffer: it falls back to any offer not known to be out of
 * stock, then to every listed offer.
 * `OfferFreshnessService.priceRangeOffers` of front-api is its copy for the
 * price range of the meta description (GOU-4775), so the meta and
 * lowPrice/highPrice agree: change both together.
 */
const selectAggregatedOffers = (
  offers: Array<Record<string, JsonLdValue>>,
  headline?: { condition?: string | null; currency?: string | null } | null
): Array<Record<string, JsonLdValue>> => {
  const headlineItemCondition = resolveOfferItemCondition(headline?.condition)
  if (headlineItemCondition) {
    const isNewHeadline = headlineItemCondition === NEW_CONDITION
    const currency = normalizeString(headline?.currency)
    const sameBucket = offers.filter(
      offer =>
        offer.itemCondition !== undefined &&
        (offer.itemCondition === NEW_CONDITION) === isNewHeadline &&
        (!currency || offer.priceCurrency === currency)
    )
    const available = sameBucket.filter(
      offer => offer.availability !== OUT_OF_STOCK
    )
    if (available.length > 0) {
      return available
    }
    if (sameBucket.length > 0) {
      return sameBucket
    }
  }

  const notOutOfStock = offers.filter(
    offer => offer.availability !== OUT_OF_STOCK
  )
  const newOffers = notOutOfStock.filter(
    offer => offer.itemCondition === NEW_CONDITION
  )

  if (newOffers.length > 0) {
    return newOffers
  }

  return notOutOfStock.length > 0 ? notOutOfStock : offers
}

/**
 * Colour of the Product (GOU-5841): the shade of the variant of the page,
 * written as in the Google CSS feed (`CssProductInputMapper.shadeLabel`:
 * « BLEU NUIT » gives « Bleu nuit »), else the label of `COLOR` in the page
 * language. Never the value code (`BLUE`): without a label, no colour.
 */
const resolveProductColor = (
  product: ProductJsonLdInput['product']
): string | undefined => {
  const shade = normalizeString(
    product.base?.productGroup?.variants?.find(variant => variant.current)
      ?.shade
  )?.toLocaleLowerCase('fr')
  if (shade) {
    return shade.charAt(0).toLocaleUpperCase('fr') + shade.slice(1)
  }

  return (
    resolveAttributeValueLabelByKey(
      product,
      'COLOR',
      product.attributes?.indexedAttributes?.COLOR?.value
    ) ?? undefined
  )
}

/**
 * The ProductGroup of a smartphone line (ADR 0031, § 6, GOU-5765), in the
 * multi-page form of Google's product variants: every page of the line
 * repeats the same group, with no `url`; `hasVariant` points at the Product
 * node of the page and lists the other variant heads by their URL. The
 * Product node ties back with `isVariantOf` and `inProductGroupWithID`, equal
 * to `productGroupID`. Absent without a group of two variants or more with an
 * ID: the page then serves the same JSON-LD as before.
 */
const buildProductGroup = (
  input: ProductJsonLdInput,
  productId: string,
  brandName: string | undefined,
  storageUnit: string
): Record<string, JsonLdValue> | undefined => {
  const group = input.product.base?.productGroup
  const groupId = normalizeString(group?.id)
  const variants = group?.variants ?? []
  if (!group || !groupId || variants.length < 2) {
    return undefined
  }

  const seen = new Set<string>()
  const hasVariant: JsonLdValue[] = []
  let currentListed = false
  for (const variant of variants) {
    if (variant.current) {
      if (!currentListed) {
        hasVariant.push({ '@id': productId })
        currentListed = true
      }
      continue
    }
    const path = normalizeString(variant.fullSlug)
    const url = path ? toAbsoluteUrl(input.site.url, path) : undefined
    if (!url || url === input.canonicalUrl || seen.has(url)) {
      continue
    }
    seen.add(url)
    hasVariant.push({ '@type': 'Product', url })
  }
  if (!currentListed) {
    hasVariant.unshift({ '@id': productId })
  }
  if (hasVariant.length < 2) {
    return undefined
  }

  const storage =
    typeof group.storage === 'number' && Number.isFinite(group.storage)
      ? `${group.storage} ${storageUnit}`
      : undefined
  const name = [brandName, normalizeString(group.name), storage]
    .filter(isNonEmptyString)
    .join(' ')

  return {
    '@type': 'ProductGroup',
    '@id': `${input.canonicalUrl}#productgroup`,
    name: name || normalizeString(input.productTitle),
    brand: brandName ? { '@type': 'Brand', name: brandName } : undefined,
    productGroupID: groupId,
    variesBy: ['https://schema.org/color'],
    hasVariant,
  }
}

export const buildProductJsonLdGraph = (
  input: ProductJsonLdInput
): Record<string, JsonLdValue> | null => {
  const { product, productTitle } = input
  const labels = { ...DEFAULT_LABELS, ...(input.labels ?? {}) }
  const productId = `${input.canonicalUrl}#product`
  const breadcrumbId = `${input.canonicalUrl}#breadcrumb`
  const webpageId = `${input.canonicalUrl}#webpage`

  const referentialAttributes = product.attributes?.referentialAttributes ?? {}
  const indexedAttributes = product.attributes?.indexedAttributes ?? {}

  const gtinValue =
    product.gtin ??
    (typeof product.gtin === 'number' ? product.gtin : undefined)
  const gtin13 = gtinValue ? String(gtinValue).padStart(13, '0') : undefined

  const images = resolveImageUrls(input.site.url, input.imageUrls ?? [])

  const offersByCondition = product.offers?.offersByCondition ?? {}
  const offers = buildOfferList(input.site.url, offersByCondition)
  const aggregatedOffers = selectAggregatedOffers(
    offers,
    product.offers?.headlineOffer
  )
  const offerPrices = aggregatedOffers
    .map(offer => offer.price)
    .filter((price): price is number => typeof price === 'number')

  const offerCurrency = [...aggregatedOffers, ...offers]
    .map(offer => offer.priceCurrency)
    .find(isNonEmptyString)
  // No itemCondition on the AggregateOffer: a bucket may mix used and
  // refurbished offers. Each Offer carries its own: the headline offer has the
  // state of the buy box and of the Google CSS input.
  // Google rejects an AggregateOffer without lowPrice or priceCurrency
  // (Product snippets, critical issue): it is emitted complete or not at all.
  const aggregateOffer =
    offerPrices.length > 0 && offerCurrency
      ? {
          '@type': 'AggregateOffer',
          priceCurrency: offerCurrency,
          offerCount: aggregatedOffers.length,
          lowPrice: Math.min(...offerPrices),
          highPrice: Math.max(...offerPrices),
          offers,
        }
      : undefined

  const rawAdditionalProperty = compactJsonLd([
    input.impactScore != null
      ? {
          '@type': 'PropertyValue',
          name: labels.impactScore,
          value: input.impactScore,
          maxValue: 20,
        }
      : undefined,

    {
      '@type': 'PropertyValue',
      name: labels.repairabilityIndex,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'REPAIRABILITY_INDEX',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.sparePartsAvailability,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'MINAVAILABILITYSPAREPARTSYEARS',
      ]),
      unitText: 'ans',
    },
    {
      '@type': 'PropertyValue',
      name: labels.softwareUpdates,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'MINAVAILABILITYSOFTWAREUPDATESYEARS',
      ]),
      unitText: 'ans',
    },
    {
      '@type': 'PropertyValue',
      name: labels.warranty,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'WARRANTY',
      ]),
      unitText: 'ans',
    },
    {
      '@type': 'PropertyValue',
      name: labels.screenSize,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'DIAGONALE_POUCES',
      ]),
      unitText: 'in',
    },
    {
      '@type': 'PropertyValue',
      name: labels.displayTechnology,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'DISPLAY_TECHNOLOGY',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.resolution,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        "RÉSOLUTION DE L'ÉCRAN",
        'RESOLUTION',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.frequency,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'TAUX DE RAFRAÎCHISSEMENT NATIF',
        'FREQUENCY_RATE',
      ]),
      unitText: 'Hz',
    },
    {
      '@type': 'PropertyValue',
      name: labels.hdmiPorts,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'HDMI_PORTS_QUANTITY',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.usbPorts,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'QUANTITÉ DE PORTS USB 2.0',
        'QUANTITE DE PORTS USB 2.0',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.wifi,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'WIFI',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.wifiStandards,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'STANDARDS WIFI',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.bluetooth,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'BLUETOOTH',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.bluetoothVersion,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'MODÈLE DU BLUETOOTH',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.operatingSystem,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        "SYSTÈME D'EXPLOITATION INSTALLÉ",
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.releaseYear,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'YEAR',
      ]),
    },
    {
      '@type': 'PropertyValue',
      name: labels.color,
      value: resolveAttributeValue(referentialAttributes, indexedAttributes, [
        'COULEUR GENERIQUE',
        'NOM DE LA COULEUR',
      ]),
    },
  ])

  const additionalProperty = (
    Array.isArray(rawAdditionalProperty) ? rawAdditionalProperty : []
  ).filter(
    (item: JsonLdValue) =>
      item &&
      typeof item === 'object' &&
      !Array.isArray(item) &&
      (item as Record<string, JsonLdValue>).value !== undefined &&
      (item as Record<string, JsonLdValue>).value !== null
  ) as JsonLdValue

  const energyDetails = compactJsonLd(
    [
      {
        key: 'CLASSE_ENERGY_SDR',
        label: labels.energySdr,
      },
      {
        key: 'CLASSE_ENERGY_HDR',
        label: labels.energyHdr,
      },
    ]
      .map(({ key, label }) => {
        const category = referentialAttributes[key]
        if (!isNonEmptyString(category)) {
          return undefined
        }

        return {
          '@type': 'EnergyConsumptionDetails',
          name: label,
          energyEfficiencyScaleMin:
            'https://schema.org/EUEnergyEfficiencyCategoryG',
          energyEfficiencyScaleMax:
            'https://schema.org/EUEnergyEfficiencyCategoryA',
          hasEnergyEfficiencyCategory: `https://schema.org/EUEnergyEfficiencyCategory${category}`,
        }
      })
      .filter(Boolean)
  ) as JsonLdValue

  const webPageEntry = {
    '@type': 'WebPage',
    '@id': webpageId,
    url: input.canonicalUrl,
    name: productTitle,
    inLanguage: input.locale,
    isPartOf: {
      '@type': 'WebSite',
      '@id': `${input.site.url}#website`,
      url: input.site.url,
      name: input.site.name,
    },
    // Only points at the Product node when it is emitted (see the graph below).
    mainEntity: aggregateOffer ? { '@id': productId } : undefined,
  }

  // Schema.org BreadcrumbList items must not share an `item` URL (e.g. a
  // brand crumb whose hash-filtered link collapses to the same page as the
  // category crumb once resolved) — dedupe before assigning positions.
  const breadcrumbSeenUrls = new Set<string>()
  const breadcrumbItems = input.breadcrumbs
    .filter(crumb => crumb.link && isNonEmptyString(crumb.title))
    .map(crumb => ({
      name: crumb.title,
      item: crumb.link ? toAbsoluteUrl(input.site.url, crumb.link) : undefined,
    }))
    .filter(entry => {
      if (!entry.item) {
        return true
      }
      if (breadcrumbSeenUrls.has(entry.item)) {
        return false
      }
      breadcrumbSeenUrls.add(entry.item)
      return true
    })
    .map((entry, index) => ({
      '@type': 'ListItem',
      position: index + 1,
      name: entry.name,
      item: entry.item,
    }))

  const breadcrumbEntry = {
    '@type': 'BreadcrumbList',
    '@id': breadcrumbId,
    itemListElement: breadcrumbItems,
  }

  const brandName = normalizeString(product.identity?.brand)
  const widthValue = normalizeMetricDimension(
    resolveAttributeValue(referentialAttributes, indexedAttributes, [
      'WIDTH',
      'LARGEUR (SANS SUPPORT)',
    ])
  )
  const heightValue = normalizeMetricDimension(
    resolveAttributeValue(referentialAttributes, indexedAttributes, [
      'HEIGHT',
      'HAUTEUR (SANS SUPPORT)',
    ])
  )
  const depthValue = normalizeMetricDimension(
    resolveAttributeValue(referentialAttributes, indexedAttributes, [
      'DEPTH',
      'PROFONDEUR (SANS SUPPORT)',
    ])
  )
  const weightValue = resolveAttributeValue(
    referentialAttributes,
    indexedAttributes,
    ['WEIGHT', 'POIDS (SANS SUPPORT)', 'POIDS (AVEC SUPPORT)']
  )

  const productEntry = {
    '@type': 'Product',
    '@id': productId,
    url: input.canonicalUrl,
    name: productTitle,
    // One text only (GOU-4776): the meta description, else the generated
    // punchline, the same text as the page's <meta name="description">.
    // Joining them gave a redundant « … - Comparez … » description. The Open
    // Graph description is left out: some products still store a placeholder
    // there (`productMetaOpenGraphDescription`).
    description:
      normalizeString(product.names?.metaDescription) ??
      normalizeString(input.punchline),
    image: images,
    category:
      normalizeString(input.category) ??
      normalizeString(product.base?.vertical),
    brand: brandName
      ? {
          '@type': 'Brand',
          name: brandName,
        }
      : undefined,
    gtin13,
    model: normalizeString(product.identity?.model),
    mpn: selectPublishableMpn(
      normalizeSet(product.base?.externalIds?.mpn),
      product.identity?.model
    ),
    sku: normalizeString(normalizeSet(product.base?.externalIds?.sku)[0]),
    color: resolveProductColor(product),
    additionalProperty,
    weight: weightValue
      ? {
          '@type': 'QuantitativeValue',
          value: weightValue,
          unitCode: 'KGM',
        }
      : undefined,
    width: widthValue
      ? {
          '@type': 'QuantitativeValue',
          value: widthValue,
          unitCode: 'CMT',
        }
      : undefined,
    height: heightValue
      ? {
          '@type': 'QuantitativeValue',
          value: heightValue,
          unitCode: 'CMT',
        }
      : undefined,
    depth: depthValue
      ? {
          '@type': 'QuantitativeValue',
          value: depthValue,
          unitCode: 'CMT',
        }
      : undefined,
    hasEnergyConsumptionDetails: energyDetails,
    offers: aggregateOffer,
  }

  const videoEntries = buildVideoObjects(
    input.site.url,
    product.resources?.videos ?? []
  )

  const productGroupEntry = aggregateOffer
    ? buildProductGroup(input, productId, brandName, labels.storageUnit)
    : undefined
  const productNode = productGroupEntry
    ? {
        ...productEntry,
        inProductGroupWithID: productGroupEntry.productGroupID,
        isVariantOf: { '@id': productGroupEntry['@id'] },
      }
    : productEntry

  // Google flags a Product without offers, review or aggregateRating as a
  // critical Product snippets issue, and Nudger publishes no rating (D1 of
  // GOU-2694): the Product node is only emitted with a complete AggregateOffer.
  const graph = compactJsonLd({
    '@context': 'https://schema.org',
    '@graph': [
      breadcrumbEntry,
      ...(aggregateOffer ? [productNode] : []),
      ...(productGroupEntry ? [productGroupEntry] : []),
      webPageEntry,
      ...videoEntries,
    ],
  })

  return (graph as Record<string, JsonLdValue>) ?? null
}
