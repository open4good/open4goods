<template>
  <div class="impact-score-versions">
    <v-container class="py-12 py-md-16">
      <PageBanner
        v-if="designV1Enabled"
        detached
        class="impact-score-versions__banner"
        :title="t('impactScoreVersionsPage.title')"
        :heading-id="headingId"
        :breadcrumbs="[
          { title: t('navigation.home'), link: localePath('/') },
          {
            title: t('impactScorePage.hero.title'),
            link: localePath('/impact-score'),
          },
          { title: t('impactScoreVersionsPage.title') },
        ]"
        :breadcrumb-aria-label="t('navigation.breadcrumbAriaLabel')"
      >
        <template #intro>
          <p>{{ t('impactScoreVersionsPage.intro') }}</p>
        </template>
      </PageBanner>
      <template v-else>
        <nav class="mb-4">
          <NuxtLink :to="localePath('/impact-score')">
            {{ t('impactScoreVersionsPage.backLink') }}
          </NuxtLink>
        </nav>
        <h1 class="text-headline-large font-weight-bold mb-4">
          {{ t('impactScoreVersionsPage.title') }}
        </h1>
        <p class="text-body-large mb-8">
          {{ t('impactScoreVersionsPage.intro') }}
        </p>
      </template>

      <ol class="impact-score-versions__list">
        <li
          v-for="entry in IMPACT_SCORE_VERSIONS"
          :id="entry.id"
          :key="entry.id"
          class="impact-score-versions__entry"
        >
          <h2 class="text-title-large font-weight-bold mb-1">
            {{ t(`impactScoreVersionsPage.entries.${entry.id}.title`) }}
          </h2>
          <p class="text-body-medium text-medium-emphasis mb-1">
            <time v-if="entry.date" :datetime="entry.date">
              {{ formatDate(entry.date) }}
            </time>
            <span v-else>{{ t('impactScoreVersionsPage.noDate') }}</span>
            <span v-if="entry.status === 'partial'">
              · {{ t('impactScoreVersionsPage.partial') }}
            </span>
          </p>
          <p class="text-body-medium mb-3">
            <strong>{{ t('impactScoreVersionsPage.scopeLabel') }}</strong>
            {{ t(`impactScoreVersionsPage.entries.${entry.id}.scope`) }}
          </p>
          <ul class="impact-score-versions__changes">
            <li
              v-for="index in entry.changeCount"
              :key="`${entry.id}-${index}`"
              class="mb-2"
            >
              <strong>{{ t('impactScoreVersionsPage.changeLabel') }}</strong>
              {{
                t(
                  `impactScoreVersionsPage.entries.${entry.id}.changes.${index - 1}.change`
                )
              }}
              <br />
              <strong>{{ t('impactScoreVersionsPage.reasonLabel') }}</strong>
              {{
                t(
                  `impactScoreVersionsPage.entries.${entry.id}.changes.${index - 1}.reason`
                )
              }}
            </li>
          </ul>
        </li>
      </ol>

      <h2 class="text-title-large font-weight-bold mt-8 mb-2">
        {{ t('impactScoreVersionsPage.howToRead.title') }}
      </h2>
      <p class="text-body-large">
        {{ t('impactScoreVersionsPage.howToRead.body') }}
      </p>
    </v-container>
  </div>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import {
  IMPACT_SCORE_VERSIONS,
  IMPACT_SCORE_VERSIONS_LAST_MODIFIED,
} from '~~/shared/utils/impact-score-versions'
import { buildImpactScoreMethodJsonLd } from '~/utils/impact-score-jsonld'

// Async: keeps the banner stylesheet out of the page when the flag is off.
const PageBanner = defineAsyncComponent(
  () => import('~/components/shared/hero/PageBanner.vue')
)

const { t, locale } = useI18n()
// DA v1: white banner with a rule (docs/design/bandeau-en-tete.md, pages ImpactScore); its breadcrumb
// replaces the back link.
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true
const headingId = useId()
const localePath = useLocalePath()
const canonicalUrl = useCanonicalUrl()

const formatDate = (iso: string) =>
  new Intl.DateTimeFormat(locale.value, { dateStyle: 'long' }).format(
    new Date(`${iso}T00:00:00Z`)
  )

useSeoMeta({
  title: () => String(t('impactScoreVersionsPage.seo.title')),
  description: () => String(t('impactScoreVersionsPage.seo.description')),
  ogTitle: () => String(t('impactScoreVersionsPage.seo.title')),
  ogDescription: () => String(t('impactScoreVersionsPage.seo.description')),
})

useHead(() => ({
  link: canonicalUrl.value
    ? [{ rel: 'canonical', href: canonicalUrl.value }]
    : [],
  script: [
    {
      key: 'impact-score-versions-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(
        buildImpactScoreMethodJsonLd({
          type: 'TechArticle',
          name: String(t('impactScoreVersionsPage.title')),
          description: String(t('impactScoreVersionsPage.seo.description')),
          url: canonicalUrl.value,
          dateModified: IMPACT_SCORE_VERSIONS_LAST_MODIFIED,
          inLanguage: locale.value,
        })
      ),
    },
  ],
}))
</script>

<style scoped lang="sass">
.impact-score-versions__banner
  margin-bottom: var(--space-32)

.impact-score-versions__list
  list-style: none
  padding: 0
  display: grid
  gap: var(--space-32)

.impact-score-versions__entry
  padding: var(--space-24)
  background: rgb(var(--v-theme-surface-default))
  border-radius: var(--radius-card, 16px)
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.24)

.impact-score-versions__changes
  padding-left: var(--space-16)
</style>
