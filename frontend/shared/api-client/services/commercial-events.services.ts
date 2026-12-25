import { CommercialEventsApi } from '..'
import type { CommercialEvent } from '..'
import type { Edition } from '../../utils/editions'
import { createBackendApiConfig } from './createBackendApiConfig'

export const useCommercialEventsService = (edition: Edition) => {
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  const isServerRuntime = import.meta.server || isVitest
  let api: CommercialEventsApi | undefined

  const resolveApi = () => {
    if (!isServerRuntime) {
      throw new Error(
        'useCommercialEventsService() is only available on the server runtime.'
      )
    }

    if (!api) {
      api = new CommercialEventsApi(createBackendApiConfig())
    }

    return api
  }

  const listCommercialEvents = async (): Promise<CommercialEvent[]> => {
    try {
      return await resolveApi().commercialEvents({ edition })
    } catch (error) {
      console.error('Error fetching commercial events', error)
      throw error
    }
  }

  return { listCommercialEvents }
}
