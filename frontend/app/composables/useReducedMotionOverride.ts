import { computed, onMounted, ref } from 'vue'
import { useAccessibilityStore } from '~/stores/useAccessibilityStore'

/**
 * Whether the zoom of the site asks for less motion, for a component rendered on the server. The setting lives in the
 * browser storage: until the component is mounted this gives `false`, the state of the server HTML. Vue does not patch
 * classes nor styles at hydration, and a component may hydrate long after the page (GOU-5571). Call it before the
 * `onMounted` of the component, which then reads the setting.
 */
export const useReducedMotionOverride = () => {
  const accessibilityStore = useAccessibilityStore()
  const isSettingReadable = ref(false)

  onMounted(() => {
    isSettingReadable.value = true
  })

  return computed(
    () =>
      isSettingReadable.value && accessibilityStore.prefersReducedMotionOverride
  )
}
