<template>
  <v-container class="py-6 py-md-10" max-width="760">
    <h1 class="text-headline-large mb-6">{{ t('questions.tracking.h1') }}</h1>
    <QuestionTrackingView
      :tracking="tracking"
      :failure="failure"
      :answering="answering"
      :published-path="publishedPath"
      @answer="handleAnswer"
      @retry="retry"
    />
  </v-container>
</template>

<script setup lang="ts">
import type { GrillAnswerDto } from '~~/shared/api-client'
import {
  buildQuestionHubPath,
  buildQuestionPagePath,
} from '~~/shared/utils/question-article'
import { useQuestionTracking } from '~/composables/questions/useQuestionTracking'
import { useQuestionsAnalytics } from '~/composables/questions/useQuestionsAnalytics'

// Per-visitor page: its URL is a credential. Never indexed, never in a shared cache (GOU-2818).
definePageMeta({ htmlCache: false })

const { t, locale } = useI18n()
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
const { tracking, failure, answering, start, retry, answerGrill } =
  useQuestionTracking(token)
const analytics = useQuestionsAnalytics()

// Published pages are keyed by vertical id, like the `[categorySlug]/questions/[slug]` route.
const publishedPath = computed(() => {
  const verticalId = tracking.value?.verticalId
  const slug = tracking.value?.slug
  return verticalId && slug
    ? buildQuestionPagePath(locale.value, verticalId, slug)
    : buildQuestionHubPath(locale.value)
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
