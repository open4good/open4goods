<template>
  <div class="press-page">
    <PageHeader
      variant="hero-standard"
      :title="t('press.hero.title')"
      :subtitle="t('press.hero.subtitle')"
      layout="single-column"
      container="lg"
      heading-level="h1"
      :og-image="ogImageUrl"
    />

    <v-container class="press-page__content" max-width="900">
      <p class="press-page__paragraph">{{ t('press.intro') }}</p>
      <p class="press-page__paragraph" data-testid="press-contact">
        <strong>{{ t('press.contact.title') }}</strong>{{ ' ' }}
        <component :is="isPending('press.contact.text') ? 'mark' : 'span'">
          {{ t('press.contact.text') }}
        </component>
        {{ t('press.contact.delay') }}
      </p>

      <section class="press-page__section" aria-labelledby="nudger-en-bref">
        <h2 id="nudger-en-bref" class="press-page__section-title">
          {{ t('press.brief.title') }}
        </h2>
        <ul class="press-page__list">
          <li v-for="item in BRIEF_ITEMS" :key="item">
            <strong>{{ t(`press.brief.items.${item}.label`) }}</strong>{{ ' ' }}
            <component
              :is="
                isPending(`press.brief.items.${item}.text`) ? 'mark' : 'span'
              "
            >
              {{ t(`press.brief.items.${item}.text`) }}
            </component>
          </li>
        </ul>
      </section>

      <section
        class="press-page__section"
        aria-labelledby="chiffres"
        data-testid="press-figures"
      >
        <h2 id="chiffres" class="press-page__section-title">
          {{ t('press.figures.title') }}
        </h2>
        <template v-if="figureLines.length">
          <p class="press-page__paragraph">
            {{ t('press.figures.date', { date: figuresDate }) }}
          </p>
          <ul class="press-page__list">
            <li v-for="line in figureLines" :key="line">{{ line }}</li>
          </ul>
        </template>
        <p v-else class="press-page__paragraph">
          {{ t('press.figures.unavailable') }}
        </p>
      </section>

      <section class="press-page__section" aria-labelledby="la-note">
        <h2 id="la-note" class="press-page__section-title">
          {{ t('press.score.title') }}
        </h2>
        <p class="press-page__paragraph">{{ t('press.score.text') }}</p>
        <ul class="press-page__list">
          <li>
            <NuxtLink class="press-page__link" to="/impact-score">
              {{ t('press.score.methodLink') }}
            </NuxtLink>
          </li>
          <li>
            <NuxtLink class="press-page__link" :to="rankingPath">
              {{ t('press.score.rankingLink') }}
            </NuxtLink>
          </li>
        </ul>
      </section>

      <section class="press-page__section" aria-labelledby="pour-vos-articles">
        <h2 id="pour-vos-articles" class="press-page__section-title">
          {{ t('press.studies.title') }}
        </h2>
        <ul class="press-page__list">
          <li>
            <NuxtLink
              class="press-page__link"
              to="/blog/barometre-impact-score-4e-trimestre-2026"
            >
              {{ t('press.studies.barometer') }}
            </NuxtLink>
          </li>
          <li>
            <NuxtLink
              class="press-page__link"
              to="/blog/etiquette-energie-televiseurs-consommation-declaree"
            >
              {{ t('press.studies.tv') }}</NuxtLink>{{
              t('press.studies.tvHint')
            }}
          </li>
          <li>
            <NuxtLink class="press-page__link" to="/opendata">
              {{ t('press.studies.openData') }}
            </NuxtLink>
          </li>
        </ul>
        <p class="press-page__paragraph press-page__paragraph--after-list">
          {{ t('press.studies.ask') }}
        </p>
      </section>

      <section class="press-page__section" aria-labelledby="fondateur">
        <h2 id="fondateur" class="press-page__section-title">
          {{ t('press.founder.title') }}
        </h2>
        <p class="press-page__paragraph">
          <component :is="isPending('press.founder.text') ? 'mark' : 'span'">
            {{ t('press.founder.text') }}
          </component>
        </p>
      </section>

      <section
        class="press-page__section"
        aria-labelledby="images"
        data-testid="press-images"
      >
        <h2 id="images" class="press-page__section-title">
          {{ t('press.images.title') }}
        </h2>
        <ul class="press-page__list">
          <li v-for="image in IMAGES" :key="image.key">
            <a class="press-page__link" :href="image.href" download>
              {{ t(`press.images.${image.key}`) }}
            </a>
          </li>
          <li>
            <mark>{{ t('press.images.portrait') }}</mark>
          </li>
        </ul>
      </section>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import PageHeader from '~/components/shared/header/PageHeader.vue'
import { resolveSiteFigures, type SiteFigures } from '~/utils/_site-figures'
import type { CategoriesStatsDto } from '~~/shared/api-client'
import {
  normalizeLocale,
  resolveLocalizedRoutePath,
} from '~~/shared/utils/localized-routes'

/**
 * Press page (GOU-5738). Its figures are those of the home page, read from the
 * same statistics, with the day of the reading. The texts between brackets,
 * shown in a `<mark>`, wait for the owner: none may be left when the page ships.
 */
definePageMeta({
  name: 'press',
})

const BRIEF_ITEMS = [
  'what',
  'where',
  'who',
  'since',
  'model',
  'funding',
] as const

const IMAGES = [
  { key: 'logoLight', href: '/images/press/nudger-logo.svg' },
  { key: 'logoDark', href: '/images/press/nudger-logo-fond-sombre.svg' },
  { key: 'home', href: '/images/press/nudger-accueil.jpg' },
  { key: 'category', href: '/images/press/nudger-categorie.jpg' },
  { key: 'product', href: '/images/press/nudger-fiche-produit.jpg' },
] as const

const { t, locale } = useI18n()
const requestURL = useRequestURL()
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

const currentLocale = computed(() => normalizeLocale(locale.value))

// The day is read with the figures, on the server: the browser shows the same one.
const { data: reading } = await useAsyncData<{
  figures: SiteFigures
  readAt: string
} | null>(
  'press-figures',
  () =>
    $fetch<CategoriesStatsDto>('/api/stats/categories', {
      headers: requestHeaders,
    })
      .then(stats => ({
        figures: resolveSiteFigures(stats),
        readAt: new Date().toISOString(),
      }))
      .catch(() => null),
  { default: () => null }
)

/** A text between brackets waits for the owner. */
const isPending = (key: string): boolean => String(t(key)).startsWith('[')

const formatCount = (value: number): string =>
  new Intl.NumberFormat(locale.value).format(value)

const figuresDate = computed(() =>
  reading.value
    ? new Intl.DateTimeFormat(locale.value, {
        dateStyle: 'long',
        timeZone: 'Europe/Paris',
      }).format(new Date(reading.value.readAt))
    : ''
)

/** A figure that the statistics do not give has no line. */
const figureLines = computed<string[]>(() => {
  const figures = reading.value?.figures

  if (!figures) {
    return []
  }

  const {
    partnersCount,
    ratedProductsCount,
    ratedCategoriesCount,
    openDataMillions,
  } = figures

  return [
    ratedProductsCount && ratedCategoriesCount
      ? t('press.figures.rated', {
          products: formatCount(ratedProductsCount),
          categories: formatCount(ratedCategoriesCount),
        })
      : null,
    partnersCount
      ? t('press.figures.partners', { count: formatCount(partnersCount) })
      : null,
    openDataMillions
      ? t('press.figures.openData', { count: formatCount(openDataMillions) })
      : null,
  ].filter((line): line is string => line !== null)
})

const rankingPath = computed(() =>
  resolveLocalizedRoutePath('ranking-and-listing', currentLocale.value)
)

const canonicalUrl = computed(() =>
  new URL(
    resolveLocalizedRoutePath('press', currentLocale.value),
    requestURL.origin
  ).toString()
)

const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

useSeoMeta({
  title: () => String(t('press.seo.title')),
  description: () => String(t('press.seo.description')),
  ogTitle: () => String(t('press.seo.title')),
  ogDescription: () => String(t('press.seo.description')),
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'website',
  ogImage: () => ogImageUrl.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
}))
</script>

<style scoped lang="sass">
.press-page
  display: flex
  flex-direction: column

.press-page__content
  padding-top: 32px
  padding-bottom: 56px

.press-page__section
  margin-top: 32px

.press-page__section-title
  margin-bottom: 12px
  font-size: 1.375rem

.press-page__paragraph
  margin-bottom: 12px
  line-height: 1.6

.press-page__paragraph--after-list
  margin-top: 12px

.press-page__list
  padding-left: 1.25rem
  line-height: 1.6

  li + li
    margin-top: 8px

.press-page__link
  color: rgb(var(--v-theme-text-link))
  font-weight: 600
</style>
