<template>
  <div class="question-page">
    <PageHeader
      variant="hero-standard"
      :eyebrow="t('questions.page.eyebrow')"
      :title="headline"
      layout="single-column"
      container="lg"
      heading-level="h1"
      :og-image="ogImageUrl"
    />

    <v-container class="question-page__content" max-width="900">
      <QuestionArticleView
        :article="article"
        :published-at="page.publishedAt ?? 0"
      />
      <p class="question-page__back">
        <NuxtLink :to="buildQuestionHubPath(locale, verticalId)">
          {{ t('questions.page.backToHub') }}
        </NuxtLink>
      </p>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import PageHeader from '~/components/shared/header/PageHeader.vue'
import QuestionArticleView from '~/components/questions/QuestionArticleView.vue'
import { useAffiliationContentPath } from '~/composables/useAffiliationContentPath'
import type { QuestionPageDto } from '~~/shared/api-client'
import {
  buildQuestionArticleJsonLd,
  buildQuestionContentPath,
  buildQuestionHubPath,
  buildQuestionPagePath,
  parseQuestionArticle,
} from '~~/shared/utils/question-article'

/**
 * Published Question page (ADR 0023), server-rendered at `/{vertical}/questions/{slug}`. The static
 * `questions` segment wins over the category catch-all routes.
 */
definePageMeta({ name: 'question-page' })

const { t, locale } = useI18n()
const route = useRoute()
const requestURL = useRequestURL()

const verticalId = String(route.params.categorySlug ?? '')
const slug = String(route.params.slug ?? '')

const { data } = await useAsyncData<QuestionPageDto | null>(
  `question-page:${verticalId}:${slug}`,
  async () => {
    try {
      return await $fetch<QuestionPageDto>(
        `/api/questions/pages/${encodeURIComponent(verticalId)}/${encodeURIComponent(slug)}`
      )
    } catch {
      return null
    }
  }
)

const page = data.value
const article = page ? parseQuestionArticle(page.article) : null
if (!page || !article) {
  throw createError({
    statusCode: 404,
    statusMessage: 'Question not found',
    fatal: true,
  })
}

// Affiliate clicks on the product widgets are attributed to `/questions/<slug>` (allow-listed prefix).
useAffiliationContentPath().value = buildQuestionContentPath(slug)

const headline = computed(
  () => article.title || page.reformulation || t('questions.page.fallbackTitle')
)
const description = computed(() => article.leadAnswer.slice(0, 300))
const canonicalUrl = computed(() =>
  new URL(
    buildQuestionPagePath(locale.value, verticalId, slug),
    requestURL.origin
  ).toString()
)
const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

useSeoMeta({
  title: () => headline.value,
  description: () => description.value,
  ogTitle: () => headline.value,
  ogDescription: () => description.value,
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'article',
  ogImage: () => ogImageUrl.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
  script: [
    {
      key: 'question-article-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(
        buildQuestionArticleJsonLd({
          url: canonicalUrl.value,
          headline: headline.value,
          description: description.value,
          publishedAt: page.publishedAt ?? 0,
          origin: requestURL.origin,
          locale: locale.value,
        })
      ),
    },
  ],
}))
</script>

<style scoped lang="sass">
.question-page__content
  padding-top: 32px
  padding-bottom: 56px

.question-page__back
  margin-top: 32px
</style>
