import { describe, expect, it, vi } from 'vitest'

import { createHmac } from 'node:crypto'

import { createQuestionsEditorContext } from './questions-editor'

const runtimeConfig = vi.hoisted(() => ({
  jwtSecret: 'secret',
  machineToken: 'machine',
  apiUrl: 'http://backend',
  betaAccessEnabled: true,
  public: { tokenCookieName: 'access_token', editRoles: 'ROLE_SITEEDITOR' },
}))

vi.mock('#imports', () => ({ useRuntimeConfig: () => runtimeConfig }))
vi.mock('nuxt/app', () => ({ useRuntimeConfig: () => runtimeConfig }))
vi.mock('#app/nuxt', () => ({ useRuntimeConfig: () => runtimeConfig }))

const token = (roles: string[], amr = 'pwd') => {
  const enc = (o: object) =>
    Buffer.from(JSON.stringify(o)).toString('base64url')
  const head = enc({ alg: 'HS256' })
  const body = enc({
    roles,
    amr,
    token_use: 'access',
    exp: Math.floor(Date.now() / 1000) + 600,
  })
  const sig = createHmac('sha256', 'secret')
    .update(`${head}.${body}`)
    .digest('base64url')
  return `${head}.${body}.${sig}`
}

const eventWith = (cookie?: string, method = 'GET') =>
  ({
    method,
    node: {
      req: {
        headers: { host: 'nudger.fr', ...(cookie ? { cookie } : {}) },
      },
      res: { setHeader: vi.fn(), getHeader: vi.fn() },
    },
    context: {},
  }) as never

describe('createQuestionsEditorContext', () => {
  it('answers 401 without a session', () => {
    expect(() => createQuestionsEditorContext(eventWith())).toThrowError(
      expect.objectContaining({ statusCode: 401 })
    )
  })

  it('answers 403 for a session without the editor role', () => {
    const event = eventWith(`access_token=${token(['ROLE_USER'])}`)
    expect(() => createQuestionsEditorContext(event)).toThrowError(
      expect.objectContaining({ statusCode: 403 })
    )
  })

  it.each(['GET', 'POST'])(
    'answers 403 to the read-only service session of the beta (%s)',
    method => {
      const event = eventWith(
        `access_token=${token(['ROLE_ADMIN_READ'], 'service')}`,
        method
      )
      expect(() => createQuestionsEditorContext(event)).toThrowError(
        expect.objectContaining({ statusCode: 403 })
      )
    }
  )

  it('gives an API client to an editor', () => {
    const event = eventWith(`access_token=${token(['ROLE_SITEEDITOR'])}`)
    expect(createQuestionsEditorContext(event).api).toBeDefined()
  })
})
