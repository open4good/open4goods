<template>
  <div class="question-hub" data-test="question-hub">
    <PageHeader
      variant="hero-standard"
      :eyebrow="t('questions.hub.eyebrow')"
      :title="title"
      :subtitle="t('questions.hub.subtitle')"
      layout="single-column"
      container="lg"
      :heading-level="headingLevel"
      :og-image="ogImageUrl"
    />

    <v-container class="question-hub__content" max-width="900">
      <QuestionList v-if="items.length" :items="items" />
      <p v-else class="question-hub__empty" data-test="question-hub-empty">
        {{ t('questions.hub.empty') }}
      </p>

      <v-pagination
        v-if="totalPages > 1"
        v-model="pageNumber"
        :length="totalPages"
        :total-visible="5"
        class="mt-6"
        density="comfortable"
      />

      <p v-if="verticalId" class="question-hub__all">
        <NuxtLink :to="buildQuestionHubPath(locale)" class="question-hub__link">
          {{ t('questions.hub.allLink') }}
        </NuxtLink>
      </p>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import PageHeader from '~/components/shared/header/PageHeader.vue'
import QuestionList from '~/components/questions/QuestionList.vue'
import type { PageDtoQuestionSummaryDto } from '~~/shared/api-client'
import { buildQuestionHubPath } from '~~/shared/utils/question-article'

/**
 * Hub of the published Question pages (ADR 0023): the global `/questions` list, or the list of one vertical
 * (`/{vertical}/questions`). Server-rendered, paginated with `?page=`.
 */
const props = withDefaults(
  defineProps<{
    verticalId?: string
    /** `h2` when the page already renders the `h1` (the `/questions` form page). */
    headingLevel?: 'h1' | 'h2'
    /** `false` when the page sets its own title and description. */
    seo?: boolean
  }>(),
  { verticalId: undefined, headingLevel: 'h1', seo: true }
)

const PAGE_SIZE = 20

const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const requestURL = useRequestURL()

const pageNumber = computed({
  get: () => {
    const raw = Number.parseInt(String(route.query.page ?? '1'), 10)
    return Number.isFinite(raw) && raw > 0 ? raw : 1
  },
  set: (value: number) =>
    router.push({
      query: { ...route.query, page: value > 1 ? String(value) : undefined },
    }),
})

const { data } = await useAsyncData<PageDtoQuestionSummaryDto | null>(
  () => `question-hub:${props.verticalId ?? 'all'}:${pageNumber.value}`,
  async () => {
    try {
      return await $fetch<PageDtoQuestionSummaryDto>('/api/questions/pages', {
        query: {
          vertical: props.verticalId,
          page: pageNumber.value - 1,
          size: PAGE_SIZE,
        },
      })
    } catch {
      return null
    }
  },
  { watch: [pageNumber, () => props.verticalId] }
)

// The feature is off, or the page is past the end: nothing to index here.
if (!data.value) {
  throw createError({
    statusCode: 404,
    statusMessage: 'Questions not found',
    fatal: true,
  })
}

const items = computed(() => data.value?.data ?? [])
const totalPages = computed(() => data.value?.page?.totalPages ?? 1)

const verticalLabel = computed(() =>
  (props.verticalId ?? '').replace(/[-_]/g, ' ')
)
const title = computed(() =>
  props.verticalId
    ? t('questions.hub.verticalTitle', { vertical: verticalLabel.value })
    : t('questions.hub.title')
)
const description = computed(() =>
  props.verticalId
    ? t('questions.hub.verticalDescription', { vertical: verticalLabel.value })
    : t('questions.hub.description')
)

const canonicalUrl = computed(() => {
  const url = new URL(
    buildQuestionHubPath(locale.value, props.verticalId),
    requestURL.origin
  )
  if (pageNumber.value > 1) {
    url.searchParams.set('page', String(pageNumber.value))
  }
  return url.toString()
})
const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

if (props.seo) {
  useSeoMeta({
    title: () => title.value,
    description: () => description.value,
    ogTitle: () => title.value,
    ogDescription: () => description.value,
    ogUrl: () => canonicalUrl.value,
    ogType: () => 'website',
    ogImage: () => ogImageUrl.value,
  })

  useHead(() => ({
    link: [{ rel: 'canonical', href: canonicalUrl.value }],
  }))
}
</script>

<style scoped lang="sass">
.question-hub__content
  padding-top: 32px
  padding-bottom: 56px

.question-hub__empty
  color: rgb(var(--v-theme-text-neutral-secondary))

.question-hub__all
  margin-top: 24px

.question-hub__link
  color: rgb(var(--v-theme-primary))
  font-weight: 600
</style>
