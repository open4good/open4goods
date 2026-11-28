<template>
  <v-container class="py-6 py-md-10" max-width="760">
    <h1 class="text-h4 text-md-h3 mb-6">{{ t('questions.tracking.h1') }}</h1>
    <QuestionTrackingView
      :tracking="tracking"
      :failure="failure"
      :answering="answering"
      :published-path="publishedPath"
      @answer="handleAnswer"
    />
  </v-container>
</template>

<script setup lang="ts">
import type { GrillAnswerDto } from '~~/shared/api-client'
import { buildPublishedQuestionPath } from '~~/shared/utils/question-tracking-url'
import { useCategories } from '~/composables/categories/useCategories'
import { useQuestionTracking } from '~/composables/questions/useQuestionTracking'
import { useQuestionsAnalytics } from '~/composables/questions/useQuestionsAnalytics'

// Per-visitor page: its URL is a credential. Never indexed, never in a shared cache (GOU-2818).
definePageMeta({ htmlCache: false })

const { t } = useI18n()
const route = useRoute()
const runtimeConfig = useRuntimeConfig()

if (!runtimeConfig.public.questionsEnabled) {
  throw createError({
    statusCode: 404,
    statusMessage: 'Not Found',
    fatal: true,
  })
}

useSeoMeta({
  title: () => t('questions.tracking.metaTitle'),
  robots: 'noindex, nofollow',
})
useHead({ meta: [{ name: 'referrer', content: 'no-referrer' }] })

const token = String(route.params.token ?? '')
const { tracking, failure, answering, start, answerGrill } =
  useQuestionTracking(token)
const analytics = useQuestionsAnalytics()
const { categories, fetchCategories } = useCategories()

const publishedPath = computed(() => {
  const home = categories.value.find(
    category => category.id === tracking.value?.verticalId
  )?.verticalHomeUrl
  return buildPublishedQuestionPath(home, tracking.value?.slug)
})

// Funnel events, once each per page view.
const shown = { grill: false, published: false }
watch(
  () => tracking.value?.status,
  status => {
    if (status === 'grill_ready' && !shown.grill) {
      shown.grill = true
      analytics.trackGrillShown(tracking.value?.grill?.length ?? 0)
    }
    if (status === 'published' && !shown.published) {
      shown.published = true
      analytics.trackPublishedView(tracking.value?.verticalId ?? '')
      void fetchCategories()
    }
  }
)

const handleAnswer = async (answers: GrillAnswerDto[]) => {
  if (await answerGrill(answers)) {
    analytics.trackGrillAnswered(answers.length)
  }
}

onMounted(start)
</script>
