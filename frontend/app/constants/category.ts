import type { CategoryViewMode } from '../utils/_category-filter-state'

export const CATEGORY_VIEW_MODES: CategoryViewMode[] = ['list', 'table']

// front-api serves 50 products a page at most (`ApiProperties.maxPageSize`): above it, the page numbers and the
// positions no longer match what the list shows (GOU-5963).
export const CATEGORY_PAGE_SIZES: Record<CategoryViewMode, number> = {
  list: 24,
  table: 50,
}

export const CATEGORY_DEFAULT_VIEW_MODE: CategoryViewMode = 'list'
