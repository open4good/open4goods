import { beforeEach, describe, expect, it, vi } from 'vitest'

// The real generated QuestionsApi and runtime run; only the transport is captured, so the
// headers asserted below are the ones front-api would receive (GOU-2818).
const fetchApiMock = vi.hoisted(() => vi.fn())

vi.mock('./createBackendApiConfig', async () => {
  const { Configuration } = await import('..')
  return {
    createBackendApiConfig: () =>
      new Configuration({
        basePath: 'https://api.test',
        headers: { 'X-Shared-Token': 'machine-token' },
        fetchApi: fetchApiMock,
      }),
  }
})

const { useQuestionsService } = await import('./questions.services')

const sentHeaders = (call = 0): Record<string, string> =>
  (fetchApiMock.mock.calls[call]?.[1] as RequestInit).headers as Record<
    string,
    string
  >

describe('useQuestionsService headers', () => {
  beforeEach(() => {
    fetchApiMock.mockReset()
    fetchApiMock.mockImplementation(
      async (url: string) =>
        new Response(url.includes('/questions/similar') ? '[]' : '{}', {
          status: 200,
          headers: { 'content-type': 'application/json' },
        })
    )
  })

  it('keeps the machine token and the JSON content type next to the client IP on a POST', async () => {
    await useQuestionsService('fr-FR', '203.0.113.7').submit({
      verticalId: 'tv',
      question: 'Quelle taille de télé pour un salon de 20 m² ?',
      hCaptchaResponse: 'captcha',
    })

    expect(sentHeaders()).toMatchObject({
      'X-Shared-Token': 'machine-token',
      'Content-Type': 'application/json',
      'X-Forwarded-For': '203.0.113.7',
      'X-Real-Ip': '203.0.113.7',
    })
  })

  it('keeps the machine token next to the client IP on a GET', async () => {
    await useQuestionsService('fr-FR', '203.0.113.7').track('secret-token')

    expect(sentHeaders()).toMatchObject({
      'X-Shared-Token': 'machine-token',
      'X-Forwarded-For': '203.0.113.7',
    })
  })

  it('keeps the machine token on grill answers and similar questions', async () => {
    const service = useQuestionsService('de-AT', '203.0.113.7')
    await service.answerGrill('secret-token', [])
    await service.similar('quelle taille')

    expect(sentHeaders(0)).toMatchObject({
      'X-Shared-Token': 'machine-token',
      'Content-Type': 'application/json',
      'X-Forwarded-For': '203.0.113.7',
    })
    expect(sentHeaders(1)).toMatchObject({
      'X-Shared-Token': 'machine-token',
      'X-Forwarded-For': '203.0.113.7',
    })
  })

  it('sends no forwarded IP header without a client IP', async () => {
    await useQuestionsService('fr-FR').submit({
      verticalId: 'tv',
      question: 'Quelle taille de télé pour un salon de 20 m² ?',
      hCaptchaResponse: 'captcha',
    })

    expect(sentHeaders()).toMatchObject({
      'X-Shared-Token': 'machine-token',
      'Content-Type': 'application/json',
    })
    expect(sentHeaders()).not.toHaveProperty('X-Forwarded-For')
    expect(sentHeaders()).not.toHaveProperty('X-Real-Ip')
  })
})
