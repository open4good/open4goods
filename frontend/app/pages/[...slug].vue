<template>
  <ProductPage v-if="productRoute" :product-route="productRoute" />
  <CmsFullPageRenderer v-else-if="wikiRoute" :page-id="wikiRoute.pageId" />
  <CategoryPage v-else-if="categorySlug" :slug="categorySlug" />
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent } from 'vue'
import { matchProductRouteFromSegments } from '~~/shared/utils/_product-route'
import { resolveCategoryTrailingSlashTarget } from '~~/shared/utils/category-trailing-slash'
import { matchLocalizedWikiRouteByPath } from '~~/shared/utils/localized-routes'

// No isr/swr route rule: on the node-server preset it caches no HTML but keeps
// every rendered payload in the in-memory storage, without bound (GOU-2093).

const CmsFullPageRenderer = defineAsyncComponent(
  () => import('~/components/cms/CmsFullPageRenderer.vue')
)
const ProductPage = defineAsyncComponent(
  () => import('~/components/pages/ProductPage.vue')
)
const CategoryPage = defineAsyncComponent(
  () => import('~/components/pages/CategoryPage.vue')
)

const route = useRoute()

// `/televiseurs/` is not a second URL for the category: 301 to the canonical
// path, query string kept.
const trailingSlashTarget = resolveCategoryTrailingSlashTarget(route.path)
if (trailingSlashTarget) {
  await navigateTo(
    { path: trailingSlashTarget, query: route.query, hash: route.hash },
    { redirectCode: 301 }
  )
}

const slugParam = route.params.slug
const segments = Array.isArray(slugParam)
  ? slugParam.filter((s): s is string => typeof s === 'string')
  : typeof slugParam === 'string'
    ? [slugParam]
    : []

// Try to match product
const productRoute = computed(() => matchProductRouteFromSegments(segments))

// Try to match wiki page
const wikiRoute = computed(() => {
  if (productRoute.value) return null
  return matchLocalizedWikiRouteByPath(route.path)
})

// Try to match category (single segment, letters/hyphens)
const categoryPattern = /^[a-z-]+$/
const categorySlug = computed(() => {
  if (productRoute.value || wikiRoute.value) return null
  const [segment] = segments
  if (segments.length === 1 && segment && categoryPattern.test(segment)) {
    return segment
  }
  return null
})

if (!productRoute.value && !categorySlug.value && !wikiRoute.value) {
  throw createError({
    statusCode: 404,
    message: 'Page not found',
    fatal: false,
  })
}
</script>
