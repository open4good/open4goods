<template>
  <v-container class="releases-page">
    <header class="releases-page__header">
      <h1 class="releases-page__title">{{ t('releases.title') }}</h1>
      <p class="releases-page__subtitle">{{ t('releases.subtitle') }}</p>
    </header>

    <v-alert
      v-if="error"
      type="error"
      variant="tonal"
      border="start"
      class="mb-4"
      role="alert"
    >
      <div class="d-flex align-center ga-2">
        <span>{{ t('releases.errors.loadFailed') }}</span>
        <v-btn size="small" variant="tonal" color="primary" @click="refresh()">
          {{ t('common.actions.retry') }}
        </v-btn>
      </div>
    </v-alert>

    <v-row>
      <v-col cols="12" md="8">
        <ReleaseLatestCard v-if="latestRelease" :release="latestRelease" />
        <v-alert
          v-else-if="!error"
          type="info"
          variant="tonal"
          border="start"
          role="status"
        >
          {{ t('releases.empty') }}
        </v-alert>
      </v-col>
      <v-col cols="12" md="4">
        <ReleaseDeliverySteps class="releases-page__delivery" />
      </v-col>
    </v-row>

    <ReleaseTimeline
      v-if="previousReleases.length"
      :releases="previousReleases"
    />
  </v-container>
</template>

<script setup lang="ts">
import { computed } from 'vue'

import ReleaseDeliverySteps from '~/components/domains/releases/ReleaseDeliverySteps.vue'
import ReleaseLatestCard from '~/components/domains/releases/ReleaseLatestCard.vue'
import ReleaseTimeline from '~/components/domains/releases/ReleaseTimeline.vue'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

definePageMeta({
  name: 'releases',
})

const { t, locale } = useI18n()
const requestURL = useRequestURL()

const { releases, error, refresh, latestRelease } = await useReleaseNotes()

const previousReleases = computed(() => releases.value.slice(1))

const canonicalUrl = computed(() =>
  new URL(
    resolveLocalizedRoutePath('releases', locale.value),
    requestURL.origin
  ).toString()
)

const ogImageUrl = computed(() =>
  new URL('/nudger-icon-512x512.png', requestURL.origin).toString()
)

useSeoMeta({
  title: () => String(t('releases.seo.title')),
  description: () => String(t('releases.seo.description')),
  ogTitle: () => String(t('releases.seo.title')),
  ogDescription: () => String(t('releases.seo.description')),
  ogUrl: () => canonicalUrl.value,
  ogType: () => 'website',
  ogImage: () => ogImageUrl.value,
})

useHead(() => ({
  link: [{ rel: 'canonical', href: canonicalUrl.value }],
}))
</script>

<style scoped lang="sass">
.releases-page
  max-width: 1180px
  padding-top: 48px
  padding-bottom: 64px

.releases-page__title
  margin: 0
  font-size: clamp(1.625rem, 4vw, 2.25rem)
  letter-spacing: -0.02em

.releases-page__subtitle
  margin: 4px 0 24px
  color: rgb(var(--v-theme-text-neutral-secondary))

@media (min-width: 960px)
  .releases-page__delivery
    position: sticky
    top: 80px
</style>
