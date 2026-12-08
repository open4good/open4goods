<script setup lang="ts">
import { useRoute } from 'vue-router'
import { computed, defineAsyncComponent } from 'vue'
import { useAsyncData } from '#imports'
import { useBlog } from '~/composables/blog/useBlog'
import type { BlogPost } from '~~/shared/utils/blog-post'
import { isBlogArticlePath } from '~/utils/blog-route'
import { matchLocalizedWikiRouteByPath } from '~~/shared/utils/localized-routes'

interface BlogArticle extends BlogPost {
  content?: string
}

const CmsFullPageRenderer = defineAsyncComponent(
  () => import('~/components/cms/CmsFullPageRenderer.vue')
)

const route = useRoute()
const { t } = useI18n()
// DA v1: the banner breadcrumb of the article replaces the back button.
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true
const { currentArticle, loading, error, fetchArticle } = useBlog()

const assistantCategoryMappings: Record<string, string> = {
  'quelle-taille-de-tv-choisir-pour-son-salon': 'tv',
}

const slug = computed(() => {
  // The route is global: once navigation leaves /blog (e.g. to a product page
  // handled by the catch-all), params.slug belongs to another page.
  if (!isBlogArticlePath(route.path)) {
    return null
  }

  const rawSlug = route.params.slug

  if (Array.isArray(rawSlug)) {
    return (
      rawSlug.find(
        value => typeof value === 'string' && value.trim().length > 0
      ) ?? null
    )
  }

  if (typeof rawSlug !== 'string') {
    return null
  }

  const trimmed = rawSlug.trim()

  return trimmed.length > 0 ? trimmed : null
})

// Try to match wiki route
const wikiRoute = computed(() => matchLocalizedWikiRouteByPath(route.path))

await useAsyncData(
  () => (slug.value ? `blog-article-${slug.value}` : 'blog-article'),
  () => {
    if (wikiRoute.value) return Promise.resolve(null)
    return slug.value ? fetchArticle(slug.value) : Promise.resolve(null)
  },
  {
    server: true,
    immediate: true,
    watch: [slug],
  }
)

if (!wikiRoute.value && !currentArticle.value) {
  throw createError({
    statusCode: 404,
    statusMessage: 'Article not found',
    fatal: true,
  })
}

const article = computed(() => currentArticle.value as BlogArticle | null)

const assistantConfigId = computed(() => slug.value)
const assistantCategoryId = computed(() =>
  slug.value ? (assistantCategoryMappings[slug.value] ?? null) : null
)
</script>

<template>
  <CmsFullPageRenderer v-if="wikiRoute" :page-id="wikiRoute.pageId" />
  <div v-else class="blog-page">
    <!-- Grille prête pour un rail de sommaire : il se place dans
         `.blog-page__rail` (colonne `auto`, vide donc de largeur nulle). -->
    <div class="blog-page__layout">
      <aside class="blog-page__rail" />
      <div class="blog-page__main">
        <v-btn
          v-if="!designV1Enabled"
          variant="text"
          prepend-icon="mdi-arrow-left"
          to="/blog"
        >
          {{ t('blog.article.back') }}
        </v-btn>

        <v-skeleton-loader
          v-if="loading"
          type="heading, image, paragraph, paragraph"
          class="mt-4"
        />

        <v-alert v-else-if="error" type="error" variant="tonal" class="mt-4">
          {{ error }}
        </v-alert>

        <TheArticle
          v-else-if="article"
          :article="article"
          :assistant-id="assistantConfigId"
          :assistant-category-id="assistantCategoryId"
        />
      </div>
    </div>
  </div>
</template>

<style lang="sass" scoped>
.blog-page
  width: 100%
  max-width: 1904px
  margin: 0 auto
  padding: var(--space-8) var(--space-12) var(--space-24)

.blog-page__layout
  display: grid
  grid-template-columns: auto minmax(0, 1fr)
  align-items: start

.blog-page__main
  grid-column: 2
  min-width: 0

.blog-page__rail
  grid-column: 1

@media (min-width: 960px)
  .blog-page
    padding: var(--space-32) var(--space-16)
</style>
