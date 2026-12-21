import { computed } from 'vue'
import type { Ref } from 'vue'
import type { ProductDto } from '~~/shared/api-client'
import {
  getPriceVerdict,
  getReliabilityVerdict,
  type VerdictDimension,
  type PriceVerdict,
} from '../utils/_product-verdict'

export function useProductVerdict(
  productRef: Ref<ProductDto | null | undefined>
) {
  const usualPriceMerchantOnly =
    useRuntimeConfig().public.usualPriceMerchantOnly !== false
  const priceVerdict = computed<PriceVerdict | null>(() => {
    const product = productRef.value
    if (!product) return null
    return getPriceVerdict(product, usualPriceMerchantOnly)
  })

  const reliabilityVerdict = computed<VerdictDimension | null>(() => {
    const product = productRef.value
    if (!product) return null
    return getReliabilityVerdict(product)
  })

  const hasVerdict = computed(() => {
    return !!productRef.value
  })

  return {
    priceVerdict,
    reliabilityVerdict,
    hasVerdict,
  }
}
