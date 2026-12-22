import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'

import type { QuestionTrackingDto } from '~~/shared/api-client'

// The published page is keyed by vertical id (`/{verticalId}/questions/{slug}`), not by the
// vertical home URL: « Lire la réponse » must point to it (GOU-2818).
const tracking = ref<QuestionTrackingDto | null>(null)

vi.mock('~/composables/questions/useQuestionTracking', () => ({
  useQuestionTracking: () => ({
    tracking,
    failure: ref(null),
    answering: ref(false),
    start: vi.fn(),
    answerGrill: vi.fn(),
  }),
}))
vi.mock('~/composables/questions/useQuestionsAnalytics', () => ({
  useQuestionsAnalytics: () => ({
    trackGrillShown: vi.fn(),
    trackGrillAnswered: vi.fn(),
    trackPublishedView: vi.fn(),
  }),
}))
mockNuxtImport('useRoute', () => () => ({
  path: '/questions/suivi/secret',
  params: { token: 'secret' },
}))

const QuestionTrackingViewStub = defineComponent({
  name: 'QuestionTrackingView',
  props: { publishedPath: { type: String, required: true } },
  setup(props) {
    return () => h('a', { 'data-test': 'published', href: props.publishedPath })
  },
})

const mountTrackingPage = async () => {
  const component = (await import('./[token].vue')).default
  return mountSuspended(component, {
    global: { stubs: { QuestionTrackingView: QuestionTrackingViewStub } },
  })
}

describe('question tracking page', () => {
  beforeEach(() => {
    useRuntimeConfig().public.questionsEnabled = true
  })
  afterEach(() => {
    useRuntimeConfig().public.questionsEnabled = false
    tracking.value = null
  })

  it('links a published question to its vertical id page', async () => {
    tracking.value = {
      status: 'published',
      verticalId: 'tv',
      slug: 'quelle-taille',
    }

    const wrapper = await mountTrackingPage()

    expect(wrapper.get('[data-test="published"]').attributes('href')).toBe(
      '/tv/questions/quelle-taille'
    )
  })

  it('falls back to the hub while the question is not published', async () => {
    tracking.value = { status: 'awaiting_review' }

    const wrapper = await mountTrackingPage()

    expect(wrapper.get('[data-test="published"]').attributes('href')).toBe(
      '/questions'
    )
  })
})
