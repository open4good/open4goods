import { createPinia, setActivePinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { nextTick } from 'vue'
import { useAccessibilityStore } from '~/stores/useAccessibilityStore'

const STORAGE_KEY = 'is-zoomed'

// The zoom of the site survives a full page load (GOU-5571).
describe('useAccessibilityStore after a server render', () => {
  afterEach(() => {
    localStorage.clear()
    document.documentElement.removeAttribute('class')
    document.documentElement.removeAttribute('style')
  })

  it('keeps the zoom of the browser storage', async () => {
    localStorage.setItem(STORAGE_KEY, 'true')
    // Pinia as the browser gets it: with the state of the server, which knows no setting.
    const pinia = createPinia()
    pinia.state.value = { accessibility: { isZoomed: false } }
    setActivePinia(pinia)

    const store = useAccessibilityStore()
    const root = document.documentElement
    // Applied when the store is created, without waiting for a component.
    expect(root.style.fontSize).toBe('120%')
    expect(root.classList).toContain('accessibility-layout')

    await nextTick()
    expect(localStorage.getItem(STORAGE_KEY)).toBe('true')
    expect(store.isZoomed).toBe(true)
    expect(store.prefersReducedMotionOverride).toBe(true)
    expect(root.style.fontSize).toBe('120%')
    expect([...root.classList]).toEqual([
      'accessibility-layout',
      'accessibility-layout--wide',
      'accessibility-reduced-motion',
    ])

    store.toggleZoom()
    await nextTick()
    expect(localStorage.getItem(STORAGE_KEY)).toBe('false')
    expect(root.style.fontSize).toBe('')
    expect(root.classList).not.toContain('accessibility-layout')
  })
})
