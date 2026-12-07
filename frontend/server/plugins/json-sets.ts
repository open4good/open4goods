import { setsToArrays } from '../utils/sets-to-arrays'

/**
 * Writes the `Set`s of the generated client as arrays in every JSON response
 * (GOU-3824): without it, `JSON.stringify` sends `{}`, e.g.
 * `base.externalIds.mpn` of `/api/products/{gtin}`, also during SSR, which
 * calls `/api` through the same Nitro app. Cached handlers
 * (`cachedEventHandler`) store their body before this hook: they return
 * `setsToArrays(...)` themselves.
 */
export default defineNitroPlugin(nitroApp => {
  nitroApp.hooks.hook('beforeResponse', (_event, response) => {
    response.body = setsToArrays(response.body)
  })
})
