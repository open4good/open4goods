import { describe, expect, it, vi } from 'vitest'
import { mount, type DOMWrapper } from '@vue/test-utils'
import { defineComponent, h, nextTick } from 'vue'
import type { NudgeToolCategory } from '~/types/nudge-tool'
import NudgeToolStepCategory from './NudgeToolStepCategory.vue'

// A real ref: the template unwraps it, a plain object would always show the mobile list.
const display = await vi.hoisted(async () => {
  const { ref } = await import('vue')
  return { mobile: ref(false) }
})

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

const toggle = vi.fn()

const VSlideGroupItemStub = defineComponent({
  name: 'VSlideGroupItem',
  setup(_, { slots }) {
    return () => h('div', slots.default?.({ isSelected: false, toggle }))
  },
})

// Renders the activator too, where the card with a tooltip lives.
const VTooltipStub = defineComponent({
  name: 'VTooltip',
  setup(_, { slots }) {
    return () => h('div', slots.activator?.({ props: {} }))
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

const defaultCategories: NudgeToolCategory[] = [
  { id: 'tv', verticalHomeTitle: 'Téléviseurs', enabled: true },
  { id: 'laptop', verticalHomeTitle: 'Ordinateurs portables', enabled: false },
]

const mountCategory = (
  mobile: boolean,
  categories: NudgeToolCategory[] = defaultCategories
) => {
  toggle.mockClear()
  display.mobile.value = mobile
  return mount(NudgeToolStepCategory, {
    props: { categories },
    global: {
      stubs: {
        VSlideGroup: passthrough('VSlideGroup'),
        VSlideGroupItem: VSlideGroupItemStub,
        VTooltip: VTooltipStub,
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

  const press = (card: DOMWrapper<Element>, key: string) => {
    const event = new KeyboardEvent('keydown', {
      key,
      bubbles: true,
      cancelable: true,
    })
    card.element.dispatchEvent(event)
    return event
  }

  // The six copies of the card: with or without tooltip, static or not, in the carousel and in the mobile list.
  const cards = [
    ['desktop', false, { id: 'tv' }],
    ['desktop, tooltip', false, { id: 'tv', tooltip: 'Aide' }],
    ['desktop, static', false, { id: 'static' }],
    ['desktop, static, tooltip', false, { id: 'static', tooltip: 'Aide' }],
    ['mobile', true, { id: 'tv' }],
    ['mobile, static', true, { id: 'static' }],
  ] as [string, boolean, NudgeToolCategory][]

  describe.each(cards)('keyboard (%s)', (_, mobile, category) => {
    it.each(['Enter', ' '])('selects the category with "%s"', async key => {
      const wrapper = mountCategory(mobile, [category])
      const event = press(wrapper.find('.v-card-stub'), key)
      await nextTick()

      expect(event.defaultPrevented).toBe(true)
      if (mobile) {
        expect(wrapper.emitted('select')).toEqual([[category.id]])
      } else {
        expect(toggle).toHaveBeenCalledTimes(1)
      }
    })

    it('leaves the other keys to the browser', async () => {
      const wrapper = mountCategory(mobile, [category])
      const event = press(wrapper.find('.v-card-stub'), 'Tab')
      await nextTick()

      expect(event.defaultPrevented).toBe(false)
      expect(toggle).not.toHaveBeenCalled()
      expect(wrapper.emitted('select')).toBeUndefined()
    })

    it.each(['Enter', ' '])(
      'does nothing on a disabled category with "%s"',
      async key => {
        const wrapper = mountCategory(mobile, [{ ...category, enabled: false }])
        press(wrapper.find('.v-card-stub'), key)
        await nextTick()

        expect(toggle).not.toHaveBeenCalled()
        expect(wrapper.emitted('select')).toBeUndefined()
      }
    )

    it('lets Enter open an external link', async () => {
      const wrapper = mountCategory(mobile, [
        { ...category, externalLink: 'https://example.org' },
      ])
      const event = press(wrapper.find('.v-card-stub'), 'Enter')
      await nextTick()

      expect(event.defaultPrevented).toBe(false)
      expect(toggle).not.toHaveBeenCalled()
      expect(wrapper.emitted('select')).toBeUndefined()
    })
  })
})
