import { afterEach, describe, expect, it, vi } from 'vitest'

import { postThroughDollarFetch } from './dollar-fetch-caller'

// `app/plugins/csrf-fetch.ts` puts the CSRF-aware client on `globalThis.$fetch`. Nuxt 4.7 auto-imports
// `$fetch`, bound to its own client: the POSTs of the contact and feedback pages would lose their token
// (GOU-4843). The `imports:sources` hook of nuxt.config.ts removes that import.
describe('$fetch in the app code', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('reads the client of globalThis at each call', async () => {
    const replaced = vi.fn().mockResolvedValue('csrf')
    vi.stubGlobal('$fetch', replaced)

    await expect(postThroughDollarFetch()).resolves.toBe('csrf')
    expect(replaced).toHaveBeenCalledWith('/api/contact', { method: 'POST' })
  })
})
