import {
  applyEditionToI18nConfig,
  configureEditionHosts,
  resolveEdition,
} from '~~/shared/utils/editions'

/**
 * Host map of the server (ADR 0025), read before the first request. Each request then gives its edition to the i18n
 * module through its own copy of the runtime config: the server render, the page and, by the payload, the browser use
 * the same locale and the same routes.
 */
export default defineNitroPlugin(nitroApp => {
  configureEditionHosts(useRuntimeConfig().public.editionHosts)

  nitroApp.hooks.hook('request', event => {
    if (event.path.startsWith('/api/')) {
      return
    }

    const { headers } = event.node.req
    const { edition } = resolveEdition(
      headers['x-forwarded-host'] ?? headers.host,
      { logPrefix: '[i18n]' }
    )

    applyEditionToI18nConfig(useRuntimeConfig(event).public.i18n, edition)
  })
})
