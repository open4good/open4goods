<template>
  <v-card
    v-if="items.length"
    tag="section"
    variant="outlined"
    rounded="lg"
    class="brand-news"
    aria-labelledby="brand-news-title"
    data-test="brand-news"
  >
    <v-card-item>
      <h2 id="brand-news-title" class="text-title-large">
        {{ t('brands.news.title') }}
      </h2>
    </v-card-item>

    <v-card-text>
      <ul class="brand-news__list">
        <li
          v-for="article in items"
          :key="article.key"
          class="brand-news__item"
          data-test="brand-news-article"
        >
          <a
            :href="article.url"
            target="_blank"
            rel="noopener nofollow"
            class="brand-news__link text-body-large"
            data-test="brand-news-link"
            >{{ article.title }}</a
          >
          <span class="brand-news__meta text-body-medium">
            <span data-test="brand-news-domain">{{ article.domain }}</span>
            <template v-if="article.date">
              ·
              <time :datetime="article.date.iso" data-test="brand-news-date">{{
                article.date.label
              }}</time>
            </template>
          </span>
        </li>
      </ul>
      <p
        class="brand-news__notice text-body-medium"
        data-test="brand-news-notice"
      >
        {{ t('brands.news.notice') }}
      </p>
    </v-card-text>
  </v-card>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import {
  type BrandSourceDate,
  toBrandInstantDate,
} from '~/utils/_brand-source-date'
import { toExternalHttpUrl } from '~/utils/_external-url'
import type { BrandNewsDto } from '~~/shared/api-client'

// Press articles about the brand (GOU-4475), reviewed by Nudger before front-api serves
// them: at most 5, under 12 months, most recent first. Information only: never a
// controversy (those are the official decisions and recalls of BrandRecallsSection),
// never part of a score. Title, outlet, date and link only: no image, excerpt or summary.
const props = defineProps<{
  news: BrandNewsDto[]
}>()

const { t, locale } = useI18n()

interface DisplayedArticle {
  key: string
  url: string
  title: string
  domain: string
  date: BrandSourceDate | null
}

// Host without "www.", as front-api writes `domain`.
const hostOf = (url: string): string =>
  new URL(url).hostname.replace(/^www\./, '')

// An article without title or without http(s) page shows nothing; an invalid date
// only drops the date. The order of front-api is kept.
const items = computed<DisplayedArticle[]>(() =>
  props.news.flatMap((article, index) => {
    const url = toExternalHttpUrl(article.url)
    const title = article.title?.trim()
    if (!url || !title) {
      return []
    }
    return [
      {
        key: `${index}-${url}`,
        url,
        title,
        domain: article.domain?.trim() || hostOf(url),
        date: toBrandInstantDate(article.seenAt, locale.value),
      },
    ]
  })
)
</script>

<style scoped lang="sass">
.brand-news
  &__list
    display: grid
    gap: var(--space-16)
    margin: 0
    padding: 0
    list-style: none

  &__item
    display: grid
    gap: var(--space-4)

  // A link reads the link role, never the primary fill (DA v1).
  &__link
    color: rgb(var(--v-theme-text-link))
    text-decoration: underline
    overflow-wrap: anywhere

  &__meta,
  &__notice
    color: rgb(var(--v-theme-text-neutral-secondary))

  &__notice
    margin: var(--space-16) 0 0
</style>
