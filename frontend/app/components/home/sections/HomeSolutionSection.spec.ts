import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import HomeSolutionSection from './HomeSolutionSection.vue'

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
  }),
}))

const themeName = ref('nudger-v1')

vi.mock('vuetify', async importOriginal => ({
  ...(await importOriginal<typeof import('vuetify')>()),
  useTheme: () => ({ global: { name: themeName } }),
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

const mountComponent = (props: { v2?: boolean } = {}) =>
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

  it('keeps its title and its lazy photo without v2', async () => {
    const wrapper = await mountComponent()
    expect(wrapper.find('h2').text()).toBe('home.solution.title')
    expect(wrapper.find('.home-solution__capture').exists()).toBe(false)
    const attributes = wrapper.find('.home-solution__image').attributes()
    expect(attributes.loading).toBe('lazy')
    expect(attributes).not.toHaveProperty('fetchpriority')
    await wrapper.unmount()
  })

  // Home page v2: in the first screen at 1440 px, where a lazy image was the LCP element (GOU-4978). One image, in the
  // colours of the theme: a hidden second one would download too (GOU-4982).
  it.each([
    { theme: 'nudger-v1', file: 'nudger-verdict-light' },
    { theme: 'dark-v1', file: 'nudger-verdict-dark' },
  ])(
    'shows the $file capture at once with v2, its room kept',
    async ({ theme, file }) => {
      themeName.value = theme
      const wrapper = await mountComponent({ v2: true })
      expect(wrapper.find('h2').text()).toBe('home.solution.v2.title')
      const images = wrapper.findAll('img')
      expect(images).toHaveLength(1)
      expect(images[0]!.attributes()).toMatchObject({
        src: `/homepage/gain/${file}-1x.webp`,
        srcset: `/homepage/gain/${file}-1x.webp 1x, /homepage/gain/${file}-2x.webp 2x`,
        alt: 'home.solution.v2.imageAlt',
        loading: 'eager',
        fetchpriority: 'high',
        width: '340',
        height: '384',
      })
      expect(images[0]!.classes()).not.toContain('home-tilt-lock')
      await wrapper.unmount()
    }
  )
})
