import { useQuestionsService } from '~~/shared/api-client/services/questions.services'
import { getDomainLanguageFromHostname } from '~~/shared/utils/domain-language'
import { QUESTIONS_SITEMAP_KEY } from '~~/shared/utils/sitemap-config'
import type { QuestionSummaryDto } from '~~/shared/api-client'
import { questionsToSitemapUrls } from '~~/server/utils/question-sitemap'

const QUESTIONS_SITEMAP_FILENAME = `${QUESTIONS_SITEMAP_KEY}.xml`
const PAGE_SIZE = 100
/** Safety bound: 50,000 URLs is the sitemap protocol limit. */
const MAX_PAGES = 500

/**
 * Registers the sitemap of the published visitor Question pages (ADR 0023). The pages live in the
 * front-api index, not in the build, so the list is read at request time. A failing or disabled feature
 * yields an empty sitemap, never an error; a disabled feature is also left out of the sitemap index.
 */
export default (nitroApp: import('nitropack/types').NitroApp) => {
  // While the feature is off the sitemap is empty: an empty <urlset> is reported as an error by Search
  // Console, so it stays out of the index (GOU-4310). Beta (flag on) keeps it listed.
  nitroApp.hooks.hook('sitemap:index-resolved', ctx => {
    if (useRuntimeConfig().public.questionsEnabled) {
      return
    }
    ctx.sitemaps = ctx.sitemaps.filter(
      entry => !entry.sitemap.endsWith(`/${QUESTIONS_SITEMAP_FILENAME}`)
    )
  })

  nitroApp.hooks.hook('sitemap:sources', async ctx => {
    if (
      ctx.sitemapName !== QUESTIONS_SITEMAP_KEY &&
      ctx.sitemapName !== QUESTIONS_SITEMAP_FILENAME
    ) {
      return
    }

    if (!useRuntimeConfig().public.questionsEnabled) {
      return
    }

    const headers = ctx.event?.node?.req?.headers
    const forwardedHost = headers?.['x-forwarded-host']
    const host =
      (Array.isArray(forwardedHost) ? forwardedHost[0] : forwardedHost) ??
      headers?.host
    const hostname = (Array.isArray(host) ? host[0] : host) ?? 'nudger.fr'
    const { domainLanguage } = getDomainLanguageFromHostname(hostname)

    if (domainLanguage !== 'fr') {
      return
    }

    const items: QuestionSummaryDto[] = []
    try {
      const service = useQuestionsService(domainLanguage)
      for (let page = 0; page < MAX_PAGES; page += 1) {
        const result = await service.listPages({ page, size: PAGE_SIZE })
        items.push(...(result.data ?? []))
        if (page + 1 >= (result.page?.totalPages ?? 0)) {
          break
        }
      }
    } catch (error) {
      console.error(
        'Question pages sitemap unavailable',
        error instanceof Error ? error.message : error
      )
    }

    if (!items.length) {
      return
    }

    ctx.sources.push({
      context: {
        name: 'question-pages',
        description: 'Published visitor Question pages',
      },
      sourceType: 'user',
      urls: questionsToSitemapUrls(items),
    })
  })
}
