import type { ProductAggregatedPriceDto } from '~~/shared/api-client'
import { formatLocalizedDay } from '~~/shared/utils/localized-day'

/** `unknown`: the merchant gives no quantity. `null`: nothing to say. */
export type OfferAvailability = 'unknown' | 'outOfStock' | null

/**
 * Day and time an offer was read, always in the Europe/Paris zone so that the
 * server and the browser write the same text. `null` without a valid timestamp.
 */
export const formatOfferCheckedAt = (
  timeStamp: number | null | undefined,
  locale: string
): { date: string; time: string } | null => {
  if (typeof timeStamp !== 'number' || !(timeStamp > 0)) {
    return null
  }
  const checkedAt = new Date(timeStamp)
  if (Number.isNaN(checkedAt.getTime())) {
    return null
  }

  const date = formatLocalizedDay(checkedAt, locale, {
    day: 'numeric',
    month: 'short',
  })
  const time = new Intl.DateTimeFormat(locale, {
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
    timeZone: 'Europe/Paris',
  }).format(checkedAt)

  return { date, time }
}

/** A positive quantity says nothing: a presumed stock looks like a confirmed one. */
export const resolveOfferAvailability = (
  offer: Pick<ProductAggregatedPriceDto, 'quantityInStock'>
): OfferAvailability => {
  const quantity = offer.quantityInStock
  if (typeof quantity !== 'number' || !Number.isFinite(quantity)) {
    return 'unknown'
  }
  return quantity === 0 ? 'outOfStock' : null
}
