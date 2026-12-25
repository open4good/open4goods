<template>
  <div class="categories-page" data-testid="categories-index-page">
    <!-- DA phase 4, lot 4a (GOU-4715): white banner with a rule, the category search as its action and as meta the
         count of the rated categories, or of the categories the search finds (GOU-4833). -->
    <PageBanner
      :title="heroTitle"
      heading-id="categories-index-title"
      :breadcrumbs="breadcrumbs"
      :breadcrumb-aria-label="
        t('categories.navigation.hero.breadcrumbAriaLabel')
      "
      :meta="bannerMeta"
      meta-live
    >
      <template #intro>
        <p>{{ heroDescription }}</p>
      </template>
      <template #action>
        <div role="search">
          <v-text-field
            v-model="searchTerm"
            :label="t('categories.navigation.hero.searchLabel')"
            :placeholder="t('categories.navigation.hero.searchPlaceholder')"
            prepend-inner-icon="mdi-magnify"
            variant="outlined"
            density="comfortable"
            clearable
            hide-details
            autocomplete="off"
            @click:clear="clearSearch"
          />
        </div>
      </template>
    </PageBanner>

    <v-fade-transition mode="out-in">
      <v-container
        v-if="pending"
        class="categories-page__skeleton py-12 px-4"
        max-width="xl"
        :aria-label="t('categories.navigation.loading')"
        role="status"
      >
        <v-row align="stretch">
          <v-col v-for="index in 6" :key="index" cols="12" md="6" lg="4">
            <v-skeleton-loader
              type="image, article, actions"
              elevation="1"
              class="categories-page__skeleton-card"
            />
          </v-col>
        </v-row>
      </v-container>
    </v-fade-transition>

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

    <v-container
      v-if="ratedVerticals.length"
      tag="section"
      class="page-column pt-6 pb-0 px-4"
      aria-labelledby="categories-rated-title"
      data-testid="categories-rated"
    >
      <h2 id="categories-rated-title" class="text-title-large mb-3">
        {{ t('categories.navigation.rated.title') }}
      </h2>
      <CategoryIllustratedGrid :verticals="ratedVerticals" />
    </v-container>

    <CategoryNavigationGrid
      v-if="navigationData"
      :categories="filteredCategories"
      :is-filtering="hasSearch"
      @clear-search="clearSearch"
    />

    <CategoryNavigationVerticalHighlights
      v-if="navigationData"
      :verticals="highlightedVerticals"
      :guides-map="guidesMap"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type {
  CategoryNavigationDto,
  GoogleCategoryDto,
} from '~~/shared/api-client'

import CategoryNavigationGrid from '~/components/category/navigation/CategoryNavigationGrid.vue'
import CategoryNavigationVerticalHighlights from '~/components/category/navigation/CategoryNavigationVerticalHighlights.vue'
import PageBanner from '~/components/shared/hero/PageBanner.vue'
import CategoryIllustratedGrid from '~/components/shared/navigation/CategoryIllustratedGrid.vue'
import { normalizeCategoryPath } from '~/utils/normalizeCategoryPath'
import { isRatedVertical } from '~/utils/rated-verticals'
import { useDocsContent, type DocsDoc } from '~/composables/useDocsContent'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

const { t, locale } = useI18n()
const { translatePlural } = usePluralizedTranslation()
const route = useRoute()
const requestURL = useRequestURL()
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

const searchTerm = ref('')
const normalizedSearchTerm = computed(() =>
  normalizeSearchValue(searchTerm.value)
)
const hasSearch = computed(() => normalizedSearchTerm.value.length > 0)

const { data, pending, error, refresh } =
  await useAsyncData<CategoryNavigationDto>(
    'category-navigation-root',
    async () =>
      $fetch<CategoryNavigationDto>('/api/categories/navigation', {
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

const { listGuides } = useDocsContent()
const { data: guidesData } = await useAsyncData<DocsDoc[]>(
  'category-navigation-guides',
  () => listGuides()
)

const guidesMap = computed(() => {
  const map = new Map<string, DocsDoc[]>()
  for (const guide of guidesData.value ?? []) {
    const segments = guide.path.split('/').filter(Boolean)
    const verticalId = segments[1]
    if (verticalId) {
      if (!map.has(verticalId)) map.set(verticalId, [])
      map.get(verticalId)!.push(guide)
    }
  }
  return map
})

const navigationData = computed(() => data.value ?? null)

const heroTitle = computed(() => {
  const category = navigationData.value?.category

  if (category?.googleCategoryId === 0) {
    return t('categories.navigation.hero.rootProductsTitle')
  }

  return category?.title ?? t('categories.navigation.hero.title')
})

const heroDescription = computed(
  () =>
    navigationData.value?.category?.vertical?.verticalHomeDescription ??
    t('categories.navigation.hero.description')
)

const categoryPath = (slug: string) =>
  resolveLocalizedRoutePath('categories-slug', locale.value, { slug })

const breadcrumbs = computed(() => {
  const items = navigationData.value?.breadcrumbs ?? []
  const normalized = items.map((breadcrumb, index) => {
    const normalizedPath = normalizeCategoryPath(breadcrumb.link)

    return {
      title: breadcrumb.title ?? '',
      link:
        index < items.length - 1 && normalizedPath
          ? categoryPath(normalizedPath)
          : undefined,
    }
  })

  const trail = [
    {
      title: t('categories.navigation.hero.rootBreadcrumb'),
      link: resolveLocalizedRoutePath('categories', locale.value),
    },
    ...normalized,
  ]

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
  if (!hasSearch.value) {
    return categories
  }

  return categories.filter(category =>
    [
      category.title,
      category.slug,
      category.path,
      category.vertical?.verticalHomeTitle,
      category.vertical?.verticalHomeDescription,
      ...childrenSearchLabels(category),
    ].some(value =>
      normalizeSearchValue(value).includes(normalizedSearchTerm.value)
    )
  )
})

const highlightedVerticals = computed(() => {
  const verticals = navigationData.value?.descendantVerticals ?? []
  if (!hasSearch.value) {
    return verticals
  }

  return verticals.filter(vertical =>
    [
      vertical.title,
      vertical.slug,
      vertical.path,
      vertical.vertical?.verticalHomeTitle,
      vertical.vertical?.verticalHomeDescription,
    ].some(value =>
      normalizeSearchValue(value).includes(normalizedSearchTerm.value)
    )
  )
})

// Rated categories of the grid among those the search keeps, as `CategoryIllustratedGrid` shows them.
const ratedVerticals = computed(() =>
  highlightedVerticals.value.flatMap(category => {
    const vertical = category.vertical
    return vertical && isRatedVertical(vertical) ? [vertical] : []
  })
)

// Categories the search finds, rated or not. A vertical shown both in the rated grid and in the highlights counts
// once (the API leaves the verticals out of `childCategories`); one without home page is shown nowhere.
const foundCategoriesCount = computed(
  () =>
    filteredCategories.value.length +
    highlightedVerticals.value.filter(({ vertical }) =>
      vertical?.verticalHomeUrl?.trim()
    ).length
)

// Announced meta of the banner (GOU-4833): every rated category without search, else what the search finds.
const bannerMeta = computed(() => {
  if (!navigationData.value) {
    return null
  }

  if (!hasSearch.value) {
    return translatePlural(
      'categories.navigation.hero.ratedSummary',
      ratedVerticals.value.length
    )
  }

  return foundCategoriesCount.value
    ? translatePlural(
        'categories.navigation.hero.foundSummary',
        foundCategoriesCount.value
      )
    : t('categories.navigation.hero.foundNone')
})

const clearSearch = () => {
  searchTerm.value = ''
}

const normalizeSearchValue = (value?: string | number | null) =>
  String(value ?? '')
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .toLowerCase()
    .trim()

const childrenSearchLabels = (category: GoogleCategoryDto) =>
  (category.children ?? [])
    .map(child => child.title)
    .filter((title): title is string => Boolean(title))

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
    item: buildAbsoluteUrl(breadcrumb.link),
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
      key: 'categories-index-breadcrumb-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(breadcrumbJsonLd.value),
    },
    {
      key: 'categories-index-itemlist-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(itemListJsonLd.value),
    },
  ],
}))
</script>

<style scoped>
.categories-page__skeleton {
  background: rgb(var(--v-theme-surface-default));
}

.categories-page__skeleton-card {
  border-radius: 16px;
  overflow: hidden;
}
</style>
