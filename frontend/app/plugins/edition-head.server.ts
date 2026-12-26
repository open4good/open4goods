import {
  getEditionFromHostname,
  getEditionManifestPath,
} from '~~/shared/utils/editions'

/**
 * Head tags of the edition (ADR 0025). In a plugin because `error.vue` replaces `app.vue` when the server renders an
 * error (GOU-5182). The host fixes them for the whole visit: the browser keeps those of the server.
 */
export default defineNuxtPlugin(() => {
  const { edition } = getEditionFromHostname(useRequestURL().hostname)

  useHead({
    htmlAttrs: { lang: edition },
    link: [{ rel: 'manifest', href: getEditionManifestPath(edition) }],
  })
  useSeoMeta({ ogLocale: edition.replace('-', '_') })
})
