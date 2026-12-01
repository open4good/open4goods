import {
  instanceOfTeamProperties,
  TeamApi,
  TeamDomainLanguageEnum,
  TeamPropertiesFromJSON,
} from '..'
import type { TeamProperties } from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * Team service responsible for fetching team roster data from the backend API.
 */
export const useTeamService = (domainLanguage: DomainLanguage) => {
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  const isServerRuntime = import.meta.server || isVitest
  let api: TeamApi | undefined

  const resolveApi = () => {
    if (!isServerRuntime) {
      throw new Error(
        'useTeamService() is only available on the server runtime.'
      )
    }

    if (!api) {
      api = new TeamApi(createBackendApiConfig())
    }

    return api
  }

  const fetchTeam = async (): Promise<TeamProperties> => {
    const language =
      domainLanguage === 'fr'
        ? TeamDomainLanguageEnum.Fr
        : TeamDomainLanguageEnum.En

    try {
      // The generated client types this response as a plain map although
      // front-api documents TeamProperties: check its shape before mapping it.
      const payload = await resolveApi().team({ domainLanguage: language })

      if (!instanceOfTeamProperties(payload)) {
        throw new Error('Unexpected team roster payload from front-api.')
      }

      return TeamPropertiesFromJSON(payload)
    } catch (error) {
      console.error('Error fetching team roster:', error)
      throw error
    }
  }

  return { fetchTeam }
}
