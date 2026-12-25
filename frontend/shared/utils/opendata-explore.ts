export type OpenDataExploreCategoryId =
  'tv' | 'washing-machine' | 'dishwasher' | 'oven' | 'air-conditioner'

export interface OpenDataExploreCategory {
  /** Vertical id used by the products search API */
  id: OpenDataExploreCategoryId
}

export interface OpenDataExploreProduct {
  gtin: string
  name: string
  /** Fully qualified product path (vertical home URL + product slug) */
  href: string
}

export interface OpenDataExploreCategoryProducts {
  id: OpenDataExploreCategoryId
  products: OpenDataExploreProduct[]
}

export const OPENDATA_EXPLORE_CATEGORIES: OpenDataExploreCategory[] = [
  { id: 'tv' },
  { id: 'washing-machine' },
  { id: 'dishwasher' },
  { id: 'oven' },
  { id: 'air-conditioner' },
]

export const OPENDATA_EXPLORE_PRODUCTS_PER_CATEGORY = 5
