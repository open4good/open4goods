import {
  applyEditionToI18nConfig,
  applyEditionToPlausibleConfig,
  configureEditionHosts,
  resolveEdition,
} from '~~/shared/utils/editions'

/**
 * Host map of the server (ADR 0025), read before the first request. Each request then gives its edition to the i18n
 * module and its site to Plausible through its own copy of the runtime config: the server render, the page and, by the
 * payload, the browser use the same locale, the same routes and the same site.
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

    const { i18n, plausible } = useRuntimeConfig(event).public
    applyEditionToI18nConfig(i18n, edition)
    applyEditionToPlausibleConfig(plausible, edition)
  })
})
