import {
  BrandsApi,
  GetBrandDomainLanguageEnum,
  GetBrandSlugsDomainLanguageEnum,
} from '..'
import type { BrandDto, BrandSlugDto } from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * Brand pages service (GOU-3433, lot 1): reads `GET /brands/{slug}` of
 * front-api, and `GET /brands/slugs` for the sitemap (GOU-4663). Server only, like every backend client.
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

  return { getBrand, getBrandSlugs }
}
