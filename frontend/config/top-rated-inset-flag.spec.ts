// @vitest-environment node
import { pathToFileURL } from 'node:url'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

// DA lot 3 (GOU-4643): the "top rated" inset is on by default, as the list card B was by GOU-4362.
describe('topRatedInsetEnabled default (GOU-4643)', () => {
  it('is on without any environment variable', async () => {
    const module = await import(
      pathToFileURL(resolve(process.cwd(), 'nuxt.config.ts')).href
    )
    const { runtimeConfig } = module.default as {
      runtimeConfig: { public: { topRatedInsetEnabled: boolean } }
    }
    expect(runtimeConfig.public.topRatedInsetEnabled).toBe(true)
  })
})
