import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import HomeCtaSection from './HomeCtaSection.vue'

afterEach(() => {
  document.body.innerHTML = ''
})

// VField cancels a click whose target is not the focused element (GOU-4146). jsdom does not reproduce
// that cancellation, so the test checks the click stops at the submit button and still submits the form.
describe('HomeCtaSection search submit button (GOU-4146)', () => {
  it('stops the click before VField and submits the search', async () => {
    const wrapper = await mountSuspended(HomeCtaSection, {
      props: { searchQuery: 'four', categoriesLandingUrl: '/categories' },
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
  })
})
