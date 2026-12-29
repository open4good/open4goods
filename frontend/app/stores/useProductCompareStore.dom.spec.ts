import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { createSSRApp, defineComponent, h, nextTick } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { useProductCompareSelection } from '~/composables/useProductCompareSelection'
import { useProductCompareStore } from '~/stores/useProductCompareStore'
import type { ProductDto } from '~~/shared/api-client'

const STORAGE_KEY = 'open4goods:compare-list'
const COLLAPSE_KEY = `${STORAGE_KEY}:collapsed`

const stored = JSON.stringify([
  { id: '1', gtin: 1, name: 'A', verticalId: 'tv' },
  { id: '2', gtin: 2, name: 'B', verticalId: 'tv' },
])

/** Pinia as the browser gets it: with the state of the server, which knows no list. */
const createServerRenderedPinia = () => {
  const pinia = createPinia()
  pinia.state.value = {
    'product-compare': { items: [], isCollapsed: false },
  }
  return pinia
}

// The list survives a full page load (GOU-5569).
describe('useProductCompareStore after a server render', () => {
  beforeEach(() => {
    localStorage.setItem(STORAGE_KEY, stored)
    localStorage.setItem(COLLAPSE_KEY, 'true')
  })

  afterEach(() => {
    localStorage.clear()
    document.body.innerHTML = ''
  })

  it('keeps the list of the browser storage', async () => {
    setActivePinia(createServerRenderedPinia())
    const store = useProductCompareStore()
    await nextTick()

    expect(store.items.map(item => item.gtin)).toEqual([1, 2])
    expect(store.isCollapsed).toBe(true)
    expect(localStorage.getItem(STORAGE_KEY)).toBe(stored)
    expect(localStorage.getItem(COLLAPSE_KEY)).toBe('true')

    store.removeById('1')
    await nextTick()
    expect(JSON.parse(localStorage.getItem(STORAGE_KEY)!)).toHaveLength(1)
  })

  it('gives the server state to the hydration, then the class of a selected product', async () => {
    const Button = defineComponent({
      setup() {
        const { isSelected } = useProductCompareSelection({
          gtin: 1,
        } as ProductDto)
        return () =>
          h('button', {
            class: isSelected.value ? 'active' : 'inactive',
            'aria-pressed': isSelected.value,
          })
      },
    })

    localStorage.clear()
    const html = await renderToString(createSSRApp(Button).use(createPinia()))
    expect(html).toContain('class="inactive"')

    localStorage.setItem(STORAGE_KEY, stored)
    const root = document.createElement('div')
    root.innerHTML = html
    document.body.append(root)
    const app = createSSRApp(Button).use(createServerRenderedPinia())
    app.mount(root)
    await nextTick()

    const button = root.querySelector('button')!
    expect(button.className).toBe('active')
    expect(button.getAttribute('aria-pressed')).toBe('true')
    app.unmount()
  })
})
