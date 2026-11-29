<template>
  <div>
    <v-container class="questions-ask" max-width="900">
      <section id="poser-ma-question" aria-labelledby="question-form-title">
        <QuestionAskForm
          :verticals="categories"
          :initial-vertical-id="initialVerticalId"
          :initial-question="initialQuestion"
          :source="source"
        />
      </section>
    </v-container>
    <QuestionHub />
  </div>
</template>

<script setup lang="ts">
import QuestionHub from '~/components/questions/QuestionHub.vue'
import { useCategories } from '~/composables/categories/useCategories'
import type { QuestionEntryPoint } from '~/composables/questions/useQuestionsAnalytics'
import { resolveQuestionPrefill } from '~/utils/question-prefill'

definePageMeta({ name: 'questions-hub' })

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

<style scoped lang="sass">
// Scoped padding: the purged Vuetify utilities (GOU-2934) do not generate pt-md-*. 840px is md in Vuetify 4.
.questions-ask
  padding-top: 24px

@media (min-width: 840px)
  .questions-ask
    padding-top: 40px
</style>
