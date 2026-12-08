import type { VerticalConfigFullDto } from '~~/shared/api-client'

export interface CategoryBreadcrumbItem {
  title?: string
  link?: string
}

export interface CategoryBreadcrumbsInput {
  homeTitle: string
  category?: Pick<
    VerticalConfigFullDto,
    'verticalHomeUrl' | 'verticalHomeTitle' | 'verticalMetaTitle'
  > | null
  leaf?: CategoryBreadcrumbItem | null
}

// Home → vertical → leaf (sub-category, Impact Score page…). The taxonomy `/categories/**` is
// left out: those pages are thin and not indexed.
export const buildCategoryBreadcrumbs = ({
  homeTitle,
  category,
  leaf,
}: CategoryBreadcrumbsInput): CategoryBreadcrumbItem[] => {
  const breadcrumbs: CategoryBreadcrumbItem[] = [
    { title: homeTitle, link: '/' },
  ]

  const verticalUrl = category?.verticalHomeUrl?.trim()
  if (verticalUrl) {
    breadcrumbs.push({
      title:
        category?.verticalHomeTitle ??
        category?.verticalMetaTitle ??
        verticalUrl,
      link: verticalUrl.startsWith('/') ? verticalUrl : `/${verticalUrl}`,
    })
  }

  if (leaf?.title?.trim()) {
    breadcrumbs.push({ ...leaf })
  }

  return breadcrumbs
}
