<template>
  <div class="categories-page" data-testid="categories-detail-page">
    <CategoryNavigationHero
      v-model="searchTerm"
      :title="heroTitle"
      :description="heroDescription"
      :breadcrumbs="breadcrumbs"
      :result-summary="resultSummary"
      :search-label="t('categories.navigation.hero.searchLabel')"
      :search-placeholder="t('categories.navigation.hero.searchPlaceholder')"
      :clear-label="t('common.actions.clear')"
      :breadcrumb-aria-label="
        t('categories.navigation.hero.breadcrumbAriaLabel')
      "
    />

    <v-progress-linear
      v-if="pending"
      indeterminate
      color="primary"
      class="categories-page__loader"
      :aria-label="t('categories.navigation.loading')"
      role="status"
    />

    <v-container v-if="error" class="py-10 px-4" max-width="xl">
      <v-alert
        type="error"
        variant="tonal"
        border="start"
        prominent
        class="mb-6"
        role="alert"
      >
        {{ t('categories.navigation.error.loadFailed') }}
      </v-alert>
      <v-btn color="primary" variant="flat" @click="refresh">
        {{ t('common.actions.retry') }}
      </v-btn>
    </v-container>

    <CategoryNavigationGrid
      v-if="navigationData"
      :categories="filteredCategories"
    />

    <CategoryNavigationVerticalHighlights
      v-if="navigationData"
      :verticals="highlightedVerticals"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { createError } from '#imports'
import type { CategoryNavigationDto } from '~~/shared/api-client'

import CategoryNavigationGrid from '~/components/category/navigation/CategoryNavigationGrid.vue'
import CategoryNavigationHero from '~/components/category/navigation/CategoryNavigationHero.vue'
import CategoryNavigationVerticalHighlights from '~/components/category/navigation/CategoryNavigationVerticalHighlights.vue'
import { nameInSentence } from '~/utils/_name-in-sentence'
import { normalizeCategoryPath } from '~/utils/normalizeCategoryPath'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

const { t, locale } = useI18n()
const { translatePlural } = usePluralizedTranslation()
const route = useRoute()
const requestURL = useRequestURL()
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

const searchTerm = ref('')

const slugParam = route.params.slug

const slugSegments = Array.isArray(slugParam)
  ? slugParam
  : typeof slugParam === 'string'
    ? [slugParam]
    : []

const path = slugSegments.join('/')

const { data, pending, error, refresh } =
  await useAsyncData<CategoryNavigationDto>(
    () => `category-navigation-${path}`,
    async () =>
      $fetch<CategoryNavigationDto>('/api/categories/navigation', {
        query: path ? { path } : undefined,
        headers: requestHeaders,
      })
  )

if (error.value && import.meta.server) {
  throw createError({
    statusCode: (error.value as { statusCode?: number })?.statusCode ?? 500,
    statusMessage:
      (error.value as { statusMessage?: string })?.statusMessage ??
      'Failed to load categories',
  })
}

const navigationData = computed(() => data.value ?? null)

// Taxonomy pages are thin: a node backed by a vertical goes to that vertical (301),
// the others stay reachable for visitors but are kept out of the index.
const verticalHomeUrl =
  navigationData.value?.category?.vertical?.verticalHomeUrl?.trim() ?? ''
if (verticalHomeUrl.startsWith('/')) {
  await navigateTo(verticalHomeUrl, { redirectCode: 301, replace: true })
}

const heroTitle = computed(() => {
  const category = navigationData.value?.category

  if (category?.googleCategoryId === 0) {
    return t('categories.navigation.hero.rootProductsTitle')
  }

  return category?.title ?? t('categories.navigation.hero.title')
})

const heroDescription = computed(() => {
  if (navigationData.value?.category?.vertical?.verticalHomeDescription) {
    return navigationData.value.category.vertical.verticalHomeDescription
  }

  const rawCategoryTitle = navigationData.value?.category?.title?.trim()
  const localizedCategory = rawCategoryTitle
    ? nameInSentence(rawCategoryTitle, locale.value)
    : null

  return t('categories.navigation.hero.childDescription', {
    category: localizedCategory ?? t('categories.navigation.hero.title'),
  })
})

const categoryPath = (slug: string) =>
  resolveLocalizedRoutePath('categories-slug', locale.value, { slug })

const breadcrumbs = computed(() => {
  const items = navigationData.value?.breadcrumbs ?? []
  const normalized = items
    .map((breadcrumb, index) => {
      const normalizedPath = normalizeCategoryPath(breadcrumb.link)

      return {
        title: breadcrumb.title ?? '',
        link:
          index < items.length - 1 && normalizedPath
            ? categoryPath(normalizedPath)
            : undefined,
      }
    })
    .filter(breadcrumb => breadcrumb.title.trim().length)

  const trail: { title: string; link?: string }[] = [
    {
      title: t('categories.navigation.hero.rootBreadcrumb'),
      link: resolveLocalizedRoutePath('categories', locale.value),
    },
    ...normalized,
  ]

  const lastBreadcrumbTitle = items.at(-1)?.title
  const currentTitle = navigationData.value?.category?.title

  if (
    currentTitle?.trim() &&
    (!lastBreadcrumbTitle || lastBreadcrumbTitle !== currentTitle)
  ) {
    trail.push({ title: currentTitle })
  }

  return trail.filter((item, idx, array) => {
    if (!item.title?.trim()) {
      return false
    }

    if (idx === 0) {
      return true
    }

    const previous = array[idx - 1]
    return previous?.title !== item.title
  })
})

const filteredCategories = computed(() => {
  const categories = navigationData.value?.childCategories ?? []
  if (!searchTerm.value.trim()) {
    return categories
  }

  const query = searchTerm.value.trim().toLowerCase()
  return categories.filter(
    category => category.title?.toLowerCase().includes(query) ?? false
  )
})

const highlightedVerticals = computed(() => {
  const verticals = navigationData.value?.descendantVerticals ?? []
  if (!searchTerm.value.trim()) {
    return verticals
  }

  const query = searchTerm.value.trim().toLowerCase()
  return verticals.filter(
    vertical =>
      (vertical.title?.toLowerCase().includes(query) ?? false) ||
      (vertical.vertical?.verticalHomeTitle?.toLowerCase().includes(query) ??
        false)
  )
})

const resultSummary = computed(() =>
  translatePlural(
    'categories.navigation.hero.resultsSummary',
    filteredCategories.value.length
  )
)

const httpsOrigin = computed(() => {
  const url = new URL(requestURL.origin)
  url.protocol = 'https:'
  return url.origin
})

const canonicalUrl = computed(() => {
  const url = new URL(route.fullPath, httpsOrigin.value)
  url.protocol = 'https:'
  return url.toString()
})

const buildAbsoluteUrl = (path?: string) => {
  if (!path) {
    return canonicalUrl.value
  }

  const url = new URL(path, httpsOrigin.value)
  url.protocol = 'https:'
  return url.toString()
}

const breadcrumbJsonLd = computed(() => ({
  '@context': 'https://schema.org',
  '@type': 'BreadcrumbList',
  itemListElement: breadcrumbs.value.map((breadcrumb, index) => ({
    '@type': 'ListItem',
    position: index + 1,
    name: breadcrumb.title,
    item: buildAbsoluteUrl(breadcrumb.link ?? route.fullPath),
  })),
}))

const itemListJsonLd = computed(() => ({
  '@context': 'https://schema.org',
  '@type': 'ItemList',
  itemListElement: filteredCategories.value.map((category, index) => {
    const normalizedPath = normalizeCategoryPath(category.path)

    return {
      '@type': 'ListItem',
      position: index + 1,
      name: category.title ?? '',
      url: buildAbsoluteUrl(
        normalizedPath ? categoryPath(normalizedPath) : undefined
      ),
    }
  }),
}))
const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

useSeoMeta({
  robots: 'noindex, follow',
  title: () => String(heroTitle.value),
  description: () => String(heroDescription.value),
  ogTitle: () => String(heroTitle.value),
  ogDescription: () => String(heroDescription.value),
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'website',
  ogImage: () => ogImageUrl.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
  script: [
    {
      key: 'categories-detail-breadcrumb-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(breadcrumbJsonLd.value),
    },
    {
      key: 'categories-detail-itemlist-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(itemListJsonLd.value),
    },
  ],
}))
</script>

<style scoped>
.categories-page__loader {
  margin: -0.5rem 0 0;
}
</style>
