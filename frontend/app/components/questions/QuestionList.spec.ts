import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import QuestionList from './QuestionList.vue'

describe('QuestionList', () => {
  it('links a page with its vertical', async () => {
    const wrapper = await mountSuspended(QuestionList, {
      props: { items: [{ verticalId: 'tv', slug: 'a', reformulation: 'Q ?' }] },
    })
    expect(wrapper.find('a').attributes('href')).toBe('/tv/questions/a')
  })

  it('renders no link without verticalId', async () => {
    const wrapper = await mountSuspended(QuestionList, {
      props: { items: [{ slug: 'a', reformulation: 'Q ?' }] },
    })
    expect(wrapper.find('a').exists()).toBe(false)
    expect(wrapper.html()).not.toContain('href="//')
    expect(wrapper.text()).toContain('Q ?')
  })
})
