import type { Ref } from 'vue'
import type {
  FilterRequestDto,
  ProductDto,
  ProductSearchResponseDto,
  VerticalConfigFullDto,
} from '~~/shared/api-client'
import { CATEGORY_INITIAL_SORT } from '~/utils/_category-initial-sort'
import { findProductSubCategory } from '~/utils/_product-sub-category'
import { buildFilterRequestFromCriteria } from '~/utils/_subset-to-filters'
import {
  pickRelatedProducts,
  toRelatedProductLinks,
  type RelatedProductLink,
} from '~/utils/_related-links'

const SEARCH_POOL_SIZE = 16

export interface ProductRelatedLinks {
  subCategory: { title: string; href: string } | null
  products: RelatedProductLink[]
}

/** Site-root path: `verticalHomeUrl` comes without its leading slash ("televiseurs"). */
const joinPath = (base: string, slug: string) =>
  `/${[base, slug].map(part => part.replace(/^\/+|\/+$/g, '')).join('/')}`

/**
 * Resolves, during SSR, the most useful sub-category of a product, computed from its loaded
 * attributes (no search, GOU-5106), and the products sharing it, so the product page links them
 * with plain `<a>`. A failed search of the products only empties their list: the sub-category
 * stays in the breadcrumb and this block never breaks the page.
 */
export const useProductRelatedLinks = async (
  product: Ref<ProductDto | null | undefined>,
  vertical: Ref<VerticalConfigFullDto | null>
) => {
  const { $fetch: csrfFetch } = useNuxtApp()
  const { locale } = useI18n()

  const searchNeighbours = async (
    verticalId: string,
    filters: FilterRequestDto | undefined
  ) => {
    try {
      const response = await csrfFetch<ProductSearchResponseDto>(
        '/api/products/search',
        {
          method: 'POST',
          query: { include: 'base,identity,names,scores' },
          body: {
            verticalId,
            pageNumber: 0,
            pageSize: SEARCH_POOL_SIZE,
            sort: CATEGORY_INITIAL_SORT,
            filters,
          },
        }
      )
      return response.products?.data ?? []
    } catch (error) {
      console.error('[ProductPage] Failed to load related products.', error)
      return []
    }
  }

  const { data } = await useAsyncData<ProductRelatedLinks>(
    `product-related-${product.value?.gtin ?? 'none'}`,
    async () => {
      const verticalId = vertical.value?.id
      const gtin = product.value?.gtin
      if (!verticalId || gtin == null) {
        return { subCategory: null, products: [] }
      }

      const base = vertical.value?.verticalHomeUrl?.trim() ?? ''
      const main = findProductSubCategory(
        vertical.value?.subCategories,
        product.value?.attributes?.indexedAttributes
      )
      const neighbours = await searchNeighbours(
        verticalId,
        main
          ? buildFilterRequestFromCriteria(main.activatedFilters ?? [])
          : undefined
      )

      return {
        subCategory:
          main && base
            ? {
                title: main.h1Title?.trim() || main.slug,
                href: joinPath(base, main.slug),
              }
            : null,
        products: toRelatedProductLinks(
          pickRelatedProducts(neighbours, gtin),
          locale.value
        ),
      }
    },
    { server: true, immediate: true }
  )

  return computed<ProductRelatedLinks>(() => ({
    subCategory: data.value?.subCategory ?? null,
    products: data.value?.products ?? [],
  }))
}
