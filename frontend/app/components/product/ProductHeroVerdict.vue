<template>
  <section
    class="product-hero-verdict"
    data-test="product-hero-verdict"
    :aria-labelledby="titleId"
  >
    <h2 :id="titleId" class="product-hero-verdict__eyebrow">
      {{ t('product.hero.verdict.title') }}
    </h2>
    <p v-if="sentence" class="product-hero-verdict__sentence">
      {{ sentence }}
    </p>
    <ul class="product-hero-verdict__facts" role="list">
      <!-- DA v1: the round pastille in header size replaces the note block (note-et-score.md § 2, choice 14). -->
      <li
        v-if="designV1Enabled"
        class="product-hero-verdict__fact product-hero-verdict__fact--note"
        data-test="product-hero-verdict-note"
      >
        <strong class="product-hero-verdict__note-label">
          {{ t('product.hero.verdict.note.label') }}
        </strong>
        <ImpactScoreNote
          size="header"
          v-bind="note"
          :category="verticalPluralName?.trim() ?? ''"
          :frame-text="noteFrame"
        />
        <span v-if="notRated" class="product-hero-verdict__fact-text">
          {{ impactDetail }}
        </span>
        <a
          v-else-if="note.level === 'poor' && verticalPluralName?.trim()"
          href="#alternatives"
          class="product-hero-verdict__note-link"
          @click.prevent="emit('navigate', 'alternatives')"
        >
          {{
            t('product.hero.verdict.note.betterRatedLink', {
              items: verticalPluralName.trim(),
            })
          }}
        </a>
      </li>
      <li v-else class="product-hero-verdict__fact">
        <ImpactScore
          v-if="impactScore != null && !notRated"
          :score="impactScore"
          variant="badge"
          :v2="impactStatus"
          :show-methodology="false"
        />
        <span
          v-else
          class="product-hero-verdict__chip product-hero-verdict__chip--unrated"
        >
          {{ t('product.hero.verdict.notRatedBadge') }}
        </span>
        <span class="product-hero-verdict__fact-text">
          <strong>{{ t('product.hero.verdict.impactLabel') }}</strong>
          <span>{{ impactDetail }}</span>
        </span>
      </li>
      <li v-if="energyClass" class="product-hero-verdict__fact">
        <ProductEnergyClassArrow :energy-class="energyClass" />
        <span class="product-hero-verdict__fact-text">
          <strong>{{ t('product.hero.verdict.energyLabel') }}</strong>
          <span v-if="energyConsumptionLabel">{{
            energyConsumptionLabel
          }}</span>
        </span>
      </li>
      <li v-if="priceDeltaLabel" class="product-hero-verdict__fact">
        <span
          class="product-hero-verdict__chip"
          :class="`product-hero-verdict__chip--${priceTone}`"
        >
          {{ priceDeltaLabel }}
        </span>
        <span class="product-hero-verdict__fact-text">
          <strong>{{ t('product.hero.verdict.priceLabel') }}</strong>
          <span>{{ priceDetail }}</span>
        </span>
      </li>
    </ul>
    <button
      type="button"
      class="product-hero-verdict__link"
      @click="emit('navigate', 'impact')"
    >
      {{ t('product.hero.verdict.methodLink') }}
    </button>
  </section>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import ImpactScoreNote from '~/components/shared/ui/ImpactScoreNote.vue'
import { resolveImpactScoreNote } from '~/utils/_impact-score-note'
import ProductEnergyClassArrow from '~/components/product/ProductEnergyClassArrow.vue'
import { useProductVerdict } from '~/composables/useProductVerdict'
import {
  isImpactScoreNotRated,
  resolveBetterThanPercent,
  resolveImpactScoreV2,
  resolveNotRatedReasonKey,
  resolvePositionLevel,
} from '~/utils/_impact-score-v2'
import { resolveAttributeRawValueByKey } from '~/utils/_product-attributes'
import { resolveEnergyClass } from '~/utils/_product-energy-class'
import { formatPrice } from '~/utils/_product-pricing'

/**
 * Nudger verdict of the product hero (fiche produit v3): one sentence on the
 * price and the impact, then the three facts behind it (Impact Score, energy
 * class, price against the usual price). It replaces the verdict chips and
 * the separate Impact Score card: each fact is shown once.
 */
const props = defineProps<{
  product: ProductDto
  /** Score on 20 shown on the page (ImpactScore of the product). */
  impactScore: number | null
  /** Plural name of the vertical ("réfrigérateurs"). */
  verticalPluralName?: string
}>()

const emit = defineEmits<{
  (e: 'navigate', section: 'impact' | 'price' | 'alternatives'): void
}>()

const { t, n } = useI18n()
const titleId = useId()

const { impactVerdict, priceVerdict } = useProductVerdict(
  computed(() => props.product)
)

const impactStatus = computed(() => resolveImpactScoreV2(props.product.scores))
const notRated = computed(
  () => props.impactScore == null || isImpactScoreNotRated(impactStatus.value)
)
const designV1Enabled = useRuntimeConfig().public.designV1Enabled === true

/** DA v1 note: position level in every method version (GOU-3883), same score as the page. */
const note = computed(() => ({
  ...resolveImpactScoreNote(props.product),
  score: notRated.value ? null : props.impactScore,
}))

/** Frame sentence of the header note: a low score is shown as it is, with its rank. */
const noteFrame = computed(() => {
  const items = props.verticalPluralName?.trim()
  if (!items) return ''
  if (note.value.level === 'poor') {
    return t('product.hero.verdict.note.poor', { items })
  }
  const percent = note.value.betterThanPercent
  return percent === null
    ? ''
    : t('product.hero.verdict.note.betterThan', { percent, items })
})

/** V2 position level; null when the front-api sends none (GOU-3871). */
const positionLevel = computed(() =>
  resolvePositionLevel(impactStatus.value?.level)
)

/**
 * `unrated`, `v2.<position>` or `v1.<level>`: the wording family of the impact
 * phrase. Null for a V2 product rated without a position level: the score
 * alone says nothing about its rank, so the sentence leaves the impact out.
 */
const impactPhraseKey = computed<string | null>(() => {
  if (notRated.value) return 'unrated'
  const status = impactStatus.value
  if (status) {
    if (positionLevel.value) return `v2.${positionLevel.value}`
    return status.status === 'RATED' ? null : 'unrated'
  }
  const level = impactVerdict.value?.level
  if (level === 'unranked') return null
  if (!level || level === 'insufficient') return 'v1.insufficient'
  return `v1.${level}`
})

const priceLevel = computed(() => {
  const level = priceVerdict.value?.level
  return level && level !== 'insufficient' ? level : null
})

const sentence = computed(() => {
  const phraseKey = impactPhraseKey.value
  if (!phraseKey) {
    return priceLevel.value
      ? t('product.hero.verdict.sentencePriceOnly', {
          price: t(`product.hero.verdict.price.${priceLevel.value}`),
        })
      : ''
  }
  const impact = t(`product.hero.verdict.impact.${phraseKey}`)
  if (!priceLevel.value) {
    return t('product.hero.verdict.sentenceImpactOnly', {
      impact: t(`product.hero.verdict.impactLead.${phraseKey}`),
    })
  }
  return t('product.hero.verdict.sentence', {
    price: t(`product.hero.verdict.price.${priceLevel.value}`),
    impact,
  })
})

const impactDetail = computed(() => {
  if (notRated.value) {
    // Same reason as ImpactScoreNotRated: too few criteria, or recalculating.
    const status = impactStatus.value
    if (status && isImpactScoreNotRated(status)) {
      return resolveNotRatedReasonKey(status) === 'coverage'
        ? t('components.impactScore.v2.notRatedCoverage', {
            count: status.realCriteriaCount ?? 0,
            total: status.totalCriteriaCount ?? 0,
          })
        : t('components.impactScore.v2.notRatedRecalculating')
    }
    return t('product.hero.verdict.notRatedDetail')
  }
  const items =
    props.verticalPluralName?.trim() ||
    t('components.impactScore.v2.productsFallback')
  const status = impactStatus.value
  if (status) {
    const percent = resolveBetterThanPercent(status)
    if (percent != null) {
      return t('product.hero.verdict.betterThan', { percent, items })
    }
    // Neutral wording: the cause of the missing position is not known here.
    return positionLevel.value
      ? t(`components.impactScore.v2.positionLevels.${positionLevel.value}`)
      : t('components.impactScore.v2.positionUnavailable')
  }
  const ranking = props.product.scores?.scores?.ECOSCORE?.ranking
  const count = props.product.scores?.scores?.ECOSCORE?.absolute?.count
  if (typeof ranking === 'number' && typeof count === 'number' && count > 1) {
    const percent = Math.max(
      0,
      Math.min(Math.round((ranking / (count - 1)) * 100), 100)
    )
    return t('product.hero.verdict.betterThan', { percent, items })
  }
  return t(`product.verdict.levels.${impactVerdict.value?.level ?? 'unrated'}`)
})

const energyClass = computed(() => resolveEnergyClass(props.product))

const energyConsumptionLabel = computed(() => {
  const raw = resolveAttributeRawValueByKey(
    props.product,
    'ENERGY_CONSUMPTION_ANNUAL'
  )
  const value =
    typeof raw === 'number' ? raw : Number.parseFloat(String(raw ?? ''))
  if (!Number.isFinite(value) || value <= 0) {
    return null
  }
  return t('product.hero.verdict.energyPerYear', {
    value: n(value, { maximumFractionDigits: 0 }),
  })
})

const priceDeltaLabel = computed(() => {
  const deviation = priceVerdict.value?.deviationPercent
  if (!priceLevel.value || typeof deviation !== 'number') {
    return null
  }
  const sign = deviation > 0 ? '+' : deviation < 0 ? '−' : ''
  return `${sign}${n(Math.abs(deviation))} %`
})

const priceTone = computed(() => {
  if (priceLevel.value === 'good') return 'high'
  if (priceLevel.value === 'poor') return 'mid'
  return 'neutral'
})

const priceDetail = computed(() => {
  const median = priceVerdict.value?.medianPrice
  if (typeof median !== 'number') {
    return ''
  }
  const currency =
    props.product.offers?.bestPrice?.currency ??
    props.product.offers?.bestNewOffer?.currency ??
    'EUR'
  return t('product.hero.verdict.vsUsual', {
    price: formatPrice(median, n, currency),
  })
})
</script>

<style scoped>
.product-hero-verdict {
  padding: 1rem 1.1rem;
  border-radius: 16px;
  background: rgb(var(--v-theme-surface));
  border: 1px solid rgba(var(--v-theme-on-surface), 0.12);
}

.product-hero-verdict__eyebrow {
  margin: 0;
  font-size: 0.8rem;
  font-weight: 700;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  color: rgb(var(--v-theme-text-primary));
}

.product-hero-verdict__sentence {
  margin: 0.25rem 0 0.85rem;
  font-size: 1.2rem;
  font-weight: 700;
  line-height: 1.3;
  color: rgba(var(--v-theme-on-surface), 0.92);
}

.product-hero-verdict__facts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(13rem, 1fr));
  gap: 0.75rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.product-hero-verdict__fact {
  display: flex;
  align-items: center;
  gap: 0.65rem;
  min-width: 0;
}

.product-hero-verdict__fact-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  font-size: 0.82rem;
  line-height: 1.3;
  color: rgba(var(--v-theme-on-surface), 0.74);
}

.product-hero-verdict__fact-text strong {
  font-size: 0.88rem;
  color: rgba(var(--v-theme-on-surface), 0.92);
}

.product-hero-verdict__chip {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  min-width: 4.25rem;
  padding: 0.65rem 0.7rem;
  border-radius: 12px;
  font-weight: 700;
  font-size: 1.05rem;
  line-height: 1;
  white-space: nowrap;
  background: rgb(var(--v-theme-impact-tone-unrated-bg));
  color: rgb(var(--v-theme-impact-tone-unrated-text));
}

.product-hero-verdict__chip--high {
  background: rgb(var(--v-theme-score-high-bg));
  color: rgb(var(--v-theme-score-high-text));
}

.product-hero-verdict__chip--mid {
  background: rgb(var(--v-theme-score-mid-bg));
  color: rgb(var(--v-theme-score-mid-text));
}

.product-hero-verdict__chip--unrated {
  font-size: 0.85rem;
}

/* DA v1 note block: full row, the header pastille is 280 px wide. */
.product-hero-verdict__fact--note {
  grid-column: 1 / -1;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}

.product-hero-verdict__note-label {
  font-size: 0.88rem;
  color: rgb(var(--v-theme-text-primary));
}

.product-hero-verdict__note-link {
  font-size: 0.88rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
  text-decoration: underline;
}

.product-hero-verdict__link {
  margin-top: 0.75rem;
  padding: 0;
  border: 0;
  background: none;
  font: inherit;
  font-size: 0.88rem;
  font-weight: 600;
  color: rgb(var(--v-theme-text-primary));
  text-decoration: underline;
  cursor: pointer;
}
</style>
