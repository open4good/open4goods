import { BrandsApi, GetBrandDomainLanguageEnum } from '..'
import type { BrandDto } from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * Brand pages service (GOU-3433, lot 1): reads `GET /brands/{slug}` of
 * front-api. Server only, like every backend client.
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

  return { getBrand }
}
