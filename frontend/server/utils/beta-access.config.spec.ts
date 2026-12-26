import { createRequire } from 'node:module'
import { dirname, join } from 'node:path'
import { pathToFileURL } from 'node:url'

import { afterEach, describe, expect, it } from 'vitest'

import { isBetaAccessEnabled, parseBetaAccessRoles } from './beta-access'

/** Nitro's own env override, resolved from the installed nuxt. */
const loadApplyEnv = async () => {
  const fromFrontend = createRequire(import.meta.url)
  const fromNuxt = createRequire(fromFrontend.resolve('nuxt/package.json'))
  const nitropack = dirname(fromNuxt.resolve('nitropack/package.json'))
  const module = await import(
    pathToFileURL(join(nitropack, 'dist/runtime/internal/utils.env.mjs')).href
  )
  return module.applyEnv as (
    config: Record<string, unknown>,
    options: { prefix: string; altPrefix: string }
  ) => Record<string, unknown>
}

const loadRuntimeConfig = async () => {
  const module = await import(
    new URL('../../nuxt.config.ts', import.meta.url).href
  )
  return structuredClone(
    (module.default as { runtimeConfig: Record<string, unknown> }).runtimeConfig
  )
}

const saved = { ...process.env }

afterEach(() => {
  process.env = { ...saved }
})

describe('beta gate runtime config (GOU-3900)', () => {
  it('is off by default, with ROLE_BETA_ACCESS, and server-only', async () => {
    const runtimeConfig = await loadRuntimeConfig()
    const publicConfig = runtimeConfig.public as Record<string, unknown>

    expect(isBetaAccessEnabled(runtimeConfig)).toBe(false)
    expect(parseBetaAccessRoles(runtimeConfig.betaAccessRoles)).toEqual([
      'ROLE_BETA_ACCESS',
    ])
    expect(publicConfig).not.toHaveProperty('betaAccessEnabled')
    expect(publicConfig).not.toHaveProperty('betaAccessRoles')
  })

  it('is switched on by NUXT_BETA_ACCESS_ENABLED and NUXT_BETA_ACCESS_ROLES at startup', async () => {
    const applyEnv = await loadApplyEnv()
    const runtimeConfig = await loadRuntimeConfig()

    process.env.NUXT_BETA_ACCESS_ENABLED = 'true'
    process.env.NUXT_BETA_ACCESS_ROLES = 'ROLE_BETA_ACCESS,ROLE_QA'
    applyEnv(runtimeConfig, { prefix: 'NITRO_', altPrefix: 'NUXT_' })

    expect(isBetaAccessEnabled(runtimeConfig)).toBe(true)
    expect(parseBetaAccessRoles(runtimeConfig.betaAccessRoles)).toEqual([
      'ROLE_BETA_ACCESS',
      'ROLE_QA',
    ])
  })
})

describe('Google SSO extra redirect URIs runtime config (GOU-5327)', () => {
  it('is empty by default, server-only, and set by NUXT_GOOGLE_OAUTH_EXTRA_REDIRECT_URIS', async () => {
    const applyEnv = await loadApplyEnv()
    const runtimeConfig = await loadRuntimeConfig()
    const uris =
      'https://beta-be.nudger.fr/auth/google/callback,https://beta-at.nudger.fr/auth/google/callback'

    expect(runtimeConfig.googleOauthExtraRedirectUris).toBe('')
    expect(runtimeConfig.public).not.toHaveProperty(
      'googleOauthExtraRedirectUris'
    )

    process.env.NUXT_GOOGLE_OAUTH_EXTRA_REDIRECT_URIS = uris
    applyEnv(runtimeConfig, { prefix: 'NITRO_', altPrefix: 'NUXT_' })

    expect(runtimeConfig.googleOauthExtraRedirectUris).toBe(uris)
  })
})
