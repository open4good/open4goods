import { resolveStaticPagePaths } from '~~/shared/utils/edition-indexing'

/** hreflang links of every static page, from the table of the slugs: a new page needs nothing. */
export default defineNuxtPlugin(() => {
  const route = useRoute()
  const error = useError()

  useHreflang(() => (error.value ? {} : resolveStaticPagePaths(route)))
})
