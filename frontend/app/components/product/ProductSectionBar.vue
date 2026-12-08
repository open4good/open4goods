<template>
  <nav class="product-section-bar" :aria-label="label">
    <div class="product-section-bar__inner">
      <ul class="product-section-bar__tabs" role="list">
        <li v-for="section in allSections" :key="section.key">
          <a
            v-if="section.href"
            :href="section.href"
            :target="section.target ?? undefined"
            rel="noopener"
            class="product-section-bar__tab product-section-bar__tab--admin"
          >
            {{ section.label }}
          </a>
          <a
            v-else
            :href="`#${section.id}`"
            class="product-section-bar__tab"
            :class="{
              'product-section-bar__tab--active': section.id === activeSection,
              'product-section-bar__tab--admin': section.admin,
            }"
            :aria-current="section.id === activeSection ? 'true' : undefined"
            @click.prevent="emit('navigate', section.id)"
          >
            {{ section.label }}
          </a>
        </li>
      </ul>
      <!-- Price and link of the best offer, once the hero is scrolled past.
           Client only: contrib links carry a client-side token, and the bar
           is off screen at load, so nothing moves when it appears. -->
      <ClientOnly>
        <div
          v-if="priceLabel && buyHref"
          class="product-section-bar__buy"
          :class="{ 'product-section-bar__buy--visible': showBuy }"
          :aria-hidden="showBuy ? undefined : 'true'"
        >
          <span class="product-section-bar__price">{{ priceLabel }}</span>
          <v-btn
            color="primary"
            variant="flat"
            class="product-section-bar__cta"
            :href="buyHref"
            target="_blank"
            :rel="AFFILIATE_LINK_REL"
            :referrerpolicy="AFFILIATE_LINK_REFERRER_POLICY"
            :tabindex="showBuy ? undefined : -1"
            data-test="product-section-bar-cta"
            @click="emit('buy')"
          >
            {{ t('product.sectionBar.cta') }}
          </v-btn>
        </div>
      </ClientOnly>
    </div>
  </nav>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
} from '~/utils/_product-pricing'

/** A section of the product page reachable from the bar. */
export interface SectionBarItem {
  id: string
  label: string
  href?: string
  target?: string
}

/**
 * Horizontal section bar of the product page (fiche produit v3). It replaces
 * the summary sidebar and the sticky price banner: it sits under the hero,
 * sticks under the site header when scrolled, and then shows the best price
 * with a link to the best offer (tracked by the page, placement
 * `product-section-bar`).
 */
const props = withDefaults(
  defineProps<{
    sections: SectionBarItem[]
    adminSections?: SectionBarItem[]
    activeSection: string
    /** Accessible name of the navigation. */
    label: string
    priceLabel?: string | null
    /** Link of the best offer (contrib link when affiliated). */
    buyHref?: string | null
    showBuy?: boolean
  }>(),
  {
    adminSections: () => [],
    priceLabel: null,
    buyHref: null,
    showBuy: false,
  }
)

const emit = defineEmits<{
  (event: 'navigate', sectionId: string): void
  (event: 'buy'): void
}>()

const { t } = useI18n()

// Admin entries may point at a primary section too: keys stay unique.
const allSections = computed(() => [
  ...props.sections.map(section => ({
    ...section,
    admin: false,
    key: section.id,
  })),
  ...props.adminSections.map(section => ({
    ...section,
    admin: true,
    key: `admin-${section.id}`,
  })),
])
</script>

<style scoped>
.product-section-bar {
  position: sticky;
  top: 64px;
  z-index: 20;
  background: rgb(var(--v-theme-surface));
  border-block: 1px solid rgba(var(--v-theme-on-surface), 0.1);
  box-shadow: var(
    --shadow-2,
    0 4px 12px rgba(var(--v-theme-legacy-gray-ink), 0.05)
  );
}

.product-section-bar__inner {
  display: flex;
  align-items: center;
  gap: 1.5rem;
  max-width: 1280px;
  margin: 0 auto;
  padding: 0 clamp(1rem, 2.5vw, 2rem);
}

.product-section-bar__tabs {
  display: flex;
  gap: 1.5rem;
  margin: 0;
  padding: 0;
  list-style: none;
  overflow-x: auto;
  scrollbar-width: none;
  min-width: 0;
  flex: 1 1 auto;
}

.product-section-bar__tabs::-webkit-scrollbar {
  display: none;
}

.product-section-bar__tab {
  display: flex;
  align-items: center;
  height: 56px;
  border-bottom: 3px solid transparent;
  box-sizing: border-box;
  font-size: 0.95rem;
  font-weight: 600;
  white-space: nowrap;
  text-decoration: none;
  color: rgba(var(--v-theme-on-surface), 0.72);
}

.product-section-bar__tab:hover {
  color: rgb(var(--v-theme-text-primary));
}

.product-section-bar__tab--active {
  color: rgb(var(--v-theme-text-primary));
  border-bottom-color: rgb(var(--v-theme-text-primary));
}

.product-section-bar__tab--admin {
  font-style: italic;
}

.product-section-bar__buy {
  display: flex;
  align-items: center;
  gap: 0.9rem;
  flex-shrink: 0;
  visibility: hidden;
  opacity: 0;
  transition: opacity 0.2s ease;
}

.product-section-bar__buy--visible {
  visibility: visible;
  opacity: 1;
}

.product-section-bar__price {
  font-size: 1.1rem;
  font-weight: 700;
  white-space: nowrap;
}

.product-section-bar__cta {
  text-transform: none;
  letter-spacing: 0;
  font-weight: 700;
}

/* On phones the bottom buy bar carries the price: tabs only here. */
@media (max-width: 959px) {
  .product-section-bar__buy {
    display: none;
  }

  .product-section-bar__tab {
    height: 48px;
    font-size: 0.9rem;
  }
}
</style>
