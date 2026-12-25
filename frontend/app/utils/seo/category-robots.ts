import type { VerticalConfigFullDto } from '~~/shared/api-client'
import { DEFAULT_EDITION, type Edition } from '~~/shared/utils/editions'
import { NOINDEX_ROBOTS } from '~~/shared/utils/sitemap-config'

export interface CategoryRobotsOptions {
  category?: Pick<
    VerticalConfigFullDto,
    'enabled' | 'alternates' | 'subCategories'
  > | null
  /** Sub-category shown by the page, which has its own texts. */
  subCategory?:
    NonNullable<VerticalConfigFullDto['subCategories']>[number] | null
  isLoggedIn: boolean
  edition: Edition
}

/**
 * Robots meta of the pages of a category, `undefined` for the default (index, follow). A category that is not open yet
 * stays out of the index. So does a page without its texts in the language of the edition (ADR 0025, section 5):
 * front-api lists the edition in `alternates` when the category is translated.
 */
export const resolveCategoryRobots = ({
  category,
  subCategory,
  isLoggedIn,
  edition,
}: CategoryRobotsOptions): string | undefined => {
  if (category?.enabled === false && !isLoggedIn) {
    return 'noindex, nofollow'
  }

  if (!category || edition === DEFAULT_EDITION) {
    return undefined
  }

  const isTranslated =
    Boolean(category.alternates?.[edition]) &&
    (!subCategory ||
      Boolean(
        subCategory.h1Title &&
        subCategory.metaTitle &&
        subCategory.metaDescription
      ))

  return isTranslated ? undefined : NOINDEX_ROBOTS
}
