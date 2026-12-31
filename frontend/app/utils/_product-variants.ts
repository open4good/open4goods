import type {
  ProductVariantDto,
  ProductVariantLineDto,
  ProductVariantsDto,
} from '~~/shared/api-client'
import type { OfferBucket } from '~~/shared/utils/offer-condition'

/**
 * Swatches and price grid of a phone (ADR 0031, § 5, GOU-5764), from `base.variants` of front-api. Pure: nothing is
 * read. New and second-hand prices never mix: everything below is for one bucket.
 */

/** A variant with its place in the model. */
export interface PlacedVariant {
  variant: ProductVariantDto
  line: ProductVariantLineDto
}

export interface VariantColor {
  /** Its label: two variants with the same label share a swatch. Empty for the unknown colour. */
  key: string
  code: string | null
  /** Its French shade, for the tint only; `null` when its variants have several ("Blau" for two blues). */
  shade: string | null
}

/** What a swatch, a capacity button or a cell of the grid shows and where it leads. */
export interface VariantChoice {
  /** Variant the link opens: the one named, or the nearest one with an offer. */
  target: PlacedVariant
  /** Price of the variant named, `null` without offer. */
  price: number | null
  current: boolean
  /** Whether the target is another variant than the one named, which has no offer. */
  redirected: boolean
}

export interface VariantView {
  colors: VariantColor[]
  lines: ProductVariantLineDto[]
  currentColor: string
  currentLine: ProductVariantLineDto
  /** By colour, in the line of the page. */
  colorChoices: VariantChoice[]
  /** By line, in the colour of the page. */
  lineChoices: VariantChoice[]
  /** One row per colour, one cell per line, `null` where no variant exists; `null` when the model has one axis. */
  grid: Array<Array<VariantChoice | null>> | null
  /**
   * Lowest price of each line; `null` when the variants are not all known. No cell shows it when the page itself is
   * dearer than another page of its colour and capacity: the cell of the page keeps the price of its buy box.
   */
  lowest: Array<number | null>
  /**
   * Another page of the colour and capacity of the page read (the batch joins two pages only when it can prove them the
   * same phone), when it is cheaper or alone in sale: their swatch and their cell show the page read.
   */
  otherPage: PlacedVariant | null
}

export const variantPrice = (
  variant: ProductVariantDto,
  bucket: OfferBucket
): number | null =>
  (bucket === 'new' ? variant.newPrice : variant.usedPrice) ?? null

const colorKey = ({ variant }: PlacedVariant) => variant.colorLabel ?? ''

const placeVariants = (variants: ProductVariantsDto): PlacedVariant[] =>
  (variants.lines ?? []).flatMap(line =>
    (line.variants ?? []).map(variant => ({ variant, line }))
  )

/** Buckets with a price in the model, new first. */
export const variantBuckets = (
  variants: ProductVariantsDto | null | undefined
): OfferBucket[] =>
  (['new', 'occasion'] as const).filter(bucket =>
    placeVariants(variants ?? {}).some(
      ({ variant }) => variantPrice(variant, bucket) !== null
    )
  )

/** Distance between two storages, the unknown one being the farthest. */
const storageGap = (a: ProductVariantLineDto, b: ProductVariantLineDto) =>
  a === b
    ? 0
    : a.storage == null || b.storage == null
      ? Number.MAX_VALUE
      : Math.abs(a.storage - b.storage)

export const buildVariantView = (
  variants: ProductVariantsDto | null | undefined,
  bucket: OfferBucket
): VariantView | null => {
  const all = placeVariants(variants ?? {})
  const own = all.find(({ variant }) => variant.current)
  if (!variants || !own) {
    return null
  }
  // The page may be listed under two of its barcodes until the next pass: one entry stands for it.
  const placed = all.filter(item => item === own || !item.variant.current)
  const lines = (variants.lines ?? []).filter(line =>
    placed.some(item => item.line === line)
  )
  const price = ({ variant }: PlacedVariant) => variantPrice(variant, bucket)
  const byPrice = (a: PlacedVariant, b: PlacedVariant) =>
    (price(a) ?? Infinity) - (price(b) ?? Infinity) || 0

  const colorsByKey = new Map<string, VariantColor>()
  for (const item of placed) {
    const key = colorKey(item)
    const code = item.variant.color ?? null
    const shade = item.variant.shade ?? null
    const known = colorsByKey.get(key)
    if (!known) {
      colorsByKey.set(key, { key, code, shade })
    } else if (known.shade !== shade) {
      known.shade = null
    }
  }
  // The unknown colour comes last.
  const colors = [...colorsByKey.values()].sort(
    (a, b) => Number(!a.key) - Number(!b.key)
  )

  /**
   * Nearest variant with an offer: same storage, then the nearest storage. A swatch keeps its colour as long as another
   * capacity sells it; a capacity button and a cell keep their storage first.
   */
  const nearest = (
    line: ProductVariantLineDto,
    color: string,
    keepColor: boolean
  ): PlacedVariant | undefined => {
    const others = placed.filter(item => item !== own && price(item) !== null)
    const sameColor = others.filter(item => colorKey(item) === color)
    return (keepColor && sameColor.length ? sameColor : others).sort(
      (a, b) =>
        storageGap(line, a.line) - storageGap(line, b.line) ||
        Number(colorKey(a) !== color) - Number(colorKey(b) !== color) ||
        byPrice(a, b)
    )[0]
  }

  const choose = (
    line: ProductVariantLineDto,
    color: string,
    keepColor = false
  ): VariantChoice | null => {
    const named = placed.filter(
      item => item.line === line && colorKey(item) === color
    )
    // The page itself, then the cheapest of the variants with this label
    const shown = named.includes(own) ? own : [...named].sort(byPrice)[0]
    if (shown && (shown === own || price(shown) !== null)) {
      return {
        target: shown,
        price: price(shown),
        current: shown === own,
        redirected: false,
      }
    }
    const target = nearest(line, color, keepColor)
    if (target) {
      return { target, price: null, current: false, redirected: true }
    }
    return shown
      ? { target: shown, price: null, current: false, redirected: false }
      : null
  }

  /** A swatch or a button always leads somewhere: without any offer, to a variant that has its colour or capacity. */
  const chooseOr = (
    line: ProductVariantLineDto,
    color: string,
    keepColor: boolean,
    fallback: PlacedVariant
  ): VariantChoice =>
    choose(line, color, keepColor) ?? {
      target: fallback,
      price: null,
      current: false,
      redirected: false,
    }

  const cell = (line: ProductVariantLineDto, color: string) =>
    placed.some(item => item.line === line && colorKey(item) === color)
      ? choose(line, color)
      : null
  /** Beyond 60 variants, a line shows the cheapest variant known, even when it shares its colour with the page. */
  const lineCell = (line: ProductVariantLineDto): VariantChoice | null => {
    const [cheapest] = placed.filter(item => item.line === line).sort(byPrice)
    return cheapest && price(cheapest) !== null
      ? {
          target: cheapest,
          price: price(cheapest),
          current: cheapest === own,
          redirected: false,
        }
      : cheapest
        ? choose(line, colorKey(cheapest))
        : null
  }

  const ownPrice = price(own)
  const [sibling] = placed
    .filter(
      item =>
        item !== own &&
        item.line === own.line &&
        colorKey(item) === colorKey(own)
    )
    .sort(byPrice)
  const siblingPrice = sibling ? price(sibling) : null

  const { linesOnly } = variants
  const hasGrid = lines.length > 1 && (linesOnly || colors.length > 1)
  return {
    colors,
    lines,
    currentColor: colorKey(own),
    currentLine: own.line,
    colorChoices: colors.map(({ key }) =>
      chooseOr(
        own.line,
        key,
        true,
        placed.find(item => colorKey(item) === key)!
      )
    ),
    lineChoices: lines.map(line =>
      chooseOr(
        line,
        colorKey(own),
        false,
        placed.find(item => item.line === line)!
      )
    ),
    grid: !hasGrid
      ? null
      : linesOnly
        ? [lines.map(lineCell)]
        : colors.map(({ key }) => lines.map(line => cell(line, key))),
    lowest: lines.map(line => {
      const prices = placed
        .filter(item => item.line === line)
        .map(price)
        .filter(value => value !== null)
      return linesOnly || !prices.length ? null : Math.min(...prices)
    }),
    otherPage:
      siblingPrice !== null && (ownPrice === null || siblingPrice < ownPrice)
        ? sibling!
        : null,
  }
}
