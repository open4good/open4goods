import { describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { defineComponent, h } from 'vue'
import NudgeToolStepCategory from './NudgeToolStepCategory.vue'

const display = vi.hoisted(() => ({ mobile: { value: false } }))

vi.mock('vuetify', () => ({
  useDisplay: () => display,
}))

const passthrough = (name: string) =>
  defineComponent({
    name,
    setup(_, { slots }) {
      return () => h('div', slots.default?.())
    },
  })

const VSlideGroupItemStub = defineComponent({
  name: 'VSlideGroupItem',
  setup(_, { slots }) {
    return () =>
      h('div', slots.default?.({ isSelected: false, toggle: () => {} }))
  },
})

const VCardStub = defineComponent({
  name: 'VCard',
  emits: ['click'],
  setup(_, { slots, attrs, emit }) {
    return () =>
      h(
        'div',
        {
          ...attrs,
          class: ['v-card-stub', attrs.class],
          onClick: (event: Event) => emit('click', event),
        },
        slots.default?.()
      )
  },
})

const categories = [
  { id: 'tv', verticalHomeTitle: 'Téléviseurs', enabled: true },
  { id: 'laptop', verticalHomeTitle: 'Ordinateurs portables', enabled: false },
]

const mountCategory = (mobile: boolean) => {
  display.mobile.value = mobile
  return mount(NudgeToolStepCategory, {
    props: { categories },
    global: {
      stubs: {
        VSlideGroup: passthrough('VSlideGroup'),
        VSlideGroupItem: VSlideGroupItemStub,
        VTooltip: passthrough('VTooltip'),
        VBtn: true,
        VCard: VCardStub,
        VImg: true,
        VIcon: true,
        ClientOnly: passthrough('ClientOnly'),
      },
      mocks: { $t: (key: string) => key },
    },
  })
}

describe('NudgeToolStepCategory', () => {
  it.each([
    ['desktop', false],
    ['mobile', true],
  ])(
    'declares the disabled card to assistive technologies (%s)',
    async (_, mobile) => {
      const wrapper = mountCategory(mobile)
      const [enabledCard, disabledCard] = wrapper.findAll('.v-card-stub')

      expect(disabledCard!.classes()).toContain('nudge-option-card--disabled')
      expect(disabledCard!.attributes('aria-disabled')).toBe('true')
      expect(disabledCard!.attributes('role')).toBe('button')
      expect(disabledCard!.attributes('tabindex')).toBe('-1')

      expect(enabledCard!.classes()).not.toContain(
        'nudge-option-card--disabled'
      )
      expect(enabledCard!.attributes('aria-disabled')).toBeUndefined()

      await disabledCard!.trigger('click')
      expect(wrapper.emitted('select')).toBeUndefined()
    }
  )
})
