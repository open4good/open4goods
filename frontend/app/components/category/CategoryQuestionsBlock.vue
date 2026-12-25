<template>
  <section
    v-if="items.length"
    class="category-questions"
    aria-labelledby="category-questions-title"
    data-test="category-questions"
  >
    <h2 id="category-questions-title" class="category-questions__title">
      {{ t('questions.categoryBlock.title', { category: categoryName }) }}
    </h2>
    <QuestionList :items="items" />
    <NuxtLink :to="hubPath" class="category-questions__all">
      {{ t('questions.categoryBlock.seeAll') }}
    </NuxtLink>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import QuestionList from '~/components/questions/QuestionList.vue'
import type { PageDtoQuestionSummaryDto } from '~~/shared/api-client'
import { buildQuestionHubPath } from '~~/shared/utils/question-article'

/**
 * "Questions" block of a category page (ADR 0023): the latest published questions of the vertical.
 * Internal linking is what limits the indexation of the site, so the block renders server-side.
 * Renders nothing, and costs no failure, when the feature is off or the vertical has no page.
 */
const props = defineProps<{
  verticalId: string
  categoryName: string
}>()

const { t, locale } = useI18n()

const { data } = await useAsyncData<PageDtoQuestionSummaryDto | null>(
  `category-questions:${props.verticalId}`,
  async () => {
    try {
      return await $fetch<PageDtoQuestionSummaryDto>('/api/questions/pages', {
        query: { vertical: props.verticalId, size: 5 },
      })
    } catch {
      return null
    }
  }
)

const items = computed(() => data.value?.data ?? [])
const hubPath = computed(() =>
  buildQuestionHubPath(locale.value, props.verticalId)
)
</script>

<style scoped lang="sass">
.category-questions
  margin: var(--space-32) 0

.category-questions__title
  font-size: 1.375rem
  margin-bottom: var(--space-16)

.category-questions__all
  display: inline-block
  margin-top: var(--space-16)
  color: rgb(var(--v-theme-action-secondary))
  font-weight: 600
</style>
