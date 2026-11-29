import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import QuestionAskButton from './QuestionAskButton.vue'

describe('QuestionAskButton', () => {
  it('is a button, not a crawlable link', async () => {
    const wrapper = await mountSuspended(QuestionAskButton, {
      props: { verticalId: 'tv', source: 'product', productName: 'X' },
    })
    expect(wrapper.find('a[href]').exists()).toBe(false)
    expect(wrapper.find('button').exists()).toBe(true)
  })
})
