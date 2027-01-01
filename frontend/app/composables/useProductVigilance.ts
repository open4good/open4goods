import { computed } from 'vue'
import type { Ref } from 'vue'
import {
  mdiAlertCircleOutline,
  mdiAlertDecagramOutline,
  mdiAlertOutline,
  mdiApproximatelyEqual,
} from '@mdi/js'
import type { ProductDto } from '~~/shared/api-client'
import { normalizeTimestamp } from '~/utils/date-parsing'
import { hasConflictingAttributes } from '~/utils/_product-conflicts'
import { resolveNearModelNotice } from '~/utils/_near-model'

export interface VigilanceAlert {
  key: 'eol' | 'conflicts' | 'competition' | 'nearModel'
  titleKey: string
  icon: string
  color: string
}

export function useProductVigilance(
  productRef: Ref<ProductDto | null | undefined>
) {
  const isEndOfLife = computed(() => {
    const product = productRef.value
    if (!product) return false
    const onMarketEndDate = product.eprel?.onMarketEndDate
    if (!onMarketEndDate) return false
    const normalized = normalizeTimestamp(onMarketEndDate)
    if (!normalized) return false
    const date = new Date(normalized)
    if (isNaN(date.getTime())) return false
    return date < new Date()
  })

  const hasConflictingAttributesAlert = computed(() => {
    return hasConflictingAttributes(productRef.value)
  })

  const isLowCompetition = computed(() => {
    const product = productRef.value
    if (!product) return false
    const byCondition = product.offers?.offersByCondition ?? {}
    let count = 0
    for (const offers of Object.values(byCondition)) {
      if (Array.isArray(offers)) {
        count += offers.length
      }
    }
    return count > 0 && count <= 2
  })

  const hasNearModel = computed(
    () => resolveNearModelNotice(productRef.value) !== null
  )

  const alerts = computed<VigilanceAlert[]>(() => {
    const list: VigilanceAlert[] = []
    if (isEndOfLife.value) {
      list.push({
        key: 'eol',
        titleKey: 'product.impact.endOfLifeTitle',
        icon: mdiAlertDecagramOutline,
        color: 'warning',
      })
    }
    if (hasConflictingAttributesAlert.value) {
      list.push({
        key: 'conflicts',
        titleKey: 'product.vigilance.conflicts.title',
        icon: mdiAlertCircleOutline,
        color: 'error',
      })
    }
    if (isLowCompetition.value) {
      list.push({
        key: 'competition',
        titleKey: 'product.price.competition.title',
        icon: mdiAlertOutline,
        color: 'warning',
      })
    }
    if (hasNearModel.value) {
      list.push({
        key: 'nearModel',
        titleKey: 'product.vigilance.nearModel.title',
        icon: mdiApproximatelyEqual,
        color: 'info',
      })
    }
    return list
  })

  const hasAlerts = computed(() => alerts.value.length > 0)

  return {
    isEndOfLife,
    hasConflictingAttributes: hasConflictingAttributesAlert,
    isLowCompetition,
    hasNearModel,
    alerts,
    hasAlerts,
  }
}
