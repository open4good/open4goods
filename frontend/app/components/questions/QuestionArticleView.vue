<template>
  <article class="question-article" data-test="question-article">
    <!-- The answer comes first: it must be in the server-rendered HTML. -->
    <section
      class="question-article__lead"
      aria-labelledby="question-answer-title"
    >
      <h2 id="question-answer-title" class="question-article__lead-title">
        {{ t('questions.article.answerTitle') }}
      </h2>
      <p class="question-article__lead-text" data-test="question-lead-answer">
        {{ article.leadAnswer }}
      </p>
    </section>

    <p class="question-article__notice" data-test="question-notice" role="note">
      <v-icon icon="mdi-shield-check-outline" size="small" class="mr-1" />
      {{ t('questions.notice.text') }}
      <time :datetime="validatedIso">
        {{ t('questions.notice.validatedOn', { date: validatedLabel }) }}
      </time>
      <NuxtLink :to="methodPath" class="question-article__link">
        {{ t('questions.notice.methodLink') }}
      </NuxtLink>
    </p>

    <section
      v-if="article.situation"
      class="question-article__section"
      aria-labelledby="question-situation-title"
    >
      <h2 id="question-situation-title" class="question-article__title">
        {{ t('questions.article.situationTitle') }}
      </h2>
      <p class="question-article__paragraph">{{ article.situation }}</p>
    </section>

    <section
      v-for="(section, index) in article.sections"
      :key="`${index}-${section.heading}`"
      class="question-article__section"
    >
      <h2 class="question-article__title">{{ section.heading }}</h2>
      <p
        v-for="(paragraph, paragraphIndex) in section.paragraphs"
        :key="paragraphIndex"
        class="question-article__paragraph"
      >
        {{ paragraph }}
      </p>
    </section>

    <section
      v-if="article.figures.length"
      class="question-article__section"
      aria-labelledby="question-figures-title"
    >
      <h2 id="question-figures-title" class="question-article__title">
        {{ t('questions.article.figuresTitle') }}
      </h2>
      <ul class="question-article__figures">
        <li v-for="(figure, index) in article.figures" :key="index">
          <strong>{{ figure.label }}</strong> : {{ figure.value }}
          <span v-if="figure.date" class="question-article__figure-date">
            ({{ t('questions.article.figureDate', { date: figure.date }) }})
          </span>
        </li>
      </ul>
    </section>

    <section
      v-if="article.gtins.length"
      class="question-article__section"
      aria-labelledby="question-products-title"
      data-test="question-products"
    >
      <h2 id="question-products-title" class="question-article__title">
        {{ t('questions.article.productsTitle') }}
      </h2>
      <p class="question-article__selection">
        {{ t('questions.article.selectionNote') }}
        <NuxtLink :to="rankingPath" class="question-article__link">
          {{ t('questions.article.selectionLink') }}
        </NuxtLink>
      </p>
      <v-row>
        <v-col
          v-for="gtin in article.gtins"
          :key="gtin"
          cols="12"
          sm="6"
          md="4"
        >
          <ProductCardEmbed :gtin="gtin" size="medium" />
        </v-col>
      </v-row>
    </section>

    <section
      v-if="article.links.length"
      class="question-article__section"
      aria-labelledby="question-links-title"
    >
      <h2 id="question-links-title" class="question-article__title">
        {{ t('questions.article.linksTitle') }}
      </h2>
      <ul class="question-article__links">
        <li v-for="link in article.links" :key="link.path">
          <NuxtLink :to="link.path" class="question-article__link">
            {{ link.label }}
          </NuxtLink>
        </li>
      </ul>
    </section>

    <section
      v-if="article.sources.length"
      class="question-article__section"
      aria-labelledby="question-sources-title"
      data-test="question-sources"
    >
      <h2 id="question-sources-title" class="question-article__title">
        {{ t('questions.article.sourcesTitle') }}
      </h2>
      <ul class="question-article__sources">
        <li v-for="source in article.sources" :key="source.url">
          <a
            :href="source.url"
            rel="nofollow noopener noreferrer"
            target="_blank"
            class="question-article__link"
          >
            {{ source.title }}
          </a>
        </li>
      </ul>
    </section>
  </article>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import ProductCardEmbed from '~/components/product/ProductCardEmbed.vue'
import type { QuestionArticle } from '~~/shared/utils/question-article'
import {
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'

/**
 * Body of a published Question page (ADR 0023). Every string is rendered as text: no raw HTML. Product
 * widgets are built from the GTINs only, so a link returned by the MCP never reaches the page. Shared by
 * the public page and the editor preview.
 */
const props = defineProps<{
  article: QuestionArticle
  /** Validation instant, epoch milliseconds. */
  publishedAt: number
}>()

const { t, locale } = useI18n()
const currentLocale = computed(() => normalizeLocale(locale.value))

const validatedIso = computed(() => {
  const date = new Date(props.publishedAt)
  return Number.isNaN(date.getTime()) ? '' : date.toISOString().slice(0, 10)
})

// The server renders in UTC: format in UTC to avoid hydration drift.
const validatedLabel = computed(() =>
  validatedIso.value
    ? new Intl.DateTimeFormat(currentLocale.value, {
        dateStyle: 'long',
        timeZone: 'UTC',
      }).format(new Date(props.publishedAt))
    : ''
)

const methodPath = computed(() =>
  resolveLocalizedRoutePath('/impact-score', currentLocale.value)
)
const rankingPath = computed(() =>
  resolveLocalizedRoutePath('ranking-and-listing', currentLocale.value)
)
</script>

<style scoped lang="sass">
.question-article
  display: flex
  flex-direction: column
  gap: 24px

.question-article__lead
  padding: 16px 20px
  border-radius: 16px
  background: rgb(var(--v-theme-surface-primary-080))
  border: 1px solid rgb(var(--v-theme-border-primary-strong))

.question-article__lead-title
  font-size: 1.125rem
  margin-bottom: 8px

.question-article__lead-text
  font-size: 1.125rem
  line-height: 1.6
  margin: 0

.question-article__notice
  margin: 0
  font-size: 0.875rem
  color: rgb(var(--v-theme-text-neutral-secondary))

.question-article__title
  font-size: 1.375rem
  margin-bottom: 12px

.question-article__paragraph
  margin-bottom: 12px
  line-height: 1.6

.question-article__figure-date
  color: rgb(var(--v-theme-text-neutral-secondary))
  font-size: 0.875rem

.question-article__selection
  font-size: 0.875rem
  color: rgb(var(--v-theme-text-neutral-secondary))

.question-article__link
  color: rgb(var(--v-theme-primary))
  font-weight: 600
</style>
