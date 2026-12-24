import { QuotaApi } from '..'
import type { IpQuotaCategory, IpQuotaStatusDto } from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { getNuxtLocaleForDomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * Service wrapper around the Quota API. Only usable from the server runtime.
 */
export const useQuotaService = (domainLanguage: DomainLanguage) => {
  const edition = getNuxtLocaleForDomainLanguage(domainLanguage)
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  const isServerRuntime = import.meta.server || isVitest
  let api: QuotaApi | undefined

  const resolveApi = () => {
    if (!isServerRuntime) {
      throw new Error(
        'useQuotaService() is only available on the server runtime.'
      )
    }

    if (!api) {
      api = new QuotaApi(createBackendApiConfig())
    }

    return api
  }

  const getQuotaStatus = async (
    category: IpQuotaCategory
  ): Promise<IpQuotaStatusDto> => {
    return resolveApi().getQuotaStatus({
      category,
      edition,
    })
  }

  return {
    getQuotaStatus,
  }
}
