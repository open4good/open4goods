import {
  BrandsApi,
  GetBrandDomainLanguageEnum,
  GetBrandRankingDomainLanguageEnum,
  GetBrandSlugsDomainLanguageEnum,
} from '..'
import type { BrandDto, BrandRankingDto, BrandSlugDto } from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * Time limit of the brand ranking call. The page of the category renders without
 * the block rather than waiting for the Elasticsearch aggregation of a cold cache,
 * which goes on in front-api and fills it. The route then answers 5xx, so that the
 * HTML without the block is not cached (GOU-4664).
 */
export const BRAND_RANKING_TIMEOUT_MS = 2500

/**
 * Brand pages service (GOU-3433, lot 1): reads `GET /brands/{slug}` of
 * front-api, `GET /brands/slugs` for the sitemap (GOU-4663) and `GET /brands?verticalId=` for the
 * brands of a category (GOU-4664). Server only, like every backend client.
 */
export const useBrandsService = (domainLanguage: DomainLanguage) => {
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  const isServerRuntime = import.meta.server || isVitest
  let api: BrandsApi | undefined

  const resolveApi = () => {
    if (!isServerRuntime) {
      throw new Error(
        'useBrandsService() is only available on the server runtime.'
      )
    }

    if (!api) {
      api = new BrandsApi(createBackendApiConfig())
    }

    return api
  }

  const getBrand = async (slug: string): Promise<BrandDto> =>
    resolveApi().getBrand({
      slug,
      domainLanguage:
        domainLanguage === 'fr'
          ? GetBrandDomainLanguageEnum.Fr
          : GetBrandDomainLanguageEnum.En,
    })

  const getBrandSlugs = async (): Promise<BrandSlugDto[]> =>
    resolveApi().getBrandSlugs({
      domainLanguage:
        domainLanguage === 'fr'
          ? GetBrandSlugsDomainLanguageEnum.Fr
          : GetBrandSlugsDomainLanguageEnum.En,
    })

  const getBrandRanking = async (
    verticalId: string
  ): Promise<BrandRankingDto> =>
    resolveApi().getBrandRanking(
      {
        verticalId,
        domainLanguage:
          domainLanguage === 'fr'
            ? GetBrandRankingDomainLanguageEnum.Fr
            : GetBrandRankingDomainLanguageEnum.En,
      },
      { signal: AbortSignal.timeout(BRAND_RANKING_TIMEOUT_MS) }
    )

  return { getBrand, getBrandSlugs, getBrandRanking }
}
