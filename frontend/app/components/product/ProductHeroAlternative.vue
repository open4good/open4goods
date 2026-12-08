<template>
  <section
    class="product-hero-alternative"
    data-test="product-hero-alternative"
    :aria-labelledby="titleId"
  >
    <h2 :id="titleId" class="product-hero-alternative__title">
      {{ t('product.hero.alternative.title') }}
    </h2>
    <div class="product-hero-alternative__row">
      <div class="product-hero-alternative__media">
        <img
          v-if="imageSrc"
          :src="imageSrc"
          alt=""
          width="64"
          height="64"
          loading="lazy"
          decoding="async"
        />
      </div>
      <div class="product-hero-alternative__name">
        <span class="product-hero-alternative__product">{{ productName }}</span>
        <span class="product-hero-alternative__context">
          {{ criteriaLabel }}
        </span>
      </div>
      <div class="product-hero-alternative__price">
        <span class="product-hero-alternative__amount">{{ priceLabel }}</span>
        <span
          v-if="alternative.saving > 0"
          class="product-hero-alternative__saving"
        >
          {{ t('product.hero.alternative.saving', { amount: savingLabel }) }}
        </span>
      </div>
    </div>
    <div class="product-hero-alternative__footer">
      <div class="product-hero-alternative__score">
        <ImpactScore
          :score="alternative.score"
          variant="badge"
          :v2="alternativeImpactStatus"
          :show-methodology="false"
        />
        <span class="product-hero-alternative__gain">
          {{
            t('product.hero.alternative.gain', {
              points: n(alternative.scoreGain, {
                minimumFractionDigits: 1,
                maximumFractionDigits: 1,
              }),
            })
          }}
        </span>
      </div>
      <v-btn
        :to="alternative.product.fullSlug ?? undefined"
        variant="outlined"
        :color="linkColor"
        class="product-hero-alternative__link"
        :aria-label="
          t('product.hero.alternative.linkAria', { name: productName })
        "
        @click="handleClick"
      >
        {{ t('product.hero.alternative.link') }}
      </v-btn>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { useI18n } from 'vue-i18n'
import ImpactScore from '~/components/shared/ui/ImpactScore.vue'
import { useAnalytics } from '~/composables/useAnalytics'
import type { HeroAlternative } from '~/composables/useHeroAlternative'
import { formatPrice } from '~/utils/_product-pricing'
import { resolveImpactScoreV2 } from '~/utils/_impact-score-v2'

/**
 * Better rated, cheaper, same-use product of the hero (fiche produit v3).
 * The click leads to the Nudger page of that product, never straight to a
 * merchant: it is tracked as its own event, not as an affiliate click.
 */
const props = defineProps<{
  alternative: HeroAlternative
  /** GTIN of the product of the page, for the analytics event. */
  referenceGtin?: string | number | null
}>()

const { t, n } = useI18n()
const { trackEvent } = useAnalytics()
const titleId = useId()
// DA v1 (designV1Enabled): outlined text takes action.secondary, secondary (gradient.end) is under AA.
const linkColor =
  useRuntimeConfig().public.designV1Enabled === true
    ? 'action-secondary'
    : 'secondary'

const card = computed(() => props.alternative.product)

const productName = computed(() => {
  const named =
    card.value.names?.cardName?.trim() || card.value.identity?.bestName?.trim()
  if (named) return named
  return [card.value.identity?.brand, card.value.identity?.model]
    .filter(Boolean)
    .join(' ')
})

const imageSrc = computed(
  () =>
    card.value.resources?.coverImagePath ??
    card.value.resources?.externalCover ??
    null
)

const currency = computed(
  () => card.value.offers?.bestNewOffer?.currency ?? 'EUR'
)

const priceLabel = computed(() =>
  formatPrice(props.alternative.newPrice, n, currency.value)
)

const savingLabel = computed(() =>
  formatPrice(props.alternative.saving, n, currency.value)
)

// Same V1/V2 reading as the product of the page (`resolveImpactScoreV2`).
const alternativeImpactStatus = computed(() =>
  resolveImpactScoreV2(card.value.scores)
)

const criteriaLabel = computed(() => {
  const status = alternativeImpactStatus.value
  if (
    typeof status?.realCriteriaCount === 'number' &&
    typeof status?.totalCriteriaCount === 'number'
  ) {
    return t(
      'components.impactScore.v2.criteria',
      {
        count: status.realCriteriaCount,
        total: status.totalCriteriaCount,
      },
      status.realCriteriaCount
    )
  }
  return t('product.hero.alternative.sameUse')
})

const handleClick = () => {
  trackEvent('hero-alternative-click', {
    props: {
      from: props.referenceGtin == null ? '' : String(props.referenceGtin),
      to: card.value.gtin == null ? '' : String(card.value.gtin),
    },
  })
}
</script>

<style scoped>
.product-hero-alternative {
  margin-top: 1rem;
  padding: 0.9rem 1rem;
  border-radius: 16px;
  background: rgb(var(--v-theme-surface));
  border: 1px solid rgba(var(--v-theme-score-high-text), 0.35);
}

.product-hero-alternative__title {
  margin: 0;
  font-size: 0.8rem;
  font-weight: 700;
  letter-spacing: 0.04em;
  text-transform: uppercase;
  color: rgb(var(--v-theme-score-high-text));
}

.product-hero-alternative__row {
  display: grid;
  grid-template-columns: 64px minmax(0, 1fr) auto;
  gap: 0.85rem;
  align-items: center;
  margin-top: 0.5rem;
}

.product-hero-alternative__media {
  width: 64px;
  height: 64px;
  border-radius: 10px;
  border: 1px solid rgba(var(--v-theme-on-surface), 0.12);
  display: flex;
  align-items: center;
  justify-content: center;
  background: #ffffff;
}

.product-hero-alternative__media img {
  max-width: 86%;
  max-height: 86%;
  object-fit: contain;
}

.product-hero-alternative__name {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.product-hero-alternative__product {
  font-weight: 700;
  overflow-wrap: break-word;
}

.product-hero-alternative__context {
  font-size: 0.82rem;
  color: rgba(var(--v-theme-on-surface), 0.72);
}

.product-hero-alternative__price {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  text-align: right;
}

.product-hero-alternative__amount {
  font-size: 1.2rem;
  font-weight: 700;
  white-space: nowrap;
}

.product-hero-alternative__saving {
  font-size: 0.82rem;
  font-weight: 700;
  color: rgb(var(--v-theme-score-high-text));
  white-space: nowrap;
}

.product-hero-alternative__footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  margin-top: 0.75rem;
}

.product-hero-alternative__score {
  display: flex;
  align-items: center;
  gap: 0.6rem;
  font-size: 0.85rem;
  color: rgba(var(--v-theme-on-surface), 0.78);
}

.product-hero-alternative__link {
  min-height: 44px;
  text-transform: none;
  letter-spacing: 0;
  font-weight: 700;
}

@media (max-width: 599px) {
  .product-hero-alternative__row {
    grid-template-columns: 56px minmax(0, 1fr);
  }

  .product-hero-alternative__media {
    width: 56px;
    height: 56px;
  }

  .product-hero-alternative__price {
    grid-column: 2;
    align-items: flex-start;
    text-align: left;
  }
}
</style>
