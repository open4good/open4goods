import { mountSuspended } from '@nuxt/test-utils/runtime'
import { clearNuxtData, useNuxtApp } from '#imports'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import BlogArticleBody from '~/components/domains/blog/BlogArticleBody.vue'
import TvSizeCalculator from './TvSizeCalculator.vue'

const trackEventMock = vi.hoisted(() => vi.fn())
const fetchCategoryByIdMock = vi.hoisted(() => vi.fn())
vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({ fetchCategoryById: fetchCategoryByIdMock }),
}))
vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({ trackEvent: trackEventMock }),
}))

describe('TvSizeCalculator', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    fetchCategoryByIdMock.mockResolvedValue({
      verticalHomeUrl: 'televiseurs',
      subCategories: [
        { id: 'medium_screens', slug: 'ecrans-moyens' },
        { id: 'large_screens', slug: 'grands-ecrans' },
      ],
    })
  })

  afterEach(() => {
    vi.useRealTimers()
    trackEventMock.mockReset()
    fetchCategoryByIdMock.mockReset()
    clearNuxtData()
  })

  it('renders the default result (3 m, 4K) without any interaction', async () => {
    const wrapper = await mountSuspended(TvSizeCalculator)
    const text = wrapper.get('[data-test="tv-size-result"]').text()
    expect(text).toContain('79')
    expect(text).toContain('98')
    expect(text).toContain('85')
    expect(
      wrapper.get('[data-test="tv-size-result"]').attributes()
    ).toMatchObject({ 'aria-live': 'polite' })
    expect(trackEventMock).not.toHaveBeenCalled()
  })

  it('exposes labelled inputs and a radio fieldset', async () => {
    const wrapper = await mountSuspended(TvSizeCalculator)
    const input = wrapper.get('[data-test="tv-size-distance"]')
    expect(
      wrapper.find(`label[for="${input.attributes('id')}"]`).exists()
    ).toBe(true)
    expect(wrapper.find('fieldset legend').exists()).toBe(true)
    expect(wrapper.findAll('input[type="radio"]')).toHaveLength(2)
  })

  // GOU-4617: an article sets level 2 when the calculator comes before its first H2.
  it.each([
    { props: {}, tag: 'H3' },
    { props: { headingLevel: 2 as const }, tag: 'H2' },
  ])('renders its title as $tag with $props', async ({ props, tag }) => {
    const wrapper = await mountSuspended(TvSizeCalculator, { props })
    const headings = wrapper.findAll('h1, h2, h3, h4, h5, h6')
    expect(headings.map(({ element }) => element.tagName)).toEqual([tag])
    expect(headings[0]!.classes()).toContain('tv-size-calculator__title')
    expect(headings[0]!.text()).not.toBe('')
    expect(headings[0]!.attributes('id')).toBe(
      wrapper
        .get('[data-test="tv-size-calculator"]')
        .attributes('aria-labelledby')
    )
  })

  it.each([
    { attrs: { 'heading-level': '2' }, tag: 'H2' },
    { attrs: { 'heading-level': 2 }, tag: 'H2' },
    { attrs: { 'heading-level': '1' }, tag: 'H3' },
    { attrs: { 'heading-level': 'x' }, tag: 'H3' },
    { attrs: {}, tag: 'H3' },
  ])(
    'renders its title as $tag in an article with $attrs',
    async ({ attrs, tag }) => {
      vi.useRealTimers()
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
      const wrapper = await mountSuspended(BlogArticleBody, {
        props: {
          document: {
            body: {
              type: 'minimark',
              value: [['tv-size-calculator', attrs]],
            },
          },
          showAssistant: false,
        },
      })
      const title = await vi.waitFor(() =>
        wrapper.get('[data-test="tv-size-title"]')
      )
      const propWarnings = warn.mock.calls
        .map(call => String(call[0]))
        .filter(message => /prop/i.test(message))
      warn.mockRestore()

      expect(title.element.tagName).toBe(tag)
      expect(propWarnings).toEqual([])
    }
  )

  it('recomputes and tracks one debounced calcul event on change', async () => {
    const wrapper = await mountSuspended(TvSizeCalculator)
    await wrapper.get('[data-test="tv-size-distance"]').setValue('2')
    await wrapper.get('[data-test="tv-size-resolution-full-hd"]').setValue()
    const text = wrapper.get('[data-test="tv-size-result"]').text()
    expect(text).toContain('39')
    expect(text).toContain('43')

    expect(trackEventMock).not.toHaveBeenCalled()
    vi.advanceTimersByTime(800)
    expect(trackEventMock).toHaveBeenCalledTimes(1)
    expect(trackEventMock).toHaveBeenCalledWith('calculateur_tv', {
      props: { action: 'calcul', taille: 43, resolution: 'full-hd' },
    })
  })

  it('links to the sub-category of the size and tracks the click', async () => {
    const wrapper = await mountSuspended(TvSizeCalculator)
    await flushPromises()
    const link = wrapper.get('[data-test="tv-size-link"]')
    expect(link.attributes('href')).toBe('/televiseurs/grands-ecrans')
    await link.trigger('click')
    expect(trackEventMock).toHaveBeenCalledWith('calculateur_tv', {
      props: { action: 'clic_sous_categorie', taille: 85, resolution: '4k' },
    })
  })

  // GOU-4321: the full TV category weighed 95 KB in the payload of the article.
  it('keeps only the home URL and the sub-category slugs in the payload', async () => {
    fetchCategoryByIdMock.mockResolvedValue({
      id: 'tv',
      verticalHomeUrl: 'televiseurs',
      attributesConfig: { configs: [{ key: 'DIAGONALE_POUCES' }] },
      subCategories: [
        {
          id: 'large_screens',
          slug: 'grands-ecrans',
          title: 'Grands écrans',
          activatedFilters: [{ key: 'DIAGONALE_POUCES' }],
        },
      ],
    })
    await mountSuspended(TvSizeCalculator)

    expect(useNuxtApp().payload.data['tv-size-calculator:category']).toEqual({
      verticalHomeUrl: 'televiseurs',
      subCategories: [{ id: 'large_screens', slug: 'grands-ecrans' }],
    })
  })

  it('hides the link when the category is unavailable', async () => {
    fetchCategoryByIdMock.mockRejectedValue(new Error('down'))
    const wrapper = await mountSuspended(TvSizeCalculator)
    expect(wrapper.find('[data-test="tv-size-link"]').exists()).toBe(false)
  })
})
