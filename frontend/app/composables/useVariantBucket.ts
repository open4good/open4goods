import { computed, onMounted, ref, toValue, type MaybeRefOrGetter } from 'vue'
import type { ProductDto } from '~~/shared/api-client'
import {
  resolveOfferBucket,
  type OfferBucket,
} from '~~/shared/utils/offer-condition'
import { variantBuckets } from '~/utils/_product-variants'

/**
 * « Neuf / Occasion » of a phone page (GOU-5764): one choice for the swatches, the grid and the tabs of the buy box, kept
 * from one variant to the next. Without choice, the state of the headline offer, the one the buy box opens on.
 *
 * The server knows no choice, and the price section hydrates long after the hero: each component keeps the state of the
 * server HTML until it is mounted.
 */
export const useVariantBucket = (
  product: MaybeRefOrGetter<ProductDto | null | undefined>
) => {
  const choice = useState<OfferBucket | null>(
    'product-variant-bucket',
    () => null
  )
  const isMounted = ref(false)
  onMounted(() => {
    isMounted.value = true
  })

  const headline = computed(() =>
    resolveOfferBucket(toValue(product)?.offers?.headlineOffer?.condition)
  )
  /** The state of the headline offer first, in the order of the tabs of the buy box. */
  const buckets = computed(() =>
    variantBuckets(toValue(product)?.base?.variants).sort(
      (a, b) => Number(b === headline.value) - Number(a === headline.value)
    )
  )
  const bucket = computed<OfferBucket>(() => {
    const chosen = isMounted.value ? choice.value : null
    return chosen && buckets.value.includes(chosen)
      ? chosen
      : (buckets.value[0] ?? 'new')
  })
  const chooseBucket = (value: OfferBucket) => {
    choice.value = value
  }

  return { bucket, buckets, chooseBucket }
}
