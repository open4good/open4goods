import { afterEach, describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { createSSRApp, nextTick, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import NudgeToolAnimatedIcon from './NudgeToolAnimatedIcon.vue'

const zoomedState = ref(false)

// -- Mocks --
vi.mock('vue-i18n', () => ({
  useI18n: () => ({ t: (k: string) => k }),
}))

vi.mock('@vueuse/core', () => ({
  usePreferredReducedMotion: () => ref('no-preference'),
  useStorage: (_key: string, defaultValue: boolean) => {
    if (zoomedState.value === undefined) {
      zoomedState.value = defaultValue
    }
    return zoomedState
  },
}))

const mountIcon = (options: Record<string, unknown> = {}) =>
  mount(NudgeToolAnimatedIcon, {
    global: {
      plugins: [createPinia()],
      mocks: {
        $t: (t: string) => t,
      },
    },
    ...options,
  })

describe('NudgeToolAnimatedIcon', () => {
  beforeEach(() => {
    zoomedState.value = false
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('renders correctly', () => {
    const wrapper = mountIcon()

    expect(wrapper.exists()).toBe(true)
    const el = wrapper.find('.nudge-tool-animated-icon')
    expect(el.attributes('role')).toBe('img')
    expect(el.classes()).toContain('nudge-tool-animated-icon')
  })

  it('respects reduced motion', async () => {
    const wrapper = mountIcon()
    const el = wrapper.find('.nudge-tool-animated-icon')
    expect(el.attributes('style')).toContain('scale(1)')
  })

  it('reduces motion when zoom override is active', async () => {
    zoomedState.value = true
    const wrapper = mountIcon({
      props: {
        variant: 'float',
      },
    })
    await nextTick()

    const el = wrapper.find('.nudge-tool-animated-icon')
    expect(el.attributes('style')).toContain('animation: none')
  })

  it('applies animation timing custom properties', () => {
    const wrapper = mountIcon({
      props: {
        variant: 'float',
        frequencyRange: [2000, 2400],
        randomizeOnMount: false,
      },
    })

    const style = wrapper.find('.nudge-tool-animated-icon').attributes('style')
    expect(style).toContain('--nudge-icon-animation-duration: 2200ms')
  })

  // Vue does not patch a style at hydration: with the setting read too early, the icon kept its animation (GOU-5571).
  it('stops the animation of the server HTML when zoom override is active', async () => {
    const createIconApp = () => {
      const app = createSSRApp(NudgeToolAnimatedIcon, {
        variant: 'float',
        randomizeOnMount: false,
      }).use(createPinia())
      app.config.globalProperties.$t = ((key: string) => key) as never
      return app
    }
    const root = document.createElement('div')
    root.innerHTML = await renderToString(createIconApp())
    const icon = root.querySelector<HTMLElement>('.nudge-tool-animated-icon')!
    expect(icon.getAttribute('style')).not.toContain('animation:none')

    const messages: string[] = []
    const keep = (...parts: unknown[]) => messages.push(parts.join(' '))
    vi.spyOn(console, 'warn').mockImplementation(keep)
    vi.spyOn(console, 'error').mockImplementation(keep)
    zoomedState.value = true
    const app = createIconApp()
    app.mount(root)
    await nextTick()

    // Same element: hydrated, not rendered again.
    expect(root.querySelector('.nudge-tool-animated-icon')).toBe(icon)
    expect(messages.filter(message => /hydration/i.test(message))).toEqual([])
    expect(icon.getAttribute('style')).toMatch(/animation: ?none/)
    app.unmount()
  })
})
