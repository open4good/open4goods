<template>
  <div class="impact-score-page">
    <ImpactScoreHero />

    <!-- PROTOTYPE GOU-4593 (lot 8) : sommaire en ancres (rangée défilante sur mobile, colonne collante à 1440). -->
    <v-container v-if="protoPlanche.on.value" class="proto-toc-wrap page-column">
      <nav class="proto-toc" aria-label="Sur cette page">
        <p class="proto-toc__title">Sur cette page</p>
        <ol class="proto-toc__list">
          <li v-for="entry in protoToc" :key="entry.id">
            <a :href="`#${entry.id}`">{{ entry.label }}</a>
          </li>
        </ol>
      </nav>
    </v-container>

    <v-container class="impact-score-page__sections page-column py-12 py-md-16">
      <section
        id="what"
        class="impact-score-page__section impact-score-page__block"
        aria-labelledby="impact-score-what-title"
      >
        <h2
          id="impact-score-what-title"
          class="text-headline-small font-weight-bold"
        >
          {{ t('impactScorePage.what.title') }}
        </h2>
        <!-- eslint-disable vue/no-v-html -->
        <p class="text-body-large" v-html="t('impactScorePage.what.scope')"></p>
        <!-- eslint-enable vue/no-v-html -->
        <p class="text-body-large">{{ t('impactScorePage.what.criteria') }}</p>
        <p class="text-body-large">{{ t('impactScorePage.what.data') }}</p>
        <p class="text-body-large">{{ t('impactScorePage.what.rating') }}</p>
      </section>

      <ImpactScoreMethodology
        id="method"
        class="impact-score-page__section"
        :verticals="verticals"
      />
      <ImpactScoreAvailableCriteria id="criteria" class="impact-score-page__section" />

      <section
        id="not"
        class="impact-score-page__section impact-score-page__block"
        aria-labelledby="impact-score-not-title"
      >
        <h2
          id="impact-score-not-title"
          class="text-headline-small font-weight-bold"
        >
          {{ t('impactScorePage.not.title') }}
        </h2>
        <ul class="impact-score-page__list text-body-large">
          <!-- eslint-disable vue/no-v-html -->
          <li
            v-for="key in NOT_ITEM_KEYS"
            :key="key"
            v-html="t(`impactScorePage.not.items.${key}`)"
          ></li>
          <!-- eslint-enable vue/no-v-html -->
        </ul>
        <p class="text-body-medium text-medium-emphasis">
          {{ t('components.impactScore.v2.disclaimer') }}
        </p>
      </section>

      <section
        id="read"
        class="impact-score-page__section impact-score-page__block"
        aria-labelledby="impact-score-read-title"
      >
        <h2
          id="impact-score-read-title"
          class="text-headline-small font-weight-bold"
        >
          {{ t('impactScorePage.read.title') }}
        </h2>
        <p class="text-body-large">{{ t('impactScorePage.read.intro') }}</p>
        <figure class="impact-score-page__example">
          <ImpactScore
            :score="DEMO_SCORE"
            :v2="demoStatus"
            :vertical-plural-name="t('impactScorePage.read.exampleCategory')"
            size="lg"
            :show-range="false"
            :show-methodology="false"
          />
          <figcaption class="text-body-small text-medium-emphasis">
            {{ t('impactScorePage.read.exampleCaption') }}
          </figcaption>
        </figure>
        <ul class="impact-score-page__list text-body-large">
          <!-- eslint-disable vue/no-v-html -->
          <li
            v-for="key in READ_ITEM_KEYS"
            :key="key"
            v-html="t(`impactScorePage.read.items.${key}`)"
          ></li>
          <!-- eslint-enable vue/no-v-html -->
        </ul>
      </section>

      <!-- DA v1 only (designV1Enabled): the text describes the pastille, which only exists under the v1 theme
           (docs/design/note-et-score.md § 3, GOU-4200). -->
      <section
        v-if="designV1Enabled"
        id="colour"
        class="impact-score-page__section impact-score-page__block"
        aria-labelledby="impact-score-colour-title"
      >
        <h2
          id="impact-score-colour-title"
          class="text-headline-small font-weight-bold"
        >
          {{ t('impactScorePage.colour.title') }}
        </h2>
        <p class="text-body-large">{{ t('impactScorePage.colour.rank') }}</p>
        <figure class="impact-score-page__example">
          <ul class="impact-score-page__notes">
            <li v-for="note in COLOUR_EXAMPLES" :key="note.level ?? 'neutral'">
              <ImpactScoreNote
                :score="note.score"
                :level="note.level"
                :vertical-id="note.level ? COLOUR_EXAMPLE_VERTICAL : null"
                size="card"
              />
            </li>
          </ul>
          <figcaption class="text-body-small text-medium-emphasis">
            {{ t('impactScorePage.colour.exampleCaption') }}
          </figcaption>
        </figure>
        <p class="text-body-large">{{ t('impactScorePage.colour.update') }}</p>
        <p class="text-body-large">{{ t('impactScorePage.colour.neutral') }}</p>
      </section>

      <section
        id="limits"
        class="impact-score-page__section impact-score-page__block"
        aria-labelledby="impact-score-limits-title"
      >
        <h2
          id="impact-score-limits-title"
          class="text-headline-small font-weight-bold"
        >
          {{ t('impactScorePage.limits.title') }}
        </h2>
        <ul class="impact-score-page__list text-body-large">
          <!-- eslint-disable vue/no-v-html -->
          <li
            v-for="key in LIMIT_ITEM_KEYS"
            :key="key"
            v-html="t(`impactScorePage.limits.items.${key}`)"
          ></li>
          <!-- eslint-enable vue/no-v-html -->
        </ul>
        <p class="text-body-large">
          {{ t('impactScorePage.limits.error') }}
          <NuxtLink :to="contactPath">
            {{ t('impactScorePage.limits.errorLink') }}
          </NuxtLink>
        </p>
      </section>

      <section
        id="history"
        class="impact-score-page__section impact-score-page__block"
        aria-labelledby="impact-score-history-title"
      >
        <h2
          id="impact-score-history-title"
          class="text-headline-small font-weight-bold"
        >
          {{ t('impactScorePage.history.title') }}
        </h2>
        <p class="text-body-large">{{ t('impactScorePage.history.intro') }}</p>
        <p class="text-body-large">
          <NuxtLink :to="versionsPath">
            {{ t('impactScorePage.history.link') }}
          </NuxtLink>
        </p>
        <!-- eslint-disable vue/no-v-html -->
        <p
          class="text-body-large"
          v-html="t('impactScorePage.history.why')"
        ></p>
        <!-- eslint-enable vue/no-v-html -->
      </section>

      <ImpactScoreDocsPanel id="docs" class="impact-score-page__section" />
    </v-container>
  </div>
</template>

<script setup lang="ts">
// PROTOTYPE GOU-4593 (lot 8) : sommaire de la page.
const protoPlanche = useProtoPlanche()
const protoToc = [
  { id: 'what', label: "Ce que c'est" },
  { id: 'method', label: 'Méthode' },
  { id: 'criteria', label: 'Critères' },
  { id: 'not', label: "Ce que ce n'est pas" },
  { id: 'read', label: 'Lire la note' },
  { id: 'colour', label: 'La couleur' },
  { id: 'limits', label: 'Limites' },
  { id: 'history', label: 'Historique' },
  { id: 'docs', label: 'Documentation' },
]

import type {
  ProductImpactScoreStatusDto,
  VerticalConfigDto,
} from '~~/shared/api-client'
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import ImpactScoreAvailableCriteria from '~/components/impact-score/ImpactScoreAvailableCriteria.vue'
import ImpactScoreHero from '~/components/impact-score/ImpactScoreHero.vue'
import ImpactScoreMethodology from '~/components/impact-score/ImpactScoreMethodology.vue'
import ImpactScoreDocsPanel from '~/components/impact-score/ImpactScoreDocsPanel.vue'

import { IMPACT_SCORE_VERSIONS_LAST_MODIFIED } from '~~/shared/utils/impact-score-versions'
import { buildImpactScoreMethodJsonLd } from '~/utils/impact-score-jsonld'
import type { ImpactScorePositionLevel } from '~/utils/_impact-score-v2'

const NOT_ITEM_KEYS = ['lca', 'footprint', 'label', 'perfect', 'advice']
const READ_ITEM_KEYS = ['score', 'position', 'criteria', 'version', 'notRated']
const LIMIT_ITEM_KEYS = [
  'declared',
  'manufacturing',
  'cohort',
  'catalog',
  'quality',
]

/** Illustrative values for the "how to read" block: not a real product. */
const DEMO_SCORE = 14.2
const demoStatus: ProductImpactScoreStatusDto = {
  status: 'RATED',
  methodologyVersion: 2,
  currentMethodologyVersion: 2,
  scoredAt: Date.UTC(2026, 10, 9),
  realCriteriaCount: 11,
  totalCriteriaCount: 13,
  ratedCount: 120,
  betterThanPercent: 72,
  level: 'good',
}

/** Illustrative notes for the colour block: the four levels in one category, then the neutral pastille. */
const COLOUR_EXAMPLE_VERTICAL = 'washing-machine'
const COLOUR_EXAMPLES: {
  score: number
  level: ImpactScorePositionLevel | null
}[] = [
  { score: 16.3, level: 'excellent' },
  { score: 13.1, level: 'good' },
  { score: 10.4, level: 'fair' },
  { score: 7.2, level: 'poor' },
  { score: 12.5, level: null },
]

// DA v1 only (designV1Enabled): flag off renders the page as before.
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true

const { t, locale } = useI18n()
const canonicalUrl = useCanonicalUrl()
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

const contactPath = computed(() =>
  resolveLocalizedRoutePath('contact', locale.value)
)
const localePath = useLocalePath()
const versionsPath = computed(() => localePath('/impact-score/versions'))

const { data: verticalsData } = await useAsyncData<VerticalConfigDto[]>(
  'impact-score-verticals',
  () =>
    $fetch<VerticalConfigDto[]>('/api/categories', {
      headers: requestHeaders,
      params: { onlyEnabled: true },
    })
)

const verticals = computed(() => verticalsData.value ?? [])

useSeoMeta({
  title: t('impactScorePage.seo.title'),
  description: t('impactScorePage.seo.description'),
  ogTitle: t('impactScorePage.seo.title'),
  ogDescription: t('impactScorePage.seo.description'),
})

useHead(() => ({
  link: canonicalUrl.value
    ? [{ rel: 'canonical', href: canonicalUrl.value }]
    : [],
  script: [
    {
      key: 'impact-score-jsonld',
      type: 'application/ld+json',
      innerHTML: JSON.stringify(
        buildImpactScoreMethodJsonLd({
          type: 'TechArticle',
          name: String(t('impactScorePage.seo.title')),
          description: String(t('impactScorePage.seo.description')),
          url: canonicalUrl.value,
          dateModified: IMPACT_SCORE_VERSIONS_LAST_MODIFIED,
          inLanguage: locale.value,
          aboutName: 'Impact Score',
        })
      ),
    },
  ],
}))
</script>

<style scoped>
.impact-score-page {
  background: linear-gradient(
    120deg,
    rgba(var(--v-theme-hero-gradient-end), 0.85) 0%,
    rgba(var(--v-theme-hero-gradient-start), 0.9) 55%,
    rgba(var(--v-theme-hero-gradient-mid), 0.85) 100%
  );
}

.impact-score-page__sections {
  display: grid;
  /* An implicit `auto` track grows to its widest child: 486 px at 390 px (GOU-3463). */
  grid-template-columns: minmax(0, 1fr);
  gap: clamp(2.5rem, 4vw, 3.5rem);
}

.impact-score-page__section {
  padding: clamp(1.8rem, 2vw + 1rem, 2.4rem);
  background: rgb(var(--v-theme-surface-default));
  border-radius: var(--radius-card, 26px);
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.24);
  box-shadow: var(--shadow-1, 0 24px 60px rgba(15, 23, 42, 0.08));
}

.impact-score-page__block {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-16);
}

.impact-score-page__list {
  display: grid;
  gap: var(--space-12);
  padding-left: var(--space-16);
}

.impact-score-page__notes {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-16) var(--space-24);
  margin: 0;
  padding: 0;
  list-style: none;
}

.impact-score-page__example {
  margin: 0;
  display: grid;
  gap: var(--space-8);
  justify-items: start;
}
</style>
