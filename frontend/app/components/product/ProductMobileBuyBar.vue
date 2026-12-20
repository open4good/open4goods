<template>
  <ClientOnly>
    <div
      v-if="priceLabel && href"
      class="product-mobile-buy-bar"
      :class="{ 'product-mobile-buy-bar--visible': visible }"
      :aria-hidden="visible ? undefined : 'true'"
    >
      <div class="product-mobile-buy-bar__text">
        <span class="product-mobile-buy-bar__price">{{ priceLabel }}</span>
        <span v-if="caption" class="product-mobile-buy-bar__caption">{{
          caption
        }}</span>
      </div>
      <v-btn
        color="primary"
        variant="flat"
        class="product-mobile-buy-bar__cta"
        :href="href"
        target="_blank"
        :rel="AFFILIATE_LINK_REL"
        :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
        :tabindex="visible ? undefined : -1"
        data-test="product-mobile-buy-cta"
        @click="emit('buy')"
      >
        {{ t('product.sectionBar.cta') }}
      </v-btn>
    </div>
  </ClientOnly>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
} from '~/utils/_product-pricing'

/**
 * Buy bar fixed at the bottom of phone screens (fiche produit v3). It shows
 * once the hero buy box has scrolled out of view, links to the best offer
 * (tracked by the page, placement `product-mobile-buy-bar`) and is hidden
 * from 960px, where the section bar carries the price.
 */
const props = withDefaults(
  defineProps<{
    priceLabel: string | null
    href: string | null
    merchantName?: string | null
    /** "Occasion" or "Reconditionné" when the bar shows such an offer, as the buy box does. */
    conditionLabel?: string | null
    offersCount?: number
    visible?: boolean
  }>(),
  { merchantName: null, conditionLabel: null, offersCount: 0, visible: false }
)

const emit = defineEmits<{ (event: 'buy'): void }>()

const { t } = useI18n()

const caption = computed(() => {
  const parts: string[] = []
  if (props.conditionLabel) parts.push(props.conditionLabel)
  if (props.merchantName) parts.push(props.merchantName)
  if (props.offersCount > 1) {
    parts.push(t('product.hero.offersCountLabel', props.offersCount))
  }
  return parts.join(' · ')
})
</script>

<style scoped>
.product-mobile-buy-bar {
  position: fixed;
  inset-inline: 0;
  bottom: 0;
  z-index: 30;
  display: flex;
  align-items: center;
  gap: 0.75rem;
  padding: 0.6rem 1rem calc(0.75rem + env(safe-area-inset-bottom, 0px));
  background: rgb(var(--v-theme-surface));
  border-top: 1px solid rgba(var(--v-theme-on-surface), 0.16);
  box-shadow: var(
    --shadow-2,
    0 -6px 18px rgba(var(--v-theme-legacy-gray-ink), 0.08)
  );
  transform: translateY(110%);
  visibility: hidden;
  transition:
    transform 0.2s ease,
    visibility 0.2s;
}

.product-mobile-buy-bar--visible {
  transform: translateY(0);
  visibility: visible;
}

.product-mobile-buy-bar__text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.product-mobile-buy-bar__price {
  font-size: 1.15rem;
  font-weight: 700;
  line-height: 1.15;
  white-space: nowrap;
}

.product-mobile-buy-bar__caption {
  font-size: 0.78rem;
  color: rgba(var(--v-theme-on-surface), 0.72);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.product-mobile-buy-bar__cta {
  margin-inline-start: auto;
  min-height: 46px;
  text-transform: none;
  letter-spacing: 0;
  font-weight: 700;
}

@media (min-width: 960px) {
  .product-mobile-buy-bar {
    display: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .product-mobile-buy-bar {
    transition: none;
  }
}
</style>
