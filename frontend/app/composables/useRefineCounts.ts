import { useDebounceFn } from '@vueuse/core'

import type { RefineGroup } from '~/utils/_category-refine'
import {
  PRODUCT_COUNTS_LIMIT,
  type ProductCountsPayload,
} from '~~/shared/types/product-counts'

/**
 * Number of products of each choice of the « Affiner votre choix » column, by choice key. Asked by the browser next to
 * the list, only while the column is on screen; the choices stay usable without them, so a failure only hides them.
 */
export const useRefineCounts = (
  verticalId: () => string | null | undefined,
  groups: () => RefineGroup[],
  enabled: () => boolean
) => {
  const { $fetch: csrfFetch } = useNuxtApp()
  const counts = ref<Record<string, number>>({})
  let requested = ''
  let requestId = 0

  const payload = computed((): ProductCountsPayload | null => {
    const id = verticalId()
    const sets = groups()
      .flatMap(({ choices }) => choices)
      .slice(0, PRODUCT_COUNTS_LIMIT)
      .map(({ key, countFilters }) => ({ key, filters: countFilters }))
    return id && sets.length ? { verticalId: id, counts: sets } : null
  })

  const load = async () => {
    const body = payload.value
    const signature = JSON.stringify(body)
    if (!body || !enabled() || signature === requested) {
      return
    }

    requested = signature
    const id = ++requestId
    let next: Record<string, number> = {}
    try {
      next = await csrfFetch<Record<string, number>>('/api/products/counts', {
        method: 'POST',
        body: body satisfies ProductCountsPayload,
      })
    } catch (error) {
      console.error('[useRefineCounts] Failed to count the products:', error)
      if (id === requestId) {
        requested = ''
      }
    }

    // A newer request wins.
    if (id === requestId) {
      counts.value = next
    }
  }

  // Several choices in a row are one call, as for the list.
  const loadSoon = useDebounceFn(load, 250)

  onMounted(() => {
    load()
    watch(payload, () => loadSoon())
    watch(enabled, () => load())
  })

  return counts
}
