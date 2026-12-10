import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { describe, expect, it, vi, afterEach } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { useNuxtApp, useRuntimeConfig, useState } from '#app'
import HomeHeroSection from './HomeHeroSection.vue'
const messages: Record<string, unknown> = {
  'home.hero.title': 'Acheter mieux. Sans dépenser plus.',
  'home.hero.titleSubtitle': ['Nudger : Le comparateur écologique'],
  'home.hero.background': 'hero-background.webp',
}

const subtitleCollections = {
  default: messages['home.hero.titleSubtitle'] as string[],
}

const resetHeroSubtitleState = () => {
  const seedState = useState<Record<string, number>>(
    'home-hero-variant-seeds',
    () => ({})
  )

  seedState.value = {}

  const nuxtApp = useNuxtApp()
  const state = nuxtApp?.payload?.state

  if (!state) {
    return
  }

  Reflect.deleteProperty(
    state as Record<string, unknown>,
    'home-hero-variant-seeds'
  )
}

vi.mock('vue-i18n', () => ({
  useI18n: () => ({
    t: (
      key: string,
      _choiceOrParams?: number | Record<string, unknown>,
      _params?: Record<string, unknown>
    ) => messages[key] ?? key,
    tm: (key: string) => {
      if (messages[key]) {
        return messages[key]
      }

      if (key === 'home.hero.titleSubtitle') {
        return subtitleCollections.default
      }

      return []
    },
    te: (key: string) => Boolean(messages[key]),
    locale: ref('fr-FR'),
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

const mountComponent = async () => {
  resetHeroSubtitleState()

  return mountSuspended(HomeHeroSection, {
    global: {
      stubs: {
        HeroSurface: createStub('section'),
        VFadeTransition: createStub('div'),
        VSkeletonLoader: createStub('div'),
        VContainer: createStub('div'),
        VRow: createStub('div'),
        VCol: createStub('div'),
      },
    },
  })
}

afterEach(() => {
  vi.restoreAllMocks()
})

describe('HomeHeroSection', () => {
  it('renders the title and subtitle from the home hero copy', async () => {
    const wrapper = await mountComponent()
    await flushPromises()
    await new Promise(resolve => setTimeout(resolve, 50))

    expect(wrapper.find('.home-hero__title').text()).toBe(
      messages['home.hero.title']
    )
    expect(wrapper.find('.home-hero__title-subtitle').text()).toBe(
      subtitleCollections.default[0]
    )

    await wrapper.unmount()
  })

  it('uses the background image from the home hero background', async () => {
    const wrapper = await mountComponent()
    await flushPromises()
    await new Promise(resolve => setTimeout(resolve, 50))
    const background = wrapper.find('.home-hero__background-media')

    expect(background.attributes('src')).toContain(
      messages['home.hero.background']
    )

    await wrapper.unmount()
  })

  describe('with designV1Enabled', () => {
    const setDesignV1 = (enabled: boolean) => {
      useRuntimeConfig().public.designV1Enabled = enabled
    }

    afterEach(() => {
      setDesignV1(false)
    })

    it('keeps the photo, its veil and its skeleton while the flag is off', async () => {
      setDesignV1(false)
      const wrapper = await mountComponent()
      await flushPromises()

      expect(wrapper.find('.home-hero').classes()).not.toContain(
        'home-hero--gradient'
      )
      expect(wrapper.find('.home-hero__background-media').exists()).toBe(true)
      expect(wrapper.find('.home-hero__background-overlay').exists()).toBe(true)
      expect(wrapper.find('.home-hero__background-loader').exists()).toBe(true)

      await wrapper.unmount()
    })

    it('puts the hero on the gradient, without any background image, when the flag is on', async () => {
      setDesignV1(true)
      const wrapper = await mountComponent()
      await flushPromises()

      expect(wrapper.find('.home-hero').classes()).toContain(
        'home-hero--gradient'
      )
      expect(wrapper.find('.home-hero__background').exists()).toBe(false)
      expect(wrapper.find('.home-hero img').exists()).toBe(false)
      expect(
        wrapper.find('.home-hero').attributes('style') ?? ''
      ).not.toContain('background-image')
      expect(wrapper.find('.home-hero__title').text()).toBe(
        messages['home.hero.title']
      )

      await wrapper.unmount()
    })
  })

  // VField cancels a click whose target is not the focused element (GOU-4146). jsdom does not reproduce
  // that cancellation, so the test checks the click stops at the submit button and still submits the form.
  it('stops the search button click before VField and submits the search', async () => {
    const wrapper = await mountSuspended(HomeHeroSection, {
      props: { searchQuery: 'four', minSuggestionQueryLength: 2 },
      attachTo: document.body,
    })
    await flushPromises()

    const fieldClick = vi.fn()
    wrapper.get('.v-field').element.addEventListener('click', fieldClick)

    const button = wrapper.get('button.home-hero__search-submit')
    expect(button.attributes('type')).toBe('submit')
    await button.trigger('click')

    expect(fieldClick).not.toHaveBeenCalled()
    expect(wrapper.emitted('submit')).toHaveLength(1)

    await wrapper.unmount()
    document.body.innerHTML = ''
  })
})
