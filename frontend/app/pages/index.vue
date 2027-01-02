<script setup lang="ts">
import { computed, defineAsyncComponent, ref } from 'vue'
import { isRouteInEdition } from '~~/shared/utils/edition-indexing'
import {
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'
import type {
  AffiliationPartnerDto,
  CategoriesStatsDto,
} from '~~/shared/api-client'
import type {
  HomeFeaturedProduct,
  HomeFeaturedProductResponse,
} from '~~/shared/types/home-featured-product'
import type { BlogPost } from '~~/shared/utils/blog-post'

import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import { useCategories } from '~/composables/categories/useCategories'
import { useBlog } from '~/composables/blog/useBlog'
// The page loads the code and the styles of the one it shows only.
const HomeVitrine = defineAsyncComponent(
  () => import('~/components/home/vitrine/HomeVitrine.vue')
)
const HomeFormer = defineAsyncComponent(
  () => import('~/components/home/HomeFormer.vue')
)

// No isr/swr route rule: on the node-server preset it caches no HTML but keeps
// every rendered payload in the in-memory storage, without bound (GOU-2093).

definePageMeta({
  ssr: true,
})

const { t, locale } = useI18n()
const router = useRouter()
const localePath = useLocalePath()
const requestURL = useRequestURL()
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

// Same data, SEO and JSON-LD for both home pages (GOU-5943).
const isVitrine = Boolean(useRuntimeConfig().public.homeVitrineEnabled)

const searchQuery = ref('')

const MIN_SUGGESTION_QUERY_LENGTH = 2

type HomeBlogItem = BlogPost & { formattedDate?: string; slug?: string }
type EnrichedBlogItem = HomeBlogItem & { link: string; hasImage: boolean }

const { categories: rawCategories, fetchCategories } = useCategories()
const { paginatedArticles, fetchArticles, loading: blogLoading } = useBlog()

const BLOG_ARTICLES_LIMIT = 3
const hasBlog = computed(() =>
  isRouteInEdition('blog', normalizeLocale(locale.value))
)

// Read by `HomeVitrineProduct` through this key. Started before the awaits below, so that it adds no delay to them; a
// failure leaves null, which shows the section without its figures.
const featuredProductRequest = isVitrine
  ? useAsyncData<HomeFeaturedProduct | null>('home-featured-product', () =>
      $fetch<HomeFeaturedProductResponse>('/api/home/featured-product', {
        headers: requestHeaders,
        retry: 0,
      })
        .then(({ product }) => product ?? null)
        .catch(() => null)
    )
  : undefined

const { data: categoriesStats } = await useAsyncData<CategoriesStatsDto | null>(
  'home-categories-stats',
  () =>
    $fetch<CategoriesStatsDto>('/api/stats/categories', {
      headers: requestHeaders,
    }).catch(() => null),
  {
    default: () => null,
    server: true,
  }
)

// Only the count is rendered: the partner list stays out of `__NUXT_DATA__`.
const { data: affiliationPartnersCount } = await useAsyncData<number>(
  'home-affiliation-partners',
  () =>
    $fetch<AffiliationPartnerDto[]>('/api/partners/affiliation', {
      headers: requestHeaders,
    })
      .then(partners => partners.length)
      .catch(() => 0),
  {
    default: () => 0,
    server: true,
  }
)

const heroPartnersCount = computed(() => {
  const statsCount = categoriesStats.value?.affiliationPartnersCount

  if (typeof statsCount === 'number' && Number.isFinite(statsCount)) {
    return statsCount
  }

  return affiliationPartnersCount.value ?? 0
})

const openDataMillions = computed(() => {
  const gtinCount = categoriesStats.value?.gtinOpenDataItemsCount
  const isbnCount = categoriesStats.value?.isbnOpenDataItemsCount
  // Counts come from the published manifest: a missing one hides the figure.
  if (
    typeof gtinCount !== 'number' ||
    !Number.isFinite(gtinCount) ||
    typeof isbnCount !== 'number' ||
    !Number.isFinite(isbnCount)
  ) {
    return undefined
  }
  const totalCount = gtinCount + isbnCount

  if (totalCount <= 0) {
    return undefined
  }

  const roundedMillions = Math.round(totalCount / 1_000_000)

  return roundedMillions > 0 ? roundedMillions : undefined
})

const impactScoreProductsCount = computed(() => {
  const count = categoriesStats.value?.impactScoreProductsCount

  if (typeof count !== 'number' || !Number.isFinite(count) || count < 0) {
    return undefined
  }

  return count
})

const impactScoreCategoriesCount = computed(() => {
  const detailedStats = categoriesStats.value?.detailedStats

  if (!detailedStats) {
    return undefined
  }

  const count = Object.values(detailedStats).filter(
    stats => (stats.ratedProducts ?? 0) > 0
  ).length

  return count
})

const productsCount = computed(() => {
  const count = categoriesStats.value?.productsCountSum

  if (typeof count !== 'number' || !Number.isFinite(count) || count <= 0) {
    return undefined
  }

  return count
})

const toSafeString = (value: unknown) => {
  if (typeof value === 'string') {
    return value
  }

  if (value == null) {
    return ''
  }

  return String(value)
}

const toTrimmedString = (value: unknown) => toSafeString(value).trim()

const stripHtmlComments = (value: string) => {
  let previous
  let input = value
  do {
    previous = input
    input = input.replace(/<!--[\s\S]*?-->/g, '')
  } while (input !== previous)
  return input
}

const sanitizeBlogSummary = (value: unknown) =>
  stripHtmlComments(toSafeString(value)).trim()

const hasRenderableImage = (value: unknown): value is string =>
  typeof value === 'string' && value.trim().length > 0

const { execute: _executeCategoriesFetch } = await useAsyncData(
  'home-categories-data',
  async () => {
    if (rawCategories.value.length === 0) {
      await fetchCategories()
    }
    return true
  },
  {
    server: true,
  }
)

if (hasBlog.value) {
  await useAsyncData(
    'home-blog-data',
    async () => {
      if (paginatedArticles.value.length === 0) {
        await fetchArticles(1, BLOG_ARTICLES_LIMIT, null)
      }
      return true
    },
    {
      // Fetched during SSR so the blog section hydrates with the same state
      // (a client-only fetch flipped `loading` before hydration).
      server: true,
    }
  )
}

await featuredProductRequest

const faqItems = computed(() => [
  {
    question: String(t('home.faq.items.free.question')),
    answer: String(t('home.faq.items.free.answer')),
  },
  {
    question: String(t('home.faq.items.account.question')),
    answer: String(t('home.faq.items.account.answer')),
  },
  {
    question: String(t('home.faq.items.impactScore.question')),
    answer: String(t('home.faq.items.impactScore.answer')),
    ctaLabel: String(t('home.faq.items.impactScore.cta')),
    ctaAria: String(t('home.faq.items.impactScore.ctaAria')),
    isImpactScore: true,
  },
  {
    question: String(t('home.faq.items.dataFreshness.question')),
    answer: String(t('home.faq.items.dataFreshness.answer')),
  },
  {
    question: String(t('home.faq.items.contact.question')),
    answer: '',
    isContact: true,
  },
])

const faqPanels = computed(() =>
  faqItems.value.map((item, index) => ({
    ...item,
    blocId: `HOME:FAQ:${index + 1}`,
  }))
)

const canonicalUrl = computed(() =>
  new URL(
    resolveLocalizedRoutePath('index', locale.value),
    requestURL.origin
  ).toString()
)

const siteName = computed(() => String(t('siteIdentity.siteName')))
const logoUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

const GITHUB_URL = 'https://github.com/open4good'

const linkedinUrl = computed(() =>
  toTrimmedString(t('siteIdentity.links.linkedin'))
)

const siteOrigin = computed(() => requestURL.origin)
const organizationId = computed(() => `${siteOrigin.value}/#organization`)
const websiteId = computed(() => `${siteOrigin.value}/#website`)

const organizationJsonLd = computed(() => ({
  '@context': 'https://schema.org',
  '@type': 'Organization',
  '@id': organizationId.value,
  name: siteName.value,
  url: `${siteOrigin.value}/`,
  logo: logoUrl.value,
  sameAs: [linkedinUrl.value, GITHUB_URL].filter(Boolean),
}))

const websiteJsonLd = computed(() => ({
  '@context': 'https://schema.org',
  '@type': 'WebSite',
  '@id': websiteId.value,
  name: siteName.value,
  url: `${siteOrigin.value}/`,
  inLanguage: locale.value,
  publisher: { '@id': organizationId.value },
}))

const categoriesLandingUrl = computed(() => localePath({ name: 'categories' }))

const normalizeVerticalHomeUrl = (
  raw: string | null | undefined
): string | null => {
  if (!raw) {
    return null
  }

  const trimmed = raw.trim()

  if (!trimmed) {
    return null
  }

  if (/^https?:\/\//i.test(trimmed)) {
    return trimmed
  }

  return trimmed.startsWith('/') ? trimmed : `/${trimmed}`
}

const blogDateFormatter = computed(
  () =>
    new Intl.DateTimeFormat(locale.value, {
      dateStyle: 'medium',
      timeZone: 'UTC',
    })
)

const blogListItems = computed<HomeBlogItem[]>(() => {
  const articles = paginatedArticles.value.slice(0, BLOG_ARTICLES_LIMIT)

  return articles.map(article => {
    const formattedDate = article.createdMs
      ? blogDateFormatter.value.format(new Date(article.createdMs))
      : ''

    const title = toTrimmedString(article.title)
    const summary = sanitizeBlogSummary(article.summary)
    const image =
      typeof article.image === 'string' ? article.image.trim() : undefined

    return {
      ...article,
      category: article.category ? [...article.category] : undefined,
      title,
      summary,
      image,
      formattedDate,
      slug: toTrimmedString((article as { slug?: string }).slug) || undefined,
    }
  })
})

const extractBlogSlug = (article: BlogPost): string | null => {
  const pickSlugSegment = (value: unknown): string | null => {
    if (typeof value !== 'string') {
      return null
    }

    const trimmed = value.trim()

    if (!trimmed) {
      return null
    }

    let working = trimmed

    if (/^https?:\/\//i.test(trimmed)) {
      try {
        const parsedUrl = new URL(trimmed)
        working = parsedUrl.pathname
      } catch {
        return null
      }
    }

    const sanitized = working.replace(/[?#].*$/, '').replace(/^\/+/, '')

    if (!sanitized) {
      return null
    }

    const segments = sanitized.split('/').filter(Boolean)
    const candidate = segments.pop()

    if (!candidate || candidate.toLowerCase() === 'blog') {
      return null
    }

    return candidate
  }

  return (
    pickSlugSegment((article as { slug?: string }).slug) ??
    pickSlugSegment(article.url)
  )
}

const resolveBlogArticleLink = (article: BlogPost) => {
  const slug = extractBlogSlug(article)

  if (!slug) {
    return localePath({ name: 'blog' })
  }

  return localePath({ name: 'blog-slug', params: { slug } })
}

const enrichedBlogItems = computed<EnrichedBlogItem[]>(() =>
  blogListItems.value.map(item => {
    const link = resolveBlogArticleLink(item)
    const hasImage = hasRenderableImage(item.image)

    return {
      ...item,
      link,
      hasImage,
    }
  })
)

const ogImageUrl = computed(() => logoUrl.value)

const navigateToSearch = (query?: string) => {
  const normalizedQuery = query?.trim() ?? ''

  router.push(
    localePath({
      name: 'search',
      query: normalizedQuery ? { q: normalizedQuery } : undefined,
    })
  )
}

const handleSearchSubmit = () => {
  const trimmedQuery = searchQuery.value.trim()

  if (
    trimmedQuery.length > 0 &&
    trimmedQuery.length < MIN_SUGGESTION_QUERY_LENGTH
  ) {
    return
  }

  navigateToSearch(trimmedQuery)
}

const resolveCategorySuggestionUrl = (
  suggestion: CategorySuggestionItem
): string | null => {
  const normalizedUrl = normalizeVerticalHomeUrl(suggestion.url)

  if (normalizedUrl) {
    return normalizedUrl
  }

  const verticalId = suggestion.verticalId?.trim()

  if (!verticalId) {
    return null
  }

  const matchedCategory = rawCategories.value.find(
    category => category.id === verticalId
  )

  return normalizeVerticalHomeUrl(matchedCategory?.verticalHomeUrl)
}

const handleCategorySuggestion = (suggestion: CategorySuggestionItem) => {
  searchQuery.value = suggestion.title

  const normalizedUrl = resolveCategorySuggestionUrl(suggestion)

  if (normalizedUrl) {
    router.push(normalizedUrl)
    return
  }

  navigateToSearch(suggestion.title)
}

const handleProductSuggestion = (suggestion: ProductSuggestionItem) => {
  searchQuery.value = suggestion.title
  const gtin = suggestion.gtin?.trim()

  if (gtin) {
    router.push(localePath(`/${gtin}`))
    return
  }

  navigateToSearch(suggestion.title)
}

const seoTitle = computed(() => String(t('home.seo.title')))

const seoDescription = computed(() =>
  t('home.seo.description', { count: openDataMillions.value ?? 50 })
)

const seoImageAlt = computed(() => String(t('home.seo.imageAlt')))

const webPageJsonLd = computed(() => ({
  '@context': 'https://schema.org',
  '@type': 'WebPage',
  name: seoTitle.value,
  description: seoDescription.value,
  url: canonicalUrl.value,
  inLanguage: locale.value,
  isPartOf: { '@id': websiteId.value },
  primaryImageOfPage: {
    '@type': 'ImageObject',
    url: ogImageUrl.value,
  },
}))

useSeoMeta({
  title: () => seoTitle.value,
  description: () => seoDescription.value,
  ogTitle: () => seoTitle.value,
  ogDescription: () => seoDescription.value,
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'website',
  ogImage: () => ogImageUrl.value,
  ogSiteName: () => siteName.value,
  ogImageAlt: () => seoImageAlt.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
  script: [
    {
      key: 'home-organization-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(organizationJsonLd.value),
    },
    {
      key: 'home-website-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(websiteJsonLd.value),
    },
    {
      key: 'home-webpage-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(webPageJsonLd.value),
    },
  ],
}))
</script>

<template>
  <component
    :is="isVitrine ? HomeVitrine : HomeFormer"
    v-model:search-query="searchQuery"
    :min-suggestion-query-length="MIN_SUGGESTION_QUERY_LENGTH"
    :verticals="rawCategories"
    :partners-count="heroPartnersCount"
    :open-data-millions="openDataMillions"
    :products-count="productsCount"
    :impact-score-products-count="impactScoreProductsCount"
    :impact-score-categories-count="impactScoreCategoriesCount"
    :has-blog="hasBlog"
    :blog-loading="blogLoading"
    :blog-items="enrichedBlogItems"
    :faq-items="faqPanels"
    :categories-landing-url="categoriesLandingUrl"
    @submit="handleSearchSubmit"
    @select-category="handleCategorySuggestion"
    @select-product="handleProductSuggestion"
  />
</template>
