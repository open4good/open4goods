<script setup lang="ts">
import { computed, defineAsyncComponent, onMounted, ref } from 'vue'
import { usePreferredReducedMotion } from '@vueuse/core'
import { storeToRefs } from 'pinia'
import { useDisplay } from 'vuetify'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'
import type {
  AffiliationPartnerDto,
  CategoriesStatsDto,
} from '~~/shared/api-client'
import type { BlogPost } from '~~/shared/utils/blog-post'

import HomeBannerSection from '~/components/home/sections/HomeBannerSection.vue'
import HomeAssistantSection from '~/components/home/sections/HomeAssistantSection.vue'
import HomeSolutionSection from '~/components/home/sections/HomeSolutionSection.vue'
import HomeBlogSection from '~/components/home/sections/HomeBlogSection.vue'
import HomeFaqSection from '~/components/home/sections/HomeFaqSection.vue'
import HomeCrawlLinksSection from '~/components/home/sections/HomeCrawlLinksSection.vue'
import HomeCtaSection from '~/components/home/sections/HomeCtaSection.vue'
import HomeHeroFallback from '~/components/home/sections/HomeHeroFallback.vue'
import ParallaxWidget from '~/components/shared/ui/ParallaxWidget.vue'
import SectionReveal from '~/components/shared/ui/SectionReveal.vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
} from '~/types/search-suggest'
import { useCategories } from '~/composables/categories/useCategories'
import { useBlog } from '~/composables/blog/useBlog'
import { useParallaxConfig } from '~/composables/useParallaxConfig'
import { useThemedAsset } from '~/composables/useThemedAsset'
import {
  PARALLAX_SECTION_KEYS,
  type ParallaxLayerConfig,
  type ParallaxSectionKey,
} from '~~/config/theme/assets'
import { useAccessibilityStore } from '~/stores/useAccessibilityStore'

// The holder stays in place while the hero chunk loads (delay: 0), so the
// page height never drops between the server fallback and the hero (CLS).
// `suspensible: false`: inside the page <Suspense>, Vue would otherwise
// ignore the loading component and render nothing until the chunk arrives.
const HomeHeroSection = defineAsyncComponent({
  loader: () => import('~/components/home/sections/HomeHeroSection.vue'),
  loadingComponent: HomeHeroFallback,
  delay: 0,
  suspensible: false,
})
const PwaMobileLanding = defineAsyncComponent(
  () => import('~/components/pwa/PwaMobileLanding.vue')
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
const display = useDisplay()

// Home page of the DA phase 4, lot 7 (GOU-4594): one banner for every width instead of the mobile landing and the
// desktop hero, the assistant in its own section lower down, and the highlights shown once.
const homeV2Enabled = Boolean(useRuntimeConfig().public.homeV2Enabled)

const searchQuery = ref('')

const MIN_SUGGESTION_QUERY_LENGTH = 2

// The mobile landing and the desktop hero are both server-rendered and
// switched by the Vuetify display classes (`d-md-none`, `d-none d-md-block`),
// whose breakpoint matches `smAndDown`. Choosing the layout from the
// User-Agent swapped the structure at hydration whenever the viewport
// disagreed with it (desktop UA at 390 px: CLS 1.77, GOU-2458).
const isHydrated = ref(false)

onMounted(() => {
  isHydrated.value = true
})

const isMobileLayout = computed(() => display.smAndDown.value)

// Hidden by CSS until hydration, then dropped on desktop: the swap moves
// nothing, as the landing is already `display: none` there.
const shouldRenderMobileLanding = computed(
  () => !isHydrated.value || isMobileLayout.value
)

type HomeBlogItem = BlogPost & { formattedDate?: string; slug?: string }
type EnrichedBlogItem = HomeBlogItem & { link: string; hasImage: boolean }

const { categories: rawCategories, fetchCategories } = useCategories()
const { paginatedArticles, fetchArticles, loading: blogLoading } = useBlog()

const BLOG_ARTICLES_LIMIT = 3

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

const productsWithoutVerticalCount = computed(() => {
  const count = categoriesStats.value?.productsWithoutVerticalCount

  if (typeof count !== 'number' || !Number.isFinite(count) || count <= 0) {
    return undefined
  }

  return count
})

const productsCount = computed(() => {
  const count = categoriesStats.value?.productsCountSum

  if (typeof count !== 'number' || !Number.isFinite(count) || count <= 0) {
    return undefined
  }

  return count
})

const categoriesCount = computed(() => {
  const count = rawCategories.value?.length ?? 0

  if (count > 0) {
    return count
  }

  const fallbackCount = categoriesStats.value?.enabledVerticalConfigs ?? 0

  return fallbackCount > 0 ? fallbackCount : undefined
})

const parallaxConfig = useParallaxConfig()
const resolveParallaxAssets = () =>
  PARALLAX_SECTION_KEYS.reduce<
    Record<ParallaxSectionKey, ParallaxLayerConfig[]>
  >(
    (acc, section) => ({
      ...acc,
      [section]: [],
    }),
    {} as Record<ParallaxSectionKey, ParallaxLayerConfig[]>
  )

const parallaxLayersLight = resolveParallaxAssets()
const parallaxLayersDark = resolveParallaxAssets()

type ParallaxSectionRenderConfig = {
  backgroundLight: ParallaxLayerConfig[]
  backgroundDark: ParallaxLayerConfig[]
  overlayOpacity: number
  parallaxAmount: number
  maxOffsetRatio: number | null
}

const parallaxBackgrounds = computed<
  Record<ParallaxSectionKey, ParallaxSectionRenderConfig>
>(() =>
  PARALLAX_SECTION_KEYS.reduce<
    Record<ParallaxSectionKey, ParallaxSectionRenderConfig>
  >(
    (acc, section) => ({
      ...acc,
      [section]: {
        backgroundLight: parallaxLayersLight[section] || [],
        backgroundDark: parallaxLayersDark[section] || [],
        overlayOpacity: parallaxConfig.value?.[section]?.overlay ?? 0,
        parallaxAmount: parallaxConfig.value?.[section]?.parallaxAmount ?? 0,
        maxOffsetRatio: parallaxConfig.value?.[section]?.maxOffsetRatio ?? null,
      },
    }),
    {} as Record<ParallaxSectionKey, ParallaxSectionRenderConfig>
  )
)

const aplatSuffixes = ['left', 'center', 'right']

const getRandomSuffix = (): string =>
  aplatSuffixes[Math.floor(Math.random() * aplatSuffixes.length)] ?? 'center'

const essentialsAplatSuffix = useState('home-aplat-essentials', getRandomSuffix)
const blogAplatSuffix = useState('home-aplat-blog', getRandomSuffix)

const resolveAplatCandidates = (suffix: string) => [
  `parallax/parallax-aplats-${suffix}.svg`,
  'parallax/parallax-aplats.svg',
]

const parallaxAplatEssentials = useThemedAsset(
  computed(() => resolveAplatCandidates(essentialsAplatSuffix.value))
)
const parallaxAplatBlog = useThemedAsset(
  computed(() => resolveAplatCandidates(blogAplatSuffix.value))
)

const prefersReducedMotion = usePreferredReducedMotion()
const accessibilityStore = useAccessibilityStore()
const { prefersReducedMotionOverride } = storeToRefs(accessibilityStore)
const shouldReduceMotion = computed(
  () =>
    prefersReducedMotionOverride.value ||
    prefersReducedMotion.value === 'reduce'
)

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

const { execute: _executeBlogFetch } = await useAsyncData(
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

const solutionBenefits = computed(() => [
  {
    icon: 'mdi-clock-outline',
    label: String(t('home.solution.benefits.time.title')),
    description: String(
      t(
        homeV2Enabled
          ? 'home.solution.v2.timeDescription'
          : 'home.solution.benefits.time.description'
      )
    ),
  },
  {
    icon: 'mdi-piggy-bank-outline',
    label: String(t('home.solution.benefits.savings.title')),
    description: String(t('home.solution.benefits.savings.description')),
  },
  {
    icon: 'mdi-leaf',
    label: String(t('home.solution.benefits.planet.title')),
    description: String(
      t(
        homeV2Enabled
          ? 'home.solution.v2.planetDescription'
          : 'home.solution.benefits.planet.description'
      )
    ),
  },
  {
    icon: 'mdi-shield-check-outline',
    label: String(
      t(
        homeV2Enabled
          ? 'home.solution.v2.trustTitle'
          : 'home.solution.benefits.trust.title'
      )
    ),
    description: String(
      t(
        homeV2Enabled
          ? 'home.solution.v2.trustDescription'
          : 'home.solution.benefits.trust.description'
      )
    ),
  },
])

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
  ogLocale: () => locale.value.replace('-', '_'),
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
  <div>
    <HomeBannerSection
      v-if="homeV2Enabled"
      v-model:search-query="searchQuery"
      :verticals="rawCategories"
      :min-suggestion-query-length="MIN_SUGGESTION_QUERY_LENGTH"
      @submit="handleSearchSubmit"
      @select-category="handleCategorySuggestion"
      @select-product="handleProductSuggestion"
    />
    <PwaMobileLanding
      v-else-if="shouldRenderMobileLanding"
      v-model:search-query="searchQuery"
      class="d-md-none"
      :verticals="rawCategories"
      :min-suggestion-query-length="MIN_SUGGESTION_QUERY_LENGTH"
      @submit="handleSearchSubmit"
      @select-category="handleCategorySuggestion"
      @select-product="handleProductSuggestion"
    />
    <div class="home-page" :class="{ 'home-page--v2': homeV2Enabled }">
      <div
        v-if="!homeV2Enabled"
        class="home-page__desktop-hero d-none d-md-block"
      >
        <ClientOnly>
          <HomeHeroSection
            v-if="!isMobileLayout"
            v-model:search-query="searchQuery"
            :min-suggestion-query-length="MIN_SUGGESTION_QUERY_LENGTH"
            :verticals="rawCategories"
            :partners-count="heroPartnersCount"
            :open-data-millions="openDataMillions"
            :products-count="productsCount"
            :categories-count="categoriesCount"
            :impact-score-products-count="impactScoreProductsCount"
            :impact-score-categories-count="impactScoreCategoriesCount"
            :products-without-vertical-count="productsWithoutVerticalCount"
            :should-reduce-motion="shouldReduceMotion"
            @submit="handleSearchSubmit"
            @select-category="handleCategorySuggestion"
            @select-product="handleProductSuggestion"
          />
          <template #fallback>
            <HomeHeroFallback />
          </template>
        </ClientOnly>
      </div>
      <div class="home-page__sections">
        <ParallaxWidget
          class="home-page__parallax"
          reverse
          :gapless="true"
          :background-light="parallaxBackgrounds?.essentials?.backgroundLight"
          :background-dark="parallaxBackgrounds?.essentials?.backgroundDark"
          :overlay-opacity="parallaxBackgrounds?.essentials?.overlayOpacity"
          :parallax-amount="parallaxBackgrounds?.essentials?.parallaxAmount"
          :max-offset-ratio="parallaxBackgrounds?.essentials?.maxOffsetRatio"
          :enable-aplats="true"
          :aplat-svg="parallaxAplatEssentials"
        >
          <section
            id="home-essentials"
            class="home-page__section-wrapper home-page__stack"
          >
            <!--

          <SectionReveal class="home-page__section" transition="slide-y">
            <template #default="{ reveal }">
              <HomeProblemsSection :items="problemItems" :reveal="reveal" />
            </template>
          </SectionReveal>
          -->

            <!-- v2: this section starts in the first screen at 1440 px, it shows from the server render. -->
            <SectionReveal
              class="home-page__section"
              :transition="homeV2Enabled ? 'none' : 'slide-y-reverse'"
            >
              <template #default="{ reveal }">
                <HomeSolutionSection
                  :benefits="solutionBenefits"
                  :reveal="reveal"
                  :v2="homeV2Enabled"
                />
              </template>
            </SectionReveal>
          </section>
        </ParallaxWidget>

        <HomeAssistantSection v-if="homeV2Enabled" :verticals="rawCategories" />

        <section
          id="home-promises"
          class="home-page__section-wrapper home-page__stack home-page__promises"
          :aria-label="t('home.promises.ariaLabel')"
        >
          <SectionReveal class="home-page__section" transition="slide-y">
            <template #default="{ reveal }">
              <div
                class="home-page__promises-content"
                :class="{ 'home-page__promises-content--visible': reveal }"
              >
                <HomeHeroHighlights
                  :partners-count="heroPartnersCount"
                  :open-data-millions="openDataMillions"
                  :products-count="productsCount"
                  :categories-count="categoriesCount"
                  :impact-score-products-count="impactScoreProductsCount"
                  :impact-score-categories-count="impactScoreCategoriesCount"
                  :products-without-vertical-count="
                    productsWithoutVerticalCount
                  "
                  variant="section"
                  :v2="homeV2Enabled"
                />
              </div>
            </template>
          </SectionReveal>
        </section>

        <ParallaxWidget
          class="home-page__parallax"
          reverse
          :background-light="parallaxBackgrounds.blog.backgroundLight"
          :background-dark="parallaxBackgrounds.blog.backgroundDark"
          :overlay-opacity="parallaxBackgrounds.blog.overlayOpacity"
          :parallax-amount="parallaxBackgrounds.blog.parallaxAmount"
          :max-offset-ratio="parallaxBackgrounds.blog.maxOffsetRatio"
          :enable-aplats="true"
          :aplat-svg="parallaxAplatBlog"
        >
          <section
            id="home-knowledge-blog"
            class="home-page__section-wrapper home-page__stack"
          >
            <SectionReveal class="home-page__section" transition="slide-x">
              <template #default="{ reveal }">
                <HomeBlogSection
                  :loading="blogLoading"
                  :items="enrichedBlogItems"
                  :reveal="reveal"
                />
              </template>
            </SectionReveal>
          </section>
        </ParallaxWidget>

        <HomeCrawlLinksSection />

        <ParallaxWidget
          class="home-page__parallax home-page__parallax--centered"
          reverse
          :background-light="parallaxBackgrounds.cta.backgroundLight"
          :background-dark="parallaxBackgrounds.cta.backgroundDark"
          :overlay-opacity="parallaxBackgrounds.cta.overlayOpacity"
          :parallax-amount="parallaxBackgrounds.cta.parallaxAmount"
          :max-offset-ratio="parallaxBackgrounds.cta.maxOffsetRatio"
          content-align="center"
        >
          <v-container fluid class="max_large mx-auto px-4">
            <v-row>
              <v-col cols="12" md="6">
                <SectionReveal class="home-page__section" transition="fade">
                  <template #default="{ reveal }">
                    <HomeFaqSection :items="faqPanels" :reveal="reveal" />
                  </template>
                </SectionReveal>
              </v-col>

              <v-col cols="12" md="6">
                <SectionReveal class="home-page__section" transition="slide-y">
                  <template #default="{ reveal }">
                    <HomeCtaSection
                      v-model:search-query="searchQuery"
                      :categories-landing-url="categoriesLandingUrl"
                      :min-suggestion-query-length="MIN_SUGGESTION_QUERY_LENGTH"
                      :reveal="reveal"
                      @submit="handleSearchSubmit"
                      @select-category="handleCategorySuggestion"
                      @select-product="handleProductSuggestion"
                    />
                  </template>
                </SectionReveal>
              </v-col>
            </v-row>
          </v-container>
        </ParallaxWidget>
      </div>
    </div>
  </div>
</template>

<style scoped lang="sass">
.home-page
  --cat-height: 150px
  --cat-in-hero: calc(var(--cat-height) / 2)
  --cat-overlap: calc(var(--cat-height) - var(--cat-in-hero))
  display: flex
  flex-direction: column
  gap: 0
  background-color: transparent

.home-page__sections
  display: flex
  flex-direction: column
  gap: 0
  padding-top: var(--cat-overlap)
  background: transparent

// No hero overlaps the sections any more.
.home-page--v2 .home-page__sections
  padding-top: 0

.home-page__parallax
  border-radius: 0
  box-shadow: none
  overflow: hidden

.home-page__parallax--centered :deep(.home-section:not(.home-faq))
  text-align: center

.home-page__stack
  display: flex
  flex-direction: column
  gap: clamp(1.5rem, 4vw, 2.25rem)

.home-page__stack--compact
  gap: clamp(1.25rem, 3vw, 2rem)

@media (min-width: 1100px)
  .home-page__stack--two-columns
    grid-template-columns: repeat(2, 1fr)

.home-page__section
  width: 100%

.home-page__promises
  padding: clamp(3rem, 8vw, 6rem) clamp(1.5rem, 6vw, 4rem)
  background: linear-gradient(
    160deg,
    rgba(var(--v-theme-surface-ice-050), 0.9) 0%,
    rgba(var(--v-theme-surface-page), 0.98) 60%,
    rgba(var(--v-theme-surface-page), 0.9) 100%
  )
  position: relative
  &::before
    content: ''
    position: absolute
    inset: 0
    background: radial-gradient(circle at 10% 10%, rgba(var(--v-theme-hero-gradient-start), 0.05), transparent 30%), radial-gradient(circle at 90% 90%, rgba(var(--v-theme-hero-gradient-end), 0.05), transparent 30%)
    pointer-events: none


.home-page__promises-content
  max-width: 1100px
  margin: 0 auto
  opacity: 0
  transform: translateY(20px)
  transition: opacity var(--duration-long) var(--ease-standard), transform var(--duration-long) var(--ease-standard)

.home-page__promises-content--visible
  opacity: 1
  transform: translateY(0)

.home-contact-redirect__card
  border: 1px solid rgb(var(--v-theme-surface-primary-080))
  background: linear-gradient(135deg, rgba(var(--v-theme-surface-card), 0.35) 0%, rgb(var(--v-theme-surface-page)) 100%)

.home-contact-redirect__content
  display: grid
  grid-template-columns: 1fr
  gap: var(--space-16)
  align-items: center
  padding: clamp(1.5rem, 4vw, 2.25rem)

.home-contact-redirect__texts
  display: flex
  flex-direction: column
  gap: var(--space-8)

.home-contact-redirect__eyebrow
  align-self: flex-start
  padding: var(--space-4) var(--space-16)
  border-radius: var(--radius-pill, 999px)
  background: rgb(var(--v-theme-surface-primary-120))
  color: rgb(var(--v-theme-action-secondary))
  letter-spacing: 0.08em
  text-transform: uppercase
  font-weight: 700
  font-size: 0.85rem
  margin: 0

.home-contact-redirect__title
  font-size: clamp(1.6rem, 3vw, 2rem)
  margin: 0
  color: rgb(var(--v-theme-text-primary))

.home-contact-redirect__subtitle
  margin: 0
  color: rgb(var(--v-theme-text-secondary))
  font-size: 1.05rem
  line-height: 1.5

.home-contact-redirect__form
  display: flex
  flex-direction: column
  gap: var(--space-12)

.home-contact-redirect__actions
  display: flex
  gap: var(--space-12)
  flex-wrap: wrap
  align-items: center

.home-contact-redirect__helper
  margin: 0
  color: rgba(var(--v-theme-text-primary), 0.72)
  font-size: 0.95rem

@media (min-width: 960px)
  .home-contact-redirect__content
    grid-template-columns: 1.1fr 1fr
</style>
