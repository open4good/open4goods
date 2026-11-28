<template>
  <v-container class="py-6 py-md-10" max-width="900">
    <header class="mb-6 text-center">
      <h1 class="text-h4 text-md-h3 mb-2">{{ t('questions.hub.h1') }}</h1>
      <p class="text-body-1 text-medium-emphasis">
        {{ t('questions.hub.subtitle') }}
      </p>
    </header>

    <section id="poser-ma-question" aria-labelledby="question-form-title">
      <QuestionAskForm
        :verticals="categories"
        :initial-vertical-id="initialVerticalId"
        :initial-question="initialQuestion"
        :source="source"
      />
    </section>
  </v-container>
</template>

<script setup lang="ts">
import { useCategories } from '~/composables/categories/useCategories'
import type { QuestionEntryPoint } from '~/composables/questions/useQuestionsAnalytics'
import { resolveQuestionPrefill } from '~/utils/question-prefill'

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
  title: () => t('questions.hub.metaTitle'),
  description: () => t('questions.hub.metaDescription'),
})

const { categories, fetchCategories } = useCategories()
await useAsyncData('questions-verticals', async () => {
  await fetchCategories()
  return true
})

const prefill = computed(() => resolveQuestionPrefill(route.query))
const initialVerticalId = computed(() =>
  categories.value.some(category => category.id === prefill.value.verticalId)
    ? prefill.value.verticalId
    : ''
)
const initialQuestion = computed(() =>
  prefill.value.productName
    ? t('questions.form.prefillProduct', { product: prefill.value.productName })
    : ''
)
const source = computed<QuestionEntryPoint>(() => prefill.value.source)
</script>
