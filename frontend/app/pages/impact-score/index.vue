<template>
  <div class="impact-score-page" :class="{ 'impact-score-page--v2': isV2 }">
    <ImpactScoreHero />

    <v-container
      class="impact-score-page__sections page-column"
      :class="isV2 ? 'py-4 py-md-6' : 'py-12 py-md-16'"
    >
      <ImpactScoreToc v-if="isV2" :items="tocItems" />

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

      <section
        v-if="isV2"
        id="methodology"
        class="impact-score-page__section impact-score-page__block"
        aria-labelledby="impact-score-methodology-title"
      >
        <h2
          id="impact-score-methodology-title"
          class="text-headline-small font-weight-bold"
        >
          {{ t('impactScorePage.sections.methodology.title') }}
        </h2>
        <p class="text-body-large">
          {{ t('impactScorePage.sections.methodology.criteria') }}
        </p>
        <p class="text-body-large">
          {{ t('impactScorePage.sections.methodology.intro') }}
        </p>
        <CategoryIllustratedGrid
          v-if="verticals.some(isRatedVertical)"
          :verticals="verticals"
          :aria-label="t('impactScorePage.sections.methodology.gridAria')"
          to-method-pages
        />
        <p v-else class="text-body-large">
          {{ t('impactScorePage.sections.methodology.empty') }}
        </p>
      </section>
      <template v-else>
        <ImpactScoreMethodology
          class="impact-score-page__section"
          :verticals="verticals"
        />
        <ImpactScoreAvailableCriteria class="impact-score-page__section" />
      </template>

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

      <!-- DA v1: the text describes the pastille (docs/design/note-et-score.md § 3, GOU-4200). -->
      <section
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
    </v-container>
  </div>
</template>

<script setup lang="ts">
import type {
  ProductImpactScoreStatusDto,
  VerticalConfigDto,
} from '~~/shared/api-client'
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import ImpactScoreAvailableCriteria from '~/components/impact-score/ImpactScoreAvailableCriteria.vue'
import ImpactScoreHero from '~/components/impact-score/ImpactScoreHero.vue'
import ImpactScoreMethodology from '~/components/impact-score/ImpactScoreMethodology.vue'
import ImpactScoreToc from '~/components/impact-score/ImpactScoreToc.vue'
import CategoryIllustratedGrid from '~/components/shared/navigation/CategoryIllustratedGrid.vue'

import { IMPACT_SCORE_VERSIONS_LAST_MODIFIED } from '~~/shared/utils/impact-score-versions'
import { buildImpactScoreMethodJsonLd } from '~/utils/impact-score-jsonld'
import type { ImpactScorePositionLevel } from '~/utils/_impact-score-v2'
import { pickMethodologyVerticalFields } from '~/utils/_impact-score-verticals'
import { isRatedVertical } from '~/utils/rated-verticals'

/** Sections of the page behind `methodPagesV2Enabled`, in order: one « Sur cette page » entry each. */
const V2_SECTION_IDS = [
  'what',
  'methodology',
  'not',
  'read',
  'colour',
  'limits',
  'history',
]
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

const { t, locale } = useI18n()
const canonicalUrl = useCanonicalUrl()
const requestHeaders = useRequestHeaders(['host', 'x-forwarded-host'])

const isV2 = useRuntimeConfig().public.methodPagesV2Enabled
const tocItems = computed(() =>
  V2_SECTION_IDS.map(id => ({
    id,
    label: t(`impactScorePage.toc.items.${id}`),
  }))
)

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
    }),
  // Serialized in the page: the whole configurations weighed about 150 kB (GOU-5335).
  { transform: list => (list ?? []).map(pickMethodologyVerticalFields) }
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
  border-radius: var(--radius-card);
  border: 1px solid rgba(var(--v-theme-border-primary-strong), 0.24);
  box-shadow: var(--shadow-1);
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

/* Behind `methodPagesV2Enabled` (GOU-5335): neutral background, sections set apart by a line. */
.impact-score-page--v2 {
  background: rgb(var(--v-theme-surface-page));
}

.impact-score-page--v2 .impact-score-page__sections {
  gap: 0;
}

.impact-score-page--v2 .impact-score-page__section {
  /* SECTION_SCROLL_OFFSET_PX: an anchor without JavaScript stops where the router scrolls to. */
  scroll-margin-top: 96px;
  padding: var(--space-32) 0;
  background: none;
  border: 0;
  border-radius: 0;
  box-shadow: none;
}

.impact-score-page--v2
  .impact-score-page__section
  ~ .impact-score-page__section {
  border-top: 1px solid rgb(var(--v-theme-border-subtle));
}

.impact-score-page--v2 :is(p, .impact-score-page__list) {
  max-width: 72ch;
  margin-block: 0;
}

/* The grid gap alone sets the space under a title; the default margin of `h2` added to it. */
.impact-score-page--v2 :is(h2, h3) {
  margin-block: 0;
}

.impact-score-page--v2 p a {
  color: rgb(var(--v-theme-text-link));
}
</style>
