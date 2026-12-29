import { computed, onMounted, ref, toValue, type MaybeRefOrGetter } from 'vue'
import type { ProductCardDto, ProductDto } from '~~/shared/api-client'
import {
  useProductCompareStore,
  type CompareListActionResult,
} from '~/stores/useProductCompareStore'

/**
 * State of a product in the compare list, for a control rendered on the server. The list lives in the browser storage:
 * until the component is mounted this gives the state of an empty list, the one of the server HTML. Vue does not patch
 * classes at hydration, and a card may hydrate long after the page (GOU-5569).
 */
export const useProductCompareSelection = (
  product: MaybeRefOrGetter<ProductDto | ProductCardDto>
) => {
  const compareStore = useProductCompareStore()
  const isListReadable = ref(false)

  onMounted(() => {
    isListReadable.value = true
  })

  const isSelected = computed(
    () => isListReadable.value && compareStore.hasProduct(toValue(product))
  )

  const eligibility = computed<CompareListActionResult>(() => {
    if (isListReadable.value) {
      return compareStore.canAddProduct(toValue(product))
    }
    return toValue(product).gtin == null
      ? { success: false, reason: 'missing-identifier' }
      : { success: true }
  })

  return { isSelected, eligibility }
}
