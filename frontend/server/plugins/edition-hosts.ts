import { configureEditionHosts } from '~~/shared/utils/editions'

/** Host map of the server routes (ADR 0025), read before the first request. */
export default defineNitroPlugin(() => {
  configureEditionHosts(useRuntimeConfig().public.editionHosts)
})
