import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import type { VBtn } from 'vuetify/components'

import QuestionTrackingView from './QuestionTrackingView.vue'

const mountView = (props: Record<string, unknown>, attach = false) =>
  mountSuspended(QuestionTrackingView, {
    attachTo: attach ? document.body : undefined,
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
      wrapper
        .findComponent<typeof VBtn>(
          '[data-test="tracking-published-link"]'
        )
        .props('to')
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

  it('shows failed and unavailable states with actions', async () => {
    const failed = await mountView({
      tracking: { status: 'failed' },
      failure: 'failed',
    })
    expect(failed.find('[data-test="tracking-failed"]').exists()).toBe(true)
    const unavailable = await mountView({ failure: 'unavailable' })
    await unavailable.find('[data-test="tracking-retry"]').trigger('click')
    expect(unavailable.emitted('retry')).toHaveLength(1)
  })

  it('announces the status only when it changes', async () => {
    const wrapper = await mountView({ tracking: { status: 'submitted' } })
    const region = () => wrapper.find('[data-test="tracking-announcement"]')
    const before = region().text()
    expect(before).not.toBe('')
    await wrapper.setProps({
      tracking: { status: 'submitted', reformulation: 'x' },
    })
    expect(region().text()).toBe(before)
    await wrapper.setProps({ tracking: { status: 'generating' } })
    expect(region().text()).not.toBe(before)
  })

  it('moves the focus to the grill title when it arrives', async () => {
    const wrapper = await mountView({ tracking: { status: 'submitted' } }, true)
    await wrapper.setProps({
      tracking: {
        status: 'grill_ready',
        grill: [{ id: 'q1', text: 'B ?', options: ['A'], multiple: false }],
      },
    })
    await nextTick()
    expect(wrapper.find('[data-test="question-grill"] h2').element).toBe(
      document.activeElement
    )
  })
})
