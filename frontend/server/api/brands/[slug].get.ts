import type { BrandDto } from '~~/shared/api-client'
import { BrandDtoToJSON } from '~~/shared/api-client'
import { useBrandsService } from '~~/shared/api-client/services/brands.services'
import { resolveDomainLanguage } from '~~/shared/utils/domain-language'

import { setDomainLanguageCacheHeaders } from '../../utils/cache-headers'
import { extractBackendErrorDetails } from '../../utils/log-backend-error'

/**
 * Brand of the `/marques/<slug>` page (GOU-3475). Answers 404 while
 * `brandPagesEnabled` is off, as front-api does while `front.brands.enabled`
 * is off. front-api caches the scores for hours and answers `max-age=3600`.
 * The generated client parses a `LocalDate` into a `Date` at local midnight;
 * `BrandDtoToJSON` writes it back as `YYYY-MM-DD` (GOU-4391). Returning the
 * `Date` would serialise it as a UTC instant, a day early east of UTC.
 */
export default defineEventHandler(async (event): Promise<BrandDto> => {
  if (!useRuntimeConfig(event).public.brandPagesEnabled) {
    setResponseHeader(event, 'Cache-Control', 'no-store')
    throw createError({ statusCode: 404, statusMessage: 'Not Found' })
  }

  const slug = String(getRouterParam(event, 'slug') ?? '').trim()
  if (!slug) {
    throw createError({ statusCode: 404, statusMessage: 'Not Found' })
  }

  const rawHost =
    event.node.req.headers['x-forwarded-host'] ?? event.node.req.headers.host
  const { domainLanguage } = resolveDomainLanguage(rawHost)

  try {
    const brand = await useBrandsService(domainLanguage).getBrand(slug)
    setDomainLanguageCacheHeaders(event, 'public, max-age=3600, s-maxage=3600')
    return BrandDtoToJSON(brand)
  } catch (error) {
    const backendError = await extractBackendErrorDetails(error)
    if (backendError.statusCode !== 404) {
      console.error(
        'Error fetching brand',
        backendError.logMessage,
        backendError
      )
    }

    throw createError({
      statusCode: backendError.statusCode,
      statusMessage: backendError.statusMessage,
      cause: error,
    })
  }
})
