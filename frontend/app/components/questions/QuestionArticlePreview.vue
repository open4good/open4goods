<script setup lang="ts">
/**
 * Renders the article of a visitor question (ADR 0023). Shared by the editor
 * preview (`/admin/questions`) and the public page (lot 7), so the editor
 * validates exactly what visitors will read. No raw HTML is rendered.
 */
import { readQuestionArticle } from '~/utils/question-article'

const props = defineProps<{
  reformulation?: string | null
  article?: unknown
}>()

const { t } = useI18n()
const view = computed(() => readQuestionArticle(props.article))
</script>

<template>
  <article class="question-article" data-test="question-article">
    <h2 class="text-title-large font-weight-bold mb-2">
      {{ view.title || reformulation }}
    </h2>
    <p v-if="reformulation && view.title" class="text-medium-emphasis mb-3">
      {{ reformulation }}
    </p>
    <p v-if="view.situation" class="mb-3">{{ view.situation }}</p>
    <v-alert
      v-if="view.lead"
      type="info"
      variant="tonal"
      class="mb-4"
      data-test="question-article-lead"
    >
      {{ view.lead }}
    </v-alert>

    <section
      v-for="(section, index) in view.sections"
      :key="index"
      class="mb-4"
    >
      <h3 v-if="section.heading" class="text-title-large mb-1">{{ section.heading }}</h3>
      <p v-if="section.body" class="mb-0">{{ section.body }}</p>
    </section>

    <v-table v-if="view.figures.length" density="compact" class="mb-4">
      <tbody>
        <tr v-for="(figure, index) in view.figures" :key="index">
          <th>{{ figure.label }}</th>
          <td>{{ figure.value }}</td>
          <td class="text-medium-emphasis">
            {{ [figure.date, figure.tool].filter(Boolean).join(' · ') }}
          </td>
        </tr>
      </tbody>
    </v-table>

    <div v-if="view.gtins.length" class="mb-4">
      <span class="text-label-large mr-2">{{
        t('adminQuestions.preview.products')
      }}</span>
      <v-chip v-for="gtin in view.gtins" :key="gtin" size="small" class="mr-1">
        {{ gtin }}
      </v-chip>
    </div>

    <div v-if="view.sources.length">
      <h3 class="text-title-large mb-1">
        {{ t('adminQuestions.preview.sources') }}
      </h3>
      <ul>
        <li v-for="(source, index) in view.sources" :key="index">
          <a
            v-if="source.url"
            :href="source.url"
            rel="nofollow noopener noreferrer"
            target="_blank"
            >{{ source.title || source.url }}</a
          >
          <span v-else>{{ source.title }}</span>
        </li>
      </ul>
    </div>

    <p class="text-body-small text-medium-emphasis mt-4">
      {{ t('adminQuestions.preview.notice') }}
    </p>
  </article>
</template>
