import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount } from '@vue/test-utils'
import { ref } from 'vue'
import NudgeToolAnimatedIcon from './NudgeToolAnimatedIcon.vue'

const motionPreference = ref<'reduce' | 'no-preference'>('no-preference')

// -- Mocks --
vi.mock('vue-i18n', () => ({
  useI18n: () => ({ t: (k: string) => k }),
}))

vi.mock('@vueuse/core', () => ({
  usePreferredReducedMotion: () => motionPreference,
}))

const mountIcon = (options: Record<string, unknown> = {}) =>
  mount(NudgeToolAnimatedIcon, {
    global: {
      mocks: {
        $t: (t: string) => t,
      },
    },
    ...options,
  })

describe('NudgeToolAnimatedIcon', () => {
  beforeEach(() => {
    motionPreference.value = 'no-preference'
  })

  it('renders correctly', () => {
    const wrapper = mountIcon()

    expect(wrapper.exists()).toBe(true)
    const el = wrapper.find('.nudge-tool-animated-icon')
    expect(el.attributes('role')).toBe('img')
    expect(el.classes()).toContain('nudge-tool-animated-icon')
  })

  it('starts at its natural scale', () => {
    const wrapper = mountIcon()
    const el = wrapper.find('.nudge-tool-animated-icon')
    expect(el.attributes('style')).toContain('scale(1)')
  })

  it('stops the animation when the system asks for less motion', () => {
    motionPreference.value = 'reduce'
    const wrapper = mountIcon({
      props: {
        variant: 'float',
      },
    })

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
})
