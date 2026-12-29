import { useStorage } from '@vueuse/core'
import { defineStore, skipHydrate } from 'pinia'
import { computed, watch } from 'vue'
import { applyAccessibilityLayout } from '~/utils/accessibilityLayout'

export const useAccessibilityStore = defineStore('accessibility', () => {
  const isZoomed = useStorage('is-zoomed', false)

  const setZoomed = (value: boolean) => {
    isZoomed.value = value
  }

  const toggleZoom = () => {
    isZoomed.value = !isZoomed.value
  }

  const prefersReducedMotionOverride = computed(() => isZoomed.value)

  watch(
    isZoomed,
    zoomed => {
      applyAccessibilityLayout(zoomed)
    },
    { immediate: true }
  )

  return {
    // The server knows no setting: without `skipHydrate`, Pinia writes its `false` over the browser storage (GOU-5571).
    isZoomed: skipHydrate(isZoomed),
    prefersReducedMotionOverride,
    setZoomed,
    toggleZoom,
  }
})
