import { setResponseHeader } from 'h3'

import {
  DEFAULT_EDITION,
  applyEditionToI18nConfig,
  applyEditionToPlausibleConfig,
  configureEditionHosts,
  configureEditionStatuses,
  getEditionOrigin,
  isEditionLive,
  resolveEdition,
} from '~~/shared/utils/editions'
import { NOINDEX_ROBOTS } from '~~/shared/utils/sitemap-config'

/**
 * Host map of the server (ADR 0025), read before the first request. Each request then gives its edition to the i18n
 * module and its site to Plausible through its own copy of the runtime config: the server render, the page and, by the
 * payload, the browser use the same locale, the same routes and the same site.
 *
 * A closed edition answers `X-Robots-Tag: noindex, follow` on everything, files and errors included.
 */
export default defineNitroPlugin(nitroApp => {
  const { editionHosts, editionStatuses } = useRuntimeConfig().public
  configureEditionHosts(editionHosts)
  configureEditionStatuses(editionStatuses)

  nitroApp.hooks.hook('request', event => {
    if (event.path.startsWith('/api/')) {
      return
    }

    const { headers } = event.node.req
    const { edition } = resolveEdition(
      headers['x-forwarded-host'] ?? headers.host,
      { logPrefix: '[i18n]' }
    )

    if (!isEditionLive(edition)) {
      setResponseHeader(event, 'X-Robots-Tag', NOINDEX_ROBOTS)
    }

    const { i18n, plausible } = useRuntimeConfig(event).public
    applyEditionToI18nConfig(i18n, edition)
    applyEditionToPlausibleConfig(plausible, edition)
  })

  // The sitemaps take their origin from `nuxt-site-config`, whose URL is the one of the default edition. Its middleware
  // runs once per request; same priority as its own per-host settings.
  nitroApp.hooks.hook('site-config:init', ({ event, siteConfig }) => {
    const { headers } = event.node.req
    const { edition } = resolveEdition(
      headers['x-forwarded-host'] ?? headers.host,
      { logUnknownHost: false }
    )
    const url = getEditionOrigin(edition)

    if (edition !== DEFAULT_EDITION && url) {
      siteConfig.push({ _context: 'edition', _priority: 0, url })
    }
  })
})
