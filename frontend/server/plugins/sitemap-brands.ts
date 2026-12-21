import { useBrandsService } from '~~/shared/api-client/services/brands.services'
import { getDomainLanguageFromHostname } from '~~/shared/utils/domain-language'
import { BRANDS_SITEMAP_KEY } from '~~/shared/utils/sitemap-config'

const BRANDS_SITEMAP_FILENAME = `${BRANDS_SITEMAP_KEY}.xml`

/** Path of a brand page, as its canonical URL (`app/pages/marques/[slug].vue`). */
export const buildBrandPagePath = (slug: string): string =>
  `/marques/${encodeURIComponent(slug)}`

/**
 * Registers the sitemap of the brand pages (GOU-4663), read at request time from `GET /brands/slugs`:
 * a slug is listed if and only if its page answers 200. While `brandPagesEnabled` is off the sitemap
 * is neither served nor listed in the index, like the question pages (GOU-4310).
 *
 * front-api down: the hook throws a 503 instead of serving an empty `<urlset>` as valid. The sitemap
 * module caches the XML with stale-while-revalidate and never caches an error, so a failed refresh
 * keeps serving the last good sitemap, and a cold start answers 503 until front-api answers.
 */
export default (nitroApp: import('nitropack/types').NitroApp) => {
  nitroApp.hooks.hook('sitemap:index-resolved', ctx => {
    if (useRuntimeConfig().public.brandPagesEnabled) {
      return
    }
    ctx.sitemaps = ctx.sitemaps.filter(
      entry => !entry.sitemap.endsWith(`/${BRANDS_SITEMAP_FILENAME}`)
    )
  })

  nitroApp.hooks.hook('sitemap:sources', async ctx => {
    if (
      ctx.sitemapName !== BRANDS_SITEMAP_KEY &&
      ctx.sitemapName !== BRANDS_SITEMAP_FILENAME
    ) {
      return
    }

    // `nuxt generate` prerenders every configured sitemap, index filter or not, without front-api: it
    // gets an empty sitemap instead of an error that would fail the build. The server answers 404/503.
    const prerendering = Boolean(import.meta.prerender)

    if (!useRuntimeConfig().public.brandPagesEnabled) {
      if (prerendering) {
        return
      }
      throw createError({ statusCode: 404, statusMessage: 'Not Found' })
    }

    const headers = ctx.event?.node?.req?.headers
    const forwardedHost = headers?.['x-forwarded-host']
    const host =
      (Array.isArray(forwardedHost) ? forwardedHost[0] : forwardedHost) ??
      headers?.host
    const hostname = (Array.isArray(host) ? host[0] : host) ?? 'nudger.fr'
    const { domainLanguage } = getDomainLanguageFromHostname(hostname)

    // `/marques` belongs to the French edition only (ADR 0025).
    if (domainLanguage !== 'fr') {
      return
    }

    let slugs: string[]
    try {
      const brands = await useBrandsService(domainLanguage).getBrandSlugs()
      slugs = brands.map(brand => brand.slug?.trim() ?? '').filter(Boolean)
    } catch (error) {
      console.error(
        'Brand pages sitemap unavailable',
        error instanceof Error ? error.message : error
      )
      if (prerendering) {
        return
      }
      throw createError({
        statusCode: 503,
        statusMessage: 'Brand pages sitemap unavailable',
      })
    }

    ctx.sources.push({
      context: {
        name: 'brand-pages',
        description: 'Brand pages served by front-api',
      },
      sourceType: 'user',
      urls: slugs.map(slug => ({ loc: buildBrandPagePath(slug) })),
    })
  })
}
