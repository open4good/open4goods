<template>
  <ul class="question-list" data-test="question-list">
    <li v-for="item in items" :key="`${item.verticalId}/${item.slug}`">
      <NuxtLink
        v-if="item.verticalId && item.slug"
        :to="buildQuestionPagePath(locale, item.verticalId, item.slug)"
        class="question-list__link"
      >
        {{ item.title || item.reformulation }}
      </NuxtLink>
      <span v-else class="question-list__link">
        {{ item.title || item.reformulation }}
      </span>
      <p
        v-if="item.title && item.reformulation"
        class="question-list__reformulation"
      >
        {{ item.reformulation }}
      </p>
    </li>
  </ul>
</template>

<script setup lang="ts">
import type { QuestionSummaryDto } from '~~/shared/api-client'
import { buildQuestionPagePath } from '~~/shared/utils/question-article'

/** Plain list of links to published Question pages: crawlable internal links. */
defineProps<{ items: QuestionSummaryDto[] }>()

const { locale } = useI18n()
</script>

<style scoped lang="sass">
.question-list
  list-style: none
  padding: 0
  margin: 0
  display: flex
  flex-direction: column
  gap: 16px

.question-list__link
  color: rgb(var(--v-theme-primary))
  font-weight: 600
  font-size: 1.0625rem

.question-list__reformulation
  margin: 4px 0 0
  color: rgb(var(--v-theme-text-neutral-secondary))
  font-size: 0.875rem
</style>
