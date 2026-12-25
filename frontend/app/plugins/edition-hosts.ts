import { configureEditionHosts } from '~~/shared/utils/editions'

/** Host map of the pages (ADR 0025): the server render and the browser each hold their own copy of the module. */
export default defineNuxtPlugin({
  name: 'edition-hosts',
  enforce: 'pre',
  setup() {
    configureEditionHosts(useRuntimeConfig().public.editionHosts)
  },
})
