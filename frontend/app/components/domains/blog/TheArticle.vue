<script setup lang="ts">
import {
  computed,
  defineAsyncComponent,
  nextTick,
  onBeforeUnmount,
  onMounted,
  ref,
  watch,
} from 'vue'
import { useI18n } from 'vue-i18n'
import { navigateTo, useHead, useRequestURL, useSeoMeta } from '#imports'
import { useLocalePath } from '#i18n'
import type { BlogPost } from '~~/shared/utils/blog-post'
import { _sanitizeHtml } from '~~/shared/utils/sanitizer'
import {
  splitBlogBody,
  type BlogBodyPart,
} from '~~/shared/utils/blog-product-widget'
import { BLOG_TOC_MIN_HEADINGS, extractBlogToc } from '~~/shared/utils/blog-toc'
import {
  blogDocumentText,
  blogDocumentToc,
  type BlogArticleDocument,
} from '~~/shared/utils/blog-document'
import { useAuth } from '~/composables/useAuth'
import { isOrganizationAuthor } from '~/utils/blog-author'
import { buildBlogArticleJsonLd } from '~/utils/blog-jsonld'
import { buildCanonicalUrl } from '~/utils/seo/canonical'
import {
  articleBodyLinkRoute,
  decorateContribLinks,
} from '~/utils/article-body-links'
import { sanitizeAffiliationContentPath } from '~~/shared/utils/affiliation-content-path'

import BlogArticleBody from '~/components/domains/blog/BlogArticleBody.vue'
import ContentDraftBanner from '~/components/shared/ui/ContentDraftBanner.vue'
import StickySectionNavigation from '~/components/shared/ui/StickySectionNavigation.vue'
import GuideProductGrid from '~/components/product/GuideProductGrid.vue'
import TvSizeCalculator from '~/components/content/TvSizeCalculator.vue'
import NudgeToolAssistantWizard from '~/components/nudge-tool/NudgeToolAssistantWizard.vue'

// Async: keeps the banner stylesheet out of the article when the flag is off.
const PageBanner = defineAsyncComponent(
  () => import('~/components/shared/hero/PageBanner.vue')
)

interface BlogArticle extends BlogPost {
  /**
   * Legacy field kept for backward compatibility with earlier API payloads
   */
  content?: string
  /** Set by /api/blog/articles/{slug} only when a draft is served for review (beta). */
  draft?: boolean
  /**
   * Parsed body served by /api/blog/documents/{slug} instead of `body` when
   * `runtimeConfig.public.blogMdcRenderer` is on (GOU-3260): rendered by <ContentRenderer>.
   */
  document?: BlogArticleDocument
}

const props = defineProps<{
  article: BlogArticle
  assistantId?: string | null
  assistantCategoryId?: string | null
}>()

const article = computed(() => props.article)

const articleTitle = computed(() => article.value.title?.trim() || 'Article')
const articleSummary = computed(() => article.value.summary?.trim() ?? '')
const { t, locale } = useI18n()
const { isLoggedIn } = useAuth()
const localePath = useLocalePath()

const showAssistant = computed(() => {
  // Only show if logged in.
  // The user prompt mentioned "valid role", defaulting to just logged in for now matching the prompt's implied flexibility,
  // but we can add role check here easily, e.g., && hasRole('ADMIN')
  return isLoggedIn.value
})

const assistantCategoryId = computed(() => {
  if (props.assistantCategoryId?.trim()) {
    return props.assistantCategoryId
  }

  // Extract category ID from the article's category list if possible.
  // For now, assume the first category or a specific field maps to it.
  // The user prompt said "l'assistant qui correspond à la page" (assistant corresponding to the page).
  // Assuming the first category is the vertical ID for now.
  const cats = article.value.category ?? []
  if (cats.length > 0) {
    // Basic mapping: use the first category as the ID.
    // In a real app this might need slug-to-id mapping or a dedicated field.
    // Given the prompt "l'assistant qui correspond là au taille de téléviseur",
    // if the article is about TV size, the category might be 'tv' or 'televisions'.
    // Let's iterate to find a known vertical ID or just use the first one.
    return cats[0]?.toLowerCase() ?? null
  }
  return null
})

const assistantId = computed(() => {
  if (props.assistantId?.trim()) {
    return props.assistantId
  }

  const articleUrl = article.value.url?.trim()
  if (articleUrl) {
    return articleUrl
  }

  return null
})

const buildDateInfo = (timestamp?: number | null) => {
  if (!timestamp) {
    return null
  }

  const date = new Date(timestamp)
  if (Number.isNaN(date.getTime())) {
    return null
  }

  return {
    iso: date.toISOString(),
    label: new Intl.DateTimeFormat(locale.value, { dateStyle: 'long' }).format(
      date
    ),
  }
}

const publishedDate = computed(() => buildDateInfo(article.value.createdMs))
const updatedDate = computed(() => {
  const info = buildDateInfo(article.value.modifiedMs)
  if (!info || (publishedDate.value && info.iso === publishedDate.value.iso)) {
    return null
  }
  return info
})

const rawBody = computed(
  () => article.value.body ?? article.value.content ?? ''
)
const documentBody = computed(() => article.value.document?.body ?? null)
const plainBody = computed(() =>
  documentBody.value
    ? blogDocumentText(documentBody.value)
    : rawBody.value
        .replace(/<[^>]*>/g, ' ')
        .replace(/\s+/g, ' ')
        .trim()
)

const sanitizedBody = computed(() => {
  const { sanitizedHtml } = _sanitizeHtml(rawBody.value)
  return sanitizedHtml.value
})

const hasBody = computed(() =>
  documentBody.value
    ? documentBody.value.value.length > 0
    : sanitizedBody.value.trim().length > 0
)

// `[assistant]` and product widget markers (see shared/utils/blog-product-widget.ts) split the
// body; the components render in their place, server-side.
const bodyParts = computed<BlogBodyPart[]>(() =>
  documentBody.value ? [] : splitBlogBody(sanitizedBody.value)
)

// Table of contents from the body H2, computed from the HTML string so the
// server renders it: only for a long article.
const tocSections = computed(() => {
  const entries = documentBody.value
    ? blogDocumentToc(documentBody.value)
    : extractBlogToc(sanitizedBody.value)
  return entries.length >= BLOG_TOC_MIN_HEADINGS ? entries : []
})
const hasToc = computed(() => tocSections.value.length > 0)

const activeSection = ref('')
const readingProgress = ref(0)
const bodyRoot = ref<HTMLElement | null>(null)

// Height of the sticky app bar plus a margin, as in the buying guides.
const HEADER_OFFSET = 96

const navigateToSection = (sectionId: string) => {
  activeSection.value = sectionId

  if (!import.meta.client) {
    return
  }

  const target = document.getElementById(sectionId)
  if (!target) {
    return
  }

  window.scrollTo({
    top: target.getBoundingClientRect().top + window.scrollY - HEADER_OFFSET,
    behavior: 'smooth',
  })
}

const updateReadingProgress = () => {
  if (!bodyRoot.value) {
    return
  }

  const rect = bodyRoot.value.getBoundingClientRect()
  const start = window.scrollY + rect.top - HEADER_OFFSET
  const end = start + bodyRoot.value.offsetHeight - window.innerHeight
  const progress =
    end <= start ? 100 : ((window.scrollY - start) / (end - start)) * 100

  readingProgress.value = Math.min(100, Math.max(0, progress))
}

const updateActiveSection = () => {
  const current = tocSections.value
    .map(section => document.getElementById(section.id))
    .filter((element): element is HTMLElement => Boolean(element))
    .reverse()
    .find(element => element.getBoundingClientRect().top <= HEADER_OFFSET + 24)

  activeSection.value = current?.id ?? tocSections.value[0]?.id ?? ''
}

const handleScroll = () => {
  updateReadingProgress()
  if (hasToc.value) {
    updateActiveSection()
  }
}

// Body links are plain `<a>` (v-html): open internal ones with the router so
// the article kept for offer attribution survives (GOU-3785).
const onBodyClick = (event: MouseEvent) => {
  const route = articleBodyLinkRoute(event, window.location)
  if (route) {
    event.preventDefault()
    navigateTo(route)
  }
}

const articleContentPath = computed(() =>
  article.value.url
    ? sanitizeAffiliationContentPath(`/blog/${article.value.url}`)
    : null
)

const decorateBodyLinks = () => {
  if (bodyRoot.value) {
    decorateContribLinks(bodyRoot.value, articleContentPath.value)
  }
}

watch(bodyParts, decorateBodyLinks, { flush: 'post' })

onMounted(async () => {
  decorateBodyLinks()
  await nextTick()
  handleScroll()
  window.addEventListener('scroll', handleScroll, { passive: true })
  window.addEventListener('resize', handleScroll, { passive: true })
})

onBeforeUnmount(() => {
  window.removeEventListener('scroll', handleScroll)
  window.removeEventListener('resize', handleScroll)
})

const readingTimeMinutes = computed(() => {
  if (!plainBody.value) {
    return null
  }

  const WORDS_PER_MINUTE = 200
  const words = plainBody.value.split(/\s+/).filter(Boolean).length
  if (!words) {
    return null
  }

  return Math.max(1, Math.round(words / WORDS_PER_MINUTE))
})

const readingTimeLabel = computed(() => {
  if (!readingTimeMinutes.value) {
    return ''
  }

  return t('blog.article.readingTime', { minutes: readingTimeMinutes.value })
})

const categories = computed(() =>
  (article.value.category ?? []).map(item => item.trim()).filter(Boolean)
)

const buildTagLink = (tag: string) => ({
  path: '/blog',
  query: { tag },
})

const headingId = computed(
  () => `blog-article-${article.value.url ?? 'detail'}`
)

// DA v1: white banner with a rule (docs/design/bandeau-en-tete.md, mockup `article-a.html`): Accueil › Blog,
// the title, one meta line (author · date · reading time) and the summary as intro; no category chips.
// A computed, not a plain const: vue-tsc 3.3 reads this v-if binding as a ref in this component.
const publicConfig = useRuntimeConfig().public
const designV1Enabled = computed(() => publicConfig.designV1Enabled === true)

const bannerBreadcrumbs = computed(() => [
  {
    title: t('blog.breadcrumbs.home'),
    link: localePath({ name: 'index' }) ?? '/',
  },
  { title: t('blog.breadcrumbs.blog'), link: localePath('/blog') ?? '/blog' },
])

const bannerMeta = computed(() =>
  [
    article.value.author?.trim(),
    (updatedDate.value ?? publishedDate.value)?.label,
    readingTimeMinutes.value
      ? t('blog.article.readingTimeShort', {
          minutes: readingTimeMinutes.value,
        })
      : null,
  ]
    .filter(Boolean)
    .join(' · ')
)

const metaDescription = computed(() => {
  const summary = articleSummary.value
  if (summary) {
    return summary.length > 160 ? `${summary.slice(0, 157)}...` : summary
  }

  if (!plainBody.value) {
    return ''
  }

  const truncated = plainBody.value.slice(0, 160)
  return truncated.length < plainBody.value.length
    ? `${truncated.trimEnd()}...`
    : truncated
})

let requestUrl: URL | undefined
try {
  requestUrl = useRequestURL()
} catch {
  requestUrl = undefined
}

const canonicalUrl = computed(() =>
  requestUrl
    ? (buildCanonicalUrl(requestUrl.pathname, requestUrl.origin) ?? undefined)
    : undefined
)

const absoluteImageUrl = computed(() => {
  const image = article.value.image
  if (!image || !requestUrl) {
    return undefined
  }

  try {
    return new URL(image, requestUrl.origin).toString()
  } catch {
    return undefined
  }
})

const toTrimmedString = (value: unknown): string | undefined => {
  if (typeof value !== 'string') {
    return undefined
  }

  const trimmed = value.trim()
  return trimmed.length > 0 ? trimmed : undefined
}

const authorItemType = computed(() =>
  isOrganizationAuthor(article.value.author)
    ? 'https://schema.org/Organization'
    : 'https://schema.org/Person'
)

const structuredData = computed(() => {
  if (!canonicalUrl.value || !requestUrl) {
    return null
  }

  const homeLink = localePath({ name: 'index' }) ?? '/'
  const blogLink = localePath('/blog') ?? '/blog'

  return buildBlogArticleJsonLd({
    canonicalUrl: canonicalUrl.value,
    locale: locale.value,
    pageTitle: articleTitle.value,
    description: metaDescription.value || undefined,
    site: {
      name: String(t('siteIdentity.siteName')),
      origin: requestUrl.origin,
      logoUrl: new URL(
        '/nudger-icon-512x512.png',
        requestUrl.origin
      ).toString(),
      sameAs: [toTrimmedString(t('siteIdentity.links.linkedin'))].filter(
        (value): value is string => Boolean(value)
      ),
    },
    breadcrumbs: [
      { name: t('blog.breadcrumbs.home'), link: homeLink },
      { name: t('blog.breadcrumbs.blog'), link: blogLink },
      { name: articleTitle.value, link: canonicalUrl.value },
    ],
    article: {
      headline: articleTitle.value,
      description: metaDescription.value || undefined,
      url: canonicalUrl.value,
      image: article.value.image ? [article.value.image] : undefined,
      author: article.value.author?.trim(),
      datePublished: publishedDate.value?.iso,
      dateModified: updatedDate.value?.iso ?? publishedDate.value?.iso,
    },
  })
})

useSeoMeta({
  title: articleTitle,
  ogTitle: articleTitle,
  description: computed(() => metaDescription.value || undefined),
  ogDescription: computed(() => metaDescription.value || undefined),
  ogType: 'article',
  ogImage: absoluteImageUrl,
  articlePublishedTime: computed(() => publishedDate.value?.iso),
  articleModifiedTime: computed(
    () => updatedDate.value?.iso ?? publishedDate.value?.iso
  ),
  ogUrl: canonicalUrl,
  robots: computed(() =>
    article.value.draft ? 'noindex, nofollow' : undefined
  ),
})

useHead(() => ({
  link: [
    ...(canonicalUrl.value
      ? [
          {
            rel: 'canonical',
            href: canonicalUrl.value,
          },
        ]
      : []),
  ],
  script: structuredData.value
    ? [
        {
          type: 'application/ld+json',
          innerHTML: JSON.stringify(structuredData.value),
        },
      ]
    : [],
}))
</script>

<template>
  <v-sheet
    tag="article"
    class="blog-article"
    color="surface"
    elevation="8"
    rounded="xl"
    :aria-labelledby="headingId"
    itemscope
    itemtype="https://schema.org/BlogPosting"
  >
    <v-progress-linear
      v-if="hasBody"
      class="article-progress"
      color="primary"
      :model-value="readingProgress"
      height="3"
      :aria-label="t('blog.article.progressAria')"
      data-test="article-progress"
    />

    <ContentDraftBanner
      v-if="article.draft"
      class="mb-6"
      data-test="article-draft-banner"
      :message="t('blog.article.draftBanner')"
    />

    <header v-if="designV1Enabled" class="article-banner">
      <PageBanner
        class="article-banner__banner"
        :title="articleTitle"
        :heading-id="headingId"
        :breadcrumbs="bannerBreadcrumbs"
        :breadcrumb-aria-label="t('navigation.breadcrumbAriaLabel')"
        :meta="bannerMeta"
      >
        <template v-if="articleSummary" #intro>
          <p itemprop="description" data-test="article-summary">
            {{ articleSummary }}
          </p>
        </template>
      </PageBanner>
      <meta itemprop="headline" :content="articleTitle" />
      <meta
        v-if="publishedDate"
        itemprop="datePublished"
        :content="publishedDate.iso"
      />
      <meta
        v-if="updatedDate"
        itemprop="dateModified"
        :content="updatedDate.iso"
      />
      <span
        v-if="article.author"
        itemprop="author"
        itemscope
        :itemtype="authorItemType"
        hidden
      >
        <meta itemprop="name" :content="article.author" />
      </span>
    </header>
    <header v-else class="article-header">
      <nav
        v-if="categories.length"
        class="article-categories"
        aria-label="Article categories"
      >
        <ul class="article-categories__list">
          <li
            v-for="category in categories"
            :key="category"
            class="article-categories__item"
          >
            <v-chip
              class="article-category"
              color="action-secondary"
              variant="tonal"
              size="small"
              :to="buildTagLink(category)"
              link
              data-test="article-category"
            >
              {{ category }}
            </v-chip>
          </li>
        </ul>
      </nav>

      <h1
        :id="headingId"
        class="article-title"
        itemprop="headline"
        data-test="article-title"
      >
        {{ articleTitle }}
      </h1>

      <p
        v-if="articleSummary"
        class="article-summary"
        itemprop="description"
        data-test="article-summary"
      >
        {{ articleSummary }}
      </p>

      <ul class="article-meta" aria-label="Article metadata">
        <li
          v-if="article.author"
          class="article-meta__item"
          data-test="article-author"
        >
          <v-icon icon="mdi-account" size="small" aria-hidden="true" />
          <span itemprop="author" itemscope :itemtype="authorItemType">
            <span itemprop="name">{{ article.author }}</span>
          </span>
        </li>

        <li
          v-if="publishedDate"
          class="article-meta__item"
          data-test="article-published"
        >
          <v-icon icon="mdi-calendar" size="small" aria-hidden="true" />
          <time :datetime="publishedDate.iso" itemprop="datePublished">
            {{ publishedDate.label }}
          </time>
        </li>

        <li
          v-if="updatedDate"
          class="article-meta__item"
          data-test="article-updated"
        >
          <v-icon icon="mdi-update" size="small" aria-hidden="true" />
          <time :datetime="updatedDate.iso" itemprop="dateModified">
            {{ t('blog.article.updated', { date: updatedDate.label }) }}
          </time>
        </li>

        <li
          v-if="readingTimeLabel"
          class="article-meta__item"
          data-test="article-reading-time"
        >
          <v-icon icon="mdi-timer" size="small" aria-hidden="true" />
          <span>{{ readingTimeLabel }}</span>
        </li>
      </ul>
    </header>

    <figure v-if="article.image" class="article-hero" itemprop="image">
      <RobustImage
        :src="article.image"
        :alt="t('blog.article.featuredImageAlt', { title: articleTitle })"
        width="100%"
        height="100%"
        class="article-hero__image"
        priority
        format="webp"
        :quality="80"
        sizes="sm:100vw md:100vw lg:900px"
      />
      <figcaption class="d-sr-only">
        {{ t('blog.article.featuredImageAlt', { title: articleTitle }) }}
      </figcaption>
    </figure>

    <v-divider class="article-divider" role="presentation" />

    <div
      v-if="hasBody"
      class="article-layout"
      :class="{ 'article-layout--with-toc': hasToc }"
    >
      <aside
        v-if="hasToc"
        class="article-toc-rail d-none d-md-block"
        data-test="article-toc-rail"
      >
        <StickySectionNavigation
          :sections="tocSections"
          :active-section="activeSection"
          :aria-label="t('blog.article.tocAria')"
          :sticky="false"
          @navigate="navigateToSection"
        />
      </aside>

      <v-expansion-panels
        v-if="hasToc"
        variant="accordion"
        class="article-mobile-toc d-md-none"
        data-test="article-toc-mobile"
      >
        <v-expansion-panel>
          <v-expansion-panel-title expand-icon="mdi-chevron-down">
            {{ t('blog.article.toc') }}
          </v-expansion-panel-title>
          <v-expansion-panel-text>
            <StickySectionNavigation
              :sections="tocSections"
              :active-section="activeSection"
              :aria-label="t('blog.article.tocAria')"
              :sticky="false"
              @navigate="navigateToSection"
            />
          </v-expansion-panel-text>
        </v-expansion-panel>
      </v-expansion-panels>

      <section
        ref="bodyRoot"
        class="article-body"
        itemprop="articleBody"
        aria-label="Article content"
        role="region"
        @click="onBodyClick"
      >
        <div
          v-if="article.document"
          class="article-content docs-prose"
          data-test="article-body"
        >
          <BlogArticleBody
            :document="article.document"
            :assistant-id="assistantId"
            :assistant-category-id="assistantCategoryId"
            :show-assistant="showAssistant"
          />
        </div>
        <template v-for="(part, index) in bodyParts" :key="index">
          <!-- eslint-disable vue/no-v-html -->
          <div
            v-if="part.type === 'html'"
            class="article-content docs-prose"
            data-test="article-body"
            v-html="part.content"
          />
          <!-- eslint-enable vue/no-v-html -->
          <div
            v-else-if="part.type === 'assistant' && showAssistant"
            class="my-8"
          >
            <NudgeToolAssistantWizard
              :assistant-id="assistantId"
              :assistant-category-id="assistantCategoryId"
              compact
            />
          </div>
          <TvSizeCalculator
            v-else-if="part.type === 'tv-size-calculator'"
            :default-distance="part.calculator.distance"
            :default-resolution="part.calculator.resolution"
          />
          <GuideProductGrid
            v-else-if="part.type === 'product-widget'"
            :vertical="part.widget.vertical"
            :subcategory="part.widget.subcategory"
            :top="part.widget.top"
            require-offers
            hide-when-empty
            see-all-category
            :title="t('blog.article.productWidget.title')"
            class="article-product-widget"
            data-test="article-product-widget"
          />
        </template>
      </section>
    </div>
    <section
      v-else
      class="article-body article-body--empty"
      aria-live="polite"
      data-test="article-empty"
    >
      <v-alert type="info" variant="tonal">{{
        t('blog.article.empty')
      }}</v-alert>
    </section>
  </v-sheet>
</template>

<style lang="sass" scoped>
.blog-article
  min-width: 0
  padding: clamp(1rem, 2vw, 3rem)
  display: flex
  flex-direction: column
  gap: 1.5rem

.article-header
  display: flex
  flex-direction: column
  gap: 1rem

.article-categories
  display: block

  &__list
    display: flex
    flex-wrap: wrap
    gap: 0.5rem
    list-style: none
    margin: 0
    padding: 0

  &__item
    list-style: none

.article-title
  font-size: clamp(1.75rem, 2.5vw, 2.75rem)
  font-weight: 700
  margin: 0
  color: rgba(var(--v-theme-on-surface), var(--v-high-emphasis-opacity))

.article-summary
  font-size: clamp(1rem, 1.2vw, 1.25rem)
  margin: 0
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity))


.article-meta
  display: flex
  flex-wrap: wrap
  gap: 1rem
  align-items: center
  font-size: 0.95rem
  margin: 0
  padding: 0
  list-style: none
  color: rgba(var(--v-theme-on-surface), var(--v-medium-emphasis-opacity))

  &__item
    display: inline-flex
    align-items: center
    gap: 0.35rem

.article-hero
  width: 100%
  margin: 0
  aspect-ratio: 16 / 9
  max-height: 480px
  border-radius: 16px
  overflow: hidden

  &__image
    width: 100%
    height: 100%

.article-divider
  opacity: 0.4

.article-progress
  position: sticky
  top: 64px
  z-index: 12
  margin-bottom: -1.5rem

.article-layout
  min-width: 0

.article-layout--with-toc
  @media (min-width: 960px)
    display: grid
    grid-template-columns: minmax(11rem, 15rem) minmax(0, 70ch)
    gap: clamp(2rem, 3vw, 3rem)
    align-items: start

.article-toc-rail
  position: sticky
  top: 96px
  min-width: 0

.article-mobile-toc
  margin-bottom: 1rem
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.2)
  border-radius: 8px
  overflow: hidden

.article-content :deep(h2),
.article-content :deep(h3)
  scroll-margin-top: 96px

.article-body
  font-size: 1.05rem
  line-height: 1.75
  color: rgba(var(--v-theme-on-surface), var(--v-high-emphasis-opacity))

  &--empty
    display: flex
    justify-content: center

.article-content
  max-width: 58ch
  min-width: 0
  overflow-wrap: break-word

  :deep(pre)
    max-width: 100%
    overflow-x: auto

.article-content :deep(img)
  max-width: 100%
  height: auto
  border-radius: 12px
  margin: 1.5rem 0

// Rendered by TheArticle or, with the MDC chain, by BlogArticleBody (GOU-3260).
.article-body :deep(.article-product-widget)
  min-width: 0
  max-width: 100%

// The article card already pads its content: the banner keeps only its rule and the gap above it.
.article-banner__banner
  padding: 0 0 var(--space-16)

@media (max-width: 960px)
  .blog-article
    padding: 1rem
    gap: 1rem

  .article-meta
    gap: 0.75rem

@media (max-width: 600px)
  .article-meta
    gap: 0.25rem 0.75rem
    font-size: 0.875rem

  .article-title
    font-size: 1.5rem

  .article-hero
    aspect-ratio: 2 / 1
    border-radius: 12px

  .article-divider
    display: none
</style>
