import { mountSuspended } from '@nuxt/test-utils/runtime'
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest'
import type { Component } from 'vue'

import QuestionAskForm from './QuestionAskForm.vue'

vi.mock('@hcaptcha/vue3-hcaptcha', () => ({
  __esModule: true,
  default: {
    name: 'VueHcaptcha',
    props: ['sitekey', 'language', 'theme'],
    emits: ['verify', 'expired', 'error'],
    template: '<div />',
    methods: { reset() {} },
  },
}))

type FetchOptions = { method?: string; body?: unknown; signal?: AbortSignal }

const QUESTION = 'Quel téléviseur pour un salon lumineux ?'

describe('QuestionAskForm suggestions', () => {
  // The app starts in a hook of the test environment: not available before it.
  let nuxtApp: ReturnType<typeof useNuxtApp>
  let originalFetch: typeof nuxtApp.$fetch
  let runtimeConfig: ReturnType<typeof useRuntimeConfig>
  let originalEnabled: typeof runtimeConfig.public.questionsEnabled

  beforeAll(() => {
    nuxtApp = useNuxtApp()
    originalFetch = nuxtApp.$fetch
    runtimeConfig = useRuntimeConfig()
    originalEnabled = runtimeConfig.public.questionsEnabled
  })

  const fetchMock =
    vi.fn<(url: string, options?: FetchOptions) => Promise<unknown>>()

  const mountForm = async () => {
    const wrapper = await mountSuspended(QuestionAskForm, {
      props: { initialVerticalId: 'tv' },
    })
    vi.useFakeTimers()
    return wrapper
  }

  const type = async (
    wrapper: Awaited<ReturnType<typeof mountForm>>,
    text: string
  ) => {
    await wrapper.find('textarea').setValue(text)
  }

  beforeEach(() => {
    fetchMock.mockReset()
    nuxtApp.$fetch = fetchMock as unknown as typeof nuxtApp.$fetch
    runtimeConfig.public.questionsEnabled = true
  })

  afterEach(() => {
    vi.useRealTimers()
    nuxtApp.$fetch = originalFetch
    runtimeConfig.public.questionsEnabled = originalEnabled
  })

  it('sends the text in a POST body, never in the URL', async () => {
    fetchMock.mockResolvedValue([])
    const wrapper = await mountForm()

    await type(wrapper, QUESTION)
    await vi.advanceTimersByTimeAsync(400)

    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [url, options] = fetchMock.mock.calls[0]!
    expect(url).toBe('/api/questions/similar')
    expect(url).not.toContain('téléviseur')
    expect(options).toMatchObject({ method: 'POST', body: { q: QUESTION } })
    expect(options).not.toHaveProperty('query')
    expect(options).not.toHaveProperty('params')
    wrapper.unmount()
  })

  it('sends one request for fast typing and keeps only the latest one active', async () => {
    fetchMock.mockImplementation(() => new Promise(() => {}))
    const wrapper = await mountForm()

    await type(wrapper, 'Quel téléviseur')
    await type(wrapper, 'Quel téléviseur pour')
    await type(wrapper, 'Quel téléviseur pour un salon')
    await vi.advanceTimersByTimeAsync(400)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    const first = fetchMock.mock.calls[0]![1]!.signal!

    await type(wrapper, QUESTION)
    await vi.advanceTimersByTimeAsync(400)
    expect(fetchMock).toHaveBeenCalledTimes(2)
    const second = fetchMock.mock.calls[1]![1]!.signal!
    expect(first.aborted).toBe(true)
    expect(second.aborted).toBe(false)

    wrapper.unmount()
    expect(second.aborted).toBe(true)
  })

  it('aborts the pending request when the text becomes too short', async () => {
    fetchMock.mockImplementation(() => new Promise(() => {}))
    const wrapper = await mountForm()

    await type(wrapper, QUESTION)
    await vi.advanceTimersByTimeAsync(400)
    const signal = fetchMock.mock.calls[0]![1]!.signal!

    await type(wrapper, 'Quel')
    expect(signal.aborted).toBe(true)
    await vi.advanceTimersByTimeAsync(400)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })
})

// The widget reads its theme once, when it is built: it has to be rebuilt when the visitor changes the theme.
describe.each([
  ['QuestionAskForm', () => import('./QuestionAskForm.vue'), {}],
  [
    'ContactFormCard',
    () => import('~/components/domains/contact/ContactFormCard.vue'),
    { siteKey: 'key' },
  ],
  [
    'FeedbackSubmissionForm',
    () => import('~/components/domains/feedback/FeedbackSubmissionForm.vue'),
    { siteKey: 'key', currentLocale: 'fr-FR' },
  ],
] as const)('%s hCaptcha', (_name, load, props) => {
  it('is rebuilt in the theme the visitor chooses, its former token dropped', async () => {
    const runtimeConfig = useRuntimeConfig()
    const { hcaptchaSiteKey, questionsEnabled } = runtimeConfig.public
    runtimeConfig.public.hcaptchaSiteKey = 'key'
    runtimeConfig.public.questionsEnabled = true
    const { default: Form } = await load()
    const wrapper = await mountSuspended(Form as Component, { props })
    const themeName = useNuxtApp().$vuetify.theme.global.name
    const initialTheme = themeName.value
    const widget = () => wrapper.findComponent({ name: 'VueHcaptcha' })
    const submit = () => wrapper.find('button[type="submit"]')

    try {
      themeName.value = 'nudger-v1'
      await vi.waitFor(() => expect(widget().exists()).toBe(true))
      const former = widget().element
      widget().vm.$emit('verify', 'token')
      await nextTick()
      expect(submit().attributes('disabled')).toBeUndefined()

      themeName.value = 'dark-v1'
      await nextTick()
      expect(widget().element).not.toBe(former)
      expect(widget().props('theme')).toBe('dark')
      expect(submit().attributes('disabled')).toBeDefined()
    } finally {
      themeName.value = initialTheme
      Object.assign(runtimeConfig.public, { hcaptchaSiteKey, questionsEnabled })
      wrapper.unmount()
    }
  })
})
