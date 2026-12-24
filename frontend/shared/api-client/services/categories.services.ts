import { CategoriesApi } from '..'
import type {
  CategoryNavigationDto,
  ImpactScoreStatsDto,
  VerticalConfigDto,
  VerticalConfigFullDto,
} from '..'
import type { DomainLanguage } from '../../utils/domain-language'
import { getNuxtLocaleForDomainLanguage } from '../../utils/domain-language'
import { createBackendApiConfig } from './createBackendApiConfig'

/**
 * Categories service for handling category-related API calls
 */
export const useCategoriesService = (domainLanguage: DomainLanguage) => {
  const edition = getNuxtLocaleForDomainLanguage(domainLanguage)
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  const isServerRuntime = import.meta.server || isVitest
  let api: CategoriesApi | undefined

  const resolveApi = () => {
    if (!isServerRuntime) {
      throw new Error(
        'useCategoriesService() is only available on the server runtime.'
      )
    }

    if (!api) {
      api = new CategoriesApi(createBackendApiConfig())
    }

    return api
  }

  /**
   * Fetch categories. The enabled flag is exposed for client-side handling only.
   * @returns Promise<VerticalConfigDto[]>
   */
  const getCategories = async (): Promise<VerticalConfigDto[]> => {
    try {
      return await resolveApi().categories1({ edition })
    } catch (error) {
      console.error('Error fetching categories:', error)
      throw error
    }
  }

  /**
   * Fetch a category detail by id
   * @param categoryId - Identifier of the category to fetch
   * @returns Promise<VerticalConfigFullDto>
   */
  const getCategoryById = async (
    categoryId: string
  ): Promise<VerticalConfigFullDto> => {
    try {
      return await resolveApi().category({ categoryId, edition })
    } catch (error) {
      console.error('Error fetching category detail:', error)
      throw error
    }
  }

  /**
   * Fetch the measured ImpactScore figures of a category (counts, coverage, distribution).
   * @param categoryId - Identifier of the category
   * @returns Promise<ImpactScoreStatsDto>
   */
  const getImpactScoreStats = async (
    categoryId: string
  ): Promise<ImpactScoreStatsDto> => {
    try {
      return await resolveApi().impactScoreStats({ categoryId, edition })
    } catch (error) {
      console.error('Error fetching ImpactScore stats:', error)
      throw error
    }
  }

  /**
   * Fetch the navigation tree for the provided Google taxonomy node.
   * @param params - Optional parameters to identify the taxonomy node.
   * @returns Promise<CategoryNavigationDto>
   */
  const getNavigation = async ({
    googleCategoryId,
    path,
  }: {
    googleCategoryId?: number
    path?: string
  } = {}): Promise<CategoryNavigationDto> => {
    try {
      return await resolveApi().navigation({
        edition,
        googleCategoryId,
        path,
      })
    } catch (error) {
      console.error('Error fetching category navigation:', error)
      throw error
    }
  }

  return {
    getCategories,
    getCategoryById,
    getImpactScoreStats,
    getNavigation,
  }
}
