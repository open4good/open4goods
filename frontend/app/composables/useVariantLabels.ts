import { useI18n } from 'vue-i18n'
import type { ProductVariantLineDto } from '~~/shared/api-client'
import type { OfferBucket } from '~~/shared/utils/offer-condition'
import { formatPrice } from '~/utils/_product-pricing'

const GIGABYTES_PER_TERABYTE = 1024

/** Texts of the swatches and of the price grid of a phone (GOU-5764). */
export const useVariantLabels = () => {
  const { t, n } = useI18n()
  const currency = useMarketCurrency()

  const capacity = (value: number) =>
    value >= GIGABYTES_PER_TERABYTE
      ? t('product.variants.terabytes', { value: n(value / 1024) })
      : t('product.variants.gigabytes', { value: n(value) })

  /** "128 Go", or "8 + 256 Go" when the model has several memories for this storage. */
  const lineLabel = (
    line: ProductVariantLineDto,
    lines: ProductVariantLineDto[]
  ): string => {
    if (line.storage == null) {
      return t('product.variants.unknownCapacity')
    }
    const storage = capacity(line.storage)
    if (line.memory != null) {
      return t('product.variants.withMemory', {
        memory: n(line.memory),
        storage,
      })
    }
    return lines.filter(({ storage }) => storage === line.storage).length > 1
      ? t('product.variants.unknownMemory', { storage })
      : storage
  }

  const colorLabel = (key: string): string =>
    key || t('product.variants.unknownColor')

  /** "424,98 € neuf": for assistive technologies, a price always says its state. */
  const priceText = (price: number, bucket: OfferBucket): string =>
    t(`product.variants.priceOf.${bucket}`, {
      price: formatPrice(price, n, currency),
    })

  const priceLabel = (price: number): string => formatPrice(price, n, currency)

  return { lineLabel, colorLabel, priceLabel, priceText }
}
