import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'

import QuestionTrackingView from './QuestionTrackingView.vue'

const mountView = (props: Record<string, unknown>) =>
  mountSuspended(QuestionTrackingView, {
    props: {
      tracking: null,
      failure: null,
      answering: false,
      publishedPath: '/questions',
      ...props,
    },
  })

describe('QuestionTrackingView', () => {
  it('shows the waiting screen while the grill is prepared', async () => {
    const wrapper = await mountView({
      tracking: { status: 'submitted', reformulation: 'Quel lave-linge ?' },
    })
    expect(wrapper.find('[data-test="question-waiting"]').exists()).toBe(true)
    expect(
      wrapper.find('[data-test="tracking-reformulation"]').text()
    ).toContain('Quel lave-linge ?')
  })

  it('shows the grill when it is ready', async () => {
    const wrapper = await mountView({
      tracking: {
        status: 'grill_ready',
        grill: [
          { id: 'q1', text: 'Budget ?', options: ['A', 'B'], multiple: false },
        ],
      },
    })
    expect(wrapper.find('[data-test="question-grill"]').exists()).toBe(true)
  })

  it('waits for the article once the grill is answered', async () => {
    const wrapper = await mountView({ tracking: { status: 'generating' } })
    expect(wrapper.find('[data-test="question-waiting"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="question-grill"]').exists()).toBe(false)
  })

  it('links to the published page', async () => {
    const wrapper = await mountView({
      tracking: { status: 'published', verticalId: 'tv', slug: 'q' },
      publishedPath: '/tv/questions/q',
    })
    expect(
      wrapper.findComponent('[data-test="tracking-published-link"]').props('to')
    ).toBe('/tv/questions/q')
  })

  it('explains a rejection and an unknown token', async () => {
    const rejected = await mountView({
      tracking: { status: 'rejected', rejectionReason: 'Hors périmètre.' },
    })
    expect(rejected.text()).toContain('Hors périmètre.')
    const unknown = await mountView({ failure: 'unknown' })
    expect(unknown.find('[data-test="tracking-unknown"]').exists()).toBe(true)
  })
})
