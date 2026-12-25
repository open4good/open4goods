<template>
  <!-- Brand part of the ImpactScore (GOU-4409, study GOU-3874 § 7): a brand
       criterion sent by front-api in impactScore.brandCriteria. A score without
       it (BRAND_SUSTAINABILITY of a V1 matrix) keeps the generic card. -->
  <article
    v-if="criterion"
    class="impact-subscore-brand"
    data-test="brand-criterion-card"
  >
    <ProductImpactSubscoreHeader
      :title="score.label"
      :on20="valued ? on20 : null"
      :icon="score.icon ?? null"
    />

    <p
      class="impact-subscore-brand__notice text-body-medium"
      data-test="brand-criterion-notice"
    >
      {{
        valued
          ? t('components.impactScore.brandPart.card.notice')
          : t('components.impactScore.brandPart.card.noValue')
      }}
    </p>

    <dl v-if="valued" class="impact-subscore-brand__facts text-body-medium">
      <div v-if="noteValue != null" class="impact-subscore-brand__fact">
        <dt>{{ t('components.impactScore.brandPart.card.reliability') }}</dt>
        <dd data-test="brand-criterion-value">
          {{ t('brands.barometer.noteValue', { value: noteValue }) }}
        </dd>
      </div>
      <div v-if="familyLabel" class="impact-subscore-brand__fact">
        <dt>{{ t('components.impactScore.brandPart.card.family') }}</dt>
        <dd data-test="brand-criterion-family">{{ familyLabel }}</dd>
      </div>
      <div v-if="editionYear" class="impact-subscore-brand__fact">
        <dt>{{ t('components.impactScore.brandPart.card.edition') }}</dt>
        <dd data-test="brand-criterion-edition">
          {{ editionYear
          }}<span v-if="publishedAt">
            ·
            <time :datetime="publishedAt.iso">{{
              t('components.impactScore.brandPart.card.publishedAt', {
                date: publishedAt.label,
              })
            }}</time></span
          >
        </dd>
      </div>
      <div v-if="effectiveWeight" class="impact-subscore-brand__fact">
        <dt>
          {{ t('components.impactScore.brandPart.card.effectiveWeight') }}
        </dt>
        <dd data-test="brand-criterion-effective-weight">
          {{ effectiveWeight }}
        </dd>
      </div>
    </dl>

    <p class="impact-subscore-brand__links text-body-medium">
      <a
        v-if="valued && sourceUrl"
        :href="sourceUrl"
        target="_blank"
        rel="noopener"
        data-test="brand-criterion-source"
        >{{ t('components.impactScore.brandPart.card.sourceLink') }}</a
      >
      <NuxtLink :to="methodHref" data-test="brand-criterion-method">{{
        t('components.impactScore.brandPart.card.methodLink')
      }}</NuxtLink>
    </p>
  </article>
  <ProductImpactSubscoreGenericCard v-else v-bind="props" />
</template>

<script setup lang="ts">
import { computed, inject } from 'vue'
import { useI18n } from 'vue-i18n'
import ProductImpactSubscoreGenericCard from '../ProductImpactSubscoreGenericCard.vue'
import ProductImpactSubscoreHeader from '../ProductImpactSubscoreHeader.vue'
import { impactMethodologyHrefKey, type ScoreView } from '../impact-types'
import { toBrandSourceDate } from '~/utils/_brand-source-date'
import { toExternalHttpUrl } from '~/utils/_external-url'
import {
  BRAND_PART_SECTION_ID,
  barometerEditionYear,
  barometerFamilyLabel,
  formatBrandPartShare,
  resolveBrandCriterionScore,
} from '~/utils/_impact-score-brand-part'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'

const props = defineProps<{
  score: ScoreView
  productName: string
  productBrand: string
  productModel: string
  productImage: string
  verticalTitle: string
}>()

const { t, te, n, locale } = useI18n()

// Same criterion and score on 20 as the row of the details table (GOU-4675).
const brandScore = computed(() => resolveBrandCriterionScore(props.score))
const criterion = computed(() => brandScore.value.criterion)
const valued = computed(() => criterion.value?.status === 'VALUED')
const on20 = computed(() => brandScore.value.on20)

const isNumber = (value: unknown): value is number =>
  typeof value === 'number' && Number.isFinite(value)

const noteValue = computed(() => {
  const value = criterion.value?.value
  return isNumber(value) ? n(value, { maximumFractionDigits: 1 }) : null
})

const familyLabel = computed(() => {
  const family = criterion.value?.family?.trim()
  return family ? barometerFamilyLabel(family, t, te) : null
})

const editionYear = computed(() => {
  const edition = criterion.value?.edition?.trim()
  return edition
    ? barometerEditionYear(edition, criterion.value?.publishedAt)
    : null
})

const publishedAt = computed(() =>
  toBrandSourceDate(criterion.value?.publishedAt, locale.value)
)

const effectiveWeight = computed(() =>
  formatBrandPartShare(criterion.value?.effectiveWeight, locale.value)
)

const sourceUrl = computed(() => toExternalHttpUrl(criterion.value?.url))

// The category methodology page (/{vertical}/ecoscore) holds the "Part marque"
// section; the generic method page has no such anchor.
const injectedMethodologyHref = inject(impactMethodologyHrefKey, null)
const methodHref = computed(() => {
  const href = injectedMethodologyHref?.value
  const genericHref = resolveLocalizedRoutePath('impact-score', locale.value)
  return href && href !== genericHref
    ? `${href}#${BRAND_PART_SECTION_ID}`
    : genericHref
})
</script>

<style scoped>
.impact-subscore-brand {
  display: flex;
  flex-direction: column;
  gap: var(--space-16, 1rem);
  padding: 1.75rem 1.5rem;
  border-radius: 22px;
  background: rgba(var(--v-theme-surface-glass-strong), 0.94);
  box-shadow: inset 0 0 0 1px rgba(var(--v-theme-border-primary-strong), 0.05);
}

.impact-subscore-brand__notice {
  margin: 0;
  color: rgb(var(--v-theme-text-neutral-secondary));
}

.impact-subscore-brand__facts {
  display: grid;
  gap: var(--space-8, 0.5rem);
  margin: 0;
}

.impact-subscore-brand__fact {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 0.25rem 1rem;
}

.impact-subscore-brand__fact dt {
  color: rgb(var(--v-theme-text-neutral-secondary));
}

.impact-subscore-brand__fact dd {
  margin: 0;
  color: rgb(var(--v-theme-text-neutral-strong));
  font-weight: 600;
}

.impact-subscore-brand__links {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem 1.5rem;
  margin: 0;
}

.impact-subscore-brand__links a {
  color: rgb(var(--v-theme-text-link));
  text-decoration: underline;
}
</style>
