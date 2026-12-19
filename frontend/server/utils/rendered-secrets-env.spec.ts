// @vitest-environment node
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { dirname, join } from 'node:path'
import { pathToFileURL } from 'node:url'

import { afterEach, describe, expect, it } from 'vitest'

/**
 * Env lines that scripts/deploy/render-service-secrets.sh writes into the
 * frontend-ssr secrets env_file (/etc/open4goods/frontend.env, GOU-1041,
 * GOU-1694), read from the script's table, with the consumer each one must reach.
 */
const script = readFileSync(
  new URL('../../../scripts/deploy/render-service-secrets.sh', import.meta.url),
  'utf8'
)
const renderedKeys = [...script.matchAll(/^frontend \S+ env (\S+) /gm)].map(
  match => match[1]
)

/** NUXT_* lines: overrides of the built runtime config, applied by Nitro at startup. */
const RUNTIME_CONFIG_KEYS: Record<string, string> = {
  NUXT_GOOGLE_OAUTH_CLIENT_ID: 'googleOauthClientId',
  NUXT_GOOGLE_OAUTH_CLIENT_SECRET: 'googleOauthClientSecret',
  NUXT_MACHINE_TOKEN: 'machineToken',
  NUXT_METRIKS_API_KEY: 'metriksApiKey',
  NUXT_METRIKS_FRONT_API_KEY: 'metriksFrontApiKey',
}

/**
 * Other lines, read from the process environment: MACHINE_TOKEN by the token
 * check of publish-frontend.sh (open4goods-config), FRONT_SECURITY_JWT_SECRET by
 * requireAdminAccess at request time (covered by auth.spec.ts).
 */
const PROCESS_ENV_KEYS = ['MACHINE_TOKEN', 'FRONT_SECURITY_JWT_SECRET']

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

/**
 * The built runtime config. Loaded at run time: nuxt.config.ts is typed by the
 * `node` project, with the module options that the `server` project lacks.
 */
const loadRuntimeConfig = async () => {
  const module = await import(
    new URL('../../nuxt.config.ts', import.meta.url).href
  )
  return (module.default as { runtimeConfig: Record<string, unknown> })
    .runtimeConfig
}

describe('frontend env lines rendered from the GitHub Environment', () => {
  const saved = { ...process.env }

  afterEach(() => {
    process.env = { ...saved }
  })

  it('renders exactly the lines whose consumer is known', () => {
    expect([...renderedKeys].sort()).toEqual(
      [...Object.keys(RUNTIME_CONFIG_KEYS), ...PROCESS_ENV_KEYS].sort()
    )
  })

  it('each NUXT_* line overrides its runtime config key at startup', async () => {
    const applyEnv = await loadApplyEnv()
    const builtRuntimeConfig = await loadRuntimeConfig()
    for (const [envKey, configKey] of Object.entries(RUNTIME_CONFIG_KEYS)) {
      const runtimeConfig = structuredClone(builtRuntimeConfig)
      expect(runtimeConfig, configKey).toHaveProperty(configKey)

      process.env[envKey] = `rendered-${configKey}`
      applyEnv(runtimeConfig, { prefix: 'NITRO_', altPrefix: 'NUXT_' })

      expect(runtimeConfig[configKey], envKey).toBe(`rendered-${configKey}`)
    }
  })
})
