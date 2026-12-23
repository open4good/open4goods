import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import HomeSolutionSection from './HomeSolutionSection.vue'

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
  }),
}))

const createStub = (tag: string, className = '') =>
  defineComponent({
    name: `${tag}-stub`,
    setup(_, { slots, attrs }) {
      return () =>
        h(
          tag,
          { class: [className, attrs.class], ...attrs },
          slots.default ? slots.default() : []
        )
    },
  })

const mountComponent = (props: { priorityImage?: boolean } = {}) =>
  mountSuspended(HomeSolutionSection, {
    props: {
      ...props,
      benefits: [
        {
          icon: 'mdi-leaf',
          label: 'label',
          description: 'description',
        },
      ],
    },
    global: {
      stubs: {
        VRow: createStub('div'),
        VCol: createStub('div'),
        VAvatar: createStub('div'),
        NudgerCard: createStub('div', 'nudger-card-stub'),
      },
    },
  })

describe('HomeSolutionSection', () => {
  it('unlocks the tilted image after pointer entry', async () => {
    const wrapper = await mountComponent()
    const image = wrapper.find('.home-solution__image')

    expect(image.classes()).toContain('home-tilt-lock')
    expect(image.classes()).not.toContain('home-tilt-lock--unlocked')

    await wrapper.find('.home-solution__image-wrapper').trigger('pointerenter')

    expect(image.classes()).toContain('home-tilt-lock--unlocked')

    await wrapper.unmount()
  })

  // Home page v2 (GOU-4978): the image is in the first screen at 1440 px, where a lazy image was the LCP element.
  it('loads the image lazily, or at once with its room kept when it has priority', async () => {
    const lazy = await mountComponent()
    const attributes = lazy.find('.home-solution__image').attributes()
    expect(attributes.loading).toBe('lazy')
    expect(attributes).not.toHaveProperty('fetchpriority')
    expect(attributes).not.toHaveProperty('width')
    await lazy.unmount()

    const priority = await mountComponent({ priorityImage: true })
    expect(priority.find('.home-solution__image').attributes()).toMatchObject({
      loading: 'eager',
      fetchpriority: 'high',
      width: '1024',
      height: '1536',
    })
    await priority.unmount()
  })
})
