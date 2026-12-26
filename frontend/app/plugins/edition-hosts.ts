import {
  configureEditionHosts,
  configureEditionStatuses,
} from '~~/shared/utils/editions'

/** Host map and statuses of the pages (ADR 0025): the server render and the browser each hold their own copy of the module. */
export default defineNuxtPlugin({
  name: 'edition-hosts',
  enforce: 'pre',
  setup() {
    const { editionHosts, editionStatuses } = useRuntimeConfig().public

    configureEditionHosts(editionHosts)
    configureEditionStatuses(editionStatuses)
  },
})
